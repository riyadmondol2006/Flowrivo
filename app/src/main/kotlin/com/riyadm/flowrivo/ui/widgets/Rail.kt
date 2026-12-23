package com.riyadm.flowrivo.ui.widgets

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.riyadm.flowrivo.core.Blocks
import com.riyadm.flowrivo.core.Step

/**
 * The part of the flow line one row draws. [lane] is how deep the row sits, [from] and [to] are the lanes of the rows
 * above and below, or null at either end. The other values say which stretches a run has passed through.
 */
@Immutable data class Rail(val lane: Int, val from: Int?, val to: Int?, val outer: List<Boolean> = emptyList(), val up: Boolean = false, val upTrunk: Boolean = false, val down: Boolean = false, val downTrunk: Boolean = false, val trunkIn: Boolean = false, val trunkOut: Boolean = false)

/** Works out every row's rail for a task. [passed] says which steps the latest run has reached. */
fun railsOf(steps: List<Step>, blocks: Blocks, passed: (Int) -> Boolean, finished: Boolean): List<Rail> {
    val d = blocks.depth; val far = steps.indices.lastOrNull(passed) ?: -1
    // The closing rows leave no trace of their own, so they count once the run is beyond them.
    val hit = BooleanArray(steps.size) { i -> passed(i) || far >= 0 && (Blocks.kind(steps[i]) in CLOSING) && blocks.head[i]?.let(passed) == true && (far > i || finished) }
    val trunk = ArrayList<Boolean>(); val open = ArrayList<Int>()
    return steps.indices.map { i ->
        val lane = d[i]; val came = trunk.getOrNull(lane) == true; val wasOpen = open.size > lane
        while (open.size > lane) { open.removeAt(open.lastIndex); trunk.removeAt(trunk.lastIndex) }
        val outer = trunk.toList(); val from = d.getOrNull(i - 1).takeIf { i > 0 }; val to = d.getOrNull(i + 1)
        val next = blocks.nextBranch[i] ?: blocks.end[i]; val into = i + 1 < steps.size && hit[i] && hit[i + 1]
        val past = next != null && hit[i] && hit[next] && !hit[i + 1]
        if (to != null && to > lane) { open += i; trunk += past }
        Rail(lane, from, to, outer, up = i > 0 && hit[i - 1] && hit[i], upTrunk = came, down = into, downTrunk = past, trunkIn = wasOpen, trunkOut = to != null && to > lane && next != null)
    }
}
private val CLOSING = setOf(Blocks.ELSE, Blocks.END_IF, Blocks.END_FOR)

/** Where the node's centre sits, so it lines up with the first line of text at any font size. */
@Composable fun railMid(top: Dp): Dp = top + with(LocalDensity.current) { (MaterialTheme.typography.titleMedium.lineHeight).toDp() / 2 }

/** The flow line: joins steps, bends into a branch and back out, and fills with colour as a run passes. */
@Composable
fun FlowRail(rail: Rail, color: Color, mid: Dp, tight: Boolean = false, node: @Composable () -> Unit) {
    val dim = MaterialTheme.colorScheme.outlineVariant; val gap = if (tight) 13.dp else 18.dp; val lane = rail.lane
    val a by animateFloatAsState(if (rail.up) 1f else 0f, tween(140), label = "in"); val b by animateFloatAsState(if (rail.down) 1f else 0f, tween(200, 100), label = "out")
    val ta by animateFloatAsState(if (rail.upTrunk) 1f else 0f, tween(140), label = "past in"); val tb by animateFloatAsState(if (rail.downTrunk) 1f else 0f, tween(200, 100), label = "past out")
    Box(Modifier.width(36.dp + gap * lane).fillMaxHeight().drawWithCache {
        val w = 2.5.dp.toPx(); val g = gap.toPx(); val x0 = 20.dp.toPx(); val x = x0 + lane * g; val m = mid.toPx(); val h = size.height; val line = Stroke(w); val half = 14.dp.toPx().coerceAtMost(m); val c = half * .56f
        // A bend spans two rows: the upper one draws its first half down to the shared edge, the lower one carries on from there.
        // Both run a little past that edge and the row clips them, so the two halves meet flush.
        fun enter(from: Int) = Path().apply { val y = half; val e = x0 + from * g; if (from == lane) { moveTo(x, 0f); lineTo(x, y) } else { val s = (x + e) / 2; moveTo(s + (e - x) / 8, -(y - c) / 4); lineTo(s, 0f); cubicTo(x + (e - x) / 4, y - (y + c) / 2, x, y - c, x, y) }; lineTo(x, m) }
        fun leave(to: Int) = Path().apply { val y = h - half; val e = x0 + to * g; moveTo(x, m); lineTo(x, y); if (to == lane) lineTo(x, h) else { cubicTo(x, y + c, x + (e - x) / 4, y + (half + c) / 2, (x + e) / 2, h); lineTo((x + e) / 2 + (e - x) / 8, h + (half - c) / 4) } }
        val into = rail.from?.let(::enter); val pastIn = if (rail.trunkIn && rail.from != null && rail.from > lane) enter(lane) else null; val out = rail.to?.let(::leave); val pastOut = if (rail.trunkOut) leave(lane) else null
        val pm = PathMeasure(); fun part(p: Path, f: Float): Path = if (f >= 1f) p else Path().also { q -> pm.setPath(p, false); pm.getSegment(0f, pm.length * f, q, true) }
        val flip = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) -1f else 1f
        onDrawBehind { scale(flip, 1f) {
            rail.outer.forEachIndexed { i, on -> drawLine(if (on) color else dim, Offset(x0 + i * g, 0f), Offset(x0 + i * g, h), w) }
            listOf(into, pastIn, out, pastOut).forEach { if (it != null) drawPath(it, dim, style = line) }
            listOf(into to a, pastIn to ta, out to b, pastOut to tb).forEach { (p, f) -> if (p != null && f > 0) drawPath(part(p, f), color, style = line) }
        } }
    }) { val n = if (tight) 22.dp else 28.dp; Box(Modifier.offset(20.dp + gap * lane - n / 2, mid - n / 2).size(n), Alignment.Center) { node() } }
}

@Composable fun RailNode(icon: ImageVector, fill: Color, ink: Color, desc: String? = null, size: Dp = 28.dp) = Box(Modifier.size(size).clip(CircleShape).background(fill), Alignment.Center) { Icon(icon, desc, Modifier.size(size * .58f), ink) }
/** A quiet dot where a branch or loop closes. */
@Composable fun RailDot(color: Color) = Box(Modifier.size(10.dp).clip(CircleShape).background(color))
