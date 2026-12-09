package com.echelon.eve.fly.contacts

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

/** The Fly › Contacts route: the pilot's contacts by label, coloured by standing, with a search. Read only, as in Evanova. */
@Composable
fun ContactsRoute(ctx: ScreenContext) {
    val container = LocalAppContainer.current
    val pilot: Pilot? = ctx.pilot
    val pilots = container?.pilots?.pilots?.collectAsStateWithLifecycle()?.value
    var ui by remember(pilot) { mutableStateOf(ContactsUi(pilot = pilot, loading = container != null)) }
    var query by rememberSaveable(pilot) { mutableStateOf("") }
    LaunchedEffect(pilot, pilots) {
        if (pilot == null || container == null) return@LaunchedEffect
        ui = runCatching { ContactsLoader(container).load(pilot) }.getOrElse { ContactsUi(pilot = pilot, note = "Contacts could not be read: ${it.message}") }
    }
    ContactsScreen(pilot, ui, query, onQuery = { query = it })
}
