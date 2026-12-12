package com.echelon.eve.fly.mail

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
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext

/**
 * The Fly › Mail route: the inbox by label or mailing list, and one mail over it. System back closes the mail before
 * it leaves. Mail is read only; replying happens in EVE.
 */
@Composable
fun MailRoute(ctx: ScreenContext) {
    val container = LocalAppContainer.current
    val pilot: Pilot? = ctx.pilot
    val pilots = container?.pilots?.pilots?.collectAsStateWithLifecycle()?.value
    var ui by remember(pilot) { mutableStateOf(MailUi(pilot = pilot, loading = container != null)) }
    var groupKey by rememberSaveable(pilot) { mutableStateOf<String?>(null) }
    var openId by rememberSaveable(pilot) { mutableStateOf(ctx.arg?.toLongOrNull()) } // "Pilot/mail/<id>" from a notification opens that mail
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(pilot, pilots) {
        if (pilot == null || container == null) return@LaunchedEffect
        ui = runCatching { MailLoader(container).load(pilot) }.getOrElse { MailUi(pilot = pilot, note = "Mail could not be read: ${it.message}") }
    }
    val group = pickGroup(ui.groups, groupKey)
    val header = openId?.let { id -> ui.box?.mails?.firstOrNull { it.id == id } }
    var message by remember(header) { mutableStateOf(header?.let { MailMessageUi(it, loading = true) }) }
    LaunchedEffect(header, attempt) {
        if (header == null || pilot == null || container == null) return@LaunchedEffect
        message = MailMessageUi(header, loading = true)
        message = runCatching { MailReader(container).load(pilot, header) }.getOrElse { MailMessageUi(header, note = "The mail could not be read: ${it.message}") }
    }
    BackHandler(enabled = openId != null) { openId = null }
    AnimatedContent(
        targetState = message?.takeIf { header != null },
        contentKey = { it?.header?.id },
        transitionSpec = {
            val forward = targetState != null
            (slideInHorizontally { w -> if (forward) w / 4 else -w / 4 } + fadeIn()) togetherWith
                (slideOutHorizontally { w -> if (forward) -w / 4 else w / 4 } + fadeOut())
        },
        label = "mail-page",
    ) { shown ->
        val box = ui.box
        if (shown == null || box == null) MailScreen(pilot, ui, group, onGroup = { groupKey = it.key }, onOpen = { openId = it.id })
        else MailReaderScreen(shown, box, ui.names, onRetry = { attempt++ })
    }
}
