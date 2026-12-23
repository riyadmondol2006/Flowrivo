package com.riyadm.flowrivo

import com.riyadm.flowrivo.engine.SensorTriggers.sway
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** Physical activity is worked out from about five seconds of movement. Above 1.2 counts as walking, above 5 as running. */
class WalkingTest {
    private fun steps(strength: Double, readings: Int = 80) = List(readings) { i -> (9.8 + strength * sin(2 * PI * 2 * i * 5 / readings)).toFloat() }

    @Test fun steadyStepsCountHoweverManyReadings() { for (n in listOf(25, 40, 80, 250)) assertTrue("$n readings: ${sway(steps(3.0, n))}", sway(steps(3.0, n)) in 1.2..5.0) }
    @Test fun runningIsStronger() { assertTrue(sway(steps(10.0)) > 5) }
    @Test fun oneShakeIsNotAWalk() { assertTrue(sway(List(80) { i -> if (i in 20..34) 9.8f + 20f * (if (i % 2 == 0) 1 else -1) else 9.8f }) < 1.2) }
    @Test fun lyingStillIsStill() { assertEquals(0.0, sway(List(80) { 9.8f }), 0.01); assertEquals(0.0, sway(emptyList()), 0.0); assertEquals(0.0, sway(listOf(9.8f, 20f)), 0.0) }
}
