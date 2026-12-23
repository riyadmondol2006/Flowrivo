package com.riyadm.flowrivo.actions

import android.net.Uri
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.net.OAuth
import com.riyadm.flowrivo.system.Files
import com.riyadm.flowrivo.ui.prompt.*
import com.riyadm.flowrivo.ui.widgets.many
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Google Drive through the user's own OAuth client. The client and its tokens live in the vault, never in a step. */
object DriveActions {
    private const val API = "https://www.googleapis.com/drive/v3/files"; private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
    private const val FOLDER = "application/vnd.google-apps.folder"; private const val FIELDS = "id,name,mimeType,size,modifiedTime,webViewLink"
    private val JSON = "application/json; charset=utf-8".toMediaTypeOrNull()
    /** Google's own documents have no file to download, so they come out as something that opens anywhere. */
    private val EXPORT = mapOf("document" to ("application/pdf" to "pdf"), "presentation" to ("application/pdf" to "pdf"), "drawing" to ("image/png" to "png"), "spreadsheet" to ("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx"))

    private suspend fun StepScope.token(full: Boolean = hub.vault.get("drive.full") == "1", force: Boolean = false): String {
        val id = hub.vault.get("drive.client") ?: fail("Run Google Drive sign in once first", Need.API_KEY)
        return OAuth.token(hub, id, hub.vault.get("drive.secret").orEmpty(), "https://accounts.google.com/o/oauth2/v2/auth" + if (force) "?prompt=consent" else "", "https://oauth2.googleapis.com/token", "https://www.googleapis.com/auth/drive" + if (full) "" else ".file", force) { a, b -> fail(a, b) }
    }
    private suspend fun <T> StepScope.send(method: String, url: String, body: RequestBody? = null, type: String? = null, sec: Int = 60, read: (okhttp3.Response) -> T): T {
        val r = Request.Builder().url(url).header("Authorization", "Bearer ${token()}").method(method, body).apply { type?.let { header("X-Upload-Content-Type", it) } }.build()
        return with(Http) { client(sec, false, true, false).newCall(r).use { res ->
            if (!res.isSuccessful) { val m = runCatching { JSONObject(res.body.string()).getJSONObject("error").getString("message") }.getOrDefault(res.message); fail(when (res.code) { 401 -> "Google signed you out. Run Google Drive sign in again"; 404 -> "Drive has no such file, or Flowrivo may only see files it made. Sign in with full access to reach the rest"; else -> "Google Drive answered ${res.code}: $m" }, code = res.code) }
            read(res)
        } }
    }
    private suspend fun StepScope.json(method: String, url: String, body: JSONObject? = null): JSONObject = send(method, url, body?.toString()?.toRequestBody(JSON) ?: if (method == "POST") "{}".toRequestBody(JSON) else null) { JSONObject(it.body.string().ifBlank { "{}" }) }
    private fun q(s: String) = "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'"
    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

