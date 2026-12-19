package com.mflga.xposed.binder;

import android.app.Application;
import android.content.Context;
import android.os.IBinder;
import android.os.Process;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam;

/** Redirects the four FL private services through the module-owned broker. */
public final class ServiceBrokerHooks {
    private static final String TAG = "MFLGA-BROKER";
    private static final String PHONE_PROCESS = "com.android.phone";
    private static final Set<String> PRIVATE_SERVICES = Set.of(
            "service_fl_ml", "service_fl_mw", "service_fl_na", "service_fl_xp");
    private static final AtomicBoolean SYSTEM_SERVER_INSTALL_STARTED = new AtomicBoolean();
    private static final AtomicBoolean PROCESS_INSTALL_STARTED = new AtomicBoolean();
    private static final BinderBrokerClient BROKER = new BinderBrokerClient();

    static {
        Log.i(TAG, "ServiceBrokerHooks class initialized: pid=" + Process.myPid()
                + " uid=" + Process.myUid());
    }

    private ServiceBrokerHooks() {
    }

    public static void install(XposedModule module, PackageLoadedParam param) {
        install(module, param.getPackageName());
    }

    public static boolean isBrokerParticipant(String processName) {
        return isProcessOf(processName, "com.lerist.fakelocation")
                || isProcessOf(processName, "com.lerist.fakelocation.common.xposed")
                || isProcessOf(processName, PHONE_PROCESS);
    }

    public static void install(XposedModule module, String processName) {
        if (!isBrokerParticipant(processName)) {
            return;
        }
        if (!PROCESS_INSTALL_STARTED.compareAndSet(false, true)) {
            trace(module, Log.INFO, "Binder participant installation already attempted: process="
                    + processName);
            return;
        }
        try {
            Class<?> serviceManager = Class.forName("android.os.ServiceManager", false,
                    module.getClass().getClassLoader());
            if (PHONE_PROCESS.equals(processName)) {
                prewarmBroker(module);
            }
            install(module, serviceManager, processName, false);
        } catch (Throwable error) {
            trace(module, Log.ERROR, "Binder participant installation failed; public Binder path remains active: "
                    + "process=" + processName + " error=" + error);
        }
    }

    public static void installSystemServerFromModuleLoaded(XposedModule module) {
        try {
            Class<?> serviceManager = Class.forName("android.os.ServiceManager", false,
                    module.getClass().getClassLoader());
            installSystemServer(module, serviceManager, "module-loaded");
        } catch (Throwable error) {
            trace(module, Log.ERROR, "System-server broker fallback failed; public Binder path remains active: "
                    + error);
        }
    }

    public static void installSystemServer(XposedModule module, ClassLoader loader) {
        try {
            Class<?> serviceManager = loader.loadClass("android.os.ServiceManager");
            installSystemServer(module, serviceManager, "system-server callback");
        } catch (Throwable error) {
            trace(module, Log.ERROR, "System-server broker installation failed; public Binder path remains active: "
                    + error);
        }
    }

    private static void installSystemServer(XposedModule module, Class<?> serviceManager,
                                            String source) {
        if (!SYSTEM_SERVER_INSTALL_STARTED.compareAndSet(false, true)) {
            trace(module, Log.INFO, "System-server broker installation already attempted: source="
                    + source);
            return;
        }
        install(module, serviceManager, "system_server/" + source, true);
    }

    private static boolean isProcessOf(String processName, String packageName) {
        return packageName.equals(processName) || processName.startsWith(packageName + ":");
    }

    private static void install(XposedModule module, Class<?> serviceManager, String process,
                                boolean prewarm) {
        Log.i(TAG, "Installing ServiceManager hooks: process=" + process);
        if (prewarm) {
            prewarmBroker(module);
        }
        int addHooks = hookAddService(module, serviceManager, process);
        int lookupHooks = 0;
        lookupHooks += hookLookupIfPresent(module, serviceManager, "getService", process);
        lookupHooks += hookLookupIfPresent(module, serviceManager, "checkService", process);
        lookupHooks += hookLookupIfPresent(module, serviceManager, "getServiceOrThrow", process);
        trace(module, Log.INFO, "Installed ServiceManager hooks: process=" + process
                + " add=" + addHooks + " lookup=" + lookupHooks);
    }

