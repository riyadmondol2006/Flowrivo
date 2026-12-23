package com.riyadm.flowrivo.net

import android.content.Intent
import android.net.Uri
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.engine.TriggerRegistry
import com.riyadm.flowrivo.system.HttpReply
import com.riyadm.flowrivo.system.Net
import kotlinx.coroutines.*
import kotlinx.serialization.builtins.ListSerializer
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom

/** Edit and run from a computer's browser, on the local network, behind a long random token. */
object WebUi {
    private var server: MiniServer? = null; private var port = 0; var problem: String? = null; private set
    fun newToken(): String = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    fun address(hub: Hub): String { if (hub.prefs.webUiToken.isBlank()) hub.prefs.webUiToken = newToken(); return "http://${Net.localIp(hub.app).ifBlank { "localhost" }}:${hub.prefs.webUiPort}/#${hub.prefs.webUiToken}" }
    @Synchronized fun sync(hub: Hub) {
        val want = hub.prefs.webUi; if (server != null && (!want || port != hub.prefs.webUiPort)) { server?.stop(); server = null }
        if (want && server == null) { address(hub); port = hub.prefs.webUiPort; val s = MiniServer(port, hub.scope, { true }, null, refuse = { stranger(hub, it) }) { serve(hub, it) }; try { s.start(); server = s; problem = null } catch (e: StepFailure) { problem = e.message } }
    }
    val running get() = server != null
    private fun json(s: String, code: Int = 200) = HttpReply(code, body = s, mime = "application/json")
    private fun same(a: String, b: String) = java.security.MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    /** Checked before anything is read from the body. The page itself holds nothing private; every call it makes needs the token. */
    private suspend fun stranger(hub: Hub, r: MiniServer.Head): HttpReply? {
        if (!Lan.trusts(r.headers["host"], r.headers["origin"])) return json("{\"error\":\"Open Flowrivo by its address, as shown on the phone\"}", 403)
        if (r.method == "GET" && r.path == "/") return null
        val t = r.headers["authorization"]?.removePrefix("Bearer ") ?: ""; if (hub.prefs.webUiToken.length < 32 || !same(t, hub.prefs.webUiToken)) { delay(400); return json("{\"error\":\"Wrong or missing token\"}", 401) }
        return null
    }

    private suspend fun serve(hub: Hub, r: MiniServer.Request): HttpReply {
        val head = mapOf("Cache-Control" to "no-store", "Referrer-Policy" to "no-referrer", "X-Frame-Options" to "DENY", "Content-Security-Policy" to "default-src 'self' 'unsafe-inline'")
        if (r.method == "GET" && r.path == "/") return HttpReply(200, head, String(hub.app.assets.open("web/index.html").readBytes()), mime = "text/html")
        val p = r.path.trim('/').split('/'); val w = hub.store.now
        return try { when {
            p[0] == "mcp" && r.method == "POST" -> mcp(hub, JSONObject(r.text))
            p == listOf("api", "workspace") && r.method == "GET" -> json(FlowrivoJson.encodeToString(Workspace.serializer(), w))
            p == listOf("api", "status") -> json(JSONObject().put("engine", hub.engine.running.value).put("active", JSONArray(hub.engine.status.value.filterValues { it.active }.keys)).put("running", JSONArray(hub.runner.running().map { it.task.id })).put("flows", JSONObject(hub.engine.status.value.mapValues { (_, s) -> JSONObject().put("active", s.active).put("runs", s.runs).put("note", s.note).put("triggers", JSONObject(s.leaves.mapValues { (_, l) -> JSONObject().put("on", l.on ?: JSONObject.NULL).put("problem", l.problem) })) })).toString())
            p == listOf("api", "specs") -> json(specs(hub))
            p == listOf("api", "runs") -> json(FlowrivoJson.encodeToString(ListSerializer(RunTrace.serializer()), hub.log.runs.value.take(50)))
            p.size == 3 && p[1] == "runs" -> hub.log.full(p[2].toLongOrNull() ?: 0)?.let { json(FlowrivoJson.encodeToString(RunTrace.serializer(), it)) } ?: json("{}", 404)
            p == listOf("api", "variables") && r.method == "GET" -> json(JSONObject(hub.globals.snapshot()).toString())
            p == listOf("api", "variables") && r.method == "PUT" -> { val o = JSONObject(r.text); o.keys().forEach { hub.globals.set(cleanName(it), if (o.isNull(it)) null else o.getString(it)) }; json("{}") }
            p.size == 3 && p[1] == "task" && r.method == "PUT" -> { hub.store.putTask(FlowrivoJson.decodeFromString(TaskDef.serializer(), r.text), "Edit from browser"); json("{}") }
            p.size == 3 && p[1] == "flow" && r.method == "PUT" -> { hub.store.putFlow(FlowrivoJson.decodeFromString(FlowDef.serializer(), r.text), "Edit from browser"); json("{}") }
            p.size == 3 && p[1] == "task" && r.method == "DELETE" -> { hub.store.edit("Delete from browser") { x -> x.copy(tasks = x.tasks.filter { it.id != p[2] }) }; json("{}") }
            p.size == 3 && p[1] == "run" && r.method == "POST" -> { val task = w.findTask(p[2]) ?: return json("{\"error\":\"No such task\"}", 404); val o = if (r.text.isBlank()) JSONObject() else JSONObject(r.text); json(FlowrivoJson.encodeToString(RunTrace.serializer(), hub.execute(RunRequest(task, o.keys().asSequence().associateWith { o.getString(it) }, "Browser")))) }
            else -> json("{\"error\":\"Not found\"}", 404)
        } } catch (e: CancellationException) { throw e } catch (e: Exception) { json(JSONObject().put("error", e.message ?: "Error").toString(), 400) }.let { it.copy(headers = it.headers + head) }
    }

