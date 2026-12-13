package com.echelon.eve.nav.search

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * The search's recent picks, by [SearchItem.id], newest first, at most [Search.RECENTS]. Only ids are kept: an id
 * that is no longer in the index (a hidden screen, another pilot) is skipped by [Search.rank], not deleted here.
 */
interface RecentsStore {
    val recents: Flow<List<String>>
    /** Puts [id] first, without repeats (see [Search.remember]). */
    suspend fun remember(id: String)
    suspend fun clear()
}

/** For tests and previews. */
class MemoryRecentsStore(initial: List<String> = emptyList()) : RecentsStore {
    private val ids = MutableStateFlow(initial.distinct().take(Search.RECENTS))
    override val recents: Flow<List<String>> = ids
    override suspend fun remember(id: String) { if (RecentsText.keeps(id)) ids.update { Search.remember(it, id) } }
    override suspend fun clear() { ids.value = emptyList() }
}

/** How the list is stored as one string: ids joined by new lines (no id holds one). Shared so the codec is tested off-device. */
internal object RecentsText {
    /** An id the list can hold: not blank, and no new line, which would split it in two on the way back. */
    fun keeps(id: String): Boolean = id.isNotBlank() && '\n' !in id
    fun encode(ids: List<String>): String = ids.joinToString("\n")
    /** Tolerates anything an older or damaged value holds: blanks and repeats go, and the list is cut to [Search.RECENTS]. */
    fun decode(text: String?): List<String> = text.orEmpty().split('\n').filter { it.isNotBlank() }.distinct().take(Search.RECENTS)
}
