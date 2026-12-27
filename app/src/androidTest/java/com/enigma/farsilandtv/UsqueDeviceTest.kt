package com.enigma.farsilandtv

import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.core.content.ContextCompat
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Local safety fixtures and an explicitly opted-in live registration, disposable emulators only. */
class UsqueDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun emulatorOnly() = require(Build.HARDWARE in setOf("ranchu", "goldfish") && Build.MODEL.contains("sdk")) {
        "Usque fixtures require a disposable emulator"
    }
    private fun waitFor(label: String, seconds: Int = 20, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + seconds * 1000L
        while (SystemClock.elapsedRealtime() < deadline) { if (condition()) return; Thread.sleep(200) }
        fail(label)
    }
    private fun status(): Bundle {
        var result = Bundle()
        instrumentation.runOnMainSync { result = Bundle(UsqueControl.status) }
        return result
    }
    @Test fun diagnosticsRejectSecretsAndFalseSuccess() {
        val snapshot = UsqueNativeState.read("""{"phase":"connected","transport":"h3","downloaded_bytes":1234567,"warning":"private-token","exit_ipv4":"192.0.2.1"}""")
        assertTrue(snapshot.connected)
        assertEquals(1234567L, snapshot.received)
        assertFalse(snapshot.toString().contains("private-token"))
        assertFalse(snapshot.toString().contains("192.0.2.1"))
        assertEquals("connectingH2", UsqueNativeState.read("""{"phase":"connectingH2"}""").phase)
        assertEquals("connectingH3", UsqueNativeState.read("""{"phase":"connectingH3"}""").phase)
        assertTrue(UsqueNativeState.read("""{"phase":"degraded"}""").connected)
        assertEquals("error", UsqueNativeState.read("invalid-json").phase)
        val unsafe = listOf("https://example.com/sub/private-token", "10.0.0.1", "192.168.1.1", "token=secret", "REGISTER_HTTP_403\npassword=secret")
        unsafe.forEach {
            assertEquals("CONNECTION_FAILED", UsqueCodes.safe(it))
            val report = UsqueReport.text(Bundle().apply { putString("code", it); putString("transport", it); putString("phase", it) })
            assertFalse(report.contains(it))
        }
        assertTrue(UsqueEvidence.catalogue(200, "<html><a href='/episodes/example/'>Episode</a></html>"))
        assertFalse(UsqueEvidence.catalogue(200, "<html>Just a moment /episodes/</html>"))
        assertFalse(UsqueEvidence.catalogue(403, "<html>/episodes/</html>"))
        assertFalse(UsqueEvidence.catalogue(200, "<html>captive login</html>"))
        val profile = UsqueProfile.json()
        assertFalse(profile.getBoolean("auto_connect"))
        assertTrue(profile.getBoolean("kill_switch"))
        assertTrue(profile.getJSONObject("frontends").getBoolean("tunnel"))
        assertFalse(profile.getJSONObject("frontends").getBoolean("socks5"))
        assertFalse(profile.getJSONObject("frontends").getBoolean("http"))
    }
    @Test fun openingSettingsDoesNotRegisterOrConnect() {
        emulatorOnly()
        assumeTrue(!UsqueIdentity(context).configured())
        val selected = UsqueProfile.selected(context)
        val activity = instrumentation.startActivitySync(Intent(context, UsqueActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            Thread.sleep(800)
            assertEquals("off", status().getString("phase"))
            assertFalse(UsqueIdentity(context).configured())
            assertEquals(selected, UsqueProfile.selected(context))
            instrumentation.runOnMainSync {
                val buttons = mutableListOf<Button>()
                fun collect(view: View) { if (view is Button) buttons.add(view); if (view is ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i)) }
                collect(activity.findViewById(android.R.id.content))
                assertTrue(buttons.any { it.text == "اتصال" && it.isEnabled && it.isFocusable })
                assertTrue(buttons.any { it.text == "قطع اتصال" && !it.isEnabled })
                buttons.first { it.text == "اتصال" }.performClick()
            }
            instrumentation.waitForIdleSync()
            assertFalse("Terms must not register an account before acceptance", UsqueIdentity(context).configured())
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            assertEquals("off", status().getString("phase"))
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }
    @Test fun switchingAnotherVpnRequiresConfirmation() {
        emulatorOnly()
        val selected = UsqueProfile.selected(context)
        val attempt = VpnStatus.begin()
        VpnStatus.connected(attempt, "fixture-existing-vpn", "Existing VPN fixture", VpnCheck.PLAYER)
        val activity = instrumentation.startActivitySync(Intent(context, UsqueActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            instrumentation.runOnMainSync {
                UsqueActivity::class.java.getDeclaredMethod("begin").apply { isAccessible = true }.invoke(activity)
            }
            waitFor("Switch confirmation must be visible") {
                var shown = false
                instrumentation.runOnMainSync {
                    fun contains(view: View): Boolean = (view is android.widget.TextView && view.text.toString() == "تغییر VPN") ||
                        (view is ViewGroup && (0 until view.childCount).any { contains(view.getChildAt(it)) })
                    shown = android.view.inspector.WindowInspector.getGlobalWindowViews().any(::contains)
                }
                shown
            }
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            assertEquals("fixture-existing-vpn", VpnStatus.current.profileId)
            assertEquals(VpnPhase.ON, VpnStatus.current.phase)
            assertEquals(selected, UsqueProfile.selected(context))
            assertFalse(UsqueControl.active())
        } finally {
            VpnStatus.stop()
            instrumentation.runOnMainSync { activity.finish() }
        }
    }
    @Test fun disconnectDuringAttemptDoesNotRestart() {
        emulatorOnly()
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveUsque") == "true")
        assumeTrue(UsqueIdentity(context).configured())
        assertNull(VpnService.prepare(context))
        val activity = instrumentation.startActivitySync(Intent(context, UsqueActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            instrumentation.runOnMainSync {
                UsqueControl.bind(context)
                ContextCompat.startForegroundService(context, Intent(context, UsqueVpnService::class.java).setAction(UsqueVpnService.CONNECT))
                UsqueControl.disconnect(context)
            }
            waitFor("Cancellation did not settle", 45) { status().getString("code") == "STOPPED" }
            Thread.sleep(4000)
            assertEquals("off", status().getString("phase"))
            assertEquals(VpnPhase.OFF, VpnStatus.current.phase)
        } finally {
            instrumentation.runOnMainSync { UsqueControl.disconnect(context); activity.finish() }
        }
    }
    @Test fun approvedLiveTunnelReachesCatalogue() {
        emulatorOnly()
        assumeTrue("Explicit liveUsque=true required", InstrumentationRegistry.getArguments().getString("liveUsque") == "true")
        assertNull("Approve Android VPN permission on the disposable emulator first", VpnService.prepare(context))
        val activity = instrumentation.startActivitySync(Intent(context, UsqueActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val profileFile = File(context.noBackupFilesDir, "vpn-profiles.enc")
        val previousProfiles = if (profileFile.exists()) profileFile.readBytes() else null
        var passed = false
        try {
            instrumentation.runOnMainSync {
                UsqueProfile.select(context, true)
                UsqueControl.bind(context)
                ContextCompat.startForegroundService(context, Intent(context, UsqueVpnService::class.java)
                    .setAction(UsqueVpnService.CONNECT).putExtra("terms", true))
            }
            waitFor("Usque never entered a connection attempt", 15) { status().getString("phase") != "off" }
            waitFor("Usque live connection timed out", 210) { status().getString("phase") in setOf("on", "error") }
            val result = status()
            File(context.getExternalFilesDir(null), "usque-live-report.txt").writeText(UsqueReport.text(result))
            assertEquals("Live tunnel failed: ${UsqueCodes.safe(result.getString("code"))}", "on", result.getString("phase"))
            assertEquals("CATALOGUE_OK", result.getString("code"))
            InstrumentationRegistry.getArguments().getString("expectedTransport")?.let { assertEquals(it, result.getString("transport")) }
            assertTrue("Assigned identity must be encrypted at rest", UsqueIdentity(context).configured())
            val secret = UsqueIdentity(context).read()
            try {
                val encrypted = File(context.noBackupFilesDir, "usque-warp.enc").readBytes()
                assertFalse(encrypted.contentEquals(secret))
                assertFalse(encrypted.toString(Charsets.ISO_8859_1).contains("private_key"))
            } finally { secret.fill(0) }
            if (InstrumentationRegistry.getArguments().getString("aminLivePlayback") == "true") {
                // Run in this same instrumentation lifetime: a separate `am instrument`
                // restarts the package and would invalidate tunnel evidence.
                TitleOverlayLiveDeviceTest().selectedEpisodeSurvivesRealProviderHandoffAndRemoteControls()
                val after = status()
                assertEquals("Tunnel must remain active throughout real playback", "on", after.getString("phase"))
                assertTrue("Actual playback must be attributed to this tunnel", after.getBoolean("playback"))
                assertTrue("Native tunnel must carry the playback traffic", after.getLong("received") > result.getLong("received") + 200_000)
                File(context.getExternalFilesDir(null), "usque-live-report.txt").writeText(UsqueReport.text(after))
            }
            passed = true
        } finally {
            if (!passed || InstrumentationRegistry.getArguments().getString("keepUsque") != "true") {
                instrumentation.runOnMainSync { UsqueControl.disconnect(context) }
                waitFor("Disconnect did not complete", 45) { status().getString("phase") == "off" }
            }
            instrumentation.runOnMainSync { activity.finish() }
            assertTrue("Existing VPN storage must remain untouched", if (previousProfiles == null) !profileFile.exists() else profileFile.readBytes().contentEquals(previousProfiles))
        }
    }
}
