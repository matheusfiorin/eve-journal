package com.echelon.eve.fly.calendar

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext

/**
 * The Fly › Calendar route: the events to come in order, and one event over the list. System back closes the event
 * before it leaves. Read only, as in Evanova: answering an invitation happens in EVE.
 */
@Composable
fun CalendarRoute(ctx: ScreenContext) {
    val container = LocalAppContainer.current
    val pilot: Pilot? = ctx.pilot
    val pilots = container?.pilots?.pilots?.collectAsStateWithLifecycle()?.value
    var ui by remember(pilot) { mutableStateOf(CalendarUi(pilot = pilot, loading = container != null)) }
    var openId by rememberSaveable(pilot) { mutableStateOf(ctx.arg?.toLongOrNull()) } // "Pilot/calendar/<id>" from a notification opens that event
    LaunchedEffect(pilot, pilots) {
        if (pilot == null || container == null) return@LaunchedEffect
        ui = runCatching { CalendarLoader(container).load(pilot) }.getOrElse { CalendarUi(pilot = pilot, note = "The calendar could not be read: ${it.message}") }
    }
    val open = openId?.let { id -> ui.book?.events?.firstOrNull { it.id == id } }
    BackHandler(enabled = openId != null) { openId = null }
    AnimatedContent(
        targetState = open,
        contentKey = { it?.id },
        transitionSpec = {
            val forward = targetState != null
            (slideInHorizontally { w -> if (forward) w / 4 else -w / 4 } + fadeIn()) togetherWith
                (slideOutHorizontally { w -> if (forward) -w / 4 else w / 4 } + fadeOut())
        },
        label = "calendar-page",
    ) { shown ->
        if (shown == null) CalendarScreen(pilot, ui, onOpen = { openId = it.id })
        else CalendarEventScreen(shown)
    }
}
