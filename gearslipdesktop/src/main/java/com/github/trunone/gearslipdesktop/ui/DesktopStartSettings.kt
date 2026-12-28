package com.github.trunone.gearslipdesktop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.trunone.gearslipdesktop.R
import com.github.trunone.gearslipdesktop.car.CarSettings
import com.github.trunone.gearslipdesktop.car.DesktopAppsLayout
import com.github.trunone.gearslipdesktop.car.DesktopStart
import com.github.trunone.gearslipdesktop.desktop.DesktopAppPickerRequest
import com.github.trunone.gearslipdesktop.desktop.DesktopAppSlot
import com.github.trunone.gearslipdesktop.desktop.RecentApps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Desktop mode's "Start on car screen" setting: a full-screen page with two clear choices, Phone
 * launcher and Apps. Phone launcher opens the phone's own home screen (default or a chosen
 * launcher); Apps opens one app full screen or two apps side by side. Each choice keeps its own
 * saved options when the other is selected.
 */
@Composable
internal fun DesktopStartRow(
    desktopAppRequest: DesktopAppPickerRequest? = null,
    onDesktopAppRequestHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val mode by CarSettings.desktopStart.collectAsState()
    val component by CarSettings.desktopStartApp.collectAsState()
    val appsMode by CarSettings.desktopAppsMode.collectAsState()
    val layout by CarSettings.desktopAppsLayout.collectAsState()
    val primary by CarSettings.desktopAppsPrimary.collectAsState()
    val secondary by CarSettings.desktopAppsSecondary.collectAsState()
    var open by remember { mutableStateOf(false) }
    var openPage by remember { mutableStateOf(StartPage.ROOT) }
    var openKey by remember { mutableStateOf(0L) }
    LaunchedEffect(desktopAppRequest) {
        val request = desktopAppRequest ?: return@LaunchedEffect
        if (CarSettings.desktopStart.value == DesktopStart.NONE && CarSettings.desktopAppsMode.value) {
            openPage = when (request.slot) {
                DesktopAppSlot.FULL, DesktopAppSlot.LEFT -> StartPage.APPS_PRIMARY
                DesktopAppSlot.RIGHT -> StartPage.APPS_SECONDARY
            }
            openKey += 1
            open = true
        }
        onDesktopAppRequestHandled()
    }
    val appsSelected = mode == DesktopStart.NONE && appsMode
    val chosen = remember(component) { startAppLabel(context, component) }
    val primaryInfo = remember(primary) { startAppLabel(context, primary) }
    val secondaryInfo = remember(secondary) { startAppLabel(context, secondary) }
    val current = when {
        appsSelected -> when {
            primaryInfo == null -> stringResource(R.string.desktop_start_current_apps_none)
            layout == DesktopAppsLayout.SPLIT && secondaryInfo != null ->
                stringResource(R.string.desktop_start_current_apps, primaryInfo, secondaryInfo)
            else -> stringResource(R.string.desktop_start_current_app, primaryInfo)
        }
        mode == DesktopStart.APP && chosen != null -> stringResource(R.string.desktop_start_current_launcher, chosen)
        mode == DesktopStart.APP && !component.isNullOrBlank() -> stringResource(R.string.desktop_start_current_missing)
        else -> stringResource(R.string.desktop_start_current_system)
    }
    if (open) key(openKey) { DesktopStartPage(initialPage = openPage, onDismiss = { open = false }) }
    SettingsRow(
        stringResource(R.string.desktop_start_title),
        Modifier.clickable {
            openPage = StartPage.ROOT
            openKey += 1
            open = true
        },
        subtitle = current + "\n" + stringResource(R.string.desktop_start_note),
        trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
    )
}

