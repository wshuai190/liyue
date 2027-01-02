package com.wshuai.liyue

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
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
        Networks.watch(this)

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            // Versions up to 1.0.17 unpacked another FFmpeg here.
            java.io.File(noBackupFilesDir, "youtubedl-android/packages/ffmpeg").deleteRecursively()
            try {
                Engine.prepare()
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
                EnginePack.packIfDue()
                runCatching { Engine.keep() }.onFailure { android.util.Log.w("Liyue", "Could not keep the engine", it) }
            }.start()
        }
    }

    /**
     * Sites reject old versions of yt-dlp (HTTP 403), so its official release is looked up once a day. A failed
     * attempt is repeated after an hour; the installed engine keeps working meanwhile.
     */
    private fun updateEngineIfDue() {
        val prefs = getSharedPreferences("app", MODE_PRIVATE)
        if (System.currentTimeMillis() < prefs.getLong("engine_next", 0)) return
        prepStatus.value = tr("正在更新下载引擎…", "Updating the download engine…")
        val ok = try {
            if (Engine.update()) android.util.Log.i("Liyue", "engine updated to ${Engine.version}")
            true
        } catch (e: Exception) {
            android.util.Log.w("Liyue", "Could not update the engine", e)
            false
        }
        prefs.edit().putLong("engine_next", System.currentTimeMillis() + (if (ok) 24 else 1) * 3600_000L).apply()
    }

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
