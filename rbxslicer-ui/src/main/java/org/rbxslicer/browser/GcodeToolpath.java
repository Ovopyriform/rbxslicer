package org.rbxslicer.browser;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.rbxslicer.postprocessor.stats.PrintJobStatistics;

/**
 * The renderable toolpath of one post-processed Robox gcode file: every extruded and travel
 * segment, flattened into float arrays the Preview viewport uploads as instance buffers.
 *
 * <p>Parses the <em>output</em> of {@code rbxslicer-postprocessor}, not raw Cura gcode — see its
 * {@code GCODE_POSTPROCESSING.md}. The points that matter here:
 * <ul>
 * <li>layers start at {@code ;LAYER:<n> height:<z>}, where {@code z} is the absolute height;
 * <li>features are named by {@code ;TYPE:<name>};
 * <li>XYZ are absolute, E and D are relative <em>volumes</em> (mm³) of the two extruders, and the
 * tool is selected by {@code T0}/{@code T1} — which may share a line with a travel
 * ({@code T1 F12000.0 X1 Y2});
 * <li>travel is {@code G1} with no extruder axis, not {@code G0};
 * <li>a valved nozzle also extrudes on moves that carry no E/D at all: the close ramp steps the
 * {@code B} axis down, and the volume the valve meters in place of the extruder is marked with an
 * {@code Elided-} comment — classing those by "has E/D" would draw them as travel.
 * </ul>
 * Everything before the first {@code ;LAYER} (the pre-print macro) and from {@code ; Post print
 * gcode} on (the post-print macro) is ignored, except the trailing {@code ;#Statistics:} block.
 */
final class GcodeToolpath
{
	/** Floats per extrusion: {@code x0 y0 z0 x1 y1 z1 width height speed(mm/s) type extruder}. */
	static final int EXTRUSION_STRIDE = 11;
	/** Floats per travel: {@code x0 y0 z0 x1 y1 z1}. */
	static final int TRAVEL_STRIDE = 6;

	static final int TYPE_OUTER_WALL = 0;
	static final int TYPE_INNER_WALL = 1;
	static final int TYPE_INFILL = 2;
	static final int TYPE_TOP_BOTTOM = 3;
	static final int TYPE_SKIRT = 4;
	static final int TYPE_SUPPORT = 5;
	static final int TYPE_COUNT = 6;

	private static final String LAYER_PREFIX = ";LAYER:";
	private static final String TYPE_PREFIX = ";TYPE:";
	private static final String POST_PRINT_MARKER = "; Post print gcode";
	private static final double DEFAULT_WIDTH_MM = 0.4;
	private static final double MIN_WIDTH_MM = 0.1;
	private static final double MAX_WIDTH_MM = 2.0;
	private static final double MIN_LENGTH_MM = 1e-4;

	/**
	 * One layer: its absolute {@code z}, its thickness, and where its segments end in the
	 * extrusion and travel arrays (counted in segments, not floats) — a layer's segments run from
	 * the previous layer's end to its own.
	 */
	record Layer(float z, float height, int extrusionEnd, int travelEnd)
	{
	}

	private final float[] extrusions;
	private final float[] travels;
	private final List<Layer> layers;
	private final double[] volumeByType;
	private final double[] volumeByTool;
	private final double[] volumeByExtruder;
	private final int[] extruderByTool;
	private final int toolChanges;
	private final float minSpeed;
	private final float maxSpeed;
	private final PrintJobStatistics statistics;

	private GcodeToolpath(Builder b)
	{
		this.extrusions = Arrays.copyOf(b.extrusions, b.extrusionFloats);
		this.travels = Arrays.copyOf(b.travels, b.travelFloats);
		this.layers = List.copyOf(b.layers);
		this.volumeByType = b.volumeByType;
		this.volumeByTool = b.volumeByTool;
		this.volumeByExtruder = b.volumeByExtruder;
		this.extruderByTool = b.lastAxisForTool.clone();
		this.toolChanges = b.toolChanges;
		this.minSpeed = b.minSpeed == Float.MAX_VALUE ? 0f : b.minSpeed;
		this.maxSpeed = b.maxSpeed;
		this.statistics = PrintJobStatistics.importStatisticsFromGCodeFile(b.statisticsLines);
	}

