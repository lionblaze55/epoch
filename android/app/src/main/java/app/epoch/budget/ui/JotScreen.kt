package app.epoch.budget.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.epoch.budget.core.Ledger
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Keypad editing rules, identical to the web Quick add panel. */
object JotInput {
    private const val OPS = "+−×÷"
    private val OPERATOR = Regex("[+−×÷()]")

    /** Applies one keypad key to what's typed so far, following the typing rules (no two operators in a row, one decimal point per number, at most two decimals). */
    fun apply(expr: String, k: String): String {
        var e = expr
        val last = e.lastOrNull()
        val seg = e.split(OPERATOR).last()
        when {
            k == "C" -> e = ""
            k == "⌫" -> e = e.dropLast(1)
            k in listOf("+", "−", "×", "÷") -> {
                if (e.isEmpty() || last == '(') { if (k == "−") e += k }
                else if (last != null && OPS.contains(last)) e = e.dropLast(1) + k
                else e += k
            }
            k == "." -> if (!seg.contains('.') && last != ')') e += if (seg.isEmpty()) "0." else "."
            else -> {
                if (last == ')') return expr
                val dec = seg.split('.').getOrNull(1)
                if (seg.contains('.') && dec != null && dec.length + k.length > 2) return expr
                if (seg == "0") e = e.dropLast(1)
                e += k
            }
        }
        return e.take(48)
    }

    /** True if the text is a sum rather than a single number (a leading minus doesn't count). */
    fun hasOperator(e: String) = OPERATOR.containsMatchIn(e.removePrefix("−"))
}

