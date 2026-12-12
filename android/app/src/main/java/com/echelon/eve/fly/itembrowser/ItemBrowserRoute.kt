package com.echelon.eve.fly.itembrowser

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.AppContainer
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.nav.Destination
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext
import java.util.WeakHashMap

private val catalogs = WeakHashMap<AppContainer, ItemCatalog>()

/** One item catalog per app, over the shared public-ESI lookups: what one visit read serves the next. */
val AppContainer.itemCatalog: ItemCatalog get() = synchronized(catalogs) {
    catalogs.getOrPut(this) {
        val names = eveNames
        ItemCatalog(
            get = { path -> names.get(path) },
            getArray = { path -> names.getArray(path) },
            lookupNames = { query -> names.ids(query) },
            names = { ids -> names.resolve(ids); ids.mapNotNull { id -> names.name(id)?.let { id to it } }.toMap() },
        )
    }
}

/** The flying pilot's trained level per skill, from the skills the pilots repository already holds. */
private fun trainedLevels(c: AppContainer, pilot: Pilot): Map<Long, Int> = runCatching {
    val state = c.pilots.state(pilot)
    val skills = state.private?.skills ?: state.public?.skills
    skills?.skills?.associate { it.skillId to it.trainedLevel }.orEmpty()
}.getOrDefault(emptyMap())

/**
 * The Fly › Item database route. [ScreenContext.arg] may name a type id, so another screen (a loss, a contract item)
 * can open an item straight away. System back walks out of search, then up the browser's own stack, then leaves.
 */
@Composable
fun ItemBrowserRoute(ctx: ScreenContext) {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val browser = remember(container) { container?.let { ItemBrowser(it.itemCatalog, scope) } }
    if (container == null || browser == null) { ItemBrowserScreen(ItemBrowserUi(), ItemBrowserActions()); return }
    val ui by browser.ui.collectAsStateWithLifecycle()
    val pilots by container.pilots.pilots.collectAsStateWithLifecycle()
    LaunchedEffect(browser) {
        browser.start()
        ctx.arg?.toLongOrNull()?.let { browser.openItem(it, "Item") }
    }
    LaunchedEffect(ctx.pilot, pilots) { browser.setTrained(ctx.pilot?.let { trainedLevels(container, it) }.orEmpty()) }
    BackHandler(enabled = ui.canGoBack || ui.query.isNotEmpty()) { browser.back() }
    ItemBrowserScreen(ui, ItemBrowserActions(
        onQuery = browser::search,
        onCategory = browser::openCategory,
        onGroup = browser::openGroup,
        onItem = browser::openItem,
        onHit = browser::open,
        onCrumb = browser::popTo,
        onRetry = browser::retry,
        onMarket = { id -> ctx.open(Destination.Plan, "market", id.toString()) },
    ))
}
