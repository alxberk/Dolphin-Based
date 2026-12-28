// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.features.input.model

import org.dolphinemu.dolphinemu.features.input.model.AutomaticMapping.any
import org.dolphinemu.dolphinemu.features.input.model.AutomaticMapping.tiers
import org.dolphinemu.dolphinemu.features.input.model.controlleremu.ControlGroup
import org.dolphinemu.dolphinemu.features.input.model.controlleremu.ControlGroupContainer
import org.dolphinemu.dolphinemu.features.input.model.controlleremu.EmulatedController

/**
 * Android gamepad layout for an emulated Wii Remote, Nunchuk and Classic Controller.
 *
 * All three are mapped together, because each extension has its own native controls. Changing the
 * extension in the Wii Remote settings therefore needs no remapping. This class never changes
 * the selected extension.
 *
 * Device motion sensors are mapped by Dolphin's own Android defaults and are left alone here.
 */
object AutomaticWiiMapper {
    // Native WiimoteEmu::ExtensionNumber values
    private const val NUNCHUK = 1
    private const val CLASSIC = 2

    private val dpad = listOf(
        any("Up", "Axis 16-"),
        any("Down", "Axis 16+"),
        any("Left", "Axis 15-"),
        any("Right", "Axis 15+")
    )

    private val leftStick = listOf(
        any("Axis 1-"), any("Axis 1+"), any("Axis 0-"), any("Axis 0+")
    )

    private val rightStick = listOf(
        tiers(listOf("Axis 14-"), listOf("Axis 13-")),
        tiers(listOf("Axis 14+"), listOf("Axis 13+")),
        tiers(listOf("Axis 11-"), listOf("Axis 12-")),
        tiers(listOf("Axis 11+"), listOf("Axis 12+"))
    )

    fun bindings(controllerIndex: Int): List<AutoBinding> {
        val wiimote = EmulatedController.getWiimote(controllerIndex)
        val nunchuk = EmulatedController.getWiimoteAttachment(controllerIndex, NUNCHUK)
        val classic = EmulatedController.getWiimoteAttachment(controllerIndex, CLASSIC)

        fun group(
            container: ControlGroupContainer,
            prefix: String,
            index: Int,
            type: Int,
            specs: List<List<List<String>>> = emptyList()
        ) = AutomaticMapping.group(container, prefix, index, type, specs)

        val shake = any("Button R1")

        val remoteBindings = group(
            wiimote, "remote.", 0, ControlGroup.TYPE_BUTTONS, listOf(
                any("Button A"),
                any("Button B", "Button R2", "Axis 18+", "Axis 22+"),
                any("Button X"), // 1
                any("Button Y"), // 2
                any("Select"), // Minus
                any("Start"), // Plus
                any("Mode") // Home
            )
        ) + group(wiimote, "remote.", 1, ControlGroup.TYPE_BUTTONS, dpad) +
            group(wiimote, "remote.", 2, ControlGroup.TYPE_CURSOR, rightStick) +
            group(wiimote, "remote.", 3, ControlGroup.TYPE_SHAKE, listOf(shake, shake, shake)) +
            group(wiimote, "remote.", 4, ControlGroup.TYPE_TILT) +
            group(wiimote, "remote.", 5, ControlGroup.TYPE_FORCE) +
            group(
                wiimote, "remote.", 6, ControlGroup.TYPE_IMU_CURSOR,
                listOf(any("Button R3")) // Recenter pointer
            )

        val nunchukShake = any("Button L3")

        val nunchukBindings = group(
            nunchuk, "nunchuk.", 0, ControlGroup.TYPE_BUTTONS, listOf(
                any("Button L1"), // C
                any("Button L2", "Axis 17+", "Axis 23+") // Z
            )
        ) + group(nunchuk, "nunchuk.", 1, ControlGroup.TYPE_STICK, leftStick) +
            group(
                nunchuk, "nunchuk.", 2, ControlGroup.TYPE_SHAKE,
                listOf(nunchukShake, nunchukShake, nunchukShake)
            ) +
            group(nunchuk, "nunchuk.", 3, ControlGroup.TYPE_TILT) +
            group(nunchuk, "nunchuk.", 4, ControlGroup.TYPE_FORCE)

        val leftTrigger = listOf("Axis 17+", "Axis 23+")
        val rightTrigger = listOf("Axis 18+", "Axis 22+")

        val classicBindings = group(
            classic, "classic.", 0, ControlGroup.TYPE_BUTTONS, listOf(
                any("Button A"),
                any("Button B"),
                any("Button X"),
                any("Button Y"),
                any("Button L1"), // ZL
                any("Button R1"), // ZR
                any("Select"),
                any("Start"),
                any("Mode")
            )
        ) + group(classic, "classic.", 1, ControlGroup.TYPE_STICK, leftStick) +
            group(classic, "classic.", 2, ControlGroup.TYPE_STICK, rightStick) +
            group(
                classic, "classic.", 3, ControlGroup.TYPE_MIXED_TRIGGERS, listOf(
                    any("Button L2", "Axis 17+", "Axis 23+"),
                    any("Button R2", "Axis 18+", "Axis 22+"),
                    tiers(leftTrigger, listOf("Button L2")),
                    tiers(rightTrigger, listOf("Button R2"))
                )
            ) + group(classic, "classic.", 4, ControlGroup.TYPE_BUTTONS, dpad)

        return remoteBindings + nunchukBindings + classicBindings
    }
}
