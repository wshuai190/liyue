@file:Suppress("PackageDirectoryMismatch", "UNCHECKED_CAST")

package androidx.lifecycle

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

open class AndroidViewModel(private val app: Application) {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    fun <T : Application> getApplication(): T = app as T
    protected open fun onCleared() = Unit
}

val AndroidViewModel.viewModelScope: CoroutineScope get() = scope
