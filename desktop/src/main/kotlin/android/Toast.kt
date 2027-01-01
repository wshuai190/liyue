@file:Suppress("PackageDirectoryMismatch", "UNUSED_PARAMETER")

package android.widget

import android.content.Context

class Toast private constructor(private val text: String) {
    fun show() = com.wshuai.liyue.ui.Notices.show(text)
    companion object {
        const val LENGTH_SHORT = 0
        fun makeText(ctx: Context, text: String, length: Int) = Toast(text)
    }
}
