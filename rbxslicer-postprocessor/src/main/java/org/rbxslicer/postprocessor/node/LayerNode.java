package org.rbxslicer.postprocessor.node;

import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.Optional;

import org.rbxslicer.postprocessor.node.provider.IMovementProvider;
import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * The root node of one parsed layer, keyed by the layer number from its {@code ;LAYER:<n>}
 * marker (negative for Cura raft/skirt layers). Ported verbatim from the legacy
 * {@code nodes.LayerNode}.
 */
public class LayerNode extends GCodeEventNode implements IRenderable
{
	private int layerNumber = -1;
	private int numberOfUnrecognisedElements = 0;
	private double layerHeight_mm = 0;
	private IMovementProvider movementBeforeLayer = null;

	public LayerNode()
	{
	}

	public LayerNode(int layerNumber)
	{
		this.layerNumber = layerNumber;
	}

	public void setLayerNumber(int layerNumber)
	{
		this.layerNumber = layerNumber;
	}

	public int getLayerNumber()
	{
		return layerNumber;
	}

	public int getNumberOfUnrecognisedElements()
	{
		return numberOfUnrecognisedElements;
	}

	public void setNumberOfUnrecognisedElements(int numberOfUnrecognisedElements)
	{
		this.numberOfUnrecognisedElements = numberOfUnrecognisedElements;
	}

	public void setLayerHeight_mm(double layerHeight_mm)
	{
		this.layerHeight_mm = layerHeight_mm;
	}

	public double getLayerHeight_mm()
	{
		return layerHeight_mm;
	}

	/**
	 * The last X/Y-positioned movement of the layer printed before this one, or empty for the
	 * first layer. Cura emits the travel to a layer's first line before the {@code ;LAYER:<n>}
	 * marker, so that travel is in the previous layer's tree: without this a node that is
	 * first-in-layer has no prior position inside its own tree.
	 */
	public Optional<IMovementProvider> getMovementBeforeLayer()
	{
		return Optional.ofNullable(movementBeforeLayer);
	}

	public void setMovementBeforeLayer(IMovementProvider movementBeforeLayer)
	{
		this.movementBeforeLayer = movementBeforeLayer;
	}

	@Override
	public String renderForOutput()
	{
		NumberFormat threeDPformatter = DecimalFormat.getNumberInstance(Locale.UK);
		threeDPformatter.setMaximumFractionDigits(3);
		threeDPformatter.setMinimumFractionDigits(3);
		threeDPformatter.setGroupingUsed(false);

		return ";LAYER:" + layerNumber + " height:" + threeDPformatter.format(layerHeight_mm) + getCommentText();
	}
}
