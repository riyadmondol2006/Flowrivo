package com.riyadm.flowrivo.system

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri
import com.riyadm.flowrivo.BuildConfig
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.actions.Http
import com.riyadm.flowrivo.core.FlowrivoJson
import com.riyadm.flowrivo.core.StepFailure
import com.riyadm.flowrivo.export.Exported
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Request

/** One version on the releases page. */
data class Release(val version: String, val notes: String, val apk: String, val size: Long, val sha256: String) {
    companion object {
        /** Reads GitHub's answer about the newest release. Nothing when it holds no app file. */
        fun read(json: String): Release? {
            val o = FlowrivoJson.parseToJsonElement(json).jsonObject
            fun JsonObject.text(k: String) = (get(k) as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull.orEmpty()
            val files = (o["assets"] as? JsonArray).orEmpty().map { it.jsonObject }.filter { it.text("name").endsWith(".apk") }
            val f = files.firstOrNull { it.text("name") == "Flowrivo.apk" } ?: files.firstOrNull() ?: return null
            return Release(o.text("tag_name").removePrefix("v"), news(o.text("body")), f.text("browser_download_url"), f["size"]?.jsonPrimitive?.longOrNull ?: 0, f.text("digest").removePrefix("sha256:"))
        }
        /** The list under "What's new". The rest of a release's text is about downloading by hand. */
        fun news(body: String): String = body.lines().dropWhile { !it.startsWith("## What's new") }.drop(1).takeWhile { !it.startsWith("## ") }.joinToString("\n") { it.trim().replace(Regex("^[-*] "), "• ").replace("**", "").replace("`", "") }.trim()
        /** Whether version [a] came after [b], number by number. */
        fun newer(a: String, b: String): Boolean {
            fun parts(v: String): List<Long>? = v.substringBefore('-').split('.').map { it.toLongOrNull() }.let { l -> if (null in l) null else l.filterNotNull() }
            val x = parts(a) ?: return false; val y = parts(b) ?: return false
            for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 }); if (d != 0) return d > 0 }
            return false
        }
    }
}

/**
 * Looks for a new version on GitHub once a day, downloads it and hands it to Android to install.
 * Android only accepts it when it's signed with the same key as the version that's running.
 */
object Updates {
    const val HOME = "https://github.com/${BuildConfig.REPO}"
    private const val DAY = 86_400_000L

    sealed interface State
    data object Idle : State
    data object Checking : State
    data class Found(val release: Release) : State
    data class Loading(val release: Release, val done: Long) : State
    data class Ready(val release: Release, val file: File) : State
    data class Installing(val release: Release, val file: File) : State
    data class Failed(val why: String, val release: Release?) : State

    val state = MutableStateFlow<State>(Idle)
    private var job: Job? = null
    /** An exported app gets its updates from whoever made it. */
    val possible get() = !Exported.on

    fun follow(hub: Hub) {
        if (!possible) return
        hub.scope.launch(Dispatchers.IO) {
            folder(hub.app).deleteRecursively()
            // Only the released app asks by itself, so trying things out on a computer doesn't bother GitHub.
            while (!BuildConfig.DEBUG) { delay(20_000); if (hub.prefs.updateCheck && System.currentTimeMillis() - hub.prefs.updateLast !in 0..DAY) look(hub, quiet = true); delay(3_600_000) }
        }
    }

    fun check(hub: Hub) = start(hub) { look(hub, quiet = false) }
    /** Downloads what was found and goes on to install it. */
    fun fetch(hub: Hub, r: Release) = start(hub) { val f = download(hub.app, r); state.value = Ready(r, f); if (allowed(hub.app)) install(hub, r, f) }
    fun install(hub: Hub, r: Ready) = start(hub) { install(hub, r.release, r.file) }
    fun cancel() { val r = (state.value as? Loading)?.release ?: return; job?.cancel(); state.value = Found(r) }
    private fun start(hub: Hub, f: suspend () -> Unit) { job?.cancel(); job = hub.scope.launch(Dispatchers.IO) { f() } }

