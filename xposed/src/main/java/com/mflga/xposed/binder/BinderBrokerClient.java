package com.mflga.xposed.binder;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Owns the broker connection and process-local recovery state. */
final class BinderBrokerClient {
    private static final String TAG = "MFLGA-BROKER";
    private static final String MODULE_PACKAGE = "com.mflga.xposed";
    private static final long CONNECT_TIMEOUT_MS = 500L;

    private final Object lock = new Object();
    private final Map<String, IBinder> localServices = new ConcurrentHashMap<>();
    private final Map<String, IBinder> publishedServices = new ConcurrentHashMap<>();
    private final AtomicBoolean reconnecting = new AtomicBoolean();
    private HandlerThread thread;
    private Handler handler;
    private ServiceConnection connection;
    private CountDownLatch ready;
    private Context context;
    private boolean binding;
    private IBinder broker;

    IBinder connect(Context callerContext) {
        if (callerContext == null) {
            Log.e(TAG, "Broker connection skipped: caller Context unavailable");
            return null;
        }
        CountDownLatch waitFor;
        synchronized (lock) {
            context = callerContext;
            if (isAlive(broker)) {
                return broker;
            }
            ensureThread();
            if (!binding) {
                waitFor = new CountDownLatch(1);
                ready = waitFor;
                binding = true;
                connection = newConnection(waitFor);
                requestBinding(callerContext, connection, waitFor);
            } else {
                waitFor = ready;
            }
        }
        await(waitFor);
        synchronized (lock) {
            return isAlive(broker) ? broker : null;
        }
    }

    boolean register(Context callerContext, String name, IBinder service) {
        if (service == null) {
            Log.e(TAG, "Broker registration rejected: name=" + name + " reason=null-binder");
            return false;
        }
        IBinder endpoint = connect(callerContext);
        if (endpoint == null) {
            Log.e(TAG, "Broker registration unavailable: name=" + name);
            return false;
        }
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(BinderBrokerProtocol.DESCRIPTOR);
            data.writeString(name);
            data.writeStrongBinder(service);
            endpoint.transact(BinderBrokerProtocol.TRANSACTION_REGISTER, data, reply, 0);
            reply.readException();
            boolean accepted = reply.readInt() != 0;
            Log.i(TAG, "Broker register result: name=" + name + " accepted=" + accepted);
            if (accepted) {
                localServices.put(name, service);
            }
            return accepted;
        } catch (RemoteException | RuntimeException error) {
            Log.e(TAG, "Broker registration failed: name=" + name + " error=" + error);
            return false;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    IBinder fetch(Context callerContext, String name) {
        IBinder endpoint = connect(callerContext);
        if (endpoint == null) {
            Log.e(TAG, "Broker fetch unavailable: name=" + name);
            return null;
        }
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(BinderBrokerProtocol.DESCRIPTOR);
            data.writeString(name);
            endpoint.transact(BinderBrokerProtocol.TRANSACTION_FETCH, data, reply, 0);
            reply.readException();
            IBinder service = reply.readStrongBinder();
            Log.i(TAG, "Broker fetch result: name=" + name + " hit=" + (service != null));
            if (service != null) {
                localServices.put(name, service);
            }
            return service;
        } catch (RemoteException | RuntimeException error) {
            Log.e(TAG, "Broker fetch failed: name=" + name + " error=" + error);
            return null;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    void rememberPublished(String name, IBinder service) {
        publishedServices.put(name, service);
        localServices.put(name, service);
    }

    IBinder cached(String name) {
        IBinder service = localServices.get(name);
        if (isAlive(service)) {
            return service;
        }
        if (service != null) {
            localServices.remove(name, service);
        }
        return null;
    }

    private void ensureThread() {
        if (thread != null) {
            return;
        }
        thread = new HandlerThread("mflga-broker-client");
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    private ServiceConnection newConnection(CountDownLatch waitFor) {
        return new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                synchronized (lock) {
                    broker = service;
                    binding = false;
                    reconnecting.set(false);
                }
                Log.i(TAG, "Broker service connected: component=" + name.flattenToShortString());
                waitFor.countDown();
                republish();
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                disconnected(this, "disconnected", name);
            }

            @Override
            public void onBindingDied(ComponentName name) {
                disconnected(this, "binding-died", name);
            }

            @Override
            public void onNullBinding(ComponentName name) {
                disconnected(this, "null-binding", name);
            }
        };
    }

    private void requestBinding(Context callerContext, ServiceConnection serviceConnection,
                                CountDownLatch waitFor) {
        Intent intent = new Intent().setComponent(new ComponentName(
                MODULE_PACKAGE, BinderBrokerService.class.getName()));
        try {
            Context bindContext = callerContext;
            try {
                bindContext = callerContext.createPackageContext(
                        MODULE_PACKAGE, Context.CONTEXT_IGNORE_SECURITY);
            } catch (Exception error) {
                Log.e(TAG, "Module bind context unavailable; using caller context: " + error);
            }
            boolean bound = bindContext.bindService(intent, Context.BIND_AUTO_CREATE,
                    handler::post, serviceConnection);
            Log.i(TAG, "Broker bind requested: caller=" + bindContext.getPackageName()
                    + " bound=" + bound + " mode=auto-create");
            if (!bound) {
                binding = false;
                waitFor.countDown();
            }
        } catch (RuntimeException error) {
            binding = false;
            waitFor.countDown();
            Log.e(TAG, "Broker bind failed: caller=" + callerContext.getPackageName()
                    + " error=" + error);
        }
    }

    private void await(CountDownLatch waitFor) {
        try {
            waitFor.await(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            Log.e(TAG, "Broker bind wait interrupted: " + error);
        }
    }

    private void disconnected(ServiceConnection source, String reason, ComponentName name) {
        Context reconnectContext;
        synchronized (lock) {
            if (connection != source) {
                return;
            }
            broker = null;
            binding = false;
            reconnectContext = context;
            if (ready != null) {
                ready.countDown();
            }
        }
        Log.e(TAG, "Broker service connection lost: reason=" + reason
                + " component=" + name.flattenToShortString());
        if (reconnectContext != null && reconnecting.compareAndSet(false, true)) {
            new Thread(() -> reconnect(reconnectContext), "mflga-broker-reconnect").start();
        }
    }

    private void reconnect(Context callerContext) {
        try {
            for (int attempt = 1; attempt <= 5; attempt++) {
                try {
                    Thread.sleep(250L * attempt);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    return;
                }
                if (connect(callerContext) != null) {
                    Log.i(TAG, "Broker reconnect succeeded: attempt=" + attempt);
                    return;
                }
            }
            Log.e(TAG, "Broker reconnect exhausted; public/cache path remains active");
        } finally {
            reconnecting.set(false);
        }
    }

    private void republish() {
        for (Map.Entry<String, IBinder> entry : publishedServices.entrySet()) {
            if (register(context, entry.getKey(), entry.getValue())) {
                Log.i(TAG, "Broker service republished: name=" + entry.getKey());
            }
        }
    }

    private static boolean isAlive(IBinder binder) {
        return binder != null && binder.isBinderAlive();
    }
}
