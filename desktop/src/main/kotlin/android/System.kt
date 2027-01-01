@file:Suppress("PackageDirectoryMismatch", "unused")

package android.os

object SystemClock { fun elapsedRealtime(): Long = System.nanoTime() / 1_000_000 }
class Bundle
