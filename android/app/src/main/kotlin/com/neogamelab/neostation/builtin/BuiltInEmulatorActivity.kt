package com.neogamelab.neostation.builtin

import android.app.Activity
import android.app.Dialog
import android.hardware.input.InputManager
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import com.neogamelab.neostation.R
import com.swordfish.libretrodroid.Rewind
import com.swordfish.libretrodroid.Variable
import com.swordfish.libretrodroid.VirtualFile
import com.swordfish.libretrodroid.session.LibretroDroidSession
import com.swordfish.libretrodroid.session.SessionConfig
import com.swordfish.libretrodroid.session.SessionState
import java.io.File
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Plays a game inside NeoStation with LibretroDroid, the engine behind Lemuroid.
 * Launched like any other emulator, with the extras ROM, CORE,
 * SYSTEM, EXT (the file types the system's cores open, comma separated) and these
 * where they apply: RA (the RetroAchievements console id), LOAD "direct" (ROM is a
 * path, opened where it is) and BIOS (files to ask for, comma separated).
 */
class BuiltInEmulatorActivity : Activity(), InputManager.InputDeviceListener {
    private val scope = MainScope()
    private lateinit var surface: SurfaceView
    private lateinit var controls: TouchControls
    private lateinit var sramFile: File
    private lateinit var stateFile: File
    private var resumed = false
    private lateinit var profile: SystemProfile
    private var direct = false
    private var extensions = emptySet<String>()
    private var menu: Dialog? = null
    private var fastForward = false
    private var fastKey = false
    private var fastTrigger = false
    private var rewindTouch = false
    private var rewindKey = false
    private var rewindTrigger = false
    private var achievements: AchievementsController? = null
    private var romPath: String? = null
    private var gameName = ""
    private val held = mutableSetOf<Int>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // The engine allows one session; a previous screen may not be destroyed yet.
        owner?.endSession()
        owner = this

        surface = SurfaceView(this)
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = attachIfReady()

            override fun surfaceChanged(holder: SurfaceHolder, f: Int, w: Int, h: Int) = Unit

            override fun surfaceDestroyed(holder: SurfaceHolder) = detach()
        })
        profile = SystemProfile.of(
            system = intent.getStringExtra("SYSTEM").orEmpty(),
            core = intent.getStringExtra("CORE").orEmpty(),
        )
        direct = intent.getStringExtra("LOAD") == "direct"
        controls = TouchControls(
            this,
            profile = profile,
            send = { action, key -> LibretroDroidSession.sendKeyEvent(action, key) },
            stick = { right, x, y ->
                LibretroDroidSession.sendMotionEvent(
                    if (right) {
                        LibretroDroidSession.MOTION_SOURCE_ANALOG_RIGHT
                    } else {
                        LibretroDroidSession.MOTION_SOURCE_ANALOG_LEFT
                    },
                    x, y,
                )
            },
            touch = { x, y, pressed ->
                // The engine measures from -1 to 1; anything outside the picture lets go.
                if (pressed) {
                    LibretroDroidSession.sendTouchEvent(x * 2 - 1, y * 2 - 1)
                } else {
                    LibretroDroidSession.sendTouchEvent(OFF_SCREEN, OFF_SCREEN)
                }
            },
            onMenu = ::showMenu,
            rewind = if (profile.rewind) {
                { held ->
                    rewindTouch = held
                    updateSpeed()
                }
            } else {
                null
            },
            onFastForward = ::toggleFastForward,
        )
        val root = FrameLayout(this)
        root.addView(surface)
        root.addView(controls)
        setContentView(root)
        getSystemService(InputManager::class.java).registerInputDeviceListener(this, null)
        updateControls()

        val core = BuiltInCore.byName(intent.getStringExtra("CORE"))
        val location = intent.getStringExtra("ROM")
        extensions = intent.getStringExtra("EXT").orEmpty().split(',').toSet()
        if (core == null || location.isNullOrEmpty()) {
            fail(IllegalArgumentException("Missing CORE or ROM"))
            return
        }
        start(core, location, intent.getStringExtra("SYSTEM") ?: core.name)
    }

    private var sessionCreated = false
    private var attached = false

    private fun start(core: BuiltInCore, location: String, system: String) {
        scope.launch {
            try {
                val base = File(getExternalFilesDir(null) ?: filesDir, "builtin")
                val saves = File(base, "saves/${safe(system)}").apply { mkdirs() }
                val privateDir = File(base, "system").apply { mkdirs() }
                // PPSSPP's own files stay private: they belong to one core version.
                val systemDir = if (profile.psp) privateDir else BiosFolder.find(privateDir)
                val coreFile = withContext(Dispatchers.IO) {
                    if (profile.psp) {
                        BuiltInCore.installPpssppAssets(applicationContext, systemDir)
                    } else {
                        BuiltInCore.installAssets(applicationContext, core.name, systemDir)
                    }
                    core.obtain(applicationContext)
                }
                val missing = BiosFolder.missing(systemDir, intent.getStringExtra("BIOS"))
                if (missing.isNotEmpty()) {
                    toast(
                        getString(
                            R.string.builtin_bios_missing, missing.joinToString(), systemDir.path,
                        ),
                    )
                }
                val (game, saveName) = withContext(Dispatchers.IO) { openGame(core, location) }
                romPath = (game as? SessionConfig.GameSource.Path)?.path
                gameName = saveName
                sramFile = File(saves, "$saveName.srm")
                stateFile = File(saves, "$saveName.${core.name}.state")

                LibretroDroidSession.create(
                    SessionConfig(
                        coreFilePath = coreFile.absolutePath,
                        game = game,
                        systemDirectory = systemDir.absolutePath,
                        savesDirectory = saves.absolutePath,
                        variables = variables(core.name, systemDir),
                        glesVersion = SessionConfig.GlesVersion.GLES_3,
                        refreshRate = screenRefreshRate(),
                    ),
                    initialSram = sramFile.takeIf { it.isFile }?.readBytes(),
                )
                sessionCreated = true
                Rewind.setEnabled(profile.rewind)
                attachIfReady()
                LibretroDroidSession.state.collect { state ->
                    when (state) {
                        is SessionState.Ready -> {
                            startAchievements()
                            if (resumed) LibretroDroidSession.start()
                        }
                        is SessionState.Failed -> fail(state.error)
                        else -> Unit
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    private fun variables(core: String, systemDir: File): Array<Variable> {
        // YabaSanshiro refuses to start without a BIOS unless told to imitate one.
        val imitate = core == "yabasanshiro" &&
            !File(systemDir, "saturn_bios.bin").isFile &&
            !File(systemDir, "sega_101.bin").isFile
        return if (imitate) {
            arrayOf(Variable("yabasanshiro_force_hle_bios", "enabled"))
        } else {
            SystemProfile.variables(core)
        }
    }

    private fun toggleFastForward() {
        fastForward = !fastForward
        updateSpeed()
    }

    private fun updateSpeed() {
        if (!sessionCreated) return
        val fast = fastForward || fastKey || fastTrigger
        LibretroDroidSession.frameSpeed = if (fast) FAST_FORWARD_SPEED else 1
        if (profile.rewind) Rewind.setActive(rewindTouch || rewindKey || rewindTrigger)
    }

    /** Lets go of everything held, as its release may never arrive. */
    private fun releaseSpeedKeys() {
        fastKey = false
        fastTrigger = false
        rewindTouch = false
        rewindKey = false
        rewindTrigger = false
        triggers.clear()
        updateSpeed()
    }

    private fun startAchievements() {
        val console = intent.getStringExtra("RA")?.toIntOrNull() ?: return
        if (achievements != null) return
        val path = romPath
        if (path != null && direct) {
            startDirectAchievements(console, path)
            return
        }
        if (path != null) {
            achievements = AchievementsController(this, scope, console).also { it.start(path) }
            return
        }
        // A disc image is read in place, through its own descriptor.
        val location = intent.getStringExtra("ROM") ?: return
        val rom = try {
            RomFiles.open(applicationContext, location, extensions)
        } catch (e: Exception) {
            Log.w(TAG, "No achievements: cannot reopen the game", e)
            return
        }
        // A CSO is unpacked as it is read, so it is hashed as the ISO inside.
        val type = rom.fileName.substringAfterLast('.').lowercase()
        val name = "game." + if (type == "cso" || type == "chd") "iso" else type
        achievements = AchievementsController(this, scope, console)
            .also { it.start(name, rom.descriptor) }
    }

    private fun startDirectAchievements(console: Int, path: String) {
        val disc = if (path.endsWith(".m3u", ignoreCase = true)) firstDisc(File(path)) else File(path)
        if (!disc.extension.equals("chd", ignoreCase = true)) {
            achievements = AchievementsController(this, scope, console).also { it.start(disc.path) }
            return
        }
        // The CHD reader sees the first track only, and these keep their data on a later one.
        if (intent.getStringExtra("SYSTEM") in LATER_TRACK) return
        val descriptor = try {
            ParcelFileDescriptor.open(disc, ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (e: Exception) {
            Log.w(TAG, "No achievements: cannot reopen the disc", e)
            return
        }
        achievements = AchievementsController(this, scope, console)
            .also { it.start("game.iso", descriptor) }
    }

    private fun firstDisc(playlist: File): File {
        val first = runCatching { playlist.readLines() }.getOrDefault(emptyList())
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return playlist
        return if (first.startsWith("/")) File(first) else File(playlist.parentFile, first)
    }

    /** The game as the engine takes it, and the name its saves go under. */
    private fun openGame(core: BuiltInCore, location: String): Pair<SessionConfig.GameSource, String> {
        if (!profile.psp) {
            val rom = if (direct) {
                RomFiles.direct(applicationContext, location, extensions)
            } else {
                RomFiles.load(applicationContext, location, extensions)
            }
            return SessionConfig.GameSource.Path(rom.file.absolutePath) to rom.saveName
        }
        val rom = RomFiles.open(applicationContext, location, extensions)
        val file = VirtualFile("/virtual/file/path/${rom.fileName}", rom.descriptor)
        return SessionConfig.GameSource.VirtualFiles(listOf(file)) to
            rom.fileName.substringBeforeLast('.')
    }

    private fun attachIfReady() {
        if (owner !== this || !sessionCreated || attached || !surface.holder.surface.isValid) return
        LibretroDroidSession.attach(surface)
        attached = true
    }

    private fun detach() {
        if (owner !== this || !attached) return
        LibretroDroidSession.detach()
        attached = false
    }

    private val isReady get() =
        owner === this && sessionCreated && LibretroDroidSession.state.value is SessionState.Ready

    override fun onResume() {
        super.onResume()
        resumed = true
        hideSystemBars()
        if (isReady) LibretroDroidSession.start()
    }

    override fun onPause() {
        resumed = false
        releaseSpeedKeys()
        if (isReady) {
            saveSram()
            LibretroDroidSession.stop()
        }
        super.onPause()
    }

    override fun onDestroy() {
        getSystemService(InputManager::class.java).unregisterInputDeviceListener(this)
        menu?.dismiss()
        endSession()
        super.onDestroy()
        // Cores keep global state, so each game gets a fresh ":player" process.
        if (isFinishing && owner == null) Process.killProcess(Process.myPid())
    }

    private fun endSession() {
        scope.cancel()
        if (owner !== this) return
        detach()
        // Before the core it reads from goes away.
        achievements?.close()
        achievements = null
        if (sessionCreated) LibretroDroidSession.destroy()
        sessionCreated = false
        owner = null
    }

    // Saves are written before the engine pauses or closes, so this waits for it.
    private fun saveSram() {
        runBlocking {
            val data = withTimeoutOrNull(SAVE_TIMEOUT_MS) { LibretroDroidSession.serializeSRAM() }
            if (data != null && data.isNotEmpty()) write(sramFile, data)
        }
    }

    private fun saveState() {
        scope.launch {
            try {
                write(stateFile, LibretroDroidSession.serializeState())
                toast(getString(R.string.builtin_state_saved))
            } catch (e: Exception) {
                Log.e(TAG, "Saving the state failed", e)
                toast(getString(R.string.builtin_state_failed))
            }
        }
    }

    private fun loadState() {
        scope.launch {
            val loaded = try {
                stateFile.isFile && LibretroDroidSession.unserializeState(stateFile.readBytes())
            } catch (e: Exception) {
                Log.e(TAG, "Loading the state failed", e)
                false
            }
            if (loaded) achievements?.onStateLoaded()
            if (!loaded) toast(getString(R.string.builtin_state_failed))
        }
    }

    private fun write(target: File, data: ByteArray) {
        val partial = File(target.path + ".tmp")
        partial.writeBytes(data)
        if (!partial.renameTo(target)) Log.e(TAG, "Cannot replace ${target.name}")
    }

    private fun showMenu() {
        if (menu?.isShowing == true) return
        if (!isReady) {
            finish()
            return
        }
        held.forEach { LibretroDroidSession.sendKeyEvent(KeyEvent.ACTION_UP, it) }
        held.clear()
        releaseSpeedKeys()
        LibretroDroidSession.stop()
        val dialog = NeoDialog(this, "${getString(R.string.builtin_this_game)} · $gameName")
            .item(getString(R.string.builtin_resume), R.drawable.builtin_ic_play)
            .item(getString(R.string.builtin_save_state), R.drawable.builtin_ic_save, action = ::saveState)
            .item(getString(R.string.builtin_load_state), R.drawable.builtin_ic_load, action = ::loadState)
            .item(
                getString(R.string.builtin_fast_forward),
                R.drawable.builtin_ic_fast,
                checked = fastForward,
                action = ::toggleFastForward,
            )
            .item(getString(R.string.builtin_quit), R.drawable.builtin_ic_quit, action = ::finish)
        if (profile.hotkeys && InputDevice.getDeviceIds().any(::isController)) {
            dialog.note(
                getString(
                    if (profile.rewind) R.string.builtin_hotkeys else R.string.builtin_hotkey_fast,
                ),
            )
        }
        menu = dialog.show(::resumeGame)
    }

    private fun resumeGame() {
        if (resumed && !isFinishing && isReady) LibretroDroidSession.start()
        hideSystemBars()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) showMenu()
            return true
        }
        if (profile.hotkeys && (event.keyCode == KeyEvent.KEYCODE_BUTTON_L2 ||
                event.keyCode == KeyEvent.KEYCODE_BUTTON_R2)
        ) {
            val down = event.action == KeyEvent.ACTION_DOWN
            if (event.keyCode == KeyEvent.KEYCODE_BUTTON_L2) rewindKey = down else fastKey = down
            updateSpeed()
            return true
        }
        // Controllers name the bottom button A, libretro names it B.
        val key = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> KeyEvent.KEYCODE_BUTTON_B
            KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_BUTTON_A
            KeyEvent.KEYCODE_BUTTON_X -> KeyEvent.KEYCODE_BUTTON_Y
            KeyEvent.KEYCODE_BUTTON_Y -> KeyEvent.KEYCODE_BUTTON_X
            in GAME_KEYS -> event.keyCode
            else -> return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN) held.add(key) else held.remove(key)
        LibretroDroidSession.sendKeyEvent(event.action, key, port(event.device))
        if (KeyEvent.KEYCODE_BUTTON_SELECT in held && KeyEvent.KEYCODE_BUTTON_START in held) {
            showMenu()
        }
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK)) {
            return super.dispatchGenericMotionEvent(event)
        }
        // Many controllers report the triggers as axes rather than buttons.
        val left = maxOf(
            event.getAxisValue(MotionEvent.AXIS_LTRIGGER),
            event.getAxisValue(MotionEvent.AXIS_BRAKE),
        ) > 0.5f
        val right = maxOf(
            event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
            event.getAxisValue(MotionEvent.AXIS_GAS),
        ) > 0.5f
        val port = port(event.device)
        if (!profile.hotkeys) {
            sendTrigger(KeyEvent.KEYCODE_BUTTON_L2, left, port)
            sendTrigger(KeyEvent.KEYCODE_BUTTON_R2, right, port)
        } else if (left != rewindTrigger || right != fastTrigger) {
            rewindTrigger = left
            fastTrigger = right
            updateSpeed()
        }
        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val stickX = event.getAxisValue(MotionEvent.AXIS_X)
        val stickY = event.getAxisValue(MotionEvent.AXIS_Y)
        if (profile.sticks) {
            LibretroDroidSession.sendMotionEvent(
                LibretroDroidSession.MOTION_SOURCE_ANALOG_LEFT, stickX, stickY, port,
            )
        }
        if (profile.rightStick) {
            LibretroDroidSession.sendMotionEvent(
                LibretroDroidSession.MOTION_SOURCE_ANALOG_RIGHT,
                event.getAxisValue(MotionEvent.AXIS_Z),
                event.getAxisValue(MotionEvent.AXIS_RZ),
                port,
            )
        }
        // The other systems have no stick, so there it drives the d-pad too.
        val x = if (hatX != 0f || profile.sticks) hatX else digital(stickX)
        val y = if (hatY != 0f || profile.sticks) hatY else digital(stickY)
        LibretroDroidSession.sendMotionEvent(LibretroDroidSession.MOTION_SOURCE_DPAD, x, y, port)
        return true
    }

    private val triggers = mutableSetOf<Pair<Int, Int>>()

    /** Sends a trigger axis as a button, when it changes. */
    private fun sendTrigger(key: Int, down: Boolean, port: Int) {
        val changed = if (down) triggers.add(port to key) else triggers.remove(port to key)
        if (!changed) return
        val action = if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
        LibretroDroidSession.sendKeyEvent(action, key, port)
    }

    private fun digital(value: Float) = if (value > 0.5f) 1f else if (value < -0.5f) -1f else 0f

    private fun port(device: InputDevice?) = ((device?.controllerNumber ?: 1) - 1).coerceIn(0, 3)

    override fun onInputDeviceAdded(deviceId: Int) = updateControls()

    override fun onInputDeviceRemoved(deviceId: Int) = updateControls()

    override fun onInputDeviceChanged(deviceId: Int) = updateControls()

    private fun updateControls() {
        val hasPad = InputDevice.getDeviceIds().any(::isController)
        controls.showPad(!hasPad)
    }

    private fun isController(id: Int) = (InputDevice.getDevice(id)?.controllerNumber ?: 0) > 0

    @Suppress("DEPRECATION")
    private fun screenRefreshRate(): Float =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display?.refreshRate ?: 60f
        } else {
            windowManager.defaultDisplay.refreshRate
        }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    private fun fail(error: Throwable) {
        Log.e(TAG, "Cannot run the game", error)
        toast(getString(R.string.builtin_failed, error.message ?: error.javaClass.simpleName))
        finish()
    }

    private fun toast(message: String) =
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()

    private fun safe(name: String) = name.replace(Regex("[^A-Za-z0-9_-]"), "_")

    private companion object {
        const val TAG = "BuiltInEmulator"
        const val SAVE_TIMEOUT_MS = 2_000L
        const val FAST_FORWARD_SPEED = 3
        const val OFF_SCREEN = -10f
        val LATER_TRACK = setOf("pccd", "tgcd", "dc", "naomigd", "pcfx", "jagcd")

        var owner: BuiltInEmulatorActivity? = null

        val GAME_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_BUTTON_SELECT,
            KeyEvent.KEYCODE_BUTTON_L1,
            KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_L2,
            KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_THUMBL,
            KeyEvent.KEYCODE_BUTTON_THUMBR,
        )
    }
}
