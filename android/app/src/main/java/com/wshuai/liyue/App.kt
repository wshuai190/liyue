package com.wshuai.liyue

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class App : Application() {

    /** Completes once yt-dlp + ffmpeg are unpacked and ready. */
    val ready = CompletableDeferred<Unit>()

    /** Shown in the UI while preparing (null = ready). */
    val prepStatus = MutableStateFlow<String?>("正在准备…")

    override fun onCreate() {
        super.onCreate()
        instance = this
        I18n.init(this)
        prepStatus.value = tr("正在准备…", "Getting ready…")
        createNotificationChannel()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            // Versions up to 1.0.17 unpacked another FFmpeg here; its libraries would be loaded instead of the app's own.
            java.io.File(noBackupFilesDir, "youtubedl-android/packages/ffmpeg").deleteRecursively()
            try {
                YoutubeDL.getInstance().init(this@App)
            } catch (e: Exception) {
                prepStatus.value = tr("初始化失败：${e.message}", "Could not start: ${e.message}")
                ready.completeExceptionally(e)
                return@launch
            }
            // Give the engine update a short head start, then let searching and downloading begin
            // whether or not it has finished: a slow connection must not block the whole app.
            android.util.Log.i("Liyue", "engine ready")
            val update = Thread { updateEngineIfDue() }.apply { isDaemon = true; start() }
            runCatching { update.join(10_000) }
            prepStatus.value = null
            ready.complete(Unit)
            update.join()
            Thread {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                EnginePack.packIfDue(this@App)
            }.start()
        }
    }

    /**
     * The bundled yt-dlp dates from the library release and sources reject old versions (HTTP 403),
     * so fetch the official stable release at most once a day. A failed attempt is retried after
     * an hour; the installed engine keeps working meanwhile.
     */
    private fun updateEngineIfDue() {
        val prefs = getSharedPreferences("app", MODE_PRIVATE)
        if (System.currentTimeMillis() < prefs.getLong("engine_next", 0)) return
        prepStatus.value = tr("正在更新下载引擎…", "Updating the download engine…")
        val ok = try {
            YoutubeDL.getInstance().updateYoutubeDL(this, YoutubeDL.UpdateChannel.STABLE)
            true
        } catch (_: Exception) {
            false
        }
        engineVersion.value = runCatching { YoutubeDL.getInstance().version(this) }.getOrNull()
        prefs.edit().putLong("engine_next", System.currentTimeMillis() + (if (ok) 24 else 1) * 3600_000L).apply()
    }

    /** yt-dlp version in use, for the UI and for diagnosing refused requests. */
    val engineVersion = MutableStateFlow<String?>(null)

    private fun createNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, tr("下载", "Downloads"), NotificationManager.IMPORTANCE_LOW).apply {
                description = tr("显示下载进度", "Shows download progress")
            }
        )
    }

    companion object {
        const val CHANNEL_ID = "downloads"
        lateinit var instance: App
            private set
    }
}
