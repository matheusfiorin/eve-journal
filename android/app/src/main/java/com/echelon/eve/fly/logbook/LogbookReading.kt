package com.echelon.eve.fly.logbook

import android.content.Context
import android.content.Intent
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.core.logbook.Entry
import com.echelon.eve.core.logbook.Logbook
import com.echelon.eve.nav.Destination
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EchelonPage
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.ErrorState
import com.echelon.eve.ui.components.LinkButton
import com.echelon.eve.ui.components.SecondaryButton
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.components.Tag
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Layout
import com.echelon.eve.ui.theme.Spacing
import kotlinx.coroutines.CoroutineScope
import java.util.WeakHashMap
import kotlin.coroutines.cancellation.CancellationException

/** What the reading screen draws: [entry] null once [loaded] means it no longer exists. */
data class LogbookReadingUi(val entry: Entry? = null, val loaded: Boolean = true, val problem: String? = null)

class LogbookReadingActions(
    val edit: () -> Unit = {},
    /** Called once the pilot confirmed the delete. */
    val delete: () -> Unit = {},
    val openLink: (String) -> Unit = {},
    val back: () -> Unit = {},
)

private val undos = WeakHashMap<Logbook, LogbookUndo>()

/** One Undo queue per Logbook, run in [scope] (the app's), shared by the reading screen and the list's snackbar. */
internal fun Logbook.undo(scope: CoroutineScope): LogbookUndo = synchronized(undos) {
    undos.getOrPut(this) {
        val store = store // Not `this`: the map's value must not hold its own key.
        LogbookUndo(scope) { id -> store.delete(id) }
    }
}

/** Pilot › Logbook › an entry: the whole note, with Edit and Delete (Undo for 5 s on the list). */
@Composable
fun LogbookReadingRoute(ctx: ScreenContext, logbook: Logbook, id: String) {
    val c = LocalAppContainer.current
    val context = LocalContext.current
    val state by logbook.store.state.collectAsStateWithLifecycle()
    val fallback = rememberCoroutineScope()
    val undo = remember(logbook) { logbook.undo(c?.scope ?: fallback) }
    // Whether the list is under this screen (it opened it, or the editor it opened did): see LogbookTrail.
    val fromList = rememberSaveable(id) { LogbookTrail.shared.take(ctx.arg) }
    LaunchedEffect(logbook) { try { logbook.store.load() } catch (e: CancellationException) { throw e } catch (_: Exception) { } }
    // An entry waiting to be deleted still shows here while the screen slides away to the list.
    val entry = state.entries.firstOrNull { it.id == id }
    val ui = LogbookReadingUi(entry, loaded = state.loaded, problem = if (state.locked) state.problem ?: "The saved Logbook could not be read, so nothing is written over it." else null)
    LogbookReadingScreen(ui, LogbookReadingActions(
        edit = { ctx.open(Destination.Pilot, "logbook", LogbookPlace.arg(LogbookPlace.Edit(id))) },
        // Back to the list first: its snackbar offers Undo, and the delete is sent 5 s later even if the pilot leaves.
        // When the list isn't underneath (a killmail's Add to journal, or a link from outside), it opens in this
        // screen's place, so Undo is always offered.
        delete = {
            entry?.let { undo.request(it.id, it.title) }
            ctx.back()
            if (!fromList) ctx.open(Destination.Pilot, "logbook", LogbookPlace.arg(LogbookPlace.List))
        },
        openLink = { url -> openLink(context, url) },
        back = ctx.back,
    ))
}

/** Opens a link from an entry in a Custom Tab (the app's dark colours), or the browser if no tab can show it. */
private fun openLink(context: Context, url: String) {
    val uri = url.toUri()
    try {
        val colors = CustomTabColorSchemeParams.Builder().setToolbarColor(0xFF090C18.toInt()).setNavigationBarColor(0xFF090C18.toInt()).build()
        CustomTabsIntent.Builder().setDefaultColorSchemeParams(colors).setColorScheme(CustomTabsIntent.COLOR_SCHEME_DARK).setShowTitle(true).build().launchUrl(context, uri)
    } catch (_: Exception) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

@Composable
fun LogbookReadingScreen(ui: LogbookReadingUi, actions: LogbookReadingActions, modifier: Modifier = Modifier, scroll: Boolean = true) =
    EchelonPage(modifier, scroll = scroll, gap = Layout.blockGap) {
        val c = Echelon.colors
        val e = ui.entry
        when {
            ui.problem != null -> ErrorState("The Logbook can’t be read", ui.problem)
            !ui.loaded -> SkeletonRows(rows = 3, label = "Reading the entry…")
            e == null -> EmptyState("This entry no longer exists.", title = "Entry not found", icon = EchelonIcons.Logbook, action = { SecondaryButton("Back to the Logbook", actions.back) })
            else -> {
                var confirm by rememberSaveable(e.id) { mutableStateOf(false) }
                if (confirm) AlertDialog(
                    onDismissRequest = { confirm = false },
                    title = { Text("Delete this private entry?") },
                    text = { Text("“${e.title}” is deleted from this phone and, once synced, from your other devices. You can undo it for 5 seconds.") },
                    confirmButton = { TextButton({ confirm = false; actions.delete() }) { Text("Delete", color = c.danger) } },
                    dismissButton = { TextButton({ confirm = false }) { Text("Keep it") } },
                    containerColor = c.surface2, titleContentColor = c.text, textContentColor = c.textMuted,
                )
                Text(e.title, Modifier.semantics { heading() }, style = Echelon.type.screenTitle, color = c.text)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    Text(LogbookReadingText.meta(e.date, e.pilot), style = Echelon.type.numSmall, color = c.textMuted)
                    Tag(e.category)
                }
                SelectionContainer {
                    Text(linked(e.body, actions.openLink), Modifier.fillMaxWidth().padding(top = Spacing.xs), style = MaterialTheme.typography.bodyLarge, color = c.text)
                }
                Row(Modifier.padding(top = Spacing.sm), horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                    SecondaryButton("Edit", actions.edit)
                    LinkButton("Delete", { confirm = true }, tone = Tone.Danger)
                }
            }
        }
    }

/** The notes with each web link clickable ([open] gets its address). */
@Composable
private fun linked(body: String, open: (String) -> Unit): AnnotatedString {
    val style = TextLinkStyles(SpanStyle(color = Echelon.colors.accentStrong, textDecoration = TextDecoration.Underline))
    val links = remember(body) { LogbookReadingText.links(body) }
    return buildAnnotatedString {
        append(body)
        for (l in links) addLink(LinkAnnotation.Url(l.url, style, LinkInteractionListener { open(l.url) }), l.start, l.end)
    }
}
