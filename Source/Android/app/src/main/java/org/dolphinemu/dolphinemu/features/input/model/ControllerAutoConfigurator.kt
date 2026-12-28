// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.features.input.model

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.lifecycle.Observer
import org.dolphinemu.dolphinemu.features.input.model.controlleremu.EmulatedController
import org.dolphinemu.dolphinemu.features.settings.model.IntSetting
import java.security.MessageDigest

/**
 * Automatically assigns physical Android game controllers to enabled, unused GameCube ports.
 *
 * The native input backend owns hotplug detection. This class observes its existing device-change
 * LiveData and runs only after DirectoryInitialization has completed native initialization.
 */
object ControllerAutoConfigurator {
    private const val TAG = "ControllerAutoConfigurator"
    private const val PREFS_NAME = "automatic_gamecube_controller_profiles"
    private const val PROFILE_PREFIX = "controller."
    private const val PORT_COUNT = 4

    private val mainHandler = Handler(Looper.getMainLooper())
    private var started = false
    private var observer: Observer<Int>? = null
    private var preferences: android.content.SharedPreferences? = null
    private var scanPending = false

    @JvmStatic
    fun start(context: Context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { start(context) }
            return
        }
        if (started) return

        started = true
        preferences = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        observer = Observer {
            scheduleScan()
        }.also { ControllerInterface.devicesChanged.observeForever(it) }

        // Native initialization can finish before Android's initial device enumeration callback.
        scheduleScan()
        Log.i(TAG, "Automatic GameCube controller configuration started")
    }

    private fun scheduleScan() {
        if (scanPending) return
        scanPending = true
        mainHandler.postDelayed({
            scanPending = false
            try {
                configureConnectedControllers()
            } catch (e: Exception) {
                Log.e(TAG, "Automatic GameCube controller configuration failed", e)
            }
        }, 250)
    }

    private fun configureConnectedControllers() {
        val connected = AndroidControllerDevice.getConnectedControllers()
            .filter { it.isGameController && !it.isVirtual }
            .sortedWith(compareBy(
                AndroidControllerDevice::vendorId,
                AndroidControllerDevice::productId,
                AndroidControllerDevice::descriptor
            ))
        if (connected.isEmpty()) return

        val nativeDevices = ControllerInterface.getAllDeviceStrings()
            .filter { it.startsWith("Android/") }
            .toMutableSet()
        if (nativeDevices.isEmpty()) return

        val assignedNativeDevices = mutableSetOf<String>()
        val prefs = preferences ?: return

        for (androidDevice in connected) {
            val identity = identityFor(androidDevice)
            val profileKey = PROFILE_PREFIX + sha256(identity)
            val savedPort = prefs.getInt("${profileKey}.port", -1)
            val savedQualifier = prefs.getString("${profileKey}.qualifier", null)

            val deviceString = when {
                savedQualifier != null && savedQualifier in nativeDevices &&
                    savedQualifier !in assignedNativeDevices -> savedQualifier
                else -> nativeDevices
                    .filter { it !in assignedNativeDevices }
                    .firstOrNull { it.substringAfterLast('/') == androidDevice.name }
            } ?: continue

            val nativeDevice = ControllerInterface.getDevice(deviceString) ?: continue
            val inputNames = nativeDevice.getInputs().map { it.getName() }.toSet()
            if (!hasUsableGamepadInputs(inputNames)) continue
            assignedNativeDevices += deviceString

            val enabledPorts = enabledGameCubePorts()
            val targetPort = if (savedPort in 0 until PORT_COUNT) {
                if (enabledPorts[savedPort]) savedPort else continue
            } else {
                findAvailableGameCubePort(enabledPorts)
            } ?: continue

            val controller = EmulatedController.getGcPad(targetPort)
            val configured = countConfiguredControls(controller) > 0

            // Existing profiles may be retried to fill controls that were unavailable on the
            // previous connection. The mapper itself never overwrites a non-empty expression.
            if (configured && savedPort !in 0 until PORT_COUNT) {
                Log.i(TAG, "GC port $targetPort already has user mappings; leaving it untouched")
                continue
            }

            val previousDefaultDevice = controller.getDefaultDevice()
            if (!configured) {
                controller.setDefaultDevice(deviceString)
            }

            val result = AutomaticGameCubeMapper.apply(targetPort, deviceString)
            if (result.mappedCount > 0 || configured) {
                prefs.edit()
                    .putInt("${profileKey}.port", targetPort)
                    .putString("${profileKey}.qualifier", deviceString)
                    .putString("${profileKey}.identity", identity)
                    .apply()
                Log.i(
                    TAG,
                    "GC controller profile applied: port=$targetPort, device=$deviceString, " +
                        "newBindings=${result.mappedCount}, skipped=${result.skippedControls.size}, " +
                        "errors=${result.errors.size}"
                )
            } else {
                if (!configured) controller.setDefaultDevice(previousDefaultDevice)
                Log.w(TAG, "No GameCube controls could be mapped for $deviceString")
            }
        }
    }

    /**
     * Only ports explicitly enabled as standard GameCube Pads are candidates. A port containing
     * even one existing expression is not available for a new device.
     */
    private fun enabledGameCubePorts(): BooleanArray {
        val siDevices = intArrayOf(
            IntSetting.MAIN_SI_DEVICE_0.int,
            IntSetting.MAIN_SI_DEVICE_1.int,
            IntSetting.MAIN_SI_DEVICE_2.int,
            IntSetting.MAIN_SI_DEVICE_3.int
        )
        // SI_DEVICE value 6 is the standard GameCube controller.
        return BooleanArray(PORT_COUNT) { siDevices[it] == 6 }
    }

    private fun findAvailableGameCubePort(enabledPorts: BooleanArray): Int? {
        for (port in 0 until PORT_COUNT) {
            if (!enabledPorts[port]) continue
            val controller = EmulatedController.getGcPad(port)
            if (countConfiguredControls(controller) == 0) return port
        }
        return null
    }

    private fun countConfiguredControls(controller: EmulatedController): Int {
        var count = 0
        for (groupIndex in 0 until controller.getGroupCount()) {
            val group = controller.getGroup(groupIndex)
            for (controlIndex in 0 until group.getControlCount()) {
                val expression = group.getControl(controlIndex)
                    .getControlReference()
                    .getExpression()
                if (expression.isNotBlank() && !expression.equals("none", ignoreCase = true)) {
                    count++
                }
            }
        }
        return count
    }

    private fun hasUsableGamepadInputs(inputNames: Set<String>): Boolean {
        val hasFaceButtons = listOf("Button A", "Button B", "Button X", "Button Y")
            .count { it in inputNames } >= 2
        val hasAxes = inputNames.any { it.startsWith("Axis ") && (it.endsWith("+") || it.endsWith("-")) }
        return hasFaceButtons && hasAxes
    }

    private fun identityFor(device: AndroidControllerDevice): String {
        val descriptor = device.descriptor.trim()
        return "${device.vendorId}:${device.productId}:" +
            if (descriptor.isNotEmpty()) descriptor else device.name
    }

    private fun sha256(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
