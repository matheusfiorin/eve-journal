package com.echelon.eve.plan

import com.echelon.eve.ui.components.EchelonPage
import com.echelon.eve.ui.theme.Layout
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.echelon.eve.ui.theme.Echelon
import androidx.compose.ui.Modifier
import kotlinx.serialization.Serializable

/** A solar system as the Plan adapters in android/js/plan return it. */
@Serializable data class Sys(val id: Long, val name: String, val sec: Double, val region: Long)

/**
 * A Plan screen's frame: an [EchelonPage] whose blocks sit [Layout.blockGap] apart, until each screen is built from
 * PageSections (Paparazzi's tall pages pass scroll = false).
 */
@Composable
fun PlanPage(modifier: Modifier = Modifier, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) =
    EchelonPage(modifier, scroll, gap = Layout.blockGap, content = content)

/** A label over a long value (a station name, a sentence): for facts too wide for a KeyValueRow. */
@Composable
fun Fact(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = Echelon.type.label, color = Echelon.colors.textMuted)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = Echelon.colors.text)
    }
}
