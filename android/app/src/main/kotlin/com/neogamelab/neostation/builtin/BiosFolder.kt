package com.neogamelab.neostation.builtin

import android.os.Environment
import java.io.File

/** Where the cores look for BIOS files: a folder the player can reach. */
internal object BiosFolder {
    private const val NAME = "NeoStation/bios"

    /** The shared folder, or [fallback] when storage access was not granted. */
    @Suppress("DEPRECATION")
    fun find(fallback: File): File {
        val shared = File(Environment.getExternalStorageDirectory(), NAME)
        return if ((shared.isDirectory || shared.mkdirs()) && shared.canWrite()) {
            shared
        } else {
            fallback.apply { mkdirs() }
        }
    }

    /**
     * The files of [wanted] (comma separated) to ask the player for: all of them
     * when none is there, else none, as one region's or model's BIOS is enough.
     */
    fun missing(folder: File, wanted: String?): List<String> {
        val files = wanted.orEmpty().split(',').filter { it.isNotEmpty() }
        return if (files.any { present(File(folder, it)) }) emptyList() else files
    }

    private fun present(file: File) =
        file.isFile || file.isDirectory && !file.list().isNullOrEmpty()
}
