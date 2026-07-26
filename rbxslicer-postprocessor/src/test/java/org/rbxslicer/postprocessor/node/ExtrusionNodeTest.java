package org.rbxslicer.postprocessor.node;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.node.iterator.DurationCalculationException;

/** Ported from the legacy {@code nodes.ExtrusionNodeTest} — 2 live tests. */
class ExtrusionNodeTest
{
	@Test
	void testCopy() throws Exception
	{
		ExtrusionNode instance = new ExtrusionNode();
		instance.getNozzlePosition().setB(4);
		instance.getMovement().setX(1);
		instance.getMovement().setY(2);
		instance.getMovement().setZ(3);
		instance.getFeedrate().setFeedRate_mmPerMin(14);
		instance.getExtrusion().setD(5);
		instance.getExtrusion().setE(6);

		ExtrusionNode result = instance.copy();
		var epsilon = within(0.001);
		assertThat(result.getNozzlePosition().getB()).isCloseTo(4, epsilon);
		assertThat(result.getMovement().getX()).isCloseTo(1, epsilon);
		assertThat(result.getMovement().getY()).isCloseTo(2, epsilon);
		assertThat(result.getMovement().getZ()).isCloseTo(3, epsilon);
		assertThat(result.getFeedrate().getFeedRate_mmPerMin()).isCloseTo(14, epsilon);
		assertThat(result.getExtrusion().getD()).isCloseTo(5, epsilon);
		assertThat(result.getExtrusion().getE()).isCloseTo(6, epsilon);
	}

	@Test
	void testTimeToReach()
	{
		ExtrusionNode sourceNode = new ExtrusionNode();
		sourceNode.getMovement().setX(0);
		sourceNode.getMovement().setY(0);
		sourceNode.getFeedrate().setFeedRate_mmPerMin(600);

		ExtrusionNode destinationNode = new ExtrusionNode();
		destinationNode.getMovement().setX(10);
		destinationNode.getMovement().setY(0);
		destinationNode.getFeedrate().setFeedRate_mmPerMin(0);

		double result = -1;
		try
		{
			result = sourceNode.timeToReach(destinationNode);
		}
		catch (DurationCalculationException ex)
		{
			fail("Exception during test");
		}
		assertThat(result).isEqualTo(1);

		// Should be half the time.
		sourceNode.getMovement().setX(0);
		sourceNode.getMovement().setY(0);
		sourceNode.getFeedrate().setFeedRate_mmPerMin(6000);
		destinationNode.getMovement().setX(10);
		destinationNode.getMovement().setY(0);
		destinationNode.getFeedrate().setFeedRate_mmPerMin(0);

		double result2 = -1;
		try
		{
			result2 = sourceNode.timeToReach(destinationNode);
		}
		catch (DurationCalculationException ex)
		{
			fail("Exception during test");
		}
		assertThat(result2).isEqualTo(0.1);

		sourceNode.getMovement().setX(0);
		sourceNode.getMovement().setY(0);
		sourceNode.getFeedrate().setFeedRate_mmPerMin(600);
		destinationNode.getMovement().setX(3);
		destinationNode.getMovement().setY(4);
		destinationNode.getFeedrate().setFeedRate_mmPerMin(0);

		double result3 = -1;
		try
		{
			result3 = sourceNode.timeToReach(destinationNode);
		}
		catch (DurationCalculationException ex)
		{
			fail("Exception during test");
		}
		assertThat(result3).isEqualTo(0.5);
	}
}
