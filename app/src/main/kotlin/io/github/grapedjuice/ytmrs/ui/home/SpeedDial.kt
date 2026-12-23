package io.github.grapedjuice.ytmrs.ui.home

import io.github.grapedjuice.ytmrs.player.PlaySource
import io.github.grapedjuice.ytmrs.player.SourceKind
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Track
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.unit.em
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.ui.Bone
import io.github.grapedjuice.ytmrs.ui.Cover
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.LocalListedId
import io.github.grapedjuice.ytmrs.ui.SectionTitle
import io.github.grapedjuice.ytmrs.ui.Ytm
import io.github.grapedjuice.ytmrs.ui.windowWidth

/** The feed's first songs, as the speed dial. More opens the rest of them. */
internal val speedDialSection = HomeSection { feed ->
    val layout = feed.layout ?: return@HomeSection
    val state = feed.state
    val player = feed.player
    val menu = feed.menu
    if (layout.dial.isNotEmpty()) {
        val m = feed.next()
        val top = feed.headingTop()
        val more = layout.dialShelf?.let { moreOf(it, feed.ui) }
        item(key = "title/dial", contentType = "title") { SectionTitle(stringResource(R.string.speed_dial), m.padding(top = top, bottom = 10.dp), trailing = more) }
        item(key = "dial") {
            val source = PlaySource(SourceKind.Songs, stringResource(R.string.speed_dial))
            Box(m) {
                SpeedDial(
                    layout.dial, state.mediaId, onPlay = player::play, onLongPress = menu,
                    onShuffle = { player.playAll(layout.dial.shuffled(), source) },
                )
            }
        }
    }
}

/** A 3 x 3 grid of the feed's first songs; the last tile shuffles them. */
@Composable
private fun SpeedDial(tracks: List<Track>, playing: String?, onPlay: (Track) -> Unit, onLongPress: (Track) -> Unit, onShuffle: () -> Unit) {
    val listed = LocalListedId.current
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in 0 until 3) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (col in 0 until 3) {
                    val i = row * 3 + col
                    val tile = Modifier.weight(1f).aspectRatio(1f)
                    when {
                        i < tracks.size && i < 8 -> DialTile(tracks[i], tracks[i].id == playing || tracks[i].id == listed, tile, { onLongPress(tracks[i]) }) { onPlay(tracks[i]) }
                        i == 8 -> ShuffleTile(tile, onShuffle)
                        else -> Spacer(tile)
                    }
                }
            }
        }
    }
}

/** The grid while Home loads. */
@Composable
internal fun DialBones() {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(3) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) { Bone(Modifier.weight(1f).aspectRatio(1f), Ytm.corners.card(20)) }
            }
        }
    }
}

/**
 * The shade under a speed dial title: clear down to 45% of the tile, then easing in to 75%
 * black at the bottom. The ease (smoothstep, in 12 steps) starts flat, so no edge shows where
 * the shade begins, even on a white cover.
 */
private val DialScrim: Brush = run {
    val start = 0.45f
    val steps = 12
    val stops = Array(steps + 1) { i ->
        val t = i / steps.toFloat()
        val eased = t * t * (3f - 2f * t)
        (start + (1f - start) * t) to Color.Black.copy(alpha = 0.75f * eased)
    }
    Brush.verticalGradient(0f to Color.Transparent, *stops)
}

@Composable
private fun DialTile(t: Track, playing: Boolean, modifier: Modifier, onLongPress: () -> Unit, onClick: () -> Unit) {
    val shape = Ytm.corners.card(20)
    Box(modifier.clip(shape).combinedClickable(onLongClick = onLongPress, onClick = onClick)) {
        Cover(t.thumbs, (windowWidth() - 48.dp) / 3, Modifier.fillMaxSize(), shape)
        Box(Modifier.fillMaxSize().background(DialScrim))
        Text(
            t.title,
            color = if (playing) Ytm.accentOnDark else Color.White,
            fontSize = 12.5.sp,
            lineHeight = 1.15.em,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, end = 8.dp, bottom = 9.dp),
        )
    }
}

@Composable
private fun ShuffleTile(modifier: Modifier, onClick: () -> Unit) {
    val shape = Ytm.corners.card(20)
    Box(
        modifier.clip(shape).background(Ytm.accentSoft).border(1.dp, Ytm.line, shape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Shuffle, contentDescription = null, tint = Ytm.accent, modifier = Modifier.padding(bottom = 14.dp).size(30.dp))
        Text(
            stringResource(R.string.shuffle_all), color = Ytm.text.copy(alpha = 0.9f), fontSize = 12.5.sp, lineHeight = 1.15.em,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 9.dp),
        )
    }
}
