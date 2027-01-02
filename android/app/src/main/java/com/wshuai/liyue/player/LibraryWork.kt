package com.wshuai.liyue.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

/**
 * What is worked out from every song of the library: search keys, chips, which songs are the same. Kept until the
 * library changes, because the pages that show it are built anew each time their tab is opened.
 */
internal object LibraryWork {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var library: List<LocalTrack>? = null
    private val work = HashMap<String, Deferred<Any>>()

    /** The result of [get] if it is there already; never waits. */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Suppress("UNCHECKED_CAST")
    @Synchronized
    fun <T : Any> ready(of: List<LocalTrack>, what: String): T? =
        if (of !== library) null else work[what]?.takeIf { it.isCompleted && it.getCompletionExceptionOrNull() == null }?.getCompleted() as T?

    /** [what] names [compute], which runs once for a library, off the main thread. */
    @Suppress("UNCHECKED_CAST")
    suspend fun <T : Any> get(of: List<LocalTrack>, what: String, compute: () -> T): T = start(of, what, compute).await() as T

    @Synchronized
    private fun start(of: List<LocalTrack>, what: String, compute: () -> Any): Deferred<Any> {
        if (of !== library) { library = of; work.clear() }
        return work.getOrPut(what) { scope.async { compute() } }
    }

    /** What each song is a recording of, to tell which ones are in the library already. */
    suspend fun songs(of: List<LocalTrack>): List<SongId> = get(of, "songs") { of.map { songIdOf(it.title, it.artist) } }
}

/** [LibraryWork] for a page: null until it is ready, and there at once when the page is opened again. */
@Composable
internal fun <T : Any> rememberLibraryWork(library: List<LocalTrack>, what: String, compute: () -> T): T? {
    val state = remember(library, what) { mutableStateOf(LibraryWork.ready<T>(library, what)) }
    LaunchedEffect(state) { if (state.value == null) state.value = LibraryWork.get(library, what, compute) }
    return state.value
}
