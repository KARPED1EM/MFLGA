package com.mflga.xposed.binder;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;

/** Exposes the broker through an explicit, caller-authenticated bound service. */
public final class BinderBrokerService extends Service {
    private static final String TAG = "MFLGA-BROKER";

    private final IBinder binder = new Binder() {
        {
            attachInterface(null, BinderBrokerProtocol.DESCRIPTOR);
        }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                reply.writeString(BinderBrokerProtocol.DESCRIPTOR);
                return true;
            }
            if (code == BinderBrokerProtocol.TRANSACTION_REGISTER) {
                data.enforceInterface(BinderBrokerProtocol.DESCRIPTOR);
                String name = data.readString();
                IBinder service = data.readStrongBinder();
                boolean accepted = BinderBrokerStore.register(BinderBrokerService.this,
                        name, service);
                reply.writeNoException();
                reply.writeInt(accepted ? 1 : 0);
                return true;
            }
            if (code == BinderBrokerProtocol.TRANSACTION_FETCH) {
                data.enforceInterface(BinderBrokerProtocol.DESCRIPTOR);
                String name = data.readString();
                IBinder service = BinderBrokerStore.fetch(BinderBrokerService.this, name);
                reply.writeNoException();
                reply.writeStrongBinder(service);
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        Log.i(TAG, "Broker service created: uid=" + android.os.Process.myUid()
                + " pid=" + android.os.Process.myPid());
    }

    @Override
    public IBinder onBind(Intent intent) {
        Log.i(TAG, "Broker service bound: uid=" + android.os.Process.myUid()
                + " pid=" + android.os.Process.myPid());
        return binder;
    }
}
