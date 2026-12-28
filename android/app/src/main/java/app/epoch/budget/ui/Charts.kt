package app.epoch.budget.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.atan2
import kotlin.math.sqrt

/** One segment of a donut. */
data class Slice(val id: String, val label: String, val value: Long, val color: Color)

/** One donut ring. [total] scales the ring (0 = sum of slices); [radius] is to the ring's centerline. */
data class Ring(
    val slices: List<Slice>,
    val radius: Dp,
    val thickness: Dp,
    val total: Long = 0,
    val track: Boolean = true,
)

/**
 * Concentric donut chart. Tapping a slice reports its id (null when tapping empty space),
 * which callers use to show details in the centre.
 */
@Composable
fun Donut(
    rings: List<Ring>,
    size: Dp,
    centerTop: String,
    centerBottom: String,
    modifier: Modifier = Modifier,
    centerColor: Color = EpochColors.Text,
    selectedId: String? = null,
    onTap: ((String?) -> Unit)? = null,
) {
    // Keep one gesture handler alive across recompositions; it always reads the latest rings/callback.
    val currentRings by rememberUpdatedState(rings)
    val currentOnTap by rememberUpdatedState(onTap)
    val tappable = onTap != null
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier
                .size(size)
                .pointerInput(tappable) {
                    if (!tappable) return@pointerInput
                    detectTapGestures { p ->
                        val rings = currentRings
                        val onTap = currentOnTap ?: return@detectTapGestures
                        val c = this.size.width / 2f
                        val dx = p.x - c
                        val dy = p.y - c
                        val dist = sqrt(dx * dx + dy * dy)
                        val angle = ((Math.toDegrees(atan2(dy, dx).toDouble()) + 90.0 + 360.0) % 360.0)
                        var hit: String? = null
                        for (ring in rings) {
                            val r = ring.radius.toPx()
                            if (kotlin.math.abs(dist - r) > ring.thickness.toPx() / 2 + 6.dp.toPx()) continue
                            val segs = ring.slices.filter { it.value > 0 }
                            val total = if (ring.total > 0) ring.total else segs.sumOf { it.value }
                            if (total <= 0) continue
                            var acc = 0.0
                            for (s in segs) {
                                val sweep = s.value.toDouble() / total * 360.0
                                if (angle >= acc && angle < acc + sweep && s.color != Color.Transparent) { hit = s.id; break }
                                acc += sweep
                            }
                        }
                        onTap(hit)
                    }
                },
        ) {
            val c = this.size.width / 2f
            for (ring in rings) {
                val r = ring.radius.toPx()
                val stroke = ring.thickness.toPx()
                val topLeft = Offset(c - r, c - r)
                val arcSize = Size(r * 2, r * 2)
                if (ring.track) drawArc(EpochColors.Track, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
                val segs = ring.slices.filter { it.value > 0 }
                val total = if (ring.total > 0) ring.total else segs.sumOf { it.value }
                if (total <= 0) continue
                var start = -90f
                val circumference = (2 * Math.PI * r).toFloat()
                val gapDeg = if (segs.size > 1) (1.6f / circumference) * 360f else 0f
                for (s in segs) {
                    val sweep = (s.value.toDouble() / total * 360.0).toFloat()
                    if (s.color != Color.Transparent) {
                        val dim = selectedId != null && selectedId != s.id
                        val w = if (selectedId == s.id) stroke * 1.18f else stroke
                        drawArc(
                            color = if (dim) s.color.copy(alpha = 0.45f) else s.color,
                            startAngle = start,
                            sweepAngle = (sweep - gapDeg).coerceAtLeast(0.3f),
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(w),
                        )
                    }
                    start += sweep
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = size * 0.55f)) {
            Text(centerTop, color = centerColor, fontWeight = FontWeight.Bold, fontSize = 18.sp, textAlign = TextAlign.Center, maxLines = 1)
            Text(centerBottom, color = EpochColors.Muted, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 2)
        }
    }
}
