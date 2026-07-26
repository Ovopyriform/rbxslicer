package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * Thrown by node-management passes when a node cannot be processed as required. Ported verbatim
 * from the legacy {@code nodes.NodeProcessingException}.
 */
public class NodeProcessingException extends Exception
{
	public NodeProcessingException()
	{
	}

	public NodeProcessingException(String msg, GCodeEventNode node)
	{
		super(msg + " whilst processing node:" + node.toString());
	}

	public NodeProcessingException(String msg, IRenderable node)
	{
		super(msg + " whilst processing node:" + node.renderForOutput());
	}
}
