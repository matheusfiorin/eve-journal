package com.echelon.eve.fly.fitting

import android.content.ClipData
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.FlyLoader
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * The fitting screen wired to the app: the picked pilot's current fit (FlyLoader's EFT text of their ship), a pasted
 * EFT text, or a new fit on a picked hull, read by the fitting engine. The fit as read stays apart from the fit as
 * changed here (module states, charges, removals, swaps, modules put in empty slots, drones), so Reset brings the read
 * one back; every change works the numbers out again. The pickers read EVE's categories through FitCatalog. Not
 * registered in navigation yet; a later change adds its SubScreen.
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
    // A new fit's hull, kept like a pasted text until "Use current fit" or a paste replaces it.
    var hullType by rememberSaveable { mutableStateOf<Long?>(null) }
    var hullName by rememberSaveable { mutableStateOf<String?>(null) }
    var reads by remember { mutableIntStateOf(0) }
    var read by remember { mutableStateOf(ReadFit(FittingUi(loading = container != null))) }
    // The fit as changed here (null: as read), and the numbers last worked out for a change with the fit they are for.
    var edited by remember { mutableStateOf<FitSpec?>(null) }
    var editedStats by remember { mutableStateOf<Pair<FitSpec, FitStats>?>(null) }
    // Set when a change's numbers could not be worked out; the change is then undone, so the note outlives it.
    var editNote by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<OpenModule?>(null) }
    var picker by remember { mutableStateOf<PickerUi?>(null) }
    var drone by remember { mutableStateOf<Long?>(null) }
    // A swap reading its new type: cancelled with the sheet, Reset or a new fit, so it never lands on a fit left behind.
    var swap by remember { mutableStateOf<Job?>(null) }
    // What the fit on screen was read from (a new fit's hull, the pasted text or the pilot), so a failed sync of it keeps the changes.
    var readOf by remember { mutableStateOf<Any?>(null) }
    val text = pasted
    val hull = hullType?.let { TypeRef(it, hullName.orEmpty()) }
    // A module or drone picker is for the fit it was opened on; a hull picker starts a new fit whatever is shown.
    fun clearEdits() {
        swap?.cancel(); swap = null
        edited = null; editedStats = null; editNote = null; open = null; drone = null; picker = picker?.takeIf { it.kind == PickKind.Hull }
    }
    LaunchedEffect(if (hull != null) listOf<Any?>(hull, reads) else if (text != null) listOf<Any?>(text, reads) else listOf<Any?>(pilot, pilots, wing, reads)) {
        if (container == null) return@LaunchedEffect
        read = read.copy(ui = read.ui.copy(loading = true))
        val next = when {
            hull != null -> newFit(container.fittingEngine, hull)
            text != null -> evaluate(container.fittingEngine, text, FitSource.Pasted)
            pilot == null -> ReadFit(FittingUi(note = "Choose a pilot to read their current fit, or paste one."))
            else -> runCatching { FlyLoader(container).fit(pilot) }.fold(
                onSuccess = { fit -> fit.eft?.let { evaluate(container.fittingEngine, it, FitSource.Current) } ?: ReadFit(FittingUi(note = fit.note ?: "No fit has synced yet.")) },
                onFailure = { if (it is CancellationException) throw it; ReadFit(FittingUi(note = "The fit could not be read: ${it.message}")) },
            )
        }
        val of: Any? = hull ?: text ?: pilot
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
    LaunchedEffect(openIndex, openType) {
        if (container == null || openType == null) return@LaunchedEffect
        val charges = runCatching { container.fitCatalog.charges(openType) }.getOrElse { if (it is CancellationException) throw it; null }
        open = open?.takeIf { it.index == openIndex }?.copy(charges = charges)
    }
    // The picker's reads, each keyed on what it lists: its category's groups, the open group's types, a search.
    val pickKey = picker?.let { it.kind to it.rack }
    // A read lands only on the picker it was made for: one closed or opened for another slot meanwhile ignores it.
    fun same(p: PickerUi?, key: Pair<PickKind, String?>?) = p?.takeIf { key != null && it.kind == key.first && it.rack == key.second }
    LaunchedEffect(pickKey) {
        if (container == null || pickKey == null) return@LaunchedEffect
        val groups = runCatching { container.fitCatalog.groups(pickKey.first, pickKey.second) }.getOrElse { if (it is CancellationException) throw it; null }
        picker = same(picker, pickKey)?.let { it.copy(groups = groups.orEmpty(), note = if (groups == null) OFFLINE else it.note) }
    }
    val pickGroup = picker?.groupId
    LaunchedEffect(pickKey, pickGroup) {
        if (container == null || pickGroup == null) return@LaunchedEffect
        val items = runCatching { container.fitCatalog.items(pickGroup) }.getOrElse { if (it is CancellationException) throw it; null }
        picker = same(picker, pickKey)?.takeIf { it.groupId == pickGroup }?.let { it.copy(items = items.orEmpty(), note = if (items == null) OFFLINE else it.note) }
    }
    val pickQuery = picker?.query?.trim()?.takeIf { it.length >= 2 }
    val pickGroups = picker?.groups
    LaunchedEffect(pickKey, pickQuery, pickGroups) {
        if (container == null || pickQuery == null || pickGroups == null) return@LaunchedEffect
        // Typing a name asks EVE once, after the last keystroke, as the item database does.
        delay(300)
        val hits = runCatching { container.fitCatalog.search(pickQuery, pickGroups) }.getOrElse { if (it is CancellationException) throw it; emptyList() }
        picker = same(picker, pickKey)?.takeIf { it.query.trim() == pickQuery }?.copy(hits = hits)
    }
    val ui = read.ui.copy(
        stats = if (edited == null) read.ui.stats else editedStats?.second ?: read.ui.stats,
        edited = edited != null, module = open, picker = picker, drone = drone,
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
        ui, pilot, onPick = { picked = it.name }, onUseCurrent = { pasted = null; hullType = null; hullName = null; reads++ },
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
                    if (answer == null) open = open?.copy(busy = false, note = UNREADABLE)
                    else { change(fit.replaced(i, type, answer.first, loads = answer.second)); open = null }
                }
            }
        },
        onReset = { clearEdits() },
        edit = FitEditActions(
            onNewFit = { open = null; drone = null; picker = PickerUi(PickKind.Hull) },
            onCopyEft = {
                val stats = ui.stats
                if (container != null && stats != null) scope.launch {
                    val eft = runCatching { container.fittingEngine.eft(stats, read.ui.title) }.getOrElse { if (it is CancellationException) throw it; null }
                    if (eft == null) { Toast.makeText(context, "The fit couldn’t be written out.", Toast.LENGTH_SHORT).show(); return@launch }
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("EFT fit", eft)))
                    Toast.makeText(context, "Fit copied. Paste it into EVE’s fitting window (Import from clipboard).", Toast.LENGTH_SHORT).show()
                }
            },
            onEmptySlot = { rack -> if (current != null) { open = null; drone = null; picker = PickerUi(PickKind.Module, rack) } },
            onAddDrones = { if (current != null) { open = null; drone = null; picker = PickerUi(PickKind.Drone) } },
            // Hits are cleared only when the words change: a trailing space starts no new search, so it must keep the old hits.
            onQuery = { q -> picker = picker?.let { it.copy(query = q, hits = if (q.trim() == it.query.trim()) it.hits else null) } },
            onGroup = { id, name -> picker = picker?.copy(groupId = id, groupName = name, items = null, query = "", hits = null, note = null) },
            onAllGroups = { picker = picker?.copy(groupId = null, groupName = null, items = null, note = null) },
            onPick = { type, name ->
                val p = picker
                val fit = current
                when (p?.kind) {
                    PickKind.Hull -> {
                        // A new fit starts empty even on the hull already shown, so the edits of the last one go.
                        clearEdits(); hullType = type; hullName = name; pasted = null; picker = null; reads++
                    }
                    PickKind.Drone -> if (fit != null) { change(fit.plusDrones(type)); picker = null }
                    PickKind.Module -> if (container != null && fit != null && p.rack != null) {
                        picker = p.copy(busy = true, note = null)
                        scope.launch {
                            // place() also reads the type into the engine, so the fitted module's numbers come at once.
                            val placed = runCatching { container.fittingEngine.place(listOf(type)) }.getOrElse { if (it is CancellationException) throw it; emptyMap() }
                            val placement = placed[type]
                            val note = if (!placed.containsKey(type)) UNREADABLE else rackNote(p.rack, placement)
                            if (note != null || placement == null) picker = same(picker, p.kind to p.rack)?.copy(busy = false, note = note)
                            else { change((edited ?: read.fit ?: fit).withModule(type, placement)); picker = null }
                        }
                    }
                    null -> Unit
                }
            },
            onClosePicker = { picker = null },
            onLoadCharge = { open = open?.let { it.copy(showCharges = !it.showCharges) } },
            onCharge = { i, charge -> current?.let { change(it.withCharge(i, charge)) }; open = null },
            onDrone = { type -> if (current?.drones?.any { it.type == type } == true) { open = null; drone = type } },
            onCloseDrone = { drone = null },
            onDroneQty = { type, qty -> current?.let { change(it.withDrones(type, qty)) } },
            onDroneActive = { type, active -> current?.let { change(it.withDronesActive(type, active)) } },
            onRemoveDrone = { type -> current?.let { change(it.withDrones(type, 0)) }; drone = null },
        ),
    )
    if (pasting) PasteEftDialog(draft, onText = { draft = it }, onRead = { pasting = false; pasted = draft.trim(); hullType = null; hullName = null; reads++ }, onDismiss = { pasting = false })
}

private const val EDIT_FAILED = "The changed fit couldn’t be worked out; the numbers are for the fit before that change."
private const val UNREADABLE = "That module’s data couldn’t be read; check the connection."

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

/** A new fit: [hull] with nothing fitted, its numbers worked out; a note instead when EVE's data could not be read. */
internal suspend fun newFit(engine: FittingEngine, hull: TypeRef): ReadFit = runCatching {
    val fit = FitSpec(hull.type)
    val stats = engine.stats(fit) ?: return@runCatching ReadFit(FittingUi(shipName = hull.name, note = OFFLINE, source = FitSource.New))
    ReadFit(FittingUi(shipName = stats.ship?.name ?: hull.name, stats = stats, source = FitSource.New), fit)
}.getOrElse { if (it is CancellationException) throw it; ReadFit(FittingUi(note = "The fit could not be worked out: ${it.message}", source = FitSource.New)) }
