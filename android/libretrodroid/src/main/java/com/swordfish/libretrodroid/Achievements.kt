// Added by NeoStation: RetroAchievements for the running game.
package com.swordfish.libretrodroid

/** Softcore RetroAchievements. Text is passed as UTF-8 bytes. */
object Achievements {
    /** Called from whichever thread the engine is on. */
    interface Listener {
        /** Send this to the server, then answer with [respond]. */
        fun onRequest(id: Long, url: ByteArray, postData: ByteArray?, contentType: ByteArray?)

        fun onLogin(result: Int, username: ByteArray?, token: ByteArray?, error: ByteArray?)

        fun onGameLoaded(title: ByteArray?, unlocked: Int, total: Int, error: ByteArray?)

        fun onUnlocked(title: ByteArray, points: Int)

        fun onCompleted(title: ByteArray)
    }

    init {
        System.loadLibrary("libretrodroid")
    }

    external fun create(listener: Listener)

    external fun destroy()

    external fun loginWithPassword(username: ByteArray, password: ByteArray)

    external fun loginWithToken(username: ByteArray, token: ByteArray)

    external fun logout()

    /**
     * Call once the engine is running the game. [path] is the ROM file, or,
     * for a game held as a descriptor [fd] (else -1), a name giving its type.
     * The descriptor must stay open until [destroy].
     */
    external fun loadGame(console: Int, path: ByteArray, fd: Int)

    /** [status] is the HTTP status, or negative when the request never got one. */
    external fun respond(id: Long, body: ByteArray, status: Int)

    external fun reset()

    external fun userAgentClause(): ByteArray
}
