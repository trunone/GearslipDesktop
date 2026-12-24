package com.github.trunone.gearslipdesktop.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.trunone.gearslipdesktop.R
import com.github.trunone.gearslipdesktop.car.CarSettings
import com.github.trunone.gearslipdesktop.car.DesktopAppsLayout
import com.github.trunone.gearslipdesktop.car.DesktopStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Desktop mode's "Start launcher" setting: what opens on the car display when the session starts.
 * None starts nothing (the system may still show its default launcher), System default starts the
 * phone's home screen, and Launcher apps picks a specific installed launcher. When None is chosen,
 * Apps mode can launch one app full screen or two apps side by side on two virtual displays.
 */
@Composable
internal fun DesktopStartRow() {
    val context = LocalContext.current
    val mode by CarSettings.desktopStart.collectAsState()
    val component by CarSettings.desktopStartApp.collectAsState()
    val appsMode by CarSettings.desktopAppsMode.collectAsState()
    val layout by CarSettings.desktopAppsLayout.collectAsState()
    val primary by CarSettings.desktopAppsPrimary.collectAsState()
    val secondary by CarSettings.desktopAppsSecondary.collectAsState()
    var open by remember { mutableStateOf(false) }
    val chosen = remember(component) { component?.let { describeComponent(context, it) } }
    val primaryInfo = remember(primary) { primary?.let { describeComponent(context, it) } }
    val secondaryInfo = remember(secondary) { secondary?.let { describeComponent(context, it) } }
    val current = when (mode) {
        DesktopStart.NONE -> if (!appsMode) {
            stringResource(R.string.desktop_start_current_none)
        } else if (primaryInfo == null) {
            stringResource(R.string.desktop_start_current_apps_none)
        } else if (layout == DesktopAppsLayout.SPLIT && secondaryInfo != null) {
            stringResource(R.string.desktop_start_current_apps, primaryInfo.label, secondaryInfo.label)
        } else {
            stringResource(R.string.desktop_start_current_app, primaryInfo.label)
        }
        DesktopStart.SYSTEM_DEFAULT -> stringResource(R.string.desktop_start_current_system)
        DesktopStart.APP -> when {
            chosen == null -> stringResource(R.string.desktop_start_current_missing)
            chosen.isLauncher -> stringResource(R.string.desktop_start_current_launcher, chosen.label)
            else -> stringResource(R.string.desktop_start_current_app, chosen.label)
        }
    }
    if (open) DesktopStartDialog(onDismiss = { open = false })
    SettingsRow(
        stringResource(R.string.desktop_start_title),
        Modifier.clickable { open = true },
        subtitle = current + "\n" + stringResource(R.string.desktop_start_note),
        trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
    )
}

private data class ChosenInfo(val label: String, val isLauncher: Boolean)

private fun describeComponent(context: Context, component: String): ChosenInfo? {
    val cn = ComponentName.unflattenFromString(component) ?: return null
    val pm = context.packageManager
    val ai = runCatching { pm.getActivityInfo(cn, 0) }.getOrNull() ?: return null
    val label = runCatching { ai.loadLabel(pm).toString() }.getOrDefault("").ifBlank { ai.packageName }
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    val isLauncher = runCatching {
        pm.queryIntentActivities(home, 0).any { ri ->
            ri.activityInfo.packageName == cn.packageName && ri.activityInfo.name == cn.className
        }
    }.getOrDefault(false)
    return ChosenInfo(label, isLauncher)
}

private enum class StartPage { ROOT, LAUNCHERS, APPS_PRIMARY, APPS_SECONDARY }

private data class StartApp(val label: String, val detail: String, val component: String)

