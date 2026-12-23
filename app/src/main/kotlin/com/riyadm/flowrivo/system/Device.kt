package com.riyadm.flowrivo.system

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.*
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.location.*
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.ConnectivityManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import android.provider.ContactsContract
import android.telephony.*
import androidx.core.content.ContextCompat
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.Need
import com.riyadm.flowrivo.core.StepFailure
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import kotlin.coroutines.resume

fun Context.has(vararg p: String) = p.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

object Net { fun localIp(ctx: Context): String = ctx.getSystemService(ConnectivityManager::class.java).let { cm -> cm.getLinkProperties(cm.activeNetwork)?.linkAddresses?.firstOrNull { it.address is Inet4Address }?.address?.hostAddress }.orEmpty() }
object ActivityMem { fun freeMb(ctx: Context) = ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.availMem / 1048576 }

object Clip {
    fun read(ctx: Context): String? = runCatching { ctx.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() }.getOrNull()
}

data class AppInfo(val pkg: String, val label: String, val system: Boolean, val launchable: Boolean)
object Apps {
    @Volatile private var cache: List<AppInfo>? = null
    fun forget() { cache = null }
    fun all(ctx: Context): List<AppInfo> = cache ?: run {
        val pm = ctx.packageManager
        val launch = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.packageName }.toSet()
        pm.getInstalledApplications(0).map { AppInfo(it.packageName, it.loadLabel(pm).toString(), it.flags and ApplicationInfo.FLAG_SYSTEM != 0, it.packageName in launch) }.sortedBy { it.label.lowercase() }.also { cache = it }
    }
    fun label(ctx: Context, pkg: String): String = runCatching { ctx.packageManager.let { it.getApplicationInfo(pkg, 0).loadLabel(it).toString() } }.getOrDefault(pkg)
    /** Accepts a package name, an app's label, or `package/activity`. */
    fun resolve(ctx: Context, ref: String): String {
        val r = ref.trim().substringBefore('/')
        if (runCatching { ctx.packageManager.getPackageInfo(r, 0) }.isSuccess) return r
        return all(ctx).let { l -> l.firstOrNull { it.label.equals(r, true) && it.launchable } ?: l.firstOrNull { it.label.equals(r, true) } }?.pkg ?: throw StepFailure("\"$ref\" isn't installed")
    }
    fun launcher(ctx: Context) = ctx.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName.orEmpty()
    fun matches(ctx: Context, filter: String, pkg: String): Boolean = filter.isBlank() || filter.split(',').map { it.trim().substringBefore('/') }.any { it == pkg || com.riyadm.flowrivo.core.Matching.matches(it, pkg) || com.riyadm.flowrivo.core.Matching.matches(it, label(ctx, pkg)) }
}

