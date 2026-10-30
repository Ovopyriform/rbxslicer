package org.rbxslicer.mesh.arrange;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import org.rbxslicer.mesh.arrange.ArrangeOptions.Anchor;
import org.rbxslicer.mesh.arrange.ArrangeOptions.RotationMode;
import org.rbxslicer.mesh.arrange.ArrangeResult.Placement;

/**
 * Packs items onto a rectangular bed so none overlap or come closer than a spacing, using each
 * item's real shadow rather than its bounding rectangle — an L-shaped part can hold a smaller one in
 * its corner. Pure geometry: nothing here knows about projects, printers or meshes beyond the
 * projected triangles an {@link ArrangeItem} carries.
 *
 * <p><b>Method.</b> Every item's shadow is rasterised onto a grid of {@link ArrangeOptions#cellMm()}
 * cells (see {@link FootprintMask}; conservative, so cells never under-cover the shape). Items are
 * placed largest first. For each allowed turn the item goes at the first free spot scanning from the
 * front-left, and the turn that leaves the whole packed cluster's bounding box smallest wins (ties:
 * further front, then further left). Once everything is placed the cluster is moved as one to the
 * requested {@link Anchor}; moving it whole keeps every gap.
 *
 * <p>Cost is dominated by rasterising each item once per allowed turn, so it grows with triangle
 * count × turns; {@link RotationMode#FINE_15} tries 24.
 *
 * <p>Axes: X to the right, Y toward the back, origin at the bed's front-left corner (see
 * {@code rbxslicer-parent/COORDINATES.md}); a turn is counter-clockwise seen from above.
 */
public final class BedArranger
{
	private static final double EPS = 1e-9;

	private BedArranger()
	{
	}

	/**
	 * Arranges {@code items} on a {@code bedWidthMm × bedDepthMm} bed.
	 *
	 * @return one placement per item, in input order; an item that fits nowhere (in any allowed turn)
	 *         is reported unplaced and the rest are still arranged
	 * @throws IllegalArgumentException if the bed has no area
	 */
	public static ArrangeResult arrange(List<ArrangeItem> items, double bedWidthMm, double bedDepthMm,
			ArrangeOptions options)
	{
		if (!(bedWidthMm > 0 && bedDepthMm > 0) || !Double.isFinite(bedWidthMm) || !Double.isFinite(bedDepthMm))
			throw new IllegalArgumentException("bed must have a positive size: " + bedWidthMm + " x " + bedDepthMm);

		double cell = options.cellMm();
		OccupancyGrid grid = new OccupancyGrid((int) Math.ceil(bedWidthMm / cell), (int) Math.ceil(bedDepthMm / cell),
				options.spacingMm(), cell);

		Integer[] order = new Integer[items.size()];
		double[] area = new double[items.size()];
		for (int i = 0; i < order.length; i++)
		{
			order[i] = i;
			area[i] = boundsArea(items.get(i).xy());
		}
		Arrays.sort(order, Comparator.<Integer>comparingDouble(i -> -area[i]).thenComparingInt(i -> i));

		Spot[] spots = new Spot[items.size()];
		double clusterMinX = Double.POSITIVE_INFINITY, clusterMinY = Double.POSITIVE_INFINITY;
		double clusterMaxX = Double.NEGATIVE_INFINITY, clusterMaxY = Double.NEGATIVE_INFINITY;

		for (int index : order)
		{
			ArrangeItem item = items.get(index);
			Spot best = null;
			double bestScore = Double.POSITIVE_INFINITY;
			for (double angle : angles(item, options.rotation()))
			{
				FootprintMask mask = FootprintMask.rasterise(item.xy(), angle, cell);
				Spot spot = firstFit(grid, mask, angle, bedWidthMm, bedDepthMm, cell);
				if (spot == null)
					continue;
				double minX = Math.min(clusterMinX, spot.x()), maxX = Math.max(clusterMaxX, spot.x() + mask.widthMm);
				double minY = Math.min(clusterMinY, spot.y()), maxY = Math.max(clusterMaxY, spot.y() + mask.heightMm);
				double score = (maxX - minX) * (maxY - minY);
				if (best == null || score < bestScore - EPS)
				{
					best = spot.with(mask);
					bestScore = score;
				}
			}
			if (best == null)
				continue;
			grid.take(best.mask, best.cellX, best.cellY);
			spots[index] = best;
			clusterMinX = Math.min(clusterMinX, best.x());
			clusterMaxX = Math.max(clusterMaxX, best.x() + best.mask.widthMm);
			clusterMinY = Math.min(clusterMinY, best.y());
			clusterMaxY = Math.max(clusterMaxY, best.y() + best.mask.heightMm);
		}

		double shiftX = 0, shiftY = 0;
		if (clusterMinX <= clusterMaxX)
		{
			double clusterWidth = clusterMaxX - clusterMinX, clusterDepth = clusterMaxY - clusterMinY;
			Anchor anchor = options.anchor();
			boolean left = anchor == Anchor.FRONT_LEFT || anchor == Anchor.BACK_LEFT;
			boolean right = anchor == Anchor.FRONT_RIGHT || anchor == Anchor.BACK_RIGHT;
			boolean front = anchor == Anchor.FRONT_LEFT || anchor == Anchor.FRONT_RIGHT;
			boolean back = anchor == Anchor.BACK_LEFT || anchor == Anchor.BACK_RIGHT;
			shiftX = left ? -clusterMinX : right ? bedWidthMm - clusterMaxX : (bedWidthMm - clusterWidth) / 2 - clusterMinX;
			shiftY = front ? -clusterMinY : back ? bedDepthMm - clusterMaxY : (bedDepthMm - clusterDepth) / 2 - clusterMinY;
		}

		List<Placement> placements = new ArrayList<>(items.size());
		for (int i = 0; i < items.size(); i++)
		{
			Spot s = spots[i];
			placements.add(s == null
					? new Placement(items.get(i).id(), false, 0, 0, 0)
					: new Placement(items.get(i).id(), true, s.angle,
							s.x() + s.mask.widthMm / 2 + shiftX, s.y() + s.mask.heightMm / 2 + shiftY));
		}
		return new ArrangeResult(List.copyOf(placements));
	}

