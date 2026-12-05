package com.echelon.eve.fly.clones

import com.echelon.eve.AppContainer
import com.echelon.eve.core.api.EchelonJson
import com.echelon.eve.core.esi.EveNames
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.model.Pilot
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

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
    val jumpCooldownReady: Boolean = true,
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
        resolveLocations(locationIds.distinct(), pilot.id)

        val allImplantIds = (activeImplants + clones.jumpClones.flatMap { it.implants }).distinct()
        if (allImplantIds.isNotEmpty()) names.resolve(allImplantIds.map { it.toLong() })

        val resolvedNames = names.names.value

        val homeName = clones.homeLocation?.let { home ->
            resolvedNames[home.locationId] ?: resolveLocationType(home.locationId, home.locationType, pilot.id)
        }

        val jumpClonesUi = clones.jumpClones.map { jc ->
            JumpCloneUi(
                id = jc.jumpCloneId,
                name = jc.name?.takeIf { it.isNotBlank() } ?: "Unnamed clone",
                locationName = resolvedNames[jc.locationId]
                    ?: resolveLocationType(jc.locationId, jc.locationType, pilot.id),
                implants = jc.implants,
            )
        }

        val cooldownReady = clones.lastCloneJumpDate?.let { date ->
            runCatching {
                val jumpTime = java.time.Instant.parse(date).toEpochMilli()
                val cooldownMs = 24 * 60 * 60 * 1000L
                System.currentTimeMillis() - jumpTime >= cooldownMs
            }.getOrDefault(true)
        } ?: true

        val activeImplantsUi = activeImplants.map { typeId ->
            ImplantUi(typeId, resolvedNames[typeId.toLong()] ?: "Implant #$typeId")
        }

        return ClonesUi(
            pilot = pilot,
            homeLocationName = homeName,
            jumpClones = jumpClonesUi,
            activeImplants = activeImplantsUi,
            lastCloneJumpDate = clones.lastCloneJumpDate,
            jumpCooldownReady = cooldownReady,
        )
    }

    private suspend fun resolveLocations(ids: List<Long>, characterId: Long) {
        val stationIds = ids.filter { it < 1_000_000_000_000L }
        if (stationIds.isNotEmpty()) names.resolve(stationIds)

        val structureIds = ids.filter { it >= 1_000_000_000_000L }
        for (id in structureIds) {
            if (names.names.value.containsKey(id)) continue
            runCatching {
                val info = names.get("universe/stations/$id/")
                info?.get("name")?.let { nameEl ->
                    val n = nameEl.toString().trim('"')
                    if (n.isNotBlank()) names.resolve(listOf(id))
                }
            }
        }
    }

    private fun resolveLocationType(locationId: Long, type: String, characterId: Long): String {
        return when (type) {
            "station" -> "Station $locationId"
            "structure" -> "Structure $locationId"
            else -> "Location $locationId"
        }
    }
}