/** Which app is in front: accessibility when it's on, usage history otherwise. */
object FrontApps {
    /** The switch in Android settings decides. Holding the permission counts only while nobody has touched that switch. */
    fun canUsage(ctx: Context) = when (ctx.getSystemService(android.app.AppOpsManager::class.java).let { @Suppress("DEPRECATION") it.checkOpNoThrow("android:get_usage_stats", android.os.Process.myUid(), ctx.packageName) }) { android.app.AppOpsManager.MODE_ALLOWED -> true; android.app.AppOpsManager.MODE_DEFAULT -> ctx.has(Manifest.permission.PACKAGE_USAGE_STATS); else -> false }
    private var seen: FrontApp? = null
    /** The app used before the one in front. Passing through the home screen doesn't count. */
    @Volatile var before = ""; private set
    private var here = ""
    internal fun note(ctx: Context, a: FrontApp) { if (a.pkg != here && a.pkg != Apps.launcher(ctx)) { before = here; here = a.pkg } }
    private var from = 0L
    @Synchronized fun usage(ctx: Context): FrontApp? {
        if (!canUsage(ctx)) return null
        val now = System.currentTimeMillis(); val since = if (from == 0L) now - 3_600_000 else from - 2_000
        val ev = ctx.getSystemService(UsageStatsManager::class.java).queryEvents(since, now) ?: return seen
        val e = UsageEvents.Event()
        while (ev.hasNextEvent()) { ev.getNextEvent(e); if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) { seen = FrontApp(e.packageName, e.className.orEmpty(), e.timeStamp); note(ctx, seen!!) } }
        from = now
        return seen
    }
    private fun byAccessibility(hub: Hub) = hub.prefs.appCheck != "usage" && Access.service != null
    fun current(ctx: Context, hub: Hub): FrontApp? = if (byAccessibility(hub)) hub.signals.frontApp.value ?: usage(ctx) else usage(ctx) ?: hub.signals.frontApp.value
    fun watch(ctx: Context, hub: Hub): Flow<FrontApp> = flow {
        if (Access.service == null && !canUsage(ctx)) throw StepFailure("Flowrivo can't see which app is open", Need.USAGE_ACCESS)
        val pm = ctx.getSystemService(android.os.PowerManager::class.java)
        while (true) {
            if (byAccessibility(hub)) current(ctx, hub)?.let { emit(it) } else if (pm.isInteractive) usage(ctx)?.let { emit(it) }
            if (byAccessibility(hub)) kotlinx.coroutines.withTimeoutOrNull(15_000) { val was = hub.signals.frontApp.value; hub.signals.frontApp.first { it != was } } else delay(hub.prefs.appCheckMs.coerceAtLeast(500).toLong())
        }
    }.distinctUntilChangedBy { it.pkg + it.activity }
}

object Places {
    private fun lm(ctx: Context) = ctx.getSystemService(LocationManager::class.java)
    fun allowed(ctx: Context) = ctx.has(Manifest.permission.ACCESS_FINE_LOCATION) || ctx.has(Manifest.permission.ACCESS_COARSE_LOCATION)
    @SuppressLint("MissingPermission")
    fun last(ctx: Context): Location? = if (!allowed(ctx)) null else runCatching { lm(ctx).let { m -> m.getProviders(true).mapNotNull { m.getLastKnownLocation(it) }.maxByOrNull { it.time } } }.getOrNull()
    fun provider(ctx: Context, precise: Boolean): String {
        val on = lm(ctx).getProviders(true)
        // Without a network provider the shared one stays silent unless it's asked to be precise, so go to the satellites.
        val want = if (precise) listOf("fused", LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER) else if (LocationManager.NETWORK_PROVIDER !in on) listOf(LocationManager.GPS_PROVIDER, "fused") else listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        return want.firstOrNull { it in on } ?: throw StepFailure("Location is switched off", Need.LOCATION)
    }
    fun need(ctx: Context) { if (!allowed(ctx)) throw StepFailure("Flowrivo doesn't have permission to use your location", Need.LOCATION) }

    /** The one way of looking that somebody chose. When it isn't there, using another in silence would only hide that. */
    private fun chosen(ctx: Context, source: String?): String? {
        val gps = source == LocationManager.GPS_PROVIDER; if (!gps && source != LocationManager.NETWORK_PROVIDER) return null
        if (source !in lm(ctx).allProviders) throw StepFailure(if (gps) "This phone has no GPS" else "This phone can't find places by the networks nearby. Choose another way to find them")
        if (gps && !ctx.has(Manifest.permission.ACCESS_FINE_LOCATION)) throw StepFailure("GPS needs permission to use your precise location", Need.LOCATION)
        if (!lm(ctx).isProviderEnabled(source!!)) throw StepFailure(if (gps) "GPS is switched off. Turn on location in Android settings" else "Finding places by network is switched off. Turn on location, and location accuracy, in Android settings", Need.LOCATION)
        return source
    }

