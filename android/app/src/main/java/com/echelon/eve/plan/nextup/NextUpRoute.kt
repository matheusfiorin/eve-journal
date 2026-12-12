package com.echelon.eve.plan.nextup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.AppContainer
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.nextup.NextUpOpen
import com.echelon.eve.core.nextup.NextUpState
import com.echelon.eve.core.nextup.nextUp
import com.echelon.eve.nav.Destination
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EchelonPage
import com.echelon.eve.ui.components.EmptyState
import kotlinx.coroutines.launch

// Where the Next up list sits in the app: a card at the top of the Plan hub (SubScreen.card, so the hub itself is
// untouched), and the same list as its own page, which the Cockpit's line opens on a long press ("See all").

/**
 * The Plan hub's card: the board's rows, loading while the hub is on screen (the board loads only while watched).
 * Without the app (previews, the shell's screenshots) it holds the hub's first place with the loading skeleton.
 */
@Composable
fun NextUpCard(ctx: ScreenContext) {
    val c = LocalAppContainer.current ?: return NextUpSection(NextUpState(), onOpen = {}, onConnect = {})
    NextUpBody(c, ctx)
}

/** Plan → Next up as a page of its own. */
@Composable
fun NextUpRoute(ctx: ScreenContext) {
    val c = LocalAppContainer.current
    if (c == null) { EmptyState("Next up appears once the app has started.", title = "Next up", icon = EchelonIcons.Plan); return }
    // The bar already says "Next up": the page doesn't repeat it.
    EchelonPage { NextUpBody(c, ctx, title = null) }
}

@Composable
private fun NextUpBody(c: AppContainer, ctx: ScreenContext, title: String? = "Next up") {
    val state by c.nextUp.state.collectAsStateWithLifecycle()
    val connect = rememberConnect(c)
    NextUpSection(state, onOpen = { step -> step.open?.let { nextUpOpen(ctx, it) } }, onConnect = { ctx.pilot?.let(connect) }, title = title)
}

/** Opens a row's screen; a destination this version doesn't have opens nothing. */
internal fun nextUpOpen(ctx: ScreenContext, open: NextUpOpen) {
    val destination = Destination.entries.firstOrNull { it.name == open.destination } ?: return
    ctx.open(destination, open.key, open.arg)
}

/** The EVE sign-in for a pilot, as the shell's Connect starts it (MainActivity.connect): the Custom Tab, dark. */
@Composable
private fun rememberConnect(c: AppContainer): (Pilot) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return { pilot ->
        scope.launch {
            val url = c.auth.start(pilot)
            val colors = CustomTabColorSchemeParams.Builder().setToolbarColor(0xFF090C18.toInt()).setNavigationBarColor(0xFF090C18.toInt()).build()
            // No browser to open it in: nothing happens, as nothing would in the shell's own Connect.
            runCatching {
                CustomTabsIntent.Builder().setDefaultColorSchemeParams(colors).setColorScheme(CustomTabsIntent.COLOR_SCHEME_DARK).setShowTitle(true).build()
                    .launchUrl(context, url.toUri())
            }
        }
    }
}
