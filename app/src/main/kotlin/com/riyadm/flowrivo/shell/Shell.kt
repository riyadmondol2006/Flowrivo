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
import kotlinx.coroutines.sync.withLock
import rikka.shizuku.Shizuku
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

data class ShellResult(val code: Int, val out: String, val err: String) { val ok get() = code == 0 }

/** Runs inside Shizuku's process with shell (or root) identity. */
class ShellService() : IShell.Stub() {
    @Suppress("unused") constructor(context: Context) : this()
    override fun destroy() { exitProcess(0) }
    override fun exec(command: String, timeoutMs: Long): Array<String> = runProcess(arrayOf("sh", "-c", command), timeoutMs, 200_000).let { arrayOf(it.code.toString(), it.out, it.err) }
}

/** Interrupting the thread ends the command too. [limit] is in characters: replies from Shizuku's process have to fit in one message. */
internal fun runProcess(cmd: Array<String>, timeoutMs: Long, limit: Int = 4_000_000): ShellResult {
    val p = ProcessBuilder(*cmd).start()
    try {
        p.outputStream.close()
        // Collected as it comes: a command that leaves something running in the background never closes its pipe.
        class Pipe(from: java.io.InputStream) {
            private val text = StringBuffer(); @Volatile private var cut = false
            // Both pipes are drained at once, otherwise a chatty command can block on a full buffer.
            private val t = Thread { runCatching { from.reader().use { r -> val b = CharArray(8192); while (true) { val n = r.read(b); if (n < 0) break; if (text.length < limit) text.append(b, 0, n) else cut = true } } } }.apply { isDaemon = true; start() }
            fun read(): String { t.join(1000); return text.toString().trimEnd('\n') + if (cut) "\n… (cut, there was too much)" else "" }
        }
        val out = Pipe(p.inputStream); val err = Pipe(p.errorStream)
        val done = if (timeoutMs <= 0) { p.waitFor(); true } else p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!done) p.destroyForcibly()
        return ShellResult(if (done) p.exitValue() else 124, out.read(), if (done) err.read() else "Timed out")
    } finally { p.destroyForcibly() }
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

    private val binds = kotlinx.coroutines.sync.Mutex()
    private var rootKnown: Boolean? = null
    fun hasSu() = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/data/adb/ksu/bin/su").any { File(it).exists() } || System.getenv("PATH").orEmpty().split(':').any { File(it, "su").exists() }
    private suspend fun rootWorks(): Boolean = rootKnown ?: runInterruptible(Dispatchers.IO) { hasSu() && try { runProcess(arrayOf("su", "-c", "id"), 15_000).out.contains("uid=0") } catch (e: java.io.IOException) { false } }.also { rootKnown = it }

    fun quickRoute(): Route = when { shizukuGranted() -> Route.SHIZUKU; rootKnown == true -> Route.ROOT; prefs.adbEnabled -> Route.ADB; else -> Route.NONE }
    suspend fun route(): Route = when { shizukuGranted() -> Route.SHIZUKU; rootWorks() -> Route.ROOT; prefs.adbEnabled && runCatching { adb("true", 4000).ok }.getOrDefault(false) -> Route.ADB; else -> Route.NONE }

    /** Runs [command] with elevated rights or explains what's missing. */
    suspend fun run(command: String, timeoutMs: Long = 20_000): ShellResult = withContext(Dispatchers.IO) {
        when (route()) {
            Route.SHIZUKU -> shizuku(command, timeoutMs)
            Route.ROOT -> root(command, timeoutMs)
            Route.ADB -> adb(command, timeoutMs)
            Route.NONE -> throw StepFailure("Android only lets a shell do this. Connect Shizuku, ADB over Wi-Fi or root in Health check", Need.SHELL)
        }
    }
    /** The line that says what went wrong. Android's own commands bury it under a blank line and a heading, and follow it with a stack trace. */
    internal fun reason(r: ShellResult): String { val l = r.err.ifBlank { r.out }.lines().map { it.trim() }.filter { it.isNotEmpty() }; return (l.firstOrNull { Regex("^[\\w.$]+(Exception|Error): .+").matches(it) }?.substringAfter(": ") ?: l.firstOrNull { !it.startsWith("Exception occurred") })?.take(300) ?: "The shell command failed (${r.code})" }
    suspend fun must(command: String): String = run(command).let { if (!it.ok) throw StepFailure(reason(it)) else it.out }

    suspend fun shizuku(command: String, timeoutMs: Long): ShellResult = withContext(Dispatchers.IO) {
        if (!shizukuRunning()) throw StepFailure("Shizuku isn't running", Need.SHELL)
        if (!shizukuGranted()) throw StepFailure("Shizuku hasn't allowed Flowrivo yet", Need.SHELL)
        val s = binds.withLock {
            // Each try binds afresh. Waiting on one that never answered would keep the shell broken until the app restarts.
            remote?.takeIf { it.asBinder().pingBinder() } ?: run {
                val d = CompletableDeferred<IShell>().also { binding = it }; withContext(Dispatchers.Main) { Shizuku.bindUserService(args, conn) }
                withTimeoutOrNull(10_000) { d.await() } ?: throw StepFailure("Shizuku didn't answer. Restart it and try again", Need.SHELL)
            }
        }
        // The call can't be interrupted from here, so a stopped task leaves it to end by itself.
        val r = scope.async(Dispatchers.IO) { s.exec(command, timeoutMs) }
        try { r.await().let { ShellResult(it[0].toInt(), it[1], it[2]) } } catch (e: android.os.RemoteException) { throw StepFailure("The shell stopped answering. Try again", Need.SHELL) }
    }
    suspend fun root(command: String, timeoutMs: Long): ShellResult = runInterruptible(Dispatchers.IO) { if (!hasSu()) throw StepFailure("This phone isn't rooted", Need.ROOT); try { runProcess(arrayOf("su", "-c", command), timeoutMs) } catch (e: java.io.IOException) { throw StepFailure("This phone has root, but it won't let Flowrivo use it. Check your root manager", Need.ROOT) } }
    suspend fun plain(command: String, timeoutMs: Long): ShellResult = runInterruptible(Dispatchers.IO) { runProcess(arrayOf("sh", "-c", command), timeoutMs) }

    suspend fun adb(command: String, timeoutMs: Long, host: String = prefs.adbHost, port: Int = prefs.adbPort): ShellResult = withContext(Dispatchers.IO) {
        val limit = if (timeoutMs <= 0) 0 else timeoutMs.coerceAtMost(3_600_000).toInt()
        try {
            coroutineScope {
                // "localhost" can also mean the IPv6 address, where an older phone may not be listening.
                val d = Dadb.create(if (host.equals("localhost", true)) "127.0.0.1" else host, port, keys(), if (limit == 0) 10_000 else minOf(limit, 10_000), if (limit == 0) 0 else limit + 3_000)
                // Reading from the connection ignores interruption, so being stopped or out of time closes it instead.
                var late = false
                val closer = launch(start = CoroutineStart.UNDISPATCHED) { try { if (limit > 0) { delay(limit.toLong()); late = true } else awaitCancellation() } finally { runCatching { d.close() } } }
                try { runInterruptible { d.shell(command) }.let { if (late) ShellResult(124, "", "Timed out") else ShellResult(it.exitCode, it.output.trimEnd('\n'), it.errorOutput.trimEnd('\n')) } } catch (e: CancellationException) { throw e } catch (e: Exception) { if (late) ShellResult(124, "", "Timed out") else throw e } finally { closer.cancel() }
            }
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