    /** Where the phone is, found with [source] ("gps" or "network") or, when that's empty, with whatever works. */
    @SuppressLint("MissingPermission")
    suspend fun fix(ctx: Context, source: String? = null, precise: Boolean = true): Location? {
        need(ctx)
        val p = chosen(ctx, source) ?: provider(ctx, precise)
        // Before Android 11 a request only hears about the next move, so a place from a moment ago, or a made-up one, has to be looked up.
        if (Build.VERSION.SDK_INT < 30) lm(ctx).getLastKnownLocation(p)?.takeIf { android.os.SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < 5_000_000_000 }?.let { return it }
        return suspendCancellableCoroutine { c ->
            // Only one cancellation handler is allowed, so each branch registers its own.
            if (Build.VERSION.SDK_INT >= 30) { val stop = CancellationSignal(); c.invokeOnCancellation { stop.cancel() }; lm(ctx).getCurrentLocation(p, stop, ctx.mainExecutor) { if (c.isActive) c.resume(it) } }
            else { val l = object : LocationListener { override fun onLocationChanged(x: Location) { lm(ctx).removeUpdates(this); if (c.isActive) c.resume(x) }; @Deprecated("") override fun onStatusChanged(p: String?, s: Int, e: android.os.Bundle?) {} override fun onProviderEnabled(p: String) {} override fun onProviderDisabled(p: String) {} }
                @Suppress("DEPRECATION") lm(ctx).requestSingleUpdate(p, l, Looper.getMainLooper()); c.invokeOnCancellation { lm(ctx).removeUpdates(l) } }
        }
    }
    @SuppressLint("MissingPermission")
    fun updates(ctx: Context, everyMs: Long, metres: Float = 0f, precise: Boolean = false, source: String = ""): Flow<Location> = callbackFlow {
        need(ctx); val old = last(ctx); val began = android.os.SystemClock.elapsedRealtimeNanos(); var heard: Location? = null; var moved = false; var newest = 0L
        // Asking again, or asking a second way, can bring up a position from before the last one. That would walk the phone backwards.
        val l = object : LocationListener { override fun onLocationChanged(x: Location) { if (x.elapsedRealtimeNanos < newest) return; newest = x.elapsedRealtimeNanos; val age = (android.os.SystemClock.elapsedRealtimeNanos() - x.elapsedRealtimeNanos) / 1_000_000_000; if (x.elapsedRealtimeNanos > began) { heard = x; if (old == null || x.distanceTo(old) > 1) moved = true }; if (age < 900) trySend(x) }; @Deprecated("") override fun onStatusChanged(p: String?, s: Int, e: android.os.Bundle?) {} override fun onProviderEnabled(p: String) {} override fun onProviderDisabled(p: String) {} }
        // Yesterday's place says nothing about now.
        old?.takeIf { System.currentTimeMillis() - it.time < 900_000 }?.let { trySend(it) }
        val one = chosen(ctx, source); val p = one ?: provider(ctx, precise); var main = true; var also = false; var every = 0L; var over = false
        fun ask() = synchronized(l) { if (over) return@synchronized; lm(ctx).removeUpdates(l); if (main) lm(ctx).requestLocationUpdates(p, every, metres, l, Looper.getMainLooper()); if (also) lm(ctx).requestLocationUpdates(LocationManager.GPS_PROVIDER, every, metres, l, Looper.getMainLooper()) }
        // With the screen off there's no need to look as often.
        val pace = com.riyadm.flowrivo.engine.Pace; launch { pace.lit(ctx).collect { lit -> val e = if (lit) everyMs else pace.off(everyMs, Hub.get.prefs.offCheckSec * 1000L); if (e != every) { every = e; ask() } } }
        // Android may hand over a position it remembers right away, which says nothing about whether new ones will come.
        // Some phones have network location in name only. When it has said nothing for a while, ask the satellites as well.
        // Others repeat an old position as if it were new. One look at the satellites tells that apart from a phone that hasn't moved.
        if (one == null) launch { delay(30_000); if (moved || p == LocationManager.GPS_PROVIDER || !lm(ctx).isProviderEnabled(LocationManager.GPS_PROVIDER) || !ctx.has(Manifest.permission.ACCESS_FINE_LOCATION)) return@launch
            heard?.let { val real = withTimeoutOrNull(30_000) { try { fix(ctx, LocationManager.GPS_PROVIDER) } catch (e: StepFailure) { null } } ?: return@launch; val told = heard ?: it; if (real.distanceTo(told) < maxOf(300f, told.accuracy * 2)) return@launch; main = false; trySend(real) }
            also = true; ask() }
        awaitClose { synchronized(l) { over = true; lm(ctx).removeUpdates(l) } }
    }
    fun parse(s: String): Pair<Double, Double>? = s.split(',').let { p -> (p.getOrNull(0)?.trim()?.toDoubleOrNull() ?: return null) to (p.getOrNull(1)?.trim()?.toDoubleOrNull() ?: return null) }
    fun metres(a: Pair<Double, Double>, b: Pair<Double, Double>): Float = FloatArray(1).also { Location.distanceBetween(a.first, a.second, b.first, b.second, it) }[0]
}

