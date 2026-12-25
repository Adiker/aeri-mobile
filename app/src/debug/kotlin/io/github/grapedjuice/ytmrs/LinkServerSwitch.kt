package io.github.grapedjuice.ytmrs

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.grapedjuice.ytmrs.player.YtmServices

/**
 * Debug builds only: has Aeri Link go through another server, kept until it is told otherwise;
 * without `url` it is Aeri's own again. An emulator finds the developer's computer at 10.0.2.2:
 *
 * ```
 * adb shell am broadcast -a io.github.grapedjuice.ytmrs.LINK_SERVER -p io.github.grapedjuice.ytmrs [--es url ws://10.0.2.2:8788]
 * ```
 */
class LinkServerSwitch : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val url = intent.getStringExtra("url")
        if (url == null || url.startsWith("ws://") || url.startsWith("wss://")) YtmServices.get(context).link.useServer(url)
    }
}
