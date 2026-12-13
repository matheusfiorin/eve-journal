package com.echelon.eve.fly.skillbrowser

import com.echelon.eve.AppContainer
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.model.Skill
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

data class SkillGroupSummary(
    val groupId: Int,
    val name: String,
    val typeIds: List<Long>,
    val trainedCount: Int,
    val totalCount: Int,
)

data class SkillUi(
    val skillId: Long,
    val name: String,
    val description: String,
    val trainedLevel: Int,
    val activeLevel: Int,
    val skillpoints: Long,
    val primaryAttribute: String,
    val secondaryAttribute: String,
    val rank: Int,
    val prerequisites: List<PrerequisiteUi>,
)

data class PrerequisiteUi(
    val skillId: Long,
    val name: String,
    val requiredLevel: Int,
    val currentLevel: Int,
    val met: Boolean,
)

data class SkillBrowserUi(
    val pilot: Pilot? = null,
    val groups: List<SkillGroupSummary> = emptyList(),
    val expandedSkills: Map<Int, List<SkillUi>> = emptyMap(),
    val totalSkills: Int = 0,
    val trainedSkills: Int = 0,
    val loading: Boolean = false,
    val loadingGroup: Int? = null,
    val note: String? = null,
)

private val ATTRIBUTE_NAMES = mapOf(
    164 to "Charisma",
    165 to "Intelligence",
    166 to "Memory",
    167 to "Perception",
    168 to "Willpower",
)

private val ROMAN = listOf("0", "I", "II", "III", "IV", "V")

fun romanLevel(level: Int): String = ROMAN.getOrElse(level) { "$level" }

class SkillBrowserLoader(private val c: AppContainer) {
    private val names get() = c.eveNames

    suspend fun loadGroups(pilot: Pilot): SkillBrowserUi {
        val state = c.pilots.state(pilot)
        val skills = state.private?.skills ?: state.public?.skills
        val trainedMap = skills?.skills?.associateBy { it.skillId } ?: emptyMap()

        val groupIds = loadSkillGroupIds() ?: return SkillBrowserUi(
            pilot = pilot,
            note = "Could not load skill categories from EVE.",
        )

        val groups = mutableListOf<SkillGroupSummary>()
        for (groupId in groupIds) {
            val summary = loadGroupSummary(groupId, trainedMap) ?: continue
            groups.add(summary)
        }
        groups.sortBy { it.name }

        return SkillBrowserUi(
            pilot = pilot,
            groups = groups,
            totalSkills = groups.sumOf { it.totalCount },
            trainedSkills = groups.sumOf { it.trainedCount },
        )
    }

    suspend fun loadGroupSkills(groupId: Int, typeIds: List<Long>, pilot: Pilot): List<SkillUi> {
        val state = c.pilots.state(pilot)
        val skills = state.private?.skills ?: state.public?.skills
        val trainedMap = skills?.skills?.associateBy { it.skillId } ?: emptyMap()

        val result = typeIds.mapNotNull { typeId ->
            loadSkillType(typeId, trainedMap)
        }.sortedBy { it.name }

        val prereqIds = result.flatMap { it.prerequisites.map { p -> p.skillId } }.distinct()
        if (prereqIds.isNotEmpty()) names.resolve(prereqIds)

        val resolvedNames = names.names.value
        return result.map { skill ->
            skill.copy(prerequisites = skill.prerequisites.map { p ->
                p.copy(name = resolvedNames[p.skillId] ?: p.name)
            })
        }
    }

    private suspend fun loadSkillGroupIds(): List<Int>? = runCatching {
        val category = names.get("universe/categories/16/") ?: return@runCatching null
        val groups = category["groups"] as? JsonArray ?: return@runCatching null
        groups.mapNotNull { (it as? JsonPrimitive)?.intOrNull }
    }.getOrNull()

    private suspend fun loadGroupSummary(groupId: Int, trained: Map<Long, Skill>): SkillGroupSummary? = runCatching {
        val group = names.get("universe/groups/$groupId/") ?: return@runCatching null
        val groupName = (group["name"] as? JsonPrimitive)?.content ?: "Group $groupId"
        val typeIds = (group["types"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.longOrNull } ?: return@runCatching null

        SkillGroupSummary(
            groupId = groupId,
            name = groupName,
            typeIds = typeIds,
            trainedCount = typeIds.count { trained.containsKey(it) },
            totalCount = typeIds.size,
        )
    }.getOrNull()

    private suspend fun loadSkillType(typeId: Long, trained: Map<Long, Skill>): SkillUi? = runCatching {
        val type = names.get("universe/types/$typeId/") ?: return@runCatching null
        val name = (type["name"] as? JsonPrimitive)?.content ?: return@runCatching null
        val published = (type["published"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: true
        if (!published) return@runCatching null
        val description = (type["description"] as? JsonPrimitive)?.content ?: ""

        val dogma = (type["dogma_attributes"] as? JsonArray) ?: JsonArray(emptyList())
        var primaryAttr = 0
        var secondaryAttr = 0
        var rank = 1
        val prereqSkillIds = arrayOfNulls<Long>(6)
        val prereqLevels = IntArray(6)

        for (attr in dogma) {
            val obj = attr as? JsonObject ?: continue
            val attrId = (obj["attribute_id"] as? JsonPrimitive)?.intOrNull ?: continue
            val value = (obj["value"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: continue
            when (attrId) {
                180 -> primaryAttr = value.toInt()
                181 -> secondaryAttr = value.toInt()
                275 -> rank = value.toInt()
                182 -> prereqSkillIds[0] = value.toLong()
                183 -> prereqSkillIds[1] = value.toLong()
                184 -> prereqSkillIds[2] = value.toLong()
                1285 -> prereqSkillIds[3] = value.toLong()
                1289 -> prereqSkillIds[4] = value.toLong()
                1290 -> prereqSkillIds[5] = value.toLong()
                277 -> prereqLevels[0] = value.toInt()
                278 -> prereqLevels[1] = value.toInt()
                279 -> prereqLevels[2] = value.toInt()
                1286 -> prereqLevels[3] = value.toInt()
                1287 -> prereqLevels[4] = value.toInt()
                1288 -> prereqLevels[5] = value.toInt()
            }
        }
        val prereqs = (0..5).mapNotNull { i ->
            val sid = prereqSkillIds[i] ?: return@mapNotNull null
            if (sid == 0L) return@mapNotNull null
            sid to prereqLevels[i]
        }

        val t = trained[typeId]

        val prerequisites = prereqs.map { (sid, level) ->
            val trainedSkill = trained[sid]
            PrerequisiteUi(
                skillId = sid,
                name = "Skill $sid",
                requiredLevel = level,
                currentLevel = trainedSkill?.trainedLevel ?: 0,
                met = (trainedSkill?.trainedLevel ?: 0) >= level,
            )
        }

        SkillUi(
            skillId = typeId,
            name = name,
            description = cleanDescription(description),
            trainedLevel = t?.trainedLevel ?: 0,
            activeLevel = t?.activeLevel ?: 0,
            skillpoints = t?.skillpoints ?: 0,
            primaryAttribute = ATTRIBUTE_NAMES[primaryAttr] ?: "Unknown",
            secondaryAttribute = ATTRIBUTE_NAMES[secondaryAttr] ?: "Unknown",
            rank = rank,
            prerequisites = prerequisites,
        )
    }.getOrNull()

    private fun cleanDescription(html: String): String {
        return html.replace(Regex("<[^>]+>"), "").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").trim()
    }
}
