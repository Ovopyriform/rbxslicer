package org.rbxslicer.mesh.arrange;

/**
 * The bed as a grid of square cells, each either taken or free. Placing an item takes its cells and
 * also every cell within the spacing of them, so a later item whose own (un-grown) cells all land on
 * free ones is at least the spacing away from everything already placed.
 */
final class OccupancyGrid
{
	private final int width;
	private final int height;
	private final long[][] rows;
	/** {@code reach[oy + radius]}: how far either side of a set cell, on a row {@code oy} away, is taken; -1 for none. */
	private final int[] reach;
	private final int radius;

	OccupancyGrid(int width, int height, double spacingMm, double cellMm)
	{
		this.width = width;
		this.height = height;
		this.rows = new long[height][((width + 63) >>> 6) + 2];

		// A cell is taken if its box is closer than the spacing to a set cell's box (touching cells are 0
		// apart, so they are taken unless the spacing is 0 — which still takes the cell itself).
		double spacingCells = spacingMm / cellMm;
		int r = 0;
		while (blocked(0, r + 1, spacingCells))
			r++;
		radius = r;
		reach = new int[2 * r + 1];
		for (int oy = -r; oy <= r; oy++)
		{
			int ox = -1;
			while (blocked(ox + 1, oy, spacingCells))
				ox++;
			reach[oy + r] = ox;
		}
	}

	private static boolean blocked(int ox, int oy, double spacingCells)
	{
		if (ox == 0 && oy == 0)
			return true;
		double dx = Math.max(0, Math.abs(ox) - 1);
		double dy = Math.max(0, Math.abs(oy) - 1);
		return Math.hypot(dx, dy) < spacingCells;
	}

	/** Whether every set cell of {@code mask}, with its corner at cell {@code (mx, my)}, lands on a free cell. */
	boolean fits(FootprintMask mask, int mx, int my)
	{
		int wordOffset = mx >>> 6;
		int bits = mx & 63;
		int words = mask.wordsPerRow() + 1;
		for (int r : mask.activeRows())
		{
			long[] taken = rows[my + r];
			long[] shifted = mask.shiftedRow(bits, r);
			for (int w = 0; w < words; w++)
				if ((taken[wordOffset + w] & shifted[w]) != 0)
					return false;
		}
		return true;
	}

	/** Takes {@code mask}'s cells, placed with its corner at {@code (mx, my)}, and the spacing around them. */
	void take(FootprintMask mask, int mx, int my)
	{
		for (int r : mask.activeRows())
		{
			int x = 0;
			while (x < mask.width)
			{
				if (!mask.isSet(x, r))
				{
					x++;
					continue;
				}
				int runStart = x;
				while (x < mask.width && mask.isSet(x, r))
					x++;
				for (int oy = -radius; oy <= radius; oy++)
				{
					int row = my + r + oy;
					if (row < 0 || row >= height || reach[oy + radius] < 0)
						continue;
					setRange(rows[row], mx + runStart - reach[oy + radius], mx + x - 1 + reach[oy + radius]);
				}
			}
		}
	}

	/** Sets bits {@code from..to} of {@code row}, clipped to the grid. */
	private void setRange(long[] row, int from, int to)
	{
		from = Math.max(from, 0);
		to = Math.min(to, width - 1);
		for (int x = from; x <= to;)
		{
			int word = x >>> 6;
			int last = Math.min(to, (word << 6) + 63);
			int span = last - x + 1;
			long mask = span == 64 ? -1L : ((1L << span) - 1) << (x & 63);
			row[word] |= mask;
			x = last + 1;
		}
	}
}
