package org.rbxslicer.postprocessor.node.provider;

/**
 * Implemented by node types that carry an F {@link Feedrate}. Ported from the legacy
 * {@code providers.FeedrateProvider} interface.
 */
public interface IFeedrateProvider
{
	Feedrate getFeedrate();
}
