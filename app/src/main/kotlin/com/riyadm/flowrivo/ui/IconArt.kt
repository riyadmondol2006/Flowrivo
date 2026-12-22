package com.riyadm.flowrivo.ui

import android.content.Context
import android.graphics.*
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import com.riyadm.flowrivo.system.Files

/** One icon family for the app, notifications, tiles and widgets. */
object IconArt {
    val all: Map<String, ImageVector> = with(Icons.Rounded) { linkedMapOf(
        "bolt" to Bolt, "home" to Home, "work" to Work, "school" to School, "car" to DirectionsCar, "bike" to DirectionsBike, "walk" to DirectionsWalk, "run" to DirectionsRun, "train" to Train, "flight" to Flight, "bed" to Bed, "coffee" to LocalCafe, "food" to Restaurant, "shop" to ShoppingCart, "gym" to FitnessCenter, "pets" to Pets, "child" to ChildCare,
        "sun" to WbSunny, "moon" to Bedtime, "cloud" to Cloud, "rain" to WaterDrop, "clock" to Schedule, "alarm" to Alarm, "timer" to Timer, "calendar" to CalendarToday, "repeat" to Repeat, "place" to Place, "map" to Map, "explore" to Explore, "wifi" to Wifi, "bluetooth" to Bluetooth, "mobile" to SignalCellularAlt, "hotspot" to WifiTethering, "nfc" to Nfc, "vpn" to VpnKey, "language" to Language, "link" to Link, "download" to Download, "upload" to Upload,
        "battery" to BatteryFull, "charge" to BatteryChargingFull, "saver" to BatterySaver, "power" to PowerSettingsNew, "plug" to Power, "bell" to Notifications, "bell_off" to NotificationsOff, "volume" to VolumeUp, "mute" to VolumeOff, "vibrate" to Vibration, "dnd" to DoNotDisturbOn, "mic" to Mic, "music" to MusicNote, "play" to PlayArrow, "pause" to Pause, "stop" to Stop, "next" to SkipNext, "headphones" to Headphones, "speaker" to Speaker, "radio" to Radio, "movie" to Movie, "camera" to PhotoCamera, "image" to Image, "video" to Videocam, "torch" to FlashlightOn, "game" to SportsEsports,
        "phone" to Phone, "call_missed" to PhoneMissed, "sms" to Sms, "mail" to Mail, "chat" to Chat, "send" to Send, "person" to Person, "group" to Group, "contact" to Contacts, "screen" to Smartphone, "brightness" to BrightnessMedium, "dark" to DarkMode, "rotate" to ScreenRotation, "lock" to Lock, "unlock" to LockOpen, "fingerprint" to Fingerprint, "key" to Key, "shield" to Shield, "touch" to TouchApp, "keyboard" to Keyboard, "screenshot" to Screenshot, "wallpaper" to Wallpaper, "palette" to Palette, "widgets" to Widgets, "dashboard" to Dashboard, "apps" to Apps, "app" to Android,
        "file" to Description, "folder" to Folder, "save" to Save, "delete" to Delete, "copy" to ContentCopy, "paste" to ContentPaste, "share" to Share, "print" to Print, "storage" to Storage, "code" to Code, "terminal" to Terminal, "data" to DataObject, "calc" to Calculate, "text" to TextFields, "list" to FormatListBulleted, "filter" to FilterAlt, "sort" to Sort, "shuffle" to Shuffle, "branch" to CallSplit, "loop" to Loop, "flag" to Flag, "star" to Star, "heart" to Favorite, "check" to Check, "close" to Close, "add" to Add, "remove" to Remove, "edit" to Edit, "search" to Search, "settings" to Settings, "tune" to Tune, "info" to Info, "warning" to Warning, "help" to Help, "ai" to AutoAwesome, "robot" to SmartToy, "extension" to Extension, "bug" to BugReport, "sensor" to Sensors, "light" to Lightbulb, "tv" to Tv, "computer" to Computer, "watch" to Watch, "health" to MonitorHeart, "steps" to DirectionsWalk, "temperature" to Thermostat, "door" to MeetingRoom, "gift" to CardGiftcard, "money" to Payments, "card" to CreditCard, "qr" to QrCode, "scan" to QrCodeScanner, "wait" to HourglassEmpty, "swap" to SwapHoriz, "back" to ArrowBack, "visibility" to Visibility, "translate" to Translate, "cast" to Cast, "usb" to Usb, "dock" to Dock, "memory" to Memory, "speed" to Speed, "history" to History, "flow" to AltRoute)
    }
    fun vector(name: String?): ImageVector = all[name] ?: Icons.Rounded.Bolt

    fun color(s: String?): Int? { val t = s?.trim().orEmpty(); if (t.isEmpty()) return null; return runCatching { if (t.startsWith("#") || t[0].isLetter()) when (t.length) { 4 -> Color.parseColor("#" + t.drop(1).map { "$it$it" }.joinToString("")); else -> Color.parseColor(t) } else null }.getOrNull() }
    fun isLight(c: Int) = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000 > 150

    private fun draw(v: ImageVector, c: Canvas, size: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }; c.save(); c.scale(size / v.viewportWidth, size / v.viewportHeight)
        fun node(g: VectorGroup) { g.forEach { n -> when (n) { is VectorPath -> c.drawPath(PathParser().addPathNodes(n.pathData).toPath().asAndroidPath(), p); is VectorGroup -> node(n) } } }
        node(v.root); c.restore()
    }
    fun glyph(name: String, px: Int, color: Int): Bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { draw(vector(name), Canvas(it), px.toFloat(), color) }
    /** An icon on a coloured rounded square, for shortcuts. */
    fun tile(c: Context, name: String, px: Int): Bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { b -> val k = Canvas(b); k.drawRoundRect(0f, 0f, px.toFloat(), px.toFloat(), px * .24f, px * .24f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00695C.toInt() }); val g = (all[name]?.let { glyph(name, px / 2, Color.WHITE) }) ?: runCatching { picture(c, name, px / 2) }.getOrNull() ?: glyph("bolt", px / 2, Color.WHITE); k.drawBitmap(g, (px - g.width) / 2f, (px - g.height) / 2f, null) }
    fun icon(c: Context, name: String): Icon = Icon.createWithBitmap(if (name in all || name.isBlank()) glyph(name, 96, Color.WHITE) else runCatching { picture(c, name, 96) }.getOrNull() ?: glyph("bolt", 96, Color.WHITE))
    /** Only built-in names and app icons; null when [ref] is a file or address. */
    fun bitmap(c: Context, ref: String, px: Int): Bitmap? = when { ref in all -> glyph(ref, px, 0xFF00796B.toInt()); ref.startsWith("app:") -> c.packageManager.getApplicationIcon(ref.drop(4)).let { d -> Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { d.setBounds(0, 0, px, px); d.draw(Canvas(it)) } }; else -> null }
    fun picture(c: Context, ref: String, px: Int, tint: Int = 0xFF00796B.toInt()): Bitmap? {
        if (ref in all) return glyph(ref, px, tint); bitmap(c, ref, px)?.let { return it }
        val open = { if (ref.startsWith("content:")) c.contentResolver.openInputStream(Uri.parse(ref)) else Files.resolve(ref).inputStream() }; val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; open()?.use { BitmapFactory.decodeStream(it, null, o) }; o.inJustDecodeBounds = false; o.inSampleSize = 1; while (maxOf(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= px) o.inSampleSize *= 2; return open()?.use { BitmapFactory.decodeStream(it, null, o) }
    }
}
