package io.github.grapedjuice.ytmrs.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R

/**
 * A page or list with nothing in it: a faint [icon], one sentence, and, where there is something
 * to do about it, one button ([action]).
 */
@Composable
internal fun EmptyPage(icon: ImageVector, text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = Ytm.faint, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(12.dp))
        Text(text, color = Ytm.dim, style = lines(15.sp, FontWeight.Normal), textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 320.dp))
        if (action != null) {
            Spacer(Modifier.height(14.dp))
            // Drawn 44 tall (taller with large text), tapped in 48; the press shows on the drawn pill only.
            val press = remember { MutableInteractionSource() }
            Box(
                Modifier.minTouchTarget().clickable(interactionSource = press, indication = null, role = Role.Button, onClick = onAction),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.heightIn(min = 44.dp).clip(Ytm.corners.button(22)).background(Ytm.accent).indication(press, LocalIndication.current)
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(action, color = Ytm.onAccent, style = tight(15.sp, FontWeight.ExtraBold), maxLines = 1)
                }
            }
        }
    }
}

/** An [EmptyPage] for where songs go once they are found: its button opens Search (none offline, where Search finds nothing). */
@Composable
internal fun NoSongs(icon: ImageVector, text: String) {
    val ui = LocalUi.current
    val online by ui.offline.online.collectAsState()
    EmptyPage(icon, text, action = if (online) stringResource(R.string.find_music) else null) { ui.nav.select(Tab.Search) }
}
