package com.wshuai.liyue

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/** What ended after [since]: how many songs were saved (or already there) and how many failed. */
internal fun finishedSince(list: List<DownloadItem>, since: Long): Pair<Int, Int> {
    val recent = list.filter { it.finishedAt > since }
    return recent.count { it.succeeded } to recent.count { it.state == DlState.FAILED }
}

/**
 * Keeps downloads, and the search phase of a batch, running while the app is in the background,
 * with a progress notification.
 */
class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL_ALL) {
            // The radio would answer a cancelled download by fetching its next song.
            if (ListenRadio.status.value != null) ListenRadio.stop()
            BulkDownload.stop()
            DownloadQueue.cancelAll()
        }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, build(DownloadQueue.items.value), type)
        } catch (e: Exception) {
            // Background time used up, or not allowed right now: go on without the service.
            Log.w("Downloads", "Could not enter the foreground", e)
            watcher?.cancel()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        // Restarted each time, so that it always stops the service for the latest start.
        watcher?.cancel()
        watcher = scope.launch { watch(startId) }
        return START_NOT_STICKY
    }

    private fun busy() = BulkDownload.searching.value || DownloadQueue.items.value.any { !it.finished }

    private suspend fun watch(startId: Int) {
        combine(DownloadQueue.items, BulkDownload.searching) { list, _ -> list }.conflate().collect { list ->
            if (busy()) {
                getSystemService(NotificationManager::class.java).notify(NOTIF_ID, build(list))
                delay(NOTIFY_EVERY_MS)
            } else {
                // The radio asks for its next song right after the last one was saved.
                delay(LINGER_MS)
                if (!busy()) {
                    ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    showSummary(DownloadQueue.items.value)
                    stopSelf(startId)
                }
            }
        }
    }

    /** Android 15 limits this kind of service to a few hours a day and calls this when they are used up. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        watcher?.cancel()
        BulkDownload.interrupt()
        val left = DownloadQueue.items.value.count { !it.finished }
        DownloadQueue.interruptAll(tr("后台时长已达系统上限，未完成", "Background time limit reached, not finished"))
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (left > 0) notifyDone(tr("下载已暂停", "Downloads paused"), tr("还有 $left 首未完成，打开应用后可以继续", "$left left, open the app to continue"))
        stopSelf()
    }

    /** The app was swiped away: downloads go on, but nothing may start playing by itself. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        ListenRadio.stop()
        super.onTaskRemoved(rootIntent)
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun cancelAllIntent(): PendingIntent = PendingIntent.getService(
        this, 0,
        Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL_ALL),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun build(list: List<DownloadItem>): Notification {
        val active = list.filter { !it.finished }
        val running = active.firstOrNull { it.state == DlState.RUNNING }
        val searching = BulkDownload.searching.value
        val title = when {
            active.isNotEmpty() -> tr("正在下载 ${active.size} 首", "Downloading ${active.size}")
            searching -> tr("批量下载 · 正在找歌", "Bulk download · finding songs")
            else -> tr("下载即将完成", "Finishing downloads")
        }
        val text = when {
            running != null -> "${running.track.fileName} · ${running.status}"
            active.isNotEmpty() -> active.first().status   // waiting, or why the queue is paused
            searching -> BulkDownload.status.value ?: tr("正在准备…", "Getting ready…")
            else -> ""
        }
        val b = NotificationCompat.Builder(this, App.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_music)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent())
        if (active.isNotEmpty() || searching)
            b.addAction(android.R.drawable.ic_menu_close_clear_cancel, tr("全部取消", "Cancel all"), cancelAllIntent())
        if (running != null && running.progress >= 0) b.setProgress(100, running.progress.toInt(), false)
        else b.setProgress(0, 0, true)
        return b.build()
    }

    /** Counts only what ended since the last summary. */
    private fun showSummary(list: List<DownloadItem>) {
        val (ok, failed) = finishedSince(list, summarizedUntil)
        summarizedUntil = maxOf(summarizedUntil, list.maxOfOrNull { it.finishedAt } ?: 0L)
        if (ok == 0 && failed == 0) return
        notifyDone(tr("下载完成", "Downloads finished"), buildString {
            append(tr("已保存 $ok 首到 ${Storage.displayPath}", "Saved $ok to ${Storage.displayPath}"))
            if (failed > 0) append(tr(" · $failed 首失败", " · $failed failed"))
        })
    }

    private fun notifyDone(title: String, text: String) {
        val n = NotificationCompat.Builder(this, App.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_music)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()
        getSystemService(NotificationManager::class.java).notify(SUMMARY_ID, n)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val NOTIF_ID = 1
        private const val SUMMARY_ID = 2
        private const val NOTIFY_EVERY_MS = 400L
        private const val LINGER_MS = 4_000L
        private const val ACTION_CANCEL_ALL = "com.wshuai.liyue.CANCEL_ALL"

        // Starts at this process's first use, so items restored from disk are never counted again.
        private var summarizedUntil = System.currentTimeMillis()

        fun start(ctx: Context) {
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java))
            } catch (e: Exception) {
                // Not allowed from the background. A service that is already up keeps going.
                Log.w("Downloads", "Could not start the download service", e)
            }
        }
    }
}