/** The Add tab: the amount display, category tiles, note and date, the keypad and the save button. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun JotScreen(state: UiState, vm: BudgetViewModel) {
    val view = LocalView.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var expr by rememberSaveable { mutableStateOf("") }
    var catId by rememberSaveable { mutableStateOf<String?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(Ledger.localDateIso()) }
    var showDate by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var pulse by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var showBills by rememberSaveable { mutableStateOf(false) }
    // The Expense / Income switch. Income (a gift, a side job) has no category; saving goes back to Expense.
    var income by rememberSaveable { mutableStateOf(false) }

    val mv = state.view
    val cats = mv?.jotCategories.orEmpty()
    val byId = mv?.categories?.associateBy { it.id }.orEmpty()
    if (catId != null && cats.none { it.id == catId }) catId = null
    val selected = cats.firstOrNull { it.id == catId }

    var canUndo by remember { mutableStateOf(false) }
    LaunchedEffect(flash) { if (flash != null) { delay(if (canUndo) 7000 else 2600); flash = null; canUndo = false } }
    var pulseOn by remember { mutableStateOf(false) }
    LaunchedEffect(pulse) { if (pulse > 0) { pulseOn = true; delay(700); pulseOn = false } }
    val borderColor by animateColorAsState(if (pulseOn) EpochColors.Green else EpochColors.Border, tween(220), label = "border")

    // Typing a note opens the phone's keyboard on top of our keypad. Everything else on this screen gives
    // the keypad back by taking focus away from the note: tapping the amount, a category, the date or an
    // empty spot, and Done on the keyboard. Hiding the keyboard with Back does it too; otherwise the note
    // would keep the cursor and the keyboard would pop up again after the next menu or dialog.
    val noteFocus = remember { MutableInteractionSource() }
    val writingNote by noteFocus.collectIsFocusedAsState()
    val keyboardUp = WindowInsets.isImeVisible
    var keyboardWasUp by remember { mutableStateOf(false) }
    LaunchedEffect(keyboardUp) {
        if (keyboardWasUp && !keyboardUp) focus.clearFocus()
        keyboardWasUp = keyboardUp
    }

    val value = Ledger.evalExpression(expr)
    val refund = !income && value != null && value < 0

    /** Takes an error message ("Pick a category") down once the person does something about it. */
    fun clearError() { if (flash?.second == true) flash = null }

    /** Checks what's entered and saves it as a new entry. */
    fun save() {
        if (saving) return
        val v = Ledger.evalExpression(expr)
        val err = when {
            v == null || Ledger.toCents(v) == 0L -> "Enter an amount"
            income && v < 0 -> "Income has to be more than zero"
            !income && selected == null -> "Pick a category"
            else -> null
        }
        if (err != null) { focus.clearFocus(); Haptics.reject(view); canUndo = false; flash = err to true; return }
        val cents = Ledger.toCents(v!!)
        val cat = if (income) null else selected
        saving = true
        scope.launch {
            val who = state.actingAs.takeIf { it.isNotEmpty() && it != state.author }
            val res = vm.addTransaction(date, cat?.id, cents, note, who)
            saving = false
            if (res == null) {
                Haptics.confirm(view)
                pulse++
                val m = Ledger.monthOfDate(date)
                flash = ("Added " + (if (state.privacy) "" else fmt(cents) + " ") + (if (cat == null) "income" else "to " + cat.name) + (if (who != null) " for $who" else "") +
                    (if (m != state.month) " (${Ledger.monthLabel(m)})" else "")) to false
                canUndo = true
                expr = ""; note = ""; catId = null; date = Ledger.localDateIso(); income = false
                focus.clearFocus()
            } else {
                Haptics.reject(view)
                canUndo = false
                flash = res to true
            }
        }
    }

    Column(
        Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { focus.clearFocus() } }.padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // ── amount ──
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(EpochColors.Surface)
                .border(1.5.dp, borderColor, RoundedCornerShape(20.dp))
                .clickable(enabled = writingNote, onClickLabel = "Show the keypad") { focus.clearFocus() }
                .testTag("jot-amount")
                .padding(horizontal = 16.dp, vertical = 9.dp),
            horizontalAlignment = Alignment.End,
        ) {
            // The top line: the Expense / Income switch, and the sum being typed. While the keyboard hides the
            // keypad, and there's no amount yet, it says how to get back instead.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Segmented(listOf("Expense", "Income"), if (income) 1 else 0, tall = true) { focus.clearFocus(); Haptics.tap(view); clearError(); income = it == 1 }
                Spacer(Modifier.width(10.dp))
                if (writingNote && expr.isEmpty()) Text(
                    "Tap to enter the amount", Modifier.weight(1f), textAlign = TextAlign.End,
                    color = EpochColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                )
                else Text(
                    if (JotInput.hasOperator(expr)) expr else " ", Modifier.weight(1f), textAlign = TextAlign.End,
                    color = EpochColors.Muted, fontFamily = FontFamily.Monospace, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            val main = when {
                expr.isEmpty() -> "$0.00"
                value == null -> expr
                else -> (if (income && value > 0) "+" else "") + fmt(Ledger.toCents(value))
            }
            Text(
                main, fontSize = 36.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.1).sp, maxLines = 1, lineHeight = 40.sp,
                color = when {
                    expr.isEmpty() || value == null -> EpochColors.Faint
                    refund || (income && value > 0) -> EpochColors.Green
                    else -> EpochColors.Text
                },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                val f = flash
                if (f != null) {
                    EIcon(if (f.second) "alert" else "checkCircle", tint = if (f.second) EpochColors.Red else EpochColors.Green, size = 15.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(f.first, color = if (f.second) EpochColors.Red else EpochColors.Green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (canUndo && !f.second) {
                        Text(
                            "Undo", color = EpochColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 4.dp).clip(RoundedCornerShape(8.dp))
                                .clickable { canUndo = false; flash = null; vm.undoLastAdd() }.padding(horizontal = 8.dp, vertical = 4.dp).testTag("jot-undo"),
                        )
                    }
                } else if (income) {
                    CatChip(Ledger.INCOME_ICON, EpochColors.Green, size = 22.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("Income", color = EpochColors.Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(" · no category needed", color = EpochColors.Faint, fontSize = 13.sp)
                } else if (selected != null) {
                    CatChip(selected.icon, hexColor(selected.color), size = 22.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(selected.name, color = EpochColors.Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    byId[selected.id]?.let { v ->
                        val neg = v.remaining < 0
                        Text(
                            " · " + (if (state.privacy) "$•••" else fmtShort(kotlin.math.abs(v.remaining))) + (if (neg) " over" else " left"),
                            color = if (neg) EpochColors.Red else EpochColors.Faint, fontSize = 13.sp,
                        )
                    }
                } else {
                    Text("Pick a category", color = EpochColors.Faint, fontSize = 13.sp)
                }
            }
        }

        // ── categories ──
        // Everyday categories come first, as slim one-line tiles. Fixed bills are normally logged with one
        // tap from Plan or Insights, so they stay folded away unless asked for (or one is already picked).
        val fixedIds = if (mv?.plan != null) mv.categories.filter { it.fixedRecurring }.map { it.id }.toSet() else emptySet()
        val everyday = cats.filter { it.id !in fixedIds }
        val bills = cats.filter { it.id in fixedIds }
        val foldable = everyday.isNotEmpty() && bills.isNotEmpty()
        val billsOpen = !foldable || showBills || catId in fixedIds
        SectionLabel(if (income) "Where from? (optional)" else "Category") {
            if (foldable && !income) {
                Text(
                    if (billsOpen) "HIDE BILLS" else "SHOW ${plural(bills.size, "bill").uppercase()}",
                    color = EpochColors.Accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                    modifier = Modifier.testTag("toggle-bills").clip(RoundedCornerShape(6.dp)).clickable {
                        if (billsOpen && catId in fixedIds) catId = null
                        showBills = !billsOpen
                    }.padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }
        if (income) {
            IncomeSources(note, Modifier.weight(1f)) { focus.clearFocus(); Haptics.tap(view); note = it }
        } else if (cats.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState("pie", "No categories yet", "Make a plan to get one-tap category tiles here.") {
                    SoftButton("Make a plan", icon = "pie") { vm.selectTab(Tab.PLAN) }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(if (billsOpen) everyday + bills else everyday, key = { it.id }) { c ->
                    val sel = c.id == catId
                    val color = hexColor(c.color)
                    val v = byId[c.id]
                    Box(
                        Modifier
                            .height(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (sel) color.copy(alpha = 0.16f) else EpochColors.Surface)
                            .border(if (sel) 1.5.dp else 1.dp, if (sel) color else EpochColors.Border, RoundedCornerShape(12.dp))
                            .clickable { focus.clearFocus(); Haptics.tap(view); clearError(); catId = if (sel) null else c.id },
                    ) {
                        Row(Modifier.fillMaxSize().padding(start = 6.dp, end = 6.dp, bottom = if (v != null) 4.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                            CatChip(c.icon, color, size = 24.dp)
                            Spacer(Modifier.width(6.dp))
                            Text(c.name, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        // How much of the category is used: its colour, or red once it's over.
                        if (v != null) {
                            val frac = if (v.effective > 0) (v.spent.toDouble() / v.effective).coerceIn(0.0, 1.0) else if (v.spent > 0) 1.0 else 0.0
                            Box(Modifier.align(Alignment.BottomStart).padding(horizontal = 8.dp, vertical = 5.dp).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(EpochColors.Surface3)) {
                                Box(Modifier.fillMaxWidth(frac.toFloat()).height(3.dp).background(if (v.remaining < 0) EpochColors.Red else color))
                            }
                        }
                    }
                }
            }
        }

        // ── note + date ──
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(200) },
                modifier = Modifier.weight(1f).testTag("jot-note"),
                interactionSource = noteFocus,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                placeholder = { Text("Note (optional)", color = EpochColors.Faint) },
                leadingIcon = { EIcon("edit", tint = EpochColors.Faint, size = 16.dp) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors(),
            )
            val today = Ledger.localDateIso()
            Row(
                Modifier
                    .height(56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(EpochColors.Surface2)
                    .border(1.dp, EpochColors.BorderStrong, RoundedCornerShape(14.dp))
                    .clickable { focus.clearFocus(); showDate = true }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EIcon("calendar", tint = EpochColors.Muted, size = 16.dp)
                Spacer(Modifier.width(6.dp))
                Text(if (date == today) "Today" else LocalDate.parse(date).format(DateTimeFormatter.ofPattern("MMM d")), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            }
        }

        // ── keypad ──
        // A little shorter on small phones, so the categories above keep at least two rows.
        val shortScreen = LocalConfiguration.current.screenHeightDp < 740
        val keys = listOf(
            listOf("7", "8", "9", "÷"),
            listOf("4", "5", "6", "×"),
            listOf("1", "2", "3", "−"),
            listOf(".", "0", "⌫", "+"),
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            keys.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { k ->
                        val isOp = k in listOf("+", "−", "×", "÷")
                        Box(
                            Modifier
                                .weight(1f)
                                .height(if (shortScreen) 38.dp else 46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(EpochColors.Surface)
                                .combinedClickable(
                                    onClick = { focus.clearFocus(); Haptics.tap(view); clearError(); expr = JotInput.apply(expr, k) },
                                    onLongClick = if (k == "⌫") ({ Haptics.confirm(view); expr = "" }) else null,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (k == "⌫") EIcon("backspace", tint = EpochColors.Muted, size = 22.dp, contentDescription = "Backspace (hold to clear)")
                            else Text(k, fontSize = if (isOp) 24.sp else 22.sp, fontWeight = FontWeight.SemiBold, color = if (isOp) EpochColors.Accent else EpochColors.Text)
                        }
                    }
                }
            }
        }

        PrimaryButton((if (income) "Add income" else if (refund) "Add refund" else "Add expense") + (if (state.actingAs.isNotEmpty()) " for ${state.actingAs}" else ""), Modifier.fillMaxWidth(), icon = "check", enabled = !saving, height = if (shortScreen) 46.dp else 52.dp) { save() }
        Spacer(Modifier.height(2.dp))
    }

    if (showDate) {
        val initial = LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initial)
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString() }
                    showDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text("Cancel") } },
        ) { DatePicker(state = pickerState) }
    }
}

/** With Income on: optional one-tap sources where the categories would be. Tapping one only fills in the note ([onNote] gets the new text). */
@Composable
private fun IncomeSources(note: String, modifier: Modifier, onNote: (String) -> Unit) {
    val current = Ledger.incomeSource(note)
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Ledger.INCOME_SOURCES.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { (label, icon) ->
                    val sel = label == current
                    Row(
                        Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (sel) EpochColors.Green.copy(alpha = 0.16f) else EpochColors.Surface)
                            .border(if (sel) 1.5.dp else 1.dp, if (sel) EpochColors.Green else EpochColors.Border, RoundedCornerShape(12.dp))
                            .clickable { onNote(Ledger.toggleIncomeSource(note, label)) }.testTag("source-$label").padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CatChip(icon, EpochColors.Green, size = 24.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Text(
            "Extra money on top of your planned income. It doesn't change your budget, and shows up in Insights and Activity.",
            Modifier.padding(horizontal = 2.dp, vertical = 4.dp), color = EpochColors.Muted, fontSize = 12.5.sp, lineHeight = 18.sp,
        )
    }
}
