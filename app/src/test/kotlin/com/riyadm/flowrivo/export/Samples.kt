package com.riyadm.flowrivo.export

import com.riyadm.flowrivo.actions.AllActions
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.engine.TriggerRegistry
import com.riyadm.flowrivo.system.Pack
import com.riyadm.flowrivo.ui.IconArt
import java.io.ByteArrayOutputStream
import java.io.File

/** A small project that touches a web service, a tile, a floating screen and a clock. */
object Samples {
    const val ID = "my.flows.lights"; const val NAME = "Lights \uD83D\uDCA1 & more"
    private val on = TaskDef("t1", "Lights on", steps = listOf(Step("s1", "net.request", mapOf("url" to "http://192.168.1.9/on?room=%Room")), Step("s2", "alert.flash", mapOf("text" to "Lights are on")), Step("s3", "phone.sms", mapOf("to" to "1"), enabled = false)))
    private val panel = TaskDef("t2", "Panel", steps = listOf(Step("s4", "scr.show", mapOf("screen" to "p1")))); private val alone = TaskDef("t3", "Hello", steps = listOf(Step("s5", "alert.flash", mapOf("text" to "Hello from the exported app"))))
    val pack = Pack(title = NAME, flows = listOf(FlowDef("f1", "Every evening", trigger = TriggerNode.Group(children = listOf(TriggerNode.Leaf(type = "time.at", args = mapOf("time" to "19:00")))), enterTaskId = "t1")), tasks = listOf(on, panel, alone), screens = listOf(ScreenDef("p1", "Panel", root = UiNode(type = "column", children = listOf(UiNode(type = "button", props = mapOf("text" to "On"), events = mapOf("tap" to UiEvent("t1"))))), mode = ScreenMode.FULLSCREEN)), tiles = listOf(TileDef(7, "Lights", taskId = "t1")))
    val use get() = read(pack)
    fun read(p: Pack) = ExportPlan.read(p, { AllActions.registry.find(it)?.spec }, { TriggerRegistry.find(it)?.spec })
    fun config(version: Int = 3) = ExportConfig(name = NAME, id = ID, versionCode = version, versionName = "1.2", start = "page", notice = "Lights 100% on", needs = listOf("NOTIFICATIONS", "EXACT_ALARMS", "OVERLAY", "BATTERY"), buttons = ExportPlan.buttons(pack) { AllActions.registry.find(it)?.spec }, made = "sample$version")
    /** The permissions the source manifest asks for. */
    val template by lazy { Regex("uses-permission android:name=\"([^\"]+)\"").findAll(File("src/main/AndroidManifest.xml").readText()).map { it.groupValues[1] }.toSet() }
    fun app(version: Int = 3) = use.let { ExportPlan.spec(it, config(version), it.grants.keys, template) }
    fun art(): IconArtwork { val v = IconArt.vector("light"); val p = VectorArt.paths(v); return IconArtwork(VectorArt.drawable(108, 108f, p, -1, v.viewportWidth, 46f), VectorArt.fill(0xFFFB8C00.toInt()), VectorArt.drawable(108, 108f, p, 0xFF000000.toInt(), v.viewportWidth, 46f), VectorArt.drawable(24, 24f, p, -1)) }
    fun job(from: File, to: File, key: SigningKey, icon: IconArtwork? = null, version: Int = 3) = PackJob(from, to, app(version), mapOf("app/project.json" to FlowrivoJson.encodeToString(Pack.serializer(), pack).toByteArray(), "app/config.json" to FlowrivoJson.encodeToString(ExportConfig.serializer(), config(version)).toByteArray()), icon ?: art(), "Lights 100% on", key)
    fun png(): ByteArray = ByteArrayOutputStream().also { o -> val i = java.awt.image.BufferedImage(432, 432, java.awt.image.BufferedImage.TYPE_INT_ARGB); i.createGraphics().run { color = java.awt.Color(0xE53935); fillOval(80, 80, 272, 272); dispose() }; javax.imageio.ImageIO.write(i, "png", o) }.toByteArray()
}
