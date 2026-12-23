package io.github.grapedjuice.ytmrs.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import io.github.grapedjuice.ytmrs.MainActivity
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.PlayingNow
import io.github.grapedjuice.ytmrs.player.PlayingNowStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import io.github.grapedjuice.ytmrs.player.R as PlayerR

/**
 * The home screen widgets: the song with its cover, tinted from it, and the buttons to control
 * it. The two kinds are one widget that starts out in two sizes ([WidgetLook]). The launcher
 * keeps both by class name.
 */
abstract class MusicWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = redraw(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle?) = redraw(context)

    /** Draws while the broadcast is held open, so the process is not ended half way. */
    private fun redraw(context: Context) {
        val pending = goAsync()
        Widgets.refresh(context).invokeOnCompletion { pending.finish() }
    }
}

/** 4 x 1: cover, title and artist, Play and Next, and how far the song is. */
class StripWidget : MusicWidget()

/** 4 x 2: a larger cover with the title, artist and album, and Like, Previous, Play and Next. */
class CardWidget : MusicWidget()

/** Draws the widgets on the home screen, and follows the song for them while it plays. */
internal object Widgets {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var drawing: Job? = null
    private var following: Job? = null

    /**
     * Draws every widget there is with what plays now. Called on the main thread whenever that
     * changes; with no widget on the home screen it costs one question to the system. The job
     * is done once they are drawn.
     */
    fun refresh(context: Context): Job {
        val app = context.applicationContext
        // Only the last of several changes needs drawing.
        drawing?.cancel()
        following?.cancel()
        val job = scope.launch {
            val widgets = placed(app)
            if (widgets.isNotEmpty()) draw(app, widgets)
        }
        drawing = job
        following = scope.launch {
            job.join()
            follow(app, placed(app))
        }
        return job
    }

    private fun placed(context: Context): List<Pair<Int, Boolean>> {
        val manager = AppWidgetManager.getInstance(context) ?: return emptyList()
        return listOf(StripWidget::class.java to false, CardWidget::class.java to true)
            .flatMap { (kind, card) -> manager.getAppWidgetIds(ComponentName(context, kind)).map { it to card } }
    }

    /** Draws [widgets] (each with whether it was picked as the card): at once, then again when the cover had to be loaded. */
    private suspend fun draw(context: Context, widgets: List<Pair<Int, Boolean>>) {
        val store = PlayingNowStore.get(context)
        val now = store.read()
        val url = now?.cover
        val ready = WidgetArts.ready(url)
        // The new song's words show at once; the cover before it stays until its own is there.
        push(context, widgets, now, ready ?: WidgetArts.meanwhile(url))
        if (url == null || ready != null) return
        val art = WidgetArts.load(context, url)
        push(context, widgets, store.now.value ?: now, art)
    }

