package io.github.grapedjuice.ytmrs.player.link

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import io.github.grapedjuice.ytmrs.innertube.scrobble.Credentials
import io.github.grapedjuice.ytmrs.innertube.scrobble.Stored
import io.github.grapedjuice.ytmrs.link.LinkAddress
import io.github.grapedjuice.ytmrs.link.LinkCaps
import io.github.grapedjuice.ytmrs.link.LinkConnection
import io.github.grapedjuice.ytmrs.link.LinkException
import io.github.grapedjuice.ytmrs.link.LinkFail
import io.github.grapedjuice.ytmrs.link.LinkHello
import io.github.grapedjuice.ytmrs.link.LinkIn
import io.github.grapedjuice.ytmrs.link.LinkPairing
import io.github.grapedjuice.ytmrs.link.LinkWire
import io.github.grapedjuice.ytmrs.link.Paired
import io.github.grapedjuice.ytmrs.link.SocketMaker
import io.github.grapedjuice.ytmrs.player.readUntilKnown
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.Socket

/** How the phone stands with a paired computer. */
data class ComputerState(
    val computer: Computer,
    /** Connected: both have proven who they are. */
    val on: Boolean = false,
    /** Trying to connect now. */
    val trying: Boolean = false,
    /** Why the last try came to nothing. */
    val trouble: LinkFail? = null,
    /** What both can do ([LinkCaps], and the kinds that sync). Empty while not connected. */
    val caps: Set<String> = emptySet(),
)

/** What the app shows about Aeri Link. */
data class LinkNow(
    /** The saved computers are read. */
    val ready: Boolean = false,
    val computers: List<ComputerState> = emptyList(),
) {
    fun of(id: String?): ComputerState? = computers.firstOrNull { it.computer.id == id }
}

/**
 * Aeri Link: the phone's connection to Aeri on the computers it is paired with, straight over
 * the home network and encrypted. It is up while the app is in view, on Wi-Fi or a cable, with a
 * computer paired; it goes a minute after the app does, and at once with the Wi-Fi. Otherwise
 * nothing runs: no search, no socket, no network watch. Lives in the services, outliving the
 * screen; everything here runs on the main thread, and the work of a connection off it.
 */
