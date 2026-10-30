package org.rbxslicer.mesh.arrange;

/**
 * An item's shadow, turned and rasterised onto a grid of square cells with its bounding box's
 * front-left corner at the grid origin. A cell is set when the shadow covers any of its area, so
 * the mask never under-covers the real shape — two shapes whose cells don't overlap don't overlap.
 *
 * <p>Rows are bitsets, and the mask keeps a copy shifted by each of the 64 sub-word offsets, so
 * testing it against an {@link OccupancyGrid} at any column is word-wise ANDs with no shifting.
 */
final class FootprintMask
{
	/** A cell that overlaps a triangle by less than this (in cells) is not counted — float noise on an aligned edge. */
	private static final double EPS = 1e-6;

	final int width;
	final int height;
	/** The turned shadow's exact bounding box, mm. */
	final double widthMm;
	final double heightMm;

	private final int wordsPerRow;
	private final long[][] rows;
	private final int[] activeRows;
	private long[][][] shifted;

	private FootprintMask(int width, int height, double widthMm, double heightMm, long[][] rows)
	{
		this.width = width;
		this.height = height;
		this.widthMm = widthMm;
		this.heightMm = heightMm;
		this.rows = rows;
		this.wordsPerRow = rows[0].length;
		int active = 0;
		for (long[] row : rows)
			if (nonEmpty(row))
				active++;
		activeRows = new int[active];
		int at = 0;
		for (int y = 0; y < rows.length; y++)
			if (nonEmpty(rows[y]))
				activeRows[at++] = y;
	}

	/**
	 * Rasterises {@code xy} (flat x,y per vertex, 3 vertices per triangle) turned {@code angleDeg}
	 * counter-clockwise about the origin.
	 */
	static FootprintMask rasterise(float[] xy, double angleDeg, double cellMm)
	{
		double cos = Math.cos(Math.toRadians(angleDeg));
		double sin = Math.sin(Math.toRadians(angleDeg));
		double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY;
		double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
		for (int i = 0; i < xy.length; i += 2)
		{
			double x = xy[i] * cos - xy[i + 1] * sin;
			double y = xy[i] * sin + xy[i + 1] * cos;
			minX = Math.min(minX, x);
			maxX = Math.max(maxX, x);
			minY = Math.min(minY, y);
			maxY = Math.max(maxY, y);
		}
		double widthMm = maxX - minX;
		double heightMm = maxY - minY;
		int width = Math.max(1, (int) Math.ceil(widthMm / cellMm - EPS));
		int height = Math.max(1, (int) Math.ceil(heightMm / cellMm - EPS));
		long[][] rows = new long[height][(width + 63) >>> 6];

		double[] t = new double[6];
		for (int i = 0; i < xy.length; i += 6)
		{
			for (int k = 0; k < 3; k++)
			{
				double x = xy[i + k * 2] * cos - xy[i + k * 2 + 1] * sin;
				double y = xy[i + k * 2] * sin + xy[i + k * 2 + 1] * cos;
				t[k * 2] = (x - minX) / cellMm;
				t[k * 2 + 1] = (y - minY) / cellMm;
			}
			rasteriseTriangle(t, rows, width, height);
		}
		return new FootprintMask(width, height, widthMm, heightMm, rows);
	}

	/** Sets every cell {@code t} (three u,v points, in cells) covers any area of. */
	private static void rasteriseTriangle(double[] t, long[][] rows, int width, int height)
	{
		double area2 = (t[2] - t[0]) * (t[5] - t[1]) - (t[4] - t[0]) * (t[3] - t[1]);
		if (Math.abs(area2) < 1e-12)
			return; // edge-on (a vertical wall) or a sliver: it lies on, or inside, the shadow's outline
		if (area2 < 0)
		{ // make it counter-clockwise so "right of an edge" is outside
			double ux = t[2], uy = t[3];
			t[2] = t[4];
			t[3] = t[5];
			t[4] = ux;
			t[5] = uy;
		}

		// Outward unit normal of each edge, and a point on it.
		double[] nx = new double[3], ny = new double[3];
		for (int e = 0; e < 3; e++)
		{
			double dx = t[((e + 1) % 3) * 2] - t[e * 2];
			double dy = t[((e + 1) % 3) * 2 + 1] - t[e * 2 + 1];
			double length = Math.hypot(dx, dy);
			nx[e] = dy / length;
			ny[e] = -dx / length;
		}

		double minU = Math.min(t[0], Math.min(t[2], t[4])), maxU = Math.max(t[0], Math.max(t[2], t[4]));
		double minV = Math.min(t[1], Math.min(t[3], t[5])), maxV = Math.max(t[1], Math.max(t[3], t[5]));
		int x0 = Math.max(0, (int) Math.floor(minU + EPS)), x1 = Math.min(width - 1, (int) Math.ceil(maxU - EPS) - 1);
		int y0 = Math.max(0, (int) Math.floor(minV + EPS)), y1 = Math.min(height - 1, (int) Math.ceil(maxV - EPS) - 1);

		for (int y = y0; y <= y1; y++)
			for (int x = x0; x <= x1; x++)
			{
				boolean overlaps = true;
				for (int e = 0; e < 3 && overlaps; e++)
				{
					// The cell corner furthest inside this edge; if even that is outside, the cell is.
					double cornerX = nx[e] > 0 ? x : x + 1;
					double cornerY = ny[e] > 0 ? y : y + 1;
					double d = nx[e] * (cornerX - t[e * 2]) + ny[e] * (cornerY - t[e * 2 + 1]);
					overlaps = d < -EPS;
				}
				if (overlaps)
					rows[y][x >>> 6] |= 1L << (x & 63);
			}
	}

	/** The cells set, for sizing — not exact area. */
	int cellCount()
	{
		int count = 0;
		for (long[] row : rows)
			for (long word : row)
				count += Long.bitCount(word);
		return count;
	}

	/** Rows with at least one set cell. */
	int[] activeRows()
	{
		return activeRows;
	}

	/** The bit {@code x} of row {@code y}. */
	boolean isSet(int x, int y)
	{
		return (rows[y][x >>> 6] & (1L << (x & 63))) != 0;
	}

	/** {@code row} of the mask shifted {@code bits} (0..63) toward higher columns; one word longer than the row. */
	long[] shiftedRow(int bits, int y)
	{
		if (shifted == null)
			shifted = new long[64][][];
		if (shifted[bits] == null)
		{
			long[][] out = new long[rows.length][];
			for (int r : activeRows)
			{
				long[] result = new long[wordsPerRow + 1];
				for (int w = 0; w < wordsPerRow; w++)
				{
					result[w] |= rows[r][w] << bits;
					if (bits > 0)
						result[w + 1] |= rows[r][w] >>> (64 - bits);
				}
				out[r] = result;
			}
			shifted[bits] = out;
		}
		return shifted[bits][y];
	}

	int wordsPerRow()
	{
		return wordsPerRow;
	}

	private static boolean nonEmpty(long[] row)
	{
		for (long word : row)
			if (word != 0)
				return true;
		return false;
	}
}
