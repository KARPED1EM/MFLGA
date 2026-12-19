package com.mflga.detector;

import android.app.ForegroundServiceStartNotAllowedException;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteException;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.provider.Settings;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import com.mflga.detector.Signal.Reason;
import com.mflga.detector.Signal.Result;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Objects;

public final class MonitorService extends Service {
    private static final String[] PROVIDERS = {"gps", "network", "fused", "passive"};
    private static final long SAMPLE_MS = 2_000;
    private static final long GROUP_MS = 500;
    private static final String CHANNEL = "monitor";
    private enum State { STOPPED, STARTING, RUNNING, BLOCKED, STORAGE_ERROR }
    private static volatile State state = State.STOPPED;
    private static volatile long activeSession;

    static long liveSession() {
        return state == State.RUNNING ? activeSession : 0;
    }

    static int ensureStarted(Context context, boolean resumed) {
        if (state == State.STOPPED || (resumed && (state == State.BLOCKED || state == State.STORAGE_ERROR))) {
            state = State.STARTING;
            try {
                context.startForegroundService(new Intent(context, MonitorService.class));
            } catch (ForegroundServiceStartNotAllowedException | SecurityException denied) {
                state = State.BLOCKED;
            }
        }
        return switch (state) {
            case STOPPED, STARTING -> R.string.monitor_starting;
            case BLOCKED -> R.string.monitor_denied;
            case STORAGE_ERROR -> R.string.monitor_storage;
            case RUNNING -> 0;
        };
    }

    private final Signal.MockWindow mock = new Signal.MockWindow();
    private HandlerThread thread;
    private Handler worker;
    private Timeline timeline;
    private LocationManager locations;
    private Method checkService;
    private boolean listening;
    private boolean storageFailed;
    private volatile boolean stopped;
    private android.os.LocaleList notificationLocales;

    private Notification notification() {
        notificationLocales = getResources().getConfiguration().getLocales();
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, getString(R.string.monitor_channel), NotificationManager.IMPORTANCE_LOW));
        Intent open = new Intent(this, DetectorActivity.class)
                .setAction(DetectorActivity.SHOW_HISTORY)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        String message = getString(R.string.notification_body);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentText(message)
                .setStyle(new Notification.BigTextStyle().bigText(message))
                .setContentIntent(pending)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .build();
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (!config.getLocales().equals(notificationLocales)
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            getSystemService(NotificationManager.class).notify(1, notification());
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } catch (ForegroundServiceStartNotAllowedException | SecurityException denied) {
            state = State.BLOCKED;
            stopSelf();
            return;
        }
        thread = new HandlerThread("fl-observer");
        thread.start();
        worker = new Handler(thread.getLooper());
        worker.post(this::begin);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void begin() {
        timeline = new Timeline(this);
        locations = getSystemService(LocationManager.class);
        if (checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            fail(State.BLOCKED);
            return;
        }
        long session;
        try {
            session = timeline.begin();
        } catch (SQLiteException e) {
            fail(State.STORAGE_ERROR);
            return;
        }
        try {
            checkService = Class.forName("android.os.ServiceManager").getMethod("checkService", String.class);
        } catch (ClassNotFoundException | NoSuchMethodException | SecurityException e) {
            checkService = null;
        }
        for (String provider : PROVIDERS) {
            if (!locations.hasProvider(provider)) continue;
            try {
                locations.requestLocationUpdates(provider, 1_000, 0, listener, thread.getLooper());
                listening = true;
            } catch (IllegalArgumentException unavailable) {
                // The provider disappeared between discovery and registration.
            } catch (SecurityException denied) {
                fail(State.BLOCKED);
                return;
            }
        }
        getMainExecutor().execute(() -> {
            if (stopped) return;
            activeSession = session;
            state = State.RUNNING;
        });
        poll.run();
    }

    private void fail(State error) {
        storageFailed = error == State.STORAGE_ERROR;
        worker.removeCallbacks(poll);
        getMainExecutor().execute(() -> {
            if (stopped) return;
            state = error;
            stopSelf();
        });
    }

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            for (Signal signal : Signal.values()) {
                Result result = switch (signal) {
                    case FL, XPOSED -> packageVersion(signal.identifier);
                    case ML, MW, NA, XP -> binding(signal.identifier);
                    case XPOSED_STATUS -> xposedStatus();
                    case DIRECTORY -> directory();
                    case MOCK -> listening ? mock.current(SystemClock.elapsedRealtime()) : new Result(Reason.NO_PROVIDER);
                };
                observe(signal, result);
            }
            worker.postDelayed(this, SAMPLE_MS);
        }
    };

    private Result binding(String name) {
        if (checkService == null) return new Result(Reason.DENIED);
        try {
            return Signal.binder(checkService.invoke(null, name) != null);
        } catch (IllegalAccessException | SecurityException e) {
            checkService = null;
            return new Result(Reason.DENIED);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            return new Result(cause instanceof SecurityException ? Reason.DENIED : Reason.QUERY_FAILED,
                    cause.getClass().getSimpleName());
        }
    }

    private Result packageVersion(String name) {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(name, PackageManager.PackageInfoFlags.of(0));
            return new Result(Reason.INSTALLED, Objects.toString(info.versionName, "") + " (#" + info.getLongVersionCode() + ")");
        } catch (PackageManager.NameNotFoundException e) {
            return new Result(Reason.PACKAGE_NOT_FOUND);
        } catch (SecurityException e) {
            return new Result(Reason.DENIED);
        }
    }

    private Result xposedStatus() {
        try {
            return Signal.timestamp(Settings.Global.getString(getContentResolver(), Signal.XPOSED_STATUS.identifier));
        } catch (SecurityException e) {
            return new Result(Reason.DENIED);
        }
    }

    private Result directory() {
        try {
            return new Result(OsConstants.S_ISDIR(Os.stat(Signal.DIRECTORY.identifier).st_mode)
                    ? Reason.DIRECTORY_VISIBLE : Reason.PATH_VISIBLE);
        } catch (ErrnoException e) {
            if (e.errno == OsConstants.ENOENT) return new Result(Reason.PATH_MISSING);
            boolean denied = e.errno == OsConstants.EACCES || e.errno == OsConstants.EPERM;
            return new Result(denied ? Reason.DENIED : Reason.QUERY_FAILED, OsConstants.errnoName(e.errno));
        }
    }

    private final LocationListener listener = location -> {
        long now = SystemClock.elapsedRealtime();
        mock.add(location.getElapsedRealtimeMillis(), location.isMock(), now);
        observe(Signal.MOCK, mock.current(now));
    };

    private final Runnable flush = () -> {
        try {
            timeline.flush();
        } catch (SQLiteException e) {
            fail(State.STORAGE_ERROR);
        }
    };

    private void observe(Signal signal, Result result) {
        if (!storageFailed && timeline.observe(signal, result) && !worker.hasCallbacks(flush)) {
            worker.postDelayed(flush, GROUP_MS);
        }
    }

    @Override
    public void onDestroy() {
        stopped = true;
        if (state == State.RUNNING || state == State.STARTING) state = State.STOPPED;
        if (worker != null) worker.post(() -> {
            worker.removeCallbacksAndMessages(null);
            try {
                if (listening) locations.removeUpdates(listener);
                if (!storageFailed) timeline.flush();
            } catch (SQLiteException e) {
                getMainExecutor().execute(() -> {
                    if (state == State.STOPPED) state = State.STORAGE_ERROR;
                });
            } finally {
                timeline.close();
                thread.quit();
            }
        });
        super.onDestroy();
    }
}
