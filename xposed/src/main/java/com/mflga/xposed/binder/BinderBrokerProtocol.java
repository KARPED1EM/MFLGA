package com.mflga.xposed.binder;

import android.os.IBinder;

/** Stable wire contract shared by the broker service and its injected clients. */
final class BinderBrokerProtocol {
    static final String DESCRIPTOR = "com.mflga.xposed.IBinderBroker";
    static final int TRANSACTION_REGISTER = IBinder.FIRST_CALL_TRANSACTION;
    static final int TRANSACTION_FETCH = IBinder.FIRST_CALL_TRANSACTION + 1;

    private BinderBrokerProtocol() {
    }
}