	float[] extrusions()
	{
		return extrusions;
	}

	float[] travels()
	{
		return travels;
	}

	int extrusionCount()
	{
		return extrusions.length / EXTRUSION_STRIDE;
	}

	int travelCount()
	{
		return travels.length / TRAVEL_STRIDE;
	}

	List<Layer> layers()
	{
		return layers;
	}

	/** Volume (mm³) extruded per {@code TYPE_*}, measured from the E/D values in the gcode. */
	double[] volumeByType()
	{
		return volumeByType;
	}

	/** Volume (mm³) per tool (nozzle) selected with {@code T0}/{@code T1}. */
	double[] volumeByTool()
	{
		return volumeByTool;
	}

	/** Volume (mm³) per extruder axis: index 0 is E, index 1 is D. */
	double[] volumeByExtruder()
	{
		return volumeByExtruder;
	}

	/**
	 * The extruder axis (0 is E, 1 is D) each tool last pushed material through. A dual-material
	 * head's tool 0 is extruder D and tool 1 is E, so a tool's number is not its reel's. A tool that
	 * never extruded reads 0.
	 */
	int[] extruderByTool()
	{
		return extruderByTool;
	}

	int toolChanges()
	{
		return toolChanges;
	}

	/** Slowest extrusion speed in mm/s, or 0 with no extrusions. */
	float minSpeed()
	{
		return minSpeed;
	}

	float maxSpeed()
	{
		return maxSpeed;
	}

	/** The trailing {@code ;#Statistics:} block; empty fields when the file carries none. */
	PrintJobStatistics statistics()
	{
		return statistics;
	}

	static GcodeToolpath parse(BufferedReader reader) throws IOException
	{
		Builder b = new Builder();
		String line;
		while ((line = reader.readLine()) != null)
			b.accept(line);
		return b.build();
	}

	/** Maps a {@code ;TYPE:} name to a {@code TYPE_*} constant; anything unrecognised reads as skirt. */
	static int typeOf(String name)
	{
		return switch (name.trim())
		{
			case "WALL-OUTER" -> TYPE_OUTER_WALL;
			case "WALL-INNER" -> TYPE_INNER_WALL;
			case "FILL" -> TYPE_INFILL;
			case "SKIN" -> TYPE_TOP_BOTTOM;
			case "SUPPORT", "SUPPORT-INTERFACE" -> TYPE_SUPPORT;
			default -> TYPE_SKIRT;
		};
	}

	private static final class Builder
	{
		float[] extrusions = new float[EXTRUSION_STRIDE * 4096];
		float[] travels = new float[TRAVEL_STRIDE * 4096];
		int extrusionFloats;
		int travelFloats;
		final List<Layer> layers = new ArrayList<>();
		final List<String> statisticsLines = new ArrayList<>();
		final double[] volumeByType = new double[TYPE_COUNT];
		final double[] volumeByTool = new double[2];
		final double[] volumeByExtruder = new double[2];
		int toolChanges;
		float minSpeed = Float.MAX_VALUE;
		float maxSpeed;

		// modal state
		boolean inLayers;
		boolean done;
		boolean havePosition;
		double x;
		double y;
		double z;
		double feedMmPerMin = 1200;
		double b;
		int tool;
		int type = TYPE_SKIRT;
		final int[] lastAxisForTool = { 0, 0 };
		final double[] lastWidthByType = new double[TYPE_COUNT];

		double layerZ;
		double layerHeight;
		double previousLayerZ;
		double fillWidth;
		int infillLayerThickness = 1;

