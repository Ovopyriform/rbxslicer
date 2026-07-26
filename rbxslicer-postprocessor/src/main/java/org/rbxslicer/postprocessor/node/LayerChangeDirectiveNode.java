package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.node.provider.Feedrate;
import org.rbxslicer.postprocessor.node.provider.IFeedrateProvider;
import org.rbxslicer.postprocessor.node.provider.IMovementProvider;
import org.rbxslicer.postprocessor.node.provider.IRenderable;
import org.rbxslicer.postprocessor.node.provider.Movement;

/**
 * A Z-only travel move that changes layer (Z mandatory, E forbidden in the grammar). Ported
 * verbatim from the legacy {@code nodes.LayerChangeDirectiveNode}.
 */
public class LayerChangeDirectiveNode extends GCodeEventNode
		implements IMovementProvider, IFeedrateProvider, IRenderable, IMergeableWithToolchange
{
	private int layerNumber = -1;
	private final Movement movement = new Movement();
	private final Feedrate feedrate = new Feedrate();
	private boolean isToolChangeRequired = false;
	private int toolNumber;

	@Override
	public Movement getMovement()
	{
		return movement;
	}

	@Override
	public Feedrate getFeedrate()
	{
		return feedrate;
	}

	public int getLayerNumber()
	{
		return layerNumber;
	}

	public void setLayerNumber(int layerNumber)
	{
		this.layerNumber = layerNumber;
	}

	@Override
	public void changeToolDuringMovement(int toolNumber)
	{
		isToolChangeRequired = true;
		this.toolNumber = toolNumber;
	}

	@Override
	public String renderForOutput()
	{
		StringBuilder stringToReturn = new StringBuilder();

		if (isToolChangeRequired)
		{
			stringToReturn.append('T');
			stringToReturn.append(toolNumber);
			stringToReturn.append(' ');
		}
		else
		{
			stringToReturn.append("G1 ");
		}

		stringToReturn.append(feedrate.renderForOutput());
		stringToReturn.append(' ');
		stringToReturn.append(movement.renderForOutput());
		stringToReturn.append(' ');
		stringToReturn.append(getCommentText());

		return stringToReturn.toString();
	}
}
