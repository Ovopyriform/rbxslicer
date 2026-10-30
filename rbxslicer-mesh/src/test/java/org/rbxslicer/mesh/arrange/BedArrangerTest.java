package org.rbxslicer.mesh.arrange;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.mesh.arrange.ArrangeOptions.Anchor;
import org.rbxslicer.mesh.arrange.ArrangeOptions.RotationMode;
import org.rbxslicer.mesh.arrange.ArrangeResult.Placement;

/**
 * Drives {@link BedArranger} only through its public API and judges the answer geometrically: each
 * placement is replayed onto the item's polygons (turn about the origin, then move the bounding box
 * centre to the target) and the exact distances between them are measured.
 */
class BedArrangerTest
{
	private static final double TOLERANCE = 1e-6;

	/** An item made of convex polygons, each a list of {@code {x, y}} corners. */
	private record Shape(String id, List<double[][]> polygons)
	{
		ArrangeItem item(boolean rotatable)
		{
			List<Float> xy = new ArrayList<>();
			for (double[][] polygon : polygons)
				for (int i = 1; i + 1 < polygon.length; i++)
					for (double[] corner : new double[][] { polygon[0], polygon[i], polygon[i + 1] })
					{
						xy.add((float) corner[0]);
						xy.add((float) corner[1]);
					}
			float[] flat = new float[xy.size()];
			for (int i = 0; i < flat.length; i++)
				flat[i] = xy.get(i);
			return new ArrangeItem(id, flat, rotatable);
		}

		/** The polygons as {@code placement} puts them on the bed. */
		List<double[][]> placed(Placement placement)
		{
			double cos = Math.cos(Math.toRadians(placement.rotationDeltaDeg()));
			double sin = Math.sin(Math.toRadians(placement.rotationDeltaDeg()));
			List<double[][]> turned = new ArrayList<>();
			double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY;
			double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
			for (double[][] polygon : polygons)
			{
				double[][] out = new double[polygon.length][];
				for (int i = 0; i < polygon.length; i++)
				{
					out[i] = new double[] { polygon[i][0] * cos - polygon[i][1] * sin, polygon[i][0] * sin + polygon[i][1] * cos };
					minX = Math.min(minX, out[i][0]);
					maxX = Math.max(maxX, out[i][0]);
					minY = Math.min(minY, out[i][1]);
					maxY = Math.max(maxY, out[i][1]);
				}
				turned.add(out);
			}
			double dx = placement.centreX() - (minX + maxX) / 2;
			double dy = placement.centreY() - (minY + maxY) / 2;
			for (double[][] polygon : turned)
				for (double[] corner : polygon)
				{
					corner[0] += dx;
					corner[1] += dy;
				}
			return turned;
		}
	}

	private static Shape rect(String id, double w, double d)
	{
		return new Shape(id, List.<double[][]>of(new double[][] { { 0, 0 }, { w, 0 }, { w, d }, { 0, d } }));
	}

	/** An L: a bottom arm {@code size × thickness} and a left arm {@code thickness × size}. */
	private static Shape ell(String id, double size, double thickness)
	{
		return new Shape(id, List.of(
				new double[][] { { 0, 0 }, { size, 0 }, { size, thickness }, { 0, thickness } },
				new double[][] { { 0, 0 }, { thickness, 0 }, { thickness, size }, { 0, size } }));
	}

	private static ArrangeResult arrange(List<Shape> shapes, double w, double d, ArrangeOptions options)
	{
		return BedArranger.arrange(shapes.stream().map(s -> s.item(true)).toList(), w, d, options);
	}

	private static double distance(List<double[][]> a, List<double[][]> b)
	{
		double best = Double.POSITIVE_INFINITY;
		for (double[][] p : a)
			for (double[][] q : b)
				best = Math.min(best, distance(p, q));
		return best;
	}

	private static double distance(double[][] p, double[][] q)
	{
		if (crosses(p, q) || inside(p[0], q) || inside(q[0], p))
			return 0;
		double best = Double.POSITIVE_INFINITY;
		for (double[] corner : p)
			for (int i = 0; i < q.length; i++)
				best = Math.min(best, pointToSegment(corner, q[i], q[(i + 1) % q.length]));
		for (double[] corner : q)
			for (int i = 0; i < p.length; i++)
				best = Math.min(best, pointToSegment(corner, p[i], p[(i + 1) % p.length]));
		return best;
	}

