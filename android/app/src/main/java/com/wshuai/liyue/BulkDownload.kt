package com.wshuai.liyue

import com.wshuai.liyue.player.libraryKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val BULK_DEFAULT = listOf(
    "凡人修仙传 主题曲", "仙逆 主题曲", "牧神记 主题曲", "剑来 主题曲", "刘宇宁", "周杰伦", "林俊杰",
).joinToString("\n")

/** Keywords from the batch box: one per line (or separated by commas), blanks and repeats dropped. */
internal fun bulkKeywords(text: String): List<String> =
    text.split('\n', ',', '，', '、', ';', '；').map { it.trim() }
        .filter { it.isNotEmpty() && !it.contains("://") }.distinct().take(40)

/**
 * The tracks worth saving for one keyword: single songs of ordinary length that are not on the
 * phone, one version per song, in the order the search ranked them.
 */
internal fun bulkPicks(
    tracks: List<Track>, onPhone: Set<String>, limit: Int,
    known: MutableList<com.wshuai.liyue.player.SongId> = mutableListOf(),
): List<Track> {
    val out = mutableListOf<Track>()
    for (t in tracks) {
        if (out.size >= limit) break
        val seconds = t.durationSec
        if (looksEpisode(t.title) || looksChatter(t.title) || versionHint(t.title) in setOf("合集", "翻唱", "伴奏", "现场", "改编")) continue
        if (seconds != null && seconds !in 60..600) continue
        if (libraryKey(t.fileName).let { it.isEmpty() || it in onPhone }) continue
        // One copy per song: not if the library, the queue or this batch already has it.
        if (com.wshuai.liyue.player.sameSong(t.title, t.artist, known)) continue
        known += com.wshuai.liyue.player.songIdOf(t.title, t.artist)
        out += t
    }
    return out
}

/** A bare singer name finds talk-show clips; ask for that singer's songs instead. */
internal fun bulkSearchText(word: String): String {
    val singer = com.wshuai.liyue.player.singerOf(word, "")
    return if (singer != null && com.wshuai.liyue.player.localSearchKey(word).trim() == singer) "$word 歌曲 官方 MV" else word
}

/** Searches each keyword in turn and queues the best matches. Runs outside the screen. */
object BulkDownload {
    val status = MutableStateFlow<String?>(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    val running get() = job?.isActive == true

    /** True while keywords are being looked up; keeps the download service in the foreground. */
    internal val searching = MutableStateFlow(false)

    /** The last batch looked up every keyword. */
    @Volatile private var completed = false

    private val queuedIds = java.util.Collections.synchronizedList(mutableListOf<Long>())

    /** Stops searching and cancels every download this batch queued that has not finished. */
    fun stop() {
        val active = job?.isActive == true
        job?.cancel()
        searching.value = false
        if (active || !completed) cancelQueued()
        status.value = null
    }

    /** The system ended the background time: stop searching, but keep what was queued resumable. */
    internal fun interrupt() {
        if (!running) return
        job?.cancel()
        searching.value = false
        status.value = tr("系统暂停了后台下载，请打开应用后重新开始", "The system paused background downloads, open the app and start again")
    }

    /** Cancels this batch's unfinished downloads; finished files stay. */
    fun cancelQueued() {
        val mine = queuedIds.toSet()
        DownloadQueue.items.value.filter { it.jobId in mine && !it.finished }.forEach { DownloadQueue.cancel(it.jobId) }
        queuedIds.clear()
    }

    fun start(ctx: android.content.Context, keywords: List<String>, perKeyword: Int, quality: String, onPhone: Set<String>,
              library: List<com.wshuai.liyue.player.SongId> = emptyList()) {
        if (running || keywords.isEmpty()) return
        val app = ctx.applicationContext
        searching.value = true
        // Now, while the app is on screen: starting it later from the background can be refused.
        DownloadService.start(app)
        completed = false
        job = scope.launch {
            var queued = 0
            queuedIds.clear()
            val seen = onPhone.toMutableSet()
            // Songs already on the phone or waiting in the task list count as taken.
            // Failed, cancelled and interrupted ones do not: this batch may fetch them.
            val failed = mutableListOf<String>()
            try {
                val known = withContext(Dispatchers.Default) {
                    (library + DownloadQueue.items.value.filter { !it.finished || it.succeeded }
                        .map { com.wshuai.liyue.player.songIdOf(it.track.title, it.track.artist) }).toMutableList()
                }
                App.instance.ready.await()
                keywords.forEachIndexed { i, word ->
                    status.value = tr("正在查找 ${i + 1}/${keywords.size} · $word（已加入 $queued 首）", "Searching ${i + 1}/${keywords.size} · $word ($queued added)")
                    val picks = runCatching {
                        withContext(Dispatchers.IO) { bulkPicks(orderResults(word, Sources.resolve(bulkSearchText(word))).tracks, seen, perKeyword, known) }
                    }.getOrElse { e ->
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        failed += word; emptyList()
                    }
                    ensureActive()
                    seen += picks.map { libraryKey(it.fileName) }
                    if (picks.isNotEmpty()) DownloadQueue.enqueue(app, picks, quality, null, batch = true)?.let { first ->
                        // enqueue gives the first id of a consecutive block.
                        queuedIds += (first until first + picks.size)
                    }
                    queued += picks.size
                }
                completed = true
                status.value = tr("已加入 $queued 首到任务页，下载完自动归档", "Added $queued to Tasks; they are filed automatically when done") +
                    if (failed.isEmpty()) "" else tr("；${failed.size} 个关键词没查到：", "; nothing found for ${failed.size}: ") + failed.take(3).joinToString(tr("、", ", "))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                status.value = tr("批量下载没有完成：", "Bulk download did not finish: ") + (mediaError(e.toString()) ?: e.message.orEmpty().take(60))
            } finally {
                // A stopped batch may end after the next one has started.
                if (job === coroutineContext[Job]) searching.value = false
            }
        }
    }
}
