package app.epoch.budget.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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

    fun hasOperator(e: String) = OPERATOR.containsMatchIn(e.removePrefix("−"))
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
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

    val mv = state.view
    val cats = mv?.jotCategories.orEmpty()
    val byId = mv?.categories?.associateBy { it.id }.orEmpty()
    if (catId != null && cats.none { it.id == catId }) catId = null
    val selected = cats.firstOrNull { it.id == catId }

    LaunchedEffect(flash) { if (flash != null) { delay(2600); flash = null } }
    var pulseOn by remember { mutableStateOf(false) }
    LaunchedEffect(pulse) { if (pulse > 0) { pulseOn = true; delay(700); pulseOn = false } }
    val borderColor by animateColorAsState(if (pulseOn) EpochColors.Green else EpochColors.Border, tween(220), label = "border")

    val value = Ledger.evalExpression(expr)
    val refund = value != null && value < 0

    fun save() {
        if (saving) return
        val v = Ledger.evalExpression(expr)
        val err = when {
            v == null || Ledger.toCents(v) == 0L -> "Enter an amount"
            selected == null -> "Pick a category"
            else -> null
        }
        if (err != null) { Haptics.reject(view); flash = err to true; return }
        val cents = Ledger.toCents(v!!)
        val cat = selected!!
        saving = true
        scope.launch {
            val res = vm.addTransaction(date, cat.id, cents, note)
            saving = false
            if (res == null) {
                Haptics.confirm(view)
                pulse++
                val m = Ledger.monthOfDate(date)
                flash = ((if (state.privacy) "Added to " else "Added ${fmt(cents)} to ") + cat.name +
                    (if (m != state.month) " (${Ledger.monthLabel(m)})" else "")) to false
                expr = ""; note = ""; catId = null; date = Ledger.localDateIso()
                focus.clearFocus()
            } else {
                Haptics.reject(view)
                flash = res to true
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // ── amount ──
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(EpochColors.Surface)
                .border(1.5.dp, borderColor, RoundedCornerShape(20.dp))
                .padding(horizontal = 16.dp, vertical = 9.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Text(
                if (JotInput.hasOperator(expr)) expr else " ",
                color = EpochColors.Muted, fontFamily = FontFamily.Monospace, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val main = when {
                expr.isEmpty() -> "$0.00"
                value == null -> expr
                else -> fmt(Ledger.toCents(value))
            }
            Text(
                main, fontSize = 36.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.1).sp, maxLines = 1, lineHeight = 40.sp,
                color = when {
                    expr.isEmpty() || value == null -> EpochColors.Faint
                    refund -> EpochColors.Green
                    else -> EpochColors.Text
                },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                val f = flash
                if (f != null) {
                    EIcon(if (f.second) "alert" else "checkCircle", tint = if (f.second) EpochColors.Red else EpochColors.Green, size = 15.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(f.first, color = if (f.second) EpochColors.Red else EpochColors.Green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                } else if (selected != null) {
                    CatChip(selected.icon, hexColor(selected.color), size = 22.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(selected.name, color = EpochColors.Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                } else {
                    Text("Pick a category", color = EpochColors.Faint, fontSize = 13.sp)
                }
            }
        }

        // ── categories ──
        SectionLabel("Category") {
            if (mv?.plan != null) MoneyText(mv.totals.effective - mv.totals.spent, state.privacy, color = EpochColors.Faint,
                style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
            if (mv?.plan != null) Text(" LEFT", color = EpochColors.Faint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        if (cats.isEmpty()) {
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
                items(cats, key = { it.id }) { c ->
                    val sel = c.id == catId
                    val color = hexColor(c.color)
                    val v = byId[c.id]
                    Column(
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (sel) color.copy(alpha = 0.16f) else EpochColors.Surface)
                            .border(if (sel) 1.5.dp else 1.dp, if (sel) color else EpochColors.Border, RoundedCornerShape(14.dp))
                            .clickable { Haptics.tap(view); catId = if (sel) null else c.id }
                            .padding(start = 7.dp, end = 7.dp, top = 7.dp, bottom = 6.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CatChip(c.icon, color, size = 26.dp)
                            Spacer(Modifier.width(6.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.name, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 14.sp)
                                if (v != null) {
                                    val neg = v.remaining < 0
                                    Text(
                                        if (state.privacy) "$••• left" else if (neg) fmtShort(-v.remaining) + " over" else fmtShort(v.remaining) + " left",
                                        fontSize = 10.5.sp, color = if (neg) EpochColors.Red else EpochColors.Muted, maxLines = 1, lineHeight = 12.sp,
                                    )
                                }
                            }
                        }
                        if (v != null) {
                            Spacer(Modifier.height(5.dp))
                            val frac = if (v.effective > 0) (v.spent.toDouble() / v.effective).coerceIn(0.0, 1.0) else 0.0
                            Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(EpochColors.Surface3)) {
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
                modifier = Modifier.weight(1f),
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
                    .clickable { showDate = true }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EIcon("calendar", tint = EpochColors.Muted, size = 16.dp)
                Spacer(Modifier.width(6.dp))
                Text(if (date == today) "Today" else LocalDate.parse(date).format(DateTimeFormatter.ofPattern("MMM d")), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            }
        }

        // ── keypad ──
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
                                .height(46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(EpochColors.Surface)
                                .combinedClickable(
                                    onClick = { Haptics.tap(view); expr = JotInput.apply(expr, k) },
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

        PrimaryButton(if (refund) "Add refund" else "Add expense", Modifier.fillMaxWidth(), icon = "check", enabled = !saving, height = 52.dp) { save() }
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
