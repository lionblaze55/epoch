package app.epoch.budget.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.epoch.budget.core.CategoryView
import app.epoch.budget.core.Ledger
import app.epoch.budget.core.PaceStatus
import java.util.Locale

/*
 * Small building blocks shared by every screen: money and text formatting, avatars, pills, cards,
 * buttons, bars, icons and empty states. If two screens need the same piece of UI, it belongs here.
 * Colours and type come from Theme.kt; icon names from IconRes.kt (generated).
 */

private val colorCache = java.util.concurrent.ConcurrentHashMap<String, Color>()

/** Parsed once per distinct hex string; called from many list rows on every recomposition. */
fun hexColor(hex: String): Color = colorCache.getOrPut(hex) {
    try { Color(android.graphics.Color.parseColor(hex)) } catch (e: Exception) { Color(0xFF7C8DA6) }
}

private val Y_PLURAL = Regex("[^aeiou]y$")

/** Cents → "$1,234.56". */
fun fmt(cents: Long): String = Ledger.formatMoney(cents)

/** Compact money for tiles and donut centres: $1,234 / $12.3k (same as the web app). */
fun fmtShort(cents: Long): String {
    val v = kotlin.math.abs(cents) / 100.0
    val sign = if (cents < 0) "-" else ""
    return if (v >= 10_000) sign + "$" + String.format(Locale.US, "%.1fk", v / 1000) else sign + "$" + String.format(Locale.US, "%,d", Math.round(v))
}

/** Cents → "1234.56", for putting an amount into a text box. */
fun centsToField(c: Long): String = String.format(Locale.US, "%.2f", c / 100.0)

/** Parses a money field (accepts inline math like 450+120). */
fun parseMoney(text: String): Long? = Ledger.evalExpression(text.replace("$", ""))?.let { Ledger.toCents(it) }

/** A percentage for display: whole numbers without decimals, others with one. */
fun pctText(p: Double): String {
    val r = Math.round(p * 10) / 10.0
    return if (r == Math.floor(r)) r.toLong().toString() else String.format(Locale.US, "%.1f", r)
}

/** "1 entry", "2 entries", "3 files": a count with its noun. Adds "s", or turns a consonant + "y" into "ies". */
fun plural(n: Int, word: String): String =
    "$n " + if (n == 1) word else if (Y_PLURAL.containsMatchIn(word)) word.dropLast(1) + "ies" else word + "s"

private val AVATAR_COLORS = listOf("#7C8CFF", "#EF5DA8", "#34C38F", "#F5A524", "#22B8CF", "#9B7BF4", "#FF8A4C", "#2EC4B6")

/** Same hash as the web app so a person has the same avatar colour everywhere. */
fun avatarColor(name: String): Color {
    var x = 0u
    for (ch in name) x = x * 31u + ch.code.toUInt()
    return hexColor(AVATAR_COLORS[(x % AVATAR_COLORS.size.toUInt()).toInt()])
}

/** The small vibrations for key taps, a successful save and a rejected input. */
object Haptics {
    /** A light tick for a key press. */
    fun tap(view: View) { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
    /** A firmer tick for a successful save. */
    fun confirm(view: View) {
        view.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
    }
    /** The "that didn't work" buzz. */
    fun reject(view: View) {
        view.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS)
    }
}

/** Masks digits in text fields while privacy mode is on (works on every API level). */
object PrivacyMask : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText =
        TransformedText(AnnotatedString(text.text.map { if (it.isDigit()) '•' else it }.joinToString("")), OffsetMapping.Identity)
}

// ───────────────────────── icons ─────────────────────────
@Composable
fun EIcon(key: String, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current, size: Dp = 20.dp, contentDescription: String? = null) {
    Icon(painterResource(IconRes.of(key)), contentDescription, modifier.size(size), tint = tint)
}

/** Category icon on a tinted rounded square: the core visual unit of Epoch. */
@Composable
fun CatChip(icon: String, color: Color, modifier: Modifier = Modifier, size: Dp = 36.dp, onClick: (() -> Unit)? = null) {
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.31f))
            .background(color.copy(alpha = 0.17f))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) { EIcon(icon, tint = color, size = size * 0.5f) }
}

/** The round badge with a person's initial, in their colour. */
@Composable
fun Avatar(name: String, size: Dp = 28.dp) {
    val n = name.trim().ifEmpty { "?" }
    Box(Modifier.size(size).clip(CircleShape).background(avatarColor(n)), contentAlignment = Alignment.Center) {
        Text(n.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = (size.value * 0.42f).sp, maxLines = 1)
    }
}

