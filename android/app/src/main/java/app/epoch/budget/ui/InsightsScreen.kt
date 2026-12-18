package app.epoch.budget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.epoch.budget.core.PersonSpend
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.epoch.budget.core.Forecast
import app.epoch.budget.core.CategoryView
import app.epoch.budget.core.Ledger
import app.epoch.budget.core.MonthView
import app.epoch.budget.core.PaceStatus
import app.epoch.budget.core.TxView

@Composable
fun InsightsScreen(state: UiState, vm: BudgetViewModel) {
    val view = state.view ?: return
    if (view.plan == null && view.transactions.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState("pie", "Nothing to compare yet", "Plan how ${view.monthLabel}'s income should be split, then add spending as it happens.") {
                PrimaryButton("Plan ${view.monthLabel}", icon = "pie") { vm.selectTab(Tab.PLAN) }
            }
        }
        return
    }
    val privacy = state.privacy
    var rings by rememberSaveable { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Per-person insights: pick someone to see only their spending.
        val persons = view.byPerson.filter { it.name.isNotEmpty() }
        val person = state.insightPerson
        if (persons.size >= 2 || person.isNotEmpty()) {
            item(key = "people") {
                val names = persons.map { it.name }.let { if (person.isNotEmpty() && person !in it) it + person else it }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip("Everyone", person.isEmpty(), { EIcon("users", tint = EpochColors.Muted, size = 15.dp) }) { vm.setInsightPerson("") }
                    names.forEach { n ->
                        PersonChip(n, n == person, Modifier.testTag("insight-$n")) { vm.setInsightPerson(if (n == person) "" else n) }
                    }
                }
            }
        }
        if (person.isNotEmpty()) {
            personItems(view, person, privacy, vm)
            return@LazyColumn
        }
        item(key = "hero") { Hero(view, privacy) }
        item(key = "attention") { Attention(view, privacy, vm) }
        if (persons.size >= 2) item(key = "who") { PeopleCard(view, persons, privacy, vm) }
        item(key = "charts") { ChartsCard(view, privacy, rings) { rings = it } }
        item(key = "cat-head") {
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                EIcon("target", tint = EpochColors.Muted, size = 16.dp)
                Spacer(Modifier.width(8.dp))
                Text("Categories", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Spacer(Modifier.weight(1f))
                Box(Modifier.width(2.dp).height(12.dp).background(EpochColors.Text))
                Text(" today", fontSize = 11.sp, color = EpochColors.Muted)
            }
        }
        items(view.categories, key = { "c-" + it.id }) { CategoryCard(it, view.elapsed, privacy) }
        if (view.uncategorizedSpent != 0L) {
            item(key = "c-uncat") {
                CategoryCard(
                    CategoryView(Ledger.UNCATEGORIZED_ID, "Uncategorized", Ledger.UNCATEGORIZED_COLOR, "tag", false, false, 0, 0, 0,
                        view.uncategorizedSpent, -view.uncategorizedSpent, Double.POSITIVE_INFINITY, PaceStatus.OVER, false),
                    view.elapsed, privacy,
                )
            }
        }
        item(key = "recent") {
            Card {
                CardHeader("activity", "Recent activity") {
                    Text("See all ${view.transactions.size}", color = EpochColors.Accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                        modifier = Modifier.clickable { vm.selectTab(Tab.ACTIVITY) })
                }
                val recent = view.transactions.take(5)
                if (recent.isEmpty()) Text("No spending logged yet. Tap Add to log your first purchase.", color = EpochColors.Muted, fontSize = 13.sp)
                recent.forEach { TxLine(it, privacy) }
            }
        }
    }
}

