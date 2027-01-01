package com.wshuai.liyue

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit

/** Runs the app's own small FFmpeg (see engine/ffmpeg), which Android unpacks next to the app's libraries. */
internal object FfmpegTool {
    /** Blocking. True when FFmpeg finished without an error. */
    fun run(ctx: Context, arguments: List<String>): Boolean {
        val dir = ctx.applicationInfo.nativeLibraryDir
        val p = ProcessBuilder(listOf(File(dir, "libffmpeg.so").path, "-nostdin") + arguments).redirectErrorStream(true)
            .apply { environment()["LD_LIBRARY_PATH"] = dir }.start()
        val said = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(10, TimeUnit.SECONDS)) { p.destroyForcibly(); return false }
        if (p.exitValue() != 0) android.util.Log.w("Ffmpeg", said.takeLast(400))
        return p.exitValue() == 0
    }

    /** What FFmpeg makes of [file], next to it; [file] itself when that does not work out. */
    fun change(ctx: Context, file: File, name: String, arguments: (String, String) -> List<String>): File {
        val out = File(file.parentFile, name)
        val done = runCatching { run(ctx, arguments(file.path, out.path)) }.getOrDefault(false)
        return if (done && out.length() > file.length() / 3) out else file
    }

    fun tag(ctx: Context, file: File, tags: CleanTags): File =
        change(ctx, file, "tagged.m4a") { from, to -> tagArguments(from, to, tags.title, tags.artist, tags.album, tags.comment) }
}
