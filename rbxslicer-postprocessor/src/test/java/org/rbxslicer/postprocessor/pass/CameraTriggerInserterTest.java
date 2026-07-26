package org.rbxslicer.postprocessor.pass;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.node.CommentNode;
import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.LayerChangeDirectiveNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.MCodeNode;
import org.rbxslicer.postprocessor.node.TravelNode;
import org.rbxslicer.postprocessor.settings.CameraTriggerInfo;

class CameraTriggerInserterTest
{
	@Test
	void quirkN01Fixed_xAndYMoveIndependently()
	{
		LayerNode layer = new LayerNode(1);
		LayerChangeDirectiveNode layerChange = new LayerChangeDirectiveNode();
		layerChange.getMovement().setX(10);
		layerChange.getMovement().setY(20);
		layer.addChildAtEnd(layerChange);

		CameraTriggerInfo triggerData = new CameraTriggerInfo(true, false, 5, 7);

		new CameraTriggerInserter().appendLayerEndTriggerCode(layerChange, triggerData);

		TravelNode moveBedForward = (TravelNode) findSiblingAfter(layerChange, TravelNode.class, 2);
		// N-01 fixed: X and Y take their own distinct values, not both from getYMoveBeforeCapture().
		assertThat(moveBedForward.getMovement().getX()).isEqualTo(5.0);
		assertThat(moveBedForward.getMovement().getY()).isEqualTo(7.0);
	}

	@Test
	void insertsExpectedSequenceWithoutHeadlightsOrMove()
	{
		LayerNode layer = new LayerNode(1);
		LayerChangeDirectiveNode layerChange = new LayerChangeDirectiveNode();
		layer.addChildAtEnd(layerChange);

		CameraTriggerInfo triggerData = new CameraTriggerInfo(false, false, 0, 0);
		new CameraTriggerInserter().appendLayerEndTriggerCode(layerChange, triggerData);

		// Every insertion is layerChangeNode.addSiblingAfter(...), always anchored on
		// layerChangeNode itself (which never moves) — so the final order is the REVERSE of
		// insertion order: beginComment, selfiePause, returnToPreviousPosition, endComment.
		assertThat(layer.getChildren()).hasSize(5);
		assertThat(layer.getChildren().get(0)).isSameAs(layerChange);
		assertThat(layer.getChildren().get(1)).isInstanceOf(CommentNode.class);
		assertThat(layer.getChildren().get(2)).isInstanceOf(MCodeNode.class);
		assertThat(((MCodeNode) layer.getChildren().get(2)).getMNumber()).isEqualTo(1);
		assertThat(layer.getChildren().get(3)).isInstanceOf(TravelNode.class);
		assertThat(layer.getChildren().get(4)).isInstanceOf(CommentNode.class);
	}

	private static GCodeEventNode findSiblingAfter(GCodeEventNode from, Class<?> type, int maxSteps)
	{
		GCodeEventNode current = from;
		for (int i = 0; i < maxSteps; i++)
		{
			current = current.getSiblingAfter().orElseThrow();
			if (type.isInstance(current))
			{
				return current;
			}
		}
		throw new AssertionError("Did not find a " + type.getSimpleName() + " within " + maxSteps + " siblings");
	}
}
