package com.echelon.eve.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.echelon.eve.ui.motion.NoEntrance
import com.echelon.eve.ui.motion.entrance
import com.echelon.eve.ui.theme.Layout

// The page rhythm (Layout in ui/theme/Tokens.kt). A page is a scrolling column of sections [Layout.sectionGap] apart;
// a section is its header, [Layout.headerGap], then blocks [Layout.blockGap] apart. One spacedBy over a whole page
// can't give both a wide gap between sections and a tight one under a header, so pages are built from PageSections.

/**
 * A screen's frame: a scrolling column with the gutter, [Layout.pageTop] on top and [Layout.pageBottom] at the end.
 * Its children sit [gap] apart: [Layout.sectionGap] when they are [PageSection]s. Pages that still list their blocks
 * directly (FlyPage, PlanPage, CorpPage until each screen moves to sections) pass [Layout.blockGap], and their
 * SectionHeaders bring the extra space above themselves. Never adds the navigation bar at the bottom: the shell's
 * Scaffold already pads for the bottom bar and the system bars. It only keeps clear of a navigation bar on the side
 * (three-button navigation in landscape). Paparazzi's tall pages pass scroll = false.
 */
@Composable
fun EchelonPage(modifier: Modifier = Modifier, scroll: Boolean = true, gap: Dp = Layout.sectionGap, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxSize().then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
            .padding(start = Layout.gutter, end = Layout.gutter, top = Layout.pageTop, bottom = Layout.pageBottom),
        verticalArrangement = Arrangement.spacedBy(gap),
        content = content,
    )
}

/**
 * One section of an [EchelonPage]: an optional one-line header ([title], [count] on the right, an [action]), then its
 * blocks [Layout.blockGap] apart. The section enters as one piece in the page's staggered entrance (its cards don't
 * stagger on their own), so a long page plays at most a handful of entrances.
 */
@Composable
fun PageSection(
    title: String? = null,
    modifier: Modifier = Modifier,
    count: Int? = null,
    trailing: String? = null,
    action: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.entrance().fillMaxWidth()) {
        if (title != null) {
            SectionHeaderBar(title, count = count, trailing = trailing, action = action)
            Spacer(Modifier.height(Layout.headerGap))
        }
        NoEntrance {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Layout.blockGap), content = content)
        }
    }
}
