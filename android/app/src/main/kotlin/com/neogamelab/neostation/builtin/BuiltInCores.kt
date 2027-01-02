package com.neogamelab.neostation.builtin

import android.content.Context
import android.os.Build
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * A libretro core. With [sha256] it is pinned to one release of LemuroidCores and
 * checked. Without, it is the latest build from libretro's own server, trusted on
 * HTTPS alone, as RetroArch does, and kept once downloaded.
 */
internal class BuiltInCore(
    val name: String,
    private val sha256: Map<String, String>? = null,
) {
    /** Returns the core on disk, downloading it on first use. Call off the main thread. */
    fun obtain(context: Context): File {
        val abi = Build.SUPPORTED_ABIS.firstOrNull {
            if (sha256 != null) it in sha256 else it in BUILDBOT_ABIS
        } ?: throw IOException("No $name core for this device")
        return if (sha256 != null) pinned(context, abi, sha256.getValue(abi)) else latest(context, abi)
    }

    private fun pinned(context: Context, abi: String, expected: String): File {
        val fileName = "lib${name}_libretro_android.so"
        val dir = File(context.filesDir, "builtin/cores/$VERSION").apply { mkdirs() }
        val core = File(dir, fileName)
        val url = "$BASE/$VERSION/lemuroid_core_$name/src/main/jniLibs/$abi/$fileName"
        downloadVerified(url, core, expected)
        return core
    }

    private fun latest(context: Context, abi: String): File {
        val fileName = "${name}_libretro_android.so"
        val dir = File(context.filesDir, "builtin/cores/latest").apply { mkdirs() }
        val core = File(dir, fileName)
        if (core.isFile) return core

        val archive = File(dir, "$fileName.zip")
        val partial = File(dir, "$fileName.part")
        try {
            download("$BUILDBOT/$abi/$fileName.zip", archive)
            ZipInputStream(archive.inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: throw IOException("No core in the download")
                    if (entry.name == fileName) break
                }
                partial.outputStream().use { zip.copyTo(it) }
            }
            if (!partial.renameTo(core)) throw IOException("Cannot save core: $name")
            return core
        } finally {
            archive.delete()
            partial.delete()
        }
    }

    companion object {
        private const val VERSION = "1.18"
        private const val BASE = "https://github.com/Swordfish90/LemuroidCores/raw"
        private const val BUILDBOT = "https://buildbot.libretro.com/nightly/android/latest"
        private const val ASSETS = "https://buildbot.libretro.com/assets/system"
        private val ASSET_PACKS = mapOf(
            "bluemsx" to "blueMSX",
            "dolphin" to "Dolphin",
            "mame2003" to "MAME 2003",
            "mame2003_plus" to "MAME 2003-Plus",
            "pcee2" to "LRPS2",
            "scummvm" to "ScummVM",
        )
        private val BUILDBOT_ABIS = setOf("arm64-v8a", "armeabi-v7a", "x86_64")
        private const val TIMEOUT_MS = 20_000
        private const val PPSSPP_ASSETS =
            "eb9fd78c91f5045fb047141d4c824366c45282cae1bbb47d16e0b6c45f417256"

        /** The files PPSSPP needs next to it, unpacked into [systemDir]/PPSSPP. */
        fun installPpssppAssets(context: Context, systemDir: File) {
            val target = File(systemDir, "PPSSPP")
            val marker = File(target, ".neostation-$VERSION")
            if (marker.isFile) return

            val archive = File(context.cacheDir, "ppsspp-assets.zip")
            try {
                downloadVerified("$BASE/$VERSION/assets/ppsspp.zip", archive, PPSSPP_ASSETS)
                unpack(archive, target)
                marker.createNewFile()
            } finally {
                archive.delete()
            }
        }

        /**
         * The data files [core] can't work without, from libretro's own server, put
         * in [systemDir] once. They never replace a file that is already there.
         */
        fun installAssets(context: Context, core: String, systemDir: File) {
            val pack = ASSET_PACKS[core] ?: return
            val marker = File(systemDir, ".neostation-${pack.lowercase()}")
            if (marker.isFile) return

            val archive = File(context.cacheDir, "core-assets.zip")
            try {
                download("$ASSETS/${pack.replace(" ", "%20")}.zip", archive)
                unpack(archive, systemDir)
                marker.createNewFile()
            } finally {
                archive.delete()
            }
        }

        private fun unpack(archive: File, target: File) {
            target.mkdirs()
            val root = target.canonicalPath + File.separator
            ZipInputStream(archive.inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val file = File(target, entry.name)
                    if (entry.isDirectory) {
                        if (file.canonicalPath.plus(File.separator).startsWith(root)) file.mkdirs()
                        continue
                    }
                    if (!file.canonicalPath.startsWith(root)) {
                        throw IOException("Unsafe path in ${archive.name}")
                    }
                    if (file.exists()) continue
                    file.parentFile?.mkdirs()
                    // Under another name until whole, as an existing file is kept.
                    val partial = File(file.path + ".part")
                    partial.outputStream().use { zip.copyTo(it) }
                    if (!partial.renameTo(file)) throw IOException("Cannot save ${file.name}")
                }
            }
        }

        private fun downloadVerified(url: String, target: File, expected: String) {
            if (target.isFile && hash(target) == expected) return
            val partial = File(target.path + ".download")
            try {
                download(url, partial)
                if (hash(partial) != expected) throw IOException("Checksum mismatch: ${target.name}")
                if (!partial.renameTo(target)) throw IOException("Cannot save ${target.name}")
            } finally {
                partial.delete()
            }
        }

        private fun download(url: String, target: File) {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw IOException("Download failed: HTTP ${connection.responseCode}")
                }
                connection.inputStream.use { input ->
                    target.outputStream().use { input.copyTo(it) }
                }
            } finally {
                connection.disconnect()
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

        /** The pinned core of that name, or libretro's latest one. */
        fun byName(name: String?): BuiltInCore? = when {
            name == null || !NAME.matches(name) -> null
            else -> PINNED[name] ?: BuiltInCore(name)
        }

        private val NAME = Regex("[A-Za-z0-9_-]+")

        private val PINNED: Map<String, BuiltInCore>
            get() = listOf(
                BuiltInCore(
                    "fceumm",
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
                    mapOf(
                        "arm64-v8a" to
                            "20723c106d23177dc38f69b1415021ed7acec0ac54927dca3cbb0e20937692e1",
                        "armeabi-v7a" to
                            "9c26ef5a81681aa24234c430af647129b79b6930bbaf3380e83240740feac7b1",
                        "x86_64" to
                            "f943eeb7226233fd5825a2a9d22f7765ecc0217e4bddefefae25d0fe0c4a60e6",
                    ),
                ),
                BuiltInCore(
                    "ppsspp",
                    mapOf(
                        "arm64-v8a" to
                            "47a5d3e1d1b9072eafb0b5dc4894f27c881520238755ed1cfa7ad45f2380110a",
                        "armeabi-v7a" to
                            "6f5c3c88cb796090af0f50da2313cc03c87772d4356f944c0781ba2cc8462ca8",
                        "x86_64" to
                            "b8ab3f7d64e00349839dde9ea2fd000753c55c4555e724bed126e30362b9c5a4",
                    ),
                ),
            ).associateBy { it.name }
    }
}