    private suspend fun StepScope.search(query: String, max: Int = 1000): List<JSONObject> {
        val out = ArrayList<JSONObject>(); var page = ""
        do { val j = json("GET", "$API?q=${Uri.encode(query)}&pageSize=200&orderBy=folder,name&fields=${Uri.encode("nextPageToken,files($FIELDS)")}" + if (page.isEmpty()) "" else "&pageToken=${Uri.encode(page)}"); out += j.getJSONArray("files").objects(); page = j.optString("nextPageToken") } while (page.isNotEmpty() && out.size < max)
        return out
    }
    private fun parts(path: String) = path.split('/').map { it.trim() }.filter { it.isNotEmpty() }
    /** Walks a path from My Drive to a folder's id, making folders on the way when asked. */
    private suspend fun StepScope.folder(path: String, make: Boolean): String {
        var at = "root"
        for (n in parts(path)) at = search("name = ${q(n)} and mimeType = '$FOLDER' and '$at' in parents and trashed = false", 1).firstOrNull()?.getString("id") ?: if (make) json("POST", "$API?fields=id", JSONObject().put("name", n).put("mimeType", FOLDER).put("parents", JSONArray().put(at))).getString("id") else fail("Drive has no folder called \"$n\" in \"$path\"")
        return at
    }
    private suspend fun StepScope.find(trashed: Boolean = false): JSONObject {
        if (choice("by") == "id") return json("GET", "$API/${Uri.encode(req("id"))}?fields=$FIELDS")
        val name = str("name").trim(); val dir = str("folder"); if (name.isEmpty() && parts(dir).isEmpty()) fail("Give a folder or a file name")
        val (where, what) = if (name.isEmpty()) parts(dir).dropLast(1).joinToString("/") to parts(dir).last() else dir to name
        return search("name = ${q(what)} and '${folder(where, false)}' in parents and trashed = $trashed" + if (name.isEmpty()) " and mimeType = '$FOLDER'" else "", 1).firstOrNull() ?: fail("Drive has no \"$what\" there")
    }
    private suspend fun StepScope.put(name: String, body: RequestBody, mime: String, parent: String): JSONObject {
        val old = if (bool("replace")) search("name = ${q(name)} and '$parent' in parents and trashed = false and mimeType != '$FOLDER'", 1).firstOrNull()?.getString("id") else null
        val meta = JSONObject().put("name", name); opt("text")?.let { meta.put("description", it) }; if (old == null) meta.put("parents", JSONArray().put(parent))
        val at = send(if (old == null) "POST" else "PATCH", (if (old == null) UPLOAD else "$UPLOAD/$old") + "?uploadType=resumable&fields=$FIELDS", meta.toString().toRequestBody(JSON), mime) { it.header("Location") } ?: fail("Google Drive didn't start the upload")
        return send("PUT", at, body, sec = 3600) { JSONObject(it.body.string()) }
    }
    private fun StepScope.show(l: List<JSONObject>) { setList("gd_id", l.map { it.getString("id") }); setList("gd_name", l.map { it.getString("name") }); setList("gd_link", l.map { it.optString("webViewLink") }) }
    private fun Fields.found() { out("gd_id", "Ids", true); out("gd_name", "Names", true); out("gd_link", "Web links", true) }
    private fun Fields.where() { choice("by", "Find by", "id" to "File id", "path" to "Folder and name", default = "path"); text("id", "File id", showIf = "by" to setOf("id")); val p = "by" to setOf("path"); text("folder", "Folder in Drive", hint = "Backups/Phone", showIf = p); text("name", "File name", hint = "Empty means the whole folder", showIf = p) }