/** Texts and picture messages, as the phone's messaging app stores them. */
object Texts {
    class Got(val from: String, val text: String, val sub: Int, val mms: Boolean)
    private val INBOX = android.net.Uri.parse("content://mms/inbox")
    private fun part(ctx: Context, u: String, col: String, where: String) = ctx.contentResolver.query(android.net.Uri.parse(u), arrayOf(col), where, null, null)?.use { c -> generateSequence { if (c.moveToNext()) c.getString(0).orEmpty() else null }.toList() }.orEmpty()
    /** Only messages that have arrived in full. Before that there's just a notice that one is waiting. */
    private fun read(ctx: Context, where: String): List<Pair<Long, Got>> = ctx.contentResolver.query(INBOX, arrayOf("_id", "sub_id"), "m_type=132 AND $where", null, "_id ASC")?.use { c -> generateSequence { if (c.moveToNext()) c.getLong(0) to c.getInt(1) else null }.toList() }.orEmpty().map { (id, sub) ->
        id to Got(part(ctx, "content://mms/$id/addr", "address", "type=137").firstOrNull().orEmpty(), part(ctx, "content://mms/part", "text", "mid=$id AND ct='text/plain'").joinToString("\n"), sub, true)
    }
    fun unreadPictures(ctx: Context): List<Got> = runCatching { read(ctx, "read=0").map { it.second } }.getOrDefault(emptyList())
    fun pictures(ctx: Context): Flow<Got> = flow {
        val base = ctx.contentResolver.query(INBOX, arrayOf("_id"), null, null, "_id DESC")?.use { if (it.moveToFirst()) it.getLong(0) else null } ?: 0
        val told = HashSet<Long>()
        val o = callbackFlow<Unit> { val w = object : android.database.ContentObserver(android.os.Handler(Looper.getMainLooper())) { override fun onChange(self: Boolean) { trySend(Unit) } }; ctx.contentResolver.registerContentObserver(android.net.Uri.parse("content://mms-sms"), true, w); trySend(Unit); awaitClose { ctx.contentResolver.unregisterContentObserver(w) } }
        // The sender and the parts are written just after the message itself.
        o.conflate().collect { delay(1000); read(ctx, "_id>$base").forEach { (id, m) -> if (told.add(id)) emit(m) } }
    }.flowOn(kotlinx.coroutines.Dispatchers.IO)
    /** The ways a person might name the SIM card that got a message: its place, its operator and its own name. */
    @SuppressLint("MissingPermission")
    fun sims(ctx: Context, sub: Int): List<String> = if (sub < 0 || !ctx.has(Manifest.permission.READ_PHONE_STATE)) emptyList() else runCatching { ctx.getSystemService(SubscriptionManager::class.java).getActiveSubscriptionInfo(sub)?.let { listOf("${it.simSlotIndex + 1}", it.carrierName?.toString().orEmpty(), it.displayName?.toString().orEmpty()) } }.getOrNull().orEmpty()
}

