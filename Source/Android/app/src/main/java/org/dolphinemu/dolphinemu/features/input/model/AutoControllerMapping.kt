// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.features.input.model

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import org.dolphinemu.dolphinemu.DolphinApplication
import org.dolphinemu.dolphinemu.features.input.model.controlleremu.ControlGroupContainer
import org.dolphinemu.dolphinemu.features.input.model.controlleremu.ControlReference
import org.dolphinemu.dolphinemu.features.input.model.controlleremu.EmulatedController
import org.dolphinemu.dolphinemu.utils.Log

/**
 * Maps the first connected gamepad (such as a handheld's built-in controls) to GameCube
 * controller 1 and Wii Remote 1 with a Nunchuk. An existing mapping is never overwritten.
 */
object AutoControllerMapping {
    // Indices of the groups of a GameCube controller, as created by GCPad.
    private const val BUTTONS = 0
    private const val MAIN_STICK = 1
    private const val C_STICK = 2
    private const val TRIGGERS = 3
    private const val DPAD = 4

    // Indices of the groups of a Wii Remote, as created by Wiimote.
    private const val WII_BUTTONS = 0
    private const val WII_DPAD = 1
    private const val WII_POINT = 2
    private const val WII_SHAKE = 3

    // Indices of the Nunchuk attachment and its groups, as created by Nunchuk.
    private const val NUNCHUK = 1
    private const val NUNCHUK_BUTTONS = 0
    private const val NUNCHUK_STICK = 1

    private class Binding(val group: Int, val control: Int, vararg val candidates: String)

    // For each control, the first candidate which the gamepad has is used.
    private val gameCubeBindings = listOf(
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

    private val wiiRemoteBindings = listOf(
        Binding(WII_BUTTONS, 0, "Button A"),
        Binding(WII_BUTTONS, 1, "Button R1"),
        Binding(WII_BUTTONS, 2, "Button X"),
        Binding(WII_BUTTONS, 3, "Button Y"),
        Binding(WII_BUTTONS, 4, "Select"),
        Binding(WII_BUTTONS, 5, "Start"),
        Binding(WII_BUTTONS, 6, "Mode"),
        Binding(WII_DPAD, 0, "Axis 16-", "Up"),
        Binding(WII_DPAD, 1, "Axis 16+", "Down"),
        Binding(WII_DPAD, 2, "Axis 15-", "Left"),
        Binding(WII_DPAD, 3, "Axis 15+", "Right"),
        Binding(WII_POINT, 0, "Axis 14-", "Axis 13-"),
        Binding(WII_POINT, 1, "Axis 14+", "Axis 13+"),
        Binding(WII_POINT, 2, "Axis 11-", "Axis 12-"),
        Binding(WII_POINT, 3, "Axis 11+", "Axis 12+"),
        Binding(WII_SHAKE, 0, "Button R2", "Axis 18+", "Axis 22+"),
        Binding(WII_SHAKE, 1, "Button R2", "Axis 18+", "Axis 22+"),
        Binding(WII_SHAKE, 2, "Button R2", "Axis 18+", "Axis 22+")
    )

    private val nunchukBindings = listOf(
        Binding(NUNCHUK_BUTTONS, 0, "Button L1"),
        Binding(NUNCHUK_BUTTONS, 1, "Button L2", "Axis 17+", "Axis 23+"),
        Binding(NUNCHUK_STICK, 0, "Axis 1-"),
        Binding(NUNCHUK_STICK, 1, "Axis 1+"),
        Binding(NUNCHUK_STICK, 2, "Axis 0-"),
        Binding(NUNCHUK_STICK, 3, "Axis 0+")
    )

    fun applyIfUnmapped() {
        val gameCube = EmulatedController.getGcPad(0)
        val wiiRemote = EmulatedController.getWiimote(0)
        val nunchuk = EmulatedController.getWiimoteAttachment(0, NUNCHUK)

        val mapGameCube = !isMapped(gameCube, gameCubeBindings)
        val mapWiiRemote =
            !isMapped(wiiRemote, wiiRemoteBindings) && !isMapped(nunchuk, nunchukBindings)
        if (!mapGameCube && !mapWiiRemote) {
            return
        }

        for (deviceString in ControllerInterface.getAllDeviceStrings()) {
            val device = ControllerInterface.getDevice(deviceString) ?: continue
            val inputs = device.getInputs().map { it.getName() }.toSet()

            // Only a gamepad has both face buttons and a stick.
            if (!inputs.containsAll(listOf("Button A", "Axis 0+", "Axis 1+"))) {
                continue
            }

            if (mapGameCube) {
                gameCube.setDefaultDevice(deviceString)
                apply(gameCube, gameCube, gameCubeBindings, inputs)
            }
            if (mapWiiRemote) {
                wiiRemote.setDefaultDevice(deviceString)
                apply(wiiRemote, wiiRemote, wiiRemoteBindings, inputs)
                apply(wiiRemote, nunchuk, nunchukBindings, inputs)
            }

            MappingCommon.save()
            Log.info("[AutoControllerMapping] Mapped $deviceString")
            showToast()
            return
        }

        Log.info("[AutoControllerMapping] No gamepad found")
    }

    private fun getReference(container: ControlGroupContainer, binding: Binding): ControlReference =
        container.getGroup(binding.group).getControl(binding.control).getControlReference()

    private fun isMapped(container: ControlGroupContainer, bindings: List<Binding>): Boolean =
        bindings.any { getReference(container, it).getExpression().isNotEmpty() }

    private fun apply(
        controller: EmulatedController,
        container: ControlGroupContainer,
        bindings: List<Binding>,
        inputs: Set<String>
    ) {
        for (binding in bindings) {
            val input = binding.candidates.firstOrNull { it in inputs } ?: continue
            val reference = getReference(container, binding)
            reference.setExpression("`$input`")
            controller.updateSingleControlReference(reference)
        }
    }

    private fun showToast() {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(
                DolphinApplication.getAppContext(),
                "Controller mapped automatically",
                Toast.LENGTH_SHORT
            ).show()
        }
    }
}
