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
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * The fitting screen wired to the app: the picked pilot's current fit (FlyLoader's EFT text of their ship) or a pasted
 * EFT text, read by the fitting engine. The fit as read stays apart from the fit as changed here (module states,
 * removals, swaps), so Reset brings the read one back; every change works the numbers out again. Not registered in
 * navigation yet; a later change adds its SubScreen.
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
    var read by remember { mutableStateOf(ReadFit(FittingUi(loading = container != null))) }
    // The fit as changed here (null: as read), and the numbers last worked out for a change with the fit they are for.
    var edited by remember { mutableStateOf<FitSpec?>(null) }
    var editedStats by remember { mutableStateOf<Pair<FitSpec, FitStats>?>(null) }
    // Set when a change's numbers could not be worked out; the change is then undone, so the note outlives it.
    var editNote by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<OpenModule?>(null) }
    // A swap reading its new type: cancelled with the sheet, Reset or a new fit, so it never lands on a fit left behind.
    var swap by remember { mutableStateOf<Job?>(null) }
    // What the fit on screen was read from (the pasted text or the pilot), so a failed sync of it keeps the changes.
    var readOf by remember { mutableStateOf<Any?>(null) }
    val text = pasted
    fun clearEdits() { swap?.cancel(); swap = null; edited = null; editedStats = null; editNote = null; open = null }
    LaunchedEffect(if (text != null) listOf<Any?>(text, reads) else listOf<Any?>(pilot, pilots, wing, reads)) {
        if (container == null) return@LaunchedEffect
        read = read.copy(ui = read.ui.copy(loading = true))
        val next = when {
            text != null -> evaluate(container.fittingEngine, text, FitSource.Pasted)
            pilot == null -> ReadFit(FittingUi(note = "Choose a pilot to read their current fit, or paste one."))
            else -> runCatching { FlyLoader(container).fit(pilot) }.fold(
                onSuccess = { fit -> fit.eft?.let { evaluate(container.fittingEngine, it, FitSource.Current) } ?: ReadFit(FittingUi(note = fit.note ?: "No fit has synced yet.")) },
                onFailure = { if (it is CancellationException) throw it; ReadFit(FittingUi(note = "The fit could not be read: ${it.message}")) },
            )
        }
        val of: Any? = text ?: pilot
        // A sync that brings the same fit back keeps the changes, and so does one that failed to read it (a dropped
        // connection is no reason to lose them; the note says the sync failed). Another fit starts from what was read.
        if (edited != null && next.fit == null && of == readOf) read = read.copy(ui = read.ui.copy(loading = false, note = next.ui.note))
        else { if (next.fit == null || next.fit != read.fit) clearEdits(); read = next; readOf = of }
    }
    LaunchedEffect(edited) {
        val fit = edited ?: return@LaunchedEffect
        val engine = container?.fittingEngine ?: return@LaunchedEffect
        if (editedStats?.first == fit) return@LaunchedEffect
        val stats = runCatching { engine.stats(fit) }.getOrElse { if (it is CancellationException) throw it; null }
        // A change without numbers is undone back to the last fit that has them: rows for a fit nobody can tap are dead.
        if (stats != null) { editedStats = fit to stats; editNote = null } else { editNote = EDIT_FAILED; edited = editedStats?.first; open = null }
    }
    val current = edited ?: read.fit
    // The fit the numbers on screen are for: until a change's numbers arrive the rows still describe the fit before it,
    // and a tap on one of them must not open (and then edit) the module now at that index.
    val shownFit = if (edited == null) read.fit else editedStats?.first
    val openIndex = open?.index
    val openType = openIndex?.let { current?.modules?.getOrNull(it)?.type }
    LaunchedEffect(openIndex, openType) {
        if (container == null || openType == null) return@LaunchedEffect
        val variants = runCatching { container.moduleVariants.variants(openType) }.getOrElse { if (it is CancellationException) throw it; null }
        ensureActive()
        open = open?.takeIf { it.index == openIndex }?.copy(variants = variants.orEmpty())
    }
    val ui = read.ui.copy(
        stats = if (edited == null) read.ui.stats else editedStats?.second ?: read.ui.stats,
        edited = edited != null, module = open,
        note = read.ui.note ?: editNote,
    )
    // A change that brings the fit back to what was read is no change: "Edited" and Reset go away. A module left
    // without a state counts as in its type's own, so tapping a module back to where it started also counts.
    fun change(next: FitSpec) {
        val r = read.fit
        if (r != null && next.sameAs(r, read.ui.stats?.let { defaultStates(r, it) }.orEmpty())) { edited = null; editedStats = null; editNote = null } else edited = next
    }
    var pasting by remember { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    FittingScreen(
        ui, pilot, onPick = { picked = it.name }, onUseCurrent = { pasted = null; reads++ },
        onPaste = {
            scope.launch {
                // A fit already on the clipboard fills the box, so a copied fit is one tap away; anything else is left alone.
                val clip = runCatching { clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString() }.getOrNull()
                if (clip != null && looksLikeEft(clip)) draft = clip
                pasting = true
            }
        },
        onModule = { i -> if (current != null && shownFit == current && i in current.modules.indices) open = OpenModule(i) },
        onCloseModule = { swap?.cancel(); swap = null; open = null },
        onState = { i, state -> if (open?.busy != true) current?.let { change(it.withState(i, state)) } },
        onRemove = { i -> current?.let { change(it.without(i)) }; open = null },
        onSwap = { i, type ->
            val fit = current
            val charge = fit?.modules?.getOrNull(i)?.charge
            if (container != null && fit != null) {
                open = open?.copy(busy = true, note = null)
                swap?.cancel()
                swap = scope.launch {
                    val engine = container.fittingEngine
                    // place() reads the new type into the engine first, so the swap's numbers come at once; null means it could not.
                    // The loaded charge stays only if the new type takes it.
                    val answer = runCatching {
                        val placed = engine.place(listOf(type))
                        if (!placed.containsKey(type)) null else placed[type] to (charge == null || engine.canLoad(type, charge))
                    }.getOrElse { if (it is CancellationException) throw it; null }
                    // The fit or the sheet may have moved on while the engine read: then the answer is for nothing on screen.
                    if ((edited ?: read.fit) != fit || open?.index != i) return@launch
                    if (answer == null) open = open?.copy(busy = false, note = "That module’s data couldn’t be read; check the connection.")
                    else { change(fit.replaced(i, type, answer.first, loads = answer.second)); open = null }
                }
            }
        },
        onReset = { clearEdits() },
    )
    if (pasting) PasteEftDialog(draft, onText = { draft = it }, onRead = { pasting = false; pasted = draft.trim(); reads++ }, onDismiss = { pasting = false })
}

private const val EDIT_FAILED = "The changed fit couldn’t be worked out; the numbers are for the fit before that change."

/** A fit as read: the screen's state and the fit its numbers are for (null when there are no numbers to edit). */
internal data class ReadFit(val ui: FittingUi, val fit: FitSpec? = null)

/**
 * Reads [text] as EFT and works out its numbers; an engine failure becomes a note on the screen rather than a crash. A
 * cancelled read is passed on, or a superseded read would overwrite the newer one with a note.
 */
internal suspend fun evaluate(engine: FittingEngine, text: String, source: FitSource): ReadFit = runCatching {
    val read = engine.importEft(text)
    val stats = (read as? EftResult.Read)?.let { engine.stats(it.fit.fit) }
    ReadFit(fittingUi(read, stats, source), (read as? EftResult.Read)?.fit?.fit?.takeIf { stats != null })
}.getOrElse { if (it is CancellationException) throw it; ReadFit(FittingUi(note = "The fit could not be worked out: ${it.message}", source = source)) }
