// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.features.input.model

import org.dolphinemu.dolphinemu.features.input.model.AutomaticMapping.any
import org.dolphinemu.dolphinemu.features.input.model.AutomaticMapping.tiers
import org.dolphinemu.dolphinemu.features.input.model.controlleremu.ControlGroup
import org.dolphinemu.dolphinemu.features.input.model.controlleremu.EmulatedController

/**
 * Android gamepad layout for a Dolphin GameCube controller.
 *
 * Android axes: 0/1 left stick, 11/14 (else 12/13) right stick, 15/16 D-pad hat,
 * 17/18 triggers, 23/22 brake/gas.
 */
object AutomaticGameCubeMapper {
    private val leftTrigger = listOf("Axis 17+", "Axis 23+")
    private val rightTrigger = listOf("Axis 18+", "Axis 22+")

    private val dpad = listOf(
        any("Up", "Axis 16-"),
        any("Down", "Axis 16+"),
        any("Left", "Axis 15-"),
        any("Right", "Axis 15+")
    )

    /** Groups in native GCPadEmu order: buttons, main stick, C stick, triggers, D-pad. */
    fun bindings(controller: EmulatedController): List<AutoBinding> {
        // Empty prefix keeps the binding IDs compatible with profiles saved by earlier builds.
        fun group(index: Int, type: Int, specs: List<List<List<String>>>) =
            AutomaticMapping.group(controller, "", index, type, specs)

        return group(
            0, ControlGroup.TYPE_BUTTONS, listOf(
                any("Button A"),
                any("Button B"),
                any("Button X"),
                any("Button Y"),
                tiers(listOf("Button R1"), listOf("Button Z")), // Z
                any("Start")
            )
        ) + group(
            1, ControlGroup.TYPE_STICK, listOf(
                any("Axis 1-"), any("Axis 1+"), any("Axis 0-"), any("Axis 0+")
            )
        ) + group(
            2, ControlGroup.TYPE_STICK, listOf(
                tiers(listOf("Axis 14-"), listOf("Axis 13-")),
                tiers(listOf("Axis 14+"), listOf("Axis 13+")),
                tiers(listOf("Axis 11-"), listOf("Axis 12-")),
                tiers(listOf("Axis 11+"), listOf("Axis 12+"))
            )
        ) + group(
            3, ControlGroup.TYPE_MIXED_TRIGGERS, listOf(
                any("Button L2", "Axis 17+", "Axis 23+"),
                any("Button R2", "Axis 18+", "Axis 22+"),
                tiers(leftTrigger, listOf("Button L2")),
                tiers(rightTrigger, listOf("Button R2"))
            )
        ) + group(4, ControlGroup.TYPE_BUTTONS, dpad)
    }

    @JvmStatic
    fun apply(controllerIndex: Int, deviceString: String): AutomaticMapping.Result {
        val controller = EmulatedController.getGcPad(controllerIndex)
        return AutomaticMapping.apply(controller, deviceString, bindings(controller))
    }
}
