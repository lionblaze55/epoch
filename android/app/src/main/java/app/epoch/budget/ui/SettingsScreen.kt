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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.epoch.budget.core.Ledger

/** The Settings tab: a list of sections, each built with Setting(...). To add a section, add a Setting line here and put its content in its own composable. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(state: UiState, vm: BudgetViewModel) {
    val uriHandler = LocalUriHandler.current
    var author by remember(state.author) { mutableStateOf(state.author) }
    var newPerson by remember { mutableStateOf("") }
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
        Setting("users", "People", "Everyone you can log spending for. Anyone who has logged something shows up here on their own.") {
            val inLogs = state.view?.people.orEmpty()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                state.people.forEach { n ->
                    val removable = n in state.extraPeople && n !in inLogs && n != state.author
                    PersonChip(n, false, label = (if (n == state.author) "$n (you)" else n) + if (removable) "  ✕" else "") {
                        if (removable) vm.removePerson(n)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newPerson, onValueChange = { newPerson = it.take(24) }, singleLine = true, modifier = Modifier.weight(1f),
                    placeholder = { Text("Name", color = EpochColors.Faint) }, shape = RoundedCornerShape(14.dp), colors = fieldColors(),
                )
                Spacer(Modifier.width(8.dp))
                SoftButton("Add person", icon = "userPlus") { vm.addPerson(newPerson); newPerson = "" }
            }
        }
        Setting("laptop", "Devices", "Each device writes only its own log, so two devices never edit the same file and Syncthing never has to merge anything.") {
            DevicesSetting(state, vm)
        }
        Setting("bolt", "Home screen", "Faster ways to add an expense.") { QuickAddSetting() }
        Setting("archive", "Backup", "Syncthing copies changes everywhere, including mistakes, so it isn't a backup. Save a copy of the folder now and then.") { BackupSetting(vm) }
        Setting("sheet", "Export", "Save your spending as CSV files for a spreadsheet.") { ExportSetting(state, vm) }
        Setting("lock", "Privacy", null) {
            Text(
                "Epoch has no account, no telemetry and no cloud. Its only connection is the update check, which you can turn off under Updates. Your budget is plain JSON in your folder; Syncthing moves it between your devices.",
                fontSize = 13.sp, color = EpochColors.Muted, lineHeight = 19.sp,
            )
        }
        Setting("download", "Updates", null) { UpdatesSetting(state, vm) }
        Setting("heart", "Support Epoch", null) {
            Text(
                "Epoch is free and open source. If it helps your household, you can buy me a coffee on Ko-fi.",
                fontSize = 13.sp, color = EpochColors.Muted, lineHeight = 19.sp,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Opens the browser.
                SoftButton("Ko-fi", icon = "coffee") { uriHandler.openUri("https://ko-fi.com/lionblaze55") }
                SoftButton("Help & wiki", icon = "book") { uriHandler.openUri("https://lionblaze55.github.io/epoch/wiki/") }
            }
        }
    }
}

/** One Settings section: icon, title, optional hint, then its content. */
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
