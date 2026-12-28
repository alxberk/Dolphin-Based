// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.features.input.model

import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

/**
 * A snapshot of an Android game controller.
 *
 * The descriptor is preferred for identifying a device across reconnects. Vendor/product IDs and
 * capabilities are retained as supporting identity information; device IDs are only session-local.
 */
data class AndroidControllerDevice(
    val deviceId: Int,
    val name: String,
    val descriptor: String,
    val vendorId: Int,
    val productId: Int,
    val sources: Int,
    val isVirtual: Boolean,
    val keyCodes: Set<Int>,
    val motionAxes: Set<Int>
) {
    val hasGamepadSource: Boolean
        get() = sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD

    val hasJoystickSource: Boolean
        get() = sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK

    val isGameController: Boolean
        get() = hasGamepadSource || hasJoystickSource

    fun supportsKey(keyCode: Int): Boolean = keyCode in keyCodes

    fun supportsAxis(axis: Int): Boolean = axis in motionAxes

    companion object {
        private val candidateKeyCodes = intArrayOf(
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_L1,
            KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_L2,
            KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_THUMBL,
            KeyEvent.KEYCODE_BUTTON_THUMBR,
            KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_BUTTON_SELECT,
            KeyEvent.KEYCODE_BUTTON_MODE,
            KeyEvent.KEYCODE_BUTTON_Z,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT
        )

        /**
         * Enumerates currently connected physical game controllers.
         *
         * This deliberately does not infer a layout from the marketing name. Callers can use the
         * reported metadata and capabilities to select a mapping strategy, and can retain the
         * descriptor as the persistent device-profile key.
         */
        @JvmStatic
        fun getConnectedControllers(): List<AndroidControllerDevice> =
            InputDevice.getDeviceIds().mapNotNull { deviceId ->
                val device = InputDevice.getDevice(deviceId) ?: return@mapNotNull null
                if (device.isVirtual) return@mapNotNull null

                val sources = device.sources
                val isGameController =
                    sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
                        sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
                if (!isGameController) return@mapNotNull null

                val supportedKeys = BooleanArray(candidateKeyCodes.size)
                device.hasKeys(*candidateKeyCodes, keyCodes = supportedKeys)

                AndroidControllerDevice(
                    deviceId = device.id,
                    name = device.name,
                    descriptor = device.descriptor,
                    vendorId = device.vendorId,
                    productId = device.productId,
                    sources = sources,
                    isVirtual = device.isVirtual,
                    keyCodes = candidateKeyCodes.indices
                        .filter { supportedKeys[it] }
                        .map { candidateKeyCodes[it] }
                        .toSet(),
                    motionAxes = device.motionRanges
                        .filter { range ->
                            range.source and
                                (InputDevice.SOURCE_JOYSTICK or MotionEvent.SOURCE_JOYSTICK) != 0
                        }
                        .map { it.axis }
                        .toSet()
                )
            }.sortedWith(compareBy(AndroidControllerDevice::vendorId,
                AndroidControllerDevice::productId, AndroidControllerDevice::name))
    }
}
