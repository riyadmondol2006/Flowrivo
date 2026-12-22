package com.riyadm.flowrivo

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import java.io.File

/** Just enough of Android for the storage classes to run on the JVM. */
class FakeContext(private val dir: File) : ContextWrapper(null) {
    val prefs = HashMap<String, FakePrefs>()
    override fun getFilesDir() = File(dir, "files").apply { mkdirs() }
    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs.getOrPut(name) { FakePrefs() }
    override fun getApplicationContext(): Context = this
}

/** Throws ClassCastException on the wrong type, exactly like the real one. */
class FakePrefs(val m: HashMap<String, Any?> = HashMap()) : SharedPreferences {
    override fun getAll(): MutableMap<String, *> = HashMap(m)
    override fun getString(k: String, d: String?) = if (k in m) m[k] as String? else d
    @Suppress("UNCHECKED_CAST") override fun getStringSet(k: String, d: MutableSet<String>?) = if (k in m) m[k] as MutableSet<String>? else d
    override fun getInt(k: String, d: Int) = if (k in m) m[k] as Int else d
    override fun getLong(k: String, d: Long) = if (k in m) m[k] as Long else d
    override fun getFloat(k: String, d: Float) = if (k in m) m[k] as Float else d
    override fun getBoolean(k: String, d: Boolean) = if (k in m) m[k] as Boolean else d
    override fun contains(k: String) = k in m
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val todo = ArrayList<() -> Unit>()
        private fun put(k: String, v: Any?): SharedPreferences.Editor { todo += { if (v == null) m.remove(k) else m[k] = v }; return this }
        override fun putString(k: String, v: String?) = put(k, v)
        override fun putStringSet(k: String, v: MutableSet<String>?) = put(k, v)
        override fun putInt(k: String, v: Int) = put(k, v)
        override fun putLong(k: String, v: Long) = put(k, v)
        override fun putFloat(k: String, v: Float) = put(k, v)
        override fun putBoolean(k: String, v: Boolean) = put(k, v)
        override fun remove(k: String) = put(k, null)
        override fun clear(): SharedPreferences.Editor { todo.add(0) { m.clear() }; return this }
        override fun commit(): Boolean { todo.forEach { it() }; todo.clear(); return true }
        override fun apply() { commit() }
    }
}