    fun specs(hub: Hub): String { fun f(l: List<Field>) = JSONArray(l.map { x -> JSONObject().put("key", x.key).put("label", x.label).put("type", x.type.name).put("default", x.default).put("required", x.required).put("hint", x.hint).put("advanced", x.advanced).put("choices", JSONArray(x.choices.map { JSONObject().put("id", it.id).put("label", it.label) })) })
 return JSONObject().put("actions", JSONArray(hub.actions.all.map { a -> a.spec.let { JSONObject().put("id", it.id).put("title", it.title).put("category", it.category.label).put("summary", it.summary).put("fields", f(it.fields)).put("outputs", JSONArray(it.outputs.map { o -> o.name })) } })).put("triggers", JSONArray(TriggerRegistry.all.map { t -> t.spec.let { JSONObject().put("id", it.id).put("title", it.title).put("category", it.category.label).put("kind", it.kind.name).put("summary", it.summary).put("fields", f(it.fields)) } })).toString() }

    /** Model Context Protocol over HTTP: tasks marked "use as action" become tools. */
    private suspend fun mcp(hub: Hub, q: JSONObject): HttpReply {
        val id = q.opt("id"); fun ok(r: JSONObject) = json(JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", r).toString())
 fun tools() = hub.store.now.tasks.filter { it.asAction }
 fun plain(t: TaskDef) = t.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(50).ifBlank { t.id }
        // Two tasks can share a name, but a client calls tools by name, so the second would never run.
 fun slug(t: TaskDef) = plain(t).let { s -> if (tools().first { plain(it) == s }.id == t.id) s else "${s}_${t.id.take(6)}" }
        return when (q.optString("method")) {
            "initialize" -> ok(JSONObject().put("protocolVersion", q.optJSONObject("params")?.optString("protocolVersion") ?: "2025-06-18").put("capabilities", JSONObject().put("tools", JSONObject())).put("serverInfo", JSONObject().put("name", "Flowrivo").put("version", "1.0.0")))
            "ping" -> ok(JSONObject())
            "tools/list" -> ok(JSONObject().put("tools", JSONArray(tools().map { t -> JSONObject().put("name", slug(t)).put("description", t.note.ifBlank { t.name }).put("inputSchema", JSONObject().put("type", "object").put("properties", JSONObject().apply { t.params.forEach { put(cleanName(it.name), JSONObject().put("type", "string").put("description", it.label)) } }).put("required", JSONArray(t.params.filter { it.required }.map { cleanName(it.name) }))) })))
            "tools/call" -> { val p = q.getJSONObject("params"); val t = tools().firstOrNull { slug(it) == p.getString("name") }; if (t == null) json(JSONObject().put("jsonrpc", "2.0").put("id", id).put("error", JSONObject().put("code", -32602).put("message", "Unknown tool")).toString()) else { val a = p.optJSONObject("arguments") ?: JSONObject(); val r = hub.execute(RunRequest(t, a.keys().asSequence().associateWith { a.get(it).toString() }, "AI assistant")); ok(JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text").put("text", r.result ?: if (r.status == RunStatus.DONE) "Done" else r.message))).put("isError", r.status != RunStatus.DONE)) } }
            else -> if (id == null) HttpReply(202) else json(JSONObject().put("jsonrpc", "2.0").put("id", id).put("error", JSONObject().put("code", -32601).put("message", "Unknown method")).toString())
        }
    }
}

/** OAuth 2 with PKCE. The sign-in page returns to a loopback address on this phone. */
object OAuth {
    suspend fun token(hub: Hub, client: String, secret: String, auth: String, tokenUrl: String, scopes: String, force: Boolean, fail: (String, Need?) -> Nothing): String {
        val key = "oauth.${(client + tokenUrl).hashCode()}"; val saved = hub.vault.get(key)?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (!force && saved != null) { if (saved.optLong("until") > System.currentTimeMillis() + 60_000) return saved.getString("token"); saved.optString("refresh").ifEmpty { null }?.let { r -> try { return ask(hub, key, tokenUrl, mapOf("grant_type" to "refresh_token", "refresh_token" to r, "client_id" to client, "client_secret" to secret), r) } catch (e: Refused) { /* Signed out on the other side, so sign in again. Being offline or stopped is passed on instead. */ } } }
        val v = WebUi.newToken(); val ch = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(v.toByteArray())); val state = newId(); val d = CompletableDeferred<Pair<String?, String?>>(); val port = 18765
        val s = MiniServer(port, hub.scope, { true }, null, loopback = true) { r -> if (r.query["state"] == state) d.complete(r.query["code"] to r.query["error"]); HttpReply(200, body = "<meta name=viewport content='width=device-width'><body style='font:18px sans-serif;padding:2em'>You can go back to Flowrivo now.", mime = "text/html") }; s.start(); val back = "http://127.0.0.1:$port/"
        try {
            if (!com.riyadm.flowrivo.AppState.visible && !android.provider.Settings.canDrawOverlays(hub.app)) fail("Flowrivo can't open the sign-in page from the background", Need.OVERLAY)
            hub.app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(auth).buildUpon().appendQueryParameter("client_id", client).appendQueryParameter("redirect_uri", back).appendQueryParameter("response_type", "code").appendQueryParameter("scope", scopes).appendQueryParameter("state", state).appendQueryParameter("code_challenge", ch).appendQueryParameter("code_challenge_method", "S256").appendQueryParameter("access_type", "offline").build()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            val (code, err) = withTimeoutOrNull(300_000) { d.await() } ?: fail("Sign-in wasn't finished", null); if (code == null) fail("Sign-in failed: $err", null); return ask(hub, key, tokenUrl, mapOf("grant_type" to "authorization_code", "code" to code, "redirect_uri" to back, "client_id" to client, "client_secret" to secret, "code_verifier" to v), null)
        } finally { s.stop() }
    }
    private class Refused(message: String) : Exception(message)
    private suspend fun ask(hub: Hub, key: String, url: String, f: Map<String, String>, oldRefresh: String?): String { val b = okhttp3.FormBody.Builder().apply { f.filterValues { it.isNotEmpty() }.forEach { (k, v) -> add(k, v) } }.build(); val (c, t) = with(com.riyadm.flowrivo.actions.Http) { client(30, false, true, false).newCall(okhttp3.Request.Builder().url(url).header("Accept", "application/json").post(b).build()).await() }.use { it.code to withContext(Dispatchers.IO) { it.body.string() } }; val j = runCatching { JSONObject(t) }.getOrDefault(JSONObject()); val a = j.optString("access_token"); if (c !in 200..299 || a.isEmpty()) { val why = "The service refused to give a token: ${j.optString("error_description", j.optString("error", "$c"))}"; throw if (c in 400..499 && f["grant_type"] == "refresh_token") Refused(why) else StepFailure(why) }; hub.vault.put(key, JSONObject().put("token", a).put("refresh", j.optString("refresh_token").ifEmpty { oldRefresh.orEmpty() }).put("until", System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000).toString()); return a }
}

/** Turns a sentence into a draft that the user reviews before anything can run. */
object Drafts {
    private fun catalog(hub: Hub) = buildString { append("ACTIONS (id | title | args)\n"); hub.actions.all.forEach { a -> val s = a.spec; append(s.id).append(" | ").append(s.title).append(" | ").append(s.fields.filter { !it.advanced }.joinToString(", ") { f -> f.key + if (f.choices.isNotEmpty()) "(" + f.choices.joinToString("/") { it.id } + ")" else "" }).append('\n') }; append("TRIGGERS (id | title | kind | args)\n"); TriggerRegistry.all.forEach { t -> val s = t.spec; append(s.id).append(" | ").append(s.title).append(" | ").append(s.kind).append(" | ").append(s.fields.filter { !it.advanced }.joinToString(", ") { f -> f.key + if (f.choices.isNotEmpty()) "(" + f.choices.joinToString("/") { it.id } + ")" else "" }).append('\n') } }
    private val RULES = "You build automations for an Android app. Reply with one JSON object only, no prose, no code fences: {\"name\":string,\"summary\":string,\"triggers\":[{\"type\":triggerId,\"args\":{}}],\"any\":boolean,\"steps\":[{\"type\":actionId,\"args\":{},\"if\":string?}]}. Every arg value is a string. \"if\" is a condition such as \"%BATT < 20\". Blocks use flow.if (with \"if\"), flow.else, flow.endif, flow.for, flow.endfor. Variables look like %name; built-ins include %BATT %TIME %DATE %SSID %WIFI %APP. Use only ids from the lists. Leave triggers empty when the user only wants a task."

    data class Draft(val flow: FlowDef?, val task: TaskDef, val summary: String, val dropped: List<String>)
    suspend fun think(hub: Hub, what: String): Draft {
        val r = com.riyadm.flowrivo.actions.Ai.ask(hub, what, "$RULES\n\n${catalog(hub)}", maxTokens = 4000); val j = runCatching { JSONObject(r.substring(r.indexOf('{'), r.lastIndexOf('}') + 1)) }.getOrElse { throw StepFailure("The AI's answer couldn't be read. Try describing it differently") }
        val bad = ArrayList<String>(); fun args(o: JSONObject?) = o?.keys()?.asSequence()?.associateWith { o.get(it).toString() }.orEmpty()
 fun <T> each(a: JSONArray?, f: (JSONObject) -> T?) = a?.let { (0 until it.length()).mapNotNull { i -> f(it.getJSONObject(i)) } }.orEmpty()
        val steps = each(j.optJSONArray("steps")) { o -> val t = o.optString("type"); if (hub.actions.find(t) == null) { bad += t; null } else Step(type = t, args = args(o.optJSONObject("args")), cond = CondText.parse(o.optString("if"))) }
        val trig = each(j.optJSONArray("triggers")) { o -> val t = o.optString("type"); if (TriggerRegistry.find(t) == null) { bad += t; null } else TriggerNode.Leaf(type = t, args = args(o.optJSONObject("args"))) }
        if (steps.isEmpty()) throw StepFailure("The AI couldn't build that. Try describing it differently"); val name = j.optString("name").ifBlank { "New task" }.take(60); val task = TaskDef(name = name, steps = steps, note = j.optString("summary"))
        return Draft(if (trig.isEmpty()) null else FlowDef(name = name, trigger = TriggerNode.Group(mode = if (j.optBoolean("any")) GroupMode.ANY else GroupMode.ALL, children = trig), enterTaskId = task.id, enabled = false, needsReview = true), task, j.optString("summary"), bad)
    }
    suspend fun make(hub: Hub, what: String): String { val d = think(hub, what); hub.store.edit("AI draft") { w -> w.copy(tasks = w.tasks + d.task, flows = w.flows + listOfNotNull(d.flow)) }; return d.task.name }
}
