package org.rbxslicer.postprocessor.node;

import java.util.Iterator;

/**
 * Base type for the seven section-designator node types (fill, skin, skirt, outer/inner
 * perimeter, support, support-interface) plus {@link OrphanSectionNode}. Ported from the legacy
 * {@code nodes.SectionNode}, made {@code abstract} — it is never instantiated directly in the
 * legacy pipeline either, only ever as one of its subclasses.
 */
public abstract class SectionNode extends GCodeEventNode
{
	private boolean totalExtrusionValid = false;
	private double totalExtrusion = 0;

	private void setTotalExtrusion(double extrusionInSection)
	{
		totalExtrusion = extrusionInSection;
		totalExtrusionValid = true;
	}

	public void recalculateExtrusion()
	{
		double extrusionInSection = 0;

		Iterator<GCodeEventNode> sectionChildren = this.childIterator();
		while (sectionChildren.hasNext())
		{
			GCodeEventNode eventToExamine = sectionChildren.next();
			if (eventToExamine instanceof ExtrusionNode extrusionNode)
			{
				extrusionInSection += extrusionNode.getExtrusion().getE();
			}
		}

		setTotalExtrusion(extrusionInSection);
	}

	public boolean isTotalExtrusionValid()
	{
		return totalExtrusionValid;
	}

	public double getTotalExtrusion()
	{
		if (totalExtrusionValid)
		{
			return totalExtrusion;
		}
		else
		{
			return 0;
		}
	}
}