	private static double pointToSegment(double[] p, double[] a, double[] b)
	{
		double abx = b[0] - a[0], aby = b[1] - a[1];
		double t = ((p[0] - a[0]) * abx + (p[1] - a[1]) * aby) / (abx * abx + aby * aby);
		t = Math.max(0, Math.min(1, t));
		return Math.hypot(p[0] - (a[0] + t * abx), p[1] - (a[1] + t * aby));
	}

	/** Whether any edge of {@code p} properly crosses an edge of {@code q}. */
	private static boolean crosses(double[][] p, double[][] q)
	{
		for (int i = 0; i < p.length; i++)
			for (int j = 0; j < q.length; j++)
			{
				double[] a = p[i], b = p[(i + 1) % p.length], c = q[j], e = q[(j + 1) % q.length];
				double d1 = cross(a, b, c), d2 = cross(a, b, e), d3 = cross(c, e, a), d4 = cross(c, e, b);
				if (d1 * d2 < -TOLERANCE && d3 * d4 < -TOLERANCE)
					return true;
			}
		return false;
	}

	private static double cross(double[] a, double[] b, double[] c)
	{
		return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
	}

	/** Whether {@code point} is strictly inside convex counter-clockwise {@code polygon}. */
	private static boolean inside(double[] point, double[][] polygon)
	{
		for (int i = 0; i < polygon.length; i++)
			if (cross(polygon[i], polygon[(i + 1) % polygon.length], point) <= TOLERANCE)
				return false;
		return true;
	}

	private static double[] bounds(List<double[][]> polygons)
	{
		double[] b = { Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY };
		for (double[][] polygon : polygons)
			for (double[] corner : polygon)
			{
				b[0] = Math.min(b[0], corner[0]);
				b[1] = Math.min(b[1], corner[1]);
				b[2] = Math.max(b[2], corner[0]);
				b[3] = Math.max(b[3], corner[1]);
			}
		return b;
	}

	private static void assertValid(List<Shape> shapes, ArrangeResult result, double w, double d, double spacing)
	{
		List<List<double[][]>> placed = new ArrayList<>();
		for (int i = 0; i < shapes.size(); i++)
		{
			assertThat(result.placements().get(i).placed()).as(shapes.get(i).id()).isTrue();
			List<double[][]> polygons = shapes.get(i).placed(result.placements().get(i));
			double[] b = bounds(polygons);
			assertThat(b[0]).as(shapes.get(i).id() + " minX").isGreaterThanOrEqualTo(-TOLERANCE);
			assertThat(b[1]).as(shapes.get(i).id() + " minY").isGreaterThanOrEqualTo(-TOLERANCE);
			assertThat(b[2]).as(shapes.get(i).id() + " maxX").isLessThanOrEqualTo(w + TOLERANCE);
			assertThat(b[3]).as(shapes.get(i).id() + " maxY").isLessThanOrEqualTo(d + TOLERANCE);
			placed.add(polygons);
		}
		for (int i = 0; i < placed.size(); i++)
			for (int j = i + 1; j < placed.size(); j++)
				assertThat(distance(placed.get(i), placed.get(j)))
						.as(shapes.get(i).id() + " to " + shapes.get(j).id())
						.isGreaterThanOrEqualTo(spacing - TOLERANCE);
	}

	@Test
	void items_neverOverlapOrComeCloserThanTheSpacing_andStayOnTheBed()
	{
		List<Shape> shapes = List.of(rect("a", 40, 25), rect("b", 30, 30), rect("c", 55, 12), rect("d", 18, 44),
				rect("e", 22, 22), rect("f", 35, 15));
		ArrangeOptions options = new ArrangeOptions(3.0, RotationMode.QUARTER, Anchor.CENTRE);

		assertValid(shapes, arrange(shapes, 150, 120, options), 150, 120, 3.0);
	}

