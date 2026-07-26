package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * A plain, unsuppressed {@code T<n>} re-select, inserted periodically (governed by the profile's
 * {@code maxClosesBeforeNozzleReselect} setting) to force the firmware to re-home/re-seat the
 * valve — unlike {@link ToolSelectNode}, same-tool-number re-selects are never suppressed. Ported
 * verbatim from the legacy {@code nodes.ToolReselectNode}.
 *
 * <p>Convention (DM head): tool 0 is extruder D, tool 1 is extruder E.
 */
public class ToolReselectNode extends GCodeEventNode implements IRenderable
{
	private int toolNumber = -1;

	public int getToolNumber()
	{
		return toolNumber;
	}

	public void setToolNumber(int toolNumber)
	{
		this.toolNumber = toolNumber;
	}

	@Override
	public String renderForOutput()
	{
		String stringToReturn = "";

		stringToReturn += "T" + getToolNumber();
		stringToReturn += getCommentText();

		return stringToReturn;
	}
}
