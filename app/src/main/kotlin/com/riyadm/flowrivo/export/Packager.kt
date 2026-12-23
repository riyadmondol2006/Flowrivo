package com.riyadm.flowrivo.export

import com.android.apksig.ApkSigner
import com.android.apksig.KeyConfig
import java.io.File

/** Each layer is a PNG or a compiled vector drawable, square, covering the full 108 dp of an adaptive icon. */
class IconArtwork(val front: ByteArray, val back: ByteArray, /** One colour on clear, for themed icons. Left out when the picture has no simple shape. */ val outline: ByteArray?, /** White on clear, for the status bar. Has to be a vector, because Android shows it at its own size. */ val status: ByteArray?)

/** The resources an export changes, by number. On the phone they come from R, elsewhere from a lookup by name. */
class Slots(val status: Int?, val watching: Int?) { companion object { fun of(a: Arsc) = Slots(a.find("drawable", "ic_status"), a.find("plurals", "watching")) } }

class PackJob(val template: File, val out: File, val app: AppSpec, /** Extra files under assets/. */ val assets: Map<String, ByteArray>, val icon: IconArtwork?, /** Replaces "Watching 3 flows" in the running notification. */ val notice: String, val key: SigningKey, val slots: Slots? = null, /** The word the new app's name takes the place of. */ val brand: String = "Flowrivo", val minSdk: Int = 27)

/**
 * Builds an installable app out of this one. The installed APK already holds the engine and every action, so it serves as the template:
 * most files are copied as they are, and the manifest, the texts, the icon and the project are swapped. Plain JVM code, so tests run what the phone runs.
 */
object Packager {
    private val SIGNATURES = Regex("META-INF/([^/]+\\.(SF|RSA|DSA|EC)|MANIFEST\\.MF)", RegexOption.IGNORE_CASE)
    /** The browser editor's page, an older signature's leftovers, and build details that are nobody's business. */
    private fun unwanted(n: String) = SIGNATURES.matches(n) || n == "stamp-cert-sha256" || n == "META-INF/version-control-info.textproto" || n.startsWith("assets/web/") || n.startsWith("assets/app/")

    fun build(j: PackJob, progress: (Float) -> Unit = {}) {
        val raw = File(j.out.path + ".unsigned"); j.out.parentFile?.mkdirs()
        try {
            ZipIn(j.template).use { zip ->
                val manifest = Axml.read(zip.read("AndroidManifest.xml")); val res = Arsc(zip.read("resources.arsc")); val old = ManifestEdit.ids(manifest).first
                val swap = LinkedHashMap<String, ByteArray>(); val gone = HashSet<String>()
                j.icon?.let { icon(zip, res, ManifestEdit.icon(manifest), it, j.slots ?: Slots.of(res), swap, gone) }
                words(res, j.brand, j.app.name); (j.slots ?: Slots.of(res)).watching?.let { id -> if (j.notice.isNotBlank()) res.strings(id).filter { it >= res.strings.styled }.forEach { res.strings[it] = j.notice.replace("%", "%%") } }
                if (res.packageName == old) res.packageName = j.app.id; ManifestEdit.rewrite(manifest, j.app, j.brand)
                swap["AndroidManifest.xml"] = manifest.write(); swap["resources.arsc"] = res.write(); j.assets.forEach { (n, b) -> swap["assets/$n"] = b }

                ZipOut(raw).use { out ->
                    val total = zip.entries.sumOf { it.packed.toLong() }.coerceAtLeast(1); var done = 0L
                    // Android 11 and later insist on resources.arsc being stored, and pictures don't shrink further.
                    fun put(n: String, b: ByteArray) = out.add(n, b, store = n == "resources.arsc" || n.endsWith(".png"))
                    zip.entries.forEach { e -> val b = swap.remove(e.name); if (b != null) put(e.name, b) else if (e.name !in gone && !unwanted(e.name) && !e.name.endsWith("/")) out.copy(zip, e); done += e.packed; progress(.6f * done / total) }
                    swap.forEach(::put)
                }
            }
            sign(raw, j.out, j.key, j.minSdk); progress(1f)
        } catch (e: PackException) { j.out.delete(); throw e } catch (e: java.io.IOException) { j.out.delete(); throw PackException(if ("ENOSPC" in e.message.orEmpty() || "No space" in e.message.orEmpty()) "The phone is out of storage space" else "The APK couldn't be written. ${e.message.orEmpty()}", e) } catch (e: IndexOutOfBoundsException) { j.out.delete(); throw PackException("The installed APK isn't laid out the way this version expects", e) } finally { raw.delete() }
    }

    /** Scheme 2 covers Android 8.1, scheme 3 everything since 9. The older JAR signature isn't needed from Android 7 on. */
    private fun sign(from: File, to: File, k: SigningKey, minSdk: Int) = ApkSigner.Builder(listOf(ApkSigner.SignerConfig.Builder("flowrivo", KeyConfig.Jca(k.key), listOf(k.cert)).build()))
        .setInputApk(from).setOutputApk(to).setMinSdkVersion(minSdk).setV1SigningEnabled(false).setV2SigningEnabled(true).setV3SigningEnabled(true).setV4SigningEnabled(false).setAlignmentPreserved(true).setCreatedBy("Flowrivo").build().sign()

    /** The app's name in every text: settings pages, notification channels, the accessibility list. File paths and class names are left alone. */
    private fun words(res: Arsc, brand: String, name: String) { val word = Regex("(?<![\\w.])${Regex.escape(brand)}\\b"); val p = res.strings; for (i in p.styled until p.size) { val s = p[i]; if (brand in s && !s.startsWith("res/")) p[i] = word.replace(s) { name } } }

    /** Points the icon's layers at new files. The resource numbers and the adaptive icon around them stay, so shortened and shrunk builds work too. */
    private fun icon(zip: ZipIn, res: Arsc, app: Int, art: IconArtwork, slots: Slots, swap: MutableMap<String, ByteArray>, gone: MutableSet<String>) {
        // Android picks the decoder by file ending, so a vector has to end in .xml and a picture must not.
        fun point(id: Int, name: String, b: ByteArray) { val file = "res/$name." + if (b.u16(0) == 0x0003) "xml" else "png"; val at = res.strings(id); if (at.isEmpty()) throw PackException("This build's icon can't be replaced"); at.forEach { gone += res.strings[it]; res.strings[it] = file }; swap[file] = b }
        val shells = res.strings(app).map { res.strings[it] }.filter { it.endsWith(".xml") }; if (shells.isEmpty()) throw PackException("This build's icon isn't an adaptive one, so it can't be replaced")
        val layers = LinkedHashMap<String, Int>(); val round = (res.find("mipmap", "ic_launcher_round")?.let(res::strings) ?: emptySet()).map { res.strings[it] }
        (shells + round).distinct().filter { zip[it] != null }.forEach { path -> val x = Axml.read(zip.read(path)); x.root.elements.forEach { l -> l.attr(DRAWABLE)?.takeIf { it.type == Axml.REF }?.let { layers.putIfAbsent(l.name, it.data) } }
            if (art.outline == null && x.root.children.removeAll { it is XmlElement && it.name == "monochrome" }) swap[path] = x.write() }
        point(layers["foreground"] ?: throw PackException("This build's icon has no front layer"), "app_front", art.front); point(layers["background"] ?: throw PackException("This build's icon has no back layer"), "app_back", art.back)
        if (art.outline != null) layers["monochrome"]?.let { point(it, "app_outline", art.outline) }; if (art.status != null && slots.status != null) point(slots.status, "app_status", art.status)
    }
    private const val DRAWABLE = 0x01010199
}
