package app.epoch.budget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.epoch.budget.core.Ledger
import kotlinx.coroutines.flow.collectLatest
import app.epoch.budget.core.MonthView

/** The root of the UI: shows the loading spinner, the setup screen or the main app, and displays the view model's messages (with Undo when offered). */
@Composable
fun EpochApp(vm: BudgetViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        // Newest message replaces the current one instead of queueing behind it.
        vm.messages.collectLatest { m ->
            snackbar.currentSnackbarData?.dismiss()
            val undo = m.undo
            val result = snackbar.showSnackbar(m.text, actionLabel = if (undo != null) "Undo" else null,
                duration = if (undo != null) SnackbarDuration.Long else SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed && undo != null) vm.undo(undo)
        }
    }

    Surface(Modifier.fillMaxSize(), color = EpochColors.Bg, contentColor = EpochColors.Text) {
        when {
            state.loading && !state.needsSetup -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = EpochColors.Accent)
            }
            state.needsSetup -> SetupScreen(state, vm)
            else -> MainScaffold(state, vm, snackbar)
        }
    }
}

/** The main app frame: top bar, warning banners, the current tab's screen and the bottom navigation bar. */
@Composable
internal fun MainScaffold(state: UiState, vm: BudgetViewModel, snackbar: SnackbarHostState) {
    Scaffold(
        containerColor = EpochColors.Bg,
        topBar = { TopBar(state, vm) },
        bottomBar = {
            NavigationBar(containerColor = EpochColors.Bg2, tonalElevation = 0.dp) {
                NavItem(state, vm, Tab.JOT, "Add", "zap")
                NavItem(state, vm, Tab.INSIGHTS, "Insights", "gauge")
                NavItem(state, vm, Tab.PLAN, "Plan", "pie")
                NavItem(state, vm, Tab.ACTIVITY, "Activity", "list")
                NavItem(state, vm, Tab.SETTINGS, "Settings", "settings")
            }
        },
        snackbarHost = {
            SnackbarHost(snackbar) { data ->
                Snackbar(data, shape = RoundedCornerShape(14.dp), containerColor = EpochColors.Surface3, contentColor = EpochColors.Text,
                    actionColor = EpochColors.Accent, dismissActionContentColor = EpochColors.Muted)
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Banners(state)
            ExportSaver(state, vm)
    RestoreDialog(state, vm)
    state.update?.takeIf { it.available && state.updatePopupOn && !state.updatePopupDismissed }?.let { UpdatePopup(it, vm) }
            Box(Modifier.weight(1f)) {
                when (state.tab) {
                    Tab.JOT -> JotScreen(state, vm)
                    Tab.INSIGHTS -> InsightsScreen(state, vm)
                    Tab.PLAN -> PlanScreen(state, vm)
                    Tab.ACTIVITY -> ActivityScreen(state, vm)
                    Tab.SETTINGS -> SettingsScreen(state, vm)
                }
            }
        }
    }
}

/** One button in the bottom navigation bar. */
@Composable
private fun RowScope.NavItem(state: UiState, vm: BudgetViewModel, tab: Tab, label: String, icon: String) {
    val selected = state.tab == tab
    NavigationBarItem(
        selected = selected,
        onClick = { vm.selectTab(tab) },
        icon = { EIcon(icon, size = 22.dp, contentDescription = label) },
        label = { Text(label, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = EpochColors.Accent,
            selectedTextColor = EpochColors.Text,
            indicatorColor = EpochColors.Accent.copy(alpha = 0.14f),
            unselectedIconColor = EpochColors.Muted,
            unselectedTextColor = EpochColors.Muted,
        ),
    )
}

/** The small line under the month name: "16 days left" (today included) for this month, "Closed month" for a past one, "Upcoming" for a future one. */
fun monthSub(view: MonthView?): String {
    if (view == null) return ""
    if (view.isCurrentMonth) {
        val left = Ledger.daysInMonth(view.month) - view.today.substring(8, 10).toInt() + 1
        return plural(left, "day") + " left"
    }
    return if (view.month < Ledger.localMonth()) "Closed month" else "Upcoming"
}

/** The top bar: month arrows, the privacy eye, and the avatar menu for switching who you're logging for. */
@Composable
private fun TopBar(state: UiState, vm: BudgetViewModel) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(EpochColors.Bg)
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { vm.setMonth(Ledger.prevMonth(state.month)) }) {
            EIcon("left", tint = EpochColors.Muted, contentDescription = "Previous month")
        }
        Column(Modifier.clickable { vm.setMonth(Ledger.localMonth()) }) {
            Text(Ledger.monthLabel(state.month), fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, letterSpacing = (-0.2).sp)
            val sub = if (state.month != Ledger.localMonth()) monthSub(state.view) + " · tap for today" else monthSub(state.view)
            Text(sub, fontSize = 11.sp, color = if (state.month != Ledger.localMonth()) EpochColors.Accent else EpochColors.Muted)
        }
        IconButton(onClick = { vm.setMonth(Ledger.nextMonth(state.month)) }) {
            EIcon("right", tint = EpochColors.Muted, contentDescription = "Next month")
        }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = { vm.togglePrivacy() }) {
            EIcon(
                if (state.privacy) "eyeOff" else "eye",
                tint = if (state.privacy) EpochColors.Accent else EpochColors.Muted,
                contentDescription = if (state.privacy) "Show amounts" else "Hide amounts",
            )
        }
        Spacer(Modifier.width(4.dp))
        // The avatar shows who new spending is logged for; tap it to switch to someone else in the household.
        var menu by remember { mutableStateOf(false) }
        val focus = LocalFocusManager.current // so the keyboard doesn't come back when the menu closes
        val acting = state.actingAs.ifEmpty { state.author }
        Box {
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .then(if (state.actingAs.isNotEmpty()) Modifier.background(avatarColor(acting).copy(alpha = 0.16f)) else Modifier)
                    .clickable { focus.clearFocus(); menu = true }
                    .testTag("who-switch")
                    .padding(start = if (state.actingAs.isNotEmpty()) 10.dp else 2.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.actingAs.isNotEmpty()) {
                    Text("for ${state.actingAs}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Spacer(Modifier.width(6.dp))
                }
                Avatar(acting, 30.dp)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = EpochColors.Surface2) {
                Text("LOG SPENDING FOR", color = EpochColors.Faint, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                state.people.forEach { n ->
                    DropdownMenuItem(
                        text = { Text(if (n == state.author) "$n (you)" else n, fontWeight = if (n == acting) FontWeight.Bold else FontWeight.Normal) },
                        leadingIcon = { Avatar(n, 24.dp) },
                        trailingIcon = { if (n == acting) EIcon("check", tint = EpochColors.Accent, size = 16.dp) },
                        onClick = { menu = false; vm.setActingAs(n) },
                        modifier = Modifier.testTag("switch-$n"),
                    )
                }
                HorizontalDivider(color = EpochColors.Border)
                DropdownMenuItem(
                    text = { Text("Add a person…", color = EpochColors.Muted) },
                    leadingIcon = { EIcon("userPlus", tint = EpochColors.Muted, size = 18.dp) },
                    onClick = { menu = false; vm.selectTab(Tab.SETTINGS) },
                )
            }
        }
    }
}

