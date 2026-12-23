package com.riyadm.flowrivo.export

import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.Pack
import com.riyadm.flowrivo.ui.IconArt
import com.android.apksig.ApkVerifier
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Runs the same packaging code as the phone, against this build's own compiled resources. */
class PackagingTest {
    private val tmp = File("build/export-test").apply { mkdirs() }
    /** aapt2's output for this build: the real merged manifest and resources, before code is added. Always there, because R comes from the same step. */
    private val built: File? = File("build/intermediates/linked_resources_binary_format").walkTopDown().filter { it.name.endsWith(".ap_") && "ebug" in it.path }.maxByOrNull { it.lastModified() }
    private fun template() = built ?: throw AssertionError("No compiled resources under app/build/intermediates")
    private fun show(e: XmlElement, o: StringBuilder = StringBuilder(), d: Int = 0): String { e.spaces.forEach { o.append("ns ${it.prefix}=${it.uri} ${it.line} ${it.endLine}\n") }; o.append(" ".repeat(d)).append(e.ns).append(' ').append(e.name).append(' ').append(e.line).append(' ').append(e.endLine).append('\n'); e.attrs.forEach { o.append(" ".repeat(d)).append("  ${it.ns} ${it.name} ${it.res} ${it.type} ${it.data} ${it.raw}\n") }; e.children.forEach { if (it is XmlElement) show(it, o, d + 1) else if (it is XmlText) o.append(it.text) }; return o.toString() }

    @Test fun manifestSurvivesARoundTrip() { val raw = ZipIn(template()).use { it.read("AndroidManifest.xml") }; val a = Axml.read(raw); val b = a.write(); val c = Axml.read(b)
        assertEquals(show(a.root), show(c.root)); assertEquals(a.utf8, c.utf8); assertArrayEquals("writing twice gives the same bytes", b, c.write()); assertEquals("every chunk is aligned", 0, b.size % 4); assertTrue("${raw.size} became ${b.size}", b.size <= raw.size + 64) }
    @Test fun everyCompiledXmlSurvives() { var n = 0; ZipIn(template()).use { z -> z.entries.filter { it.name.startsWith("res/") && it.name.endsWith(".xml") && !it.name.startsWith("res/raw") }.forEach { e -> val a = Axml.read(z.read(e.name)); assertEquals(e.name, show(a.root), show(Axml.read(a.write()).root)); n++ } }; assertTrue("$n files", n > 50) }
    @Test fun untouchedResourcesKeepEveryByte() { val raw = ZipIn(template()).use { it.read("resources.arsc") }; assertArrayEquals(raw, Arsc(raw).write()) }

    @Test fun stringsInBothEncodings() { val l = listOf("", "plain", "Größe", "日本語", "emoji \uD83D\uDE80 end", "nul\u0000in", "x".repeat(200), "é".repeat(9000), "a\"b<c>&"); for (utf8 in listOf(true, false)) { val p = StringPool.read(StringPool(l, utf8).write(), 0); assertEquals(l, (0 until p.size).map { p[it] }); assertEquals(0, StringPool(l, utf8).write().size % 4) }
        assertThrows(PackException::class.java) { StringPool(listOf("é".repeat(20_000)), true) }; val long = "x".repeat(70_000); assertEquals(long, StringPool.read(StringPool(listOf(long), false).write(), 0)[0]) }
    @Test fun newAttributesGoInByNumber() { val e = XmlElement("activity"); e.put("name", 0x01010003).set("n"); e.attrs += XmlAttr(null, "package", 0, Axml.STRING, 0, "p"); e.put("enabled", 0x0101000E).set(true); e.put("label", 0x01010001).set("l"); assertEquals(listOf("label", "name", "enabled", "package"), e.attrs.map { it.name })
        val r = Axml.read(Axml(XmlElement("m", spaces = listOf(XmlSpace("android", Axml.ANDROID, 1, 9))).apply { children += e }, false).write()).root; assertEquals(9, r.spaces[0].endLine); assertEquals(listOf(0x01010001, 0x01010003, 0x0101000E, 0), r.elements[0].attrs.map { it.res }) }
    @Test fun brokenInputIsRefused() { assertThrows(PackException::class.java) { Axml.read("<manifest/>".toByteArray()) }; val f = File(tmp, "bad.apk").apply { writeText("not a zip, but long enough to look at") }; assertThrows(PackException::class.java) { ZipIn(f) } }

