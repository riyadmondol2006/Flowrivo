package com.riyadm.flowrivo.system

import com.riyadm.flowrivo.export.ExportPlan
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class UpdatesTest {
    private val answer = """{"tag_name":"v1.0.270","body":"Free download below.\n\n## What's new\n\n- Reads **scrolled** lists\n* Faster `start`\n\n## Check the download\n\nSHA-256: abc","assets":[
        {"name":"SHA256SUMS.txt","browser_download_url":"https://x/sums","size":10},
        {"name":"Flowrivo-1.0.270.apk","browser_download_url":"https://x/long.apk","size":5},
        {"name":"Flowrivo.apk","browser_download_url":"https://x/Flowrivo.apk","size":6572775,"digest":"sha256:0A1b"}]}"""

    @Test fun `reads the newest release`() {
        val r = Release.read(answer)!!; assertEquals("1.0.270", r.version); assertEquals("https://x/Flowrivo.apk", r.apk); assertEquals(6572775, r.size); assertEquals("0A1b", r.sha256)
        assertEquals("• Reads scrolled lists\n• Faster start", r.notes)
    }
    @Test fun `a release without an app is no update`() { assertNull(Release.read("""{"tag_name":"v2.0.0","body":null,"assets":[]}""")); assertNull(Release.read("""{"message":"Not Found"}""")); assertEquals("", Release.read("""{"tag_name":"v2","assets":[{"name":"a.apk","browser_download_url":"u"}]}""")!!.sha256) }
    @Test fun `compares versions number by number`() {
        assertTrue(Release.newer("1.0.270", "1.0.99")); assertTrue(Release.newer("1.1.1", "1.0.500")); assertTrue(Release.newer("2.0", "1.9.9"))
        assertFalse(Release.newer("1.0.99", "1.0.270")); assertFalse(Release.newer("1.0.270", "1.0.270")); assertFalse(Release.newer("1.0", "1.0.0")); assertFalse(Release.newer("nightly", "1.0.0")); assertFalse(Release.newer("", "1.0.0"))
    }
    @Test fun `exported apps don't update themselves`() = assertTrue(ExportPlan.closed.any { it.endsWith("UpdateReceiver") })
    /** The app shows the text, and the page on GitHub promises the same. */
    @Test fun `both privacy texts say the same`() {
        fun words(f: String) = File(f).readText().lines().map { it.trim().removePrefix("## ").trim() }.filter { it.isNotEmpty() }
        val page = words("../docs/PRIVACY.md"); val shown = words("src/main/assets/privacy.txt"); assertEquals(shown, page.dropWhile { it != shown.first() })
    }
}