private enum class StartPage { ROOT, LAUNCHERS, APPS_PRIMARY, APPS_SECONDARY }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DesktopStartPage(initialPage: StartPage, onDismiss: () -> Unit) {
    val layout by CarSettings.desktopAppsLayout.collectAsState()
    var page by remember { mutableStateOf(initialPage) }
    val back: () -> Unit = { if (page == StartPage.ROOT) onDismiss() else page = StartPage.ROOT }
    val title = when (page) {
        StartPage.ROOT -> stringResource(R.string.desktop_start_title)
        StartPage.LAUNCHERS -> stringResource(R.string.desktop_launcher_pick_title)
        StartPage.APPS_PRIMARY -> stringResource(
            if (layout == DesktopAppsLayout.SPLIT) R.string.desktop_apps_pick_left_title
            else R.string.desktop_apps_pick_full_title,
        )
        StartPage.APPS_SECONDARY -> stringResource(R.string.desktop_apps_pick_right_title)
    }
    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        IconButton(onClick = back) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    },
                )
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when (page) {
                    StartPage.ROOT -> DesktopStartRoot(
                        onOpenLaunchers = { page = StartPage.LAUNCHERS },
                        onOpenApp = { page = it },
                    )
                    StartPage.LAUNCHERS -> LauncherPicker(onPicked = { page = StartPage.ROOT })
                    StartPage.APPS_PRIMARY, StartPage.APPS_SECONDARY -> AppPicker(
                        page = page,
                        onPicked = { page = StartPage.ROOT },
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopStartRoot(
    onOpenLaunchers: () -> Unit,
    onOpenApp: (StartPage) -> Unit,
) {
    val context = LocalContext.current
    val mode by CarSettings.desktopStart.collectAsState()
    val component by CarSettings.desktopStartApp.collectAsState()
    val appsMode by CarSettings.desktopAppsMode.collectAsState()
    val layout by CarSettings.desktopAppsLayout.collectAsState()
    val primary by CarSettings.desktopAppsPrimary.collectAsState()
    val secondary by CarSettings.desktopAppsSecondary.collectAsState()
    val appsSelected = mode == DesktopStart.NONE && appsMode
    val launcherSelected = !appsSelected
    val primaryApp = rememberStartApp(primary)
    val secondaryApp = rememberStartApp(secondary)
    val chosenLauncher = rememberStartApp(if (mode == DesktopStart.APP) component else null)
    val defaultLauncher by produceState<StartApp?>(initialValue = null, context) {
        value = withContext(Dispatchers.IO) { loadDefaultLauncher(context) }
    }
    val shownLauncher = chosenLauncher ?: defaultLauncher

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            stringResource(R.string.desktop_start_page_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        ModeCard(
            selected = launcherSelected,
            onClick = { CarSettings.useDesktopLauncher() },
            title = stringResource(R.string.desktop_launcher_card_title),
            subtitle = stringResource(R.string.desktop_launcher_card_sub),
            glyph = { LauncherGlyph() },
        ) {
            if (launcherSelected) {
                val subtitle = when {
                    chosenLauncher != null && chosenLauncher.component != defaultLauncher?.component ->
                        stringResource(R.string.desktop_launcher_using, chosenLauncher.label)
                    mode == DesktopStart.APP && !component.isNullOrBlank() && chosenLauncher == null ->
                        stringResource(R.string.desktop_launcher_unavailable)
                    defaultLauncher != null ->
                        stringResource(R.string.desktop_launcher_default_value, defaultLauncher!!.label)
                    else -> stringResource(R.string.desktop_launcher_default_unknown)
                }
                PickerCardRow(
                    title = stringResource(R.string.desktop_launcher_row_title),
                    subtitle = subtitle,
                    app = shownLauncher,
                    selected = null,
                    onClick = onOpenLaunchers,
                )
            }
        }

        ModeCard(
            selected = appsSelected,
            onClick = { CarSettings.useDesktopApps() },
            title = stringResource(R.string.desktop_apps_card_title),
            subtitle = stringResource(R.string.desktop_apps_card_sub),
            glyph = { AppsGlyph() },
        ) {
            if (appsSelected) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(R.string.desktop_apps_layout_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LayoutTile(
                            modifier = Modifier.weight(1f),
                            selected = layout == DesktopAppsLayout.SINGLE,
                            split = false,
                            title = stringResource(R.string.desktop_apps_full_title),
                            subtitle = stringResource(R.string.desktop_apps_full_sub),
                        ) { CarSettings.setDesktopAppsLayout(DesktopAppsLayout.SINGLE) }
                        LayoutTile(
                            modifier = Modifier.weight(1f),
                            selected = layout == DesktopAppsLayout.SPLIT,
                            split = true,
                            title = stringResource(R.string.desktop_apps_split_title),
                            subtitle = stringResource(R.string.desktop_apps_split_layout_sub),
                        ) { CarSettings.setDesktopAppsLayout(DesktopAppsLayout.SPLIT) }
                    }
                    if (layout == DesktopAppsLayout.SPLIT) {
                        AppSlotCard(
                            slot = stringResource(R.string.desktop_apps_left_slot),
                            hint = stringResource(R.string.desktop_apps_left_slot_sub),
                            app = primaryApp,
                        ) { onOpenApp(StartPage.APPS_PRIMARY) }
                        AppSlotCard(
                            slot = stringResource(R.string.desktop_apps_right_slot),
                            hint = stringResource(R.string.desktop_apps_right_slot_sub),
                            app = secondaryApp,
                        ) { onOpenApp(StartPage.APPS_SECONDARY) }
                        if (primaryApp != null && secondaryApp == null) {
                            Text(
                                stringResource(R.string.desktop_apps_split_hint_missing_right),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        AppSlotCard(
                            slot = stringResource(R.string.desktop_apps_full_slot),
                            hint = stringResource(R.string.desktop_apps_full_slot_sub),
                            app = primaryApp,
                        ) { onOpenApp(StartPage.APPS_PRIMARY) }
                    }
                    if (primary == null) {
                        Text(
                            stringResource(R.string.desktop_apps_no_app_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        Text(
            stringResource(R.string.desktop_start_next_connection),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, bottom = 24.dp),
        )
    }
}

@Composable
private fun ModeCard(
    selected: Boolean,
    onClick: () -> Unit,
    title: String,
    subtitle: String,
    glyph: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val border = BorderStroke(
        if (selected) 2.dp else 1.dp,
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow,
        border = border,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onClick).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selected, onClick = null)
                Spacer(Modifier.width(4.dp))
                glyph()
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (selected) {
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Column(Modifier.fillMaxWidth().padding(14.dp), content = content)
            }
        }
    }
}

@Composable
private fun LauncherGlyph() {
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.Home,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun AppsGlyph() {
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(2) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    repeat(2) {
                        Box(
                            Modifier.size(8.dp).clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.onPrimaryContainer),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LayoutTile(
    modifier: Modifier,
    selected: Boolean,
    split: Boolean,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val border = BorderStroke(
        if (selected) 2.dp else 1.dp,
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
    )
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = border,
    ) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(12.dp)) {
            LayoutPreview(split = split, selected = selected)
            Spacer(Modifier.height(8.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LayoutPreview(split: Boolean, selected: Boolean) {
    val fill = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        Modifier.size(width = 54.dp, height = 36.dp).clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(5.dp),
    ) {
        if (split) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(fill))
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(fill))
            }
        } else {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(4.dp)).background(fill))
        }
    }
}

@Composable
private fun AppSlotCard(slot: String, hint: String, app: StartApp?, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (app != null) {
                AppIcon(app.icon, app.label, Modifier.size(44.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        app.label,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(slot, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(slot, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PickerCardRow(
    title: String,
    subtitle: String?,
    app: StartApp?,
    selected: Boolean?,
    onClick: () -> Unit,
) {
    val border = BorderStroke(
        if (selected == true) 2.dp else 1.dp,
        if (selected == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = if (selected == true) MaterialTheme.colorScheme.surfaceContainerHigh
        else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = border,
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected != null) {
                RadioButton(selected = selected, onClick = null)
                Spacer(Modifier.width(4.dp))
            }
            if (app != null) AppIcon(app.icon, app.label, Modifier.size(40.dp)) else LauncherGlyph()
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LauncherPicker(onPicked: () -> Unit) {
    val context = LocalContext.current
    val mode by CarSettings.desktopStart.collectAsState()
    val component by CarSettings.desktopStartApp.collectAsState()
    var launchers by remember { mutableStateOf<List<StartApp>?>(null) }
    var defaultLauncher by remember { mutableStateOf<StartApp?>(null) }
    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { loadDefaultLauncher(context) to loadLaunchers(context) }
        defaultLauncher = loaded.first
        launchers = loaded.second
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val defaultComponent = defaultLauncher?.component
        val chosen = if (mode == DesktopStart.APP) component else null
        val defaultSelected = chosen == null || chosen == defaultComponent
        PickerCardRow(
            title = stringResource(R.string.desktop_launcher_default),
            subtitle = defaultLauncher?.label ?: stringResource(R.string.desktop_launcher_default_unknown),
            app = defaultLauncher,
            selected = defaultSelected,
        ) {
            CarSettings.setDesktopStart(DesktopStart.SYSTEM_DEFAULT)
            onPicked()
        }
        val list = launchers
        if (list == null) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 24.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.desktop_launcher_loading), style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            val others = list.filter { it.component != defaultComponent }
            if (others.isEmpty()) {
                Text(
                    stringResource(R.string.desktop_launcher_none_other),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                Text(
                    stringResource(R.string.desktop_launcher_other),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp),
                )
                others.forEach { app ->
                    PickerCardRow(
                        title = app.label,
                        subtitle = null,
                        app = app,
                        selected = chosen == app.component,
                    ) {
                        CarSettings.setDesktopStart(DesktopStart.APP, app.component)
                        onPicked()
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun AppPicker(page: StartPage, onPicked: () -> Unit) {
    val context = LocalContext.current
    val primary by CarSettings.desktopAppsPrimary.collectAsState()
    val secondary by CarSettings.desktopAppsSecondary.collectAsState()
    val selectedComponent = if (page == StartPage.APPS_PRIMARY) primary else secondary
    var apps by remember(page) { mutableStateOf<List<StartApp>?>(null) }
    var recents by remember(page) { mutableStateOf<List<StartApp>>(emptyList()) }
    var query by rememberSaveable(page) { mutableStateOf("") }
    LaunchedEffect(page) {
        apps = null
        recents = emptyList()
        val loaded = withContext(Dispatchers.IO) { loadLaunchableApps(context) }
        apps = loaded
        val recent = withContext(Dispatchers.IO) {
            val local = RecentApps.localComponents(context)
            val system = RecentApps.systemRecentPackages(context)
            RecentApps.merge(
                local = local,
                recentPackages = system,
                knownComponents = loaded.mapTo(HashSet()) { it.component },
                componentForPackage = loaded.associate { it.packageName to it.component },
            )
        }
        val byComponent = loaded.associateBy { it.component }
        recents = recent.mapNotNull { byComponent[it] }
    }
    fun pick(app: StartApp) {
        RecentApps.record(context, app.component)
        if (page == StartPage.APPS_PRIMARY) {
            CarSettings.setDesktopAppsPrimary(app.component)
        } else {
            CarSettings.setDesktopAppsSecondary(app.component)
        }
        onPicked()
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            placeholder = { Text(stringResource(R.string.desktop_start_search)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        )
        val list = apps
        if (list == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.desktop_apps_loading), style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            val needle = query.trim()
            val filtered = if (needle.isEmpty()) list else list.filter {
                it.label.contains(needle, ignoreCase = true) ||
                    it.detail.contains(needle, ignoreCase = true) ||
                    it.component.contains(needle, ignoreCase = true)
            }
            // Read recents here, in composition, and keep the Recent section outside the
            // LazyColumn: an item inserted above the list's anchor would otherwise arrive
            // scrolled out of sight above "All apps".
            val shownRecents = if (needle.isEmpty()) recents else emptyList()
            if (shownRecents.isNotEmpty()) {
                PickerSectionTitle(stringResource(R.string.desktop_apps_recent))
                LazyRow(
                    Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(shownRecents, key = { it.component }) { app ->
                        RecentAppTile(
                            app = app,
                            selected = app.component == selectedComponent,
                        ) { pick(app) }
                    }
                }
            }
            if (needle.isEmpty()) {
                PickerSectionTitle(stringResource(R.string.desktop_apps_all))
            }
            if (filtered.isEmpty()) {
                Text(
                    stringResource(R.string.desktop_apps_no_results),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 24.dp, start = 4.dp),
                )
            } else {
                val duplicates = remember(list) { list.groupingBy { it.label.lowercase() }.eachCount() }
                val listState = remember(needle, list) { LazyListState() }
                LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth()) {
                    items(filtered, key = { it.component }) { app ->
                        AppPickRow(
                            app = app,
                            showDetail = (duplicates[app.label.lowercase()] ?: 0) > 1,
                            selected = app.component == selectedComponent,
                        ) { pick(app) }
                    }
                    item(key = "bottom_space") { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun PickerSectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, bottom = 6.dp),
    )
}

@Composable
private fun RecentAppTile(app: StartApp, selected: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.width(96.dp),
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppIcon(app.icon, app.label, Modifier.size(44.dp))
            Spacer(Modifier.height(6.dp))
            Text(
                app.label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun AppPickRow(app: StartApp, showDetail: Boolean, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(app.icon, app.label, Modifier.size(44.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                app.label,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (showDetail) {
                Text(
                    app.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(
                Icons.Filled.Check,
                contentDescription = stringResource(R.string.desktop_apps_selected),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun AppIcon(icon: ImageBitmap?, label: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = null,
            modifier = modifier.clip(shape),
            contentScale = ContentScale.Fit,
        )
    } else {
        Box(
            modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label.take(1).uppercase(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun rememberStartApp(component: String?): StartApp? {
    val context = LocalContext.current
    val app by produceState<StartApp?>(initialValue = null, context, component) {
        value = withContext(Dispatchers.IO) { loadStartApp(context, component) }
    }
    return app
}
