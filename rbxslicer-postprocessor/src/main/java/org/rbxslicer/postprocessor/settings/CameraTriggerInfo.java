package org.rbxslicer.postprocessor.settings;

/**
 * The subset of the legacy {@code CameraTriggerData} that
 * {@code CameraTriggerManager.appendLayerEndTriggerCode} actually reads. {@code turnOffAmbient}
 * is dropped — it is only used by the printer-runtime half of the legacy class (USB camera
 * triggering, ambient LED control), which is not ported; see
 * {@code GCODE_POSTPROCESSING.md} §19/§20 and the camera decision in the module's approved plan.
 *
 * @param moveBeforeCapture whether to move the bed before triggering the camera.
 * @param turnOffHeadLights whether to turn the head lights off/on around the trigger.
 * @param xMoveBeforeCaptureMm X move distance, mm, used only when {@code moveBeforeCapture}.
 * @param yMoveBeforeCaptureMm Y move distance, mm, used only when {@code moveBeforeCapture}.
 */
public record CameraTriggerInfo(
		boolean moveBeforeCapture,
		boolean turnOffHeadLights,
		int xMoveBeforeCaptureMm,
		int yMoveBeforeCaptureMm)
{
}
