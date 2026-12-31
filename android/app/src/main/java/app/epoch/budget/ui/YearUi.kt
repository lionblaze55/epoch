package app.epoch.budget.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.epoch.budget.core.Ledger
import app.epoch.budget.core.MonthSummary
import app.epoch.budget.core.YearCategory
import app.epoch.budget.core.YearView

// Insights' Year view: the year at a glance, month by month, trends per category, and CSV export.

/** Month / Year switch at the top of Insights, with the year arrows and export in Year mode. */
@Composable
fun InsightModeBar(state: UiState, vm: BudgetViewModel) {
    val year = state.shownYear
    val thisYear = Ledger.localMonth().substring(0, 4).toInt()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).background(EpochColors.Surface2)
                .border(1.dp, EpochColors.Border, RoundedCornerShape(12.dp)).padding(3.dp),
        ) {
            ModeButton("Month", "calendar", !state.insightYear, Modifier.testTag("mode-month")) { vm.setInsightYear(false) }
            ModeButton("Year", "barChart", state.insightYear, Modifier.testTag("mode-year")) { vm.setInsightYear(true) }
        }
        if (state.insightYear) {
            Spacer(Modifier.width(6.dp))
            YearArrow("left", true, Modifier.testTag("year-prev")) { vm.setYear(year - 1) }
            Text("$year", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.testTag("year-label"))
            YearArrow("right", year < thisYear, Modifier.testTag("year-next")) { vm.setYear(year + 1) }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, EpochColors.BorderStrong, RoundedCornerShape(10.dp))
                    .clickable { vm.prepareExport("summary", "$year-01") }.testTag("export-year").padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EIcon("sheet", tint = EpochColors.Muted, size = 15.dp)
                Spacer(Modifier.width(5.dp))
                Text("Export", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** One half of the Month / Year switch. */
@Composable
private fun ModeButton(label: String, icon: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(9.dp)).background(if (selected) EpochColors.Surface3 else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EIcon(icon, tint = if (selected) EpochColors.Text else EpochColors.Muted, size = 14.dp)
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (selected) EpochColors.Text else EpochColors.Muted)
    }
}

/** The previous / next year arrow. */
@Composable
private fun YearArrow(icon: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { EIcon(icon, tint = if (enabled) EpochColors.Text else EpochColors.Faint.copy(alpha = 0.4f), size = 18.dp) }
}

/** The Year view's cards, added to Insights' list. */
fun LazyListScope.yearItems(state: UiState, vm: BudgetViewModel) {
    val y = state.yearView
    if (y == null || y.year != state.shownYear) {
        item(key = "year-loading") {
            Card { Text("Adding up ${state.shownYear}…", color = EpochColors.Muted, fontSize = 13.sp) }
        }
        return
    }
    val privacy = state.privacy
    if (y.months.none { it.hasData }) {
        item(key = "year-empty") {
            EmptyState(
                "barChart", "Nothing in ${y.year} yet",
                if (y.isCurrentYear) "Plan a month or add some spending and the year fills in here." else "There's no plan or spending in this year's files.",
                Modifier.padding(top = 40.dp),
            ) { SoftButton("Back to the month", icon = "calendar", height = 46.dp) { vm.setInsightYear(false) } }
        }
        return
    }
    item(key = "year-hero") { YearHero(y, privacy) }
    item(key = "year-chart") { YearChart(y, privacy, vm) }
    item(key = "year-trends") { YearTrends(y, privacy) }
    val named = y.people.filter { it.name.isNotEmpty() }
    if (named.size >= 2) item(key = "year-people") { YearPeople(y, named, privacy) }
    item(key = "year-cat-head") { YearCategoriesHeader(state, vm) }
    val sorted = when (state.yearSort) {
        YearSort.TOTAL -> y.categories.sortedByDescending { it.total }
        YearSort.RISE -> y.categories.sortedByDescending { it.trendPct ?: Int.MIN_VALUE }
        YearSort.DROP -> y.categories.sortedBy { it.trendPct ?: Int.MAX_VALUE }
        YearSort.OVER -> y.categories.sortedByDescending { it.total - it.budget }
        YearSort.NAME -> y.categories.sortedBy { it.name.lowercase() }
    }
    sorted.forEach { c -> item(key = "yc-${c.id}") { YearCategoryRow(c, y, privacy) } }
}

