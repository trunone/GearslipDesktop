package com.github.trunone.gearslipdesktop.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap

/** One app or launcher as the desktop start pickers list it, with a small icon loaded off the main thread. */
internal data class StartApp(
    val label: String,
    val detail: String,
    val component: String,
    val packageName: String,
    val icon: ImageBitmap? = null,
)

private const val ICON_PX = 96

private fun iconOf(pm: PackageManager, activity: ActivityInfo): ImageBitmap? =
    runCatching { activity.loadIcon(pm).toBitmap(ICON_PX, ICON_PX).asImageBitmap() }.getOrNull()

private fun toStartApp(pm: PackageManager, activity: ActivityInfo, withIcon: Boolean): StartApp {
    val label = runCatching { activity.loadLabel(pm).toString() }.getOrDefault("").ifBlank { activity.packageName }
    return StartApp(
        label = label,
        detail = activity.packageName,
        component = ComponentName(activity.packageName, activity.name).flattenToString(),
        packageName = activity.packageName,
        icon = if (withIcon) iconOf(pm, activity) else null,
    )
}

/** One component's label, package and icon, or null when it is no longer installed. */
internal fun loadStartApp(context: Context, component: String?): StartApp? {
    val cn = component?.takeIf { it.isNotBlank() }?.let { ComponentName.unflattenFromString(it) } ?: return null
    val pm = context.packageManager
    val activity = runCatching { pm.getActivityInfo(cn, 0) }.getOrNull() ?: return null
    return toStartApp(pm, activity, withIcon = true)
}

/** Just the label for summaries, without decoding an icon. */
internal fun startAppLabel(context: Context, component: String?): String? {
    val cn = component?.takeIf { it.isNotBlank() }?.let { ComponentName.unflattenFromString(it) } ?: return null
    val pm = context.packageManager
    val activity = runCatching { pm.getActivityInfo(cn, 0) }.getOrNull() ?: return null
    return runCatching { activity.loadLabel(pm).toString() }.getOrDefault("").ifBlank { activity.packageName }
}

/** The phone's chosen home app, or null when the system doesn't name one. */
internal fun loadDefaultLauncher(context: Context): StartApp? {
    val pm = context.packageManager
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    val resolved = runCatching { pm.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY) }.getOrNull()
    val activity = resolved?.activityInfo ?: return null
    return toStartApp(pm, activity, withIcon = true)
}

/** Every installed launcher app, sorted by name. */
internal fun loadLaunchers(context: Context): List<StartApp> {
    val pm = context.packageManager
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    return runCatching { pm.queryIntentActivities(home, 0) }.getOrDefault(emptyList())
        .mapNotNull { ri ->
            val activity = ri.activityInfo ?: return@mapNotNull null
            if (!activity.enabled) return@mapNotNull null
            // Settings' FallbackHome answers HOME only until a real launcher is ready; it is not
            // a launcher the driver can pick.
            if (activity.name.substringAfterLast('.') == "FallbackHome") return@mapNotNull null
            toStartApp(pm, activity, withIcon = true)
        }
        .distinctBy { it.component }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
}

/**
 * Apps that have a launcher entry (the app drawer), sorted by name and with their icons. The
 * launcher itself is not offered as an app to open on the car screen.
 */
internal fun loadLaunchableApps(context: Context): List<StartApp> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val byPackage = LinkedHashMap<String, ActivityInfo>()
    for (ri in runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())) {
        val activity = ri.activityInfo ?: continue
        if (!activity.enabled || activity.packageName == context.packageName) continue
        if (!byPackage.containsKey(activity.packageName)) byPackage[activity.packageName] = activity
    }
    return byPackage.values
        .map { toStartApp(pm, it, withIcon = true) }
        .sortedWith(
            compareBy<StartApp, String>(String.CASE_INSENSITIVE_ORDER) { it.label }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.packageName },
        )
}
