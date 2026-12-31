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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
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

/** The Insights tab: the Month / Year switch, then either the month's cards or the Year view (see YearUi.kt). */
@Composable
fun InsightsScreen(state: UiState, vm: BudgetViewModel) {
    val view = state.view ?: return
    val privacy = state.privacy
    var rings by rememberSaveable { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().testTag("insights-list"), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "mode") { InsightModeBar(state, vm) }
        if (state.insightYear) {
            yearItems(state, vm)
            return@LazyColumn
        }
        if (view.plan == null && view.transactions.isEmpty() && view.income.isEmpty()) {
            item(key = "empty") {
                EmptyState("pie", "Nothing to compare yet", "Plan how ${view.monthLabel}'s income should be split, then add spending as it happens.", Modifier.padding(top = 60.dp)) {
                    PrimaryButton("Plan ${view.monthLabel}", icon = "pie") { vm.selectTab(Tab.PLAN) }
                }
            }
            return@LazyColumn
        }
        // Per-person insights: pick someone to see only their spending.
        val persons = view.byPerson.filter { it.name.isNotEmpty() }
        val person = state.insightPerson
        val seen = (persons.map { it.name } + view.income.map { it.author }.filter { it.isNotEmpty() }).distinct()
        if (seen.size >= 2 || person.isNotEmpty()) {
            item(key = "people") {
                val names = seen.let { if (person.isNotEmpty() && person !in it) it + person else it }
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
        if (view.income.isNotEmpty()) item(key = "income") { IncomeCard(view, "", privacy, vm) }
        item(key = "attention") { Attention(view, privacy, vm) }
        if (persons.size >= 2) item(key = "who") { PeopleCard(view, persons, privacy, vm) }
        item(key = "charts") { ChartsCard(view, privacy, rings) { rings = it } }
        item(key = "daily") { DailyCard(view, privacy) }
        item(key = "biggest") {
            Card {
                CardHeader("up", "Biggest purchases") {
                    Text("All ${view.transactions.size}", color = EpochColors.Accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                        modifier = Modifier.clickable { vm.selectTab(Tab.ACTIVITY) })
                }
                val top = view.transactions.filter { !it.id.startsWith("fixed-") && it.amountCents > 0 }.sortedByDescending { it.amountCents }.take(5)
                if (top.isEmpty()) Text("No spending logged yet. Tap Add to log your first purchase.", color = EpochColors.Muted, fontSize = 13.sp)
                top.forEach { TxLine(it, privacy) }
            }
        }
        item(key = "cat-head") {
            var menu by remember { mutableStateOf(false) }
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                EIcon("target", tint = EpochColors.Muted, size = 16.dp)
                Spacer(Modifier.width(8.dp))
                Text("Categories", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Spacer(Modifier.weight(1f))
                Box {
                    Row(
                        Modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, EpochColors.BorderStrong, RoundedCornerShape(10.dp))
                            .clickable { menu = true }.testTag("cat-sort").padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EIcon("sliders", tint = EpochColors.Muted, size = 14.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(state.catSort.label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(4.dp))
                        EIcon("down", tint = EpochColors.Muted, size = 14.dp)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = EpochColors.Surface2) {
                        CatSort.entries.forEach { o ->
                            DropdownMenuItem(
                                text = { Text(o.label, fontWeight = if (o == state.catSort) FontWeight.Bold else FontWeight.Normal) },
                                trailingIcon = { if (o == state.catSort) EIcon("check", tint = EpochColors.Accent, size = 16.dp) },
                                onClick = { menu = false; vm.setCatSort(o) },
                                modifier = Modifier.testTag("sort-${o.name}"),
                            )
                        }
                    }
                }
            }
        }
        val uncat = if (view.uncategorizedSpent != 0L) listOf(
            CategoryView(Ledger.UNCATEGORIZED_ID, "Uncategorized", Ledger.UNCATEGORIZED_COLOR, "tag", false, false, 0, 0, 0,
                view.uncategorizedSpent, -view.uncategorizedSpent, Double.POSITIVE_INFINITY, PaceStatus.OVER, false, view.uncategorizedSpent),
        ) else emptyList()
        fun used(c: CategoryView) = if (c.effective > 0) c.spent.toDouble() / c.effective else if (c.spent > 0) 9.0 else 0.0
        val all = view.categories + uncat
        val sorted = when (state.catSort) {
            CatSort.PLAN -> all
            CatSort.ATTENTION -> all.sortedWith(compareBy<CategoryView> { when (it.status) { PaceStatus.OVER -> 0; PaceStatus.AHEAD -> 1; else -> 2 } }.thenByDescending { used(it) })
            CatSort.SPENT -> all.sortedByDescending { it.spent }
            CatSort.USED -> all.sortedByDescending { used(it) }
            CatSort.LEFT -> all.sortedBy { it.remaining }
            CatSort.CHANGE -> all.sortedByDescending { kotlin.math.abs(it.spent - it.prevSpent) }
            CatSort.NAME -> all.sortedBy { it.name.lowercase() }
        }
        items(sorted, key = { "c-" + it.id }) { CategoryCard(it, view, privacy) }
    }
}

/** Everyday spending per day of the month (one-tap fixed bills left out so they don't flatten the rest). */
@Composable
private fun DailyCard(view: MonthView, privacy: Boolean) {
    val days = Ledger.daysInMonth(view.month)
    val perDay = LongArray(days)
    view.transactions.forEach { if (!it.id.startsWith("fixed-")) perDay[it.date.substring(8, 10).toInt() - 1] += it.amountCents }
    val today = if (view.isCurrentMonth) view.today.substring(8, 10).toInt() else if (view.elapsed >= 1) days else 0
    val max = maxOf(1L, perDay.max())
    val total = perDay.sum()
    val topIdx = perDay.indices.maxByOrNull { perDay[it] } ?: 0
    val quiet = perDay.take(today).count { it == 0L }
    Card(Modifier.testTag("daily-card")) {
        CardHeader("activity", "Spending by day") { Text("bills not included", fontSize = 11.5.sp, color = EpochColors.Faint) }
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            val gap = 2.dp.toPx()
            val bw = (size.width - gap * (days - 1)) / days
            for (i in 0 until days) {
                val day = i + 1
                val v = perDay[i]
                val bh = if (v > 0) maxOf(3.dp.toPx(), v.toFloat() / max * size.height) else 2.dp.toPx()
                val color = when {
                    day == today -> EpochColors.Accent2
                    day > today -> EpochColors.Surface2
                    v > 0 -> EpochColors.Accent.copy(alpha = 0.8f)
                    else -> EpochColors.Surface3
                }
                drawRoundRect(color, topLeft = Offset(i * (bw + gap), size.height - bh), size = Size(bw, bh), cornerRadius = CornerRadius(minOf(3.dp.toPx(), bw / 2)))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text("1", fontSize = 10.5.sp, color = EpochColors.Faint)
            Spacer(Modifier.weight(1f))
            if (today in 1..days) Text("today (the ${ordinal(today)}) is the lighter bar", fontSize = 10.5.sp, color = EpochColors.Faint)
            Spacer(Modifier.weight(1f))
            Text("$days", fontSize = 10.5.sp, color = EpochColors.Faint)
        }
        Spacer(Modifier.height(8.dp))
        val m: (Long) -> String = { if (privacy) "$•••" else Ledger.formatMoney(it) }
        Text(
            buildString {
                append("${m(total / maxOf(1, today))} a day on average")
                if (total > 0) append(" · biggest day: the ${ordinal(topIdx + 1)} (${m(perDay[topIdx])})")
                if (today > 0) append(" · $quiet no-spend ${if (quiet == 1) "day" else "days"}")
            },
            fontSize = 12.5.sp, color = EpochColors.Muted, lineHeight = 18.sp,
        )
    }
}

/** 1 → "1st", 2 → "2nd", 23 → "23rd". */
private fun ordinal(n: Int): String = "$n" + when {
    n % 100 in 11..13 -> "th"
    n % 10 == 1 -> "st"
    n % 10 == 2 -> "nd"
    n % 10 == 3 -> "rd"
    else -> "th"
}


/** The month's top card: spent against budget, the forecast and the comparison with last month. */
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
        ExplainedBar(
            "The budget", frac, view,
            when (status) {
                PaceStatus.OVER -> Brush.linearGradient(listOf(EpochColors.Red, EpochColors.Red))
                PaceStatus.AHEAD -> Brush.linearGradient(listOf(EpochColors.Amber, EpochColors.Amber))
                else -> EpochColors.Primary
            },
            thick = true,
        )
        Row {
            Text(if (view.isCurrentMonth) "Day $dayNum of $daysTotal · tap the bar for what the line means" else view.monthLabel, fontSize = 11.5.sp, color = EpochColors.Faint)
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
        // Everyday spending so far against the same point last month.
        if (view.compare.has) {
            val d = view.compare.current - view.compare.previous
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().testTag("compare").clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.035f))
                    .border(1.dp, EpochColors.Border, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EIcon(if (d > 0) "up" else if (d < 0) "down" else "calendar", tint = if (d > 0) EpochColors.Red else if (d < 0) EpochColors.Green else EpochColors.Muted, size = 16.dp)
                Spacer(Modifier.width(10.dp))
                val amount = if (privacy) "$•••" else Ledger.formatMoney(kotlin.math.abs(d))
                val whenText = if (view.forecast.state == "current") "by day ${view.compare.day} last month" else "the month before"
                Text(
                    if (d == 0L) "Same as $whenText, bills aside" else "$amount ${if (d > 0) "more" else "less"} than $whenText, bills aside",
                    fontSize = 13.sp, color = EpochColors.Text,
                )
            }
        }
    }
}

