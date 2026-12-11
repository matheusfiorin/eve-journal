package com.echelon.eve.fly.logbook

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.echelon.eve.core.logbook.EntryFields
import com.echelon.eve.core.logbook.LogbookRules
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.ChoiceChip
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.EchelonPage
import com.echelon.eve.ui.components.EmptyState
import com.echelon.eve.ui.components.PageSection
import com.echelon.eve.ui.components.PrimaryButton
import com.echelon.eve.ui.components.SecondaryButton
import com.echelon.eve.ui.components.SkeletonRows
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Radii
import com.echelon.eve.ui.theme.Spacing

/** Whether the editor is still reading, ready, or has nothing to edit. */
sealed interface EditorPhase {
    data object Loading : EditorPhase
    data object Ready : EditorPhase
    data class Missing(val title: String, val message: String) : EditorPhase
}

/** A question the editor is asking: replace a draft that has text ([Replace.text]), or what to do with one on leaving. */
sealed interface EditorQuestion {
    data class Replace(val text: String) : EditorQuestion
    data object Leave : EditorQuestion
}

/**
 * What the editor shows: the form's [fields], the [pilots] to choose from, a [note] over the form ("Recovered your
 * draft."), and an [error] from the save, shown at the field it concerns ([LogbookEditorRules.fieldOf]) or above the
 * buttons. [focusNotes] puts the cursor at the end of the notes (a loss).
 */
data class LogbookEditorUi(
    val phase: EditorPhase = EditorPhase.Ready,
    val editing: Boolean = false,
    val fields: EntryFields = EntryFields(),
    val pilots: List<String> = listOf(LogbookRules.BOTH),
    val note: String? = null,
    val error: String? = null,
    val saving: Boolean = false,
    val focusNotes: Boolean = false,
    val question: EditorQuestion? = null,
    /** The entry being edited is gone (deleted on another device): offer "Save as new entry". */
    val saveAsNew: Boolean = false,
) {
    val errorField: EditorField? get() = LogbookEditorRules.fieldOf(error)
}

/**
 * The editor's actions. [cancel] is Cancel and system back (it asks when there is unsaved text), [close] leaves at once
 * (the way back when there is nothing to edit); [keepDraft], [discard], [replace] and [dismissQuestion] answer the
 * questions. [saveAsNew] saves the form as a new entry when the entry being edited is gone.
 */
class LogbookEditorActions(
    val fields: (EntryFields) -> Unit = {},
    val save: () -> Unit = {},
    val cancel: () -> Unit = {},
    val close: () -> Unit = {},
    val keepDraft: () -> Unit = {},
    val discard: () -> Unit = {},
    val replace: () -> Unit = {},
    val dismissQuestion: () -> Unit = {},
    val saveAsNew: () -> Unit = {},
)

