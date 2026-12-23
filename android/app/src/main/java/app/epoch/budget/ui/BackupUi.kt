package app.epoch.budget.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.epoch.budget.core.Ledger
import app.epoch.budget.widget.EpochWidget

/** Settings → Backup: save the whole folder as one zip, or bring back what's missing from one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupSetting(vm: BudgetViewModel) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull()
            vm.previewRestore(uri, name)
        }
    }
    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SoftButton("Back up now", Modifier.testTag("backup-now"), icon = "download") { vm.prepareBackup() }
            SoftButton("Restore from a backup", Modifier.testTag("restore-pick"), icon = "upload") {
                runCatching { picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "A backup is one zip with every plan and log. Restoring only puts back what's missing; it never changes or removes what's in the folder now.",
            fontSize = 11.5.sp, color = EpochColors.Faint, lineHeight = 16.sp,
        )
    }
}

/** Confirms a restore, saying exactly what it will add. */
@Composable
fun RestoreDialog(state: UiState, vm: BudgetViewModel) {
    val p = state.pendingRestore ?: return
    val months = p.plan.plans.mapNotNull { Ledger.parsePlanFileName(it.name) }.joinToString(", ") { Ledger.monthLabel(it) }
    AlertDialog(
        onDismissRequest = { vm.cancelRestore() },
        containerColor = EpochColors.Surface,
        icon = { EIcon("upload", tint = EpochColors.Accent, size = 26.dp) },
        title = { Text("Restore from this backup?") },
        text = {
            Text(
                "${p.fileName} has ${restoreSummary(p.plan)}. Entries go into this device's logs" +
                    (if (months.isNotEmpty()) ", and plans come back for $months" else "") +
                    ". Nothing that's in the folder now is changed or removed.",
                modifier = Modifier.testTag("restore-dialog"),
            )
        },
        confirmButton = { TextButton(onClick = { vm.applyRestore() }, modifier = Modifier.testTag("restore-confirm")) { Text("Restore", fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { vm.cancelRestore() }) { Text("Cancel") } },
    )
}

/** Settings → Home screen: how to get to the keypad faster. */
@Composable
fun QuickAddSetting() {
    val context = LocalContext.current
    val manager = AppWidgetManager.getInstance(context)
    Column {
        if (runCatching { manager.isRequestPinAppWidgetSupported }.getOrDefault(false)) {
            SoftButton("Add the widget to your home screen", Modifier.testTag("pin-widget"), icon = "plus") {
                runCatching { manager.requestPinAppWidget(ComponentName(context, EpochWidget::class.java), null, null) }
            }
            Spacer(Modifier.height(8.dp))
        }
        Text(
            "The widget shows what's left this month, and its + opens the keypad. There's also an \"Add expense\" tile you can add to Quick Settings (edit the tiles in the notification shade), and a shortcut when you long-press the Epoch icon.",
            fontSize = 12.sp, color = EpochColors.Muted, lineHeight = 17.sp,
        )
    }
}