@Composable
private fun DesktopStartDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val mode by CarSettings.desktopStart.collectAsState()
    val component by CarSettings.desktopStartApp.collectAsState()
    val appsMode by CarSettings.desktopAppsMode.collectAsState()
    val layout by CarSettings.desktopAppsLayout.collectAsState()
    val primary by CarSettings.desktopAppsPrimary.collectAsState()
    val secondary by CarSettings.desktopAppsSecondary.collectAsState()
    var page by remember { mutableStateOf(StartPage.ROOT) }
    var apps by remember { mutableStateOf<List<StartApp>?>(null) }
    var query by remember { mutableStateOf("") }
    val chosen = remember(component) { component?.let { describeComponent(context, it) } }
    val primaryInfo = remember(primary) { primary?.let { describeComponent(context, it) } }
    val secondaryInfo = remember(secondary) { secondary?.let { describeComponent(context, it) } }

    LaunchedEffect(page) {
        if (page == StartPage.ROOT) return@LaunchedEffect
        apps = null
        val loaded = withContext(Dispatchers.IO) {
            if (page == StartPage.LAUNCHERS) loadLaunchers(context) else loadAllApps(context)
        }
        apps = loaded
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (page) {
                    StartPage.ROOT -> stringResource(R.string.desktop_start_title)
                    StartPage.LAUNCHERS -> stringResource(R.string.desktop_start_pick_launcher)
                    StartPage.APPS_PRIMARY, StartPage.APPS_SECONDARY ->
                        stringResource(R.string.desktop_apps_choose)
                },
            )
        },
        text = {
            when (page) {
                StartPage.ROOT -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    StartRootRow(
                        stringResource(R.string.desktop_start_none),
                        stringResource(R.string.desktop_start_none_sub),
                        selected = mode == DesktopStart.NONE,
                    ) {
                        // Keep the dialog open so Apps mode appears right under None.
                        if (mode != DesktopStart.NONE) CarSettings.setDesktopStart(DesktopStart.NONE)
                    }
                    if (mode == DesktopStart.NONE) {
                        SettingsDivider()
                        Row(
                            Modifier.fillMaxWidth().clickable { CarSettings.setDesktopAppsMode(!appsMode) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(stringResource(R.string.desktop_apps_mode), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    stringResource(R.string.desktop_apps_mode_sub),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(checked = appsMode, onCheckedChange = null)
                        }
                        if (appsMode) {
                            SettingsDivider()
                            StartRootRow(
                                stringResource(R.string.desktop_apps_single),
                                stringResource(R.string.desktop_apps_single_sub),
                                selected = layout == DesktopAppsLayout.SINGLE,
                            ) { CarSettings.setDesktopAppsLayout(DesktopAppsLayout.SINGLE) }
                            SettingsDivider()
                            StartRootRow(
                                stringResource(R.string.desktop_apps_split),
                                stringResource(R.string.desktop_apps_split_sub),
                                selected = layout == DesktopAppsLayout.SPLIT,
                            ) { CarSettings.setDesktopAppsLayout(DesktopAppsLayout.SPLIT) }
                            SettingsDivider()
                            StartRootRow(
                                stringResource(R.string.desktop_apps_primary),
                                primaryInfo?.label ?: stringResource(R.string.desktop_apps_unchosen),
                                selected = false,
                                chevron = true,
                            ) { page = StartPage.APPS_PRIMARY }
                            if (layout == DesktopAppsLayout.SPLIT) {
                                SettingsDivider()
                                StartRootRow(
                                    stringResource(R.string.desktop_apps_secondary),
                                    secondaryInfo?.label ?: stringResource(R.string.desktop_apps_unchosen),
                                    selected = false,
                                    chevron = true,
                                ) { page = StartPage.APPS_SECONDARY }
                            }
                        }
                    }
                    SettingsDivider()
                    StartRootRow(
                        stringResource(R.string.desktop_start_system),
                        stringResource(R.string.desktop_start_system_sub),
                        selected = mode == DesktopStart.SYSTEM_DEFAULT,
                    ) {
                        CarSettings.setDesktopStart(DesktopStart.SYSTEM_DEFAULT)
                        onDismiss()
                    }
                    SettingsDivider()
                    val launcherSub = if (mode == DesktopStart.APP && chosen?.isLauncher == true) {
                        stringResource(R.string.desktop_start_current_short, chosen.label)
                    } else {
                        stringResource(R.string.desktop_start_launchers_sub)
                    }
                    StartRootRow(
                        stringResource(R.string.desktop_start_launchers),
                        launcherSub,
                        selected = false,
                        chevron = true,
                    ) { page = StartPage.LAUNCHERS }
                }
                StartPage.LAUNCHERS, StartPage.APPS_PRIMARY, StartPage.APPS_SECONDARY ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (page != StartPage.LAUNCHERS) {
                            OutlinedTextField(
                                query,
                                { query = it },
                                label = { Text(stringResource(R.string.desktop_start_search)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        val list = apps
                        if (list == null) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Text(stringResource(R.string.desktop_start_loading), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        } else {
                            val needle = query.trim()
                            val filtered = if (page != StartPage.LAUNCHERS && needle.isNotEmpty()) {
                                list.filter {
                                    it.label.contains(needle, ignoreCase = true) ||
                                        it.detail.contains(needle, ignoreCase = true) ||
                                        it.component.contains(needle, ignoreCase = true)
                                }
                            } else list
                            if (filtered.isEmpty()) {
                                Text(
                                    stringResource(
                                        if (page == StartPage.LAUNCHERS) R.string.desktop_start_empty_launchers
                                        else R.string.desktop_start_empty_apps,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 12.dp),
                                )
                            } else {
                                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                                    items(filtered, key = { it.component }) { app ->
                                        val selected = when (page) {
                                            StartPage.LAUNCHERS -> mode == DesktopStart.APP && component == app.component
                                            StartPage.APPS_PRIMARY -> primary == app.component
                                            StartPage.APPS_SECONDARY -> secondary == app.component
                                            StartPage.ROOT -> false
                                        }
                                        Row(
                                            Modifier.fillMaxWidth().clickable {
                                                when (page) {
                                                    StartPage.LAUNCHERS -> {
                                                        CarSettings.setDesktopStart(DesktopStart.APP, app.component)
                                                        onDismiss()
                                                    }
                                                    StartPage.APPS_PRIMARY -> {
                                                        CarSettings.setDesktopAppsPrimary(app.component)
                                                        page = StartPage.ROOT
                                                        query = ""
                                                    }
                                                    StartPage.APPS_SECONDARY -> {
                                                        CarSettings.setDesktopAppsSecondary(app.component)
                                                        page = StartPage.ROOT
                                                        query = ""
                                                    }
                                                    StartPage.ROOT -> Unit
                                                }
                                            }.padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            RadioButton(selected = selected, onClick = null)
                                            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                                Text(app.label, style = MaterialTheme.typography.bodyLarge)
                                                Text(
                                                    app.detail,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
            }
        },
        confirmButton = {
            if (page != StartPage.ROOT) {
                TextButton(onClick = { page = StartPage.ROOT; query = "" }) {
                    Text(stringResource(R.string.back))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun StartRootRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    chevron: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (chevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
}

/** Installed launcher apps: activities that answer the HOME intent. */
private fun loadLaunchers(context: Context): List<StartApp> {
    val pm = context.packageManager
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    return runCatching { pm.queryIntentActivities(home, 0) }.getOrDefault(emptyList()).mapNotNull { ri ->
        val ai = ri.activityInfo ?: return@mapNotNull null
        val component = ComponentName(ai.packageName, ai.name).flattenToString()
        val label = runCatching { ai.loadLabel(pm).toString() }.getOrDefault("").ifBlank { ai.packageName }
        StartApp(label, ai.packageName, component)
    }.distinctBy { it.component }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
}

/**
 * Every installed package that has something to launch: its launcher activity when it has one,
 * otherwise its home activity or first exported enabled activity.
 */
private fun loadAllApps(context: Context): List<StartApp> {
    val pm = context.packageManager
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    val launchers = runCatching { pm.queryIntentActivities(launcher, 0) }.getOrDefault(emptyList())
        .associateBy { it.activityInfo.packageName }
    val homes = runCatching { pm.queryIntentActivities(home, 0) }.getOrDefault(emptyList())
        .associateBy { it.activityInfo.packageName }
    val packages = runCatching { pm.getInstalledPackages(PackageManager.GET_ACTIVITIES) }.getOrDefault(emptyList())
    val out = ArrayList<StartApp>(packages.size)
    for (pkg in packages) {
        val pkgName = pkg.packageName
        val appInfo = pkg.applicationInfo ?: continue
        if (!appInfo.enabled) continue
        val preferred = launchers[pkgName]?.activityInfo ?: homes[pkgName]?.activityInfo
        val activity = preferred
            ?: pkg.activities?.firstOrNull { it.enabled && it.exported && it.name.isNotBlank() }
        if (activity == null || !activity.enabled) continue
        val label = runCatching { appInfo.loadLabel(pm).toString() }.getOrDefault("").ifBlank { pkgName }
        val component = ComponentName(pkgName, activity.name).flattenToString()
        val detail = if (preferred != null) pkgName else "$pkgName – ${activity.name.substringAfterLast('.')}"
        out += StartApp(label, detail, component)
    }
    return out.distinctBy { it.component }
        .sortedWith(
            compareBy<StartApp, String>(String.CASE_INSENSITIVE_ORDER) { it.label }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.detail },
        )
}