object Cells {
    /** Signal of the tower in use, 0 to 4, or null when there's none. */
    @SuppressLint("MissingPermission")
    fun level(ctx: Context): Int? {
        if (Build.VERSION.SDK_INT >= 28) return ctx.getSystemService(TelephonyManager::class.java).signalStrength?.level
        return if (android.provider.Settings.Global.getInt(ctx.contentResolver, "airplane_mode_on", 0) == 1) null else Listener.level(ctx)
    }
    /** Before Android 9 the strength can't be asked for, only listened to. The first question starts listening and waits a moment for the answer. */
    @Suppress("DEPRECATION") private object Listener {
        @Volatile private var level: Int? = null
        private var ear: PhoneStateListener? = null
        private val heard = java.util.concurrent.CountDownLatch(1)
        fun level(ctx: Context): Int? {
            val main = Looper.getMainLooper()
            // Android 8 makes the listener belong to the thread it's created on, and only the main one will do.
            if (heard.count > 0) android.os.Handler(main).post { if (ear == null) { ear = object : PhoneStateListener() { override fun onSignalStrengthsChanged(s: SignalStrength?) { level = s?.level; heard.countDown() } }; ctx.applicationContext.getSystemService(TelephonyManager::class.java).listen(ear, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS) } }
            if (Looper.myLooper() != main) heard.await(3, java.util.concurrent.TimeUnit.SECONDS)
            return level
        }
    }
    /** Some older phones leave the list of towers empty and only know the one in use. */
    @Suppress("DEPRECATION") @SuppressLint("MissingPermission")
    private fun older(ctx: Context): List<String> = if (Build.VERSION.SDK_INT >= 29) emptyList() else when (val l = ctx.getSystemService(TelephonyManager::class.java).cellLocation) { is android.telephony.gsm.GsmCellLocation -> listOfNotNull(l.cid.takeIf { it > 0 }?.let { "GSM:$it" }); is android.telephony.cdma.CdmaCellLocation -> listOfNotNull(l.baseStationId.takeIf { it > 0 }?.let { "CDMA:$it" }); else -> emptyList() }

    @SuppressLint("MissingPermission")
    fun current(ctx: Context): List<String> {
        if (!ctx.has(Manifest.permission.ACCESS_FINE_LOCATION)) return emptyList()
        return ctx.getSystemService(TelephonyManager::class.java).allCellInfo.orEmpty().filter { it.isRegistered }.mapNotNull { i -> when (i) {
            is CellInfoLte -> "LTE:${i.cellIdentity.ci}"; is CellInfoGsm -> "GSM:${i.cellIdentity.cid}"; is CellInfoWcdma -> "WCDMA:${i.cellIdentity.cid}"; is CellInfoCdma -> "CDMA:${i.cellIdentity.basestationId}"
            else -> if (Build.VERSION.SDK_INT >= 29 && i is CellInfoNr) "NR:${(i.cellIdentity as CellIdentityNr).nci}" else null
        } }.ifEmpty { older(ctx) }
    }
}

