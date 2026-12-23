package com.riyadm.flowrivo.actions

import android.app.NotificationManager
import android.media.*
import android.os.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.*
import com.riyadm.flowrivo.ui.IconArt
import com.riyadm.flowrivo.ui.widgets.many
import kotlinx.coroutines.*
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

internal val STREAMS = arrayOf("call" to "Call", "system" to "System", "ringer" to "Ringer", "media" to "Media", "alarm" to "Alarm", "notification" to "Notification")
internal fun stream(id: String) = when (id) { "call" -> AudioManager.STREAM_VOICE_CALL; "system" -> AudioManager.STREAM_SYSTEM; "ringer" -> AudioManager.STREAM_RING; "alarm" -> AudioManager.STREAM_ALARM; "notification" -> AudioManager.STREAM_NOTIFICATION; else -> AudioManager.STREAM_MUSIC }
internal fun attrs(id: String): AudioAttributes = AudioAttributes.Builder().setLegacyStreamType(stream(id)).build()

/** Text-to-speech, kept warm between uses. */
object Voices {
    private var tts: TextToSpeech? = null; private var engine = ""
    /** One listener for everybody: the engine keeps only the last one it was given, and two tasks may speak at once. */
    private val waiting = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val ends = object : UtteranceProgressListener() {
        override fun onStart(i: String?) {}
        override fun onDone(i: String?) { end(i, true) }
        @Deprecated("") override fun onError(i: String?) { end(i, false) }
        override fun onStop(i: String?, x: Boolean) { end(i, true) }
    }
    private fun end(i: String?, ok: Boolean) { i?.let { waiting.remove(it)?.complete(ok) } }
    fun expect(id: String) = CompletableDeferred<Boolean>().also { waiting[id] = it }
    /** Waits for [id] to be spoken. The engine is another app, and if it crashes nobody says so, but it stops being busy. */
    suspend fun finish(t: TextToSpeech, id: String, d: CompletableDeferred<Boolean>): Boolean? {
        var quiet = 0
        try { while (true) { withTimeoutOrNull(1000) { d.await() }?.let { return it }; quiet = if (runCatching { t.isSpeaking }.getOrDefault(false)) 0 else quiet + 1; if (quiet >= 8) { drop(t); return null } } } finally { waiting.remove(id) }
    }
    fun drop(t: TextToSpeech) { if (tts === t) tts = null; runCatching { t.shutdown() } }
    suspend fun get(c: android.content.Context, want: String): TextToSpeech {
        tts?.let { if (engine == want) return it }
        tts?.shutdown(); tts = null
        val ok = CompletableDeferred<Int>(); val t = TextToSpeech(c, { ok.complete(it) }, want.ifBlank { null })
        if (withTimeoutOrNull(10_000) { ok.await() } != TextToSpeech.SUCCESS) { t.shutdown(); throw StepFailure("The speech engine didn't start. Check Text-to-speech in Android settings") }
        t.setOnUtteranceProgressListener(ends); tts = t; engine = want; return t
    }
    fun stop() { tts?.stop() }
}

object AlertActions {
    private fun pattern(s: String) = s.split(',', ' ').mapNotNull { it.trim().toLongOrNull() }.toLongArray()
    internal fun StepScope.vibrator(): Vibrator = if (has(31)) sys<VibratorManager>().defaultVibrator else @Suppress("DEPRECATION") sys<Vibrator>()

