import java.io.DataOutputStream
import java.security.MessageDigest
import org.tukaani.xz.ARM64Options
import org.tukaani.xz.FilterOptions
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.X86Options
import org.tukaani.xz.XZOutputStream

buildscript {
    repositories { mavenCentral() }
    dependencies { classpath("org.tukaani:xz:1.13") }
}

/**
 * Packs the programs that come with the apps into one file, about a third smaller than a zip. Both apps unpack it on
 * their first start, see EngineBox.kt. A value is the content of a file, or the path a link points to.
 * The file is named after its content, so that the apps notice another one.
 */
project.extra["packBox"] = fun(files: Map<String, Any>, dir: File, arm: Boolean) {
    dir.deleteRecursively()
    dir.mkdirs()
    val box = File(dir, "box")
    // Alike next to alike, which packs best: programs last, the rest by the kind of file.
    fun program(path: String) = path.endsWith(".so") || ".so." in path || path.endsWith(".dylib") || path.endsWith(".dll") || '.' !in path.substringAfterLast('/')
    val order = files.entries.sortedWith(compareBy({ program(it.key) }, { it.key.substringAfterLast('.') }, { it.key }))
    // A reader needs as much memory as the dictionary is large.
    val packing = LZMA2Options(9).apply { dictSize = 16 shl 20 }
    val filters: Array<FilterOptions> = if (arm) arrayOf(ARM64Options(), packing) else arrayOf(X86Options(), packing)
    val content = MessageDigest.getInstance("SHA-256")
    java.security.DigestOutputStream(XZOutputStream(box.outputStream().buffered(), filters), content).use { packed ->
        val out = DataOutputStream(packed)
        for ((path, value) in order) {
            out.writeUTF(path)
            out.writeUTF(value as? String ?: "")
            if (value is ByteArray) { out.writeInt(value.size); out.write(value) }
        }
        out.writeUTF("")
    }
    check(box.renameTo(File(dir, content.digest().take(6).joinToString("") { "%02x".format(it) } + ".xz")))
}
