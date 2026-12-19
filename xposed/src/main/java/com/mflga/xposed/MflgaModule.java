package com.mflga.xposed;

import android.content.ContentProvider;
import android.content.Context;
import android.location.Location;
import android.os.Binder;
import android.os.Parcel;
import android.util.Log;

import com.mflga.xposed.binder.ServiceBrokerHooks;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;

public final class MflgaModule extends XposedModule {
    static {
        Log.i("MFLGA", "MflgaModule class initialized: pid=" + android.os.Process.myPid()
                + " uid=" + android.os.Process.myUid());
    }

    private static final String POLICY_CLASS = "\u08a1.\u0789";
    private static final String SETTINGS_PROVIDER = "com.android.providers.settings";
    private static final String STATUS_KEY = "fl.xposed.status";
    private static final String FL = "com.lerist.fakelocation";
    private static final String FL_XPOSED = "com.lerist.fakelocation.common.xposed";
    private static final String PHONE = "com.android.phone";
    private HookHandle publicLoad;
    private HookHandle resolvedLoad;
    private boolean installed;

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        trace(Log.INFO, "Module loaded: process=" + param.getProcessName()
                + " system=" + param.isSystemServer());
        if (param.isSystemServer()) {
            trace(Log.INFO, "System-server module load callback entered.");
            ServiceBrokerHooks.installSystemServerFromModuleLoaded(this);
            return;
        }
        String processName = param.getProcessName();
        if (ServiceBrokerHooks.isBrokerParticipant(processName)) {
            trace(Log.INFO, "Binder participant module load callback entered: process=" + processName);
            ServiceBrokerHooks.install(this, processName);
        }
    }

    @Override
    public void onPackageLoaded(PackageLoadedParam param) {
        String packageName = param.getPackageName();
        if (FL.equals(packageName) || FL_XPOSED.equals(packageName) || PHONE.equals(packageName)) {
            ServiceBrokerHooks.install(this, param);
        }
        if (!SETTINGS_PROVIDER.equals(packageName)) {
            return;
        }
        try {
            ClassLoader loader = param.getDefaultClassLoader();
            Class<?> provider = loader.loadClass(SETTINGS_PROVIDER + ".SettingsProvider");
            Class<?> setting = loader.loadClass(SETTINGS_PROVIDER + ".SettingsState$Setting");
            Method getName = setting.getDeclaredMethod("getName");
            Method isNull = setting.getDeclaredMethod("isNull");
            hook(provider.getDeclaredMethod("onCreate")).intercept(chain -> {
                Object result = chain.proceed();
                if (Boolean.TRUE.equals(result)) {
                    Context context = ((ContentProvider) chain.getThisObject()).getContext();
                    if (context == null) {
                        throw new IllegalStateException("SettingsProvider context unavailable");
                    }
                    hook(isNull).intercept(read -> {
                        if (STATUS_KEY.equals(getName.invoke(read.getThisObject()))
                                && !isFlCaller(context, Binder.getCallingUid())) {
                            return true;
                        }
                        return read.proceed();
                    });
                    trace(Log.INFO, "FL status read filter installed.");
                }
                return result;
            });
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("SettingsProvider hook unavailable", e);
        }
    }

    private static boolean isFlCaller(Context context, int uid) {
        if (uid < 10000) {
            return true;
        }
        String[] packages = context.getPackageManager().getPackagesForUid(uid);
        if (packages == null) {
            return false;
        }
        for (String name : packages) {
            if (FL.equals(name) || FL_XPOSED.equals(name)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void onSystemServerStarting(SystemServerStartingParam param) {
        try {
            trace(Log.INFO, "System-server callback entered.");
            ServiceBrokerHooks.installSystemServer(this, param.getClassLoader());
            hook(Location.class.getDeclaredMethod("writeToParcel", Parcel.class, int.class))
                    .intercept(chain -> {
                        ((Location) chain.getThisObject()).setMock(false);
                        return chain.proceed();
                    });
            publicLoad = hook(ClassLoader.class.getDeclaredMethod("loadClass", String.class))
                    .intercept(chain -> observeClassLoad(chain));
            resolvedLoad = hook(ClassLoader.class.getDeclaredMethod("loadClass", String.class, boolean.class))
                    .intercept(chain -> observeClassLoad(chain));
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("Class loading hook unavailable", e);
        }
    }

    private Object observeClassLoad(Chain chain) throws Throwable {
        Object result = chain.proceed();
        if (POLICY_CLASS.equals(chain.getArg(0))) {
            synchronized (this) {
                if (!installed) {
                    installed = true;
                    installPolicy((Class<?>) result);
                    publicLoad.unhook();
                    resolvedLoad.unhook();
                    trace(Log.INFO, "FL package policy override installed: non-null packages accepted.");
                }
            }
        }
        return result;
    }

    private void installPolicy(Class<?> policy) throws ReflectiveOperationException {
        Method decision = policy.getDeclaredMethod("isAllowMockPackage", String.class, String.class);
        hook(decision).intercept(chain -> {
            String packageName = (String) chain.getArg(0);
            return packageName != null;
        });
    }

    private void trace(int priority, String message) {
        Log.println(priority, "MFLGA", message);
        log(priority, "MFLGA", message);
    }
}
