// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.features.input.model

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.lifecycle.Observer
import org.dolphinemu.dolphinemu.features.input.model.controlleremu.EmulatedController
import org.dolphinemu.dolphinemu.features.settings.model.IntSetting
import java.security.MessageDigest

/**
 * Automatically assigns physical Android game controllers to enabled, unused GameCube ports and
 * emulated Wii Remotes. The two are handled independently, with separate saved profiles.
 *
 * The native input backend owns hotplug detection. This class observes its existing device-change
 * LiveData and runs only after DirectoryInitialization has completed native initialization.
 */
object ControllerAutoConfigurator {
    private const val TAG = "ControllerAutoConfig"
    private const val GC_PREFS = "automatic_gamecube_controller_profiles"
    private const val WII_PREFS = "automatic_wii_controller_profiles"
    private const val PROFILE_PREFIX = "controller."
    private const val PORT_COUNT = 4

    // SerialInterface::SIDEVICE_GC_CONTROLLER and WiimoteSource::Emulated
    private const val SI_GC_CONTROLLER = 6
    private const val WIIMOTE_EMULATED = 1

    private class Platform(
        val name: String,
        val prefs: SharedPreferences,
        val enabledSlots: List<Int>,
        val controller: (Int) -> EmulatedController,
        val bindings: (Int) -> List<AutoBinding>
    )

    private class Match(
        val identity: String,
        val profileKey: String,
        val qualifier: String,
        val savedSlot: Int,
        val savedQualifier: String?
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private var started = false
    private var appContext: Context? = null
    private var scanPending = false
    private val observer = Observer<Int> { scheduleScan() }

    @JvmStatic
    fun start(context: Context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            val applicationContext = context.applicationContext
            mainHandler.post { start(applicationContext) }
            return
        }
        if (started) return

        started = true
        appContext = context.applicationContext
        ControllerInterface.devicesChanged.observeForever(observer)

        // Native initialization can finish before Android's initial device enumeration callback.
        scheduleScan()
        Log.i(TAG, "Automatic controller configuration started")
    }

    private fun scheduleScan() {
        if (scanPending) return
        scanPending = true
        mainHandler.postDelayed({
            scanPending = false
            scan()
        }, 250)
    }

