package org.rbxslicer.postprocessor;

import java.util.Optional;

import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.SectionNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;

/**
 * Carries per-layer state forward into the next layer's processing (last object/section/tool-
 * select/feedrate/line-number in force) — the mechanism behind the cross-layer continuity that
 * makes the per-layer phases order-dependent (§3b of {@code GCODE_POSTPROCESSING.md}). Ported
 * verbatim from the legacy {@code nouveau.LayerPostProcessResult}, including its 7-argument
 * constructor shape — {@code TestDataGenerator} constructs instances of this directly with most
 * arguments {@code null}/zero, so the shape is a real test-fixture contract, not just internal
 * plumbing.
 */
public class LayerPostProcessResult
{
	private final LayerNode layerData;
	private String lastSection = null;
	private Optional<Integer> lastObjectNumber = Optional.empty();
	private double lastFeedrateInForce = -1;
	private final ToolSelectNode lastToolSelectInForce;
	private final ToolSelectNode lastToolSelectOfSameNumber;
	private SectionNode lastSectionNodeInForce = null;
	private int lastLineNumber = 0;
	private double lastXPosition = 0;
	private double lastYPosition = 0;
	private double lastHeadHeight = 0;

	public LayerPostProcessResult(
			LayerNode layerData,
			int lastObjectNumber,
			SectionNode sectionNode,
			ToolSelectNode toolSelectNode,
			ToolSelectNode lastToolSelectOfSameNumber,
			double lastFeedrateInForce,
			int lastLineNumber)
	{
		this.layerData = layerData;
		this.lastObjectNumber = Optional.of(lastObjectNumber);
		this.lastSectionNodeInForce = sectionNode;
		this.lastToolSelectInForce = toolSelectNode;
		this.lastToolSelectOfSameNumber = lastToolSelectOfSameNumber;
		this.lastFeedrateInForce = lastFeedrateInForce;
		this.lastLineNumber = lastLineNumber;
	}

	public LayerNode getLayerData()
	{
		return layerData;
	}

	/**
	 * The last object (aka tool) that the parser saw. May differ from the last object in the
	 * layer node, since post-processing may reorder nodes.
	 */
	public Optional<Integer> getLastObjectNumber()
	{
		return lastObjectNumber;
	}

	public void setLastObjectNumber(int lastObjectNumber)
	{
		this.lastObjectNumber = Optional.of(lastObjectNumber);
	}

	/** The last feedrate that the parser saw. */
	public double getLastFeedrateInForce()
	{
		return lastFeedrateInForce;
	}

	public void setLastFeedrateInForce(double feedrate)
	{
		this.lastFeedrateInForce = feedrate;
	}

	public ToolSelectNode getLastToolSelectInForce()
	{
		return lastToolSelectInForce;
	}

	public ToolSelectNode getLastToolSelectOfSameNumber()
	{
		return lastToolSelectOfSameNumber;
	}

	public SectionNode getLastSectionNodeInForce()
	{
		return lastSectionNodeInForce;
	}

	/**
	 * The last section that the parser saw. May differ from the last section in the layer node,
	 * since post-processing may reorder nodes.
	 */
	public String getLastSection()
	{
		return lastSection;
	}

	public void setLastSection(String lastSection)
	{
		this.lastSection = lastSection;
	}

	public int getLastLineNumber()
	{
		return lastLineNumber;
	}

	public void setLastLineNumber(int lastLineNumber)
	{
		this.lastLineNumber = lastLineNumber;
	}

	/** The last X position that the parser saw. */
	public double getLastXPosition()
	{
		return lastXPosition;
	}

	public void setLastXPosition(double lastXPosition)
	{
		this.lastXPosition = lastXPosition;
	}

	/** The last Y position that the parser saw. */
	public double getLastYPosition()
	{
		return lastYPosition;
	}

	public void setLastYPosition(double lastYPosition)
	{
		this.lastYPosition = lastYPosition;
	}

	/** The last head height that the parser saw. */
	public double getLastHeadHeight()
	{
		return lastHeadHeight;
	}

	public void setLastHeadHeight(double lastHeadHeight)
	{
		this.lastHeadHeight = lastHeadHeight;
	}
}