	/** A mask at a grid cell; {@link #x()}/{@link #y()} are its bounding box's front-left corner in mm. */
	private record Spot(double angle, int cellX, int cellY, double cellMm, FootprintMask mask)
	{
		double x()
		{
			return cellX * cellMm;
		}

		double y()
		{
			return cellY * cellMm;
		}

		Spot with(FootprintMask m)
		{
			return new Spot(angle, cellX, cellY, cellMm, m);
		}
	}

	/** The front-most, then left-most, cell {@code mask} fits at, or {@code null}. */
	private static Spot firstFit(OccupancyGrid grid, FootprintMask mask, double angle, double bedWidthMm,
			double bedDepthMm, double cell)
	{
		int maxX = (int) Math.floor((bedWidthMm - mask.widthMm) / cell + EPS);
		int maxY = (int) Math.floor((bedDepthMm - mask.heightMm) / cell + EPS);
		for (int y = 0; y <= maxY; y++)
			for (int x = 0; x <= maxX; x++)
				if (grid.fits(mask, x, y))
					return new Spot(angle, x, y, cell, mask);
		return null;
	}

	private static double[] angles(ArrangeItem item, RotationMode mode)
	{
		if (!item.rotatable() || mode == RotationMode.NONE)
			return new double[] { 0 };
		if (mode == RotationMode.QUARTER)
			return new double[] { 0, 90 };
		double[] all = new double[24];
		for (int i = 0; i < all.length; i++)
			all[i] = i * 15.0;
		return all;
	}

	private static double boundsArea(float[] xy)
	{
		double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY;
		double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
		for (int i = 0; i < xy.length; i += 2)
		{
			minX = Math.min(minX, xy[i]);
			maxX = Math.max(maxX, xy[i]);
			minY = Math.min(minY, xy[i + 1]);
			maxY = Math.max(maxY, xy[i + 1]);
		}
		return (maxX - minX) * (maxY - minY);
	}
}
