package app.epoch.budget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.epoch.budget.core.Category
import app.epoch.budget.core.CategoryView
import app.epoch.budget.core.Ledger
import app.epoch.budget.core.Plan

private const val UNALLOCATED_ID = "__unallocated__"

/** A plan as donut slices, with the total allocated and the amount left unassigned. */
fun planSlices(plan: Plan): Triple<List<Slice>, Long, Long> {
    val alloc = plan.categories.sumOf { it.allocatedCents }
    val slices = plan.categories.map { Slice(it.id, it.name, it.allocatedCents, hexColor(it.color)) }.toMutableList()
    val unalloc = plan.incomeCents - alloc
    if (unalloc > 0) slices += Slice(UNALLOCATED_ID, "Unallocated", unalloc, hexColor(Ledger.UNALLOCATED_COLOR))
    return Triple(slices, alloc, maxOf(plan.incomeCents, alloc))
}

/** The Plan tab: income, the donut, and an editor for each category. Edits go to the view model's draft and save themselves. */
@Composable
fun PlanScreen(state: UiState, vm: BudgetViewModel) {
    val view = state.view ?: return
    val d = state.draft
    if (view.planError != null) {
        // The plan file exists but can't be parsed yet (Syncthing mid-transfer): never offer to replace it.
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState("hourglass", "Waiting for Syncthing…", "plan-${view.month}.json is still arriving or is damaged. It reloads automatically and nothing will overwrite it.") {
                SoftButton("Check again", icon = "refresh") { vm.reload() }
            }
        }
        return
    }
    if (d == null) {
        // Only before the very first plan: after that, every month runs on the latest plan automatically.
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(
                "pie", "Plan your first month",
                "Split your take-home pay into categories. Start with a common household set, or build your own. " +
                    "After this, every new month uses your plan automatically.",
            ) {
                PrimaryButton("Starter categories", Modifier.fillMaxWidth(), icon = "sparkles") { vm.createPlan(PlanCreateMode.STARTER) }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = { vm.createPlan(PlanCreateMode.BLANK) }) { Text("Blank plan", color = EpochColors.Muted) }
            }
        }
        return
    }
    var selected by remember { mutableStateOf<String?>(null) }
    var confirmRemove by remember { mutableStateOf<Category?>(null) }
    var lookFor by remember { mutableStateOf<String?>(null) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (view.planInherited && view.planSourceMonth != null) {
            item(key = "inherited") { InheritedNote(view.planSourceMonth, view.monthLabel) }
        }
        val missing = Ledger.missingCategories(d, view.missing)
        if (missing.isNotEmpty()) {
            item(key = "missing") {
                MissingNote(missing.map { it.name }, view.month, onAdd = { vm.addMissing(missing) }, onLeave = { vm.leaveOutMissing(missing) })
            }
        }
        item(key = "pie") { PieCard(d, state.privacy, selected, vm) { selected = it } }
        item(key = "head") {
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                EIcon("list", tint = EpochColors.Muted, size = 16.dp)
                Spacer(Modifier.width(8.dp))
                Text("Categories", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Spacer(Modifier.width(8.dp))
                val (icon, text, color) = when (state.planSave) {
                    SaveState.SAVED -> Triple("check", "Saved", EpochColors.Faint)
                    SaveState.DIRTY -> Triple("clock", "Unsaved", EpochColors.Faint)
                    SaveState.SAVING -> Triple("clock", "Saving…", EpochColors.Accent)
                    SaveState.ERROR -> Triple("alert", "Save failed", EpochColors.Red)
                }
                EIcon(icon, tint = color, size = 12.dp)
                Spacer(Modifier.width(3.dp))
                Text(text, fontSize = 12.sp, color = color)
                Spacer(Modifier.weight(1f))
                val due = view.categories.filter { it.fixedRecurring && !it.fixedStamped && it.allocated > 0 }
                if (due.isNotEmpty()) SoftButton("Log bills (${due.size})", icon = "check") { vm.stampFixed(due.map { it.id }) }
            }
        }
        itemsIndexed(d.categories, key = { _, c -> c.id }) { i, c ->
            CategoryEditor(
                cat = c, index = i, count = d.categories.size, incomeCents = d.incomeCents,
                snap = view.categories.firstOrNull { it.id == c.id }, privacy = state.privacy, highlighted = selected == c.id, vm = vm,
                onRemove = { confirmRemove = c },
                onLook = { lookFor = c.id },
            )
        }
        item(key = "add") {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, EpochColors.BorderStrong, RoundedCornerShape(16.dp))
                    .clickable { vm.addCategory() }.padding(14.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                EIcon("plus", tint = EpochColors.Accent, size = 18.dp)
                Spacer(Modifier.width(8.dp))
                Text("Add category", color = EpochColors.Accent, fontWeight = FontWeight.SemiBold)
            }
        }
        item(key = "unalloc") { UnallocatedRow(d, state.privacy) }
        item(key = "hint") {
            Row {
                EIcon("info", tint = EpochColors.Faint, size = 14.dp, modifier = Modifier.padding(top = 2.dp))
                Spacer(Modifier.width(8.dp))
                Text("Tap a category's icon to change its icon and colour. Rollover carries last month's leftover (or overspend) forward. Fixed bills can be logged in one tap each month, and duplicates from other devices are merged.",
                    fontSize = 12.sp, color = EpochColors.Faint, lineHeight = 17.sp)
            }
        }
    }

    confirmRemove?.let { c ->
        val used = view.transactions.count { it.catId == c.id }
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            icon = { EIcon("trash", tint = EpochColors.Red, size = 24.dp) },
            title = { Text("Remove ${c.name}?") },
            text = { Text(if (used > 0) "${plural(used, "transaction")} this month use it. They'll stay, shown as Uncategorized." else "${c.name} has no spending this month.") },
            confirmButton = { TextButton(onClick = { vm.removeCategory(c.id); confirmRemove = null }) { Text("Remove", color = EpochColors.Red, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text("Cancel") } },
            containerColor = EpochColors.Surface,
        )
    }
    lookFor?.let { id ->
        val c = d.categories.firstOrNull { it.id == id }
        if (c == null) lookFor = null else LookDialog(c, onDismiss = { lookFor = null }) { color, icon -> vm.updateCategory(id) { it.copy(color = color, icon = icon) } }
    }
}

