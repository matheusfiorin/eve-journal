package com.echelon.eve.fly.status

import com.echelon.eve.AppContainer
import com.echelon.eve.core.esi.eveNames
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

data class ServerStatusUi(
    val online: Boolean? = null,
    val playerCount: Int? = null,
    val serverVersion: String = "",
    val startTime: String = "",
    val loading: Boolean = false,
    val note: String? = null,
)

class ServerStatusLoader(private val c: AppContainer) {
    private val names get() = c.eveNames

    suspend fun load(): ServerStatusUi {
        val status = names.get("status/") ?: return ServerStatusUi(note = "Could not reach EVE server status.")

        val players = (status["players"] as? JsonPrimitive)?.intOrNull
        val version = (status["server_version"] as? JsonPrimitive)?.content ?: ""
        val startTime = (status["start_time"] as? JsonPrimitive)?.content ?: ""
        val vip = (status["vip"] as? JsonPrimitive)?.booleanOrNull ?: false

        return ServerStatusUi(
            online = players != null && !vip,
            playerCount = players,
            serverVersion = version,
            startTime = startTime,
        )
    }
}
