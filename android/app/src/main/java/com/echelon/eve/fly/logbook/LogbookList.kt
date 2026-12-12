package com.echelon.eve.fly.logbook

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.core.logbook.Entry
import com.echelon.eve.core.logbook.Logbook
import com.echelon.eve.core.logbook.LogbookRules
import com.echelon.eve.core.logbook.LogbookSync
import com.echelon.eve.core.logbook.SyncStatus
import com.echelon.eve.core.logbook.logbook
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.nav.Destination
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.RowLive
import com.echelon.eve.nav.ScreenContext
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.ChoiceChip
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EchelonPage
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.Hairline
import com.echelon.eve.ui.components.LinkButton
import com.echelon.eve.ui.components.PrimaryButton
import com.echelon.eve.ui.components.SecondaryButton
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.StatRow
import com.echelon.eve.ui.components.StatTile
import com.echelon.eve.ui.components.StatusDot
import com.echelon.eve.ui.components.Tag
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.theme.Dimens
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.Spacing
import java.time.LocalDate
import java.util.Date
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/** What the list draws: the journal as saved (less an entry waiting to be deleted), the losses, the filter and the sync line. */
data class LogbookListUi(
    val loaded: Boolean = true,
    /** Set when the saved journal can't be read: the list shows why and offers nothing that writes. */
    val problem: String? = null,
    val entries: List<Entry> = emptyList(),
    val losses: List<LossLine> = emptyList(),
    val filter: LogbookFilter = LogbookFilter(),
    /** The phone's local date, `YYYY-MM-DD`, for This month. */
    val today: String = "",
    val syncOn: Boolean = true,
    val syncLine: String? = null,
    val syncTone: Tone = Tone.Neutral,
    val appPilots: List<String> = Pilot.entries.map { it.displayName },
    /** The one-time line about sync at the top (LogbookNotice). */
    val notice: Boolean = false,
)

class LogbookListActions(
    val filter: (LogbookFilter) -> Unit = {},
    val open: (Entry) -> Unit = {},
    val openLoss: (LossLine) -> Unit = {},
    val addLoss: (LossLine) -> Unit = {},
    val new: () -> Unit = {},
    val sync: () -> Unit = {},
    val dismissNotice: () -> Unit = {},
)

/** Pilot › Logbook's list: entries and losses by date, with search and filters, and Undo after a delete. */
@Composable
fun LogbookListRoute(ctx: ScreenContext, logbook: Logbook) {
    val c = LocalAppContainer.current
    val context = LocalContext.current
    val state by logbook.store.state.collectAsStateWithLifecycle()
    val status by logbook.sync.status.collectAsStateWithLifecycle()
    val fallback = rememberCoroutineScope()
    val undo = remember(logbook) { logbook.undo(c?.scope ?: fallback) }
    val pending by undo.pending.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var pilot by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("") }
    var show by rememberSaveable { mutableStateOf(LogbookShow.All.name) }
    var sheet by rememberSaveable { mutableStateOf(false) }
    // The first-open line about sync: decided once when the list opens, then kept for this visit (rotation included).
    var notice by rememberSaveable { mutableStateOf(false) }
    var noticeClosed by rememberSaveable { mutableStateOf(false) }
    var losses by remember { mutableStateOf(emptyList<LossLine>()) }
    val pilots = c?.pilots?.pilots?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(logbook) {
        try { logbook.store.load() } catch (e: CancellationException) { throw e } catch (_: Exception) { return@LaunchedEffect }
        // Sync is on by default: the first open says so once, and the store remembers it was said.
        try {
            if (!notice && logbook.store.claimNotice()) notice = true
        } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        // Opening the Logbook pulls what other devices wrote, unless a sync ran moments ago (journalsync.js). The sync
        // runs in the app's scope: leaving the list mid-sync doesn't cut it off between the server and the store.
        (c?.scope ?: this).launch {
            try {
                val s = logbook.sync.status.value
                if (s.on && !s.busy && System.currentTimeMillis() - s.lastAt > LogbookSync.STALE_AFTER) logbook.sync.sync() else logbook.sync.refresh()
            } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        }
    }
    LaunchedEffect(c, pilots) {
        if (c == null) return@LaunchedEffect
        losses = try { LogbookLosses(c).load().map { it.line() } } catch (e: CancellationException) { throw e } catch (_: Exception) { losses }
    }
    val host = remember { SnackbarHostState() }
    // The snackbar stays while the delete can be undone; it goes when the delete is sent (the effect is cancelled).
    LaunchedEffect(pending) {
        if (pending == null) return@LaunchedEffect
        if (host.showSnackbar("Entry deleted.", actionLabel = "Undo", duration = SnackbarDuration.Indefinite) == SnackbarResult.ActionPerformed) undo.undo()
    }
    // Turning sync off closes the line for good on this visit; turning it back on doesn't bring it back.
    LaunchedEffect(status.on) { if (!status.on) noticeClosed = true }
    val time = remember(context) { android.text.format.DateFormat.getTimeFormat(context) }
    val ui = LogbookListUi(
        loaded = state.loaded,
        problem = if (state.locked) state.problem ?: "The saved Logbook could not be read, so nothing is written over it." else null,
        entries = pending?.let { p -> state.entries.filter { it.id != p.id } } ?: state.entries,
        losses = losses,
        filter = LogbookFilter(query, pilot, category, runCatching { LogbookShow.valueOf(show) }.getOrDefault(LogbookShow.All)),
        today = LocalDate.now().toString(),
        syncOn = status.on,
        syncLine = status.text { time.format(Date(it)) },
        syncTone = listSyncTone(status),
        notice = LogbookNotice.visible(notice, noticeClosed, status.on, state.locked),
    )
    LogbookListScreen(ui, LogbookListActions(
        filter = { f -> query = f.query; pilot = f.pilot; category = f.category; show = f.show.name },
        open = { e -> openOwn(ctx, LogbookPlace.Read(e.id)) },
        // The Killmails screen opens on that killmail's detail (its argument is the killmail id).
        openLoss = { l -> ctx.open(Destination.Pilot, "killmails", l.id.toString()) },
        addLoss = { l -> openOwn(ctx, LogbookPlace.New(l.id)) },
        new = { openOwn(ctx, LogbookPlace.New()) },
        sync = { sheet = true },
        dismissNotice = { noticeClosed = true },
    ), snackbar = host)
    if (sheet) LogbookSyncSheet(logbook) { sheet = false }
}

