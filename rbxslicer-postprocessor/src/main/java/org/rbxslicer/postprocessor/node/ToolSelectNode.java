package org.rbxslicer.postprocessor.node;

import java.util.Optional;

import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * A {@code T<n>} tool-select, injected during post-processing (never parser-emitted) — the only
 * construction site is {@code NozzleAssignmentUtilities} (M3). Same-tool-number selects are
 * suppressed by the tool-assignment pass (rendered as a comment instead of a real
 * {@code T<n>} line) rather than removed outright, so the estimated-duration annotation survives
 * even when suppressed. Ported verbatim from the legacy {@code nodes.ToolSelectNode}.
 *
 * <p>Convention (DM head): tool 0 is extruder D, tool 1 is extruder E.
 */
public class ToolSelectNode extends GCodeEventNode implements IRenderable
{
	private int toolNumber = -1;
	private boolean outputSuppressed = false;
	private boolean redundant = false;
	private double estimatedDuration_ignoresFeedrate = 0;
	private Optional<Double> startTimeFromStartOfPrint_secs = Optional.empty();

	public int getToolNumber()
	{
		return toolNumber;
	}

	public void setToolNumber(int toolNumber)
	{
		this.toolNumber = toolNumber;
	}

	public void suppressNodeOutput(boolean suppress)
	{
		outputSuppressed = suppress;
	}

	public boolean isNodeOutputSuppressed()
	{
		return outputSuppressed;
	}

	/**
	 * Marks this select as changing nothing - the nozzle is already selected - so no {@code T}
	 * command is written for it. A select that is only suppressed because the change was fused into
	 * a movement is not redundant.
	 */
	public void markRedundant()
	{
		redundant = true;
		outputSuppressed = true;
	}

	/** @return whether this select changes nothing, see {@link #markRedundant()} */
	public boolean isRedundant()
	{
		return redundant;
	}

	public void setEstimatedDuration(double estimatedDuration)
	{
		this.estimatedDuration_ignoresFeedrate = estimatedDuration;
	}

	public double getEstimatedDuration()
	{
		return estimatedDuration_ignoresFeedrate;
	}

	public Optional<Double> getStartTimeFromStartOfPrint_secs()
	{
		return startTimeFromStartOfPrint_secs;
	}

	public void setStartTimeFromStartOfPrint_secs(double value)
	{
		startTimeFromStartOfPrint_secs = Optional.of(value);
	}

	@Override
	public String renderForOutput()
	{
		String stringToReturn = "";

		if (!outputSuppressed)
		{
			stringToReturn += "T" + getToolNumber();
			stringToReturn += getCommentText();
		}
		else
		{
			stringToReturn += "; Suppressed Tool Node -";
			if (getFinishTimeFromStartOfPrint_secs().isPresent())
			{
				stringToReturn += "T start " + getStartTimeFromStartOfPrint_secs().get();
				stringToReturn += " T finish " + getFinishTimeFromStartOfPrint_secs().get();
			}
		}
		stringToReturn += " ; Tool Node duration: " + getEstimatedDuration();

		return stringToReturn;
	}
}
