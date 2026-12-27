package com.enigma.farsilandtv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import io.github.georgexie2333.usque.NativeEngine
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Isolated native process. Starting/binding settings never loads the engine or connects. */
class UsqueVpnService : VpnService() {
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private val clients = LinkedHashSet<Messenger>()
    private val networks by lazy { getSystemService(ConnectivityManager::class.java) }
    private val identity by lazy { UsqueIdentity(this) }
    private val generation = AtomicLong(1)
    private val networkLock = Any()
    private var networkProperties = ""
    @Volatile private var underlying: Network? = null
    @Volatile private var cancelled = false
    @Volatile private var active = false
    @Volatile private var destroyed = false
    @Volatile private var engineLoaded = false
    @Volatile private var request: HttpURLConnection? = null
    private var tunnel: ParcelFileDescriptor? = null
    private var publicState = Bundle().apply { putString("phase", "off") }
    private var session = ""
    private var started = 0L
    private val control = Messenger(Handler(Looper.getMainLooper()) { message ->
        when (message.what) {
            UsqueControl.REGISTER -> message.replyTo?.let { clients.add(it); send(it) }
            UsqueControl.TEST -> if (active && publicState.getString("phase") == "on") worker.execute { verifyReport() }
            UsqueControl.PLAYBACK -> { publicState.putBoolean("playback", true); publish() }
        }; true
    })
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refreshNetwork()
        override fun onLost(network: Network) = refreshNetwork()
        override fun onLinkPropertiesChanged(network: Network, properties: android.net.LinkProperties) = refreshNetwork()
    }
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Amin Player Usque", NotificationManager.IMPORTANCE_LOW))
        networks.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(), callback)
        refreshNetwork()
    }
    override fun onBind(intent: Intent): IBinder? = if (intent.action == UsqueControl.BIND) control.binder else super.onBind(intent)
    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        if (intent?.action == DISCONNECT) { stopRequested(); return START_NOT_STICKY }
        if (intent?.action != CONNECT || active) return START_NOT_STICKY
        active = true
        cancelled = false
        session = UUID.randomUUID().toString()
        started = SystemClock.elapsedRealtime()
        publicState = Bundle().apply { putString("session", session); putString("phase", "connecting"); putLong("startedElapsed", started) }
        state("connecting", "STARTING")
        startForeground(NOTIFICATION, notification())
        val accepted = intent.getBooleanExtra("terms", false)
        worker.execute { connect(accepted) }
        return START_NOT_STICKY
    }
    private fun connect(terms: Boolean) {
        var secret: ByteArray? = null
        try {
            requireActive()
            check(UsqueProfile.supported()) { "UNSUPPORTED" }
            check(prepare(this) == null) { "ANDROID_PERMISSION" }
            check(NativeEngine.available()) { "ENGINE_UNAVAILABLE" }
            engineLoaded = true
            if (!identity.configured()) {
                check(terms) { "TERMS_REQUIRED" }
                state("connecting", "REGISTERING")
                // Once registration completes, retain it encrypted even if Disconnect arrived,
                // so a cancelled first connection never creates repeated orphan registrations.
                secret = NativeEngine.register()
                identity.save(secret)
            } else secret = identity.read()
            requireActive()
            val metadata = JSONObject(NativeEngine.inspect(secret))
            val directory = File(noBackupFilesDir, "usque-runtime").apply { mkdirs() }
            val builder = Builder().setSession("Amin Player Usque").setMtu(1280)
                .addAddress(metadata.getString("ipv4"), 32).addAddress(metadata.getString("ipv6"), 128)
                .addRoute("0.0.0.0", 0).addRoute("::", 0)
                .addDnsServer("1.1.1.1").addDnsServer("2606:4700:4700::1111")
                .addAllowedApplication(packageName).setBlocking(false)
            val physical = underlying ?: error("NO_NETWORK")
            builder.setUnderlyingNetworks(arrayOf(physical))
            requireActive()
            tunnel = builder.establish() ?: error("ANDROID_PERMISSION")
            requireActive()
            state("connecting", "HANDSHAKE")
            val result = NativeEngine.start(tunnel!!.fd, UsqueProfile.json().toString(), secret, directory.absolutePath, this)
            requireActive()
            check(result == 0) { "ENGINE_START_$result" }
            val deadline = SystemClock.elapsedRealtime() + 120_000L
            var connected = false
            while (SystemClock.elapsedRealtime() < deadline) {
                requireActive()
                val snapshot = UsqueNativeState.read(NativeEngine.snapshot())
                val transport = snapshot.transport
                if (transport != null) ui.post { publicState.putString("transport", transport) }
                if (snapshot.connected) { connected = true; break }
                if (snapshot.phase == "error") error(snapshot.code)
                Thread.sleep(250)
            }
            check(connected) { "CONNECTION_TIMEOUT" }
            state("connecting", "VERIFYING")
            check(probeCatalogue()) { "CATALOGUE_FAILED" }
            requireActive()
            state("on", "CATALOGUE_OK")
            health(session)
        } catch (error: Throwable) {
            val registration = Regex("USQUE_CONSUMER_HTTP:([0-9]{3})").matchEntire(error.message.orEmpty())
            val code = if (registration != null) "REGISTER_HTTP_${registration.groupValues[1]}" else UsqueCodes.safe(error.message)
            cleanupEngine()
            active = false
            state(if (cancelled) "off" else "error", if (cancelled) "STOPPED" else code)
            stopForeground(true)
            stopSelf()
        } finally { secret?.fill(0) }
    }
    private fun requireActive() { check(!cancelled && !destroyed) { "CANCELLED" } }
    private fun health(expectedSession: String, recovering: Boolean = false) {
        worker.schedule({
            if (!active || cancelled || session != expectedSession) return@schedule
            val snapshot = runCatching { UsqueNativeState.read(NativeEngine.snapshot()) }.getOrDefault(UsqueNativeState.read("{}"))
            val received = snapshot.received
            ui.post { if (session == expectedSession) { publicState.putLong("received", received); publish() } }
            val phase = snapshot.phase
            when (phase) {
                "connected", "degraded" -> {
                    // The native engine owns recovery. A slow catalogue request must never
                    // tear down an otherwise working video every thirty seconds.
                    if (recovering) {
                        state("connecting", "VERIFYING")
                        if (runCatching { probeCatalogue() }.getOrDefault(false)) state("on", "CATALOGUE_OK")
                        else { health(expectedSession, true); return@schedule }
                    }
                    health(expectedSession)
                }
                "preparing", "reconnecting", "connectingH2", "connectingH3" -> {
                    if (!recovering) state("connecting", "RECONNECTING")
                    health(expectedSession, true)
                }
                else -> {
                    cleanupEngine(); active = false; state("error", "NETWORK_LOST"); stopForeground(true); stopSelf()
                }
            }
        }, 3, TimeUnit.SECONDS)
    }
    private fun verifyReport() {
        if (!active || cancelled) return
        val ok = runCatching { probeCatalogue() }.getOrDefault(false)
        if (active && !cancelled) state("on", if (ok) "CATALOGUE_OK" else "CATALOGUE_FAILED")
    }
    private fun probeCatalogue(): Boolean {
        val vpn = networks.allNetworks.firstOrNull { networks.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
            ?: return false
        val connection = vpn.openConnection(URL("https://farsiland.com/home")) as HttpURLConnection
        request = connection
        return try {
            connection.connectTimeout = 30_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Android TV) AminPlayer")
            if (connection.responseCode != 200) false else {
                val bytes = connection.inputStream.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (output.size() < 65_536) {
                        val read = input.read(buffer, 0, minOf(buffer.size, 65_536 - output.size()))
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                    output.toByteArray()
                }
                val html = bytes.toString(Charsets.UTF_8)
                UsqueEvidence.catalogue(connection.responseCode, html)
            }
        } finally { request = null; connection.disconnect() }
    }
    private fun stopRequested() {
        if (!active) { state("off", "STOPPED"); stopSelf(); return }
        cancelled = true
        state("stopping", "STOPPING")
        request?.disconnect()
        if (engineLoaded) NativeEngine.cancel()
        worker.execute {
            cleanupEngine(); active = false; state("off", "STOPPED"); stopForeground(true); stopSelf()
        }
    }
    private fun cleanupEngine() {
        val stopped = if (engineLoaded) { NativeEngine.cancel(); NativeEngine.stop() } else true
        runCatching { tunnel?.close() }; tunnel = null
        // Never allow a second runtime to overlap a native stop that could not be confirmed.
        // Only this disposable engine process is terminated; the player process stays alive.
        if (!stopped) android.os.Process.killProcess(android.os.Process.myPid())
    }
    private fun state(phase: String, code: String) = ui.post {
        publicState.putString("session", session)
        publicState.putString("phase", phase)
        publicState.putString("code", code)
        publicState.putLong("seconds", if (started == 0L) 0 else (SystemClock.elapsedRealtime() - started) / 1000)
        publish()
    }
    private fun publish() { clients.toList().forEach(::send) }
    private fun send(client: Messenger) {
        try { client.send(Message.obtain(null, UsqueControl.UPDATE).apply { data = Bundle(publicState) }) }
        catch (_: Exception) { clients.remove(client) }
    }
    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, UsqueActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 0, Intent(this, javaClass).setAction(DISCONNECT), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.tv_icon).setContentTitle("Amin Player — Usque")
            .setContentText("VPN آزمایشی — اتصال دستی").setContentIntent(open).setOngoing(true)
            .addAction(0, "قطع اتصال", stop).build()
    }
    private fun refreshNetwork() {
        val next = synchronized(networkLock) {
            val chosen = (listOfNotNull(networks.activeNetwork, underlying) + networks.allNetworks).firstOrNull {
                networks.getNetworkCapabilities(it)?.let { caps -> caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) } == true
            }
            val properties = chosen?.let(networks::getLinkProperties)?.toString().orEmpty()
            if (chosen != underlying || properties != networkProperties) {
                underlying = chosen
                networkProperties = properties
                generation.incrementAndGet()
            } else null
        }
        if (next != null && engineLoaded) {
            if (active) setUnderlyingNetworks(underlying?.let { arrayOf(it) })
            NativeEngine.changed(next)
        }
    }
    // Exact v0.4.1 callbacks. The original socket is never closed by Java; only an owned duplicate is bound/closed.
    fun getUnderlyingNetworkGeneration() = generation.get()
    fun getUnderlyingRecoverySnapshot() = synchronized(networkLock) { longArrayOf(generation.get(), 1, getUnderlyingFamilyMask().toLong()) }
    fun getUnderlyingFamilyMask(): Int {
        val addresses = underlying?.let(networks::getLinkProperties)?.linkAddresses.orEmpty().map { it.address }
        return (if (addresses.any { it is java.net.Inet4Address }) 1 else 0) or (if (addresses.any { it is Inet6Address && !it.isLinkLocalAddress }) 2 else 0)
    }
    fun hasRegionIpv6() = getUnderlyingFamilyMask() and 2 != 0
    fun getUnderlyingDnsServers(): Array<String> = underlying?.let(networks::getLinkProperties)?.dnsServers.orEmpty().mapNotNull {
        val host = it.hostAddress?.substringBefore('%') ?: return@mapNotNull null
        "$host|${(it as? Inet6Address)?.scopeId ?: 0}"
    }.toTypedArray()
    fun resolveUnderlyingHost(host: String): Array<String> = underlying?.getAllByName(host)?.mapNotNull(InetAddress::getHostAddress)?.take(16)?.toTypedArray() ?: emptyArray()
    fun bindSocketToUnderlyingGeneration(fd: Int, expected: Long, requireProtection: Boolean): Int = synchronized(networkLock) {
        if (destroyed || fd < 0) return@synchronized 2
        if (expected != generation.get()) return@synchronized 1
        val network = underlying ?: return@synchronized 1
        if (requireProtection && !protect(fd)) return@synchronized 2
        try {
            ParcelFileDescriptor.fromFd(fd).use { network.bindSocket(it.fileDescriptor) }
            if (expected == generation.get() && network == underlying) 0 else 1
        } catch (_: Exception) { 2 }
    }
    fun persistRefreshedWarpIdentity(profile: String, secret: ByteArray): Boolean = try {
        if (profile != UsqueProfile.NATIVE_ID) false else { identity.save(secret); true }
    } catch (_: Exception) { false } finally { secret.fill(0) }
    override fun onRevoke() { stopRequested() }
    override fun onDestroy() {
        destroyed = true; cancelled = true
        runCatching { networks.unregisterNetworkCallback(callback) }
        worker.execute { cleanupEngine() }; worker.shutdown()
        super.onDestroy()
    }
    companion object {
        const val CONNECT = "com.enigma.farsilandtv.USQUE_CONNECT"
        const val DISCONNECT = "com.enigma.farsilandtv.USQUE_DISCONNECT"
        private const val CHANNEL = "amin-usque"
        private const val NOTIFICATION = 702
    }
}

/** v0.4.1 Android NativeSnapshot contract (distinct from the core Rust snapshot). */
internal data class UsqueNativeState(val phase: String, val transport: String?, val received: Long, val code: String) {
    val connected get() = phase in setOf("connected", "degraded")
    companion object {
        fun read(json: String): UsqueNativeState {
            val value = runCatching { JSONObject(json) }.getOrDefault(JSONObject())
            val phase = value.optString("phase").takeIf { it in setOf("disconnected", "preparing", "connectingH2", "connectingH3", "connected", "degraded", "reconnecting", "disconnecting", "error") } ?: "error"
            return UsqueNativeState(phase, value.optString("transport").takeIf { it in setOf("h2", "h3") },
                value.optLong("downloaded_bytes").coerceAtLeast(0), UsqueCodes.safe(value.optJSONObject("failure")?.optString("code")))
        }
    }
}

internal object UsqueEvidence {
    fun catalogue(status: Int, html: String): Boolean = status == 200 && html.contains("<html", true) &&
        (html.contains("/episodes/") || html.contains("/movies/") || html.contains("/tvshows/")) &&
        !html.contains("cf-chl-") && !html.contains("Just a moment", true)
}
