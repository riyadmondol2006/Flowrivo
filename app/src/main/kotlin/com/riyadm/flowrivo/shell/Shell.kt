package com.riyadm.flowrivo.shell

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.riyadm.flowrivo.BuildConfig
import com.riyadm.flowrivo.core.Need
import com.riyadm.flowrivo.core.StepFailure
import com.riyadm.flowrivo.data.Prefs
import dadb.AdbKeyPair
import dadb.Dadb
import kotlinx.coroutines.*
import rikka.shizuku.Shizuku
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

data class ShellResult(val code: Int, val out: String, val err: String) { val ok get() = code == 0 }

/** Runs inside Shizuku's process with shell (or root) identity. */
class ShellService() : IShell.Stub() {
    @Suppress("unused") constructor(context: Context) : this()
    override fun destroy() { exitProcess(0) }
    override fun exec(command: String, timeoutMs: Long): Array<String> = runProcess(arrayOf("sh", "-c", command), timeoutMs).let { arrayOf(it.code.toString(), it.out, it.err) }
}

internal fun runProcess(cmd: Array<String>, timeoutMs: Long): ShellResult {
    val p = ProcessBuilder(*cmd).start()
    p.outputStream.close()
    val out = StringBuilder(); val err = StringBuilder()
    // Both pipes are drained at once, otherwise a chatty command can block on a full buffer.
    val a = Thread { runCatching { p.inputStream.bufferedReader().use { out.append(it.readText()) } } }.apply { start() }
    val b = Thread { runCatching { p.errorStream.bufferedReader().use { err.append(it.readText()) } } }.apply { start() }
    val done = if (timeoutMs <= 0) { p.waitFor(); true } else p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
    if (!done) p.destroyForcibly()
    a.join(1000); b.join(1000)
    return ShellResult(if (done) p.exitValue() else 124, out.toString().trimEnd('\n'), if (done) err.toString().trimEnd('\n') else "Timed out")
}

/** The routes to a privileged shell, tried in order: Shizuku, root, then ADB over Wi-Fi. */
class Shell(private val ctx: Context, private val prefs: Prefs, private val scope: CoroutineScope) {
    enum class Route(val label: String) { SHIZUKU("Shizuku"), ROOT("Root"), ADB("ADB over Wi-Fi"), NONE("Not connected") }

