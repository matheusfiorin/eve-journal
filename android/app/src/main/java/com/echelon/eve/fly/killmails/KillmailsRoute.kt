package com.echelon.eve.fly.killmails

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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.logbook.LogbookPlace
import com.echelon.eve.nav.Destination
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext

/**
 * The Fly › Killmails route: the list of kills and losses, and one killmail's detail over it. System back closes the
 * detail before it leaves. An item in the detail opens in the item database. With a killmail id as its argument
 * (`Pilot/killmails/<id>`, from a loss in the Logbook) it opens on that killmail's detail, and Back leaves from there.
 */
@Composable
fun KillmailsRoute(ctx: ScreenContext) {
    val container = LocalAppContainer.current
    val pilot: Pilot? = ctx.pilot
    val pilots = container?.pilots?.pilots?.collectAsStateWithLifecycle()?.value
    var ui by remember(pilot) { mutableStateOf(KillmailsUi(pilot = pilot, loading = container != null)) }
    var filterName by rememberSaveable { mutableStateOf(KillFilter.All.name) }
    // The killmail the route was opened on, if any.
    val argId = remember(ctx.arg) { ctx.arg?.toLongOrNull() }
    var openId by rememberSaveable(pilot) { mutableStateOf(argId) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(pilot, pilots) {
        if (pilot == null || container == null) return@LaunchedEffect
        ui = runCatching { KillmailsLoader(container).load(pilot) }.getOrElse {
            KillmailsUi(pilot = pilot, note = "Killmails could not be read: ${it.message}")
        }
    }
    val ref = openId?.let { id -> ui.rows.firstOrNull { it.ref.id == id }?.ref }
    var detail by remember(ref) { mutableStateOf(ref?.let { KillmailDetailUi(it, loading = true) }) }
    LaunchedEffect(ref, attempt) {
        if (ref == null || container == null) return@LaunchedEffect
        detail = KillmailDetailUi(ref, loading = true)
        detail = runCatching { KillmailDetailLoader(container).load(ref, pilot) }.getOrElse {
            KillmailDetailUi(ref, note = "The killmail could not be read: ${it.message}")
        }
    }
    BackHandler(enabled = openId != null && openId != argId) { openId = null }
    val filter = KillFilter.valueOf(filterName)
    AnimatedContent(
        targetState = detail?.takeIf { ref != null },
        contentKey = { it?.ref?.id },
        transitionSpec = {
            val forward = targetState != null
            (slideInHorizontally { w -> if (forward) w / 4 else -w / 4 } + fadeIn()) togetherWith
                (slideOutHorizontally { w -> if (forward) -w / 4 else w / 4 } + fadeOut())
        },
        label = "killmail-page",
    ) { shown ->
        if (shown == null) KillmailsScreen(pilot, ui, filter, onFilter = { filterName = it.name }, onOpen = { openId = it.id })
        else KillmailDetailScreen(shown, onRetry = { attempt++ }, onItem = { type -> ctx.open(Destination.Pilot, "items", type.toString()) },
            onAddToJournal = { loss -> ctx.open(Destination.Pilot, "logbook", LogbookPlace.arg(LogbookPlace.New(loss.id))) })
    }
}
