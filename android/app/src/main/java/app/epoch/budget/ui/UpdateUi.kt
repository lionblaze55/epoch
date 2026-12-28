package app.epoch.budget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.epoch.budget.data.ReleaseInfo
import app.epoch.budget.data.UpdateChecker
import app.epoch.budget.data.UpdateResult

/**
 * Shown on launch when GitHub has a newer version: what's new, and Download / Later / Don't show again.
 * "Don't show again" turns the popup off; it comes back only from Settings → Updates.
 */
@Composable
fun UpdatePopup(update: UpdateResult, vm: BudgetViewModel) {
    val latest = update.latest ?: return
    val uri = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = { vm.dismissUpdatePopup() },
        icon = { EIcon("download", tint = EpochColors.Accent, size = 26.dp) },
        title = { Text("Epoch ${latest.version} is available") },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()).testTag("update-popup")) {
                Text("You have ${update.current}. Here's what's new:", color = EpochColors.Muted, fontSize = 13.5.sp)
                Spacer(Modifier.padding(top = 10.dp))
                Changelog(update.newer)
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.dismissUpdatePopup(); uri.openUri(latest.apkUrl ?: latest.pageUrl) }, modifier = Modifier.testTag("update-download")) {
                Text("Download", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { vm.setUpdatePopup(false) }, modifier = Modifier.testTag("update-never")) {
                    Text("Don't show again", color = EpochColors.Muted)
                }
                TextButton(onClick = { vm.dismissUpdatePopup() }, modifier = Modifier.testTag("update-later")) { Text("Later") }
            }
        },
        containerColor = EpochColors.Surface,
    )
}

/** The changelog for each newer version, newest first, as GitHub has it. */
@Composable
fun Changelog(releases: List<ReleaseInfo>) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        releases.forEach { r ->
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("Version ${r.version}", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = EpochColors.Text)
                MarkdownLines(r.notes.ifBlank { "No notes for this version." })
            }
        }
    }
}

/** Just enough Markdown for changelogs: headings, "- " bullets, **bold**, `code` and [links](...). */
@Composable
private fun MarkdownLines(md: String) {
    md.lines().map { it.trimEnd() }.filter { it.isNotBlank() }.forEach { line ->
        val t = line.trimStart()
        when {
            t.startsWith("#") -> Text(inline(t.trimStart('#').trim()), fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, color = EpochColors.Text)
            t.startsWith("- ") || t.startsWith("* ") -> Row(verticalAlignment = Alignment.Top) {
                Text("•", color = EpochColors.Accent, fontSize = 13.sp)
                Spacer(Modifier.width(8.dp))
                Text(inline(t.substring(2)), fontSize = 13.sp, lineHeight = 18.sp, color = EpochColors.Muted)
            }
            else -> Text(inline(t), fontSize = 13.sp, lineHeight = 18.sp, color = EpochColors.Muted)
        }
    }
}

private val INLINE = Regex("""\*\*(.+?)\*\*|`([^`]+)`|\[([^\]]+)\]\([^)]+\)""")

/** Turns the inline Markdown in a changelog line (**bold**, `code`, [links](url)) into styled text. */
private fun inline(text: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    for (m in INLINE.findAll(text)) {
        append(text.substring(i, m.range.first))
        val (bold, code, link) = m.destructured
        when {
            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = EpochColors.Text)) { append(bold) }
            code.isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(code) }
            else -> append(link)
        }
        i = m.range.last + 1
    }
    append(text.substring(i))
}

/** Settings → Updates: the version, a status line, Check now, and the two switches. */
@Composable
fun UpdatesSetting(state: UiState, vm: BudgetViewModel) {
    val uri = LocalUriHandler.current
    val u = state.update
    val latest = u?.latest
    Text("Version ${state.appVersion}", fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("updates-version"))
    Text(
        when {
            state.updateChecking -> "Checking GitHub…"
            state.updateError != null -> state.updateError
            latest != null -> "Version ${latest.version} is available."
            u != null -> "You're on the latest version."
            else -> if (state.updateCheckOn) "Not checked yet." else "Automatic checks are off."
        },
        fontSize = 12.5.sp, color = if (state.updateError != null) EpochColors.Red else if (latest != null) EpochColors.Accent else EpochColors.Muted,
    )
    Spacer(Modifier.padding(top = 10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (latest != null) {
            PrimaryButton("Download", Modifier.weight(1f), icon = "download", height = 46.dp) { uri.openUri(latest.apkUrl ?: latest.pageUrl) }
        }
        SoftButton(if (state.updateChecking) "Checking…" else "Check now", Modifier.then(if (latest == null) Modifier else Modifier.weight(0.7f)).testTag("update-check-now"), icon = "refresh", height = 46.dp) { vm.checkForUpdates() }
    }
    if (u != null && u.available) {
        Spacer(Modifier.padding(top = 12.dp))
        Text("What's new", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Spacer(Modifier.padding(top = 6.dp))
        Changelog(u.newer)
    }
    Spacer(Modifier.padding(top = 12.dp))
    SwitchRow("Check for updates automatically", "When Epoch opens, it asks GitHub if there's a newer version. Nothing about your budget is sent.",
        state.updateCheckOn, Modifier.testTag("switch-update-check")) { vm.setUpdateCheck(it) }
    SwitchRow("Show a popup when an update is available", "Off after \"Don't show again\". Updates still appear here.",
        state.updatePopupOn, Modifier.testTag("switch-update-popup")) { vm.setUpdatePopup(it) }
    Spacer(Modifier.padding(top = 4.dp))
    Text("All releases on GitHub", color = EpochColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clickable { uri.openUri(UpdateChecker.RELEASES_PAGE) }.padding(vertical = 4.dp))
}

/** A setting with a title, a short explanation and a switch. */
@Composable
fun SwitchRow(title: String, hint: String, checked: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    Row(modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(hint, fontSize = 12.sp, lineHeight = 16.sp, color = EpochColors.Muted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = EpochColors.Accent, uncheckedTrackColor = EpochColors.Surface3, uncheckedBorderColor = EpochColors.BorderStrong),
        )
    }
}
