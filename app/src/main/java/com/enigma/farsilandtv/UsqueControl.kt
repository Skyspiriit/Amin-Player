package com.enigma.farsilandtv

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger

/** Public status only crosses the process boundary. Account keys stay in the VPN process. */
internal object UsqueControl {
    const val REGISTER = 1
    const val UPDATE = 2
    const val TEST = 3
    const val PLAYBACK = 4
    const val BIND = "com.enigma.farsilandtv.USQUE_STATUS"
    private var remote: Messenger? = null
    private var binding = false
    private var session = ""
    private var token: Int? = null
    var status = Bundle().apply { putString("phase", "off") }
        private set
    private val observers = LinkedHashSet<() -> Unit>()
    private val reply = Messenger(Handler(Looper.getMainLooper()) { message ->
        if (message.what == UPDATE) apply(message.data)
        true
    })
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            remote = Messenger(binder)
            runCatching { remote?.send(Message.obtain(null, REGISTER).apply { replyTo = reply }) }
        }
        override fun onServiceDisconnected(name: ComponentName) {
            remote = null
            binding = false
            if (ownsSession()) {
                val stopping = status.getString("phase") == "stopping"
                if (stopping) { VpnStatus.stop(); token = null } else VpnStatus.fail(token!!, VpnFailure.ENGINE)
                status = Bundle().apply { putString("phase", if (stopping) "off" else "error"); putString("code", if (stopping) "STOPPED" else "ENGINE_PROCESS_STOPPED") }
                observers.toList().forEach { it() }
            }
        }
    }
    fun observe(context: Context, listener: () -> Unit) {
        observers.add(listener)
        bind(context)
        listener()
    }
    fun remove(listener: () -> Unit) { observers.remove(listener) }
    fun bind(value: Context) {
        if (binding || !UsqueProfile.supported()) return
        val application = value.applicationContext
        binding = application.bindService(Intent(application, UsqueVpnService::class.java).setAction(BIND), connection, Context.BIND_AUTO_CREATE)
    }
    private fun ownsSession() = token != null && VpnStatus.current.attempt == token
    fun active() = status.getString("phase") in setOf("connecting", "on", "stopping")
    fun disconnect(context: Context) { context.startService(Intent(context, UsqueVpnService::class.java).setAction(UsqueVpnService.DISCONNECT)) }
    fun test() { runCatching { remote?.send(Message.obtain(null, TEST)) } }
    fun playback() { if (active()) runCatching { remote?.send(Message.obtain(null, PLAYBACK)) } }
    private fun apply(value: Bundle) {
        val phase = value.getString("phase")
        if (phase !in setOf("off", "connecting", "on", "stopping", "error")) return
        status = Bundle(value)
        val incoming = value.getString("session").orEmpty()
        if (incoming.isNotEmpty() && incoming != session && phase in setOf("connecting", "on")) {
            session = incoming
            token = VpnStatus.begin()
            VpnStatus.trying(token!!, UsqueProfile.LABEL)
        }
        if (ownsSession()) when (phase) {
            "connecting" -> if (VpnStatus.current.phase == VpnPhase.ON) VpnStatus.recovering(token!!)
            "on" -> {
                VpnStatus.connected(token!!, UsqueProfile.ID, UsqueProfile.LABEL,
                    if (value.getBoolean("playback")) VpnCheck.PLAYBACK else VpnCheck.CATALOGUE)
                if (value.getBoolean("playback")) VpnStatus.playback()
            }
            "stopping" -> VpnStatus.stopping()
            "off" -> { VpnStatus.stop(); token = null }
            "error" -> VpnStatus.fail(token!!, if (value.getString("code") == "CATALOGUE_FAILED") VpnFailure.SITE else VpnFailure.NETWORK)
        }
        observers.toList().forEach { it() }
    }
}

internal object VpnActions {
    fun disconnect(context: Context) {
        if (VpnStatus.current.profileId == UsqueProfile.ID || UsqueControl.active()) UsqueControl.disconnect(context)
        else AminVpnService.disconnect(context)
    }
}
