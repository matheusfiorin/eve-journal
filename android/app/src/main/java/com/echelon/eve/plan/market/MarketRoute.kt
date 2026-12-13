package com.echelon.eve.plan.market

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext

/**
 * Plan › Market: search or browse every market item and see its price at Jita 4-4 and Thera. [ScreenContext.arg] may
 * name a type id, so another screen can open an item's prices straight away. The shopping list is kept on the device. System back leaves search, then walks up.
 */
@Composable
fun MarketRoute(ctx: ScreenContext) {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    val browser = remember(container) {
        container?.let { c ->
            MarketBrowser(
                MarketSource(
                    catalog = { MarketPrices.catalog(c) }, quotes = { MarketPrices.quotes(c, it) }, forget = MarketPrices::forget,
                    history = { hub, type -> MarketPrices.history(c, hub.region, type) }, books = { MarketPrices.books(c, it) },
                ),
                scope, store = ShoppingStore.Shared(context),
            )
        }
    }
    if (browser == null) { MarketScreen(MarketUi(), MarketActions()); return }
    val ui by browser.ui.collectAsStateWithLifecycle()
    LaunchedEffect(browser) {
        browser.start()
        ctx.arg?.toLongOrNull()?.let { browser.openItem(it) }
    }
    BackHandler(enabled = ui.canGoBack || ui.query.isNotEmpty()) { browser.back() }
    MarketScreen(ui, MarketActions(
        onQuery = browser::search,
        onGroup = browser::openGroup,
        onItem = { browser.openItem(it) },
        onCrumb = browser::popTo,
        onRetry = browser::retry,
        onRefresh = browser::refresh,
        onOpenList = browser::openList,
        onAdd = browser::add,
        onUnits = browser::setUnits,
        onRemove = browser::remove,
        onRefreshList = browser::refreshList,
    ))
}