/** Opens one of the Logbook's own screens over the list, telling it the list is underneath (LogbookTrail). */
private fun openOwn(ctx: ScreenContext, place: LogbookPlace) {
    val arg = LogbookPlace.arg(place)
    LogbookTrail.shared.leavingList(arg)
    ctx.open(Destination.Pilot, "logbook", arg)
}

private fun LossItem.line() = LossLine(ref.id, ref.time.take(10), pilot.displayName, ship, system, ref.attackers, finalBlowCorp)

/** The sync line's dot: off grey, syncing blue, failed amber, synced green. */
private fun listSyncTone(s: SyncStatus): Tone = when {
    !s.on -> Tone.Neutral
    s.busy -> Tone.Info
    s.error != null -> Tone.Warn
    s.lastAt > 0 -> Tone.Ok
    else -> Tone.Neutral
}

/** The Logbook row on the Pilot hub: "12 entries", or "Not synced" when the last sync failed. */
@Composable
fun logbookLive(): RowLive {
    val c = LocalAppContainer.current ?: return RowLive()
    val logbook = c.logbook
    val state by logbook.store.state.collectAsStateWithLifecycle()
    val status by logbook.sync.status.collectAsStateWithLifecycle()
    val v = LogbookList.hubValue(state.loaded, state.locked, state.entries.size, status) ?: return RowLive()
    return RowLive(value = v.text, tone = if (v.warn) Tone.Warn else Tone.Neutral)
}

@Composable
fun LogbookListScreen(ui: LogbookListUi, actions: LogbookListActions, modifier: Modifier = Modifier, scroll: Boolean = true, snackbar: SnackbarHostState? = null) {
    val c = Echelon.colors
    Box(modifier.fillMaxSize()) {
        EchelonPage(scroll = scroll, gap = Layout.blockGap) {
            if (ui.notice) SyncNotice(actions.dismissNotice)
            ui.syncLine?.let { SyncLine(it, ui.syncTone, actions.sync) }
            when {
                ui.problem != null -> ErrorState("The Logbook can’t be read", ui.problem, action = { SecondaryButton("Sync & backup", actions.sync) })
                !ui.loaded -> SkeletonRows(rows = 4, label = "Reading the Logbook…")
                else -> ListContent(ui, actions)
            }
        }
        if (snackbar != null) SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(Spacing.lg)) { data ->
            Snackbar(data, containerColor = c.surface3, contentColor = c.text, actionColor = c.accentStrong)
        }
    }
}

@Composable
private fun ListContent(ui: LogbookListUi, actions: LogbookListActions) {
    val c = Echelon.colors
    val view = remember(ui.entries, ui.losses, ui.filter, ui.today, ui.syncOn, ui.appPilots) {
        LogbookList.view(ui.entries, ui.losses, ui.filter, ui.today, ui.syncOn, ui.appPilots)
    }
    val f = view.filter
    PrimaryButton("New entry", actions.new, Modifier.fillMaxWidth(), leading = {
        Icon(EchelonIcons.Plus, null, Modifier.size(Dimens.iconSmall)); Spacer(Modifier.width(Spacing.sm))
    })
    Stats(view.stats)
    OutlinedTextField(
        f.query, { actions.filter(f.copy(query = it)) }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("Search titles and notes") },
        leadingIcon = { Icon(EchelonIcons.Search, null, Modifier.size(18.dp), tint = c.textMuted) },
        trailingIcon = { if (f.query.isNotEmpty()) IconButton({ actions.filter(f.copy(query = "")) }) { Icon(EchelonIcons.Close, "Clear search", Modifier.size(18.dp), tint = c.textMuted) } },
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.line, focusedTextColor = c.text, unfocusedTextColor = c.text),
    )
    ChipLine {
        LogbookShow.entries.forEach { s -> ChoiceChip(s.label, f.show == s, { actions.filter(f.copy(show = s)) }) }
    }
    ChipLine {
        ChoiceChip("All pilots", f.pilot.isEmpty(), { actions.filter(f.copy(pilot = "")) })
        view.pilots.forEach { p -> ChoiceChip(p, f.pilot == p, { actions.filter(f.copy(pilot = p)) }) }
    }
    // A loss has no focus: picking one shows entries only (the website hides the losses too).
    ChipLine {
        ChoiceChip("Any focus", f.category.isEmpty(), { actions.filter(f.copy(category = "")) })
        LogbookRules.CATEGORIES.forEach { k -> ChoiceChip(k, f.category == k, { actions.filter(f.copy(category = k)) }) }
    }
    Text(view.count, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
    val empty = view.empty
    if (empty != null) EmptyState(empty.message, title = empty.title, icon = EchelonIcons.Logbook)
    else EchelonCard(padding = false) {
        view.rows.forEachIndexed { i, row ->
            if (i > 0) Hairline()
            when (row) {
                is LogbookRow.Written -> EntryRow(row.entry) { actions.open(row.entry) }
                is LogbookRow.Lost -> LossRow(row.loss, open = { actions.openLoss(row.loss) }, add = { actions.addLoss(row.loss) })
            }
        }
    }
}