    @Volatile private var remote: IShell? = null
    private var binding: CompletableDeferred<IShell>? = null
    private val args = Shizuku.UserServiceArgs(ComponentName(ctx.packageName, ShellService::class.java.name)).daemon(false).processNameSuffix("shell").debuggable(BuildConfig.DEBUG).version(BuildConfig.VERSION_CODE)
    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName?, b: IBinder?) { if (b != null && b.pingBinder()) { val s = IShell.Stub.asInterface(b); remote = s; binding?.complete(s) } }
        override fun onServiceDisconnected(n: ComponentName?) { remote = null; binding = null }
    }

    fun shizukuRunning() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    fun shizukuGranted() = shizukuRunning() && runCatching { !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
    fun askShizuku() { runCatching { Shizuku.requestPermission(71) } }

    private var rootKnown: Boolean? = null
    fun hasSu() = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/data/adb/ksu/bin/su").any { File(it).exists() } || System.getenv("PATH").orEmpty().split(':').any { File(it, "su").exists() }
    private suspend fun rootWorks(): Boolean = rootKnown ?: withContext(Dispatchers.IO) { hasSu() && runCatching { runProcess(arrayOf("su", "-c", "id"), 15_000).out.contains("uid=0") }.getOrDefault(false) }.also { rootKnown = it }

    fun quickRoute(): Route = when { shizukuGranted() -> Route.SHIZUKU; rootKnown == true -> Route.ROOT; prefs.adbEnabled -> Route.ADB; else -> Route.NONE }
    suspend fun route(): Route = when { shizukuGranted() -> Route.SHIZUKU; rootWorks() -> Route.ROOT; prefs.adbEnabled && runCatching { adb("true", 4000).ok }.getOrDefault(false) -> Route.ADB; else -> Route.NONE }

    /** Runs [command] with elevated rights or explains what's missing. */
    suspend fun run(command: String, timeoutMs: Long = 20_000): ShellResult = withContext(Dispatchers.IO) {
        when (route()) {
            Route.SHIZUKU -> shizuku(command, timeoutMs)
            Route.ROOT -> root(command, timeoutMs)
            Route.ADB -> adb(command, timeoutMs)
            Route.NONE -> throw StepFailure("Android only lets a shell do this. Connect Shizuku, ADB over Wi-Fi or root in Setup", Need.SHELL)
        }
    }
    suspend fun must(command: String): String = run(command).let { if (!it.ok) throw StepFailure(it.err.ifBlank { it.out }.ifBlank { "The shell command failed (${it.code})" }.lines().first()) else it.out }

    suspend fun shizuku(command: String, timeoutMs: Long): ShellResult = withContext(Dispatchers.IO) {
        if (!shizukuRunning()) throw StepFailure("Shizuku isn't running", Need.SHELL)
        if (!shizukuGranted()) throw StepFailure("Shizuku hasn't allowed Flowrivo yet", Need.SHELL)
        val s = remote?.takeIf { it.asBinder().pingBinder() } ?: withTimeout(10_000) {
            val d = binding ?: CompletableDeferred<IShell>().also { binding = it; withContext(Dispatchers.Main) { Shizuku.bindUserService(args, conn) } }
            d.await()
        }
        s.exec(command, timeoutMs).let { ShellResult(it[0].toInt(), it[1], it[2]) }
    }
    suspend fun root(command: String, timeoutMs: Long): ShellResult = withContext(Dispatchers.IO) { if (!hasSu()) throw StepFailure("This phone isn't rooted", Need.ROOT); runProcess(arrayOf("su", "-c", command), timeoutMs) }
    suspend fun plain(command: String, timeoutMs: Long): ShellResult = withContext(Dispatchers.IO) { runProcess(arrayOf("sh", "-c", command), timeoutMs) }

    suspend fun adb(command: String, timeoutMs: Long, host: String = prefs.adbHost, port: Int = prefs.adbPort): ShellResult = withContext(Dispatchers.IO) {
        try {
            withTimeout(timeoutMs) { runInterruptible { Dadb.create(host, port, keys()).use { d -> d.shell(command).let { ShellResult(it.exitCode, it.output.trimEnd('\n'), it.errorOutput.trimEnd('\n')) } } } }
        } catch (e: java.io.IOException) { throw StepFailure("Couldn't reach ADB at $host:$port. ${e.message.orEmpty()}", Need.SHELL) }
    }
    private fun keys(): AdbKeyPair {
        val priv = File(ctx.noBackupFilesDir, "adbkey"); val pub = File(ctx.noBackupFilesDir, "adbkey.pub")
        if (!priv.exists() || !pub.exists()) AdbKeyPair.generate(priv, pub)
        return AdbKeyPair.read(priv, pub)
    }

    /** Hands the app every permission that a shell can grant, so later steps don't need one. */
    suspend fun grantAll(): List<String> {
        val pkg = ctx.packageName
        val done = ArrayList<String>()
        for (p in listOf("WRITE_SECURE_SETTINGS", "READ_LOGS", "DUMP", "PACKAGE_USAGE_STATS", "SET_VOLUME_KEY_LONG_PRESS_LISTENER", "CHANGE_CONFIGURATION")) if (run("pm grant $pkg android.permission.$p").ok) done += p
        run("appops set $pkg PROJECT_MEDIA allow"); run("appops set $pkg GET_USAGE_STATS allow"); run("dumpsys deviceidle whitelist +$pkg")
        return done
    }
}
