package com.echelon.eve.fly.fitting

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.FlyLoader
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * The fitting screen wired to the app: the picked pilot's current fit (FlyLoader's EFT text of their ship) or a pasted
 * EFT text, read by the fitting engine. Not registered in navigation yet; a later change adds its SubScreen.
 */
@Composable
fun FittingRoute(ctx: ScreenContext) {
    val container = LocalAppContainer.current
    var picked by rememberSaveable(ctx.pilot) { mutableStateOf(ctx.pilot?.name) }
    val pilot = picked?.let { runCatching { Pilot.valueOf(it) }.getOrNull() }
    val pilots = container?.pilots?.pilots?.collectAsStateWithLifecycle()?.value
    val wing = container?.wing?.wing?.collectAsStateWithLifecycle()?.value
    // A pasted fit stays until "Use current fit", so a new sync or another pilot's chip does not replace it.
    var pasted by rememberSaveable { mutableStateOf<String?>(null) }
    var reads by remember { mutableIntStateOf(0) }
    var ui by remember { mutableStateOf(FittingUi(loading = container != null)) }
    val text = pasted
    LaunchedEffect(if (text != null) listOf<Any?>(text, reads) else listOf<Any?>(pilot, pilots, wing, reads)) {
        if (container == null) return@LaunchedEffect
        ui = ui.copy(loading = true)
        ui = when {
            text != null -> evaluate(container.fittingEngine, text, FitSource.Pasted)
            pilot == null -> FittingUi(note = "Choose a pilot to read their current fit, or paste one.")
            else -> runCatching { FlyLoader(container).fit(pilot) }.fold(
                onSuccess = { fit -> fit.eft?.let { evaluate(container.fittingEngine, it, FitSource.Current) } ?: FittingUi(note = fit.note ?: "No fit has synced yet.") },
                onFailure = { if (it is CancellationException) throw it; FittingUi(note = "The fit could not be read: ${it.message}") },
            )
        }
    }
    var pasting by remember { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    FittingScreen(ui, pilot, onPick = { picked = it.name }, onUseCurrent = { pasted = null; reads++ }, onPaste = {
        scope.launch {
            // A fit already on the clipboard fills the box, so a copied fit is one tap away; anything else is left alone.
            val clip = runCatching { clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString() }.getOrNull()
            if (clip != null && looksLikeEft(clip)) draft = clip
            pasting = true
        }
    })
    if (pasting) PasteEftDialog(draft, onText = { draft = it }, onRead = { pasting = false; pasted = draft.trim(); reads++ }, onDismiss = { pasting = false })
}

/**
 * Reads [text] as EFT and works out its numbers; an engine failure becomes a note on the screen rather than a crash. A
 * cancelled read is passed on, or a superseded read would overwrite the newer one with a note.
 */
internal suspend fun evaluate(engine: FittingEngine, text: String, source: FitSource): FittingUi = runCatching {
    val read = engine.importEft(text)
    fittingUi(read, (read as? EftResult.Read)?.let { engine.stats(it.fit.fit) }, source)
}.getOrElse { if (it is CancellationException) throw it; FittingUi(note = "The fit could not be worked out: ${it.message}", source = source) }