/** The Plan tab's donut with its legend. Tapping a slice selects that category. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PieCard(d: Plan, privacy: Boolean, selected: String?, vm: BudgetViewModel, onSelect: (String?) -> Unit) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            EIcon("wallet", tint = EpochColors.Muted, size = 14.dp)
            Spacer(Modifier.width(6.dp))
            Text("Monthly take-home income", fontSize = 12.sp, color = EpochColors.Muted, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp))
        NumberField(
            value = centsToField(d.incomeCents),
            onValue = { t -> parseMoney(t)?.takeIf { it >= 0 }?.let { c -> vm.updateDraft { it.copy(incomeCents = c) } } },
            modifier = Modifier.fillMaxWidth(), prefix = "$", privacy = privacy,
            textStyle = MaterialTheme.typography.titleLarge.copy(fontSize = 26.sp, fontWeight = FontWeight.ExtraBold),
        )
        val (slices, alloc, total) = planSlices(d)
        val unalloc = d.incomeCents - alloc
        val over = unalloc < 0
        val rings = buildList {
            add(Ring(slices, radius = 92.dp, thickness = 28.dp, total = total))
            if (over) add(Ring(listOf(Slice("pad", "", d.incomeCents, Color.Transparent), Slice("__over__", "Over-allocated", -unalloc, EpochColors.Red)),
                radius = 114.dp, thickness = 7.dp, total = alloc, track = false))
        }
        val sel = slices.firstOrNull { it.id == selected }
        val (top, bottom) = when {
            sel != null -> (if (privacy) "$•••" else fmtShort(sel.value)) to sel.label
            over -> (if (privacy) "$•••" else fmtShort(-unalloc)) to "over-allocated"
            d.incomeCents > 0 -> "${Math.round(alloc * 100.0 / d.incomeCents)}%" to "of income planned"
            else -> "—" to "set your income"
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            Donut(rings, 250.dp, top, bottom, centerColor = if (over && sel == null) EpochColors.Red else EpochColors.Text,
                selectedId = selected, onTap = { onSelect(if (it == selected) null else it) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatBox("Planned", "pie", Modifier.weight(1f), sub = if (d.incomeCents > 0) pctText(alloc * 100.0 / d.incomeCents) + "% of income" else null) {
                MoneyText(alloc, privacy, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
            }
            StatBox(if (over) "Over by" else "Unallocated", if (over) "alert" else "wallet", Modifier.weight(1f),
                sub = if (over) "reduce a category" else if (unalloc == 0L && d.incomeCents > 0) "every dollar has a job" else "still to assign") {
                MoneyText(kotlin.math.abs(unalloc), privacy, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (over) EpochColors.Red else if (unalloc == 0L && d.incomeCents > 0) EpochColors.Green else Color.Unspecified)
            }
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            slices.forEach { s ->
                Row(
                    Modifier.clip(RoundedCornerShape(8.dp)).background(if (s.id == selected) EpochColors.Surface3 else EpochColors.Surface2)
                        .clickable { onSelect(if (s.id == selected) null else s.id) }.padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(8.dp).clip(RoundedCornerShape(3.dp)).background(s.color))
                    Spacer(Modifier.width(5.dp))
                    Text(s.label, fontSize = 12.sp, color = if (s.id == selected) EpochColors.Text else EpochColors.Muted)
                }
            }
        }
    }
}

/** One category's editor: icon and colour, name, amount, percentage slider, rollover and fixed switches, move and remove. */
@Composable
private fun CategoryEditor(
    cat: Category, index: Int, count: Int, incomeCents: Long, snap: CategoryView?, privacy: Boolean, highlighted: Boolean,
    vm: BudgetViewModel, onRemove: () -> Unit, onLook: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val pct = if (incomeCents > 0) cat.allocatedCents * 100.0 / incomeCents else 0.0
    val color = hexColor(cat.color)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(if (highlighted) EpochColors.Accent.copy(alpha = 0.06f) else EpochColors.Surface)
            .border(1.dp, if (highlighted) EpochColors.Accent else EpochColors.Border, RoundedCornerShape(18.dp))
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CatChip(Ledger.resolveIcon(cat), color, size = 40.dp, modifier = Modifier.testTag("look-${cat.id}"), onClick = onLook)
            Spacer(Modifier.width(6.dp))
            NameField(cat, vm, Modifier.weight(1f))
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.testTag("more-${cat.id}")) {
                    EIcon("more", tint = EpochColors.Muted, size = 18.dp, contentDescription = "More")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = EpochColors.Surface2) {
                    DropdownMenuItem(text = { Text("Icon & colour") }, leadingIcon = { EIcon("palette", size = 18.dp) }, onClick = { menu = false; onLook() })
                    DropdownMenuItem(text = { Text("Move up") }, leadingIcon = { EIcon("up", size = 18.dp) }, enabled = index > 0, onClick = { menu = false; vm.moveCategory(index, -1) })
                    DropdownMenuItem(text = { Text("Move down") }, leadingIcon = { EIcon("downArrow", size = 18.dp) }, enabled = index < count - 1, onClick = { menu = false; vm.moveCategory(index, 1) })
                    DropdownMenuItem(text = { Text("Remove", color = EpochColors.Red) }, leadingIcon = { EIcon("trash", tint = EpochColors.Red, size = 18.dp) }, onClick = { menu = false; onRemove() })
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(
                value = centsToField(cat.allocatedCents),
                onValue = { t -> parseMoney(t)?.takeIf { it >= 0 }?.let { c -> vm.updateCategory(cat.id) { it.copy(allocatedCents = c) } } },
                modifier = Modifier.weight(1f), prefix = "$", privacy = privacy,
            )
            NumberField(
                value = pctText(pct),
                onValue = { t ->
                    t.replace(",", ".").toDoubleOrNull()?.takeIf { it >= 0 && incomeCents > 0 }?.let { p ->
                        vm.updateCategory(cat.id) { it.copy(allocatedCents = Math.round(incomeCents * p / 100.0)) }
                    }
                },
                modifier = Modifier.width(100.dp), suffix = "%", privacy = privacy, enabled = incomeCents > 0,
            )
        }
        Slider(
            value = pct.coerceIn(0.0, 100.0).toFloat(),
            onValueChange = { p -> vm.updateCategory(cat.id) { it.copy(allocatedCents = Math.round(incomeCents * (Math.round(p * 2) / 2.0) / 100.0)) } },
            valueRange = 0f..100f, enabled = incomeCents > 0,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = color, inactiveTrackColor = EpochColors.Surface3),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TogglePill("Rollover", "repeat", cat.rollover) { on -> vm.updateCategory(cat.id) { it.copy(rollover = on) } }
            TogglePill("Fixed bill", "pin", cat.fixedRecurring) { on -> vm.updateCategory(cat.id) { it.copy(fixedRecurring = on) } }
            Spacer(Modifier.weight(1f))
            if (snap != null && snap.rollover && snap.carry != 0L) {
                EIcon("repeat", tint = if (snap.carry > 0) EpochColors.Green else EpochColors.Red, size = 12.dp)
                Spacer(Modifier.width(3.dp))
                MoneyText(snap.carry, privacy, color = if (snap.carry > 0) EpochColors.Green else EpochColors.Red,
                    style = MaterialTheme.typography.labelMedium)
            }
        }
        if (cat.fixedRecurring) {
            Spacer(Modifier.height(8.dp))
            if (snap?.fixedStamped == true) {
                Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(EpochColors.Green.copy(alpha = 0.1f)).padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EIcon("checkCircle", tint = EpochColors.Green, size = 14.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("Logged this month", color = EpochColors.Green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            } else if (cat.allocatedCents > 0) {
                SoftButton("Log " + if (privacy) "bill" else fmt(cat.allocatedCents), icon = "check") { vm.stampFixed(listOf(cat.id)) }
            }
        }
    }
}