/** The warning banners under the top bar: conflict copies, unreadable lines, a corrupt plan, lost folder access. */
@Composable
private fun Banners(state: UiState) {
    val v = state.view
    val items = ArrayList<Triple<String, String, Color>>()
    state.loadError?.let { items += Triple("alert", it, EpochColors.Red) }
    if (v != null) {
        v.planError?.let { items += Triple("hourglass", "$it. Waiting for Syncthing…", EpochColors.Amber) }
        if (v.conflictFiles.isNotEmpty()) {
            items += Triple("files", "Syncthing conflict ${if (v.conflictFiles.size == 1) "copy" else "copies"} ignored: " +
                v.conflictFiles.take(1).joinToString() + if (v.conflictFiles.size > 1) " +${v.conflictFiles.size - 1} more" else "", EpochColors.Amber)
        }
        if (v.malformedLines > 0) items += Triple("alert", "Skipped ${plural(v.malformedLines, "unreadable log line")}", EpochColors.Amber)
    }
    items.forEach { (icon, text, color) ->
        Row(
            Modifier.fillMaxWidth().background(color.copy(alpha = 0.08f)).padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EIcon(icon, tint = color, size = 15.dp)
            Spacer(Modifier.width(8.dp))
            Text(text, color = color.copy(alpha = 0.9f), fontSize = 12.sp, maxLines = 2)
        }
    }
}
