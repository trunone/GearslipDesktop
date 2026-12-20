// IScreenCallback.aidl
package app.seb3thehacker.gearslipdesktop.api;

interface IScreenCallback {
    void onScreen(String screenJson);
    void onError(String message);
}
