package com.riyadm.flowrivo

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper

private const val X = "net.dinglisch.android.tasker.extras."
private const val BUNDLE = "com.twofortyfouram.locale.intent.extra.BUNDLE"

/** Behaves the way published plugins do. What it does is chosen by "mode" in its settings. */
class TestPlugin : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val b = i.getBundleExtra(BUNDLE) ?: Bundle()
        when (i.action) {
            // adb shell am broadcast -n …/.TestPlugin -a com.riyadm.flowrivo.TEST_PLUGIN --es text hello: something happened
            "com.riyadm.flowrivo.TEST_PLUGIN" -> {
                on = i.getStringExtra("state") ?: on
                c.sendBroadcast(Intent("com.twofortyfouram.locale.intent.action.REQUEST_QUERY").putExtra("com.twofortyfouram.locale.intent.extra.ACTIVITY", TestPluginActivity::class.java.name).putExtra("${X}PASS_THROUGH_DATA", Bundle().apply { putString("text", i.getStringExtra("text")) }))
            }
            "com.twofortyfouram.locale.intent.action.QUERY_CONDITION" -> {
                val text = i.getBundleExtra("${X}PASS_THROUGH_DATA")?.getString("text"); val want = b.getString("want").orEmpty()
                resultCode = if (b.getString("mode") == "state") (if (on == "on") 16 else 17) else if (text != null && want in text) 16 else 17
                getResultExtras(true).putBundle("${X}VARIABLES", Bundle().apply { putString("%said", text); putStringArray("%words", text.orEmpty().split(' ').toTypedArray()) })
            }
            else -> {
                val out = Bundle().apply {
                    putString("%echo", b.getString("text")); putString("%raw", b.getString("raw")); putString("%json", b.getString("json")); putStringArray("%list", arrayOf("one, two", "three")); putStringArrayList("%more", arrayListOf("a", "b"))
                    putString("%inner", b.getBundle("box")?.let { "${it.getString("name")}/${it.getInt("n")}/${it.getBundle("deeper")?.getBoolean("yes")}" }); putString("%able", i.getIntExtra("${X}HOST_CAPABILITIES", 0).toString()); putString("%kinds", listOf(b.getIntArray("ints")?.sum(), b.getStringArrayList("texts")?.size, b.getFloat("f")).joinToString("/"))
                }
                when (b.getString("mode")) {
                    "fail" -> { resultCode = 12; getResultExtras(true).putBundle("${X}VARIABLES", Bundle().apply { putString("%errmsg", "The lamp is unplugged") }) }
                    "later" -> { resultCode = 3; Handler(Looper.getMainLooper()).postDelayed({ c.sendBroadcast(Intent.parseUri(i.getStringExtra("${X}COMPLETION_INTENT"), Intent.URI_INTENT_SCHEME).putExtra("${X}RESULT_CODE", -1).putExtra("${X}VARIABLES", out)) }, 1500) }
                    "never" -> resultCode = 3
                    else -> { resultCode = -1; getResultExtras(true).putBundle("${X}VARIABLES", out) }
                }
            }
        }
    }
    private companion object { @Volatile var on = "off" }
}

/** Its settings page saves something straight away and closes. */
class TestPluginActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val box = Bundle().apply { putString("name", "Ann"); putInt("n", 3); putBundle("deeper", Bundle().apply { putBoolean("yes", true) }) }
        setResult(RESULT_OK, Intent().putExtra("com.twofortyfouram.locale.intent.extra.BLURB", "Says hello").putExtra("${X}REQUESTED_TIMEOUT", 9000).putExtra("net.dinglisch.android.tasker.RELEVANT_VARIABLES", arrayOf("%echo\nEcho\nWhat it was given", "%list()\nList\n"))
            .putExtra(BUNDLE, Bundle().apply { putString("mode", "now"); putString("text", "Hello %who"); putString("raw", "%who"); putBundle("box", box); putString("${X}VARIABLE_REPLACE_KEYS", "text") }))
        finish()
    }
}
