import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.enigma.farsilandtv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.enigma.farsilandtv"
        minSdk = 23
        targetSdk = 35
        versionCode = 42
        versionName = "1.41"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Optional device test build; normal builds still contain every supported ABI.
        // Review builds only (-PaminScreenshots=true): lets the VPN screens be captured. Releases keep them private.
        resValue("bool", "amin_allow_screenshots", (providers.gradleProperty("aminScreenshots").orNull == "true").toString())
        providers.gradleProperty("aminTargetAbi").orNull?.let { abi ->
            require(abi in setOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64"))
            ndk { abiFilters += abi }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging.resources.merges += setOf("META-INF/LICENSE.md", "META-INF/NOTICE.md")
    // Keep the ARM TV download within the existing updater's size limit.
    packaging.jniLibs.useLegacyPackaging = true
    sourceSets.getByName("main").jniLibs.srcDir(layout.buildDirectory.dir("usque-engine/jni"))
}

// Official, unmodified Usque v0.4.1 Android JNI engine, without Flutter or its UI.
// Both source and release are pinned; archives and extracted libraries never enter Git.
val usqueArtifacts = mapOf(
    "armeabi-v7a" to "51b3a2cd2e2f1de30d8f4fca69a7c756badec9a997380cadf1bf9bdc247b8c75",
    "arm64-v8a" to "0fc8ce30189658f0d28b472530f69fe9d646d510a11ef456f1bec4131c315d7c",
    "x86_64" to "f2eafa998bc1f6d5a1ceacaa3b1d407f4fce069111fa56222c9661c3a1616f41",
)
val usqueTarget = providers.gradleProperty("aminTargetAbi").orNull
val usqueAbis = usqueTarget?.let { listOf(it).filter(usqueArtifacts::containsKey) } ?: usqueArtifacts.keys.toList()
val prepareUsqueEngine by tasks.registering {
    inputs.property("abis", usqueAbis)
    inputs.property("release", "v0.4.1")
    val nativeDir = layout.buildDirectory.dir("usque-engine/jni")
    outputs.dir(nativeDir)
    doLast {
        val work = layout.buildDirectory.dir("usque-engine").get().asFile
        work.mkdirs()
        nativeDir.get().asFile.mkdirs()
        usqueAbis.forEach { abi ->
            val archive = File(work, "usque-v0.4.1-android-$abi.apk")
            if (!archive.isFile || sha256(archive) != usqueArtifacts.getValue(abi)) {
                URI("https://github.com/GeorgeXie2333/usque-app/releases/download/v0.4.1/${archive.name}")
                    .toURL().openConnection().apply { connectTimeout = 30_000; readTimeout = 120_000 }
                    .getInputStream().use { input -> archive.outputStream().use(input::copyTo) }
            }
            check(sha256(archive) == usqueArtifacts.getValue(abi)) { "Usque archive checksum mismatch" }
            ZipFile(archive).use { zip ->
                val entry = checkNotNull(zip.getEntry("lib/$abi/libusque_android.so"))
                val target = File(nativeDir.get().asFile, "$abi/libusque_android.so")
                target.parentFile.mkdirs()
                zip.getInputStream(entry).use { input -> target.outputStream().use(input::copyTo) }
            }
        }
    }
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(prepareUsqueEngine) }

// Official unmodified Android engine. Both the download and extracted AAR are pinned.
val vpnEngine = layout.buildDirectory.file("vpn-engine/libXray.aar")
val engineHash = "4ddb0608ffee6e642ab9cda056c37df0b420a6b1e2be7292de33a1a3f3ca7a9a"
fun sha256(file: File) = MessageDigest.getInstance("SHA-256")
    .digest(file.readBytes()).joinToString("") { "%02x".format(it) }
val prepareVpnEngine by tasks.registering {
    outputs.file(vpnEngine)
    outputs.upToDateWhen { vpnEngine.get().asFile.let { it.isFile && sha256(it) == engineHash } }
    doLast {
        val target = vpnEngine.get().asFile
        target.parentFile.mkdirs()
        val archive = File(target.parentFile, "libxray-android-v26.11.9.zip")
        val archiveHash = "1b1aa12124a7112af983a6cea74c77f27aadc6b650acf3c5a57019619ba9fa48"
        if (!archive.isFile || sha256(archive) != archiveHash) {
            URI("https://github.com/XTLS/libXray/releases/download/v26.11.9/libxray-android.zip")
                .toURL().openConnection().apply {
                    connectTimeout = 30_000
                    readTimeout = 120_000
                }.getInputStream().use { input -> archive.outputStream().use(input::copyTo) }
        }
        check(sha256(archive) == archiveHash) { "Xray archive checksum mismatch" }
        ZipFile(archive).use { zip ->
            val entry = checkNotNull(zip.getEntry("libxray-android/libXray.aar"))
            zip.getInputStream(entry).use { input -> target.outputStream().use(input::copyTo) }
        }
        check(sha256(target) == engineHash) { "Xray Android library checksum mismatch" }
    }
}


dependencies {
    implementation(files(vpnEngine).builtBy(prepareVpnEngine))
    implementation("androidx.core:core:1.16.0")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.87")
    implementation("com.google.zxing:core:3.5.4")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("junit:junit:4.13.2")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}
