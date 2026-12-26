package com.github.trunone.gearslipdesktop.shizuku;

import android.os.ParcelFileDescriptor;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;

// The part of Gearslip that Shizuku runs as the shell user, with the same powers as adb.
interface IShellService {
    // Shizuku's own transaction code for ending the service process.
    void destroy() = 16777114;

    // Runs a shell command and returns its exit code. Only Gearslip's own fixed commands.
    int run(String command) = 1;

    // A display drawn into [surface] that any app can be started on. Returns its id, or -1.
    int createDisplay(in Surface surface, int width, int height, int densityDpi) = 2;

    // Starts [component] (package/activity) on the display. Returns am's exit code.
    int launch(String component, int displayId) = 3;

    // Starts [component] on the display and clears any activities above it in its task.
    int launchClearTop(String component, int displayId) = 18;

    // Starts the phone's default home screen (the system's chosen launcher) on the display. Returns am's exit code.
    int launchHome(int displayId) = 14;

    // A display of the kind the system runs its own launcher on (decorated / desktop-eligible),
    // drawn into [surface]. Returns its id, or -1.
    int createDesktopDisplay(in Surface surface, int width, int height, int densityDpi) = 15;

    // The package whose activity is on top of the display, or null when it's empty.
    String topPackage(int displayId) = 4;

    oneway void injectMotion(in MotionEvent event, int displayId) = 5;

    oneway void injectKey(in KeyEvent event, int displayId) = 6;

    // A key injected for the phone's system rather than a particular display: media, voice and
    // call buttons in desktop mode.
    oneway void injectSystemKey(in KeyEvent event) = 16;

    // Starts [action] (with optional category and data URI) on the display, as the shell can.
    // Returns am's exit code.
    int launchIntent(String action, String category, String data, int displayId) = 17;

    void releaseDisplay(int displayId) = 7;

    // Records everything the phone plays, as adb can, and hands back the read end of a pipe of
    // 16-bit PCM. Null when the recording can't start.
    ParcelFileDescriptor startAudio(int sampleRate, int channels) = 8;

    void stopAudio() = 9;

    // Why the last startAudio returned null, or null when it didn't.
    String audioError() = 10;

    // Takes navigation voice (Waze, Google Maps, any map app) off the phone's speaker, as Android
    // Auto does, and hands back the read end of a pipe of it as 16-bit PCM. Null when it can't.
    ParcelFileDescriptor startGuidance(int sampleRate, int channels) = 11;

    void stopGuidance() = 12;

    // Why the last startGuidance returned null, or null when it didn't.
    String guidanceError() = 13;

    // Packages of apps the phone used most recently, newest first, through the shell's usage access.
    List<String> recentPackages() = 19;
}