/** Pilot › Logbook › New entry or Edit entry: a full-screen form that keeps clear of the keyboard. */
@Composable
fun LogbookEditorScreen(ui: LogbookEditorUi, actions: LogbookEditorActions = LogbookEditorActions(), modifier: Modifier = Modifier) {
    val page = modifier.windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars))
    when (val phase = ui.phase) {
        EditorPhase.Loading -> EchelonPage(page) { SkeletonRows(rows = 5, label = "Opening the editor…") }
        is EditorPhase.Missing -> EchelonPage(page) {
            EmptyState(phase.message, title = phase.title, icon = EchelonIcons.Logbook, action = { SecondaryButton("Back to the Logbook", actions.close) })
        }
        EditorPhase.Ready -> EchelonPage(page) {
            PageSection(if (ui.editing) "Edit entry" else "New entry") {
                EditorForm(ui, actions)
            }
        }
    }
    EditorQuestionDialog(ui.question, actions)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorForm(ui: LogbookEditorUi, actions: LogbookEditorActions) {
    val c = Echelon.colors
    val f = ui.fields
    val errorAt = ui.errorField
    val colors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.accent, unfocusedBorderColor = c.line, focusedTextColor = c.text, unfocusedTextColor = c.text,
        errorBorderColor = c.danger, errorSupportingTextColor = c.danger, errorLabelColor = c.danger,
    )
    var picking by remember { mutableStateOf(false) }
    // The notes keep their own cursor; text set from outside (a loss, a recovered draft) puts it at the end.
    var notes by remember { mutableStateOf(TextFieldValue(f.body, TextRange(f.body.length))) }
    val shownNotes = if (notes.text == f.body) notes else TextFieldValue(f.body, TextRange(f.body.length))
    val notesFocus = remember { FocusRequester() }
    LaunchedEffect(ui.focusNotes) { if (ui.focusNotes) runCatching { notesFocus.requestFocus() } }

    ui.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.ok) }
    EchelonCard(gap = Spacing.md) {
        OutlinedTextField(
            f.title, { actions.fields(f.copy(title = LogbookEditorRules.clipTitle(it))) }, Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("Entry title") }, placeholder = { Text("Our first trip into low-sec") },
            isError = errorAt == EditorField.Title,
            supportingText = supporting(if (errorAt == EditorField.Title) ui.error else null, LogbookEditorRules.counter(f.title, LogbookEditorRules.TITLE_MAX)),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            colors = colors,
        )
        OutlinedTextField(
            shownNotes,
            { v ->
                val text = LogbookEditorRules.clipNotes(v.text)
                val end = text.length
                notes = if (text == v.text) v else TextFieldValue(text, TextRange(v.selection.start.coerceAtMost(end), v.selection.end.coerceAtMost(end)))
                if (text != f.body) actions.fields(f.copy(body = text))
            },
            Modifier.fillMaxWidth().focusRequester(notesFocus),
            minLines = 8, label = { Text("Private notes") }, placeholder = { Text("What happened? What did you learn?") },
            isError = errorAt == EditorField.Notes,
            supportingText = supporting(if (errorAt == EditorField.Notes) ui.error else null, LogbookEditorRules.counter(f.body, LogbookEditorRules.NOTES_MAX)),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            colors = colors,
        )
        FieldLabel("Pilot")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ui.pilots.forEach { p -> ChoiceChip(p, selected = f.pilot == p, onClick = { actions.fields(f.copy(pilot = p)) }) }
        }
        FieldError(ui.error.takeIf { errorAt == EditorField.Pilot })
        FieldLabel("Date")
        DateField(f.date, error = errorAt == EditorField.Date, onClick = { picking = true })
        FieldError(ui.error.takeIf { errorAt == EditorField.Date })
        FieldLabel("Focus")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            LogbookEditorRules.focusOptions(f.category).forEach { cat -> ChoiceChip(cat, selected = f.category == cat, onClick = { actions.fields(f.copy(category = cat)) }) }
        }
        FieldError(ui.error.takeIf { errorAt == EditorField.Focus })
        if (ui.error != null && errorAt == null) Text(ui.error, style = MaterialTheme.typography.bodyMedium, color = c.danger, modifier = Modifier.padding(top = Spacing.sm))
        if (ui.saveAsNew) {
            if (ui.error == null) Text(LogbookEditorRules.ENTRY_MISSING, style = MaterialTheme.typography.bodyMedium, color = c.warn, modifier = Modifier.padding(top = Spacing.sm))
            SecondaryButton("Save as new entry", actions.saveAsNew, Modifier.fillMaxWidth(), enabled = !ui.saving)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = Spacing.sm)) {
            PrimaryButton(if (ui.saving) "Saving…" else if (ui.editing) "Save changes" else "Save entry", actions.save, Modifier.weight(1f), enabled = !ui.saving)
            SecondaryButton("Cancel", actions.cancel, enabled = !ui.saving)
        }
    }
    if (picking) EntryDatePicker(f.date, onPick = { actions.fields(f.copy(date = it)); picking = false }, onDismiss = { picking = false })
}

/** A field's line under it: its error, else its counter near the limit. */
private fun supporting(error: String?, counter: String?): (@Composable () -> Unit)? {
    val text = error ?: counter ?: return null
    val line: @Composable () -> Unit = { Text(text) }
    return line
}

@Composable
private fun FieldLabel(text: String) = Text(text, style = Echelon.type.label, color = Echelon.colors.textMuted, modifier = Modifier.padding(top = Spacing.xs))

@Composable
private fun FieldError(text: String?) {
    if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, color = Echelon.colors.danger)
}

/** The entry's date as a field that opens the date picker. */
@Composable
private fun DateField(date: String, error: Boolean, onClick: () -> Unit) {
    val c = Echelon.colors
    val shape = RoundedCornerShape(Radii.control)
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = Spacing.touch).border(1.dp, if (error) c.danger else c.line, shape)
            .clickable(onClickLabel = "Pick the entry's date", role = Role.Button, onClick = onClick).padding(horizontal = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(date.ifEmpty { "Pick a date" }, style = Echelon.type.num, color = if (date.isEmpty()) c.textFaint else c.text, modifier = Modifier.weight(1f))
        Icon(EchelonIcons.Calendar, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(20.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EntryDatePicker(date: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = LogbookEditorRules.pickerMillis(date))
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton({ state.selectedDateMillis?.let { onPick(LogbookEditorRules.pickedDate(it)) } ?: onDismiss() }) { Text("OK") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    ) { DatePicker(state) }
}

@Composable
private fun EditorQuestionDialog(question: EditorQuestion?, actions: LogbookEditorActions) {
    val c = Echelon.colors
    when (question) {
        null -> Unit
        is EditorQuestion.Replace -> AlertDialog(
            onDismissRequest = actions.keepDraft,
            title = { Text(question.text) },
            text = { Text("Your draft isn't saved in the Logbook yet. Keep it to finish it first.") },
            confirmButton = { TextButton(actions.replace) { Text("Replace", color = c.danger) } },
            dismissButton = { TextButton(actions.keepDraft) { Text("Keep draft") } },
            containerColor = c.surface2, titleContentColor = c.text, textContentColor = c.textMuted,
        )
        EditorQuestion.Leave -> AlertDialog(
            onDismissRequest = actions.dismissQuestion,
            title = { Text("Keep this draft?") },
            text = { Text("It isn't saved in the Logbook yet. Keep the draft on this phone to finish it later, or discard it.") },
            confirmButton = { TextButton(actions.keepDraft) { Text("Keep draft") } },
            dismissButton = { TextButton(actions.discard) { Text("Discard", color = c.danger) } },
            containerColor = c.surface2, titleContentColor = c.text, textContentColor = c.textMuted,
        )
    }
}