/** The Year view's top card: spent against budget, average and biggest month, income and what's left. */
@Composable
private fun YearHero(y: YearView, privacy: Boolean) {
    val t = y.totals
    val live = y.months.filter { it.hasData && it.state != "future" }
    val biggest = live.maxByOrNull { it.spent }
    val frac = if (t.budget > 0) t.spent.toDouble() / t.budget else 0.0
    Card(Modifier.testTag("year-hero"), brush = Brush.radialGradient(listOf(EpochColors.Accent.copy(alpha = 0.16f), EpochColors.Surface), radius = 900f, center = Offset(0f, 0f))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            EIcon("barChart", tint = EpochColors.Muted, size = 15.dp)
            Spacer(Modifier.width(6.dp))
            Text("Spent in ${y.year}" + if (y.isCurrentYear) " so far" else "", color = EpochColors.Muted, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        }
        MoneyText(t.spent, privacy, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 4.dp))
        if (t.budget > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("of ", color = EpochColors.Muted, fontSize = 14.sp)
                MoneyText(t.budget, privacy, fontWeight = FontWeight.SemiBold)
                Text(" budgeted", color = EpochColors.Muted, fontSize = 14.sp)
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(EpochColors.Surface3)) {
                Box(
                    Modifier.fillMaxWidth(frac.coerceIn(0.0, 1.0).toFloat()).height(10.dp).clip(RoundedCornerShape(5.dp))
                        .background(if (frac > 1) Brush.linearGradient(listOf(EpochColors.Red, EpochColors.Red)) else EpochColors.Primary),
                )
            }
            Spacer(Modifier.height(6.dp))
            Row {
                Text(plural(y.completeMonths, "finished month"), fontSize = 11.5.sp, color = EpochColors.Faint)
                Spacer(Modifier.weight(1f))
                Text("${Math.round(frac * 100)}% of the budget used", fontSize = 11.5.sp, color = EpochColors.Faint)
            }
        } else {
            Text("No plans this year", color = EpochColors.Muted, fontSize = 14.sp)
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatBox("Average month", "calendar", Modifier.weight(1f), sub = if (y.avgMonthly != null) "over ${plural(y.completeMonths, "finished month")}" else "once a month is finished") {
                if (y.avgMonthly != null) MoneyText(y.avgMonthly, privacy, style = MaterialTheme.typography.titleLarge) else Text("—", style = MaterialTheme.typography.titleLarge)
            }
            StatBox("Biggest month", "up", Modifier.weight(1f), sub = biggest?.let { Ledger.monthLabel(it.month) } ?: "") {
                if (biggest != null) MoneyText(biggest.spent, privacy, style = MaterialTheme.typography.titleLarge) else Text("—", style = MaterialTheme.typography.titleLarge)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val extra = if (privacy) "$•••" else fmt(t.extraIncome)
            StatBox("Income", "piggy", Modifier.weight(1f), sub = if (t.extraIncome != 0L) "including $extra extra" else if (t.income > 0) "from this year's plans" else "no income in the plans") {
                MoneyText(t.income + t.extraIncome, privacy, style = MaterialTheme.typography.titleLarge)
            }
            if (t.income > 0) {
                val left = t.saved
                StatBox(if (left >= 0) "Left over" else "Short", "wallet", Modifier.weight(1f), sub = "income minus spending") {
                    MoneyText(kotlin.math.abs(left), privacy, style = MaterialTheme.typography.titleLarge, color = if (left >= 0) EpochColors.Green else EpochColors.Red)
                }
            } else {
                StatBox("Shared bills", "pin", Modifier.weight(1f), sub = "fixed bills, one tap") {
                    MoneyText(y.sharedBills, privacy, style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
}

/** Twelve bars of spending with each month's budget as a line. Tap a month for its numbers; tap again to open it. */
@Composable
private fun YearChart(y: YearView, privacy: Boolean, vm: BudgetViewModel) {
    var selected by remember(y.year) { mutableStateOf<String?>(null) }
    val max = maxOf(1L, y.months.maxOf { maxOf(it.spent, it.budget) })
    Card(Modifier.testTag("year-chart")) {
        CardHeader("barChart", "Month by month") {
            Box(Modifier.size(9.dp).clip(RoundedCornerShape(2.dp)).background(EpochColors.Accent))
            Text(" spent  ", fontSize = 11.5.sp, color = EpochColors.Muted)
            Box(Modifier.width(12.dp).height(2.dp).background(EpochColors.Text.copy(alpha = 0.55f)))
            Text(" budget", fontSize = 11.5.sp, color = EpochColors.Muted)
        }
        Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            y.months.forEach { m ->
                val isSel = selected == m.month
                Box(
                    Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(6.dp))
                        .background(if (isSel) EpochColors.Surface2 else Color.Transparent)
                        .clickable {
                            if (isSel && m.state != "future") vm.openMonthFromYear(m.month) else selected = m.month
                        }
                        .testTag("ym-${m.month}"),
                ) {
                    Canvas(Modifier.fillMaxSize().padding(horizontal = 3.dp)) {
                        val h = size.height
                        val bh = if (m.spent > 0) maxOf(3.dp.toPx(), m.spent.toFloat() / max * h) else 2.dp.toPx()
                        val over = m.budget > 0 && m.spent > m.budget
                        val color = when {
                            m.state == "future" || !m.hasData -> EpochColors.Surface3
                            over -> EpochColors.Red.copy(alpha = if (isSel) 1f else 0.8f)
                            m.state == "current" -> EpochColors.Accent2
                            else -> EpochColors.Accent.copy(alpha = if (isSel) 1f else 0.8f)
                        }
                        drawRoundRect(color, topLeft = Offset(0f, h - bh), size = Size(size.width, bh), cornerRadius = CornerRadius(4.dp.toPx()))
                        if (m.budget > 0) {
                            val by = h - m.budget.toFloat() / max * h
                            drawLine(Color.White.copy(alpha = 0.6f), Offset(-2.dp.toPx(), by), Offset(size.width + 2.dp.toPx(), by), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            y.months.forEach { m ->
                Text(m.short.take(1), Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 11.sp,
                    color = if (selected == m.month) EpochColors.Text else EpochColors.Faint,
                    fontWeight = if (selected == m.month) FontWeight.Bold else FontWeight.Normal)
            }
        }
        Spacer(Modifier.height(10.dp))
        val m = y.months.firstOrNull { it.month == selected }
        Text(
            if (m == null) "Tap a month for its numbers, then tap it again to open it." else describeMonth(m, privacy),
            fontSize = 13.sp, color = if (m == null) EpochColors.Muted else EpochColors.Text, lineHeight = 18.sp,
            modifier = Modifier.testTag("year-tip"),
        )
    }
}

/** The sentence shown when a month's bar is tapped. */
private fun describeMonth(m: MonthSummary, privacy: Boolean): String {
    val f: (Long) -> String = { if (privacy) "$•••" else Ledger.formatMoney(it) }
    val label = Ledger.monthLabel(m.month)
    return when {
        m.state == "future" -> "$label hasn't started yet."
        !m.hasData -> "$label: nothing logged."
        else -> buildString {
            append("$label: ${f(m.spent)} spent")
            if (m.budget > 0) {
                val d = m.budget - m.spent
                append(" of ${f(m.budget)}, ${f(kotlin.math.abs(d))} ${if (d >= 0) "under" else "over"}")
            }
            if (m.extraIncome != 0L) append(", ${f(m.extraIncome)} extra income")
            if (m.state == "current") append(" (so far)")
            append(". Tap again to open it.")
        }
    }
}

/** The categories that are changing the most, recent months against earlier ones. */
@Composable
private fun YearTrends(y: YearView, privacy: Boolean) {
    Card(Modifier.testTag("year-trends")) {
        CardHeader("trending", "Trends")
        if (y.trendRecentMonths == 0) {
            Text("Trends show up once ${y.year} has two finished months. They compare your latest months with the ones before, so you can see which categories are creeping up.",
                fontSize = 13.sp, color = EpochColors.Muted, lineHeight = 18.sp)
            return@Card
        }
        val span = if (y.trendRecentMonths == 1) "Last month" else "The last ${y.trendRecentMonths} months"
        Text("$span compared with the ${plural(y.trendEarlierMonths, "month")} before, fixed bills aside.", fontSize = 12.sp, color = EpochColors.Faint)
        Spacer(Modifier.height(6.dp))
        val moving = y.categories.filter { !it.fixed && it.trendPct != null && kotlin.math.abs(it.trendPct) >= 10 && kotlin.math.abs((it.recentAvg ?: 0) - (it.earlierAvg ?: 0)) >= 500 }
            .sortedByDescending { kotlin.math.abs(it.trendPct!!) }.take(5)
        if (moving.isEmpty()) {
            Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                EIcon("checkCircle", tint = EpochColors.Green, size = 22.dp)
                Spacer(Modifier.width(10.dp))
                Text("Steady: no everyday category moved more than 10%.", fontSize = 13.sp, color = EpochColors.Muted)
            }
        }
        val f: (Long?) -> String = { if (privacy) "$•••" else Ledger.formatMoney(it ?: 0) }
        moving.forEach { c ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                CatChip(c.icon, hexColor(c.color), size = 34.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text("About ${f(c.recentAvg)} a month now, ${if (c.trendPct!! > 0) "up" else "down"} from ${f(c.earlierAvg)}",
                        fontSize = 12.sp, color = EpochColors.Muted, lineHeight = 16.sp)
                }
                Spacer(Modifier.width(8.dp))
                TrendBadge(c.trendPct)
            }
        }
    }
}

/** The small up / down / flat percentage label ("fixed" for fixed bills). */
@Composable
fun TrendBadge(pct: Int?, fixed: Boolean = false) {
    val (text, fg, icon) = when {
        fixed -> Triple("fixed", EpochColors.Muted, null)
        pct == null -> Triple("—", EpochColors.Muted, null)
        pct == 0 -> Triple("0%", EpochColors.Muted, "minus")
        pct > 0 -> Triple("$pct%", EpochColors.Red, "trending")
        else -> Triple("${-pct}%", EpochColors.Green, "trendingDown")
    }
    val bg = if (fg == EpochColors.Muted) EpochColors.Surface2 else fg.copy(alpha = 0.14f)
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { EIcon(icon, tint = fg, size = 12.dp); Spacer(Modifier.width(3.dp)) }
        Text(text, color = fg, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
    }
}

/** "Who spent what" for the year. */
@Composable
private fun YearPeople(y: YearView, named: List<app.epoch.budget.core.YearPerson>, privacy: Boolean) {
    val total = named.sumOf { maxOf(0L, it.spent) }
    Card(Modifier.testTag("year-people")) {
        CardHeader("users", "Who spent what in ${y.year}")
        named.forEach { p ->
            val share = if (total > 0) maxOf(0L, p.spent).toFloat() / total else 0f
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(p.name, 32.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        MoneyText(p.spent, privacy, fontWeight = FontWeight.Bold)
                    }
                    Text(plural(p.count, "purchase") + " · ${(share * 100).toInt()}%", fontSize = 12.sp, color = EpochColors.Muted)
                    Spacer(Modifier.height(5.dp))
                    ShareBar(share, avatarColor(p.name))
                }
            }
        }
        if (y.sharedBills != 0L) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                CatChip("pin", EpochColors.Muted, size = 32.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Shared bills", fontWeight = FontWeight.SemiBold)
                    Text("Fixed bills logged with one tap", fontSize = 12.sp, color = EpochColors.Muted)
                }
                MoneyText(y.sharedBills, privacy, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** The heading above the year's categories, with the sort menu. */
@Composable
private fun YearCategoriesHeader(state: UiState, vm: BudgetViewModel) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        EIcon("target", tint = EpochColors.Muted, size = 16.dp)
        Spacer(Modifier.width(8.dp))
        Text("Categories over the year", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Spacer(Modifier.weight(1f))
        Box {
            Row(
                Modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, EpochColors.BorderStrong, RoundedCornerShape(10.dp))
                    .clickable { menu = true }.testTag("year-sort").padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EIcon("sliders", tint = EpochColors.Muted, size = 14.dp)
                Spacer(Modifier.width(6.dp))
                Text(state.yearSort.label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(4.dp))
                EIcon("down", tint = EpochColors.Muted, size = 14.dp)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = EpochColors.Surface2) {
                YearSort.entries.forEach { o ->
                    DropdownMenuItem(
                        text = { Text(o.label, fontWeight = if (o == state.yearSort) FontWeight.Bold else FontWeight.Normal) },
                        trailingIcon = { if (o == state.yearSort) EIcon("check", tint = EpochColors.Accent, size = 16.dp) },
                        onClick = { menu = false; vm.setYearSort(o) },
                        modifier = Modifier.testTag("ysort-${o.name}"),
                    )
                }
            }
        }
    }
}

/** One category over the year: total, trend, a twelve-month sparkline and its monthly average. */
@Composable
private fun YearCategoryRow(c: YearCategory, y: YearView, privacy: Boolean) {
    val color = hexColor(c.color)
    val f: (Long) -> String = { if (privacy) "$•••" else Ledger.formatMoney(it) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(EpochColors.Surface)
            .border(1.dp, EpochColors.Border, RoundedCornerShape(18.dp)).padding(14.dp).testTag("yc-${c.id}"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CatChip(c.icon, color, size = 36.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(c.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val over = c.budget > 0 && c.total > c.budget
                Text(
                    when {
                        c.fixed -> "Fixed bill"
                        c.budget > 0 -> "${f(kotlin.math.abs(c.budget - c.total))} ${if (over) "over" else "under"} budget"
                        else -> "Not in the plan"
                    },
                    fontSize = 12.sp, color = if (over && !c.fixed) EpochColors.Red else EpochColors.Muted, maxLines = 1,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                MoneyText(c.total, privacy, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(3.dp))
                TrendBadge(c.trendPct, c.fixed)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Canvas(Modifier.weight(1f).height(28.dp)) {
                val gap = 3.dp.toPx()
                val bw = (size.width - gap * 11) / 12
                val max = maxOf(1L, c.monthly.maxOf { it ?: 0L })
                c.monthly.forEachIndexed { i, v ->
                    val bh = if ((v ?: 0) > 0) maxOf(2.dp.toPx(), v!!.toFloat() / max * size.height) else 1.5.dp.toPx()
                    val col = when {
                        v == null -> EpochColors.Surface2
                        v > 0 -> color.copy(alpha = if (y.months[i].state == "current") 0.55f else 1f)
                        else -> EpochColors.Surface3
                    }
                    drawRoundRect(col, topLeft = Offset(i * (bw + gap), size.height - bh), size = Size(bw, bh), cornerRadius = CornerRadius(1.5.dp.toPx()))
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(if (c.avg != null) "${f(c.avg)} a month" else "", fontSize = 12.sp, color = EpochColors.Muted)
        }
    }
}

// ───────────────────────── CSV export ─────────────────────────

/** Asks where to save a CSV the view model has built (Android's own "save as" screen), then writes it. */
@Composable
fun ExportSaver(state: UiState, vm: BudgetViewModel) {
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> vm.finishExport(uri) }
    val zip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> vm.finishExport(uri) }
    val pending = state.pendingExport
    LaunchedEffect(pending) {
        if (pending != null) {
            runCatching { (if (pending.mime == "application/zip") zip else csv).launch(pending.fileName) }.onFailure { vm.finishExport(null) }
        }
    }
}

/** Settings' Export section. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportSetting(state: UiState, vm: BudgetViewModel) {
    val month = state.month
    val year = month.substring(0, 4)
    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SoftButton("${Ledger.monthLabel(month)} transactions", Modifier.testTag("export-month"), icon = "download") { vm.prepareExport("month", month) }
            SoftButton("$year transactions", Modifier.testTag("export-year-tx"), icon = "download") { vm.prepareExport("year", month) }
            SoftButton("$year by category and month", Modifier.testTag("export-summary"), icon = "sheet") { vm.prepareExport("summary", month) }
            SoftButton("Everything", Modifier.testTag("export-all"), icon = "download") { vm.prepareExport("all", month) }
        }
        Spacer(Modifier.height(8.dp))
        Text("Android asks where to save each file. Amounts are plain numbers, so they add up in Excel, Google Sheets or LibreOffice.", fontSize = 11.5.sp, color = EpochColors.Faint)
    }
}
