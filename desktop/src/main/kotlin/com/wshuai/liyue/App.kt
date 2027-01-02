package com.wshuai.liyue

import android.app.Application
import android.content.Context
import android.security.keystore.LocalKeyStore
import java.io.File
import java.security.Security
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** The desktop counterpart of the Android application object: folders, settings and the engine. */
class App private constructor() : Application() {
    /** Completes once yt-dlp and FFmpeg can be used. */
    val ready = CompletableDeferred<Unit>()
    /** Shown in the UI while preparing (null = ready). */
    val prepStatus = MutableStateFlow<String?>(null)
    /** yt-dlp version in use. */
    val engineVersion = MutableStateFlow<String?>(null)

    override val filesDir: File = (System.getProperty("liyue.data")?.let(::File) ?: defaultDataDir()).apply { mkdirs() }
    override val cacheDir: File = File(filesDir, "cache").apply { mkdirs() }

    private fun start() {
        Security.addProvider(LocalKeyStore(File(filesDir, "keys")))
        I18n.init(this)
        SecondSource.finder = ::network
        prepStatus.value = tr("正在准备…", "Getting ready…")
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                engineVersion.value = Engine.version()
            } catch (e: Exception) {
                prepStatus.value = tr("初始化失败：${e.message}", "Could not start: ${e.message}")
                ready.completeExceptionally(e)
                return@launch
            }
            prepStatus.value = null
            ready.complete(Unit)
            updateEngineIfDue()
        }
    }

    /** Recognises a network by the range of addresses this computer has on it. Nothing is sent for that. */
    private fun network(): String = java.net.DatagramSocket().use { s ->
        s.connect(java.net.InetSocketAddress("8.8.8.8", 53))
        val range = s.localAddress.address.let { it.copyOf(if (it.size == 4) 3 else 8) }
        java.security.MessageDigest.getInstance("SHA-256").digest(range).take(8).joinToString("") { "%02x".format(it) }
    }

    /** Sites reject old versions of yt-dlp, so its official release is looked up once a day. */
    private fun updateEngineIfDue() {
        val prefs = getSharedPreferences("app", Context.MODE_PRIVATE)
        if (System.currentTimeMillis() < prefs.getLong("engine_next", 0)) return
        val ok = try {
            Engine.update(engineVersion.value.orEmpty())?.let { engineVersion.value = it }
            true
        } catch (e: Exception) {
            android.util.Log.w("Engine", "Update failed", e)
            false
        }
        prefs.edit().putLong("engine_next", System.currentTimeMillis() + (if (ok) 24 else 1) * 3600_000L).apply()
    }

    companion object {
        val version: String = System.getProperty("liyue.version") ?: "dev"
        val instance: App by lazy { App().also { it.start() } }

        private fun defaultDataDir(): File {
            val home = File(System.getProperty("user.home"))
            return when (Engine.os) {
                Engine.Os.MAC -> File(home, "Library/Application Support/Liyue")
                Engine.Os.WINDOWS -> File(System.getenv("LOCALAPPDATA")?.let(::File) ?: File(home, "AppData/Local"), "Liyue/data")
                Engine.Os.LINUX -> File(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() }?.let(::File) ?: File(home, ".local/share"), "liyue")
            }
        }
    }
}

/** Nothing has to hold a desktop app in the foreground while it downloads. */
@Suppress("UNUSED_PARAMETER")
internal object DownloadService { fun start(ctx: Context) = Unit }