    val all = actions(Category.FILE) {
        action("drive.sign_in", "Google Drive sign in", "Connect your Google account, with a client id you own", 327, needs = setOf(Need.OVERLAY, Need.API_KEY), keywords = "gd cloud account oauth", note = "Make a client id of the type Desktop app in Google Cloud, and turn on the Drive API there. Flowrivo keeps it encrypted on this phone", form = { switch("full", "Reach every file, not just those Flowrivo made"); switch("client", "Type the client id again", advanced = true); switch("out", "Sign out instead", advanced = true); out("gd_account", "Account") }) {
            if (bool("out")) { listOf("drive.client", "drive.secret", "drive.full").forEach { hub.vault.put(it, null) }; return@action }
            suspend fun ask(title: String, text: String, kind: String) = Prompts.ask(hub, Prompt.Input(title, text, "", kind, false), 0) { a, b -> fail(a, b) }.also { if (it.cancelled || it.text.isBlank()) fail("Cancelled") }.text.trim()
            if (bool("client") || !hub.vault.has("drive.client")) { val id = ask("Client id", "From Google Cloud, Credentials, a client of the type Desktop app", "text"); val key = ask("Client secret", "Shown next to the client id", "password"); hub.vault.put("drive.client", id); hub.vault.put("drive.secret", key) }
            hub.vault.put("drive.full", if (bool("full")) "1" else "0"); token(bool("full"), true); set("gd_account", json("GET", "https://www.googleapis.com/drive/v3/about?fields=user").getJSONObject("user").optString("emailAddress"))
        }
        action("drive.upload", "Upload to Google Drive", "A file, a folder or some text", 321, needs = setOf(Need.API_KEY), keywords = "gd cloud save backup", form = { text("file", "File, folder or text", required = true, type = FieldType.FILE); text("name", "Name in Drive", hint = "Same as the file if empty"); text("folder", "Folder in Drive", hint = "Backups/Phone. Made if missing"); text("text", "Description", advanced = true); switch("replace", "Replace a file with the same name", true); switch("share", "Let anyone with the link see it", advanced = true); text("mime", "Type", advanced = true); found() }) {
            val raw = req("file"); val f = if ('\n' in raw || raw.length > 1000) null else Files.resolve(raw).takeIf { it.exists() }; val at = folder(str("folder"), true); val made = ArrayList<JSONObject>()
            if (f == null) { if ('/' in raw && '\n' !in raw && ' ' !in raw) fail("$raw doesn't exist"); made += put(opt("name") ?: fail("Name the file that holds this text"), raw.toRequestBody((opt("mime") ?: "text/plain").toMediaTypeOrNull()), opt("mime") ?: "text/plain", at) }
            else { Files.check(ctx, f)
                suspend fun go(x: File, dir: String, name: String) { if (x.isDirectory) { val d = search("name = ${q(name)} and mimeType = '$FOLDER' and '$dir' in parents and trashed = false", 1).firstOrNull() ?: json("POST", "$API?fields=$FIELDS", JSONObject().put("name", name).put("mimeType", FOLDER).put("parents", JSONArray().put(dir))); if (dir == at) made += d; x.listFiles().orEmpty().sorted().forEach { go(it, d.getString("id"), it.name) } } else { val m = opt("mime") ?: Files.mime(x); made += put(name, x.asRequestBody(m.toMediaTypeOrNull()), m, dir) } }
                go(f, at, opt("name")?.takeIf { f.isFile } ?: f.name) }
            if (bool("share")) made.firstOrNull()?.let { json("POST", "$API/${it.getString("id")}/permissions", JSONObject().put("role", "reader").put("type", "anyone")) }; show(made); log("${made.size} uploaded")
        }
        action("drive.list", "List Google Drive files", "What's in a folder, or a search", 324, needs = setOf(Need.API_KEY), keywords = "gd cloud find search", form = { choice("by", "Look", "folder" to "In a folder", "query" to "With a search"); choice("kind", "Show", "both" to "Files and folders", "files" to "Files", "folders" to "Folders"); text("folder", "Folder in Drive", hint = "My Drive if empty", showIf = "by" to setOf("folder")); text("query", "Search", hint = "name contains 'report'", showIf = "by" to setOf("query")); found(); out("gd_type", "Types", true); out("gd_size", "Sizes, bytes", true); out("gd_modified", "Changed", true) }) {
            val base = if (choice("by") == "query") "(${req("query")})" else "'${folder(str("folder"), false)}' in parents"; val l = search("$base and trashed = false" + when (choice("kind")) { "files" -> " and mimeType != '$FOLDER'"; "folders" -> " and mimeType = '$FOLDER'"; else -> "" }); show(l); setList("gd_type", l.map { it.getString("mimeType") }); setList("gd_size", l.map { it.optString("size") }); setList("gd_modified", l.map { it.optString("modifiedTime") }); log("${l.size} found")
        }
        action("drive.download", "Download from Google Drive", "A file or a whole folder", 326, needs = setOf(Need.API_KEY, Need.ALL_FILES), keywords = "gd cloud get", form = { where(); file("to", "Save in", hint = "Download/"); out("gd_files", "Saved files", true) }) {
            val x = find(); val dst = Files.resolve(req("to")); Files.check(ctx, dst); val saved = ArrayList<String>(); fun safe(n: String) = n.replace('/', '_').trim('.').ifBlank { "file" }
            suspend fun get(j: JSONObject, f: File) { val m = j.getString("mimeType"); val e = if (m.startsWith("application/vnd.google-apps.")) EXPORT[m.substringAfterLast('.')] ?: return log("${j.getString("name")} can't be downloaded") else null; val o = if (e != null && !f.name.endsWith("." + e.second)) File(f.path + "." + e.second) else f; withContext(Dispatchers.IO) { o.parentFile?.mkdirs() }
                val part = File(o.path + ".part"); send("GET", "$API/${j.getString("id")}" + if (e == null) "?alt=media" else "/export?mimeType=${Uri.encode(e.first)}", sec = 3600) { r -> r.body.byteStream().use { i -> part.outputStream().use { i.copyTo(it) } } }; if (!part.renameTo(o)) fail("Couldn't save ${o.path}"); saved += o.path }
            suspend fun all(j: JSONObject, d: File, depth: Int) { if (depth > 30) fail("The folders are nested too deep"); withContext(Dispatchers.IO) { d.mkdirs() }; search("'${j.getString("id")}' in parents and trashed = false", 10_000).forEach { c -> val f = File(d, safe(c.getString("name"))); if (c.getString("mimeType") == FOLDER) all(c, f, depth + 1) else get(c, f) } }
            if (x.getString("mimeType") == FOLDER) all(x, File(dst, safe(x.getString("name"))), 0) else get(x, if (dst.isDirectory || str("to").endsWith("/")) File(dst, safe(x.getString("name"))) else dst); setList("gd_files", saved); log(many(saved.size, "file"))
        }
        action("drive.trash", "Google Drive bin", "Put a file or folder in the bin, or take it out", 325, needs = setOf(Need.API_KEY), keywords = "gd cloud delete restore trash", form = { choice("do", "Do", "trash" to "Move to the bin", "restore" to "Take out of the bin"); where(); found() }) { val on = choice("do") == "trash"; val x = find(!on); show(listOf(json("PATCH", "$API/${x.getString("id")}?fields=$FIELDS", JSONObject().put("trashed", on)))) }
    }
}
