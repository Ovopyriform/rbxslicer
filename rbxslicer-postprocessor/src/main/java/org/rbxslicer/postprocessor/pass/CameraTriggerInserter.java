package org.rbxslicer.postprocessor.pass;

import org.rbxslicer.postprocessor.node.CommentNode;
import org.rbxslicer.postprocessor.node.LayerChangeDirectiveNode;
import org.rbxslicer.postprocessor.node.MCodeNode;
import org.rbxslicer.postprocessor.node.TravelNode;
import org.rbxslicer.postprocessor.settings.CameraTriggerInfo;

/**
 * Inserts a selfie-pause + camera-trigger sequence around a layer-change move, when
 * {@code INSERT_CAMERA_CONTROL_POINTS} is enabled. Ported from the sole nouveau-reachable part of
 * the legacy {@code CameraTriggerManager} — {@code appendLayerEndTriggerCode} — which is pure
 * node construction with no {@code Printer}/JavaFX/filesystem coupling. The rest of the legacy
 * class ({@code PauseStatus} listener, USB camera triggering, ambient LED control) is
 * printer-runtime behaviour, not post-processing, and is not ported.
 *
 * <p><b>Ledger N-01, fixed here:</b> legacy's {@code appendLayerEndTriggerCode} sets both the X
 * and Y move variables from {@code triggerData.getyMoveBeforeCapture()} — X never gets its own
 * value. Zero golden impact (camera is disabled in every golden rung), fixed freely.
 */
public class CameraTriggerInserter
{
	private static final int MOVE_FEED_RATE_MM_PER_MIN = 12000;

	public void appendLayerEndTriggerCode(LayerChangeDirectiveNode layerChangeNode, CameraTriggerInfo triggerData)
	{
		CommentNode beginComment = new CommentNode("Start of camera trigger");
		CommentNode endComment = new CommentNode("End of camera trigger");

		TravelNode moveBedForward = new TravelNode();

		boolean outputMoveCommand = triggerData.moveBeforeCapture();
		boolean turnOffHeadLights = triggerData.turnOffHeadLights();

		if (outputMoveCommand)
		{
			moveBedForward.getMovement().setX(triggerData.xMoveBeforeCaptureMm());
			moveBedForward.getMovement().setY(triggerData.yMoveBeforeCaptureMm());
			moveBedForward.getFeedrate().setFeedRate_mmPerMin(MOVE_FEED_RATE_MM_PER_MIN);
		}

		MCodeNode selfiePauseNode = new MCodeNode(1);
		selfiePauseNode.setCPresent(true);
		MCodeNode turnHeadLightsOff = new MCodeNode(128);
		MCodeNode turnHeadLightsOn = new MCodeNode(129);

		TravelNode returnToPreviousPosition = new TravelNode();
		returnToPreviousPosition.getMovement().setX(layerChangeNode.getMovement().getX());
		returnToPreviousPosition.getMovement().setY(layerChangeNode.getMovement().getY());
		returnToPreviousPosition.getFeedrate().setFeedRate_mmPerMin(MOVE_FEED_RATE_MM_PER_MIN);

		layerChangeNode.addSiblingAfter(endComment);

		if (turnOffHeadLights)
		{
			layerChangeNode.addSiblingAfter(turnHeadLightsOn);
		}

		layerChangeNode.addSiblingAfter(returnToPreviousPosition);
		layerChangeNode.addSiblingAfter(selfiePauseNode);

		if (outputMoveCommand)
		{
			layerChangeNode.addSiblingAfter(moveBedForward);
		}

		if (turnOffHeadLights)
		{
			layerChangeNode.addSiblingAfter(turnHeadLightsOff);
		}

		layerChangeNode.addSiblingAfter(beginComment);
	}
}
