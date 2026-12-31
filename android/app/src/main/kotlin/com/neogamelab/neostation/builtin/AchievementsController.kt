package com.neogamelab.neostation.builtin

import android.app.Activity
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import android.widget.Toast
import com.neogamelab.neostation.R
import com.swordfish.libretrodroid.Achievements
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * RetroAchievements (softcore) for the built-in emulator. The player signs in
 * on NeoStation's RetroAchievements screen, and `BuiltInRaLogin` in Dart
 * leaves the username and token in a file read here.
 */
internal class AchievementsController(
    private val activity: Activity,
    private val scope: CoroutineScope,
    private val console: Int,
) : Achievements.Listener {
    private val loginFile = File(activity.filesDir, "builtin_ra.json")
    private var romPath: String? = null
    private var disc: ParcelFileDescriptor? = null
    private var userAgent = ""
    private var closed = false

    /** [path] and [descriptor] are as for [Achievements.loadGame]; this closes the latter. */
    fun start(path: String, descriptor: ParcelFileDescriptor? = null) {
        romPath = path
        disc = descriptor
        Achievements.create(this)
        userAgent = "NeoStation/${version()} (Android ${Build.VERSION.RELEASE}) " +
            Achievements.userAgentClause().decodeToString()
        val login = try {
            JSONObject(loginFile.readText())
        } catch (e: Exception) {
            return
        }
        val name = login.optString("username")
        val token = login.optString("token")
        if (name.isEmpty() || token.isEmpty()) return
        Achievements.loginWithToken(name.toByteArray(), token.toByteArray())
        load()
    }

    fun close() {
        if (closed) return
        closed = true
        Achievements.destroy()
        disc?.close()
    }

    fun onStateLoaded() = Achievements.reset()

    private fun load() {
        val path = romPath ?: return
        Achievements.loadGame(console, path.toByteArray(), disc?.fd ?: -1)
    }

    override fun onRequest(id: Long, url: ByteArray, postData: ByteArray?, contentType: ByteArray?) {
        val address = url.decodeToString()
        val type = contentType?.decodeToString()
        scope.launch(Dispatchers.IO) {
            var status = RETRY
            var body = ByteArray(0)
            try {
                val connection = URL(address).openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = TIMEOUT_MS
                    connection.readTimeout = TIMEOUT_MS
                    connection.setRequestProperty("User-Agent", userAgent)
                    if (postData != null) {
                        connection.doOutput = true
                        type?.let { connection.setRequestProperty("Content-Type", it) }
                        connection.outputStream.use { it.write(postData) }
                    }
                    val code = connection.responseCode
                    val stream = if (code < 400) connection.inputStream else connection.errorStream
                    body = stream?.use { it.readBytes() } ?: ByteArray(0)
                    status = code
                } finally {
                    connection.disconnect()
                }
            } catch (e: IOException) {
                // The URL and the data can hold the password or token: not logged.
                Log.w(TAG, "RetroAchievements request failed: ${e.javaClass.simpleName}")
            }
            Achievements.respond(id, body, status)
        }
    }

    override fun onLogin(result: Int, username: ByteArray?, token: ByteArray?, error: ByteArray?) {
        if (result == 0) return
        // A network failure keeps the token for next time.
        if (result == INVALID_CREDENTIALS || result == EXPIRED_TOKEN) loginFile.delete()
        toast(failure(error))
    }

    override fun onGameLoaded(title: ByteArray?, unlocked: Int, total: Int, error: ByteArray?) {
        toast(
            if (title != null) {
                activity.getString(
                    R.string.builtin_ra_progress, title.decodeToString(), unlocked, total,
                )
            } else {
                failure(error)
            },
        )
    }

    override fun onUnlocked(title: ByteArray, points: Int) =
        toast(activity.getString(R.string.builtin_ra_unlocked, title.decodeToString(), points))

    override fun onCompleted(title: ByteArray) =
        toast(activity.getString(R.string.builtin_ra_completed, title.decodeToString()))

    private fun failure(error: ByteArray?) =
        activity.getString(R.string.builtin_ra_failed, error?.decodeToString().orEmpty())

    private fun toast(message: String) {
        activity.runOnUiThread {
            Toast.makeText(activity.applicationContext, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun version(): String = try {
        activity.packageManager.getPackageInfo(activity.packageName, 0).versionName.orEmpty()
    } catch (e: Exception) {
        "0"
    }

    private companion object {
        const val TAG = "BuiltInAchievements"
        const val TIMEOUT_MS = 15_000

        // From rcheevos: RC_API_SERVER_RESPONSE_RETRYABLE_CLIENT_ERROR and rc_error.h.
        const val RETRY = -2
        const val INVALID_CREDENTIALS = -34
        const val EXPIRED_TOKEN = -35
    }
}