	@Test
	void spacingZero_lets_itemsTouch_butNeverOverlap()
	{
		// Two 50 x 50 blocks exactly fill a 100 x 50 bed only if they may touch.
		List<Shape> shapes = List.of(rect("a", 50, 50), rect("b", 50, 50));

		ArrangeResult result = arrange(shapes, 100, 50, new ArrangeOptions(0, RotationMode.NONE, Anchor.CENTRE));

		assertValid(shapes, result, 100, 50, 0);
	}

	@Test
	void anLShapeHoldsASmallerPartInItsCorner_whichBoundingRectanglesCouldNotDo()
	{
		// The L's bounding box is 50 x 50 on a 55 x 55 bed, so a 30 x 30 block only fits in the L's notch.
		List<Shape> shapes = List.of(ell("ell", 50, 10), rect("block", 30, 30));

		ArrangeResult result = arrange(shapes, 55, 55, new ArrangeOptions(2.5, RotationMode.NONE, Anchor.FRONT_LEFT));

		assertValid(shapes, result, 55, 55, 2.5);
		double[] ell = bounds(shapes.get(0).placed(result.placements().get(0)));
		double[] block = bounds(shapes.get(1).placed(result.placements().get(1)));
		assertThat(block[0]).as("the block sits inside the L's own bounding box")
				.isGreaterThanOrEqualTo(ell[0]).isLessThan(ell[2]);
		assertThat(block[1]).isGreaterThanOrEqualTo(ell[1]).isLessThan(ell[3]);
	}

	@Test
	void aQuarterTurn_fitsABarTheBedIsTooShallowForUnturned()
	{
		List<Shape> shapes = List.of(rect("bar", 10, 90));

		ArrangeResult none = arrange(shapes, 100, 40, new ArrangeOptions(2, RotationMode.NONE, Anchor.CENTRE));
		ArrangeResult quarter = arrange(shapes, 100, 40, new ArrangeOptions(2, RotationMode.QUARTER, Anchor.CENTRE));

		assertThat(none.placements().get(0).placed()).isFalse();
		assertThat(quarter.placements().get(0).placed()).isTrue();
		assertThat(quarter.placements().get(0).rotationDeltaDeg()).isEqualTo(90);
		assertValid(shapes, quarter, 100, 40, 2);
	}

	@Test
	void anItemMarkedNotRotatable_keepsItsTurnWhateverTheMode()
	{
		ArrangeItem bar = rect("bar", 10, 90).item(false);

		ArrangeResult result = BedArranger.arrange(List.of(bar), 100, 40,
				new ArrangeOptions(2, RotationMode.FINE_15, Anchor.CENTRE));

		assertThat(result.placements().get(0).placed()).isFalse();
	}

	@Test
	void anItemTooBigForTheBed_isReportedUnplaced_andTheRestAreStillArranged()
	{
		List<Shape> shapes = List.of(rect("huge", 500, 500), rect("small", 20, 20), rect("other", 30, 10));

		ArrangeResult result = arrange(shapes, 100, 100, new ArrangeOptions(2, RotationMode.QUARTER, Anchor.CENTRE));

		assertThat(result.placements().get(0).placed()).isFalse();
		assertThat(result.placedCount()).isEqualTo(2);
		assertValid(shapes.subList(1, 3), new ArrangeResult(result.placements().subList(1, 3)), 100, 100, 2);
	}

