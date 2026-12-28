// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.features.input.model

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import org.dolphinemu.dolphinemu.DolphinApplication
import org.dolphinemu.dolphinemu.features.input.model.controlleremu.EmulatedController
import org.dolphinemu.dolphinemu.utils.Log

/**
 * Maps the first connected gamepad (such as a handheld's built-in controls) to GameCube
 * controller 1. An existing mapping is never overwritten.
 */
object AutoControllerMapping {
    // Indices of the groups and controls of a GameCube controller, as created by GCPad.
    private const val BUTTONS = 0
    private const val MAIN_STICK = 1
    private const val C_STICK = 2
    private const val TRIGGERS = 3
    private const val DPAD = 4

    private class Binding(val group: Int, val control: Int, vararg val candidates: String)

    // For each control, the first candidate which the gamepad has is used.
    private val bindings = listOf(
        Binding(BUTTONS, 0, "Button A"),
        Binding(BUTTONS, 1, "Button B"),
        Binding(BUTTONS, 2, "Button X"),
        Binding(BUTTONS, 3, "Button Y"),
        Binding(BUTTONS, 4, "Button R1"),
        Binding(BUTTONS, 5, "Start"),
        Binding(MAIN_STICK, 0, "Axis 1-"),
        Binding(MAIN_STICK, 1, "Axis 1+"),
        Binding(MAIN_STICK, 2, "Axis 0-"),
        Binding(MAIN_STICK, 3, "Axis 0+"),
        Binding(C_STICK, 0, "Axis 14-", "Axis 13-"),
        Binding(C_STICK, 1, "Axis 14+", "Axis 13+"),
        Binding(C_STICK, 2, "Axis 11-", "Axis 12-"),
        Binding(C_STICK, 3, "Axis 11+", "Axis 12+"),
        Binding(TRIGGERS, 0, "Button L2", "Axis 17+", "Axis 23+"),
        Binding(TRIGGERS, 1, "Button R2", "Axis 18+", "Axis 22+"),
        Binding(TRIGGERS, 2, "Axis 17+", "Axis 23+", "Button L2"),
        Binding(TRIGGERS, 3, "Axis 18+", "Axis 22+", "Button R2"),
        Binding(DPAD, 0, "Axis 16-", "Up"),
        Binding(DPAD, 1, "Axis 16+", "Down"),
        Binding(DPAD, 2, "Axis 15-", "Left"),
        Binding(DPAD, 3, "Axis 15+", "Right")
    )

    fun applyIfUnmapped() {
        val controller = EmulatedController.getGcPad(0)
        if (isMapped(controller)) {
            return
        }

        for (deviceString in ControllerInterface.getAllDeviceStrings()) {
            val device = ControllerInterface.getDevice(deviceString) ?: continue
            val inputs = device.getInputs().map { it.getName() }.toSet()

            // Only a gamepad has both face buttons and a stick.
            if (!inputs.containsAll(listOf("Button A", "Axis 0+", "Axis 1+"))) {
                continue
            }

            apply(controller, deviceString, inputs)
            return
        }

        Log.info("[AutoControllerMapping] No gamepad found")
    }

    private fun isMapped(controller: EmulatedController): Boolean =
        bindings.any { binding ->
            controller.getGroup(binding.group).getControl(binding.control)
                .getControlReference().getExpression().isNotEmpty()
        }

    private fun apply(controller: EmulatedController, device: String, inputs: Set<String>) {
        controller.setDefaultDevice(device)

        for (binding in bindings) {
            val input = binding.candidates.firstOrNull { it in inputs } ?: continue
            val reference = controller.getGroup(binding.group).getControl(binding.control)
                .getControlReference()
            reference.setExpression("`$input`")
            controller.updateSingleControlReference(reference)
        }

        MappingCommon.save()

        Log.info("[AutoControllerMapping] Mapped GameCube controller 1 to $device")
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(
                DolphinApplication.getAppContext(),
                "Controller mapped automatically",
                Toast.LENGTH_SHORT
            ).show()
        }
    }
}
