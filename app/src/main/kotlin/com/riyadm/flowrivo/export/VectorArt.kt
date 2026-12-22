package com.riyadm.flowrivo.export

import androidx.compose.ui.graphics.vector.*

/** Draws icons as compiled vector drawables, which stay sharp at every size and weigh a few hundred bytes. */
object VectorArt {
    private const val DIMEN = 0x05; private const val FLOAT = 0x04; private const val COLOR = 0x1C
    private fun XmlElement.num(name: String, res: Int, v: Float) = put(name, res).run { type = FLOAT; data = v.toRawBits(); raw = null }
    private fun XmlElement.dp(name: String, res: Int, v: Int) = put(name, res).run { type = DIMEN; data = v shl 8 or 1; raw = null }

    /** [paths] on a square of [size] dp and [view] units, shrunk to [fit] units and centred. */
    fun drawable(size: Int, view: Float, paths: List<String>, color: Int, from: Float = view, fit: Float = view): ByteArray {
        val box = XmlElement("group", line = 2).apply { val s = fit / from; num("scaleX", 0x01010324, s); num("scaleY", 0x01010325, s); num("translateX", 0x0101045A, (view - fit) / 2); num("translateY", 0x0101045B, (view - fit) / 2) }
        paths.forEach { d -> box.children += XmlElement("path", line = 3).apply { put("fillColor", 0x01010404).run { type = COLOR; data = color; raw = null }; put("pathData", 0x01010405).set(d) } }
        return Axml(XmlElement("vector", line = 1, spaces = listOf(XmlSpace("android", Axml.ANDROID, 1, 1))).apply { dp("height", 0x01010155, size); dp("width", 0x01010159, size); num("viewportWidth", 0x01010402, view); num("viewportHeight", 0x01010403, view); children += box }, true).write()
    }
    fun fill(color: Int) = drawable(108, 108f, listOf("M0,0h108v108h-108z"), color)

    /** The shapes of one of the app's own icons as path text. */
    fun paths(v: ImageVector): List<String> = buildList { fun walk(g: VectorGroup) { g.forEach { n -> when (n) { is VectorPath -> add(text(n.pathData)); is VectorGroup -> walk(n) } } }; walk(v.root) }
    fun text(l: List<PathNode>): String = l.joinToString("") { n -> when (n) {
        is PathNode.Close -> "z"
        is PathNode.MoveTo -> p('M', n.x, n.y); is PathNode.RelativeMoveTo -> p('m', n.dx, n.dy); is PathNode.LineTo -> p('L', n.x, n.y); is PathNode.RelativeLineTo -> p('l', n.dx, n.dy)
        is PathNode.HorizontalTo -> p('H', n.x); is PathNode.RelativeHorizontalTo -> p('h', n.dx); is PathNode.VerticalTo -> p('V', n.y); is PathNode.RelativeVerticalTo -> p('v', n.dy)
        is PathNode.CurveTo -> p('C', n.x1, n.y1, n.x2, n.y2, n.x3, n.y3); is PathNode.RelativeCurveTo -> p('c', n.dx1, n.dy1, n.dx2, n.dy2, n.dx3, n.dy3); is PathNode.ReflectiveCurveTo -> p('S', n.x1, n.y1, n.x2, n.y2); is PathNode.RelativeReflectiveCurveTo -> p('s', n.dx1, n.dy1, n.dx2, n.dy2)
        is PathNode.QuadTo -> p('Q', n.x1, n.y1, n.x2, n.y2); is PathNode.RelativeQuadTo -> p('q', n.dx1, n.dy1, n.dx2, n.dy2); is PathNode.ReflectiveQuadTo -> p('T', n.x, n.y); is PathNode.RelativeReflectiveQuadTo -> p('t', n.dx, n.dy)
        is PathNode.ArcTo -> p('A', n.horizontalEllipseRadius, n.verticalEllipseRadius, n.theta, bit(n.isMoreThanHalf), bit(n.isPositiveArc), n.arcStartX, n.arcStartY); is PathNode.RelativeArcTo -> p('a', n.horizontalEllipseRadius, n.verticalEllipseRadius, n.theta, bit(n.isMoreThanHalf), bit(n.isPositiveArc), n.arcStartDx, n.arcStartDy)
    } }
    private fun bit(b: Boolean) = if (b) 1f else 0f
    /** Plain decimals: Android 8's path reader stumbles over 1.0E-4. */
    private fun p(c: Char, vararg v: Float) = c + v.joinToString(",") { f -> java.math.BigDecimal(f.toString()).stripTrailingZeros().toPlainString() }
}
