package com.wshuai.liyue

import android.content.Context
import android.net.Uri
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** The music folder: where downloads go and what the library shows. */
object Storage {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun root(ctx: Context): File =
        prefs(ctx).getString("music_folder", null)?.let(::File)
            ?: File(System.getProperty("liyue.music") ?: (System.getProperty("user.home") + "/Music/Liyue"))

    fun setRoot(ctx: Context, dir: File) = prefs(ctx).edit().putString("music_folder", dir.absolutePath).apply()

    private fun folder(ctx: Context, sub: String?) = root(ctx).let { if (sub == null) it else File(it, safeFileName(sub)) }

    fun find(ctx: Context, displayName: String, sub: String?): Uri? =
        File(folder(ctx, sub), displayName).takeIf { it.isFile }?.let(Uri::fromFile)

    fun save(ctx: Context, src: File, displayName: String, sub: String?): Uri {
        val dir = folder(ctx, sub)
        if (!dir.isDirectory && !dir.mkdirs()) throw java.io.IOException("could not write file: $dir")
        val target = File(dir, displayName)
        // Copied under another name first: a half-written song never shows up in the library.
        val part = File(dir, ".$displayName.part")
        try {
            src.copyTo(part, overwrite = true)
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            part.delete()
        }
        return Uri.fromFile(target)
    }
}
