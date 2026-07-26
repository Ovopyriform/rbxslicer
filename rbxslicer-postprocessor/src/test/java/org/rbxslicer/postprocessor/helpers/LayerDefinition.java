package org.rbxslicer.postprocessor.helpers;

/**
 * One layer's synthetic tool set for {@link TestDataGenerator}. Ported verbatim from the legacy
 * {@code helpers.LayerDefinition}.
 */
public class LayerDefinition
{
	private final int layerNumber;
	private final ToolDefinition[] tools;

	public LayerDefinition(int layerNumber, ToolDefinition[] tools)
	{
		this.layerNumber = layerNumber;
		this.tools = tools;
	}

	public int getLayerNumber()
	{
		return layerNumber;
	}

	public ToolDefinition[] getTools()
	{
		return tools;
	}
}
