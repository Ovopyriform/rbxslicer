package org.rbxslicer.postprocessor.node.provider;

/**
 * Implemented by anything that can render itself as a line of GCode text. Ported from the legacy
 * {@code providers.Renderable} interface.
 */
public interface IRenderable
{
	String renderForOutput();
}
