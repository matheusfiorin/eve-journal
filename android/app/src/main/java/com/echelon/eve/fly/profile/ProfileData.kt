package com.echelon.eve.fly.profile

import com.echelon.eve.AppContainer
import com.echelon.eve.core.api.EchelonJson
import com.echelon.eve.core.api.await
import com.echelon.eve.core.data.PilotTitle
import com.echelon.eve.core.data.pilotTitles
import com.echelon.eve.core.esi.EveNames
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.model.Skills
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.Request

@Serializable
data class CharacterPublicInfo(
    val name: String = "",
    val birthday: String? = null,
    @SerialName("bloodline_id") val bloodlineId: Int = 0,
    @SerialName("race_id") val raceId: Int = 0,
    @SerialName("corporation_id") val corporationId: Long = 0,
    @SerialName("alliance_id") val allianceId: Long? = null,
    val description: String? = null,
    val gender: String? = null,
    @SerialName("security_status") val securityStatus: Double? = null,
    val title: String? = null,
)

@Serializable
data class CharacterAttributes(
    val charisma: Int = 0,
    val intelligence: Int = 0,
    val memory: Int = 0,
    val perception: Int = 0,
    val willpower: Int = 0,
    @SerialName("bonus_remaps") val bonusRemaps: Int = 0,
    @SerialName("last_remap_date") val lastRemapDate: String? = null,
    @SerialName("accrued_remap_cooldown_date") val accruedRemapCooldownDate: String? = null,
)

@Serializable
data class CorpHistoryEntry(
    @SerialName("corporation_id") val corporationId: Long,
    @SerialName("record_id") val recordId: Long = 0,
    @SerialName("start_date") val startDate: String,
    @SerialName("is_deleted") val isDeleted: Boolean = false,
)

data class ProfileUi(
    val pilot: Pilot? = null,
    val info: CharacterPublicInfo? = null,
    val attributes: CharacterAttributes? = null,
    /** The website's title ("Veteran Industrialist"): rank from total SP, specialty from the strongest role. */
    val pilotTitle: PilotTitle = PilotTitle.None,
    val totalSp: Long? = null,
    val unallocatedSp: Long? = null,
    val corpHistory: List<CorpHistoryEntry> = emptyList(),
    val loading: Boolean = false,
    val note: String? = null,
)

val RACES = mapOf(1 to "Caldari", 2 to "Minmatar", 4 to "Amarr", 8 to "Gallente")

val BLOODLINES = mapOf(
    1 to "Deteis", 2 to "Civire", 3 to "Achura",
    4 to "Brutor", 5 to "Sebiestor", 6 to "Vherokior",
    7 to "Amarr", 8 to "Ni-Kunni", 9 to "Khanid",
    10 to "Intaki", 11 to "Gallente", 12 to "Jin-Mei",
    13 to "Drifter",
)

class ProfileLoader(private val c: AppContainer) {
    private companion object { const val TITLE_WAIT_MS = 1_500L }

    private val names get() = c.eveNames

    suspend fun load(pilot: Pilot): ProfileUi = coroutineScope {
        val state = c.pilots.state(pilot)
        val skills: Skills? = state.private?.skills ?: state.public?.skills
        // The first time, the title waits on the skill groups from ESI: fetch them beside the rest, not after, and off
        // the main thread (the planner engine's first start reads its script). The profile never waits on it long:
        // past TITLE_WAIT_MS it shows without the title, which comes on the next load, as while the groups are unknown.
        val title = async(Dispatchers.Default) { c.pilotTitles.of(skills) }

        val info = runCatching {
            names.get("characters/${pilot.id}/")?.let {
                EchelonJson.decodeFromJsonElement(CharacterPublicInfo.serializer(), it)
            }
        }.getOrNull()

        val attributes = state.private?.op("attributes")?.takeIf { it.permission != false }?.value?.let {
            runCatching { EchelonJson.decodeFromJsonElement(CharacterAttributes.serializer(), it) }.getOrNull()
        }

        val history = loadCorpHistory(pilot.id)

        val idsToResolve = history.map { it.corporationId } +
            listOfNotNull(info?.corporationId, info?.allianceId)
        if (idsToResolve.isNotEmpty()) names.resolve(idsToResolve.distinct())

        ProfileUi(
            pilot = pilot,
            info = info,
            attributes = attributes,
            pilotTitle = withTimeoutOrNull(TITLE_WAIT_MS) { title.await() } ?: PilotTitle.Loading.also { title.cancel() },
            totalSp = skills?.totalSp,
            unallocatedSp = skills?.unallocatedSp,
            corpHistory = history,
            note = if (info == null) "Could not load ${pilot.displayName}'s public info from EVE." else null,
        )
    }

    private suspend fun loadCorpHistory(characterId: Long): List<CorpHistoryEntry> = runCatching {
        val url = "${EveNames.ESI}characters/$characterId/corporationhistory/?compatibility_date=${EveNames.COMPAT}&user_agent=Echelon/1.0"
        val response = c.http.newCall(Request.Builder().url(url).build()).await()
        response.use { r ->
            if (!r.isSuccessful) return@runCatching emptyList()
            EchelonJson.decodeFromString(ListSerializer(CorpHistoryEntry.serializer()), r.body.string())
        }
    }.getOrDefault(emptyList())
}
