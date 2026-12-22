package com.riyadm.flowrivo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ExplainTest {
    private fun spec(id: String, title: String, form: Fields.() -> Unit = {}) = id to TriggerSpec(id, title, TriggerCategory.TIME, TriggerKind.STATE, "", formOf(form).first)
    private val specs = mapOf(
        spec("time.between", "Between times") { text("from", "From", "22:00", true, type = FieldType.TIME); text("to", "To", "07:00", true, type = FieldType.TIME) },
        spec("time.at", "Time") { text("at", "Time", "08:00", true, type = FieldType.TIME); text("days", "Days", type = FieldType.DAYS) },
        spec("time.day", "Day") { text("days", "Days", "1,2,3,4,5", type = FieldType.DAYS); text("dates", "Dates"); text("months", "Months") },
        spec("time.every", "Repeat every") { number("every", "Every", 15, 1); choice("unit", "Unit", "minutes" to "Minutes", "hours" to "Hours") },
        spec("time.sun", "Sunrise or sunset") { choice("event", "At", "sunrise" to "Sunrise", "sunset" to "Sunset"); number("offset", "Minutes after", 0) },
        spec("power.level", "Battery level") { slider("from", "From", 0, 0, 100, "%"); slider("to", "To", 20, 0, 100, "%") },
        spec("power.plugged", "Charging") { choice("source", "Source", "any" to "Any", "wireless" to "Wireless") },
        spec("net.wifi", "Wi-Fi connected") { text("ssid", "Network name", type = FieldType.WIFI) },
        spec("net.bt_connected", "Bluetooth device connected") { text("name", "Device", type = FieldType.BLUETOOTH) },
        spec("place.near", "At a place") { text("place", "Place", required = true, type = FieldType.PLACE); number("radius", "Within", 150, 30) },
        spec("app.open", "App open") { app() },
        spec("display.state", "Screen") { choice("is", "Is", "off" to "Off", "on" to "On", default = "on") },
        spec("var.is", "Variable is") { variable("name", "Variable"); choice("op", "Compare", *Op.entries.map { it.name to it.label }.toTypedArray(), default = "EQ"); text("value", "Value") },
        spec("sys.thing", "Odd new trigger") { text("what", "What") },
    )
    private fun l(type: String, vararg a: Pair<String, String>, not: Boolean = false, hold: Int = 0) = TriggerNode.Leaf(type = type, args = a.toMap(), invert = not, holdSec = hold)
    private fun all(vararg n: TriggerNode) = TriggerNode.Group(mode = GroupMode.ALL, children = n.toList())
    private fun any(vararg n: TriggerNode) = TriggerNode.Group(mode = GroupMode.ANY, children = n.toList())
    private val names = { t: FieldType, raw: String -> if (t == FieldType.APP) raw.split(',').joinToString { it.substringAfterLast('.').replaceFirstChar(Char::uppercaseChar) } else null }
    private fun says(want: String, n: TriggerNode, task: String? = null) = assertEquals(want, Explain.sentence(n, task, specs::get, names))

    @Test fun times() {
        says("When it's between 22:30 and 07:00, every day, run Quiet nights", all(l("time.between", "from" to "22:30", "to" to "07:00"), l("time.day", "days" to "1,2,3,4,5,6,7")), "Quiet nights")
        says("When it's between 22:00 and 07:00 on weekdays", all(l("time.day"), l("time.between")))
        says("When it's 07:30 on Monday and Friday, run HTTP ping", all(l("time.at", "at" to "07:30", "days" to "1,5")), "HTTP ping")
        says("When it's 08:00 or 13:30", all(l("time.at", "at" to "08:00, 13:30")))
        says("When it's a weekday", all(l("time.day")))
        says("When it's the 1st or the last day of the month", all(l("time.day", "days" to "", "dates" to "1,last")))
        says("When it's not the weekend", all(l("time.day", "days" to "6,7", not = true)))
        says("When another 15 minutes have passed", all(l("time.every")))
        says("When it's 30 minutes before sunset", all(l("time.sun", "event" to "sunset", "offset" to "-30")))
    }
    @Test fun battery() {
        says("When the battery is at 20% or less and the phone isn't charging, run Low battery", all(l("power.level"), l("power.plugged", not = true)), "Low battery")
        says("When the battery is at 80% or more", all(l("power.level", "from" to "80", "to" to "100")))
        says("When the battery isn't between 20 and 80%", all(l("power.level", "from" to "20", "to" to "80", not = true)))
        says("When the phone is charging wirelessly for 5 minutes", all(l("power.plugged", "source" to "wireless", hold = 300)))
    }
    @Test fun placesAndDevices() {
        says("When you're within 200 m of your chosen place for 30 seconds or you're on Office-5G", any(l("place.near", "place" to "23.78,90.40", "radius" to "200", hold = 30), l("net.wifi", "ssid" to "Office-5G")))
        says("When you're not on Wi-Fi", all(l("net.wifi", not = true)))
        says("When no Bluetooth device is connected", all(l("net.bt_connected", not = true)))
        says("When Corolla is connected, and either it's a weekday or the screen is on", all(l("net.bt_connected", "name" to "Corolla"), any(l("time.day"), l("display.state", "is" to "on"))))
        says("When Maps or Music is open", all(l("app.open", "app" to "com.maps,com.music")))
        says("When Maps isn't open", all(l("app.open", "app" to "com.maps", not = true)))
    }
    @Test fun groups() {
        val a = l("power.plugged"); val b = l("net.wifi"); val c = l("display.state")
        says("When the phone is charging, you're on Wi-Fi, and the screen is on", all(a, b, c))
        says("When the phone is charging, you're on Wi-Fi or the screen is on", any(a, b, c))
        says("When the phone isn't charging", TriggerNode.Group(mode = GroupMode.NONE, children = listOf(a)))
        says("When none of these is true: the phone is charging; you're on Wi-Fi", TriggerNode.Group(mode = GroupMode.NONE, children = listOf(a, b)))
        says("When something happens", all())
    }
    @Test fun fallback() {
        says("When odd new trigger (blue)", all(l("sys.thing", "what" to "blue")))
        says("When not odd new trigger", all(l("sys.thing", not = true)))
        says("When %Mode equals home", all(l("var.is", "name" to "Mode", "value" to "home")))
        assertFalse("—" in Explain.trigger(l("nope"), specs::get))
    }
    @Test fun details() {
        assertEquals("Every day", Explain.detail(l("time.day", "days" to ""), specs::get)); assertEquals("On weekdays", Explain.detail(l("time.day"), specs::get)); assertEquals("It's not a weekday", Explain.detail(l("time.day", not = true), specs::get))
        assertEquals("It's between 22:00 and 07:00", Explain.detail(l("time.between"), specs::get)); assertEquals("", Explain.detail(l("net.airplane"), specs::get)); assertEquals("Airplane mode is off", Explain.detail(l("net.airplane", not = true), specs::get))
    }
    @Test fun spans() { assertEquals("30 seconds", Explain.span(30)); assertEquals("1 minute 30 seconds", Explain.span(90)); assertEquals("1 hour", Explain.span(3600)); assertEquals("0 seconds", Explain.span(0)) }
}
