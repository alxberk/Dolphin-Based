// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.features.input.model

import org.dolphinemu.dolphinemu.features.input.model.controlleremu.Control
import org.dolphinemu.dolphinemu.features.input.model.controlleremu.ControlGroupContainer
import org.dolphinemu.dolphinemu.features.input.model.controlleremu.EmulatedController

/**
 * One emulated control and the Android inputs which can drive it.
 *
 * Tiers are tried in order. All inputs which exist in the first matching tier are OR'd together.
 * A control with no tiers is never mapped, but still counts when detecting user mappings.
 */
data class AutoBinding(
    val id: String,
    val label: String,
    val control: Control,
    val tiers: List<List<String>>
)

/** Shared logic for the GameCube and Wii automatic mappers. */
object AutomaticMapping {
    data class Result(
        val mappedControls: List<String>,
        val skippedControls: List<String>,
        val errors: Map<String, String>
    ) {
        val mappedCount: Int get() = mappedControls.size
    }

    fun tiers(vararg tiers: List<String>): List<List<String>> = tiers.toList()

    fun any(vararg inputs: String): List<List<String>> = listOf(inputs.toList())

    /**
     * Pairs the controls of a native group with specs, by native control order. Controls beyond
     * the end of specs (such as stick modifiers) are included without any inputs.
     */
    fun group(
        container: ControlGroupContainer,
        idPrefix: String,
        groupIndex: Int,
        groupType: Int,
        specs: List<List<List<String>>>
    ): List<AutoBinding> {
        if (groupIndex >= container.getGroupCount()) return emptyList()
        val group = container.getGroup(groupIndex)
        if (group.getGroupType() != groupType) return emptyList()
        return (0 until group.getControlCount()).map { i ->
            val control = group.getControl(i)
            AutoBinding(
                "$idPrefix$groupIndex.$i",
                "${group.getUiName()} / ${control.getUiName()}",
                control,
                specs.getOrElse(i) { emptyList() }
            )
        }
    }

    fun expressionOf(binding: AutoBinding): String =
        binding.control.getControlReference().getExpression()

    fun isBound(binding: AutoBinding): Boolean {
        val expression = expressionOf(binding)
        return expression.isNotBlank() && !expression.equals("none", ignoreCase = true)
    }

    /** Fills empty controls only. Existing expressions are never replaced. */
    fun apply(
        controller: EmulatedController,
        deviceString: String,
        bindings: List<AutoBinding>
    ): Result {
        val device = ControllerInterface.getDevice(deviceString)
            ?: return Result(emptyList(), emptyList(), mapOf("device" to "Input device not found"))
        val inputs = device.getInputs().map { it.getName() }.toSet()
        val defaultDevice = controller.getDefaultDevice()

        val mapped = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val errors = linkedMapOf<String, String>()

        for (binding in bindings) {
            if (isBound(binding)) {
                skipped += binding.label
                continue
            }
            val names = binding.tiers
                .map { tier -> tier.filter { it in inputs } }
                .firstOrNull { it.isNotEmpty() }
            if (names == null) {
                if (binding.tiers.isNotEmpty()) skipped += binding.label
                continue
            }
            val expression = names.joinToString(" | ") {
                MappingCommon.getExpressionForControl(it, deviceString, defaultDevice)
            }
            val reference = binding.control.getControlReference()
            val error = reference.setExpression(expression)
            if (error != null) {
                errors[binding.label] = error
                continue
            }
            controller.updateSingleControlReference(reference)
            mapped += binding.label
        }

        if (mapped.isNotEmpty()) MappingCommon.save()
        return Result(mapped, skipped, errors)
    }
}
