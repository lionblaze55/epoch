package app.epoch.budget.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.epoch.budget.core.Ledger

@Composable
fun SettingsScreen(state: UiState, vm: BudgetViewModel) {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val appVersion = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
    }
    var author by remember(state.author) { mutableStateOf(state.author) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.switchFolder(uri)
    }
    val own = Ledger.txFileName(state.deviceId, state.month)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Setting("folder", "Budget folder", "The Syncthing folder shared by every device.") {
            Text(state.folderLabel, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            SoftButton("Change folder…", icon = "folderOpen") { picker.launch(null) }
        }
        Setting("user", "Your name", "Shown next to everything you add from this phone.") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = author, onValueChange = { author = it.take(24) }, singleLine = true, modifier = Modifier.weight(1f),
                    leadingIcon = { Avatar(author, 24.dp) }, shape = RoundedCornerShape(14.dp), colors = fieldColors(),
                )
                Spacer(Modifier.width(8.dp))
                PrimaryButton("Save", enabled = author.isNotBlank() && author != state.author, height = 48.dp) { vm.setAuthor(author) }
            }
        }
        Setting("laptop", "This device", "Each device only writes its own log, so Syncthing never has to merge anything.") {
            Text(state.deviceId, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
            Text("Writes to $own", fontSize = 12.sp, color = EpochColors.Muted)
        }
        Setting("files", "Logs this month", Ledger.monthLabel(state.month)) {
            val files = state.view?.files.orEmpty()
            if (files.isEmpty()) Text("No transaction logs yet for this month.", color = EpochColors.Muted, fontSize = 13.sp)
            files.forEach {
                Text(it + if (it == own) "  ← this phone" else "", fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                    color = if (it == own) EpochColors.Accent else EpochColors.Muted)
            }
            Spacer(Modifier.height(10.dp))
            SoftButton("Rescan now", icon = "refresh") { vm.reload() }
        }
        Setting("lock", "Privacy", null) {
            Text(
                "Epoch has no internet permission, no account, no telemetry and no cloud. Your budget is plain JSON in your folder; Syncthing moves it between your devices.",
                fontSize = 13.sp, color = EpochColors.Muted, lineHeight = 19.sp,
            )
        }
        Setting("heart", "Support Epoch", "Version $appVersion") {
            Text(
                "Epoch is free and open source. If it helps your household, you can buy me a coffee on Ko-fi.",
                fontSize = 13.sp, color = EpochColors.Muted, lineHeight = 19.sp,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Opens the browser; Epoch itself still never connects to anything.
                SoftButton("Ko-fi", icon = "coffee") { uriHandler.openUri("https://ko-fi.com/lionblaze55") }
                SoftButton("Help & wiki", icon = "book") { uriHandler.openUri("https://github.com/lionblaze55/epoch/wiki") }
            }
        }
    }
}

@Composable
private fun Setting(icon: String, title: String, hint: String?, content: @Composable () -> Unit) {
    Card {
        Row {
            CatChip(icon, EpochColors.Accent, size = 38.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold)
                if (hint != null) Text(hint, fontSize = 12.sp, color = EpochColors.Muted, lineHeight = 17.sp)
                Spacer(Modifier.height(10.dp))
                content()
            }
        }
    }
}
