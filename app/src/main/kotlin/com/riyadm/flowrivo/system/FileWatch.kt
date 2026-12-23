package com.riyadm.flowrivo.system

import android.os.FileObserver
import java.io.File

/**
 * One watcher per folder, shared by everything that asks. Android gives an app a single watch on each folder: a second
 * [FileObserver] on the same one silently takes it over, and stopping either of them stops both.
 */
object FileWatch {
    private class Shared { val ears = LinkedHashMap<Any, Pair<Int, (Int, String?) -> Unit>>(); var mask = 0; var watcher: FileObserver? = null }
    private val all = HashMap<String, Shared>()

    /** Calls [ear] with each kind of event in [mask] and the name it's about, null for [at] itself, until closed. */
    @Synchronized fun listen(at: File, mask: Int, ear: (Int, String?) -> Unit): AutoCloseable {
        val path = at.canonicalPath; val me = Any(); val s = all.getOrPut(path) { Shared() }
        s.ears[me] = mask to ear; arm(path, s)
        return AutoCloseable { synchronized(this) { if (s.ears.remove(me) != null) arm(path, s) } }
    }
    private fun arm(path: String, s: Shared) {
        val want = s.ears.values.fold(0) { m, e -> m or e.first }
        if (want == s.mask && want != 0) return
        // The old one first: stopping it would take the new watch with it.
        s.watcher?.stopWatching(); s.watcher = null; s.mask = want
        if (want == 0) { all.remove(path, s); return }
        @Suppress("DEPRECATION") val w = object : FileObserver(path, want) { override fun onEvent(e: Int, name: String?) { val ears = synchronized(FileWatch) { if (s.watcher === this) s.ears.values.toList() else return }; ears.forEach { (m, ear) -> if (e and m != 0) ear(e and m, name) } } }
        s.watcher = w; w.startWatching()
    }
}
