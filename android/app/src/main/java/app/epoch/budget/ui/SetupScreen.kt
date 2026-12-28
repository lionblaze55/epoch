package app.epoch.budget.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** First-run setup: pick the budget folder, enter your name. */
@Composable
fun SetupScreen(state: UiState, vm: BudgetViewModel) {
    var author by rememberSaveable { mutableStateOf(state.author) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.onFolderPicked(uri)
    }
    // Surface supplies the light content colour; without it text would default to black.
    Surface(Modifier.fillMaxSize(), color = EpochColors.Bg, contentColor = EpochColors.Text) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.radialGradient(listOf(EpochColors.Accent.copy(alpha = 0.16f), EpochColors.Bg), center = Offset(0f, 0f), radius = 1400f))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding(),
        ) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LogoMark(48.dp)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("Epoch", fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp)
                        Text("Your household budget, in sync.", color = EpochColors.Muted, fontSize = 14.sp)
                    }
                }
                Text("Plain files in a folder you sync with Syncthing. No account, no cloud, nothing leaves your devices.",
                    color = EpochColors.Muted, lineHeight = 20.sp)
                Spacer(Modifier.height(4.dp))
                Step("folder", "Pick your Syncthing budget folder", "Choose the folder Syncthing shares with your other devices, e.g. Syncthing/Budget.") {
                    SoftButton(if (state.pendingFolder == null) "Choose folder…" else "Choose a different folder…", icon = "folderOpen") { picker.launch(null) }
                    state.pendingFolder?.let { p ->
                        Spacer(Modifier.height(10.dp))
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(EpochColors.Surface2)
                                .border(1.dp, EpochColors.Border, RoundedCornerShape(12.dp)).padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            EIcon("checkCircle", tint = EpochColors.Green, size = 18.dp)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(p.label, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text(
                                    if (p.planFiles + p.txFiles > 0) "Found ${plural(p.planFiles, "plan")} and ${plural(p.txFiles, "log")}" else "Empty folder: a fresh budget starts here",
                                    fontSize = 12.sp, color = EpochColors.Muted,
                                )
                            }
                        }
                    }
                }
                Step("user", "Who's logging on this phone?", "Shown next to everything you add, so the household can see who bought what.") {
                    OutlinedTextField(
                        value = author, onValueChange = { author = it.take(24) }, singleLine = true,
                        placeholder = { Text("e.g. Sam, Wife, Husband", color = EpochColors.Faint) },
                        leadingIcon = if (author.isNotBlank()) ({ Avatar(author, 24.dp) }) else null,
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = fieldColors(),
                    )
                }
                state.setupError?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        EIcon("alert", tint = EpochColors.Red, size = 16.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(it, color = EpochColors.Red, fontSize = 13.sp)
                    }
                }
                PrimaryButton("Start budgeting", Modifier.fillMaxWidth(), enabled = state.pendingFolder != null && author.isNotBlank(), height = 54.dp) {
                    vm.completeSetup(author)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EIcon("lock", tint = EpochColors.Faint, size = 14.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Your budget never leaves your devices. Syncthing moves the files.", color = EpochColors.Faint, fontSize = 12.sp)
                }
            }
        }
    }
}

/** One numbered step on the setup screen. */
@Composable
private fun Step(icon: String, title: String, hint: String, content: @Composable () -> Unit) {
    Card {
        Row {
            CatChip(icon, EpochColors.Accent, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(hint, color = EpochColors.Muted, fontSize = 12.5.sp, lineHeight = 17.sp)
                Spacer(Modifier.height(12.dp))
                content()
            }
        }
    }
}