class LinkSession internal constructor(context: Context, vault: Credentials, private val version: String) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val store = LinkStore(app, vault)
    private val discovery = LinkDiscovery(app, scope)

    /** Whether this Android has the cipher it needs (9 and later). Without it none of this is shown. */
    val available: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    private val _now = MutableStateFlow(LinkNow())
    val now: StateFlow<LinkNow> = _now.asStateFlow()

    /** The computers on the network that take phones, paired or not. The search runs only while this is followed. */
    val found: StateFlow<List<FoundComputer>> get() = discovery.found

    /** The paired computers with their keys, in the order they were paired. */
    private var kept: List<Kept> = emptyList()
    private var read = false
    private val reading = Mutex()
    private var phone: String? = null
    private val lines = LinkedHashMap<String, Line>()

    // ------------------------------------------------------------------ when it is up

    /** The app is in view, or was within the last minute. */
    private var awake = false
    private var sleep: Job? = null

    /** The app came into view, or left it. */
    fun inFront(on: Boolean) {
        if (!available) return
        sleep?.cancel()
        if (on) {
            awake = true
            scope.launch {
                read()
                follow()
                // Those given up on are tried again.
                lines.values.forEach { it.wake() }
            }
        } else {
            sleep = scope.launch {
                delay(LINGER_MS)
                awake = false
                follow()
            }
        }
    }

    /** Tries to connect again now, to the computers that are not: a list of them is being looked at. */
    fun look() {
        scope.launch {
            read()
            lines.values.forEach { it.wake() }
        }
    }

    /** Reads what is kept, once. When the Keystore fails, the next time in view tries again. */
    private suspend fun read() = reading.withLock {
        if (read || !available) return@withLock
        val saved = withContext(disk) {
            var list: List<Kept>? = null
            readUntilKnown {
                when (val s = store.computers()) {
                    Stored.Unreadable -> false
                    Stored.None -> true.also { list = emptyList() }
                    is Stored.Found -> true.also { list = s.value }
                }
            }
            list
        } ?: return@withLock
        read = true
        kept = saved
        _now.value = LinkNow(ready = true, computers = saved.map { ComputerState(it.computer) })
    }

    private var watching = false
    private val networks = LinkedHashSet<Network>()

    private val watch = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (!watching) return
            networks += network
            follow()
        }

        override fun onLost(network: Network) {
            networks -= network
            follow()
        }
    }

    /** Starts and ends what the moment asks for. */
    private fun follow() {
        val wanted = awake && kept.isNotEmpty()
        if (wanted != watching) watchNetworks(wanted)
        for (id in lines.keys - kept.map { it.computer.id }.toSet()) lines.remove(id)?.follow(null)
        val network = networks.lastOrNull()
        for (k in kept) {
            val line = lines[k.computer.id] ?: if (network == null) continue else Line(k.computer.id).also { lines[it.id] = it }
            line.follow(network)
        }
    }

    /** Wi-Fi and cable only: a computer at home is never on the other side of mobile data. */
    private fun watchNetworks(on: Boolean) {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return
        networks.clear()
        try {
            if (on) {
                val request = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                    .build()
                cm.registerNetworkCallback(request, watch, main)
            } else {
                cm.unregisterNetworkCallback(watch)
            }
            watching = on
        } catch (_: RuntimeException) {
            // Too many callbacks already: tried again the next time in view.
            watching = false
        }
    }

    /** The network they are on, when they are not followed yet: the first computer is being paired. */
    private fun homeNetwork(): Network? {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return null
        @Suppress("DEPRECATION")
        return cm.allNetworks.firstOrNull { n ->
            val c = cm.getNetworkCapabilities(n) ?: return@firstOrNull false
            !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        }
    }

    /** A socket on [network] itself, so a VPN on the phone doesn't take it elsewhere. */
    private fun sockets(network: Network?) = SocketMaker {
        Socket().also {
            try {
                network?.bindSocket(it)
            } catch (_: IOException) {
                // Not allowed under some VPNs: it goes the way everything does.
            }
        }
    }

    // ------------------------------------------------------------------ pairing

    /**
     * Pairs with the computer at [address], which shows [code]. Once it is kept, the phone
     * connects. Throws [LinkException].
     */
    suspend fun pair(address: LinkAddress, code: String): Computer = withContext(Dispatchers.Main.immediate) {
        read()
        // Nothing is written over a list that could not be read.
        if (!read) throw LinkException(LinkFail.NotSaved)
        val paired: Paired = LinkPairing.pair(sockets(networks.lastOrNull() ?: homeNetwork()), address, phoneId(), phoneName(), code)
        Log.i(TAG, "link: paired with ${paired.id}")
        val computer = Computer(paired.id, paired.name, address, System.currentTimeMillis(), kept.firstOrNull { it.computer.id == paired.id }?.computer?.shareSources ?: false)
        // Paired it is, even if whoever asked is gone by now.
        val saved = withContext(NonCancellable) { keep(kept.filter { it.computer.id != paired.id } + Kept(computer, paired.key)) }
        // Paired again, its old connection was made with the old key.
        lines[paired.id]?.restart()
        follow()
        if (!saved) throw LinkException(LinkFail.NotSaved)
        computer
    }

    /** Forgets the computer [id]: its key goes, and its connection. */
    fun forget(id: String) {
        scope.launch {
            keep(kept.filter { it.computer.id != id })
            follow()
        }
    }

    /** Changes what is kept of the computer [id], and saves it. */
    private fun edit(id: String, change: (Computer) -> Computer) {
        val old = kept.firstOrNull { it.computer.id == id } ?: return
        val new = change(old.computer)
        if (new == old.computer) return
        scope.launch { keep(kept.map { if (it.computer.id == id) Kept(new, it.key) else it }) }
    }

    /** False when it could not be saved: it then holds until the app is closed. */
    private suspend fun keep(list: List<Kept>): Boolean {
        kept = list
        _now.update { now -> now.copy(computers = list.map { k -> now.of(k.computer.id)?.copy(computer = k.computer) ?: ComputerState(k.computer) }) }
        return withContext(disk) { store.save(list) }
    }

    private suspend fun phoneId(): String = phone ?: withContext(disk) { store.phoneId() }.also { phone = it }

    /** What a computer calls this phone: the name its owner gave it, else its model. */
    private fun phoneName(): String =
        LinkWire.name(Settings.Global.getString(app.contentResolver, Settings.Global.DEVICE_NAME), Build.MODEL ?: "Android")

    // ------------------------------------------------------------------ one computer

    /** The connection to one paired computer: it comes up, is kept up, and comes back when it is lost. */
    private inner class Line(val id: String) {
        private var job: Job? = null
        private var network: Network? = null
        private val again = Channel<Unit>(Channel.CONFLATED)

        /** Between two tries. */
        private var waiting = false
        private val state: ComputerState? get() = _now.value.of(id)

        private fun show(change: (ComputerState) -> ComputerState) = _now.update { now ->
            now.copy(computers = now.computers.map { if (it.computer.id == id) change(it) else it })
        }

        /** It is to be up over [on], or not at all (null). */
        fun follow(on: Network?) {
            if (on != null && job != null && network in networks) return
            start(on)
        }

        /** Ends the connection for a new one, made with what is kept now. */
        fun restart() = start(network)

        private fun start(on: Network?) {
            val before = job
            before?.cancel()
            network = on
            job = if (on == null) null else scope.launch {
                // What it shows as it ends must not come after what this one shows.
                before?.join()
                stay(on)
            }
        }

        /** Tries again now, if it is waiting to. */
        fun wake() {
            if (waiting) again.trySend(Unit)
        }

        private suspend fun stay(on: Network) {
            var tries = 0
            // A search costs more than a try: it is for the first one, and when asked.
            var look = true
            while (true) {
                val since = SystemClock.elapsedRealtime()
                val was = once(on, look)
                if (was && SystemClock.elapsedRealtime() - since > STEADY_MS) tries = 0
                // One that says it does not know this phone will say so again.
                val wait = if (state?.trouble == LinkFail.Unpaired) null else LinkRetries.after(tries)
                val asked = woken(wait)
                tries = if (asked) 0 else tries + 1
                look = asked
            }
        }

        /** Waits [ms], or without end (null), for the next try: whether it was asked for. */
        private suspend fun woken(ms: Long?): Boolean {
            again.tryReceive()
            waiting = true
            return try {
                if (ms == null) {
                    again.receive()
                    true
                } else {
                    withTimeoutOrNull(ms) { again.receive() } != null
                }
            } finally {
                waiting = false
            }
        }

        /** One connection, from the first try to its end. False when there was none. */
        private suspend fun once(on: Network, look: Boolean): Boolean {
            show { it.copy(trying = true) }
            val c = try {
                connect(on, look)
            } catch (e: LinkException) {
                Log.i(TAG, "link: no connection to $id: ${e.why}")
                show { it.copy(trying = false, trouble = e.why) }
                return false
            } finally {
                show { it.copy(trying = false) }
            }
            try {
                serve(c)
            } finally {
                c.close()
                show { it.copy(on = false, caps = emptySet()) }
            }
            return true
        }

        /** Where it last was, and then, if [look], where it says it is. */
        private suspend fun connect(on: Network, look: Boolean): LinkConnection {
            val last = kept.firstOrNull { it.computer.id == id }?.computer?.address ?: throw LinkException(LinkFail.Unreachable)
            val first = try {
                return open(on, last)
            } catch (e: LinkException) {
                e
            }
            if (!look) throw first
            val at = withTimeoutOrNull(LOOK_MS) { discovery.found.mapNotNull { l -> l.firstOrNull { it.id == id } }.first() }?.address
            if (at == null || at == last) throw first
            return open(on, at).also { edit(id) { c -> c.copy(address = at) } }
        }

        private suspend fun open(on: Network, address: LinkAddress): LinkConnection {
            val k = kept.firstOrNull { it.computer.id == id } ?: throw LinkException(LinkFail.Unreachable)
            val hello = LinkHello("mobile", version, phoneName(), System.currentTimeMillis(), offers(k.computer))
            return LinkConnection.open(sockets(on), address, phoneId(), Paired(id, k.computer.name, k.key), hello = hello)
        }

        /** Runs the session until it ends. */
        private suspend fun serve(c: LinkConnection) = coroutineScope {
            val k = kept.firstOrNull { it.computer.id == id } ?: return@coroutineScope
            val both = c.hello.caps intersect offers(k.computer)
            Log.i(TAG, "link: connected to $id, ${both.sorted()}")
            show { it.copy(on = true, trouble = null, caps = both) }
            edit(id) { it.copy(name = LinkWire.name(c.hello.name, it.name)) }
            val inbox = Channel<LinkIn>(INBOX)
            launch {
                val why = c.run { inbox.trySendBlocking(it) }
                Log.i(TAG, "link: the connection to $id ended: $why")
                inbox.close()
            }
            try {
                for (m in inbox) hear(m)
            } finally {
                // The connection's thread may be waiting for room in it.
                inbox.cancel()
            }
        }

        /** Nothing is offered yet, so nothing is said that matters. */
        private fun hear(m: LinkIn) = Unit
    }

    /** What the phone offers [computer]. */
    private fun offers(computer: Computer): Set<String> = emptySet()

    private companion object {
        const val TAG = "aeri"

        /** How long the connection stays after the app has left the screen. */
        const val LINGER_MS = 60_000L

        /** How long a computer that is not where it was is looked for. */
        const val LOOK_MS = 10_000L

        /** A connection that lasted this long was a good one: the waits start over. */
        const val STEADY_MS = 10_000L

        /** Messages taken off the network ahead of the main thread. */
        const val INBOX = 64
    }
}
