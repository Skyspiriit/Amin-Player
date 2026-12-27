package io.github.georgexie2333.usque

/** Pinned v0.4.1 JNI symbol names. The unmodified upstream library calls the supplied socket adapter. */
internal object NativeEngine {
    private val loaded = runCatching { System.loadLibrary("usque_android"); true }.getOrDefault(false)
    fun available() = loaded && runCatching { nativeIsReady() }.getOrDefault(false)
    fun register(): ByteArray = checkNotNull(nativeRegisterConsumerWarpV2("fa_IR", false))
    fun inspect(secret: ByteArray): String = checkNotNull(nativeInspectWarpSecret(secret))
    fun start(fd: Int, profile: String, secret: ByteArray, directory: String, adapter: Any): Int =
        nativeStart(fd, profile, secret, byteArrayOf(), directory, adapter)
    fun stop(): Boolean = if (loaded) runCatching { nativeStopConfirmed() }.getOrDefault(false) else true
    fun cancel() { if (loaded) runCatching { nativeCancel() } }
    fun changed(generation: Long) { if (loaded) runCatching { nativeNotifyNetworkChanged(generation) } }
    fun snapshot(): String = nativeSnapshot() ?: "{}"
    private external fun nativeIsReady(): Boolean
    private external fun nativeRegisterConsumerWarpV2(locale: String, useP384: Boolean): ByteArray?
    private external fun nativeInspectWarpSecret(secret: ByteArray): String?
    private external fun nativeStart(fd: Int, profile: String, secret: ByteArray, password: ByteArray, directory: String, adapter: Any): Int
    private external fun nativeStopConfirmed(): Boolean
    private external fun nativeCancel()
    private external fun nativeNotifyNetworkChanged(generation: Long)
    private external fun nativeSnapshot(): String?
}
