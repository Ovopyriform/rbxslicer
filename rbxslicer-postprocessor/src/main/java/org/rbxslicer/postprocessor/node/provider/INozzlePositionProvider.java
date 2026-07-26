package org.rbxslicer.postprocessor.node.provider;

/**
 * Implemented by node types that carry a B {@link NozzlePosition}. Ported from the legacy
 * {@code providers.NozzlePositionProvider} interface.
 */
public interface INozzlePositionProvider
{
	NozzlePosition getNozzlePosition();
}