	@Test
	void theAnchor_movesTheWholeClusterAndNotTheLayoutInsideIt()
	{
		List<Shape> shapes = List.of(rect("a", 30, 20), rect("b", 25, 25), rect("c", 10, 40));
		ArrangeResult centred = arrange(shapes, 200, 200, new ArrangeOptions(3, RotationMode.QUARTER, Anchor.CENTRE));
		ArrangeResult corner = arrange(shapes, 200, 200, new ArrangeOptions(3, RotationMode.QUARTER, Anchor.BACK_RIGHT));

		double dx = centred.placements().get(0).centreX() - corner.placements().get(0).centreX();
		double dy = centred.placements().get(0).centreY() - corner.placements().get(0).centreY();
		for (int i = 1; i < shapes.size(); i++)
		{
			assertThat(centred.placements().get(i).centreX() - corner.placements().get(i).centreX()).isCloseTo(dx, org.assertj.core.data.Offset.offset(TOLERANCE));
			assertThat(centred.placements().get(i).centreY() - corner.placements().get(i).centreY()).isCloseTo(dy, org.assertj.core.data.Offset.offset(TOLERANCE));
			assertThat(centred.placements().get(i).rotationDeltaDeg()).isEqualTo(corner.placements().get(i).rotationDeltaDeg());
		}

		List<double[][]> all = new ArrayList<>();
		for (int i = 0; i < shapes.size(); i++)
			all.addAll(shapes.get(i).placed(corner.placements().get(i)));
		double[] b = bounds(all);
		assertThat(b[2]).as("back-right: cluster touches the right edge").isCloseTo(200, org.assertj.core.data.Offset.offset(TOLERANCE));
		assertThat(b[3]).as("back-right: cluster touches the back edge").isCloseTo(200, org.assertj.core.data.Offset.offset(TOLERANCE));

		all.clear();
		for (int i = 0; i < shapes.size(); i++)
			all.addAll(shapes.get(i).placed(centred.placements().get(i)));
		b = bounds(all);
		assertThat(b[0]).as("centred: equal margin left and right").isCloseTo(200 - b[2], org.assertj.core.data.Offset.offset(TOLERANCE));
		assertThat(b[1]).as("centred: equal margin front and back").isCloseTo(200 - b[3], org.assertj.core.data.Offset.offset(TOLERANCE));
	}

	@Test
	void frontLeftAnchor_putsTheClusterAtTheOrigin()
	{
		List<Shape> shapes = List.of(rect("a", 30, 20), rect("b", 25, 25));
		ArrangeResult result = arrange(shapes, 200, 200, new ArrangeOptions(3, RotationMode.NONE, Anchor.FRONT_LEFT));

		List<double[][]> all = new ArrayList<>();
		for (int i = 0; i < shapes.size(); i++)
			all.addAll(shapes.get(i).placed(result.placements().get(i)));
		double[] b = bounds(all);
		assertThat(b[0]).isCloseTo(0, org.assertj.core.data.Offset.offset(TOLERANCE));
		assertThat(b[1]).isCloseTo(0, org.assertj.core.data.Offset.offset(TOLERANCE));
	}

	@Test
	void fineRotation_stillKeepsEverythingApart_andIsFastEnoughForAFullBed()
	{
		List<Shape> shapes = new ArrayList<>();
		for (int i = 0; i < 20; i++)
			shapes.add(rect("r" + i, 20 + (i % 4) * 4, 28 + (i % 3) * 5));
		ArrangeOptions options = new ArrangeOptions(2.5, RotationMode.FINE_15, Anchor.CENTRE);

		ArrangeResult result = assertTimeoutPreemptively(Duration.ofSeconds(20), () -> arrange(shapes, 210, 300, options));

		assertValid(shapes, result, 210, 300, 2.5);
	}

	@Test
	void theResultIsDeterministic()
	{
		List<Shape> shapes = List.of(rect("a", 40, 25), rect("b", 30, 30), rect("c", 55, 12));
		ArrangeOptions options = new ArrangeOptions(2.5, RotationMode.QUARTER, Anchor.CENTRE);

		assertThat(arrange(shapes, 150, 120, options)).isEqualTo(arrange(shapes, 150, 120, options));
	}

	@Test
	void noItems_isAnEmptyResult()
	{
		assertThat(BedArranger.arrange(List.of(), 100, 100, new ArrangeOptions(2, RotationMode.NONE, Anchor.CENTRE))
				.placements()).isEmpty();
	}

	@Test
	void aBedWithNoArea_isRejected()
	{
		assertThatThrownBy(() -> BedArranger.arrange(List.of(), 0, 100, new ArrangeOptions(2, RotationMode.NONE, Anchor.CENTRE)))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void options_rejectANegativeSpacingAndANonPositiveCell()
	{
		assertThatThrownBy(() -> new ArrangeOptions(-1, RotationMode.NONE, Anchor.CENTRE)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new ArrangeOptions(1, RotationMode.NONE, Anchor.CENTRE, 0)).isInstanceOf(IllegalArgumentException.class);
	}
}
