package com.github.trunone.gearslipdesktop.ui

import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
import android.Manifest
import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.trunone.gearslipdesktop.AppSettings
import com.github.trunone.gearslipdesktop.BuildConfig
import com.github.trunone.gearslipdesktop.CertProvider
import com.github.trunone.gearslipdesktop.CarApi
import com.github.trunone.gearslipdesktop.car.CarMode
import com.github.trunone.gearslipdesktop.car.CarSettings
import com.github.trunone.gearslipdesktop.car.DesktopStart
import com.github.trunone.gearslipdesktop.desktop.DesktopAppPickerRequest

private enum class Screen { HOME, LOGS, CAR_PREVIEW, CERT_SETUP, SETUP_GUIDE, HELP, CAR_GROUP, API_TEST }

/** Three screens and a back stack of depth one: no navigation library needed. */
@Composable
fun GearslipApp(
    onDisconnect: () -> Unit,
    desktopAppRequest: DesktopAppPickerRequest? = null,
    onDesktopAppRequestHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val needsCertSetup = remember {
        !AppSettings.hasSkippedCertSetup(context) && !CertProvider.hasAnyCert(context)
    }
    val needsSetupGuide = remember { !AppSettings.hasSeenPermissionsSetup(context) }
    // Where launch goes: setup until it's done, then Home.
    val start = remember {
        when {
            // One setup page; its certificate step opens the certificate screen and comes back.
            needsCertSetup || needsSetupGuide -> Screen.SETUP_GUIDE
            else -> Screen.HOME
        }
    }
    var screen by rememberSaveable { mutableStateOf(start) }
    // What's new and Connection help open from Home and from Settings; back returns to whichever.
    var backTo by rememberSaveable { mutableStateOf(Screen.HOME) }
    // Which of the car's setting groups Home opened.
    var carGroup by rememberSaveable { mutableStateOf(CarGroup.SCREEN) }
    // Which API inspection row the Connection page opened for a live test.
    var apiTest by rememberSaveable { mutableStateOf(CarApi.VIDEO) }
    // A shortcut notification's app picker request, held until Home's Desktop settings open it.
    var desktopPicker by remember { mutableStateOf<DesktopAppPickerRequest?>(null) }
    LaunchedEffect(desktopAppRequest) {
        val request = desktopAppRequest ?: return@LaunchedEffect
        if (CarSettings.carMode.value == CarMode.DESKTOP &&
            CarSettings.desktopStart.value == DesktopStart.NONE &&
            CarSettings.desktopAppsMode.value
        ) {
            desktopPicker = request
            screen = Screen.HOME
            backTo = Screen.HOME
        }
        onDesktopAppRequestHandled()
    }
    BackHandler(enabled = screen != Screen.HOME) {
        screen = when (screen) {
            Screen.API_TEST -> Screen.CAR_GROUP
            // The same place their own back arrows go: Home or Settings, whichever opened them.
            Screen.HELP, Screen.LOGS, Screen.CAR_PREVIEW -> backTo
            Screen.CERT_SETUP -> if (AppSettings.hasSeenPermissionsSetup(context)) Screen.HOME else Screen.SETUP_GUIDE
            else -> Screen.HOME
        }
    }

    // Home stays upright; every other screen turns with the phone.
    LaunchedEffect(screen) {
        (context as? Activity)?.requestedOrientation = if (screen == Screen.HOME) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // The guide asks for this now, but anyone who finished it before that never saw the page.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    // Reads the certificate once in the background, so Settings has it ready when opened.
    LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { CertSummary.read(context) } }
    }
    LaunchedEffect(Unit) {
        if (!needsSetupGuide &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // On a debug build, Home's yellow header runs up behind the status bar, whose icons then go dark.
    val debugHeader = BuildConfig.DEBUG && screen == Screen.HOME
    val view = LocalView.current
    val darkTheme = gearslipDark()
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = debugHeader || !darkTheme
    }

    Column(Modifier.fillMaxSize()) {
        Spacer(
            Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(if (debugHeader) DebugYellow else Color.Transparent),
        )

        Column(Modifier.weight(1f).consumeWindowInsets(WindowInsets.statusBars)) {
            when (screen) {
                Screen.HOME -> HomeScreen(
                    onOpenHelp = { backTo = Screen.HOME; screen = Screen.HELP },
                    onOpenCarPreview = { backTo = Screen.HOME; screen = Screen.CAR_PREVIEW },
                    onOpenLogs = { backTo = Screen.HOME; screen = Screen.LOGS },
                    onDisconnect = onDisconnect,
                    onOpenCarGroup = { carGroup = it; screen = Screen.CAR_GROUP },
                    desktopAppRequest = desktopPicker,
                    onDesktopAppRequestHandled = { desktopPicker = null },
                )
                Screen.CAR_GROUP -> CarGroupScreen(
                    carGroup,
                    onBack = { screen = Screen.HOME },
                    onReplayTutorial = { screen = Screen.SETUP_GUIDE },
                    onOpenApiTest = { apiTest = it; screen = Screen.API_TEST },
                )
                Screen.API_TEST -> CarApiTestScreen(apiTest, onBack = { screen = Screen.CAR_GROUP })
                Screen.LOGS -> LogsScreen(onBack = { screen = backTo })
                Screen.CAR_PREVIEW -> CarPreviewScreen(onBack = { screen = backTo })
                Screen.HELP -> HelpScreen(onBack = { screen = backTo })
                Screen.CERT_SETUP -> CertSetupScreen(
                    onDone = {
                        screen = if (AppSettings.hasSeenPermissionsSetup(context)) Screen.HOME else Screen.SETUP_GUIDE
                    },
                )
                Screen.SETUP_GUIDE -> SetupChecklistScreen(
                    onOpenCertSetup = { screen = Screen.CERT_SETUP },
                    onDone = { screen = Screen.HOME },
                )
            }
        }
    }
}