		Builder()
		{
			Arrays.fill(lastWidthByType, DEFAULT_WIDTH_MM);
		}

		void accept(String line)
		{
			if (line.startsWith(PrintJobStatistics.DATA_PREFIX_IN_FILE))
			{
				statisticsLines.add(line);
				return;
			}
			if (line.startsWith(";# "))
			{
				acceptSetting(line);
				return;
			}
			if (done)
				return;
			if (line.startsWith(LAYER_PREFIX))
			{
				startLayer(line);
				return;
			}
			if (line.startsWith(POST_PRINT_MARKER))
			{
				endLayer();
				done = true;
				return;
			}
			if (line.startsWith(TYPE_PREFIX))
			{
				type = typeOf(line.substring(TYPE_PREFIX.length()));
				return;
			}
			int semicolon = line.indexOf(';');
			String code = (semicolon < 0 ? line : line.substring(0, semicolon)).trim();
			if (code.isEmpty())
				return;
			String comment = semicolon < 0 ? "" : line.substring(semicolon);
			acceptCommand(code, comment);
		}

		/** {@code ;# fillExtrusionWidth_mm = 0.4} and {@code ;# infillLayerThickness = 1} in the header. */
		private void acceptSetting(String line)
		{
			int eq = line.indexOf('=');
			if (eq < 0)
				return;
			String key = line.substring(3, eq).trim();
			String value = line.substring(eq + 1).trim();
			try
			{
				if (key.equals("fillExtrusionWidth_mm"))
					fillWidth = Double.parseDouble(value);
				else if (key.equals("infillLayerThickness"))
					infillLayerThickness = Math.max(1, (int) Double.parseDouble(value));
			}
			catch (NumberFormatException e)
			{
				// a malformed header echo just leaves the default in place
			}
		}

		private void startLayer(String line)
		{
			endLayer();
			inLayers = true;
			int heightAt = line.indexOf("height:");
			double height = Double.NaN;
			if (heightAt >= 0)
			{
				try
				{
					height = Double.parseDouble(line.substring(heightAt + "height:".length()).trim());
				}
				catch (NumberFormatException e)
				{
					// fall through to the NaN handling below
				}
			}
			layerZ = Double.isNaN(height) ? z : height;
			layerHeight = Math.max(layerZ - previousLayerZ, MIN_LENGTH_MM);
			if (layers.isEmpty())
				havePosition = false; // the first move of layer 0 only places the head
		}

		private void endLayer()
		{
			if (!inLayers)
				return;
			layers.add(new Layer((float) layerZ, (float) layerHeight, extrusionFloats / EXTRUSION_STRIDE,
					travelFloats / TRAVEL_STRIDE));
			previousLayerZ = layerZ;
			inLayers = false;
		}

		private void acceptCommand(String code, String comment)
		{
			String[] words = code.split("\\s+");
			String head = words[0];
			char letter = head.charAt(0);
			if (letter == 'T' && head.length() > 1)
			{
				int selected = parseInt(head.substring(1), -1);
				if (selected < 0 || selected > 1)
					return;
				if (selected != tool)
					toolChanges++;
				tool = selected;
				if (words.length == 1)
					return;
			}
			else if (!head.equals("G1") && !head.equals("G0"))
				return;

			double nx = x;
			double ny = y;
			double nz = z;
			double e = 0;
			double d = 0;
			Double nb = null;
			for (int i = 1; i < words.length; i++)
			{
				String w = words[i];
				if (w.length() < 2)
					continue;
				double value = parseDouble(w.substring(1));
				if (Double.isNaN(value))
					continue;
				switch (w.charAt(0))
				{
					case 'X' -> nx = value;
					case 'Y' -> ny = value;
					case 'Z' -> nz = value;
					case 'E' -> e = value;
					case 'D' -> d = value;
					case 'B' -> nb = value;
					case 'F' -> feedMmPerMin = value;
					default ->
					{
					}
				}
			}

			boolean bChanged = nb != null && nb != b;
			boolean valveOpen = nb != null && nb > 0;
			if (nb != null)
				b = nb;

			double dx = nx - x;
			double dy = ny - y;
			double dz = nz - z;
			double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
			double px = x;
			double py = y;
			double pz = z;
			x = nx;
			y = ny;
			z = nz;
			if (!havePosition)
			{
				havePosition = true;
				return;
			}
			if (!inLayers || length < MIN_LENGTH_MM)
				return;

			double volume = Math.max(e, 0) + Math.max(d, 0);
			boolean extrudes = volume > 0 || bChanged || valveOpen || comment.contains("Elided-");
			if (!extrudes)
			{
				addTravel(px, py, pz, nx, ny, nz);
				return;
			}
			int extruder;
			if (e > 0)
				extruder = 0;
			else if (d > 0)
				extruder = 1;
			else
				extruder = lastAxisForTool[tool];
			lastAxisForTool[tool] = extruder;
			addExtrusion(px, py, pz, nx, ny, nz, length, volume, extruder);
		}

