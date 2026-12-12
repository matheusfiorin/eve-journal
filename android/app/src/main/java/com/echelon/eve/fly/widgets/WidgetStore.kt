package com.echelon.eve.fly.widgets

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * What the pilot widgets need to draw without the network, kept on disk (filesDir/widgets): the names of the skills,
 * ships and systems they showed, and each pilot's portrait as the image server sent it. The launcher starts a fresh
 * process for a widget update, and that process knows no names and holds no portrait until ESI and the image server
 * answer, which may be never in the receiver's few seconds; drawn from here, the widget keeps "Mechanics IV" and the
 * pilot's face instead of falling back to an id and the app's logo.
 */
class WidgetStore(private val dir: File) {
    @Volatile private var held: Map<Long, String>? = null

    /** Every name kept so far, by id. A missing or broken file reads as none. */
    fun names(): Map<Long, String> = held ?: synchronized(this) { held ?: read().also { held = it } }

    /** Keeps [found] (names never change in EVE); true when something new was written, so the caller redraws. */
    @Synchronized fun remember(found: Map<Long, String>): Boolean {
        val old = names()
        val new = found.filter { (id, name) -> name.isNotBlank() && old[id] != name }
        if (new.isEmpty()) return false
        // Newest last, so the oldest names go first once the file holds more than a widget could ever show.
        val next = (old - new.keys + new).entries.toList().takeLast(MAX_NAMES).associate { it.key to it.value }
        held = next
        write(NAMES, JsonObject(next.mapKeys { it.key.toString() }.mapValues { JsonPrimitive(it.value) }).toString().toByteArray())
        return true
    }

    /** The portrait last downloaded for [pilotId] (JPEG bytes as served), or null. */
    fun portrait(pilotId: Long): ByteArray? = runCatching { File(dir, portraitFile(pilotId)).takeIf { it.isFile }?.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() }

    fun savePortrait(pilotId: Long, bytes: ByteArray) { if (bytes.isNotEmpty()) write(portraitFile(pilotId), bytes) }

    private fun read(): Map<Long, String> = runCatching {
        val o = Json.parseToJsonElement(File(dir, NAMES).readText()).jsonObject
        o.entries.mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> v.jsonPrimitive.contentOrNull?.let { id to it } } }.toMap()
    }.getOrNull() ?: emptyMap()

    /**
     * Writes through a temporary file, so a process killed halfway leaves the old file whole. Synchronized: two updates
     * saving the same portrait at once (the launcher's and [PilotWidgets.watch]) would otherwise share the temporary file.
     */
    @Synchronized private fun write(name: String, bytes: ByteArray) {
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, "$name.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(File(dir, name))) { File(dir, name).writeBytes(bytes); tmp.delete() }
        }
    }

    private fun portraitFile(pilotId: Long) = "portrait-$pilotId.jpg"

    companion object {
        private const val NAMES = "names.json"
        const val MAX_NAMES = 200
    }
}