    private suspend fun tone(freq: Double, ms: Int, amp: Double, stream: String) = withContext(Dispatchers.IO) {
        val rate = 44100; val n = rate * ms / 1000; val fade = min(n / 2, rate / 100)
        val pcm = ShortArray(n) { i -> (sin(2 * PI * freq * i / rate) * amp * 32000 * min(1.0, min(i, n - i) / fade.coerceAtLeast(1).toDouble())).toInt().toShort() }
        val t = AudioTrack.Builder().setAudioAttributes(attrs(stream)).setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setBufferSizeInBytes(n * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
        try { t.write(pcm, 0, n); t.play(); delay(ms + 60L) } finally { t.release() }
    }
    private val MORSE = mapOf('a' to ".-", 'b' to "-...", 'c' to "-.-.", 'd' to "-..", 'e' to ".", 'f' to "..-.", 'g' to "--.", 'h' to "....", 'i' to "..", 'j' to ".---", 'k' to "-.-", 'l' to ".-..", 'm' to "--", 'n' to "-.", 'o' to "---", 'p' to ".--.", 'q' to "--.-", 'r' to ".-.", 's' to "...", 't' to "-", 'u' to "..-", 'v' to "...-", 'w' to ".--", 'x' to "-..-", 'y' to "-.--", 'z' to "--..",
        '0' to "-----", '1' to ".----", '2' to "..---", '3' to "...--", '4' to "....-", '5' to ".....", '6' to "-....", '7' to "--...", '8' to "---..", '9' to "----.", '.' to ".-.-.-", ',' to "--..--", '?' to "..--..")

    private suspend fun StepScope.speak(text: String, file: File?) {
        hub.builtins.last["SPEECH"] = text
        // An engine that crashed since last time refuses everything, so a refusal gets one try with a fresh one.
        if (!say(text, file)) { delay(500); if (!say(text, file)) fail("The speech engine refused that text") }
    }
    /** False when the engine wouldn't take it. */
    private suspend fun StepScope.say(text: String, file: File?): Boolean {
        val v = str("voice"); val tts = Voices.get(ctx, v.substringBefore(':', ""))
        val n = v.substringAfter(':').trim()
        // The engine stays warm, so a step without a voice has to ask for the usual one or it gets whatever the step before it chose.
        if (n.isEmpty()) runCatching { tts.defaultVoice?.let { tts.voice = it } } else tts.voices?.firstOrNull { it.name == n }?.let { tts.voice = it } ?: run { if (tts.setLanguage(Locale.forLanguageTag(n.replace('_', '-'))) < TextToSpeech.LANG_AVAILABLE) fail("There's no voice for \"$n\" on this phone. Download it in Android's Text-to-speech settings") }
        tts.setPitch(int("pitch", 5) / 5f); tts.setSpeechRate(int("speed", 5) / 5f)
        val id = newId(); val done = Voices.expect(id)
        val b = Bundle()
        if (file == null) { tts.setAudioAttributes(attrs(choice("stream"))) }
        val focus = if (file == null && bool("focus")) AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs(choice("stream"))).build().also { sys<AudioManager>().requestAudioFocus(it) } else null
        val ok = if (file == null) tts.speak(text, TextToSpeech.QUEUE_ADD, b, id) else tts.synthesizeToFile(text, b, file, id)
        fun quiet() { focus?.let { sys<AudioManager>().abandonAudioFocusRequest(it) } }
        if (ok != TextToSpeech.SUCCESS) { quiet(); Voices.drop(tts); return false }
        if (bool("async")) { hub.scope.launch { try { Voices.finish(tts, id, done) } finally { quiet() } }; return true }
        try { when (Voices.finish(tts, id, done)) { true -> return true; false -> fail("The speech engine couldn't say that. Its voice may not be downloaded yet. Check Text-to-speech in Android settings"); null -> fail("The speech engine stopped before it finished") } } finally { quiet() }
    }

    private fun Fields.note() {
        text("title", "Title", required = true); long("text", "Text"); icon(); number("number", "Count", null, advanced = true)
    }
    /** Shared by the notifications that light up, buzz or play a sound. */
    private fun Fields.level() { choice("importance", "Importance", "min" to "Silent, collapsed", "low" to "Silent", "normal" to "Normal", "high" to "Pops up", "max" to "Urgent", default = "normal", advanced = true); switch("again", "Alert again on updates", advanced = true) }
    private fun StepScope.importance() = listOf("min", "low", "normal", "high", "max").indexOf(choice("importance")).coerceAtLeast(0) + 1
    private fun StepScope.show(extra: Notices.Note.() -> Notices.Note = { this }) {
        need(sys<NotificationManager>().areNotificationsEnabled(), Need.NOTIFICATIONS, "Flowrivo isn't allowed to show notifications")
        hub.notices.show(Notices.Note(req("title"), str("text"), str("icon"), number = intOpt("number") ?: 0).extra())
    }

