package com.echelon.eve.fly.logbook

import com.echelon.eve.AppContainer
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.killmails.KillmailRef

/**
 * A loss of a pilot connected on this phone, with the names the list and "Add to journal" show. Owner: editor (losses
 * and Add to journal). The list reads [LogbookLosses.load]; the editor reads [LogbookLosses.find].
 */
data class LossItem(val ref: KillmailRef, val pilot: Pilot, val ship: String, val system: String, val finalBlowCorp: String?)

class LogbookLosses(private val c: AppContainer) {
    /** Losses of every pilot connected here, newest first. Stub until it lands. */
    suspend fun load(): List<LossItem> = emptyList()

    /** One loss by killmail id, or null. Stub until it lands. */
    suspend fun find(id: Long): LossItem? = load().firstOrNull { it.ref.id == id }
}