@Composable
private fun Stats(s: LogbookStats) {
    if (s.losses > 0) {
        StatRow {
            StatTile("Entries", s.entries.toDouble(), Modifier.weight(1f))
            StatTile("Last entry", null, Modifier.weight(1f), display = s.lastEntry ?: "—")
        }
        StatRow {
            StatTile("This month", s.thisMonth.toDouble(), Modifier.weight(1f))
            StatTile("Losses", s.losses.toDouble(), Modifier.weight(1f))
        }
    } else StatRow {
        StatTile("Entries", s.entries.toDouble(), Modifier.weight(1f))
        StatTile("Last entry", null, Modifier.weight(1.3f), display = s.lastEntry ?: "—")
        StatTile("This month", s.thisMonth.toDouble(), Modifier.weight(1f))
    }
}

@Composable
private fun ChipLine(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) { content() }
}

@Composable
private fun SyncLine(text: String, tone: Tone, onClick: () -> Unit) {
    val c = Echelon.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = Spacing.touch).clickable(onClickLabel = "Open Logbook sync and backup", role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(tone)
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Icon(EchelonIcons.Chevron, null, Modifier.size(Dimens.iconSmall), tint = c.textFaint)
    }
}

/** The one-time line about sync (LogbookNotice): quiet text with a lock, and a close button. */
@Composable
private fun SyncNotice(onDismiss: () -> Unit) {
    val c = Echelon.colors
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(EchelonIcons.Lock, null, Modifier.size(Dimens.iconSmall), tint = c.textMuted)
        Text(LogbookNotice.TEXT, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        IconButton(onDismiss) { Icon(EchelonIcons.Close, LogbookNotice.DISMISS, Modifier.size(Dimens.iconSmall), tint = c.textMuted) }
    }
}

@Composable
private fun DateText(date: String) {
    Text(date, Modifier.widthIn(min = 76.dp), style = Echelon.type.numSmall, color = Echelon.colors.textMuted, maxLines = 1)
}

@Composable
private fun EntryRow(e: Entry, onClick: () -> Unit) {
    val c = Echelon.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.rowTwoLine).clickable(onClickLabel = "Read", onClick = onClick)
            .padding(horizontal = Layout.rowPaddingH, vertical = Layout.rowPaddingV),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically,
    ) {
        DateText(e.date)
        Column(Modifier.weight(1f)) {
            Text(e.title, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(LogbookList.entryLine(e), Modifier.padding(top = Spacing.xxs), style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun LossRow(l: LossLine, open: () -> Unit, add: () -> Unit) {
    val c = Echelon.colors
    // On a narrow screen or with large text the button goes under the loss, so the ship and system stay readable.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < LOSS_ROW_SIDE_BY_SIDE
        Row(
            Modifier.fillMaxWidth().heightIn(min = Dimens.rowTwoLine).clickable(onClickLabel = "Open the killmail", onClick = open)
                .padding(start = Layout.rowPaddingH, end = Spacing.xs, top = Layout.rowPaddingV, bottom = Layout.rowPaddingV),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = if (stacked) Alignment.Top else Alignment.CenterVertically,
        ) {
            DateText(l.date)
            Column(Modifier.weight(1f)) {
                Text(l.title, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = if (stacked) 2 else 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = Spacing.xxs), horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    Tag("Loss", tone = Tone.Danger)
                    Text(l.line, style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // A 48 dp target (LinkButton's minimum height) beside the row's own tap.
                if (stacked) LinkButton("Add to journal", add, Modifier.semantics { contentDescription = l.addLabel })
            }
            if (!stacked) LinkButton("Add to journal", add, Modifier.semantics { contentDescription = l.addLabel })
        }
    }
}

/** Below this width the loss row puts Add to journal under the loss instead of beside it. */
private val LOSS_ROW_SIDE_BY_SIDE = 400.dp
