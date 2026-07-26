package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * A section with no {@code ;TYPE:} marker, and not retypeable from the layer's carried-over
 * {@code currentSection} — resolved via nozzle-assignment's "default to skirt type if nothing
 * else is known" policy (§4 of {@code GCODE_POSTPROCESSING.md}). Has no designator of its own.
 * Ported verbatim from the legacy {@code nodes.OrphanSectionNode}.
 */
public class OrphanSectionNode extends SectionNode implements IRenderable
{
	@Override
	public String renderForOutput()
	{
		return ";Orphan section";
	}
}
