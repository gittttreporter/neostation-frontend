package com.neogamelab.neostation.builtin

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZFileOptions

/** A ROM copied into the cache, where a core can open it by path. */
internal class LoadedRom(val file: File, val saveName: String)

internal class OpenRom(val descriptor: ParcelFileDescriptor, val fileName: String)

internal object RomFiles {
    private const val MAX_7Z_MEMORY_KB = 256 * 1024

    /** Copies the ROM at [location] (content URI, file URI or path). Call off the main thread. */
    fun load(context: Context, location: String, extensions: Set<String>): LoadedRom {
        val uri = toUri(location)
        val name = displayName(context, uri)
        val extension = name.substringAfterLast('.', "").lowercase()
        val dir = File(context.cacheDir, "builtin").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }

        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Cannot open $name")
        val file = input.use {
            when (extension) {
                "zip" -> unzip(it, dir, extensions)
                "7z" -> un7z(it, dir, extensions)
                in extensions -> copy(it, File(dir, "rom.$extension"))
                else -> throw IOException("Unsupported file type: .$extension")
            }
        }
        return LoadedRom(file, name.substringBeforeLast('.'))
    }

    /** Opens a large ROM where it is, so the core can read it without a copy. */
    fun open(context: Context, location: String, extensions: Set<String>): OpenRom {
        val uri = toUri(location)
        val name = displayName(context, uri)
        val extension = name.substringAfterLast('.', "").lowercase()
        if (extension !in extensions) throw IOException("Unsupported file type: .$extension")
        val descriptor = if (uri.scheme == "file") {
            ParcelFileDescriptor.open(File(uri.path!!), ParcelFileDescriptor.MODE_READ_ONLY)
        } else {
            context.contentResolver.openFileDescriptor(uri, "r")
        } ?: throw IOException("Cannot open $name")
        return OpenRom(descriptor, name)
    }

    private fun toUri(location: String): Uri =
        if (location.startsWith("/")) Uri.fromFile(File(location)) else Uri.parse(location)

    private fun unzip(input: InputStream, dir: File, extensions: Set<String>): File {
        val zip = ZipInputStream(input)
        while (true) {
            val entry = zip.nextEntry ?: break
            val extension = entry.name.substringAfterLast('.', "").lowercase()
            // The entry's own name is never used as a path.
            if (!entry.isDirectory && extension in extensions) {
                return copy(zip, File(dir, "rom.$extension"))
            }
        }
        throw IOException("No playable ROM in the zip file")
    }

    private fun un7z(input: InputStream, dir: File, extensions: Set<String>): File {
        // 7z is read from its end, so it needs a file that can seek.
        val archive = copy(input, File(dir, "archive.7z"))
        try {
            val options = SevenZFileOptions.builder()
                .withMaxMemoryLimitInKb(MAX_7Z_MEMORY_KB)
                .build()
            FileInputStream(archive).use { stream ->
                SevenZFile(stream.channel, options).use { sevenZ ->
                    while (true) {
                        val entry = sevenZ.nextEntry ?: break
                        val extension = entry.name.substringAfterLast('.', "").lowercase()
                        // The entry's own name is never used as a path.
                        if (!entry.isDirectory && extension in extensions) {
                            return copy(sevenZ.getInputStream(entry), File(dir, "rom.$extension"))
                        }
                    }
                }
            }
            throw IOException("No playable ROM in the 7z file")
        } finally {
            archive.delete()
        }
    }

    private fun copy(input: InputStream, target: File): File {
        target.outputStream().use { input.copyTo(it) }
        return target
    }

    private fun displayName(context: Context, uri: Uri): String {
        if (uri.scheme == "content") {
            context.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) return it.getString(0) }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "rom"
    }
}
