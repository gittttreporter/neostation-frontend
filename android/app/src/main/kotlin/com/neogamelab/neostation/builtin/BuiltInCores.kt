package com.neogamelab.neostation.builtin

import android.content.Context
import android.os.Build
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A libretro core, pinned to one release of LemuroidCores and checked by SHA-256. */
internal class BuiltInCore(
    val name: String,
    val extensions: Set<String>,
    private val sha256: Map<String, String>,
) {
    private val fileName = "lib${name}_libretro_android.so"

    /** Returns the core on disk, downloading it on first use. Call off the main thread. */
    fun obtain(context: Context): File {
        val abi = Build.SUPPORTED_ABIS.firstOrNull { it in sha256 }
            ?: throw IOException("No $name core for this device")
        val expected = sha256.getValue(abi)
        val dir = File(context.filesDir, "builtin/cores/$VERSION").apply { mkdirs() }
        val core = File(dir, fileName)
        if (core.isFile && hash(core) == expected) return core

        val url = URL("$BASE/$VERSION/lemuroid_core_$name/src/main/jniLibs/$abi/$fileName")
        val partial = File(dir, "$fileName.download")
        try {
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw IOException("Core download failed: HTTP ${connection.responseCode}")
                }
                connection.inputStream.use { input ->
                    partial.outputStream().use { input.copyTo(it) }
                }
            } finally {
                connection.disconnect()
            }
            if (hash(partial) != expected) throw IOException("Core checksum mismatch: $name")
            if (!partial.renameTo(core)) throw IOException("Cannot save core: $name")
            return core
        } finally {
            partial.delete()
        }
    }

    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val VERSION = "1.18"
        private const val BASE = "https://github.com/Swordfish90/LemuroidCores/raw"
        private const val TIMEOUT_MS = 20_000

        fun byName(name: String?): BuiltInCore? = ALL[name]

        private val ALL: Map<String, BuiltInCore>
            get() = listOf(
                BuiltInCore(
                    "fceumm",
                    setOf("nes", "fds", "unf", "unif"),
                    mapOf(
                        "arm64-v8a" to
                            "dd8d04bbd203abde4559d53e878c9937a8a9d862eb95dd0d67d9719dca509666",
                        "armeabi-v7a" to
                            "7f0f3c8f5b0f3f2b6ba6721b768d29c0abc758b6c295ac269a88862a371add37",
                        "x86_64" to
                            "9791d77d1674db2736342165c8035005cf1b7dbd41ae734e5f293d602137ef0d",
                    ),
                ),
                BuiltInCore(
                    "snes9x",
                    setOf("sfc", "smc", "swc", "fig", "bs"),
                    mapOf(
                        "arm64-v8a" to
                            "59a0f4c1c5067467e6ef132a6764da2758f7687e05ee3c2d386cfbade99951c5",
                        "armeabi-v7a" to
                            "362152298679157f322348e9cbea37f87a0c313a2d59cf787d30e531c3be99a5",
                        "x86_64" to
                            "823f9e2840bdc2ab0f8d4be593f24b1874d99435710fc900fc8d1bf4eaeff5e9",
                    ),
                ),
                BuiltInCore(
                    "gambatte",
                    setOf("gb", "gbc", "dmg"),
                    mapOf(
                        "arm64-v8a" to
                            "d10b923679f6d117370a7369204fe80d749c8d857b03b30565178d8fcaca8fcc",
                        "armeabi-v7a" to
                            "ad00ae623da46a7165b8a156e34609f2899daf0ef0c3fa2e415ced880132948a",
                        "x86_64" to
                            "9221d27a47efbecf29a23ea686982b59fdbdfde9a6b7d234211dee7462ad5846",
                    ),
                ),
                BuiltInCore(
                    "mgba",
                    setOf("gba", "gb", "gbc"),
                    mapOf(
                        "arm64-v8a" to
                            "a1ff030b245016dea59a8cb56d56d7810491af07bc11a1b20ac4dce2908194be",
                        "armeabi-v7a" to
                            "8d82c88a50f8708dccb9e7e4c22884b9600b462bbd8251435118c2820f90e461",
                        "x86_64" to
                            "712643e18990e6e9d8e4d61b2444f89567a4a2aeb1f4faed7cfb6cc77ca8a8b2",
                    ),
                ),
                BuiltInCore(
                    "genesis_plus_gx",
                    setOf("md", "gen", "smd", "bin", "68k", "sgd"),
                    mapOf(
                        "arm64-v8a" to
                            "20723c106d23177dc38f69b1415021ed7acec0ac54927dca3cbb0e20937692e1",
                        "armeabi-v7a" to
                            "9c26ef5a81681aa24234c430af647129b79b6930bbaf3380e83240740feac7b1",
                        "x86_64" to
                            "f943eeb7226233fd5825a2a9d22f7765ecc0217e4bddefefae25d0fe0c4a60e6",
                    ),
                ),
            ).associateBy { it.name }
    }
}