/** A small on/off pill (Rollover, Fixed bill). */
@Composable
private fun TogglePill(label: String, icon: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val fg = if (on) EpochColors.Accent else EpochColors.Faint
    Row(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (on) EpochColors.Accent.copy(alpha = 0.1f) else Color.Transparent)
            .border(1.dp, if (on) EpochColors.Accent.copy(alpha = 0.5f) else EpochColors.BorderStrong, RoundedCornerShape(50))
            .clickable { onChange(!on) }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EIcon(icon, tint = fg, size = 13.dp)
        Spacer(Modifier.width(5.dp))
        Text(label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** The category name box. It keeps its own text while you type so a save doesn't move the cursor. */
@Composable
private fun NameField(cat: Category, vm: BudgetViewModel, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    var text by remember(cat.id) { mutableStateOf(cat.name) }
    LaunchedEffect(cat.name, focused) { if (!focused) text = cat.name }
    TextField(
        value = text,
        onValueChange = { t -> text = t.take(60); vm.updateCategory(cat.id) { it.copy(name = text.ifBlank { "Untitled" }) } },
        modifier = modifier.onFocusChanged { focused = it.isFocused },
        singleLine = true,
        textStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        colors = TextFieldDefaults.colors(
            unfocusedContainerColor = Color.Transparent, focusedContainerColor = EpochColors.Surface2,
            unfocusedIndicatorColor = Color.Transparent, focusedIndicatorColor = EpochColors.Accent,
        ),
    )
}

/** The line showing income that isn't assigned to any category yet (or how far the plan is over income). */
@Composable
private fun UnallocatedRow(d: Plan, privacy: Boolean) {
    val alloc = d.categories.sumOf { it.allocatedCents }
    val un = d.incomeCents - alloc
    val over = un < 0
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (over) EpochColors.Red.copy(alpha = 0.07f) else Color.Transparent)
            .border(1.dp, if (over) EpochColors.Red.copy(alpha = 0.6f) else EpochColors.BorderStrong, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EIcon(if (over) "alert" else "wallet", tint = if (over) EpochColors.Red else EpochColors.Muted, size = 18.dp)
        Spacer(Modifier.width(10.dp))
        Text(if (over) "Over-allocated" else "Unallocated", Modifier.weight(1f), color = if (over) EpochColors.Red else EpochColors.Muted, fontWeight = FontWeight.SemiBold)
        MoneyText(kotlin.math.abs(un), privacy, color = if (over) EpochColors.Red else EpochColors.Text, fontWeight = FontWeight.Bold)
    }
}

/** Icon + colour picker (same 52 icons and palette as the web app). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LookDialog(cat: Category, onDismiss: () -> Unit, onChange: (color: String, icon: String) -> Unit) {
    val key = Ledger.resolveIcon(cat)
    val color = hexColor(cat.color)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = EpochColors.Surface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CatChip(key, color, size = 44.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(cat.name, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(if (cat.icon.isNotEmpty()) "Custom icon" else "Picked automatically from the name", fontSize = 12.sp, color = EpochColors.Muted)
                }
            }
        },
        text = {
            Column {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Ledger.PALETTE.forEach { hex ->
                        Box(
                            Modifier.testTag("color-$hex").size(30.dp).clip(CircleShape).background(hexColor(hex))
                                .border(2.5.dp, if (hex.equals(cat.color, true)) Color.White else Color.Transparent, CircleShape)
                                .clickable { onChange(hex, cat.icon) },
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(EpochColors.Border))
                Spacer(Modifier.height(14.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), maxItemsInEachRow = 6) {
                    IconRes.CATEGORY.forEach { k ->
                        val sel = k == key
                        Box(
                            Modifier.testTag("icon-$k").size(38.dp).clip(RoundedCornerShape(11.dp))
                                .background(if (sel) color.copy(alpha = 0.16f) else EpochColors.Surface2)
                                .border(1.dp, if (sel) color else Color.Transparent, RoundedCornerShape(11.dp))
                                .clickable { onChange(cat.color, k) },
                            contentAlignment = Alignment.Center,
                        ) { EIcon(k, tint = if (sel) color else EpochColors.Muted, size = 18.dp) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done", fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { onChange(cat.color, "") }) { Text("Auto icon", color = EpochColors.Muted) } },
    )
}

/** Shown when last month has categories this month's own plan doesn't, with a button to bring them in. */
@Composable
private fun MissingNote(names: List<String>, month: String, onAdd: () -> Unit, onLeave: () -> Unit) {
    val last = Ledger.monthLabel(Ledger.prevMonth(month)).substringBefore(' ')
    val now = Ledger.monthLabel(month).substringBefore(' ')
    val one = names.size == 1
    Column(
        Modifier.fillMaxWidth().testTag("plan-missing").clip(RoundedCornerShape(14.dp))
            .background(EpochColors.Amber.copy(alpha = 0.10f)).padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            if (one) "1 category from $last isn't in $now" else "${names.size} categories from $last aren't in $now",
            fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
        )
        Text(names.joinToString(", "), Modifier.padding(top = 2.dp, bottom = 8.dp), color = EpochColors.Muted, fontSize = 13.sp, lineHeight = 18.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            SoftButton(if (one) "Add it" else "Add them", icon = "plus") { onAdd() }
            Spacer(Modifier.width(6.dp))
            TextButton(onClick = onLeave) { Text("Leave out", color = EpochColors.Muted) }
        }
    }
}

/** Explains a month that runs on an earlier month's plan, which is how new months work. */
@Composable
private fun InheritedNote(sourceMonth: String, monthLabel: String) {
    val name = monthLabel.substringBefore(' ')
    Row(
        Modifier
            .fillMaxWidth()
            .testTag("plan-inherited")
            .clip(RoundedCornerShape(14.dp))
            .background(EpochColors.Accent.copy(alpha = 0.09f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        EIcon("repeat", tint = EpochColors.Accent, size = 16.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = EpochColors.Text)) {
                    append("Using your plan from ${Ledger.monthLabel(sourceMonth)}. ")
                }
                append("Change anything here and $name keeps its own version, which later months then follow. Leave it alone and nothing changes.")
            },
            fontSize = 13.sp, lineHeight = 19.sp, color = Color(0xFFC9CFF5),
        )
    }
}
