// IScreenCallback.aidl
package com.github.trunone.gearslipdesktop.api;

interface IScreenCallback {
    void onScreen(String screenJson);
    void onError(String message);
}