    @Test fun packageNames() { listOf("com.example.lights", "my.flows.a1", "a.b_c").forEach { assertNull(it, ManifestEdit.problem(it)) }; listOf("", "lights", "com..x", "com.1x", "com.new.app", "com.android.lights", "com.exämple.x", "com.example.", "a.${"b".repeat(100)}").forEach { assertNotNull(it, ManifestEdit.problem(it)) } }
    @Test fun iconsBecomeTheSamePaths() { val parser = { s: String -> androidx.compose.ui.graphics.vector.PathParser().parsePathString(s).toNodes() }
        IconArt.all.forEach { (n, v) -> fun walk(g: androidx.compose.ui.graphics.vector.VectorGroup) { g.forEach { x -> when (x) { is androidx.compose.ui.graphics.vector.VectorPath -> { val t = VectorArt.text(x.pathData); assertFalse(n, 'E' in t); assertEquals(n, x.pathData, parser(t)) }; is androidx.compose.ui.graphics.vector.VectorGroup -> walk(x) } } }; walk(v.root) } }

    @Test fun keysOpenOnlyWithTheirPassword() { val k = SigningKey.make(); k.cert.verify(k.cert.publicKey); k.cert.checkValidity(); assertTrue(k.cert.notAfter.time - System.currentTimeMillis() > 39L * 365 * 86_400_000); assertEquals(3, k.cert.version)
        val file = k.save("correct horse".toCharArray()); val back = SigningKey.open(file, "correct horse".toCharArray()); assertEquals(k.cert, back.cert); assertArrayEquals(k.key.encoded, back.key.encoded); assertThrows(PackException::class.java) { SigningKey.open(file, "wrong".toCharArray()) }; assertThrows(PackException::class.java) { SigningKey.open(ByteArray(50), "x".toCharArray()) }
        assertEquals(k.cert, SigningKey.of(k.key.encoded, k.cert.encoded).cert) }