		private void addExtrusion(double px, double py, double pz, double nx, double ny, double nz, double length,
				double volume, int extruder)
		{
			double thickness = layerHeight;
			double width;
			double height = thickness;
			if (type == TYPE_INFILL && infillLayerThickness > 1 && fillWidth > 0 && volume > 0)
			{
				// thick infill: the width is the configured one and the volume fixes the height
				width = fillWidth;
				height = Math.min(Math.max(volume / (length * fillWidth), thickness),
						thickness * infillLayerThickness);
			}
			else if (volume > 0)
			{
				width = Math.min(Math.max(volume / (length * thickness), MIN_WIDTH_MM), MAX_WIDTH_MM);
				lastWidthByType[type] = width;
			}
			else
				width = lastWidthByType[type];

			float speed = (float) (feedMmPerMin / 60.0);
			if (extrusionFloats + EXTRUSION_STRIDE > extrusions.length)
				extrusions = Arrays.copyOf(extrusions, extrusions.length * 2);
			float[] a = extrusions;
			int o = extrusionFloats;
			a[o] = (float) px;
			a[o + 1] = (float) py;
			a[o + 2] = (float) pz;
			a[o + 3] = (float) nx;
			a[o + 4] = (float) ny;
			a[o + 5] = (float) nz;
			a[o + 6] = (float) width;
			a[o + 7] = (float) height;
			a[o + 8] = speed;
			a[o + 9] = type;
			a[o + 10] = extruder;
			extrusionFloats += EXTRUSION_STRIDE;

			volumeByType[type] += volume;
			volumeByTool[tool] += volume;
			volumeByExtruder[extruder] += volume;
			if (speed > 0)
			{
				minSpeed = Math.min(minSpeed, speed);
				maxSpeed = Math.max(maxSpeed, speed);
			}
		}

		private void addTravel(double px, double py, double pz, double nx, double ny, double nz)
		{
			if (travelFloats + TRAVEL_STRIDE > travels.length)
				travels = Arrays.copyOf(travels, travels.length * 2);
			float[] a = travels;
			int o = travelFloats;
			a[o] = (float) px;
			a[o + 1] = (float) py;
			a[o + 2] = (float) pz;
			a[o + 3] = (float) nx;
			a[o + 4] = (float) ny;
			a[o + 5] = (float) nz;
			travelFloats += TRAVEL_STRIDE;
		}

		GcodeToolpath build()
		{
			endLayer();
			return new GcodeToolpath(this);
		}

		private static double parseDouble(String s)
		{
			try
			{
				return Double.parseDouble(s);
			}
			catch (NumberFormatException e)
			{
				return Double.NaN;
			}
		}

		private static int parseInt(String s, int fallback)
		{
			try
			{
				return Integer.parseInt(s);
			}
			catch (NumberFormatException e)
			{
				return fallback;
			}
		}
	}
}
