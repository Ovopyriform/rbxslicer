package org.rbxslicer.postprocessor.nozzle;

import java.util.List;
import java.util.Optional;

import org.rbxslicer.postprocessor.geometry.Geometry2D;
import org.rbxslicer.postprocessor.geometry.Segment2;
import org.rbxslicer.postprocessor.geometry.Vec2;
import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.provider.IMovementProvider;

/**
 * The perimeter-intersection search {@code copyClose} uses to find where an outer/inner
 * perimeter close should land. Ported verbatim (behaviourally) from the legacy
 * {@code nouveau.CloseUtilities}, using {@link Geometry2D} in place of commons-math3.
 */
public class CloseUtilities
{
	private final float maxDistanceFromEndPoint;

	/**
	 * @param numberOfPerimeters legacy key {@code numberOfPerimeters}.
	 * @param perimeterExtrusionWidthMm legacy key {@code perimeterExtrusionWidth_mm}.
	 */
	public CloseUtilities(int numberOfPerimeters, float perimeterExtrusionWidthMm)
	{
		this.maxDistanceFromEndPoint = perimeterExtrusionWidthMm * 1.01f * numberOfPerimeters;
	}

	/**
	 * @param intersectOrthogonally {@code true} to probe perpendicular to the final movement
	 * (inward-closing, outer→inner), {@code false} to probe collinear and extended past the
	 * endpoint (closing ahead along a path).
	 */
	public Optional<IntersectionResult> findClosestMovementNode(
			SearchSegment finalSegment, List<GCodeEventNode> inScopeEvents, boolean intersectOrthogonally)
	{
		GCodeEventNode closestNode = null;
		Vec2 intersectionPoint = null;

		if (finalSegment != null)
		{
			Vec2 startPoint = finalSegment.getStartNode().getMovement().toVec2();
			Vec2 endPoint = finalSegment.getEndNode().getMovement().toVec2();
			Vec2 vectorFromPriorToThis = endPoint.minus(startPoint);
			Vec2 halfwayBetweenPriorAndThisPoint = startPoint.plus(vectorFromPriorToThis.scale(0.5));

			Segment2 segmentToIntersectWith;
			Vec2 segmentToIntersectWithMeasurementPoint;

			if (intersectOrthogonally)
			{
				segmentToIntersectWith = Geometry2D.getOrthogonalLineToLinePoints(
						maxDistanceFromEndPoint, halfwayBetweenPriorAndThisPoint, endPoint);
				segmentToIntersectWithMeasurementPoint = Geometry2D.findMidPoint(
						segmentToIntersectWith.getStart(), segmentToIntersectWith.getEnd());
			}
			else
			{
				Vec2 normalisedVectorToEndOfExtrusion = endPoint.minus(startPoint).normalize();
				Vec2 scaledVectorToEndOfExtrusion = normalisedVectorToEndOfExtrusion.scale(maxDistanceFromEndPoint);
				Vec2 segmentEndPoint = endPoint.plus(scaledVectorToEndOfExtrusion);

				segmentToIntersectWith = new Segment2(endPoint, segmentEndPoint);
				segmentToIntersectWithMeasurementPoint = endPoint;
			}

			GCodeEventNode lastNodeConsidered = null;
			double closestDistanceSoFar = 999;

			for (GCodeEventNode inScopeEvent : inScopeEvents)
			{
				if (!(inScopeEvent instanceof IMovementProvider movementProvider))
				{
					continue;
				}
				Vec2 extrusionPoint = movementProvider.getMovement().toVec2();

				if (lastNodeConsidered != null)
				{
					Vec2 lastPoint = ((IMovementProvider) lastNodeConsidered).getMovement().toVec2();
					Segment2 segmentUnderConsideration = new Segment2(lastPoint, extrusionPoint);

					Vec2 tempIntersectionPoint = Geometry2D.getSegmentIntersection(segmentToIntersectWith, segmentUnderConsideration);

					if (tempIntersectionPoint != null)
					{
						double distanceFromMidPoint = tempIntersectionPoint.distance(segmentToIntersectWithMeasurementPoint);

						if (distanceFromMidPoint < closestDistanceSoFar)
						{
							if (tempIntersectionPoint.distance(lastPoint) < tempIntersectionPoint.distance(extrusionPoint)
									&& lastNodeConsidered != finalSegment.getStartNode()
									&& lastNodeConsidered != finalSegment.getEndNode())
							{
								closestNode = lastNodeConsidered;
							}
							else
							{
								closestNode = inScopeEvent;
							}
							closestDistanceSoFar = distanceFromMidPoint;
							intersectionPoint = tempIntersectionPoint;
						}
					}
				}

				lastNodeConsidered = inScopeEvent;
			}
		}

		if (closestNode != null && intersectionPoint != null)
		{
			return Optional.of(new IntersectionResult(closestNode, intersectionPoint));
		}
		return Optional.empty();
	}
}