    @Test fun resourcesBecomeAnApp() {
        val out = File(tmp, "from-resources.apk"); val key = SigningKey.make(); val job = Samples.job(template(), out, key); var last = 0f; Packager.build(job) { assertTrue(it >= last); last = it }; assertEquals(1f, last); assertFalse(File(out.path + ".unsigned").exists())
        val r = ApkVerifier.Builder(out).setMinCheckedPlatformVersion(27).build().verify(); assertTrue("${r.allErrors}", r.isVerified); assertTrue(r.isVerifiedUsingV2Scheme && r.isVerifiedUsingV3Scheme); assertEquals(key.cert, r.signerCertificates.single())
        ZipIn(out).use { z ->
            val old = "com.riyadm.Flowrivo"; val m = Axml.read(z.read("AndroidManifest.xml")).root; val all = m.all().toList(); val strings = all.flatMap { it.attrs }.mapNotNull { it.text }
            assertEquals(Samples.ID, m.plain("package")?.text); assertTrue(strings.filter { old in it }.toString(), strings.none { it == old || it.startsWith("$old.") }); assertTrue(strings.none { "hizuku" in it })
            val classes = all.filter { it.name in setOf("activity", "service", "receiver", "provider") }.mapNotNull { it.attr(0x01010003)?.text }; assertTrue("com.riyadm.flowrivo.ui.MainActivity" in classes); listOf("ui.ShareActivity", "ui.OpenFileActivity", "system.ExternalReceiver", "system.Access", "system.Tile1").forEach { assertFalse(it, "com.riyadm.flowrivo.$it" in classes) }; assertTrue("com.riyadm.flowrivo.system.Tile7" in classes)
            val providers = all.filter { it.name == "provider" }.mapNotNull { it.attr(0x01010018)?.text }; assertTrue("$providers", providers.isNotEmpty() && providers.all { it.startsWith(Samples.ID + ".") }); assertTrue(all.mapNotNull { it.attr(0x01010012)?.text }.none { it.startsWith("com.riyadm.") })
            val perms = all.filter { it.name == "uses-permission" }.mapNotNull { it.attr(0x01010003)?.text }.toSet(); assertTrue("android.permission.SEND_SMS" !in perms && "android.permission.READ_CONTACTS" !in perms); assertTrue("$perms", setOf("android.permission.FOREGROUND_SERVICE", "android.permission.INTERNET", "${Samples.ID}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION").all { it in perms })
            assertTrue(all.first { it.name == "application" }.let { a -> a.attr(0x0101000F) == null && a.attr(0x01010272) == null && a.attr(0x01010001)?.text == Samples.NAME })
            val res = Arsc(z.read("resources.arsc")); assertEquals(Samples.ID, res.packageName); fun texts(t: String, n: String) = res.strings(res.find(t, n)!!).map { res.strings[it] }
            assertEquals(listOf(Samples.NAME), texts("string", "app_name")); assertEquals(listOf("Lights 100%% on"), texts("plurals", "watching").distinct())
            assertEquals(listOf("res/app_front.xml"), texts("drawable", "ic_launcher_foreground")); listOf("ic_launcher_foreground" to "drawable", "ic_launcher_background" to "drawable", "ic_status" to "drawable", "ic_launcher" to "mipmap").forEach { (n, t) -> texts(t, n).forEach { assertNotNull("$n -> $it", z[it]) } }
            assertNotNull(z["assets/app/project.json"]); assertNull(z["assets/web/index.html"]); assertEquals(0, z["resources.arsc"]!!.method)
        }
    }
    @Test fun shareMenuAndSpareTilesStayBehind() {
        fun manifest(p: Pack) = Axml.read(ZipIn(template()).use { it.read("AndroidManifest.xml") }).also { m -> val u = Samples.read(p); ManifestEdit.rewrite(m, ExportPlan.spec(u, Samples.config(), u.grants.keys, Samples.template)) }.root.all().toList()
        fun List<XmlElement>.names() = mapNotNull { it.attr(0x01010003)?.text }
        val t = "com.riyadm.flowrivo.system.Tile"
        assertTrue("the template has a share entry, or this proves nothing", "android.app.shortcuts" in Axml.read(ZipIn(template()).use { it.read("AndroidManifest.xml") }).root.all().toList().names())
        val plain = manifest(Pack(tasks = listOf(TaskDef("a", "A", steps = listOf(Step(type = "alert.flash", args = mapOf("text" to "Hi"))))))); assertFalse("android.app.shortcuts" in plain.names()); assertTrue(plain.names().none { it.startsWith(t) || it.endsWith("QS_TILE_PREFERENCES") })
        // A step that offers a tile keeps all of them. Their names in Android's list are this app's then.
        val tiles = manifest(Pack(tasks = listOf(TaskDef("a", "A", steps = listOf(Step(type = "fl.tile_ask", args = mapOf("slot" to "2"))))))); assertEquals(com.riyadm.flowrivo.system.SlotTile.SLOTS, tiles.names().count { Regex(Regex.escape(t) + "\\d+").matches(it) })
        val labels = tiles.mapNotNull { it.attr(0x01010001)?.text }; assertTrue("$labels", labels.none { "Flowrivo" in it } && "${Samples.NAME} 50" in labels)
    }
    @Test fun picturesDropTheThemedIcon() { val out = File(tmp, "picture.apk"); val png = Samples.png(); Packager.build(Samples.job(template(), out, SigningKey.make(), IconArtwork(png, VectorArt.fill(-1), null, null))); ZipIn(out).use { z -> val res = Arsc(z.read("resources.arsc")); val path = res.strings(res.find("mipmap", "ic_launcher")!!).map { res.strings[it] }.single(); assertEquals(listOf("background", "foreground"), Axml.read(z.read(path)).root.elements.map { it.name }.sorted()); assertArrayEquals(png, z.read("res/app_front.png")); assertEquals(0, z["res/app_front.png"]!!.method) } }
    @Test fun splitInstallsAreRefused() { val m = Axml.read(ZipIn(template()).use { it.read("AndroidManifest.xml") }); m.root.put("isSplitRequired", 0x01010591).set(true); val e = assertThrows(PackException::class.java) { ManifestEdit.rewrite(m, Samples.app()) }; assertTrue(e.message!!.contains("full APK")) }

    /** tools/export_check.sh names finished APKs here and checks the results with Android's own tools. Two versions share a key, the way an update does. */
    @Test fun fullApk() {
        val from = System.getenv("EXPORT_TEMPLATES")?.split(':')?.map(::File) ?: return; val dir = File(System.getenv("EXPORT_OUT")); val saved = File(dir, "key.p12"); val pw = "test-only".toCharArray(); val key = if (saved.exists()) SigningKey.open(saved.readBytes(), pw) else SigningKey.make().also { saved.writeBytes(it.save(pw)) }
        from.forEach { f -> val v = f.name.removePrefix("app-").removeSuffix(".apk"); val m = ZipIn(f).use { it.read("AndroidManifest.xml") }; listOf("original" to m, "rewritten" to Axml.read(m).write()).forEach { (n, b) -> ZipOut(File(dir, "$v-$n.zip")).use { it.add("AndroidManifest.xml", b); it.add("resources.arsc", ZipIn(f).use { z -> z.read("resources.arsc") }, true) } }
            Packager.build(Samples.job(f, File(dir, "$v-one.apk"), key, version = 3)); Packager.build(Samples.job(f, File(dir, "$v-two.apk"), key, version = 4)); Packager.build(Samples.job(f, File(dir, "$v-picture.apk"), key, IconArtwork(Samples.png(), VectorArt.fill(-1), null, null), 5)) }
    }
}
