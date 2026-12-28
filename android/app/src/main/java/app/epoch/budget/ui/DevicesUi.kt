package app.epoch.budget.ui

import app.epoch.budget.core.Now
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.epoch.budget.core.DeviceSummary
import app.epoch.budget.core.Ledger
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** A device not used for this long counts as old and can be tidied in one go. */
const val OLD_DEVICE_DAYS = 30

private val DAY_FMT = DateTimeFormatter.ofPattern("MMM d, yyyy")

/** "Last used Dec 14, 2026 (2 days ago)" for a device. */
fun lastUsedText(d: DeviceSummary, now: Long = Now.millis()): String {
    if (d.lastMillis <= 0) return "never used"
    val date = Instant.ofEpochMilli(d.lastMillis).atZone(ZoneId.systemDefault()).toLocalDate()
    val days = ((now - d.lastMillis) / 86_400_000L).toInt()
    val ago = when {
        days <= 0 -> "today"
        days == 1 -> "yesterday"
        days < 60 -> "$days days ago"
        else -> "${days / 30} months ago"
    }
    return "Last used ${date.format(DAY_FMT)} ($ago)"
}

/** True for another device that hasn't written anything for OLD_DEVICE_DAYS. */
fun isOldDevice(d: DeviceSummary, now: Long = Now.millis()) = !d.isThis && now - d.lastMillis >= OLD_DEVICE_DAYS * 86_400_000L

/** The months a device has logs for: "November 2026 to December 2026". */
private fun monthsText(d: DeviceSummary): String = when (d.months.size) {
    0 -> "no logs yet"
    1 -> Ledger.monthLabel(d.months[0])
    else -> Ledger.monthLabel(d.months.first()) + " to " + Ledger.monthLabel(d.months.last())
}

/**
 * Settings → Devices: this device, then every other device with logs in the folder and when it was last used.
 * Old devices (usually from reinstalls) can be moved into this one; their entries are kept.
 */
@Composable
fun DevicesSetting(state: UiState, vm: BudgetViewModel) {
    LaunchedEffect(Unit) { if (state.devices == null) vm.loadDevices() }
    val devices = state.devices
    var confirm by remember { mutableStateOf<List<DeviceSummary>?>(null) }
    val own = Ledger.txFileName(state.deviceId, state.month)
    Text(state.deviceId, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
    Text("This device · writes to $own", fontSize = 12.sp, color = EpochColors.Muted)
    if (devices == null) {
        Spacer(Modifier.height(8.dp))
        Text("Looking at the folder…", fontSize = 12.sp, color = EpochColors.Faint)
        return
    }
    val me = devices.firstOrNull { it.isThis }
    if (me != null && me.entries > 0) Text("${plural(me.entries, "entry")} · ${monthsText(me)}", fontSize = 12.sp, color = EpochColors.Muted)
    val others = devices.filter { !it.isThis }
    Spacer(Modifier.height(12.dp))
    if (others.isEmpty()) {
        Text("No other devices have written to this folder.", fontSize = 12.5.sp, color = EpochColors.Muted)
    } else {
        Text("Other devices", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        others.forEach { d -> DeviceRow(d, state.devicesBusy) { confirm = listOf(d) } }
        val old = others.filter { isOldDevice(it) }
        if (old.size >= 2) {
            Spacer(Modifier.height(4.dp))
            SoftButton("Tidy up ${old.size} devices not used in $OLD_DEVICE_DAYS days", Modifier.testTag("tidy-old"), icon = "files") { confirm = old }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "A reinstall used to start a new device, so old ones pile up. Moving one copies its entries into this device's log, then removes its files. Your budget doesn't change.",
            fontSize = 11.5.sp, color = EpochColors.Faint, lineHeight = 16.sp,
        )
    }
    Spacer(Modifier.height(10.dp))
    SoftButton("Check for changes now", icon = "refresh") { vm.reload(); vm.loadDevices() }

    confirm?.let { list -> MoveDialog(list, onDismiss = { confirm = null }) { confirm = null; vm.absorbDevices(list.map { it.device }) } }
}

/** One other device in Settings → Devices, with its Move button. */
@Composable
private fun DeviceRow(d: DeviceSummary, busy: Boolean, onMove: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(EpochColors.Surface2)
            .border(1.dp, EpochColors.Border, RoundedCornerShape(14.dp)).padding(12.dp).testTag("device-${d.device}"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            EIcon(if (d.device.startsWith("android")) "phone" else "laptop", tint = EpochColors.Muted, size = 16.dp)
            Spacer(Modifier.width(8.dp))
            Text(d.device, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
            if (isOldDevice(d)) Pill("Not used lately", null, EpochColors.Muted, EpochColors.Surface3)
        }
        Spacer(Modifier.height(4.dp))
        Text(lastUsedText(d), fontSize = 12.5.sp, color = EpochColors.Text)
        Text(
            listOfNotNull(
                plural(d.entries, "entry"),
                d.authors.takeIf { it.isNotEmpty() }?.let { "by " + it.joinToString(", ") },
                monthsText(d),
                plural(d.files.size, "file"),
            ).joinToString(" · "),
            fontSize = 12.sp, color = EpochColors.Muted, lineHeight = 16.sp,
        )
        Spacer(Modifier.height(8.dp))
        SoftButton(if (busy) "Moving…" else "Move into this device", Modifier.testTag("move-${d.device}"), icon = "files") { if (!busy) onMove() }
    }
}

/** Confirms moving one or more devices into this one, with a warning if any was used recently. */
@Composable
private fun MoveDialog(list: List<DeviceSummary>, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val entries = list.sumOf { it.entries }
    val files = list.sumOf { it.files.size }
    val recent = list.filter { !isOldDevice(it) }
    val bad = list.sumOf { it.malformed }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = EpochColors.Surface,
        icon = { EIcon("files", tint = EpochColors.Accent, size = 26.dp) },
        title = { Text(if (list.size == 1) "Move ${list[0].device} into this device?" else "Move ${list.size} old devices into this device?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("move-dialog")) {
                Text("Copies ${plural(entries, "entry")} into this device's logs, checks they're all there, then deletes ${plural(files, "file")}. Every expense, edit and delete stays in your budget.")
                if (recent.isNotEmpty()) {
                    Text(
                        "${recent.joinToString(", ") { it.device }} was used in the last $OLD_DEVICE_DAYS days. Only move a device you've stopped using. If it's still in use nothing is lost, but it will just start a new file.",
                        color = EpochColors.Amber, fontSize = 13.sp,
                    )
                }
                if (bad > 0) Text("${plural(bad, "unreadable line")} in these files will be left out; they never counted toward the budget.", color = EpochColors.Muted, fontSize = 13.sp)
            }
        },
        confirmButton = { TextButton(onClick = onConfirm, modifier = Modifier.testTag("move-confirm")) { Text("Move", fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