/** A small rounded label with an optional icon. */
@Composable
fun Pill(text: String, icon: String?, fg: Color, bg: Color, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(bg).padding(start = if (icon != null) 7.dp else 9.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { EIcon(icon, tint = fg, size = 12.dp); Spacer(Modifier.width(4.dp)) }
        Text(text, color = fg, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** The "On track" / "Ahead of pace" / "Over" label for a category. */
@Composable
fun StatusPill(c: CategoryView) = when {
    c.status == PaceStatus.OVER -> Pill("Over", "alert", EpochColors.Red, EpochColors.Red.copy(alpha = 0.13f))
    c.status == PaceStatus.AHEAD -> Pill("Ahead of pace", "trending", EpochColors.Amber, EpochColors.Amber.copy(alpha = 0.12f))
    c.fixedRecurring && c.fixedStamped -> Pill("Paid", "check", EpochColors.Muted, EpochColors.Surface3)
    else -> Pill("On track", "checkCircle", EpochColors.Green, EpochColors.Green.copy(alpha = 0.12f))
}

/** Epoch logo mark: a ring of three arcs (same geometry as the web favicon). */
@Composable
fun LogoMark(size: Dp) {
    // Same ring as the launcher icon and docs/favicon.svg: three arcs with even gaps.
    Canvas(Modifier.size(size)) {
        val s = this.size.width / 32f
        val stroke = 7f * s
        val tl = Offset(5.5f * s, 5.5f * s)
        val sz = Size(21f * s, 21f * s)
        drawArc(EpochColors.Surface3, 0f, 360f, false, tl, sz, style = Stroke(stroke))
        drawArc(Color(0xFF7C8CFF), -75.08f, 80.09f, false, tl, sz, style = Stroke(stroke, cap = StrokeCap.Round))
        drawArc(Color(0xFF34D399), 50.85f, 71.2f, false, tl, sz, style = Stroke(stroke, cap = StrokeCap.Round))
        drawArc(Color(0xFFF5A524), 167.88f, 71.2f, false, tl, sz, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

/** Gradient primary button. */
@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, icon: String? = null, enabled: Boolean = true, height: Dp = 52.dp, onClick: () -> Unit) {
    Row(
        modifier
            .height(height)
            .clip(RoundedCornerShape(16.dp))
            .background(if (enabled) EpochColors.Primary else SolidColor(EpochColors.Surface3))
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.5f)
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { EIcon(icon, tint = Color.White, size = 20.dp); Spacer(Modifier.width(8.dp)) }
        Text(text, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1)
    }
}

/** Quiet secondary button with an optional icon. */
@Composable
fun SoftButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: String? = null,
    tint: Color = EpochColors.Text,
    height: Dp? = null, // fixed height, to line up with a PrimaryButton in the same row
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(if (height != null) 16.dp else 12.dp)
    Row(
        modifier
            .then(if (height != null) Modifier.height(height) else Modifier)
            .clip(shape)
            .background(EpochColors.Surface2)
            .border(1.dp, EpochColors.BorderStrong, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = if (height != null) 0.dp else 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { EIcon(icon, tint = tint, size = 15.dp); Spacer(Modifier.width(6.dp)) }
        Text(text, color = tint, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
    }
}

/** Dollar amount that blurs (API 31+) and is masked (all APIs) in privacy mode. */
@Composable
fun MoneyText(
    cents: Long,
    privacy: Boolean,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    short: Boolean = false,
    plus: Boolean = false,
) {
    val text = (if (plus) "+" else "") + if (privacy) "$•••••" else if (short) fmtShort(cents) else fmt(cents)
    Text(
        text = text,
        modifier = if (privacy && Build.VERSION.SDK_INT >= 31) modifier.blur(6.dp) else modifier,
        style = style, color = color, fontWeight = fontWeight, maxLines = 1, overflow = TextOverflow.Clip,
    )
}

/**
 * Numeric text field that shows the formatted value when unfocused and keeps the user's raw
 * text while focused, so external changes (sliders) don't fight with typing.
 */
@Composable
fun NumberField(
    value: String,
    onValue: (String) -> Unit,
    modifier: Modifier = Modifier,
    prefix: String? = null,
    suffix: String? = null,
    privacy: Boolean = false,
    enabled: Boolean = true,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
    label: String? = null,
) {
    var focused by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(value) }
    LaunchedEffect(value, focused) { if (!focused) text = value }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; onValue(it) },
        modifier = modifier.onFocusChanged { focused = it.isFocused },
        singleLine = true,
        enabled = enabled,
        textStyle = textStyle,
        prefix = prefix?.let { { Text(it, color = EpochColors.Faint, fontWeight = FontWeight.SemiBold) } },
        suffix = suffix?.let { { Text(it, color = EpochColors.Faint) } },
        label = label?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        visualTransformation = if (privacy) PrivacyMask else VisualTransformation.None,
        shape = RoundedCornerShape(12.dp),
        colors = fieldColors(),
    )
}

/** The colours every text box in the app uses. */
@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor = EpochColors.Surface2,
    focusedContainerColor = EpochColors.Surface2,
    disabledContainerColor = EpochColors.Surface2,
    unfocusedBorderColor = EpochColors.BorderStrong,
    focusedBorderColor = EpochColors.Accent,
    disabledBorderColor = EpochColors.Border,
)

/** The rounded panel most content sits in. */
@Composable
fun Card(modifier: Modifier = Modifier, padding: Dp = 16.dp, brush: Brush? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .then(if (brush != null) Modifier.background(brush) else Modifier.background(EpochColors.Surface))
            .border(1.dp, EpochColors.Border, RoundedCornerShape(20.dp))
            .padding(padding),
        content = content,
    )
}

