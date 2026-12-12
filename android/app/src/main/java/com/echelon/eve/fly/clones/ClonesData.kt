package com.echelon.eve.fly.clones

import com.echelon.eve.AppContainer
import com.echelon.eve.core.api.EchelonJson
import com.echelon.eve.core.esi.EveNames
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.model.Skills
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import java.time.Instant

@Serializable
data class ClonesInfo(
    @SerialName("home_location") val homeLocation: HomeLocation? = null,
    @SerialName("jump_clones") val jumpClones: List<JumpClone> = emptyList(),
    @SerialName("last_clone_jump_date") val lastCloneJumpDate: String? = null,
    @SerialName("last_station_change_date") val lastStationChangeDate: String? = null,
)

@Serializable
data class HomeLocation(
    @SerialName("location_id") val locationId: Long = 0,
    @SerialName("location_type") val locationType: String = "",
)

@Serializable
data class JumpClone(
    @SerialName("jump_clone_id") val jumpCloneId: Long = 0,
    @SerialName("location_id") val locationId: Long = 0,
    @SerialName("location_type") val locationType: String = "",
    val implants: List<Int> = emptyList(),
    val name: String? = null,
)

/** Infomorph Synchronizing: each level takes an hour off the 24-hour jump clone cooldown. */
const val INFOMORPH_SYNCHRONIZING = 33399L
private const val HOUR = 60 * 60 * 1000L

/** The active level of skill [id], 0 when untrained or unknown (the web's levelOf in model.js). */
internal fun Skills?.levelOf(id: Long): Int = this?.skills?.firstOrNull { it.skillId == id }?.activeLevel ?: 0

/**
 * When the pilot may jump clones again (epoch ms): the last jump plus 24 hours less one per level of Infomorph
 * Synchronizing, as the web's nextJump (ui/screens/pilot.js). Null when there is no last jump or it cannot be read.
 */
fun cloneJumpReadyAt(lastJump: String?, synchronizing: Int): Long? {
    val at = lastJump?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return null
    return at + (24 - synchronizing.coerceIn(0, 5)) * HOUR
}

/** The cooldown line: "Ready" once [readyAt] has passed (or is unknown), else "3h 12m remaining", minutes rounded up. */
fun cloneCooldownText(readyAt: Long?, now: Long): String {
    val left = (readyAt ?: return "Ready") - now
    if (left <= 0) return "Ready"
    val minutes = (left + 59_999) / 60_000
    return if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m remaining" else "${minutes}m remaining"
}

data class ImplantUi(
    val typeId: Int,
    val name: String,
)

data class ClonesUi(
    val pilot: Pilot? = null,
    val homeLocationName: String? = null,
    val jumpClones: List<JumpCloneUi> = emptyList(),
    val activeImplants: List<ImplantUi> = emptyList(),
    val lastCloneJumpDate: String? = null,
    /** When the next clone jump is possible (epoch ms); the screen counts down to it. Null: no jump on record. */
    val jumpReadyAt: Long? = null,
    val loading: Boolean = false,
    val note: String? = null,
)

data class JumpCloneUi(
    val id: Long,
    val name: String,
    val locationName: String,
    val implants: List<Int>,
)

class ClonesLoader(private val c: AppContainer) {
    private val names get() = c.eveNames

    suspend fun load(pilot: Pilot): ClonesUi {
        val state = c.pilots.state(pilot)

        val clonesOp = state.private?.op("clones")?.takeIf { it.permission != false }
        val implantsOp = state.private?.op("implants")?.takeIf { it.permission != false }

        val clones = clonesOp?.value?.let {
            runCatching { EchelonJson.decodeFromJsonElement(ClonesInfo.serializer(), it) }.getOrNull()
        }

        val activeImplants = implantsOp?.value?.let {
            runCatching { EchelonJson.decodeFromJsonElement(ListSerializer(Int.serializer()), it) }.getOrNull()
        } ?: emptyList()

        if (clones == null) {
            val why = when {
                state.private == null -> "Not synced yet."
                clonesOp == null -> "Clone data has not been fetched yet."
                clonesOp.permission == false -> "${pilot.displayName} has not allowed Echelon to read clones. Reconnect in Settings to grant it."
                else -> "Could not read clone data."
            }
            return ClonesUi(pilot = pilot, note = why)
        }

        val locationIds = listOfNotNull(clones.homeLocation?.locationId) +
            clones.jumpClones.map { it.locationId }
        resolveLocations(locationIds.distinct())

        val allImplantIds = (activeImplants + clones.jumpClones.flatMap { it.implants }).distinct()
        if (allImplantIds.isNotEmpty()) names.resolve(allImplantIds.map { it.toLong() })

        val resolvedNames = names.names.value

        val homeName = clones.homeLocation?.let { home ->
            resolvedNames[home.locationId] ?: resolveLocationType(home.locationId, home.locationType)
        }

        val jumpClonesUi = clones.jumpClones.map { jc ->
            JumpCloneUi(
                id = jc.jumpCloneId,
                name = jc.name?.takeIf { it.isNotBlank() } ?: "Unnamed clone",
                locationName = resolvedNames[jc.locationId]
                    ?: resolveLocationType(jc.locationId, jc.locationType),
                implants = jc.implants,
            )
        }

        val synchronizing = (state.private?.skills ?: state.public?.skills).levelOf(INFOMORPH_SYNCHRONIZING)
        val readyAt = cloneJumpReadyAt(clones.lastCloneJumpDate, synchronizing)

        val activeImplantsUi = activeImplants.map { typeId ->
            ImplantUi(typeId, resolvedNames[typeId.toLong()] ?: "Implant #$typeId")
        }

        return ClonesUi(
            pilot = pilot,
            homeLocationName = homeName,
            jumpClones = jumpClonesUi,
            activeImplants = activeImplantsUi,
            lastCloneJumpDate = clones.lastCloneJumpDate,
            jumpReadyAt = readyAt,
        )
    }

    private suspend fun resolveLocations(ids: List<Long>) {
        if (ids.isNotEmpty()) names.resolve(ids)
    }

    private fun resolveLocationType(locationId: Long, type: String): String {
        return when (type) {
            "station" -> "Station $locationId"
            "structure" -> "Structure $locationId"
            else -> "Location $locationId"
        }
    }
}
