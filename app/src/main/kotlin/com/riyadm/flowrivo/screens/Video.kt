package com.riyadm.flowrivo.screens

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.*
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import com.riyadm.flowrivo.system.Files
import kotlinx.coroutines.delay

/**
 * One video being played into a texture, which is drawn with the rest of the page. A SurfaceView would cut a hole in the
 * window instead: inside a see-through window that shows whatever is behind it, and it ignores rounded corners and opacity.
 */
private class Film(private val ctx: Context, private val url: String, private val loop: Boolean, private val from: Int, private var wants: Boolean, private val ended: () -> Unit) : TextureView.SurfaceTextureListener {
    var ready by mutableStateOf(false); private set
    var playing by mutableStateOf(false); private set
    var length by mutableIntStateOf(0); private set
    var ratio by mutableFloatStateOf(16 / 9f); private set
    var problem by mutableStateOf(false); private set
    private var mp: MediaPlayer? = null; private var surface: Surface? = null; private var away = false
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(sound).setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) pause() }.build()

    fun open() {
        if (url.isBlank()) return
        val p = MediaPlayer(); mp = p
        p.setAudioAttributes(sound); surface?.let(p::setSurface)
        p.setOnVideoSizeChangedListener { _, w, h -> if (w > 0 && h > 0) ratio = w / h.toFloat() }
        p.setOnPreparedListener { ready = true; length = it.duration.coerceAtLeast(0); if (from > 0) it.seekTo(from); if (wants && !away) play() }
        p.setOnCompletionListener { if (loop) { it.seekTo(0); it.start() } else { playing = false; wants = false; audio.abandonAudioFocusRequest(focus) }; ended() }
        p.setOnErrorListener { _, _, _ -> problem = true; playing = false; ready = false; true }
        runCatching { p.setDataSource(ctx, if (":" in url) Uri.parse(url) else Uri.fromFile(Files.resolve(url))); p.prepareAsync() }.onFailure { problem = true }
    }
    val at: Int get() = if (ready) runCatching { mp?.currentPosition }.getOrNull() ?: 0 else from
    fun play() { wants = true; if (!ready) return; audio.requestAudioFocus(focus); runCatching { mp?.start() }.onSuccess { playing = true } }
    fun pause() { wants = false; if (!ready) return; runCatching { mp?.pause() }; playing = false; audio.abandonAudioFocusRequest(focus) }
    fun seek(ms: Int) { if (ready) runCatching { mp?.seekTo(ms.toLong().coerceIn(0, length.toLong().coerceAtLeast(0)), MediaPlayer.SEEK_CLOSEST) } }
    /** Nobody is watching a page that is out of sight. It carries on where it was when the page comes back. */
    fun hide() { if (playing) { pause(); wants = true }; away = true }
    fun show() { away = false; if (wants) play() }
    fun end() { runCatching { mp?.release() }; mp = null; surface?.release(); surface = null; ready = false; playing = false; audio.abandonAudioFocusRequest(focus) }

    override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { surface = Surface(s); runCatching { mp?.setSurface(surface) } }
    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { runCatching { mp?.setSurface(null) }; surface?.release(); surface = null; return true }
    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) {}
    override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
}
private fun time(ms: Int): String { val s = ms / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

/** [orders] are the commands tasks have sent, oldest first; [take] hands over the ones that are still waiting. */
@Composable internal fun VideoElement(m: Modifier, url: String, auto: Boolean, loop: Boolean, label: String, orders: List<String>, take: () -> List<String>, ended: () -> Unit) {
    val c = LocalContext.current.applicationContext; var at by rememberSaveable(url) { mutableIntStateOf(0) }; var going by rememberSaveable(url) { mutableStateOf(auto) }; val over by rememberUpdatedState(ended)
    val f = remember(url, loop) { Film(c, url, loop, at, going) { over() } }; var bar by remember { mutableStateOf(true) }
    DisposableEffect(f) { f.open(); onDispose { f.end() } }
    LifecycleStartEffect(f) { f.show(); onStopOrDispose { f.hide() } }
    LaunchedEffect(f, orders.size) { take().forEach { o -> val q = o.split('|'); when (q[0]) { "play" -> f.play(); "pause" -> f.pause(); "stop" -> { f.pause(); f.seek(0); at = 0 }; "seek" -> ((q.getOrNull(1)?.toFloatOrNull() ?: 0f) * 1000).toInt().let { f.seek(it); at = it }; else -> if (f.playing) f.pause() else f.play() }; going = f.playing } }
    LaunchedEffect(f, f.playing) { while (f.playing) { at = f.at; delay(250) } }
    LaunchedEffect(f.playing, bar) { if (f.playing && bar) { delay(3000); bar = false } }
    val touch = remember { MutableInteractionSource() }
    Box(m.background(Color.Black).clipToBounds().clickable(touch, null, onClickLabel = if (bar) "Hide controls" else "Show controls") { bar = !bar || !f.playing }.semantics { contentDescription = label.ifEmpty { "Video" } }, Alignment.Center) {
        AndroidView({ TextureView(it).apply { surfaceTextureListener = f } }, Modifier.aspectRatio(f.ratio), update = { it.surfaceTextureListener = f })
        when {
            f.problem -> Text("This video couldn't be played. Check its address and your connection.", Modifier.padding(16.dp), Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            url.isBlank() -> Text("Choose a video", Modifier.padding(16.dp), Color.White)
            !f.ready -> CircularProgressIndicator(Modifier.size(32.dp), Color.White)
        }
        AnimatedVisibility(f.ready && (bar || !f.playing), Modifier.align(Alignment.BottomCenter), fadeIn(), fadeOut()) { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, LocalContentColor provides Color.White) {
            Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .6f)).padding(end = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                IconButton({ if (f.playing) f.pause() else { if (f.length > 0 && at >= f.length - 300) { f.seek(0); at = 0 }; f.play() }; going = f.playing }) { Icon(if (f.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (f.playing) "Pause" else "Play") }
                if (f.length > 0) { Slider(at.toFloat().coerceIn(0f, f.length.toFloat()), { at = it.toInt(); f.seek(at) }, Modifier.weight(1f).semantics { contentDescription = "Position" }, valueRange = 0f..f.length.toFloat(), colors = SliderDefaults.colors(Color.White, Color.White, inactiveTrackColor = Color.White.copy(alpha = .4f))); Text("${time(at)} / ${time(f.length)}", style = MaterialTheme.typography.labelMedium) }
            }
        } }
    }
}