    private fun scan() {
        val context = appContext ?: return

        // Each platform is isolated so that a failure in one does not block the other.
        try {
            configure(
                Platform(
                    "GameCube",
                    context.getSharedPreferences(GC_PREFS, Context.MODE_PRIVATE),
                    (0 until PORT_COUNT).filter {
                        IntSetting.getSettingForSIDevice(it).int == SI_GC_CONTROLLER
                    },
                    { EmulatedController.getGcPad(it) },
                    { AutomaticGameCubeMapper.bindings(EmulatedController.getGcPad(it)) }
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Automatic GameCube configuration failed", e)
        }

        try {
            configure(
                Platform(
                    "Wii",
                    context.getSharedPreferences(WII_PREFS, Context.MODE_PRIVATE),
                    (0 until PORT_COUNT).filter {
                        IntSetting.getSettingForWiimoteSource(it).int == WIIMOTE_EMULATED
                    },
                    { EmulatedController.getWiimote(it) },
                    { AutomaticWiiMapper.bindings(it) }
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Automatic Wii configuration failed", e)
        }
    }

    /** Matches connected Android controllers one-to-one with native Dolphin devices. */
    private fun matchDevices(prefs: SharedPreferences): List<Match> {
        val available = ControllerInterface.getAllDeviceStrings()
            .filter { it.startsWith("Android/") }
            .toMutableList()

        val connected = AndroidControllerDevice.getConnectedControllers()
            .filter { it.isGameController && !it.isVirtual }
            .map { device ->
                val descriptor = device.descriptor.trim().ifEmpty { device.name }
                val identity = "${device.vendorId}:${device.productId}:$descriptor"
                Triple(device, identity, PROFILE_PREFIX + sha256(identity))
            }
            // Controllers with a saved profile choose first.
            .sortedWith(compareBy({ !prefs.contains("${it.third}.port") }, { it.second }))

        return connected.mapNotNull { (device, identity, profileKey) ->
            val savedQualifier = prefs.getString("$profileKey.qualifier", null)
            // Qualifiers have the form Android/<id>/<name>.
            val candidates = available.filter {
                it.split('/', limit = 3).getOrNull(2).equals(device.name, ignoreCase = true)
            }
            val qualifier = candidates.firstOrNull { it == savedQualifier }
                ?: candidates.firstOrNull()
                ?: return@mapNotNull null
            available.remove(qualifier)
            Match(
                identity,
                profileKey,
                qualifier,
                prefs.getInt("$profileKey.port", -1),
                savedQualifier
            )
        }
    }

    private fun configure(platform: Platform) {
        if (platform.enabledSlots.isEmpty()) return
        val matches = matchDevices(platform.prefs)
        if (matches.isEmpty()) return

        val gamepads = matches.map { it.qualifier }.toSet()
        val claimed = mutableSetOf<Int>()

        fun isConfigured(slot: Int) = platform.bindings(slot).any(AutomaticMapping::isBound)

        for (match in matches) {
            val slot: Int
            if (match.savedSlot >= 0) {
                slot = match.savedSlot
                if (slot !in platform.enabledSlots || slot in claimed) continue

                val current = platform.controller(slot).getDefaultDevice()
                val stillOurs = current == match.qualifier || current == match.savedQualifier
                // Leave the slot alone if the user has since given it to something else.
                if (!stillOurs && (isConfigured(slot) || current in gamepads)) continue
            } else {
                // Never put a device on a second slot if the user already assigned it.
                val inUse = platform.enabledSlots.any {
                    platform.controller(it).getDefaultDevice() == match.qualifier && isConfigured(it)
                }
                if (inUse) continue

                // A fresh Dolphin config may already have the system gamepad as default device,
                // along with rumble and sensor bindings. Neither makes the slot user-configured.
                val free = platform.enabledSlots.filter { it !in claimed && !isConfigured(it) }
                slot = free.firstOrNull {
                    platform.controller(it).getDefaultDevice() == match.qualifier
                } ?: free.firstOrNull {
                    platform.controller(it).getDefaultDevice() !in gamepads
                } ?: continue
            }

            claimed += slot
            configureSlot(platform, slot, match)
        }
    }

    private fun configureSlot(platform: Platform, slot: Int, match: Match) {
        val controller = platform.controller(slot)
        val bindings = platform.bindings(slot)
        val editor = platform.prefs.edit()

        if (bindings.any(AutomaticMapping::isBound)) {
            // Returning controller with its mappings intact. Only follow a changed device ID, so
            // that controls which the user has edited or cleared stay that way.
            val old = match.savedQualifier ?: return
            if (old != match.qualifier) {
                rebind(platform, controller, bindings, match, old, editor)
            }
        } else {
            val previousDefault = controller.getDefaultDevice()
            controller.setDefaultDevice(match.qualifier)
            val result = AutomaticMapping.apply(controller, match.qualifier, bindings)
            if (result.mappedCount == 0) {
                controller.setDefaultDevice(previousDefault)
                Log.w(TAG, "No ${platform.name} controls could be mapped for ${match.qualifier}")
                return
            }
            // Snapshot what was written, to tell it apart from later user edits.
            for (binding in bindings) {
                val key = "${match.profileKey}.binding.${binding.id}"
                if (AutomaticMapping.isBound(binding)) {
                    editor.putString(key, AutomaticMapping.expressionOf(binding))
                } else {
                    editor.remove(key)
                }
            }
            Log.i(
                TAG,
                "${platform.name} slot ${slot + 1} mapped to ${match.qualifier}: " +
                    "${result.mappedCount} controls, ${result.errors.size} errors"
            )
        }

        editor.putInt("${match.profileKey}.port", slot)
            .putString("${match.profileKey}.qualifier", match.qualifier)
            .putString("${match.profileKey}.identity", match.identity)
            .apply()
    }

    private fun rebind(
        platform: Platform,
        controller: EmulatedController,
        bindings: List<AutoBinding>,
        match: Match,
        oldQualifier: String,
        editor: SharedPreferences.Editor
    ) {
        if (controller.getDefaultDevice() == oldQualifier) {
            controller.setDefaultDevice(match.qualifier)
        }
        for (binding in bindings) {
            val key = "${match.profileKey}.binding.${binding.id}"
            val saved = platform.prefs.getString(key, null)
            val reference = binding.control.getControlReference()
            if (saved != null && reference.getExpression() == saved) {
                val replacement = saved.replace(oldQualifier, match.qualifier)
                if (replacement != saved && reference.setExpression(replacement) == null) {
                    editor.putString(key, replacement)
                }
            }
            // Expressions relative to the default device must be resolved again.
            controller.updateSingleControlReference(reference)
        }
        MappingCommon.save()
    }

    private fun sha256(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
