// IGearslipApp.aidl
package app.seb3thehacker.gearslipdesktop.api;

import app.seb3thehacker.gearslipdesktop.api.IGearslipHost;
import app.seb3thehacker.gearslipdesktop.api.IScreenCallback;

interface IGearslipApp {
    /** Return the highest version both sides speak. Gearslip passes the version it offers. */
    int negotiate(int hostVersion);

    void onCreate(IGearslipHost host);
    void onStart();
    void onStop();

    /** Describe the current screen. Answer through the callback, on any thread. */
    void getScreen(IScreenCallback callback);

    void onAction(String actionId);
    void onTextInput(String fieldId, String text);
}