@Composable
private fun Hero(view: MonthView, privacy: Boolean) {
    val t = view.totals
    val budget = if (view.plan != null) t.effective else 0L
    val remaining = budget - t.spent
    val daysTotal = Ledger.daysInMonth(view.month)
    val dayNum = if (view.isCurrentMonth) view.today.substring(8, 10).toInt() else if (view.elapsed >= 1) daysTotal else 0
    val frac = if (budget > 0) t.spent.toDouble() / budget else if (t.spent > 0) 1.0 else 0.0
    val status = when {
        budget > 0 && t.spent > budget -> PaceStatus.OVER
        frac > view.elapsed + Ledger.PACE_TOLERANCE -> PaceStatus.AHEAD
        else -> PaceStatus.OK
    }
    val diff = Math.round(budget * view.elapsed) - t.spent
    val statusText = when {
        view.plan == null -> "No plan for this month yet."
        view.elapsed == 0.0 -> "This month hasn't started yet."
        status == PaceStatus.OVER -> "Over budget by ${fmt(-remaining)}."
        view.elapsed >= 1 -> "Finished ${fmt(remaining)} under budget."
        diff >= 0 -> "${fmt(diff)} under an even pace by day $dayNum."
        status == PaceStatus.AHEAD -> "${fmt(-diff)} ahead of pace. Ease off a little."
        else -> "Slightly ahead of an even pace, within normal range."
    }
    Card(brush = Brush.radialGradient(listOf(EpochColors.Accent.copy(alpha = 0.16f), EpochColors.Surface), radius = 900f, center = androidx.compose.ui.geometry.Offset(0f, 0f))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            EIcon("wallet", tint = EpochColors.Muted, size = 15.dp)
            Spacer(Modifier.width(6.dp))
            Text("Spent in ${view.monthLabel}", color = EpochColors.Muted, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        }
        MoneyText(t.spent, privacy, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("of ", color = EpochColors.Muted, fontSize = 14.sp)
            MoneyText(budget, privacy, fontWeight = FontWeight.SemiBold)
            Text(" budgeted", color = EpochColors.Muted, fontSize = 14.sp)
        }
        Spacer(Modifier.height(10.dp))
        PaceBar(
            frac, if (view.isCurrentMonth) view.elapsed else null,
            when (status) {
                PaceStatus.OVER -> Brush.linearGradient(listOf(EpochColors.Red, EpochColors.Red))
                PaceStatus.AHEAD -> Brush.linearGradient(listOf(EpochColors.Amber, EpochColors.Amber))
                else -> EpochColors.Primary
            },
            thick = true,
        )
        Row {
            Text(if (view.isCurrentMonth) "Day $dayNum of $daysTotal" else view.monthLabel, fontSize = 11.5.sp, color = EpochColors.Faint)
            Spacer(Modifier.weight(1f))
            Text("${Math.round(frac * 100)}% used", fontSize = 11.5.sp, color = EpochColors.Faint)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            when (status) {
                PaceStatus.OVER -> Pill("Over budget", "alert", EpochColors.Red, EpochColors.Red.copy(alpha = 0.13f))
                PaceStatus.AHEAD -> Pill("Ahead of pace", "trending", EpochColors.Amber, EpochColors.Amber.copy(alpha = 0.12f))
                else -> Pill(if (view.elapsed >= 1) "Under budget" else "On track", "checkCircle", EpochColors.Green, EpochColors.Green.copy(alpha = 0.12f))
            }
            Spacer(Modifier.width(8.dp))
            Text(if (privacy) "Amounts hidden" else statusText, fontSize = 12.5.sp, color = EpochColors.Muted, maxLines = 2)
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatBox("Left to spend", "wallet", Modifier.weight(1f), sub = if (remaining < 0) "over the plan" else "all categories") {
                MoneyText(remaining, privacy, style = MaterialTheme.typography.titleLarge, color = if (remaining < 0) EpochColors.Red else EpochColors.Green)
            }
            ForecastBox(view.forecast, privacy, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Attention(view: MonthView, privacy: Boolean, vm: BudgetViewModel) {
    val flagged = view.categories.filter { it.status != PaceStatus.OK }
        .sortedWith(compareByDescending<CategoryView> { it.status == PaceStatus.OVER }.thenByDescending { it.pct })
    val fixedDue = if (view.isCurrentMonth) view.categories.filter { it.fixedRecurring && !it.fixedStamped && it.allocated > 0 } else emptyList()
    Card {
        CardHeader("alert", "Needs attention") {
            if (flagged.size + fixedDue.size > 0) Text(plural(flagged.size + fixedDue.size, "item"), color = EpochColors.Muted, fontSize = 12.sp)
        }
        if (flagged.isEmpty() && fixedDue.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EIcon("checkCircle", tint = EpochColors.Green, size = 22.dp)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Everything's on track", fontWeight = FontWeight.SemiBold)
                    Text("No category is ahead of pace and fixed bills are logged.", color = EpochColors.Muted, fontSize = 12.sp)
                }
            }
        }
        flagged.forEach { c ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                CatChip(c.icon, hexColor(c.color), size = 32.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.name, fontWeight = FontWeight.SemiBold)
                    Text(
                        when {
                            privacy -> if (c.status == PaceStatus.OVER) "Over budget" else "Spending faster than the month"
                            c.status == PaceStatus.OVER && c.effective > 0 -> "${fmt(c.spent - c.effective)} over its ${fmt(c.effective)} budget"
                            c.status == PaceStatus.OVER -> "${fmt(c.spent)} spent with no budget"
                            else -> "${Math.round(c.pct * 100)}% spent, ${Math.round(view.elapsed * 100)}% of month gone"
                        },
                        color = EpochColors.Muted, fontSize = 12.sp, maxLines = 2,
                    )
                }
                StatusPill(c)
            }
        }
        fixedDue.forEach { c ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                CatChip(c.icon, hexColor(c.color), size = 32.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("${c.name} not logged yet", fontWeight = FontWeight.SemiBold)
                    Row { Text("Fixed bill · ", color = EpochColors.Muted, fontSize = 12.sp); MoneyText(c.allocated, privacy, color = EpochColors.Muted, style = MaterialTheme.typography.bodySmall) }
                }
                SoftButton("Log it", icon = "check") { vm.stampFixed(listOf(c.id)) }
            }
        }
    }
}

