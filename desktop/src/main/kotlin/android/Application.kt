@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER")

package android.app

import android.content.Context
import android.os.Bundle

class Activity

open class Application : Context() {
    /** A desktop window keeps its player when it is hidden, so there is nothing to report. */
    fun registerActivityLifecycleCallbacks(callbacks: ActivityLifecycleCallbacks) = Unit

    interface ActivityLifecycleCallbacks {
        fun onActivityStarted(activity: Activity)
        fun onActivityStopped(activity: Activity)
        fun onActivityCreated(activity: Activity, state: Bundle?)
        fun onActivityResumed(activity: Activity)
        fun onActivityPaused(activity: Activity)
        fun onActivitySaveInstanceState(activity: Activity, state: Bundle)
        fun onActivityDestroyed(activity: Activity)
    }
}
