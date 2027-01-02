package com.wshuai.liyue.ui

import android.app.Activity
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import com.wshuai.liyue.player.Favourites
import com.wshuai.liyue.player.LocalLibrary
import com.wshuai.liyue.tr
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Moves songs to the system recycle bin and offers to undo that; before Android 11 it deletes them.
 * [asked] keeps what the system is asking about, so a rotation behind its dialog loses nothing.
 */
internal class Remover(private val app: Context, private val host: SnackbarHostState, private val asked: Bundle, private val refresh: () -> Unit) {
    var ask: (IntentSender) -> Unit = {}

    suspend fun remove(uris: List<Uri>, before: List<Uri> = emptyList()) =
        settle(LocalLibrary.trash(app, uris), before, restoring = false, favourites = emptySet())

    private suspend fun restore(uris: List<Uri>, favourites: Set<String>) =
        settle(LocalLibrary.restore(app, uris), emptyList(), restoring = true, favourites = favourites)

    private suspend fun settle(moved: LocalLibrary.Moved, before: List<Uri>, restoring: Boolean, favourites: Set<String>) {
        val done = before + moved.done
        val prompt = moved.prompt
        if (prompt == null) {
            finish(done, restoring, favourites, declined = false)
            return
        }
        asked.putStringArrayList("done", ArrayList(done.map { it.toString() }))
        asked.putStringArrayList("waiting", ArrayList(moved.waiting.map { it.toString() }))
        asked.putStringArrayList("stars", ArrayList(favourites))
        asked.putBoolean("restoring", restoring)
        ask(prompt)
    }

    /** The system's own confirmation was answered. */
    suspend fun answered(ok: Boolean) {
        fun uris(name: String) = asked.getStringArrayList(name).orEmpty().map(Uri::parse)
        val done = uris("done")
        val waiting = uris("waiting")
        val favourites = asked.getStringArrayList("stars").orEmpty().toSet()
        val restoring = asked.getBoolean("restoring")
        asked.clear()
        if (ok && !LocalLibrary.canTrash) {
            // Android 10 only granted access to the file; now it can really be deleted.
            remove(waiting, done)
            return
        }
        finish(if (ok) done + waiting else done, restoring, favourites, declined = !ok)
    }

    private suspend fun finish(uris: List<Uri>, restoring: Boolean, favourites: Set<String>, declined: Boolean) {
        refresh()
        val keys = uris.map { it.toString() }.toSet()
        val stars = Favourites.stars(app).value
        if (restoring) {
            (favourites intersect keys - stars).forEach { Favourites.toggle(app, it) }
            say(if (uris.isEmpty()) tr("没有恢复，歌曲还在系统回收站里", "Nothing restored. The songs are still in the system trash") else tr("已恢复 ${uris.size} 首", "Restored ${songsText(uris.size)}"))
            return
        }
        // Only what was really removed loses its favourite.
        val lost = stars intersect keys
        lost.forEach { Favourites.toggle(app, it) }
        if (uris.isEmpty()) {
            if (!declined) say(tr("没能删除，请刷新曲库后再试", "Couldn't delete. Refresh the library and try again"))
            return
        }
        if (!LocalLibrary.canTrash) return
        val answer = say(if (uris.size == 1) tr("已移到回收站", "Moved to trash") else tr("已把 ${uris.size} 首移到回收站", "Moved ${songsText(uris.size)} to trash"), tr("撤销", "Undo"))
        if (answer == SnackbarResult.ActionPerformed) restore(uris, lost)
    }

    /** Replaces whatever message is still showing. */
    private suspend fun say(text: String, action: String? = null): SnackbarResult {
        host.currentSnackbarData?.dismiss()
        return host.showSnackbar(text, action, duration = if (action == null) SnackbarDuration.Short else SnackbarDuration.Long)
    }
}

/** Lives as long as the whole screen, so that deleting the last song of a list can still be undone. */
@Composable
internal fun rememberRemover(host: SnackbarHostState, refresh: () -> Unit): Remover {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val asked = rememberSaveable { Bundle() }
    val remover = remember { Remover(app, host, asked, refresh) }
    val confirm = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        scope.launch { remover.answered(result.resultCode == Activity.RESULT_OK) }
    }
    SideEffect { remover.ask = { confirm.launch(IntentSenderRequest.Builder(it).build()) } }
    return remover
}