/** "Needs attention": categories over or ahead of pace, and fixed bills not logged yet. */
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

/** The two donuts (planned and actual), or the per-category rings. */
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
    /** An amount as short text, or hidden in privacy mode. */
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

/** A small two-or-three-way switch. [tall] gives it more room to tap. */
@Composable
fun Segmented(options: List<String>, selected: Int, tall: Boolean = false, onSelect: (Int) -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(11.dp)).background(EpochColors.Surface2).border(1.dp, EpochColors.Border, RoundedCornerShape(11.dp)).padding(3.dp),
    ) {
        options.forEachIndexed { i, o ->
            Text(
                o, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                color = if (i == selected) EpochColors.Text else EpochColors.Muted,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (i == selected) EpochColors.Surface3 else Color.Transparent)
                    .clickable { onSelect(i) }.testTag("seg-$o").padding(horizontal = if (tall) 13.dp else 11.dp, vertical = if (tall) 7.dp else 5.dp),
            )
        }
    }
}

/** One category's card: bar, numbers, and notes such as the carry-over or last month's figure. */
@Composable
private fun CategoryCard(c: CategoryView, view: MonthView, privacy: Boolean) {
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
        // Bills are paid in one go, so a pace line would only mislead there.
        if (c.fixedRecurring || c.id == Ledger.UNCATEGORIZED_ID) PaceBar(frac, null, statusBrush(c.status, color))
        else ExplainedBar(c.name, frac, view, statusBrush(c.status, color))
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
            } else Text("${Math.round(frac * 100)}% used", fontSize = 12.sp, color = EpochColors.Muted)
        }
        // A plain sentence about where the category is heading, and how it compares with last month.
        val m: (Long) -> String = { if (privacy) "$•••" else Ledger.formatMoney(kotlin.math.abs(it)) }
        val notes = ArrayList<Pair<String, Boolean>>()
        if (c.id == Ledger.UNCATEGORIZED_ID) notes += "Spending in categories that aren't in this month's plan" to false
        else {
            if (view.forecast.state == "current") {
                if (c.fixedRecurring) notes += (if (c.fixedStamped) "Bill paid" else "Bill not logged yet") to false
                else (c.effective - c.projected).let { d -> notes += "On pace to finish ${m(d)} ${if (d < 0) "over" else "under"}" to (d < 0) }
            }
            if (view.compare.has && !c.fixedRecurring && (c.prevSpent != 0L || c.spent != 0L)) {
                val d = c.spent - c.prevSpent
                val whenText = if (view.forecast.state == "current") "this point last month" else "the month before"
                notes += (if (d == 0L) "Same as $whenText" else "${m(d)} ${if (d > 0) "more" else "less"} than $whenText") to false
            }
        }
        if (notes.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(EpochColors.Border))
            Spacer(Modifier.height(8.dp))
            notes.forEach { (text, bad) -> Text(text, fontSize = 12.sp, lineHeight = 17.sp, color = if (bad) EpochColors.Red else EpochColors.Muted) }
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
        MoneyText(t.amountCents, privacy, fontWeight = FontWeight.Bold, color = if (t.income || t.amountCents < 0) EpochColors.Green else Color.Unspecified, plus = t.income)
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
    if (view.income.any { it.author == name }) item(key = "p-income") { IncomeCard(view, name, privacy, vm) }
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
                    modifier = Modifier.clickable { vm.setActivityPerson(name); vm.setActivityCat(""); vm.selectTab(Tab.ACTIVITY) })
            }
            txs.take(6).forEach { TxLine(it, privacy) }
        }
    }
}

