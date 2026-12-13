package com.echelon.eve.fly.logbook

import androidx.compose.runtime.Composable
import com.echelon.eve.core.logbook.logbook
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EmptyState

/**
 * Where Pilot › Logbook is, from the route's argument (nav/Routes.kt gives everything after `Pilot/logbook/`):
 * nothing = the list, `<id>` = one entry, `<id>/edit` = editing it, `new` = a new entry, `new?loss=<killmailId>` = a new
 * entry from a loss ("Add to journal").
 */
sealed interface LogbookPlace {
    data object List : LogbookPlace
    data class Read(val id: String) : LogbookPlace
    data class Edit(val id: String) : LogbookPlace
    data class New(val lossId: Long? = null) : LogbookPlace

    companion object {
        fun parse(arg: String?): LogbookPlace {
            val a = arg?.trim().orEmpty()
            return when {
                a.isEmpty() -> List
                a == "new" -> New()
                a.startsWith("new?") -> New(a.substringAfter('?').split('&').firstNotNullOfOrNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 && it[0] == "loss" }?.get(1)?.toLongOrNull() })
                a.endsWith("/edit") -> Edit(a.removeSuffix("/edit"))
                else -> Read(a)
            }
        }

        /** The route argument for [place], the inverse of [parse]. */
        fun arg(place: LogbookPlace): String? = when (place) {
            List -> null
            is Read -> place.id
            is Edit -> "${place.id}/edit"
            is New -> if (place.lossId == null) "new" else "new?loss=${place.lossId}"
        }
    }
}

/** Pilot › Logbook: the pilot's private journal, the same entries as the website's Logbook. */
@Composable
fun LogbookRoute(ctx: ScreenContext) {
    val c = LocalAppContainer.current
    if (c == null) { EmptyState("The Logbook appears once the app has started.", title = "Logbook", icon = EchelonIcons.Logbook); return }
    val logbook = c.logbook
    when (val place = LogbookPlace.parse(ctx.arg)) {
        LogbookPlace.List -> LogbookListRoute(ctx, logbook)
        is LogbookPlace.Read -> LogbookReadingRoute(ctx, logbook, place.id)
        is LogbookPlace.Edit -> LogbookEditorRoute(ctx, logbook, editingId = place.id, lossId = null)
        is LogbookPlace.New -> LogbookEditorRoute(ctx, logbook, editingId = null, lossId = place.lossId)
    }
}
