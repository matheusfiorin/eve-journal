package com.echelon.eve.fly.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.core.data.PilotTitle
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.ScreenContext
import com.echelon.eve.nav.rememberPilotTitle
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.Portrait
import com.echelon.eve.ui.components.Tag
import com.echelon.eve.ui.components.Tone
import com.echelon.eve.ui.theme.Dimens
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.PilotColors
import com.echelon.eve.ui.theme.Spacing

/**
 * The Pilot tab's top (the profile's hub card, nav.SubScreen.card): who is flying, with the title the website shows,
 * read from the skills the app already holds (nav.rememberPilotTitle, the profile's own source). A tap opens the profile.
 */
@Composable
internal fun ProfileHubCard(ctx: ScreenContext, onOpen: () -> Unit) {
    val pilots = LocalAppContainer.current?.pilots?.pilots?.collectAsStateWithLifecycle()?.value
    val state = ctx.pilot?.let { p -> pilots?.firstOrNull { it.pilot == p } }
    PilotIdentityCard(ctx.pilot, rememberPilotTitle(state), onOpen)
}

/**
 * Who is flying, as a card: their [Portrait] (ringed in the pilot's colour, as in every list), the name and, once it is
 * known, the pilot's title in the accent tag the profile uses. While the title loads, or when there is none, the name
 * stands alone: no placeholder. The whole card opens the profile.
 */
@Composable
fun PilotIdentityCard(pilot: Pilot?, title: PilotTitle, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val c = Echelon.colors
    EchelonCard(modifier.fillMaxWidth(), onClick = onOpen, onClickLabel = "Open the pilot profile") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Portrait(pilot?.id, PilotColors.of(pilot?.id), size = 48.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(pilot?.displayName ?: "No pilot", style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                (title as? PilotTitle.Known)?.let { Tag(it.title, tone = Tone.Accent) }
            }
            Icon(EchelonIcons.Chevron, null, Modifier.size(Dimens.iconSmall), tint = c.textFaint)
        }
    }
}
