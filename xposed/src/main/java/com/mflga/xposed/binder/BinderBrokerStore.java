package com.mflga.xposed.binder;

import android.content.Context;
import android.os.Binder;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Log;

import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Owns the private service handles and enforces the broker caller policy. */
final class BinderBrokerStore {
    private static final String TAG = "MFLGA-BROKER";
    private static final Set<String> PUBLISHERS = Set.of(
            "com.lerist.fakelocation",
            "com.lerist.fakelocation.common.xposed");
    private static final Set<String> CONSUMERS = Set.of(
            "com.lerist.fakelocation",
            "com.lerist.fakelocation.common.xposed",
            "com.android.phone");
    private static final Set<String> PRIVATE_SERVICES = Set.of(
            "service_fl_ml", "service_fl_mw", "service_fl_na", "service_fl_xp");
    private static final ConcurrentHashMap<String, IBinder> SERVICES = new ConcurrentHashMap<>();

    private BinderBrokerStore() {
    }

    static boolean register(Context context, String name, IBinder service) {
        int callingUid = Binder.getCallingUid();
        String[] packages = packagesForUid(context, callingUid);
        boolean authorized = PRIVATE_SERVICES.contains(name) && isPublisher(context, callingUid);
        Log.i(TAG, "register authorization: name=" + name + " uid=" + callingUid
                + " packages=" + Arrays.toString(packages) + " authorized=" + authorized);
        if (!authorized || service == null) {
            Log.e(TAG, "register rejected: name=" + name + " reason="
                    + (!authorized ? "unauthorized" : "null-binder"));
            return false;
        }
        try {
            service.linkToDeath(() -> {
                boolean removed = SERVICES.remove(name, service);
                Log.i(TAG, "binder death: name=" + name + " removed=" + removed);
            }, 0);
        } catch (RemoteException error) {
            SERVICES.remove(name, service);
            Log.e(TAG, "register rejected: name=" + name + " reason=dead-binder error=" + error);
            return false;
        }
        IBinder previous = SERVICES.put(name, service);
        Log.i(TAG, "register accepted: name=" + name + " replaced=" + (previous != null)
                + " binder=" + describe(service));
        return true;
    }

    static IBinder fetch(Context context, String name) {
        int callingUid = Binder.getCallingUid();
        String[] packages = packagesForUid(context, callingUid);
        boolean authorized = PRIVATE_SERVICES.contains(name) && isConsumer(context, callingUid);
        Log.i(TAG, "fetch authorization: name=" + name + " uid=" + callingUid
                + " packages=" + Arrays.toString(packages) + " authorized=" + authorized);
        if (!authorized) {
            Log.e(TAG, "fetch rejected: name=" + name + " reason=unauthorized");
            return null;
        }
        IBinder service = SERVICES.get(name);
        if (service == null) {
            Log.i(TAG, "fetch miss: name=" + name + " reason=not-registered");
            return null;
        }
        Log.i(TAG, "fetch hit: name=" + name + " binder=" + describe(service));
        return service;
    }

    private static boolean isPublisher(Context context, int uid) {
        return uid == Process.SYSTEM_UID || isCallerIn(context, uid, PUBLISHERS);
    }

    private static boolean isConsumer(Context context, int uid) {
        return uid == Process.SYSTEM_UID || isCallerIn(context, uid, CONSUMERS);
    }

    private static boolean isCallerIn(Context context, int uid, Set<String> allowedPackages) {
        if (!UserHandle.getUserHandleForUid(uid).equals(Process.myUserHandle())) {
            return false;
        }
        if (uid == Process.myUid()) {
            return true;
        }
        String[] packages = packagesForUid(context, uid);
        if (packages == null) {
            return false;
        }
        for (String packageName : packages) {
            if (allowedPackages.contains(packageName)) {
                return true;
            }
        }
        return false;
    }

    private static String[] packagesForUid(Context context, int uid) {
        try {
            return context.getPackageManager().getPackagesForUid(uid);
        } catch (RuntimeException error) {
            Log.e(TAG, "package lookup failed: uid=" + uid + " error=" + error);
            return null;
        }
    }

    private static String describe(IBinder binder) {
        try {
            return binder.getClass().getName() + "/" + binder.getInterfaceDescriptor();
        } catch (Exception error) {
            return binder.getClass().getName() + "/descriptor-error="
                    + error.getClass().getSimpleName();
        }
    }
}
