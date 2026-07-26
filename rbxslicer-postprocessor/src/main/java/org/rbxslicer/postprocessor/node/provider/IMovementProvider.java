package org.rbxslicer.postprocessor.node.provider;

/**
 * Implemented by node types that carry an X/Y/Z {@link Movement}. Ported from the legacy
 * {@code providers.MovementProvider} interface.
 */
public interface IMovementProvider
{
	Movement getMovement();
}
