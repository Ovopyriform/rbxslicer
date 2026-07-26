package org.rbxslicer.postprocessor.node;

/**
 * Implemented by node types whose movement line can absorb a tool-change (a leading {@code T<n>}
 * token fused onto the movement, instead of a separate line). Ported from the legacy
 * {@code nodes.MergeableWithToolchange} interface.
 */
public interface IMergeableWithToolchange
{
	void changeToolDuringMovement(int toolNumber);
}
