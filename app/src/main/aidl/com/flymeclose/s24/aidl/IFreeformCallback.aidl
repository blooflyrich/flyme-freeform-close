package com.flymeclose.s24.aidl;

import com.flymeclose.s24.aidl.FreeformWindowInfo;

oneway interface IFreeformCallback {
    void onStateChanged(in FreeformWindowInfo info);
    void onLogMessage(String message);
}
