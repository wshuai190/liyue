package com.wshuai.liyue

import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Paths
import org.tukaani.xz.XZInputStream

/**
 * Returns once this file, or everything in this folder, is on the storage itself. Written files stay in memory for up
 * to a minute; when the power goes in that time they are there afterwards, but empty.
 */
internal fun File.settle() = walk().filter { it.isFile && !Files.isSymbolicLink(it.toPath()) }.forEach { f -> RandomAccessFile(f, "rw").use { it.fd.sync() } }

/** Reads the file with Python, yt-dlp and the like that engine/box.gradle.kts has packed. */
internal object EngineBox {
    /** Blocking. Throws if anything is missing or damaged; [into] is then incomplete. */
    fun unpack(packed: InputStream, into: File) {
        val root = into.canonicalFile
        DataInputStream(XZInputStream(packed.buffered(64 * 1024))).use { box ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val path = box.readUTF()
                if (path.isEmpty()) break
                val file = File(root, path)
                if (!file.canonicalFile.toPath().startsWith(root.toPath())) throw IOException("bad path in the engine file")
                file.parentFile!!.mkdirs()
                val target = box.readUTF()
                if (target.isNotEmpty()) { Files.createSymbolicLink(file.toPath(), Paths.get(target)); continue }
                var left = box.readInt()
                file.outputStream().use { out ->
                    while (left > 0) {
                        val n = box.read(buffer, 0, minOf(left, buffer.size))
                        if (n < 0) throw EOFException()
                        out.write(buffer, 0, n)
                        left -= n
                    }
                }
            }
            // Only the very end tells whether everything before it was right.
            if (box.read() != -1) throw IOException("the engine file goes on after its end")
        }
    }
}
