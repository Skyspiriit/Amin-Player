package com.enigma.farsilandtv

import android.content.Context
import android.os.Build
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** New private account file; existing VPN profiles and keys are never migrated or replaced. */
internal class UsqueIdentity(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "usque-warp.enc"))
    fun configured() = file.baseFile.exists()
    @Synchronized fun read(): ByteArray = UsqueBox.decrypt(file.readFully())
    @Synchronized fun save(secret: ByteArray) {
        require(secret.size in 100..32_768)
        val output = file.startWrite()
        try { output.write(UsqueBox.encrypt(secret)); file.finishWrite(output) }
        catch (error: Exception) { file.failWrite(output); throw error }
    }
}

/** A distinct Keystore alias keeps registration independent of every existing VPN credential. */
private object UsqueBox {
    private const val ALIAS = "amin-player-usque-warp"
    @Synchronized private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val encrypted = cipher.doFinal(plain)
        return ByteBuffer.allocate(1 + cipher.iv.size + encrypted.size).put(cipher.iv.size.toByte()).put(cipher.iv).put(encrypted).array()
    }
    fun decrypt(encrypted: ByteArray): ByteArray {
        val data = ByteBuffer.wrap(encrypted)
        val size = data.get().toInt()
        require(size == 12 && data.remaining() > size + 16)
        val iv = ByteArray(size).also(data::get)
        val bytes = ByteArray(data.remaining()).also(data::get)
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }.doFinal(bytes)
    }
}

internal object UsqueProfile {
    const val ID = "amin-usque-warp"
    const val NATIVE_ID = "0f89230d-7a30-4717-9187-d2d561f93287"
    const val LABEL = "Usque — آزمایشی"
    const val TERMS = "https://www.cloudflare.com/application/terms/"
    fun supported() = Build.VERSION.SDK_INT >= 26 && Build.SUPPORTED_ABIS.firstOrNull() in setOf("armeabi-v7a", "arm64-v8a", "x86_64")
    fun selected(context: Context) = context.getSharedPreferences("usque_settings", Context.MODE_PRIVATE).getBoolean("selected", false)
    fun select(context: Context, selected: Boolean) { context.getSharedPreferences("usque_settings", Context.MODE_PRIVATE).edit().putBoolean("selected", selected).apply() }

    // Upstream Android profile contract: one private tunnel, no exposed proxy listeners,
    // chains, country selectors, custom routing or automatic app startup.
    fun json() = JSONObject().put("id", NATIVE_ID).put("name", "Amin Player")
        .put("mode", "vpn").put("frontends", JSONObject().put("tunnel", true).put("socks5", false).put("http", false))
        .put("transport", "automatic").put("ip_policy", "automatic")
        .put("endpoint_v4", "162.159.198.2").put("endpoint_v6", "2606:4700:103::2")
        .put("endpoint_selection", "automatic").put("endpoint_port", 443).put("sni", "speed.cloudflare.com")
        .put("mtu", 1280).put("dns_v4", "1.1.1.1").put("dns_v6", "2606:4700:4700::1111").put("dns_mode", "tunnel")
        .put("kill_switch", true).put("allow_lan", false).put("auto_connect", false)
        .put("proxy", JSONObject().put("socks_ipv4", "127.0.0.1").put("socks_ipv6", "::1").put("socks_port", 1080)
            .put("http_ipv4", "127.0.0.1").put("http_ipv6", "::1").put("http_port", 8080).put("dns_mode", "remote"))
}