/**
 * Extra income this month: gifts, side jobs and anything else added as income. Only shown when there is
 * some. [name] is "" for the household, or a person to show just what they received.
 */
@Composable
private fun IncomeCard(view: MonthView, name: String, privacy: Boolean, vm: BudgetViewModel) {
    val list = view.income.filter { name.isEmpty() || it.author == name }
    val planned = view.totals.income
    val left = planned + view.totals.extraIncome - view.totals.spent
    Card(Modifier.testTag("income-card")) {
        CardHeader(Ledger.INCOME_ICON, if (name.isEmpty()) "Extra income" else "Extra income for $name") {
            Text("See all ${list.size}", color = EpochColors.Accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                modifier = Modifier.clickable { vm.showIncome(name) }.testTag("income-all"))
        }
        Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val sub = if (name.isNotEmpty() || planned == 0L) "in ${view.monthLabel}" else "on top of ${if (privacy) "$•••" else fmtShort(planned)} planned"
            StatBox(if (name.isEmpty()) "Came in" else "Received", "plus", Modifier.weight(1f), sub = sub) {
                MoneyText(list.sumOf { it.amountCents }, privacy, style = MaterialTheme.typography.titleLarge, color = EpochColors.Green, plus = true)
            }
            if (name.isEmpty() && planned > 0) {
                StatBox(if (left < 0) "Short" else if (view.isCurrentMonth) "Left over so far" else "Left over", "wallet", Modifier.weight(1f), sub = "income minus spending") {
                    MoneyText(kotlin.math.abs(left), privacy, style = MaterialTheme.typography.titleLarge, color = if (left >= 0) EpochColors.Green else EpochColors.Red)
                }
            }
        }
        list.take(4).forEach { TxLine(it, privacy) }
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

/** A pace bar whose line (today) explains itself when you tap the bar. Past and future months have no line. */
@Composable
private fun ExplainedBar(name: String, frac: Double, view: MonthView, fill: Brush, thick: Boolean = false) {
    if (!view.isCurrentMonth) { PaceBar(frac, null, fill, thick = thick); return }
    var open by remember { mutableStateOf(false) }
    PaceBar(frac, view.elapsed, fill, Modifier.clip(RoundedCornerShape(8.dp)).clickable { open = !open }.testTag("bar-$name"), thick = thick)
    if (open) {
        val used = Math.round(frac * 100)
        val gone = Math.round(view.elapsed * 100)
        Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(10.dp)).background(EpochColors.Surface3).padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            EIcon("info", tint = EpochColors.Accent, size = 14.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                "The line marks today, day ${view.today.substring(8, 10).toInt()} of ${Ledger.daysInMonth(view.month)} ($gone% of the month). " +
                    "$name is $used% used, so " + when {
                        used > gone -> "it's being spent faster than the month is passing."
                        used < gone -> "it's being spent slower than the month is passing."
                        else -> "it's right on pace."
                    },
                fontSize = 12.sp, lineHeight = 17.sp, color = Color(0xFFD5D9E3),
            )
        }
    }
}
