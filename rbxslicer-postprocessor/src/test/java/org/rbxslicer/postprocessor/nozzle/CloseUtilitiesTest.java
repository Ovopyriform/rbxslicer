package org.rbxslicer.postprocessor.nozzle;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.GCodeEventNode;

/**
 * Fresh tests against {@link CloseUtilities} — the legacy {@code CloseUtilitiesTest} has zero
 * live tests (100% commented out, confirmed by reading the source), so there is nothing to port
 * verbatim. Geometry is hand-computed against {@link org.rbxslicer.postprocessor.geometry.Geometry2D}'s
 * ported formulas rather than against the legacy commons-math3 behaviour, which is exactly what
 * §17 decision 2 replaced.
 */
class CloseUtilitiesTest
{
	private static ExtrusionNode at(double x, double y)
	{
		ExtrusionNode node = new ExtrusionNode();
		node.getMovement().setX(x);
		node.getMovement().setY(y);
		return node;
	}

	@Test
	void findClosestMovementNode_orthogonalProbe_findsCrossingSegmentAndPicksNearerEndpoint()
	{
		// numberOfPerimeters=1, perimeterExtrusionWidthMm=10 -> maxDistanceFromEndPoint = 10.1,
		// giving an orthogonal probe segment wide enough to cross the vertical path below.
		CloseUtilities closeUtilities = new CloseUtilities(1, 10f);

		ExtrusionNode finalStart = at(5, 0);
		ExtrusionNode finalEnd = at(5, 5);
		SearchSegment finalSegment = new SearchSegment(finalStart, finalEnd);

		// A vertical path crossing the probe line (y=3.75, spanning roughly x=[-5.1,15.1]) at (3, 3.75).
		ExtrusionNode a = at(3, 0);
		ExtrusionNode b = at(3, 10);
		List<GCodeEventNode> inScopeEvents = List.of(a, b);

		Optional<IntersectionResult> result = closeUtilities.findClosestMovementNode(finalSegment, inScopeEvents, true);

		assertThat(result).isPresent();
		// (3,3.75) is nearer to a=(3,0) [dist 3.75] than to b=(3,10) [dist 6.25], so the earlier
		// node in the pair is reported as the closest node - matching legacy's tie-break rule.
		assertThat(result.get().getClosestNode()).isSameAs(a);
		assertThat(result.get().getIntersectionPoint().getX()).isEqualTo(3.0, org.assertj.core.data.Offset.offset(0.001));
		assertThat(result.get().getIntersectionPoint().getY()).isEqualTo(3.75, org.assertj.core.data.Offset.offset(0.001));
	}

	@Test
	void findClosestMovementNode_noCrossingSegment_returnsEmpty()
	{
		CloseUtilities closeUtilities = new CloseUtilities(1, 10f);

		ExtrusionNode finalStart = at(5, 0);
		ExtrusionNode finalEnd = at(5, 5);
		SearchSegment finalSegment = new SearchSegment(finalStart, finalEnd);

		// A path that stays entirely below the probe line (y=3.75) - never crosses it.
		ExtrusionNode a = at(3, 0);
		ExtrusionNode b = at(3, 1);
		List<GCodeEventNode> inScopeEvents = List.of(a, b);

		Optional<IntersectionResult> result = closeUtilities.findClosestMovementNode(finalSegment, inScopeEvents, true);

		assertThat(result).isEmpty();
	}

	@Test
	void findClosestMovementNode_fewerThanTwoInScopeEvents_returnsEmpty()
	{
		CloseUtilities closeUtilities = new CloseUtilities(1, 10f);

		ExtrusionNode finalStart = at(5, 0);
		ExtrusionNode finalEnd = at(5, 5);
		SearchSegment finalSegment = new SearchSegment(finalStart, finalEnd);

		Optional<IntersectionResult> result = closeUtilities.findClosestMovementNode(
				finalSegment, List.of(at(3, 0)), true);

		assertThat(result).isEmpty();
	}
}