    private static void prewarmBroker(XposedModule module) {
        Context context = currentContext();
        if (context == null) {
            trace(module, Log.ERROR, "Broker prewarm skipped: system Context unavailable");
            return;
        }
        trace(module, Log.INFO, "Broker prewarm completed: connected="
                + (BROKER.connect(context) != null));
    }

    private static int hookAddService(XposedModule module, Class<?> serviceManager, String process) {
        int count = 0;
        for (Method method : serviceManager.getDeclaredMethods()) {
            if (!"addService".equals(method.getName())) {
                continue;
            }
            Class<?>[] parameters = method.getParameterTypes();
            if (parameters.length < 2 || parameters[0] != String.class
                    || !IBinder.class.isAssignableFrom(parameters[1])) {
                continue;
            }
            module.hook(method).intercept(chain -> {
                String name = (String) chain.getArg(0);
                if (!PRIVATE_SERVICES.contains(name)) {
                    return chain.proceed();
                }
                IBinder service = (IBinder) chain.getArg(1);
                Log.i(TAG, "addService attempt: process=" + process + " name=" + name
                        + " binder=" + describe(service));
                Context context = currentContext();
                if (context == null || !BROKER.register(context, name, service)) {
                    Log.e(TAG, "addService broker unavailable; falling back to public path: name="
                            + name);
                    return chain.proceed();
                }
                BROKER.rememberPublished(name, service);
                Log.i(TAG, "addService broker accepted; public registration suppressed: name="
                        + name);
                return null;
            });
            count++;
        }
        return count;
    }

    private static int hookLookupIfPresent(XposedModule module, Class<?> serviceManager,
                                           String methodName, String process) {
        try {
            Method method = serviceManager.getDeclaredMethod(methodName, String.class);
            module.hook(method).intercept(chain -> {
                String name = (String) chain.getArg(0);
                if (!PRIVATE_SERVICES.contains(name)) {
                    return chain.proceed();
                }
                Log.i(TAG, methodName + " attempt: process=" + process + " name=" + name);
                Context context = currentContext();
                IBinder service = context == null ? null : BROKER.fetch(context, name);
                if (service == null) {
                    service = BROKER.cached(name);
                }
                if (service != null) {
                    Log.i(TAG, methodName + " broker/cache hit: name=" + name
                            + " binder=" + describe(service));
                    return service;
                }
                Log.i(TAG, methodName + " miss; falling back to public path: name=" + name);
                return chain.proceed();
            });
            return 1;
        } catch (NoSuchMethodException ignored) {
            trace(module, Log.INFO, "ServiceManager method not present: " + methodName
                    + " process=" + process);
            return 0;
        }
    }

    private static Context currentContext() {
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Method current = activityThread.getDeclaredMethod("currentApplication");
            current.setAccessible(true);
            Application application = (Application) current.invoke(null);
            if (application != null) {
                return application;
            }
            Method currentThread = activityThread.getDeclaredMethod("currentActivityThread");
            currentThread.setAccessible(true);
            Object thread = currentThread.invoke(null);
            Method systemContext = activityThread.getDeclaredMethod("getSystemContext");
            systemContext.setAccessible(true);
            return (Context) systemContext.invoke(thread);
        } catch (Throwable error) {
            Log.e(TAG, "Unable to resolve caller Context; broker unavailable: " + error);
            return null;
        }
    }

    private static String describe(IBinder binder) {
        if (binder == null) {
            return "null";
        }
        try {
            return binder.getClass().getName() + "/" + binder.getInterfaceDescriptor();
        } catch (Exception error) {
            return binder.getClass().getName() + "/descriptor-error="
                    + error.getClass().getSimpleName();
        }
    }

    private static void trace(XposedModule module, int priority, String message) {
        Log.println(priority, TAG, message);
        module.log(priority, TAG, message);
    }

}
