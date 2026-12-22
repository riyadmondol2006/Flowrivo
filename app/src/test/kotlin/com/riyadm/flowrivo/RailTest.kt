package com.riyadm.flowrivo

import com.riyadm.flowrivo.core.Blocks
import com.riyadm.flowrivo.core.Step
import com.riyadm.flowrivo.ui.widgets.railsOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The flow line only looks joined if each row leaves where the next one starts. */
class RailTest {
    private fun rails(types: List<String>, ran: Set<Int> = emptySet(), done: Boolean = false) = types.map { Step(type = it) }.let { s -> railsOf(s, Blocks.of(s), { it in ran }, done) }
    private val nested = listOf("a", Blocks.IF, "b", Blocks.FOR, Blocks.IF, "c", Blocks.ELSE, "d", Blocks.END_IF, Blocks.END_FOR, Blocks.ELSE, "e", Blocks.END_IF, "f")

    @Test fun rowsJoin() {
        val r = rails(nested); assertEquals(null, r.first().from); assertEquals(null, r.last().to)
        r.zipWithNext { x, y -> assertEquals(x.to, y.lane); assertEquals(x.lane, y.from) }
        r.forEach { assertEquals(it.lane, it.outer.size) }
    }
    @Test fun branchTaken() {
        // a, If, b, skip Otherwise, f
        val t = listOf("a", Blocks.IF, "b", Blocks.ELSE, "c", Blocks.END_IF, "f"); val r = rails(t, setOf(0, 1, 2, 6), true)
        assertTrue(r[1].down); assertFalse(r[1].downTrunk); assertTrue(r[3].up); assertTrue(r[3].downTrunk); assertFalse(r[4].up); assertEquals(listOf(true), r[4].outer); assertTrue(r[5].upTrunk); assertTrue(r[5].down)
    }
    @Test fun branchSkipped() {
        val t = listOf(Blocks.IF, "b", Blocks.END_IF, "f"); val r = rails(t, setOf(0, 3), true)
        assertFalse(r[0].down); assertTrue(r[0].downTrunk); assertEquals(listOf(true), r[1].outer); assertTrue(r[2].upTrunk); assertFalse(r[2].up)
    }
    @Test fun stillRunningInside() { val r = rails(nested, setOf(0, 1, 2)); assertTrue(r[2].up); assertFalse(r[2].down); assertFalse(r[10].up); assertFalse(r[12].up) }
    @Test fun brokenBlocksDontCrash() { rails(listOf(Blocks.END_IF, Blocks.IF, "a")); rails(listOf(Blocks.ELSE)); rails(emptyList()) }
}