    fun allowed(c: Context) = c.packageManager.canRequestPackageInstalls()
    /** Where Android asks whether Flowrivo may install apps. */
    fun askLeave(c: Context) { c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${c.packageName}".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

    private suspend fun look(hub: Hub, quiet: Boolean) {
        if (quiet && state.value !is Found && state.value != Idle) return
        if (!quiet) state.value = Checking
        try {
            val from = if (BuildConfig.DEBUG) hub.prefs.updateFrom.ifBlank { null } else null
            val r = Release.read(from?.let(::get) ?: newest()); hub.prefs.updateLast = System.currentTimeMillis()
            val new = r?.takeIf { Release.newer(it.version, BuildConfig.VERSION_NAME) }; state.value = if (new == null) Idle else Found(new)
            if (quiet && new != null && hub.prefs.updateTold != new.version) { hub.prefs.updateTold = new.version; hub.notices.updateFound(new.version) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { if (!quiet) state.value = Failed(words(e), null) }
    }

    /**
     * Each release describes itself in a small file. GitHub's own interface says the same, but answers only sixty times an hour per
     * internet address, and on mobile networks thousands of phones share one.
     */
    private fun newest(): String = try { get("$HOME/releases/latest/download/update.json") } catch (e: StepFailure) { get("https://api.github.com/repos/${BuildConfig.REPO}/releases/latest") }
    private fun get(url: String): String = client(30).newCall(Request.Builder().url(url).header("Accept", "application/vnd.github+json").header("User-Agent", "Flowrivo").build()).execute().use { a ->
        when (a.code) { 200 -> a.body.string(); 404 -> throw StepFailure("There's no release to download yet"); 403, 429 -> throw StepFailure("GitHub is busy. Try again in an hour"); else -> throw StepFailure("GitHub answered with error ${a.code}. Try again later") }
    }
    private fun client(sec: Long) = Http.base.newBuilder().readTimeout(sec, TimeUnit.SECONDS).build()
    private fun folder(c: Context) = File(c.cacheDir, "updates")

    private suspend fun download(c: Context, r: Release): File = guard(r) {
        state.value = Loading(r, 0); val dir = folder(c).apply { deleteRecursively(); mkdirs() }; val part = File(dir, "part"); val sum = MessageDigest.getInstance("SHA-256")
        client(60).newCall(Request.Builder().url(r.apk).header("User-Agent", "Flowrivo").build()).execute().use { a ->
            if (!a.isSuccessful) throw StepFailure("The download failed with error ${a.code}. Try again later")
            part.outputStream().use { out -> val buf = ByteArray(64 * 1024); var done = 0L; var told = 0L
                a.body.byteStream().use { s -> while (true) { val n = s.read(buf); if (n < 0) break; currentCoroutine().ensureActive(); out.write(buf, 0, n); sum.update(buf, 0, n); done += n; if (done - told > 100_000) { told = done; state.value = Loading(r, done) } } }
                if (r.size > 0 && done != r.size) throw StepFailure("The download broke off. Try again") }
        }
        if (r.sha256.isNotEmpty() && !sum.digest().joinToString("") { "%02x".format(it) }.equals(r.sha256, true)) throw StepFailure("The download arrived damaged. Try again")
        val f = File(dir, "Flowrivo-${r.version}.apk"); if (!part.renameTo(f)) throw StepFailure("There was no room to save the download"); inspect(c, f); f
    }
    private suspend fun currentCoroutine() = kotlin.coroutines.coroutineContext

    /** Android checks all this as well, but only says that the app wasn't installed. */
    private fun inspect(c: Context, f: File) {
        val pm = c.packageManager; @Suppress("DEPRECATION") val flag = PackageManager.GET_SIGNATURES
        val new = pm.getPackageArchiveInfo(f.path, flag) ?: throw StepFailure("The download isn't an app that this phone can read"); val now = pm.getPackageInfo(c.packageName, flag)
        if (new.packageName != c.packageName) throw StepFailure("The download is a different app")
        if (androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(new) <= androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(now)) throw StepFailure("The download isn't newer than what you have")
        @Suppress("DEPRECATION") val a = new.signatures?.toSet(); @Suppress("DEPRECATION") val b = now.signatures?.toSet()
        if (!a.isNullOrEmpty() && a != b) throw StepFailure("This update is signed with another key, so Android won't install it over your version. Make a backup, uninstall Flowrivo and install the new one by hand")
    }

    private suspend fun install(hub: Hub, r: Release, f: File) { guard(r) {
        val c = hub.app; state.value = Installing(r, f); val pi = c.packageManager.packageInstaller
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(c.packageName); setSize(f.length()); if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED) }
        hub.prefs.updateTo = r.version
        // Android ends this process as soon as the new version is in, so nothing may be left unsaved.
        hub.store.flush(); hub.globals.flush(); val id = pi.createSession(p)
        pi.openSession(id).use { s -> s.openWrite("Flowrivo", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            s.commit(PendingIntent.getBroadcast(c, id, Intent(c, UpdateReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0).intentSender) }
    } }

    private suspend fun <T> guard(r: Release, f: suspend () -> T): T = try { withContext(Dispatchers.IO) { f() } } catch (e: CancellationException) { throw e } catch (e: Exception) { state.value = Failed(words(e), r); throw CancellationException("update failed") }
    private fun words(e: Exception) = when (e) { is StepFailure -> e.message; is IOException -> Http.explain(e, "GitHub").message; else -> e.message }.orEmpty().ifBlank { "Something went wrong. Try again" }

    /** Android's answer to an installation. */
    fun answer(hub: Hub, i: Intent) {
        val at = state.value; val r = (at as? Installing)?.release; val f = (at as? Installing)?.file; val said = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        when (val s = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> { @Suppress("DEPRECATION") val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return; runCatching { hub.app.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> state.value = if (r != null && f != null) Ready(r, f) else Idle
            else -> state.value = Failed(when (s) {
                PackageInstaller.STATUS_FAILURE_STORAGE -> "There isn't enough room on this phone. Free some space and try again"
                PackageInstaller.STATUS_FAILURE_BLOCKED -> "This phone doesn't let Flowrivo install apps. Download the file and open it yourself"
                PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "This version doesn't run on this phone"
                PackageInstaller.STATUS_FAILURE_CONFLICT -> "Android won't install it over your version. It may be signed with another key"
                else -> "Android didn't install it" + if (said.isBlank()) "" else ": $said"
            }, r)
        }
    }
    /** Said once, right after the new version took over, because the app was closed for it. */
    fun landed(hub: Hub) { val to = hub.prefs.updateTo; if (to.isEmpty()) return; hub.prefs.updateTo = ""; if (to == BuildConfig.VERSION_NAME) hub.notices.updated(to) }
}

class UpdateReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { Hub.orNull?.let { Updates.answer(it, i) } } }
