package org.rbxslicer.postprocessor.output;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Iterator;

import org.rbxslicer.postprocessor.IGCodeSink;
import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * Writes one layer's rendered GCode: the layer node itself, then every {@link IRenderable}
 * descendant in tree-spanning (depth-first, document) order. Ported verbatim from the legacy
 * {@code OutputUtilities.writeLayerToFile}.
 */
public class LayerWriter
{
	public void writeLayerToFile(LayerNode layerNode, IGCodeSink writer)
	{
		if (layerNode == null)
		{
			return;
		}

		try
		{
			writer.writeOutput(layerNode.renderForOutput());
			writer.newLine();
		}
		catch (IOException ex)
		{
			throw new UncheckedIOException(
					"Error outputting post processed data at node " + layerNode.renderForOutput(), ex);
		}

		Iterator<GCodeEventNode> layerIterator = layerNode.treeSpanningIterator(null);
		while (layerIterator.hasNext())
		{
			GCodeEventNode node = layerIterator.next();
			if (node instanceof IRenderable renderableNode)
			{
				try
				{
					writer.writeOutput(renderableNode.renderForOutput());
					writer.newLine();
				}
				catch (IOException ex)
				{
					throw new UncheckedIOException(
							"Error outputting post processed data at node " + renderableNode.renderForOutput(), ex);
				}
			}
		}
	}
}