    private fun push(context: Context, widgets: List<Pair<Int, Boolean>>, now: PlayingNow?, art: WidgetArt?) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        for ((id, card) in widgets) manager.updateAppWidget(id, if (now == null) empty(context) else views(context, now, art, look(context, manager, id, card)))
    }

    /** The look for the size the launcher gives the widget in the way the phone is held now. */
    private fun look(context: Context, manager: AppWidgetManager, id: Int, card: Boolean): WidgetLook {
        val options = manager.getAppWidgetOptions(id)
        val wide = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        return WidgetLook.of(
            options.getInt(if (wide) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),
            options.getInt(if (wide) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT),
            card,
        )
    }

    /** Nothing has played yet: the app's name, and a tap opens it. */
    private fun empty(context: Context): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_empty).apply { setOnClickPendingIntent(android.R.id.background, open(context)) }

    private fun views(context: Context, now: PlayingNow, art: WidgetArt?, look: WidgetLook): RemoteViews {
        val colors = art?.colors ?: WidgetColors.plain
        val v = RemoteViews(context.packageName, if (look.card) R.layout.widget_card else R.layout.widget_strip)
        v.setInt(R.id.widget_back, "setColorFilter", colors.back)
        v.setOnClickPendingIntent(android.R.id.background, open(context))
        if (art != null) v.setImageViewBitmap(R.id.widget_cover, if (look.card) art.card else art.strip) else v.setImageViewResource(R.id.widget_cover, R.drawable.widget_no_cover)
        v.setTextViewText(R.id.widget_title, now.title)
        v.setTextViewText(R.id.widget_artist, now.artist)
        v.setViewVisibility(R.id.widget_artist, if (now.artist.isEmpty()) View.GONE else View.VISIBLE)

        v.setInt(R.id.widget_play_back, "setColorFilter", colors.accent)
        v.setInt(R.id.widget_play_icon, "setColorFilter", colors.onAccent)
        v.setImageViewResource(R.id.widget_play_icon, if (now.playing) R.drawable.widget_pause else R.drawable.widget_play)
        v.setContentDescription(R.id.widget_play, context.getString(if (now.playing) R.string.pause else R.string.play))
        v.setOnClickPendingIntent(R.id.widget_play, WidgetCommands.press(context, WidgetCommand.Toggle))

        v.setViewVisibility(R.id.widget_next, if (look.next) View.VISIBLE else View.GONE)
        v.setInt(R.id.widget_next_icon, "setImageAlpha", if (now.hasNext) 255 else 90)
        v.setOnClickPendingIntent(R.id.widget_next, WidgetCommands.press(context, WidgetCommand.Next))

        if (look.card) {
            v.setTextViewText(R.id.widget_album, now.album)
            v.setViewVisibility(R.id.widget_album, if (now.album.isEmpty()) View.GONE else View.VISIBLE)
            v.setOnClickPendingIntent(R.id.widget_previous, WidgetCommands.press(context, WidgetCommand.Previous))
            v.setViewVisibility(R.id.widget_like, if (look.like) View.VISIBLE else View.GONE)
            v.setImageViewResource(R.id.widget_like_icon, if (now.liked) PlayerR.drawable.ic_ctl_like_on else PlayerR.drawable.ic_ctl_like)
            v.setInt(R.id.widget_like_icon, "setColorFilter", if (now.liked) colors.accent else Color.WHITE)
            v.setContentDescription(R.id.widget_like, context.getString(if (now.liked) PlayerR.string.ctl_unlike else PlayerR.string.ctl_like))
            v.setOnClickPendingIntent(R.id.widget_like, WidgetCommands.press(context, if (now.liked) WidgetCommand.Unlike else WidgetCommand.Like))
        } else {
            v.setInt(R.id.widget_progress, "setColorFilter", colors.accent)
            v.setInt(R.id.widget_progress, "setImageLevel", level(now))
        }
        return v
    }

    /** How far the song is, in the 10000 steps a clipped drawable has. */
    private fun level(now: PlayingNow): Int = (now.progress(SystemClock.elapsedRealtime()) * 10_000).toInt()

    /** Moves the strips' line while the song plays and the screen is on. Runs until the music stops or something else changes ([refresh]). */
    private suspend fun follow(context: Context, widgets: List<Pair<Int, Boolean>>) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val strips = widgets.filter { (id, card) -> !look(context, manager, id, card).card }.map { it.first }.toIntArray()
        val power = context.getSystemService(PowerManager::class.java) ?: return
        val store = PlayingNowStore.get(context)
        if (strips.isEmpty()) return
        while (true) {
            val now = store.now.value ?: return
            if (!now.moving || now.durationMs <= 0) return
            delay(FOLLOW_MS)
            if (!power.isInteractive) continue
            val line = RemoteViews(context.packageName, R.layout.widget_strip)
            line.setInt(R.id.widget_progress, "setImageLevel", level(store.now.value ?: return))
            manager.partiallyUpdateAppWidget(strips, line)
        }
    }

    private fun open(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0,
        // As its icon opens it.
        Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private const val FOLLOW_MS = 5_000L
}