data class NowPlaying(val pkg: String, val title: String, val artist: String, val album: String, val duration: Long, val position: Long, val playing: Boolean)
object Media {
    fun sessions(ctx: Context): List<MediaController> = runCatching { ctx.getSystemService(MediaSessionManager::class.java).getActiveSessions(ComponentName(ctx, NoteListener::class.java)) }.getOrDefault(emptyList())
    fun now(ctx: Context): NowPlaying? = sessions(ctx).let { l -> l.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: l.firstOrNull() }?.let(::describe)
    fun describe(c: MediaController): NowPlaying { val m = c.metadata; fun s(k: String) = m?.getString(k).orEmpty()
 return NowPlaying(c.packageName, s(MediaMetadata.METADATA_KEY_TITLE).ifEmpty { s(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) }, s(MediaMetadata.METADATA_KEY_ARTIST), s(MediaMetadata.METADATA_KEY_ALBUM), m?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0, c.playbackState?.position ?: 0, c.playbackState?.state == PlaybackState.STATE_PLAYING) }
    fun changes(ctx: Context): Flow<NowPlaying?> = callbackFlow {
        if (NoteListener.live == null) throw StepFailure("Flowrivo needs notification access to see what's playing", Need.NOTIFICATION_ACCESS)
        val msm = ctx.getSystemService(MediaSessionManager::class.java); val me = ComponentName(ctx, NoteListener::class.java); val h = android.os.Handler(Looper.getMainLooper())
        val held = HashMap<MediaController, MediaController.Callback>()
        fun hook(l: List<MediaController>) { held.forEach { (c, k) -> c.unregisterCallback(k) }; held.clear(); l.forEach { c -> val k = object : MediaController.Callback() { override fun onMetadataChanged(m: MediaMetadata?) { trySend(now(ctx)) } override fun onPlaybackStateChanged(s: PlaybackState?) { trySend(now(ctx)) } }; c.registerCallback(k, h); held[c] = k }; trySend(now(ctx)) }
        val lis = MediaSessionManager.OnActiveSessionsChangedListener { hook(it.orEmpty()) }
        msm.addOnActiveSessionsChangedListener(lis, me, h); hook(msm.getActiveSessions(me))
        awaitClose { msm.removeOnActiveSessionsChangedListener(lis); held.forEach { (c, k) -> c.unregisterCallback(k) } }
    }
}

object People {
    fun name(ctx: Context, number: String): String? {
        if (number.isBlank() || !ctx.has(Manifest.permission.READ_CONTACTS)) return null
        val uri = android.net.Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, android.net.Uri.encode(number))
        return runCatching { ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()
    }
    /** `C:ANY` is anyone in contacts, `C:FAV` a favourite, `CG:Family` somebody in that group. */
    private fun group(ctx: Context, f: String, number: String): Boolean {
        if (number.isBlank() || !ctx.has(Manifest.permission.READ_CONTACTS)) return false
        val uri = android.net.Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, android.net.Uri.encode(number)); val what = f.substringAfter(':').trim()
        return runCatching {
            val (id, star) = ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup._ID, ContactsContract.PhoneLookup.STARRED), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) to (it.getInt(1) == 1) else null } ?: return false
            if (f.startsWith("C:", true)) return if (what.equals("FAV", true)) star else what.equals("ANY", true) || name(ctx, number)?.let { com.riyadm.flowrivo.core.Matching.matches(what, it) } == true
            val groups = ctx.contentResolver.query(ContactsContract.Groups.CONTENT_URI, arrayOf("_id", "title"), null, null, null)?.use { q -> generateSequence { if (q.moveToNext()) q.getLong(0) to q.getString(1).orEmpty() else null }.toList() }.orEmpty().filter { com.riyadm.flowrivo.core.Matching.matches(what, it.second) }.map { it.first }
            groups.isNotEmpty() && ctx.contentResolver.query(ContactsContract.Data.CONTENT_URI, arrayOf("_id"), "contact_id=? AND mimetype=? AND data1 IN (${groups.joinToString()})", arrayOf("$id", ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE), null)?.use { it.count > 0 } == true
        }.getOrDefault(false)
    }
    /** Empty accepts anyone; otherwise a name or number pattern. */
    fun matches(ctx: Context, filter: String, number: String): Boolean {
        if (filter.isBlank()) return true
        val t = filter.trim(); if (t.startsWith("!") && t.length > 1) return !matches(ctx, t.drop(1), number)
        val bare = number.filter { it.isDigit() || it == '+' }
        // Commas and slashes both mean "or", except inside a regex.
        return (if (t.startsWith("~R")) listOf(t) else t.split(',', '/')).map { it.trim() }.filter { it.isNotEmpty() }.any { f -> if (f.startsWith("C:", true) || f.startsWith("CG:", true)) return@any group(ctx, f, number); com.riyadm.flowrivo.core.Matching.matches(f, number) || com.riyadm.flowrivo.core.Matching.matches(f, bare) || PhoneNumberUtils.compare(f, number) || name(ctx, number)?.let { com.riyadm.flowrivo.core.Matching.matches(f, it) } == true }
    }
}
