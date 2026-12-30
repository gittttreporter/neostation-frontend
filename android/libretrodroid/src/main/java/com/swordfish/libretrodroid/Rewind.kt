// Added by NeoStation: rewind.
package com.swordfish.libretrodroid

object Rewind {
    init {
        System.loadLibrary("libretrodroid")
    }

    /** Keeps states to rewind to; cores with very large states are skipped. */
    external fun setEnabled(enabled: Boolean)

    /** While true the game runs backwards. */
    external fun setActive(active: Boolean)
}
