package app.epoch.budget.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.epoch.budget.core.Ledger
import app.epoch.budget.core.MonthView
import app.epoch.budget.core.TxView
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** The Activity tab: the month's total, search, person and category filters, and the list of entries by day. */
@Composable
fun ActivityScreen(state: UiState, vm: BudgetViewModel) {
    val view = state.view ?: return
    val privacy = state.privacy
    // The filters live in the view model so Insights' "See all" links can open Activity already filtered.
    val filterCat = state.activityCat.ifEmpty { null }
    val filterAuthor = state.activityPerson.ifEmpty { null }
    var query by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<TxView?>(null) }
    var deleting by remember { mutableStateOf<TxView?>(null) }

    val q = query.trim().lowercase()
    val all = remember(view) { Ledger.monthEntries(view) }
    val list = all.filter {
        (filterCat == null || it.catId == filterCat) && (filterAuthor == null || it.author == filterAuthor) &&
            (q.isEmpty() || it.note.lowercase().contains(q) || it.catName.lowercase().contains(q))
    }
    // Spending and income are never added together: the big number is spending, with income beside it.
    val days = list.groupBy { it.date }
    val got = list.filter { it.income }.sumOf { it.amountCents }
    val onlyIncome = list.isNotEmpty() && list.all { it.income }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item(key = "head") {
                Column {
                    Row(verticalAlignment = Alignment.Bottom) {
                        val big = MaterialTheme.typography.headlineLarge.copy(fontSize = 30.sp)
                        if (onlyIncome) MoneyText(got, privacy, style = big, color = EpochColors.Green, plus = true)
                        else MoneyText(list.filter { !it.income }.sumOf { it.amountCents }, privacy, style = big)
                        Spacer(Modifier.width(10.dp))
                        Text(plural(list.size, "transaction") + if (list.size != all.size) " (filtered)" else "",
                            color = EpochColors.Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 5.dp))
                    }
                    if (got != 0L && !onlyIncome) Row(Modifier.testTag("came-in"), verticalAlignment = Alignment.CenterVertically) {
                        MoneyText(got, privacy, color = EpochColors.Green, fontWeight = FontWeight.SemiBold, plus = true)
                        Text(" came in", color = EpochColors.Muted, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Search notes and categories", color = EpochColors.Faint) },
                        leadingIcon = { EIcon("search", tint = EpochColors.Faint, size = 18.dp) },
                        shape = RoundedCornerShape(14.dp), colors = fieldColors(),
                    )
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { Chip("Everyone", filterAuthor == null, null) { vm.setActivityPerson("") } }
                        items(view.authors.let { if (filterAuthor != null && filterAuthor !in it) it + filterAuthor else it }, key = { "a-$it" }) { a ->
                            Chip(a, filterAuthor == a, { Avatar(a, 20.dp) }) { vm.setActivityPerson(if (filterAuthor == a) "" else a) }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    val catOptions = LinkedHashMap<String, Pair<String, Pair<String, String>>>()
                    if (view.income.isNotEmpty() || filterCat == Ledger.INCOME_ID) catOptions[Ledger.INCOME_ID] = "Income" to (Ledger.INCOME_ICON to Ledger.INCOME_COLOR)
                    view.categories.forEach { catOptions[it.id] = it.name to (it.icon to it.color) }
                    view.transactions.forEach { if (it.catId !in catOptions) catOptions[it.catId] = it.catName to (it.catIcon to it.catColor) }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(catOptions.entries.toList(), key = { "f-" + it.key }) { (id, v) ->
                            Chip(v.first, filterCat == id, { CatChip(v.second.first, hexColor(v.second.second), size = 22.dp) }) {
                                vm.setActivityCat(if (filterCat == id) "" else id)
                            }
                        }
                    }
                }
            }
            if (list.isEmpty()) {
                item(key = "empty") {
                    EmptyState(if (all.isEmpty()) "list" else "search",
                        if (all.isEmpty()) "Nothing here yet" else "No matches",
                        if (all.isEmpty()) "Everything added from any device shows up here." else "Try a different search or filter.")
                }
            }
            var lastDate: String? = null
            list.forEach { t ->
                if (t.date != lastDate) {
                    lastDate = t.date
                    val label = if (t.date == view.today) "Today" else LocalDate.parse(t.date).format(DateTimeFormatter.ofPattern("EEEE, MMM d"))
                    item(key = "d-" + t.date) {
                        Row(Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(label.uppercase(), fontSize = 11.sp, color = EpochColors.Faint, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                            Spacer(Modifier.weight(1f))
                            val (came, spent) = days.getValue(t.date).partition { it.income }
                            if (came.isNotEmpty()) MoneyText(came.sumOf { it.amountCents }, privacy, color = EpochColors.Green, style = MaterialTheme.typography.labelSmall, plus = true)
                            if (came.isNotEmpty() && spent.isNotEmpty()) Spacer(Modifier.width(8.dp))
                            if (spent.isNotEmpty()) MoneyText(spent.sumOf { it.amountCents }, privacy, color = EpochColors.Faint, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                item(key = "t-" + t.id) { TxLine(t, privacy, onEdit = { editing = t }, onDelete = { deleting = t }) }
            }
        }

        editing?.let { t ->
            EditSheet(t, view, state.people, privacy, onDismiss = { editing = null }, onDelete = { deleting = t }) { date, cat, cents, note, who ->
                vm.editTransaction(t, date, cat, cents, note, who)
                editing = null
            }
        }
    }

    deleting?.let { t ->
        DeleteTxDialog(
            t, privacy,
            onConfirm = {
                vm.deleteTransaction(t)
                deleting = null
                if (editing?.id == t.id) editing = null
            },
            onDismiss = { deleting = null },
        )
    }
}

/**
 * Asks before deleting, showing exactly what will go and warning that it's removed on every device.
 * Cancel is the default-looking choice; afterwards the confirmation offers Undo.
 */
@Composable
private fun DeleteTxDialog(t: TxView, privacy: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val whenText = LocalDate.parse(t.date).format(DateTimeFormatter.ofPattern("EEE, MMM d"))
    val details = buildString {
        if (t.note.isNotEmpty()) append(t.catName).append(" · ")
        append(whenText)
        if (t.author.isNotEmpty()) append(" · added by ").append(t.author)
    }
    val what = if (t.income) "income" else "transaction"
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { EIcon("trash", tint = EpochColors.Red, size = 24.dp) },
        title = { Text("Delete this $what?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("This will delete:", color = EpochColors.Muted, fontSize = 14.sp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(EpochColors.Surface2)
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CatChip(t.catIcon, hexColor(t.catColor), size = 34.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.note.ifEmpty { t.catName }, color = EpochColors.Text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(details, color = EpochColors.Muted, fontSize = 12.5.sp, lineHeight = 17.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    MoneyText(t.amountCents, privacy, color = if (t.income) EpochColors.Green else EpochColors.Text, style = MaterialTheme.typography.titleSmall, plus = t.income)
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(EpochColors.Red.copy(alpha = 0.10f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    EIcon("alert", tint = EpochColors.Red, size = 16.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "It will be removed on every device that shares this budget. You can undo it for a few seconds afterwards.",
                        color = Color(0xFFFCA5A5), fontSize = 13.5.sp, lineHeight = 19.sp,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag("confirm-delete")) {
                Text("Delete $what", color = EpochColors.Red, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        containerColor = EpochColors.Surface,
    )
}

/** A filter chip. */
@Composable
fun Chip(label: String, selected: Boolean, leading: (@Composable () -> Unit)?, onClick: () -> Unit) {
    Row(
        Modifier
            .testTag("chip-$label")
            .clip(RoundedCornerShape(50))
            .background(if (selected) EpochColors.Accent.copy(alpha = 0.14f) else EpochColors.Surface2)
            .border(1.dp, if (selected) EpochColors.Accent else EpochColors.BorderStrong, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(start = if (leading != null) 5.dp else 12.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) { leading(); Spacer(Modifier.width(6.dp)) }
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (selected) EpochColors.Text else EpochColors.Muted, maxLines = 1)
    }
}

/**
 * Bottom-sheet editor drawn in the main window (no separate dialog window), so the keyboard,
 * back gesture and screenshots all behave. Appends an `edit` event, or delete + add on a month move.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun EditSheet(
    tx: TxView,
    view: MonthView,
    people: List<String>,
    privacy: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onSave: (date: String, catId: String, amountCents: Long, note: String, person: String) -> Unit,
) {
    var who by remember { mutableStateOf(tx.author) }
    val names = if (tx.author.isNotEmpty() && tx.author !in people) people + tx.author else people
    var amount by remember { mutableStateOf(centsToField(tx.amountCents)) }
    var note by remember { mutableStateOf(tx.note) }
    var date by remember { mutableStateOf(tx.date) }
    var catId by remember { mutableStateOf(tx.catId) }
    var showDate by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = onDismiss)

    /** A category choice in the edit sheet. */
    data class Opt(val id: String, val name: String, val icon: String, val color: String)
    val options = ArrayList<Opt>()
    if (view.plan != null) view.categories.forEach { options += Opt(it.id, it.name, it.icon, it.color) }
    else view.jotCategories.forEach { options += Opt(it.id, it.name, it.icon, it.color) }
    if (options.none { it.id == tx.catId }) options += Opt(tx.catId, tx.catName + " (not in plan)", tx.catIcon, tx.catColor)

    Box(
        Modifier.fillMaxSize().background(Color(0xA6040609))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(EpochColors.Surface)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).width(40.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(EpochColors.BorderStrong))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(EpochColors.Accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                    EIcon("edit", tint = EpochColors.Accent, size = 18.dp)
                }
                Spacer(Modifier.width(10.dp))
                Text(if (tx.income) "Edit income" else "Edit transaction", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            OutlinedTextField(
                value = amount, onValueChange = { amount = it }, label = { Text("Amount") }, singleLine = true,
                prefix = { Text("$", color = EpochColors.Faint) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                visualTransformation = if (privacy) PrivacyMask else VisualTransformation.None,
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = fieldColors(),
            )
            if (!tx.income) {
                Text("Category", fontSize = 12.sp, color = EpochColors.Muted, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    options.forEach { o ->
                        Chip(o.name, o.id == catId, { CatChip(o.icon, hexColor(o.color), size = 22.dp) }) { catId = o.id }
                    }
                }
            }
            if (names.size >= 2) {
                Text(if (tx.income) "Who received it" else "Who spent it", fontSize = 12.sp, color = EpochColors.Muted, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    names.forEach { n -> PersonChip(n, n == who, Modifier.testTag("edit-who-$n")) { who = n } }
                }
            }
            OutlinedTextField(
                value = note, onValueChange = { note = it.take(200) }, label = { Text("Note") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = fieldColors(),
            )
            SoftButton("Date: " + LocalDate.parse(date).format(DateTimeFormatter.ofPattern("EEE, MMM d yyyy")), icon = "calendar") { showDate = true }
            if (Ledger.monthOfDate(date) != Ledger.monthOfDate(tx.date)) {
                Text("This moves it to ${Ledger.monthLabel(Ledger.monthOfDate(date))}.", fontSize = 12.sp, color = EpochColors.Amber)
            }
            error?.let { Text(it, color = EpochColors.Red, fontSize = 13.sp) }
            Text("Changes show up on every device that shares this budget.", fontSize = 11.5.sp, color = EpochColors.Faint)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SoftButton("Delete", Modifier.testTag("edit-delete"), icon = "trash", tint = EpochColors.Red, height = 46.dp) { onDelete() }
                SoftButton("Cancel", Modifier.weight(1f), height = 46.dp) { onDismiss() }
                PrimaryButton("Save changes", Modifier.weight(2f), icon = "check", height = 46.dp) {
                    val cents = parseMoney(amount)
                    when {
                        cents == null || cents == 0L -> error = "Enter a non-zero amount"
                        tx.income && cents < 0 -> error = "Income has to be more than zero"
                        !Ledger.isValidDate(date) -> error = "Pick a valid date"
                        else -> onSave(date, catId, cents, note, who)
                    }
                }
            }
        }
    }

    if (showDate) {
        val st = rememberDatePickerState(initialSelectedDateMillis = LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = {
                    st.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString() }
                    showDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text("Cancel") } },
        ) { DatePicker(state = st) }
    }
}
