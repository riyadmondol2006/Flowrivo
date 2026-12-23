package com.riyadm.flowrivo.ui.widgets

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.riyadm.flowrivo.core.FlowrivoJson
import kotlinx.serialization.serializer

/** What someone is in the middle of. It survives turning the phone, a change of theme and Android closing the app behind their back. */
@Composable fun <T : Any> kept(vararg keys: Any?, first: () -> T): MutableState<T> = rememberSaveable(*keys) { mutableStateOf(first()) }
@Composable fun <T : Any> keptOrNull(vararg keys: Any?, first: () -> T? = { null }): MutableState<T?> = rememberSaveable(*keys) { mutableStateOf(first()) }

/** The same for our own types, which are written down as JSON. */
@Composable inline fun <reified T> keptJson(vararg keys: Any?, crossinline first: () -> T): MutableState<T> = rememberSaveable(*keys, stateSaver = jsonSaver<T>()) { mutableStateOf(first()) }
inline fun <reified T> jsonSaver(): Saver<T, String> { val s = FlowrivoJson.serializersModule.serializer<T>(); return Saver({ FlowrivoJson.encodeToString(s, it) }, { runCatching { FlowrivoJson.decodeFromString(s, it) }.getOrNull() }) }

@Composable fun keptList(first: () -> List<String> = { emptyList() }): SnapshotStateList<String> = rememberSaveable(saver = listSaver({ it.toList() }, { it.toMutableStateList() })) { first().toMutableStateList() }

/** Secrets being typed. They last through a turn of the phone but are never written anywhere, unlike saved state. */
object Typing { private val now = HashMap<String, String>(); operator fun get(k: String) = now[k].orEmpty()
    operator fun set(k: String, v: String) { if (v.isEmpty()) now.remove(k) else now[k] = v } }
