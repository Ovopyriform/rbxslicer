package org.rbxslicer.postprocessor.node.provider;

/**
 * Implemented by node types that carry an E/D {@link Extrusion}. Ported from the legacy
 * {@code providers.ExtrusionProvider} interface.
 */
public interface IExtrusionProvider
{
	Extrusion getExtrusion();
}
