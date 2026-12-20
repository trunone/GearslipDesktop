// IGearslipApp.aidl
package com.github.trunone.gearslipdesktop.api;

import com.github.trunone.gearslipdesktop.api.IGearslipHost;
import com.github.trunone.gearslipdesktop.api.IScreenCallback;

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
