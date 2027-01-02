package com.neogamelab.neostation.builtin

import com.swordfish.libretrodroid.Variable

/** How the emulator treats one system: its controls, and what it can afford. */
internal class SystemProfile private constructor(system: String, core: String) {
    val psp = core == "ppsspp"

    /** Plays with an analog stick; elsewhere the stick moves the d-pad. */
    val sticks = psp || system in STICKS

    /** Has a second stick, or buttons that act as one, such as the N64's C buttons. */
    val rightStick = system in STICKS

    /** Has a touch screen, so touches off the buttons go to the game. */
    val touch = system in TOUCH

    /** L2 and R2 rewind and fast forward here, rather than being the game's own. */
    val hotkeys = system !in OWN_TRIGGERS && system !in HEAVY

    /** States here are too large, or too slow to make, to keep many of. */
    val rewind = !psp && system !in HEAVY

    companion object {
        fun of(system: String, core: String) = SystemProfile(system, core)

        private val TOUCH = setOf("ds", "3ds")

        private val STICKS = setOf(
            "n64", "dc", "aw", "naomi", "naomi2", "naomigd", "gc", "wii", "ps2", "3ds", "model3",
        )

        private val HEAVY = STICKS + setOf(
            "ps1", "sat", "ds", "3do", "jagcd", "pcfx", "cdi",
            "arc", "mame", "fbneo", "cps1", "cps2", "cps3", "neogeo", "ngcd", "model2",
            "dos", "scummvm", "rpgmaker", "amiga", "ast", "pc98", "sharpx68000", "x1", "palm",
            "a2", "a2001", "vc4k", "bbcmicro",
        )

        // Computers and keypad consoles, whose cores put keys on L2 and R2.
        private val OWN_TRIGGERS = setOf(
            "2600", "vb", "5200", "atari800", "c64", "plus4", "vic20", "pet", "cpc", "msx",
            "zxspectrum", "zx81", "cv", "intv", "jag", "mo2", "chf", "pc88",
        )

        /** Core options that differ from the core's own defaults. */
        fun variables(core: String): Array<Variable> = when (core) {
            "ppsspp" -> arrayOf(Variable("ppsspp_frame_duplication", "enabled"))
            // The screens side by side fill a phone held sideways.
            "melonds" -> arrayOf(
                Variable("melonds_touch_mode", "Touch"),
                Variable("melonds_screen_layout", "Left/Right"),
            )
            "melondsds" -> arrayOf(
                Variable("melonds_touch_mode", "touch"),
                Variable("melonds_screen_layout1", "left-right"),
            )
            "desmume", "desmume2015" -> arrayOf(
                Variable("desmume_pointer_type", "touch"),
                Variable("desmume_screens_layout", "left/right"),
            )
            "citra" -> arrayOf(
                Variable("citra_touch_touchscreen", "enabled"),
                Variable("citra_layout_option", "Side by Side"),
            )
            // Its other renderers need Vulkan, which the engine doesn't have.
            "pcee2" -> arrayOf(Variable("pcsx2_renderer", "software"))
            else -> emptyArray()
        }
    }
}
