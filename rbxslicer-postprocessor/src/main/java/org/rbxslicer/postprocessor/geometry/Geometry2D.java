package org.rbxslicer.postprocessor.geometry;

/**
 * The small set of 2D geometry operations the legacy perimeter-intersection search
 * ({@code CloseUtilities.findClosestMovementNode}) actually needs, replacing commons-math3's
 * {@code Vector2D}/{@code Line}/{@code Segment} — see {@code GCODE_POSTPROCESSING.md} §17
 * decision 2. Ported behaviourally from
 * {@code org.openautomaker.base.utils.Math.MathUtils}'s {@code getOrthogonalLineToLinePoints}/
 * {@code findMidPoint}/{@code getSegmentIntersection}/{@code doesPointLieWithinSegment}/
 * {@code compareDouble}.
 */
public final class Geometry2D
{
	public static final int LESS_THAN = -1;
	public static final int EQUAL = 0;
	public static final int MORE_THAN = 1;

	private Geometry2D()
	{
	}

	public static int compareDouble(double a, double b, double epsilon)
	{
		double result = a - b;
		if (Math.abs(result) < epsilon)
		{
			return EQUAL;
		}
		else if (result > 0)
		{
			return MORE_THAN;
		}
		else
		{
			return LESS_THAN;
		}
	}

	public static Vec2 findMidPoint(Vec2 startPoint, Vec2 endPoint)
	{
		double halfXDifference = (Math.max(startPoint.getX(), endPoint.getX()) - Math.min(startPoint.getX(), endPoint.getX())) / 2;
		double halfYDifference = (Math.max(startPoint.getY(), endPoint.getY()) - Math.min(startPoint.getY(), endPoint.getY())) / 2;
		double midX = Math.min(startPoint.getX(), endPoint.getX()) + halfXDifference;
		double midY = Math.min(startPoint.getY(), endPoint.getY()) + halfYDifference;
		return new Vec2(midX, midY);
	}

	/**
	 * A segment of length {@code orthogonalLength}, centred on the midpoint of
	 * {@code startPoint}-{@code endPoint}, perpendicular to that line.
	 */
	public static Segment2 getOrthogonalLineToLinePoints(double orthogonalLength, Vec2 startPoint, Vec2 endPoint)
	{
		Vec2 midPoint = findMidPoint(startPoint, endPoint);
		Vec2 originalVector = endPoint.minus(startPoint);
		Vec2 normalisedOrthogonal = new Vec2(-originalVector.getY(), originalVector.getX()).normalize();
		Vec2 scaledOrthogonal = normalisedOrthogonal.scale(orthogonalLength);

		Vec2 newStartPoint = midPoint.plus(scaledOrthogonal);
		Vec2 newEndPoint = midPoint.minus(scaledOrthogonal);

		return new Segment2(newStartPoint, newEndPoint);
	}

	/**
	 * Intersects the two segments' underlying <em>infinite</em> lines, then confirms the
	 * intersection point actually lies within both segments' bounding boxes — matching
	 * commons-math3's {@code Line.intersection()} + {@code doesPointLieWithinSegment()} pairing.
	 *
	 * @return the intersection point, or {@code null} if the lines are parallel or the
	 * intersection falls outside either segment.
	 */
	public static Vec2 getSegmentIntersection(Segment2 firstSegment, Segment2 secondSegment)
	{
		Vec2 intersectionPoint = lineIntersection(
				firstSegment.getStart(), firstSegment.getEnd(), secondSegment.getStart(), secondSegment.getEnd());

		if (intersectionPoint != null)
		{
			boolean withinFirst = doesPointLieWithinSegment(intersectionPoint, firstSegment);
			boolean withinSecond = doesPointLieWithinSegment(intersectionPoint, secondSegment);
			if (!withinFirst || !withinSecond)
			{
				return null;
			}
		}
		return intersectionPoint;
	}

	/** Intersection of the infinite lines through p1-p2 and p3-p4; {@code null} if parallel. */
	private static Vec2 lineIntersection(Vec2 p1, Vec2 p2, Vec2 p3, Vec2 p4)
	{
		double denom = (p2.getX() - p1.getX()) * (p4.getY() - p3.getY())
				- (p2.getY() - p1.getY()) * (p4.getX() - p3.getX());

		if (Math.abs(denom) < 1e-12)
		{
			return null;
		}

		double t = ((p3.getX() - p1.getX()) * (p4.getY() - p3.getY())
				- (p3.getY() - p1.getY()) * (p4.getX() - p3.getX())) / denom;

		return new Vec2(p1.getX() + t * (p2.getX() - p1.getX()), p1.getY() + t * (p2.getY() - p1.getY()));
	}

	public static boolean doesPointLieWithinSegment(Vec2 pointToTest, Segment2 segmentToTest)
	{
		int xMin = compareDouble(pointToTest.getX(), Math.min(segmentToTest.getStart().getX(), segmentToTest.getEnd().getX()), 1e-10);
		int xMax = compareDouble(pointToTest.getX(), Math.max(segmentToTest.getStart().getX(), segmentToTest.getEnd().getX()), 1e-10);
		int yMin = compareDouble(pointToTest.getY(), Math.min(segmentToTest.getStart().getY(), segmentToTest.getEnd().getY()), 1e-10);
		int yMax = compareDouble(pointToTest.getY(), Math.max(segmentToTest.getStart().getY(), segmentToTest.getEnd().getY()), 1e-10);

		return (xMin == EQUAL || xMin == MORE_THAN)
				&& (xMax == EQUAL || xMax == LESS_THAN)
				&& (yMin == EQUAL || yMin == MORE_THAN)
				&& (yMax == EQUAL || yMax == LESS_THAN);
	}
}
