package com.wshuai.liyue

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * yt-dlp comes as a zip of Python source, which Python compiles again on every run. This adds the compiled form of
 * the modules this app uses to the zip, which then starts about four times faster. The source stays in it: should a
 * later app version bring another Python, that one passes over the compiled form and reads the source.
 */
internal object EnginePack {
    private const val DONE = "engine_packed"

    /** Packs the engine again if it is not the file packed last, for example after an update. Blocking, takes seconds. */
    fun packIfDue(ctx: Context) {
        val base = File(ctx.noBackupFilesDir, "youtubedl-android")
        val engine = File(base, "yt-dlp/yt-dlp")
        val app = ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode
        fun mark() = "$app:${engine.length()}:${engine.lastModified()}"
        val prefs = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
        val before = mark()
        if (!engine.isFile || prefs.getString(DONE, null) == before) return
        val packed = File(engine.path + ".new")
        try {
            val began = System.currentTimeMillis()
            python(ctx, base, "-c", SCRIPT, engine.path, packed.path)
            if (python(ctx, base, packed.path, "--version").isBlank()) throw IOException("The packed engine does not start")
            repeat(20) {
                // Only between two runs: a running one reads further modules from the file.
                if (engineInUse.writeLock().tryLock()) try {
                    if (mark() != before) return
                    if (!packed.renameTo(engine)) throw IOException("Could not replace the engine")
                    prefs.edit().putString(DONE, mark()).apply()
                    Log.i("Liyue", "engine packed in ${System.currentTimeMillis() - began} ms")
                    return
                } finally {
                    engineInUse.writeLock().unlock()
                }
                Thread.sleep(15_000)
            }
        } catch (e: IOException) {
            // The engine works as it is, only slower.
            Log.w("Liyue", "Could not pack the engine", e)
        } finally {
            packed.delete()
        }
    }

    private fun python(ctx: Context, base: File, vararg arguments: String): String {
        val home = File(base, "packages/python/usr").path
        val process = ProcessBuilder(listOf(File(ctx.applicationInfo.nativeLibraryDir, "libpython.so").path) + arguments).redirectErrorStream(true)
            .apply { environment().apply { put("LD_LIBRARY_PATH", "$home/lib"); put("PYTHONHOME", home); put("HOME", home); put("TMPDIR", ctx.cacheDir.path) } }
            .start()
        val late = Thread { if (!process.waitFor(3, TimeUnit.MINUTES)) process.destroyForcibly() }.apply { isDaemon = true; start() }
        val said = process.inputStream.bufferedReader().readText()
        late.join()
        if (process.exitValue() != 0) throw IOException(said.takeLast(300))
        return said
    }

    /** Of the thousand sites, only those that this app itself sends people to are compiled ahead; the others are read as before. */
    private val SCRIPT = """
import sys, zipfile, marshal, importlib.util as u
src, out = sys.argv[1:3]
sites = {'__init__', '_extractors', 'extractors', 'lazy_extractors', 'common', 'commonmistakes', 'commonprotocols', 'generic', 'openload', 'bilibili', 'youtube'}
def wanted(name):
    p = name.split('/')
    return name.endswith('.py') and (p[:2] != ['yt_dlp', 'extractor'] or p[2].removesuffix('.py') in sites)
with zipfile.ZipFile(src) as a, zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED) as b:
    for i in a.infolist():
        if i.filename.endswith('.pyc'): continue
        d = a.read(i)
        b.writestr(i, d)
        if wanted(i.filename):
            b.writestr(i.filename + 'c', u.MAGIC_NUMBER + bytes((1, 0, 0, 0)) + u.source_hash(d) + marshal.dumps(compile(d, i.filename, 'exec', dont_inherit=True)))
"""
}