@Composable
private fun ChartsCard(view: MonthView, privacy: Boolean, rings: Boolean, onRings: (Boolean) -> Unit) {
    val plan = view.plan
    val planned = plan?.let { planSlices(it) }
    val plannedSlices = planned?.first ?: emptyList()
    val plannedTotal = planned?.third ?: 0L
    val t = view.totals
    val budget = if (plan != null) t.effective else 0L
    val actual = view.categories.map { Slice(it.id, it.name, it.spent, hexColor(it.color)) }.toMutableList()
    if (view.uncategorizedSpent > 0) actual += Slice(Ledger.UNCATEGORIZED_ID, "Uncategorized", view.uncategorizedSpent, hexColor(Ledger.UNCATEGORIZED_COLOR))
    val over = budget > 0 && t.spent > budget
    var selected by remember { mutableStateOf<String?>(null) }
    fun m(c: Long) = if (privacy) "$•••" else fmtShort(c)
    Card {
        CardHeader("pie", "Planned vs actual") { Segmented(listOf("Side", "Rings"), if (rings) 1 else 0) { onRings(it == 1) } }
        if (!rings) {
            val remain = maxOf(0L, budget - t.spent)
            val actualAll = if (remain > 0) actual + Slice("__remaining__", "Not yet spent", remain, hexColor(Ledger.UNALLOCATED_COLOR)) else actual
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Donut(listOf(Ring(plannedSlices, 58.dp, 18.dp, plannedTotal)), 146.dp, m(planned?.second ?: 0L), "planned", selectedId = selected, onTap = { selected = it })
                    Text("PLANNED", fontSize = 10.5.sp, color = EpochColors.Muted, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Donut(listOf(Ring(actualAll, 58.dp, 18.dp, maxOf(budget, t.spent))), 146.dp, m(t.spent), if (over) "over budget" else "spent",
                        centerColor = if (over) EpochColors.Red else EpochColors.Text, selectedId = selected, onTap = { selected = it })
                    Text("ACTUAL", fontSize = 10.5.sp, color = EpochColors.Muted, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
            }
        } else {
            val outer = maxOf(plannedTotal, t.spent)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Donut(listOf(Ring(plannedSlices, 100.dp, 18.dp, outer), Ring(actual, 75.dp, 18.dp, outer)), 230.dp, m(t.spent), "spent of " + m(budget),
                    centerColor = if (over) EpochColors.Red else EpochColors.Text, selectedId = selected, onTap = { selected = it })
            }
            Text("Outer ring planned · inner ring actual", fontSize = 11.sp, color = EpochColors.Muted, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        }
        val sel = (plannedSlices + actual).firstOrNull { it.id == selected }
        if (sel != null) {
            val pv = plannedSlices.firstOrNull { it.id == sel.id }?.value
            val av = actual.firstOrNull { it.id == sel.id }?.value
            Text(sel.label + ": " + listOfNotNull(pv?.let { "planned ${m(it)}" }, av?.let { "spent ${m(it)}" }).joinToString(" · "),
                fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(11.dp)).background(EpochColors.Surface2).border(1.dp, EpochColors.Border, RoundedCornerShape(11.dp)).padding(3.dp),
    ) {
        options.forEachIndexed { i, o ->
            Text(
                o, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                color = if (i == selected) EpochColors.Text else EpochColors.Muted,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (i == selected) EpochColors.Surface3 else Color.Transparent)
                    .clickable { onSelect(i) }.padding(horizontal = 11.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
private fun CategoryCard(c: CategoryView, elapsed: Double, privacy: Boolean) {
    val frac = if (c.effective > 0) c.spent.toDouble() / c.effective else if (c.spent > 0) 1.0 else 0.0
    val color = hexColor(c.color)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(EpochColors.Surface)
            .border(1.dp, EpochColors.Border, RoundedCornerShape(18.dp)).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CatChip(c.icon, color, size = 36.dp)
            Spacer(Modifier.width(10.dp))
            Text(c.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            StatusPill(c)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            MoneyText(c.spent, privacy, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.weight(1f))
            Text("of ", color = EpochColors.Muted, fontSize = 12.5.sp)
            MoneyText(c.effective, privacy, color = EpochColors.Muted, style = MaterialTheme.typography.bodySmall)
        }
        PaceBar(frac, elapsed, statusBrush(c.status, color))
        Row(verticalAlignment = Alignment.CenterVertically) {
            MoneyText(kotlin.math.abs(c.remaining), privacy, fontWeight = FontWeight.SemiBold, color = if (c.remaining < 0) EpochColors.Red else EpochColors.Text,
                style = MaterialTheme.typography.bodySmall)
            Text(if (c.remaining < 0) " over" else " left", fontSize = 12.sp, color = if (c.remaining < 0) EpochColors.Red else EpochColors.Muted)
            Spacer(Modifier.weight(1f))
            if (c.carry != 0L) {
                EIcon("repeat", tint = EpochColors.Muted, size = 12.dp)
                Spacer(Modifier.width(4.dp))
                MoneyText(c.carry, privacy, color = EpochColors.Muted, style = MaterialTheme.typography.bodySmall)
                Text(" carried", fontSize = 12.sp, color = EpochColors.Muted)
            } else Text("${Math.round(frac * 100)}%", fontSize = 12.sp, color = EpochColors.Muted)
        }
    }
}

/** Compact transaction line (Insights → Recent activity). */
/**
 * One transaction. On Insights it's a plain line; on Activity it's a card you tap to edit, with a bin
 * ([onEdit] / [onDelete] set).
 */
@Composable
fun TxLine(t: TxView, privacy: Boolean, onEdit: (() -> Unit)? = null, onDelete: (() -> Unit)? = null) {
    val base = if (onEdit != null) {
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(EpochColors.Surface).clickable(onClick = onEdit)
            .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = if (onDelete == null) 10.dp else 0.dp)
    } else Modifier.fillMaxWidth().padding(vertical = 7.dp)
    Row(base, verticalAlignment = Alignment.CenterVertically) {
        CatChip(t.catIcon, hexColor(t.catColor), size = if (onEdit != null) 38.dp else 36.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(t.note.ifEmpty { t.catName }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (t.note.isNotEmpty()) t.catName else "No note", fontSize = 12.sp, color = EpochColors.Muted, maxLines = 1)
                Text("  ·  ", fontSize = 12.sp, color = EpochColors.Faint)
                Avatar(t.author, 16.dp)
                Spacer(Modifier.width(4.dp))
                Text(t.author.ifEmpty { "?" }, fontSize = 12.sp, color = EpochColors.Muted, maxLines = 1)
                val tag = when {
                    t.loggedBy.isNotEmpty() -> "by ${t.loggedBy}"
                    t.edited -> "edited"
                    else -> null
                }
                if (tag != null) {
                    Spacer(Modifier.width(6.dp))
                    Text(tag, fontSize = 10.sp, color = EpochColors.Faint, maxLines = 1,
                        modifier = Modifier.border(1.dp, EpochColors.BorderStrong, RoundedCornerShape(5.dp)).padding(horizontal = 4.dp))
                }
            }
        }
        MoneyText(t.amountCents, privacy, fontWeight = FontWeight.Bold, color = if (t.amountCents < 0) EpochColors.Green else Color.Unspecified)
        if (onDelete != null) {
            IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) { EIcon("trash", tint = EpochColors.Faint, size = 17.dp, contentDescription = "Delete") }
        }
    }
}

/** Who spent what: one row per person; tap one for their own breakdown. */
@Composable
private fun PeopleCard(view: MonthView, persons: List<PersonSpend>, privacy: Boolean, vm: BudgetViewModel) {
    val total = persons.sumOf { maxOf(0L, it.spent) }
    Card(Modifier.testTag("people-card")) {
        CardHeader("users", "Who spent what")
        persons.forEach { p ->
            val share = if (total > 0) maxOf(0L, p.spent).toFloat() / total else 0f
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { vm.setInsightPerson(p.name) }.testTag("person-${p.name}").padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(p.name, 34.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        MoneyText(p.spent, privacy, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        plural(p.count, "purchase") + (p.categories.firstOrNull()?.let { " · mostly ${it.name}" } ?: "") + " · ${(share * 100).toInt()}%",
                        fontSize = 12.sp, color = EpochColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    ShareBar(share, avatarColor(p.name))
                }
                Spacer(Modifier.width(4.dp))
                EIcon("right", tint = EpochColors.Faint, size = 16.dp)
            }
        }
        if (view.sharedBills != 0L) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                CatChip("pin", EpochColors.Muted, size = 34.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Shared bills", fontWeight = FontWeight.SemiBold)
                    Text("Fixed bills; not counted against anyone", fontSize = 12.sp, color = EpochColors.Muted)
                }
                MoneyText(view.sharedBills, privacy, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** One person's month: what they spent, on what, and their purchases. Budgets stay household-wide. */
private fun LazyListScope.personItems(view: MonthView, name: String, privacy: Boolean, vm: BudgetViewModel) {
    val p = view.byPerson.firstOrNull { it.name == name } ?: PersonSpend(name, 0, 0, emptyList())
    val txs = view.transactions.filter { it.author == name && !it.id.startsWith("fixed-") }
    val household = view.byPerson.sumOf { maxOf(0L, it.spent) }
    val share = if (household > 0) maxOf(0L, p.spent).toFloat() / household else 0f
    item(key = "p-hero") {
        Card(Modifier.testTag("person-hero"), brush = Brush.linearGradient(listOf(Color(0xFF1B2035), EpochColors.Surface))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(name, 20.dp)
                Spacer(Modifier.width(8.dp))
                Text("$name spent in ${view.monthLabel}", color = EpochColors.Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            MoneyText(p.spent, privacy, style = MaterialTheme.typography.headlineLarge)
            Text(
                if (p.count == 0) "Nothing logged for $name this month."
                else "${plural(p.count, "purchase")} · ${(share * 100).toInt()}% of everyday household spending",
                color = EpochColors.Muted, fontSize = 13.sp,
            )
            if (p.count > 0) {
                Spacer(Modifier.height(12.dp))
                ShareBar(share, avatarColor(name))
                Spacer(Modifier.height(12.dp))
                val biggest = txs.maxByOrNull { it.amountCents }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatBox("Average", "receipt", Modifier.weight(1f), sub = "per purchase") {
                        MoneyText(p.spent / p.count, privacy, short = true, style = MaterialTheme.typography.titleLarge)
                    }
                    StatBox("Biggest", "up", Modifier.weight(1f), sub = biggest?.let { it.note.ifEmpty { it.catName } }) {
                        MoneyText(biggest?.amountCents ?: 0, privacy, short = true, style = MaterialTheme.typography.titleLarge)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Fixed bills aren't included; those are shared by the household.", fontSize = 11.5.sp, color = EpochColors.Faint)
            }
        }
    }
    if (p.count == 0) return
    item(key = "p-cats") {
        Card {
            CardHeader("pie", "Where it went")
            val slices = p.categories.filter { it.spent > 0 }.map { Slice(it.id, it.name, it.spent, hexColor(it.color)) }
            val sliceTotal = slices.sumOf { it.value }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Donut(listOf(Ring(slices, 62.dp, 18.dp)), 160.dp, if (privacy) "$•••" else fmtShort(p.spent), "spent")
            }
            Spacer(Modifier.height(8.dp))
            p.categories.forEach { c ->
                val all = if (c.id.isEmpty()) view.uncategorizedSpent else view.categories.firstOrNull { it.id == c.id }?.spent ?: 0L
                val ofCat = if (all > 0) (maxOf(0L, c.spent) * 100 / all).toInt() else null
                val frac = if (sliceTotal > 0) maxOf(0L, c.spent).toFloat() / sliceTotal else 0f
                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    CatChip(c.icon, hexColor(c.color), size = 34.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            MoneyText(c.spent, privacy, fontWeight = FontWeight.Bold)
                        }
                        Text(plural(c.count, "purchase") + (ofCat?.let { " · $it% of all ${c.name}" } ?: ""),
                            fontSize = 12.sp, color = EpochColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(6.dp))
                        ShareBar(frac, hexColor(c.color))
                    }
                }
            }
        }
    }
    item(key = "p-tx") {
        Card {
            CardHeader("activity", "$name's purchases") {
                Text("See all ${txs.size}", color = EpochColors.Accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    modifier = Modifier.clickable { vm.setActivityPerson(name); vm.selectTab(Tab.ACTIVITY) })
            }
            txs.take(6).forEach { TxLine(it, privacy) }
        }
    }
}

/** Where the month is heading: projected spending against the budget (see Budget maths in the wiki). */
@Composable
private fun ForecastBox(f: Forecast, privacy: Boolean, modifier: Modifier) {
    when (f.state) {
        "current", "closed" -> {
            val under = f.diff >= 0
            val closed = f.state == "closed"
            StatBox(
                if (closed) "Finished" else "Month-end forecast",
                if (closed) "checkCircle" else "trending",
                modifier.testTag("forecast"),
                sub = if (closed) (if (under) "under budget" else "over budget") else "if spending continues",
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    MoneyText(
                        kotlin.math.abs(f.diff), privacy, short = true,
                        style = MaterialTheme.typography.titleLarge,
                        color = if (under) EpochColors.Green else EpochColors.Red,
                    )
                    Text(
                        if (under) " under" else " over", fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        color = if (under) EpochColors.Green else EpochColors.Red, modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
            }
        }
        else -> StatBox("Month-end forecast", "trending", modifier.testTag("forecast"),
            sub = if (f.state == "upcoming") "month hasn't started" else "needs a plan") {
            Text("—", style = MaterialTheme.typography.titleLarge, color = EpochColors.Muted)
        }
    }
}