    val all = actions(Category.ALERT) {
        action("alert.flash", "Flash", "A short message on top of everything", 548, keywords = "toast popup message", form = {
            long("text", "Text", required = true, legacy = 0); switch("long", "Show for longer", legacy = 1)
            text("title", "Title", legacy = 3, advanced = true); text("icon", "Icon", type = FieldType.ICON, legacy = 4, advanced = true); color("color", "Background", legacy = 6, advanced = true); color("ink", "Text colour", legacy = 10, advanced = true)
            task("task", "When tapped, run", false, legacy = 7, advanced = true); number("timeout", "Show for", null, unit = "ms", legacy = 8, advanced = true); switch("dismiss", "Tap to dismiss", true, legacy = 11, advanced = true); choice("position", "Position", "bottom" to "Bottom", "top" to "Top", "center" to "Middle", legacy = 13, advanced = true); switch("html", "Text is HTML", legacy = 14, advanced = true)
        }) { Flash.show(hub, Flash.Spec(str("text"), str("title"), str("icon"), str("color"), str("ink"), str("task"), intOpt("timeout") ?: if (bool("long")) 5000 else 2500, bool("dismiss"), choice("position"), bool("html"))) }
        action("alert.notify", "Notification", "Show, update or replace a notification", 523, needs = setOf(Need.NOTIFICATIONS), keywords = "notify status bar", form = {
            note(); switch("ongoing", "Can't be swiped away"); choice("importance", "Importance", "min" to "Silent, collapsed", "low" to "Silent", "normal" to "Normal", "high" to "Pops up", "max" to "Urgent", default = "normal"); switch("again", "Alert again on updates", advanced = true)
            text("id", "Update key", hint = "Same key replaces the old one", advanced = true); text("category", "Category", "General", advanced = true); text("group", "Group", advanced = true); text("image", "Picture", type = FieldType.IMAGE, advanced = true)
            task("tap", "When tapped, run", false); long("buttons", "Buttons", hint = "One per line: Label = Task name", advanced = true); text("vibrate", "Vibration pattern", advanced = true); text("sound", "Sound", type = FieldType.SOUND, advanced = true, hint = "Give it a category of its own"); color("led", "Light colour", advanced = true); number("rate", "Blink every", 500, unit = "ms", advanced = true); number("progress", "Progress bar", null, 0, 100, unit = "%", advanced = true); switch("live", "Live update", advanced = true); text("short", "Status bar text", advanced = true, showIf = "live" to setOf("true")); switch("reply", "Add a reply box", advanced = true)
            number("timeout", "Remove after", null, unit = "s", advanced = true)
        }) {
            show { copy(id = str("id"), ongoing = bool("ongoing"), importance = importance(), alertAgain = bool("again"), channel = str("category"), group = str("group"), image = str("image"), tapTask = str("tap"),
                buttons = str("buttons").lines().filter { '=' in it }.map { it.substringBeforeLast('=').trim() to it.substringAfterLast('=').trim() }, vibrate = pattern(str("vibrate")), sound = opt("sound"), led = IconArt.color(str("led")), ledMs = int("rate", 500), progress = intOpt("progress"), live = bool("live"), short = str("short"), reply = bool("reply"), timeoutMs = (intOpt("timeout") ?: 0) * 1000L) }
        }
        action("alert.notify_led", "Notification with light", "Blinks the notification light, on phones that have one", 525, needs = setOf(Need.NOTIFICATIONS), keywords = "led", form = { note(); color("led", "Light colour", "#00FF00"); number("rate", "Blink every", 500, unit = "ms"); level() }) { show { copy(importance = importance(), alertAgain = bool("again"), led = IconArt.color(str("led")), ledMs = int("rate", 500), channel = "Light") } }
        action("alert.notify_vibrate", "Notification with vibration", "Vibrates in your own rhythm", 536, needs = setOf(Need.NOTIFICATIONS), form = { note(); text("pattern", "Pattern", "0,200,100,200", hint = "wait,buzz,wait,buzz in ms"); level() }) { show { copy(importance = importance(), alertAgain = bool("again"), vibrate = pattern(str("pattern")), channel = "Vibration") } }
        action("alert.notify_sound", "Notification with sound", "Plays a sound you choose", 538, needs = setOf(Need.NOTIFICATIONS), form = { note(); text("sound", "Sound", type = FieldType.SOUND); level() }) { show { copy(importance = importance(), alertAgain = bool("again"), sound = str("sound"), channel = "Sound ${str("sound").hashCode()}") } }
        action("alert.cancel", "Remove notification", "Take down one of Flowrivo's notifications", 779, keywords = "cancel dismiss clear", form = { text("title", "Title or key", hint = "All if empty", legacy = 0); switch("warn", "Fail if it isn't there", legacy = 1, advanced = true) }) { if (hub.notices.cancel(str("title")) == 0 && bool("warn")) fail("There's no such notification") }
        action("alert.cancel_other", "Clear other app's notification", "Dismiss, snooze or press a button on it", needs = setOf(Need.NOTIFICATION_ACCESS), keywords = "dismiss snooze reply button", form = {
            app(required = false); text("title", "Title", hint = "*"); text("text", "Text"); text("key", "Notification key", hint = "%nkey", advanced = true); choice("do", "Do", "dismiss" to "Dismiss", "open" to "Open", "button" to "Press a button", "reply" to "Reply", "snooze" to "Snooze")
            text("button", "Button", showIf = "do" to setOf("button")); long("reply", "Reply", showIf = "do" to setOf("reply")); number("minutes", "Snooze for", 30, 1, unit = "min", showIf = "do" to setOf("snooze"))
        }) {
            val l = NoteListener.need(); val m = hub.signals.activeNotes.value.values.filter { n -> if (str("key").isNotBlank()) n.key == str("key") else Apps.matches(ctx, str("app"), n.pkg) && Matching.accepts(str("title"), n.title) && Matching.accepts(str("text"), n.text) }
            if (m.isEmpty()) fail("No notification matches"); val live = l.activeNotifications.orEmpty().associateBy { it.key }
            m.forEach { n -> val s = live[n.key] ?: return@forEach; when (choice("do")) {
                "open" -> s.notification.contentIntent?.send() ?: fail("That notification can't be opened"); "snooze" -> l.snoozeNotification(n.key, int("minutes", 30) * 60_000L)
                "button" -> (s.notification.actions.orEmpty().firstOrNull { Matching.accepts(str("button"), it.title?.toString()) } ?: fail("It has no button like \"${str("button")}\"")).actionIntent.send()
                "reply" -> { val a = s.notification.actions.orEmpty().firstOrNull { !it.remoteInputs.isNullOrEmpty() } ?: fail("You can't reply to that notification"); val i = android.content.Intent(); android.app.RemoteInput.addResultsToIntent(a.remoteInputs, i, Bundle().apply { a.remoteInputs.forEach { putCharSequence(it.resultKey, str("reply")) } }); a.actionIntent.send(ctx, 0, i) }
                else -> l.cancelNotification(n.key) } }
            log(many(m.size, "notification"))
        }
        action("alert.category", "Notification category info", "How one of Flowrivo's own categories is set up", 338, keywords = "channel notification settings", note = "Android doesn't let apps look at each other's categories", form = { text("category", "Category", "General", legacy = 1); out("cat_name", "Name"); out("cat_enabled", "true when allowed"); out("cat_importance", "Importance, 0 to 5"); out("cat_sound", "Sound"); out("cat_vibrates", "Vibrates"); out("cat_lights", "Blinks the light"); out("cat_dnd", "Gets through Do Not Disturb"); out("cat_all", "Every category", true) }) {
            val nm = sys<NotificationManager>(); val l = nm.notificationChannels; setList("cat_all", l.map { it.name.toString() }); val want = str("category"); if (want.isBlank()) return@action
            val c = l.firstOrNull { it.id == want } ?: l.firstOrNull { it.name.toString().equals(want, true) } ?: fail("Flowrivo has no notification category called \"$want\" yet. It's made the first time a notification uses it")
            set("cat_name", c.name); set("cat_enabled", nm.areNotificationsEnabled() && c.importance > 0); set("cat_importance", c.importance); set("cat_sound", c.sound); set("cat_vibrates", c.shouldVibrate()); set("cat_lights", c.shouldShowLights()); set("cat_dnd", c.canBypassDnd())
        }
        action("alert.throttle", "Quieten chatty app", "Hold back an app's repeat notifications", 365, needs = setOf(Need.NOTIFICATION_ACCESS), keywords = "throttle spam group", form = { app(); choice("do", "Do", "add" to "Quieten", "remove" to "Back to normal"); number("seconds", "Allow one every", 60, 1, unit = "s", showIf = "do" to setOf("add")) }) { NoteListener.need(); val p = Apps.resolve(ctx, req("app")); if (choice("do") == "add") Throttle.rules[p] = int("seconds") * 1000L else Throttle.rules.remove(p) }
        action("alert.say", "Say", "Read text aloud", 559, keywords = "speak tts voice", form = {
            long("text", "Text", required = true, legacy = 0); text("voice", "Voice", hint = "Default", legacy = 1, advanced = true); choice("stream", "Play as", *STREAMS, default = "media", legacy = 2, advanced = true); slider("pitch", "Pitch", 5, 1, 10, legacy = 3, advanced = true); slider("speed", "Speed", 5, 1, 10, legacy = 4, advanced = true)
            switch("focus", "Lower music while speaking", true, legacy = 5, advanced = true); switch("async", "Carry on while speaking", legacy = 7)
        }) { speak(req("text"), null) }
        action("alert.say_file", "Say to file", "Save spoken text as audio", 699, needs = setOf(Need.ALL_FILES), form = { long("text", "Text", required = true, legacy = 0); text("voice", "Voice", legacy = 1, advanced = true); file("file", "Save as", legacy = 2, hint = "Music/speech.wav"); slider("pitch", "Pitch", 5, 1, 10, legacy = 3, advanced = true); slider("speed", "Speed", 5, 1, 10, legacy = 4, advanced = true); switch("async", "Carry on while saving", legacy = 6, advanced = true) }) { val f = Files.resolve(req("file")); Files.check(ctx, f); f.parentFile?.mkdirs(); speak(req("text"), f) }
        action("alert.hush", "Stop speaking", "Silence anything Flowrivo is saying", 697, keywords = "shut up quiet") { Voices.stop(); AiActions.stopSpeech() }
        action("alert.beep", "Beep", "Play a tone", 171, keywords = "sound tone", form = { number("freq", "Pitch", 880, 20, 16000, unit = "Hz", legacy = 0); number("ms", "Length", 300, 1, 10000, unit = "ms", legacy = 1); slider("amp", "Loudness", 50, 1, 100, "%", legacy = 2); choice("stream", "Play as", *STREAMS, default = "media", legacy = 3, advanced = true) }) { tone(num("freq"), int("ms").coerceIn(1, 10_000), int("amp", 50) / 100.0, choice("stream")) }
        action("alert.morse", "Morse code", "Beep a message", 172, form = { text("text", "Text", required = true, legacy = 0); number("freq", "Pitch", 800, 20, 16000, unit = "Hz", legacy = 1); slider("speed", "Speed", 60, 1, 100, legacy = 2); slider("amp", "Loudness", 50, 1, 100, "%", legacy = 3); choice("stream", "Play as", *STREAMS, default = "media", legacy = 4, advanced = true) }) {
            val u = (220 - int("speed", 60) * 1.8).toInt().coerceAtLeast(30); req("text").lowercase().forEach { c -> if (c == ' ') delay(u * 7L) else MORSE[c]?.let { m -> m.forEach { d -> tone(num("freq"), if (d == '.') u else u * 3, int("amp", 50) / 100.0, choice("stream")); delay(u.toLong()) }; delay(u * 2L) } }
        }
        action("alert.vibrate", "Vibrate", "Buzz once", 61, keywords = "buzz haptic", form = { number("ms", "For", 200, 1, 10000, unit = "ms", legacy = 0); slider("strength", "Strength", 100, 1, 100, "%", advanced = true) }) { val v = vibrator(); if (!v.hasVibrator()) fail("This phone can't vibrate"); v.vibrate(VibrationEffect.createOneShot(int("ms").toLong().coerceIn(1, 10_000), (int("strength", 100) * 2.55).toInt().coerceIn(1, 255))) }
        action("alert.vibrate_pattern", "Vibrate pattern", "Buzz in a rhythm", 62, form = { text("pattern", "Pattern", "0,100,100,300", true, "wait,buzz,wait,buzz in ms", legacy = 0); text("strength", "Strengths", hint = "0,120,0,255", legacy = 1, advanced = true) }) { val p = pattern(req("pattern")); if (p.isEmpty()) fail("The pattern needs numbers"); if (!vibrator().hasVibrator()) fail("This phone can't vibrate"); val a = pattern(str("strength")); vibrator().vibrate(if (a.size == p.size) VibrationEffect.createWaveform(p, IntArray(a.size) { a[it].toInt().coerceIn(0, 255) }, -1) else VibrationEffect.createWaveform(p, -1)) }
        action("alert.vibrate_stop", "Stop vibrating", "Ends a long vibration") { vibrator().cancel() }
        action("alert.torch", "Torch", "The camera light", 511, keywords = "flashlight light", form = { toggle(); slider("level", "Brightness", 100, 1, 100, "%", legacy = 1, advanced = true) }) {
            val cm = sys<android.hardware.camera2.CameraManager>(); val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: fail("This phone has no camera light")
            val on = target { TorchState.isOn(cm, id) }; val max = if (has(33)) cm.getCameraCharacteristics(id).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1 else 1
            if (on && has(33) && max > 1 && str("level") != "100") cm.turnOnTorchWithStrengthLevel(id, (max * int("level", 100) / 100).coerceIn(1, max)) else cm.setTorchMode(id, on)
        }
    }
}

object TorchState {
    private var on = false; private var hooked = false
    suspend fun isOn(cm: android.hardware.camera2.CameraManager, id: String): Boolean { if (!hooked) { hooked = true; cm.registerTorchCallback(object : android.hardware.camera2.CameraManager.TorchCallback() { override fun onTorchModeChanged(c: String, e: Boolean) { if (c == id) on = e } }, Handler(Looper.getMainLooper())); delay(150) }; return on }
}
