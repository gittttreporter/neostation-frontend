package com.neogamelab.neostation.builtin

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import android.text.InputType
import android.util.Log
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import com.neogamelab.neostation.R
import com.swordfish.libretrodroid.Achievements
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * RetroAchievements (softcore) for the built-in emulator. NeoStation itself
 * only holds the web API key, which can't unlock anything, so the player signs
 * in here once; only the token that comes back is kept.
 */
internal class AchievementsController(
    private val activity: Activity,
    private val scope: CoroutineScope,
    private val console: Int,
) : Achievements.Listener {
    private val prefs =
        activity.getSharedPreferences("retroachievements", Context.MODE_PRIVATE)
    private var romPath: String? = null
    private var disc: ParcelFileDescriptor? = null
    private var userAgent = ""
    private var closed = false

    private val username get() = prefs.getString(USER, null)

    /** [path] and [descriptor] are as for [Achievements.loadGame]; this closes the latter. */
    fun start(path: String, descriptor: ParcelFileDescriptor? = null) {
        romPath = path
        disc = descriptor
        Achievements.create(this)
        userAgent = "NeoStation/${version()} (Android ${Build.VERSION.RELEASE}) " +
            Achievements.userAgentClause().decodeToString()
        val name = username ?: return
        val token = prefs.getString(TOKEN, null) ?: return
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

    /** The menu entry: signs in, or shows who is signed in. */
    fun showAccount(onDismiss: () -> Unit) {
        val name = username
        val builder = AlertDialog.Builder(activity).setTitle(R.string.builtin_achievements)
        if (name != null) {
            builder.setMessage(activity.getString(R.string.builtin_ra_signed_in, name))
                .setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(R.string.builtin_ra_sign_out) { _, _ ->
                    prefs.edit().clear().apply()
                    Achievements.logout()
                }
        } else {
            val user = EditText(activity).apply {
                setHint(R.string.builtin_ra_username)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            val password = EditText(activity).apply {
                setHint(R.string.builtin_ra_password)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            val fields = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                val side = (24 * resources.displayMetrics.density).toInt()
                setPadding(side, 0, side, 0)
                addView(user)
                addView(password)
            }
            builder.setView(fields)
                .setPositiveButton(R.string.builtin_ra_sign_in) { _, _ ->
                    val typed = user.text.toString().trim()
                    val secret = password.text.toString()
                    if (typed.isNotEmpty() && secret.isNotEmpty()) {
                        Achievements.loginWithPassword(typed.toByteArray(), secret.toByteArray())
                        load()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
        }
        builder.setOnDismissListener { onDismiss() }.show()
    }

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
        if (result == 0 && username != null && token != null) {
            prefs.edit()
                .putString(USER, username.decodeToString())
                .putString(TOKEN, token.decodeToString())
                .apply()
        } else {
            // A network failure keeps the token for next time.
            if (result == INVALID_CREDENTIALS || result == EXPIRED_TOKEN) {
                prefs.edit().clear().apply()
            }
            toast(failure(error))
        }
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
        const val USER = "username"
        const val TOKEN = "token"
        const val TIMEOUT_MS = 15_000

        // From rcheevos: RC_API_SERVER_RESPONSE_RETRYABLE_CLIENT_ERROR and rc_error.h.
        const val RETRY = -2
        const val INVALID_CREDENTIALS = -34
        const val EXPIRED_TOKEN = -35
    }
}