/** A card's title row: icon, title, and optional content on the right. */
@Composable
fun CardHeader(icon: String, title: String, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        EIcon(icon, tint = EpochColors.Muted, size = 16.dp)
        Spacer(Modifier.width(8.dp))
        Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

/** One small labelled number inside a top card. */
@Composable
fun StatBox(label: String, icon: String, modifier: Modifier = Modifier, sub: String? = null, content: @Composable () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(EpochColors.Surface2)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            EIcon(icon, tint = EpochColors.Muted, size = 13.dp)
            Spacer(Modifier.width(5.dp))
            Text(label, color = EpochColors.Muted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Spacer(Modifier.height(3.dp))
        content()
        if (sub != null) Text(sub, color = EpochColors.Faint, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Progress bar with an optional vertical "today" pacing marker. */
@Composable
fun PaceBar(fraction: Double, elapsed: Double?, fill: Brush, modifier: Modifier = Modifier, thick: Boolean = false) {
    val h = if (thick) 12.dp else 8.dp
    Canvas(modifier.fillMaxWidth().height(h + 10.dp)) {
        val bh = h.toPx()
        val top = (size.height - bh) / 2
        val r = CornerRadius(bh / 2, bh / 2)
        drawRoundRect(EpochColors.Surface3, topLeft = Offset(0f, top), size = Size(size.width, bh), cornerRadius = r)
        val w = (fraction.coerceIn(0.0, 1.0) * size.width).toFloat()
        if (w > 0f) drawRoundRect(fill, topLeft = Offset(0f, top), size = Size(w.coerceAtLeast(bh), bh), cornerRadius = r)
        if (elapsed != null) {
            val x = (elapsed.coerceIn(0.0, 1.0) * size.width).toFloat()
            drawRoundRect(EpochColors.Surface, topLeft = Offset(x - 2.dp.toPx(), 0f), size = Size(4.dp.toPx(), size.height), cornerRadius = CornerRadius(2.dp.toPx()))
            drawRoundRect(EpochColors.Text, topLeft = Offset(x - 1.dp.toPx(), 1.dp.toPx()), size = Size(2.dp.toPx(), size.height - 2.dp.toPx()), cornerRadius = CornerRadius(1.dp.toPx()))
        }
    }
}

/** The fill for a category's bar: its own colour normally, amber when ahead of pace, red when over. */
fun statusBrush(status: PaceStatus, base: Color): Brush = SolidColor(
    when (status) {
        PaceStatus.OVER -> EpochColors.Red
        PaceStatus.AHEAD -> EpochColors.Amber
        PaceStatus.OK -> base
    },
)

/** A small capitalised heading between groups of content. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), color = EpochColors.Faint, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

/** The centred icon, title and text shown when there's nothing to display. */
@Composable
fun EmptyState(icon: String, title: String, text: String, modifier: Modifier = Modifier, actions: @Composable ColumnScope.() -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(20.dp)).background(EpochColors.Accent.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
            EIcon(icon, tint = EpochColors.Accent, size = 30.dp)
        }
        Spacer(Modifier.height(16.dp))
        Text(title, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = EpochColors.Text)
        Spacer(Modifier.height(6.dp))
        Text(text, color = EpochColors.Muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center, lineHeight = 20.sp)
        Spacer(Modifier.height(18.dp))
        actions()
    }
}

/** A person as a small pill: avatar and name. Used wherever you pick or filter by person. */
@Composable
fun PersonChip(name: String, selected: Boolean, modifier: Modifier = Modifier, label: String = name, onClick: () -> Unit) {
    val color = avatarColor(name)
    Row(
        modifier
            .height(32.dp)
            .clip(RoundedCornerShape(50))
            .background(if (selected) color.copy(alpha = 0.16f) else EpochColors.Surface)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) color else EpochColors.Border, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(start = 4.dp, end = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(name, 24.dp)
        Spacer(Modifier.width(7.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, color = if (selected) EpochColors.Text else EpochColors.Muted)
    }
}

/** A thin share bar (0..1) used in the per-person breakdowns. */
@Composable
fun ShareBar(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(EpochColors.Surface3)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(6.dp).clip(RoundedCornerShape(3.dp)).background(color))
    }
}
