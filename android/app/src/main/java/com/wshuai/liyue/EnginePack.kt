package com.wshuai.liyue

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException

/**
 * Python compiles source code again on every run unless it finds it compiled. This keeps yt-dlp and Python's own
 * library compiled and compressed: yt-dlp then starts about four times faster, and both take a third less space.
 */
internal object EnginePack {
    private const val DONE = "engine_packed"

    /** Packs what has changed since the last time, for example after an update. Blocking, takes seconds. */
    fun packIfDue() {
        try {
            packPython()
            packYtDlp()
        } catch (e: IOException) {
            // The engine works as it is, only slower.
            Log.w("Liyue", "Could not pack the engine", e)
        }
    }

    /** Python reads its library from a zip named after its version if there is one. */
    private fun packPython() {
        val home = Engine.home
        if (File(home, "usr/lib").listFiles().orEmpty().any { it.name.startsWith("python") && it.extension == "zip" }) return
        val packed = File(home.path + ".new")
        val old = File(home.path + ".old")
        try {
            packed.deleteRecursively()
            old.deleteRecursively()
            Engine.ask("-c", PYTHON, home.path, packed.path)
            if (Engine.ask(Engine.file.path, "--version", home = packed).isBlank()) throw IOException("The packed Python does not start")
            packed.settle()
            // Should the app end in between, Python is missing and is unpacked again on the next start.
            Engine.betweenRuns { if (!home.renameTo(old) || !packed.renameTo(home)) throw IOException("Could not replace Python") }
        } finally {
            packed.deleteRecursively()
            old.deleteRecursively()
        }
    }

    /** The source stays in it: should a later app version bring another Python, that one passes over the compiled form. */
    private fun packYtDlp() {
        val ctx = App.instance
        val app = ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode
        fun mark() = Engine.file.let { "$app:${it.length()}:${it.lastModified()}" }
        val prefs = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
        if (prefs.getString(DONE, null) == mark()) return
        val packed = File(Engine.file.path + ".new")
        try {
            val began = System.currentTimeMillis()
            Engine.ask("-c", YT_DLP, Engine.file.path, packed.path)
            if (Engine.ask(packed.path, "--version").isBlank()) throw IOException("The packed engine does not start")
            packed.settle()
            val took = System.currentTimeMillis() - began
            val done = Engine.betweenRuns {
                if (!packed.renameTo(Engine.file)) throw IOException("Could not replace the engine")
                prefs.edit().putString(DONE, mark()).apply()
            }
            if (done) Log.i("Liyue", "engine packed in $took ms")
        } finally {
            packed.delete()
        }
    }

    /** Copies Python's folder, with its library compiled in a zip. What is needed to read a zip, and packages that bring native code, stay files. */
    private val PYTHON = """
import sys, os, shutil, zipfile, marshal, importlib.util as u
old, new = sys.argv[1:3]
lib = 'usr/lib/python%d.%d' % sys.version_info[:2]
target = os.path.join(new, 'usr/lib/python%d%d.zip' % sys.version_info[:2])
os.makedirs(os.path.dirname(target))
with zipfile.ZipFile(target, 'w', zipfile.ZIP_DEFLATED) as z:
    for folder, folders, names in os.walk(old):
        folders[:] = [f for f in folders if f != '__pycache__']
        place = os.path.relpath(folder, old)
        packs = (place + '/').startswith(lib + '/') and 'encodings' not in place and 'site-packages' not in place
        for n in names:
            a = os.path.join(folder, n)
            if packs and n.endswith('.py'):
                inner = os.path.relpath(a, os.path.join(old, lib))
                with open(a, 'rb') as f: code = compile(f.read(), inner, 'exec', dont_inherit=True)
                z.writestr(inner + 'c', u.MAGIC_NUMBER + bytes(12) + marshal.dumps(code))
            else:
                os.makedirs(os.path.join(new, place), exist_ok=True)
                shutil.copy2(a, os.path.join(new, place, n), follow_symlinks=False)
"""

    /** Of the thousand sites, only those that this app itself sends people to are compiled ahead; the others are read as before. */
    private val YT_DLP = """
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
        b.writestr(i, d, zipfile.ZIP_DEFLATED)
        if wanted(i.filename):
            b.writestr(i.filename + 'c', u.MAGIC_NUMBER + bytes((1, 0, 0, 0)) + u.source_hash(d) + marshal.dumps(compile(d, i.filename, 'exec', dont_inherit=True)), zipfile.ZIP_DEFLATED)
"""
}
