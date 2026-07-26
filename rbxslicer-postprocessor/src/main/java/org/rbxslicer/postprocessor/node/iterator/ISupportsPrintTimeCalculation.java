package org.rbxslicer.postprocessor.node.iterator;

import org.rbxslicer.postprocessor.node.provider.IMovementProvider;

/**
 * Implemented by node types whose time-to-reach-a-destination can be estimated by the firmware
 * motion-planner time/volume calculation. Ported verbatim from the legacy
 * {@code nodeFunctions.SupportsPrintTimeCalculation} interface.
 */
public interface ISupportsPrintTimeCalculation
{
	/**
	 * @param destinationNode the node being moved to.
	 * @return estimated time, in seconds, to reach {@code destinationNode} from this node.
	 * @throws DurationCalculationException if the duration cannot be computed.
	 */
	double timeToReach(IMovementProvider destinationNode) throws DurationCalculationException;
}
