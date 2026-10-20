package org.rbxslicer.browser;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.rbxslicer.postprocessor.stats.PrintJobStatistics;
import org.rbxslicer.postprocessor.time.OutputTimeReplay;
import org.rbxslicer.postprocessor.time.TimeAndVolumeCalc;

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
 *
 * <p>It also times every segment, on the clock of the post-processor's own print-time estimate
 * ({@link OutputTimeReplay}), so the Preview can play the print back. The clock runs from the
 * start of the print and includes the stops the estimate counts — the initial homing and purge,
 * tool changes, dwells — which are kept as {@link #waits() waits}; {@code M109}/{@code M190} heat
 * waits are not timed by the estimate, so they appear as zero-length waits. The replay reads the
 * <em>written</em> gcode, whose valve {@code B} values are rounded, so on valved output a layer's
 * replayed move time can differ from the estimate's by a couple of percent: each layer's move time
 * is therefore scaled (waits are not) to the {@code .statistics} figure for that layer, which makes
 * every layer — and the whole print — span exactly what the estimate says. Segment times in
 * {@link #timeline()} are relative to their layer's start, to stay precise in a float.
 */
final class GcodeToolpath
{
	/** Floats per extrusion: {@code x0 y0 z0 x1 y1 z1 width height speed(mm/s) type extruder}. */
	static final int EXTRUSION_STRIDE = 11;
	/** Floats per travel: {@code x0 y0 z0 x1 y1 z1}. */
	static final int TRAVEL_STRIDE = 6;

	/** The estimate charges homing and purge to layer 0 but to no node; the timeline puts it before the first move. */
	static final double HOMING_AND_PURGE_S = TimeAndVolumeCalc.TIME_FOR_INITIAL_HOMING_S
			+ TimeAndVolumeCalc.TIME_FOR_PURGE_AND_LEVELLING_S;
	static final String WAIT_HOMING = "homing";
	static final String WAIT_TOOL_CHANGE = "toolChange";
	static final String WAIT_DWELL = "dwell";
	static final String WAIT_HEAT = "heat";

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
	 * One layer: its absolute {@code z}, its thickness, where its segments end in the extrusion and
	 * travel arrays (counted in segments, not floats — a layer's segments run from the previous
	 * layer's end to its own), and the span of the print clock it occupies, in seconds.
	 */
	record Layer(float z, float height, int extrusionEnd, int travelEnd, double timeStart, double timeEnd)
	{
	}

	/** A stop in the print: the clock runs but the head does not move. {@code kind} is a {@code WAIT_*}. */
	record Wait(double start, double end, String kind)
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
	private final float[] timeline;
	private final List<Wait> waits;
	private final int[] extrusionLines;
	private final int[] travelLines;
	private final int executableLines;

	private GcodeToolpath(Builder b)
	{
		this.extrusions = Arrays.copyOf(b.extrusions, b.extrusionFloats);
		this.travels = Arrays.copyOf(b.travels, b.travelFloats);
		this.extrusionLines = Arrays.copyOf(b.extrusionLines, b.extrusionFloats / EXTRUSION_STRIDE);
		this.travelLines = Arrays.copyOf(b.travelLines, b.travelFloats / TRAVEL_STRIDE);
		this.executableLines = b.executableLines;
		this.volumeByType = b.volumeByType;
		this.volumeByTool = b.volumeByTool;
		this.volumeByExtruder = b.volumeByExtruder;
		this.extruderByTool = b.lastAxisForTool.clone();
		this.toolChanges = b.toolChanges;
		this.minSpeed = b.minSpeed == Float.MAX_VALUE ? 0f : b.minSpeed;
		this.maxSpeed = b.maxSpeed;
		this.statistics = PrintJobStatistics.importStatisticsFromGCodeFile(b.statisticsLines);
		Builder.Timeline resolved = b.resolveTimeline(statistics);
		this.layers = resolved.layers();
		this.timeline = resolved.timeline();
		this.waits = resolved.waits();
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

	/**
	 * When each segment runs, as {@code start end} seconds <em>from the start of its layer</em>:
	 * the extrusions first, then the travels, two floats per segment in the same order as
	 * {@link #extrusions()} and {@link #travels()}.
	 */
	float[] timeline()
	{
		return timeline;
	}

	/** Every stop in the print, in time order. */
	List<Wait> waits()
	{
		return waits;
	}

	/** The whole print on the estimate's clock, in seconds. */
	double duration()
	{
		return layers.isEmpty() ? 0 : layers.get(layers.size() - 1).timeEnd();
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

	/**
	 * Where a print stands, as the printer reports it: {@code time} on the print clock (seconds),
	 * the {@code layer} index being printed, its {@code z}, and the {@code speed} (mm/s) of the last
	 * extrusion.
	 */
	record LineState(double time, int layer, float z, float speed)
	{
	}

	/**
	 * Whether a gcode line is sent to the printer at all: the streamer drops a {@code ;} comment and
	 * surrounding whitespace, then skips what is left if empty. The printer's line number counts the
	 * lines that survive, so this is the one definition of "a line" shared with it.
	 */
	static boolean isExecutable(String line)
	{
		int semicolon = line.indexOf(';');
		return !(semicolon < 0 ? line : line.substring(0, semicolon)).strip().isEmpty();
	}

	/** How many executable lines the file has — the largest line number the printer can report. */
	int executableLines()
	{
		return executableLines;
	}

	/**
	 * The state of the print when the printer has taken {@code line} executable lines (its
	 * {@code printJobLineNumber}: a 1-based count, as in the legacy layer-to-line table). The clock
	 * is the end of the last segment drawn at or before that line; before the first segment it is
	 * the start of the print, and once every line is taken it is the whole print.
	 */
	LineState stateAtLine(int line)
	{
		if (line >= executableLines && executableLines > 0)
			return new LineState(duration(), Math.max(layers.size() - 1, 0), lastZ(), maxSpeed);
		int extrusion = lastAtOrBefore(extrusionLines, line);
		int travel = lastAtOrBefore(travelLines, line);
		float speed = extrusion < 0 ? 0 : extrusions[extrusion * EXTRUSION_STRIDE + 8];
		boolean extrusionLast = extrusion >= 0 && (travel < 0 || extrusionLines[extrusion] > travelLines[travel]);
		if (!extrusionLast && travel < 0)
			return new LineState(0, 0, layers.isEmpty() ? 0 : layers.get(0).z(), 0);
		int layer = extrusionLast ? layerOfExtrusion(extrusion) : layerOfTravel(travel);
		int at = 2 * (extrusionLast ? extrusion : extrusionCount() + travel) + 1;
		// the timeline is float32, so a segment's end can land a rounding error past the print's
		double time = Math.min(layers.get(layer).timeStart() + timeline[at], duration());
		return new LineState(time, layer, layers.get(layer).z(), speed);
	}

	private float lastZ()
	{
		return layers.isEmpty() ? 0 : layers.get(layers.size() - 1).z();
	}

	/** Index of the last element {@code <= line} in the ascending {@code lines}, or -1. */
	private static int lastAtOrBefore(int[] lines, int line)
	{
		int found = Arrays.binarySearch(lines, line);
		return found >= 0 ? found : -found - 2;
	}

	private int layerOfExtrusion(int segment)
	{
		return layerWhere(segment, Layer::extrusionEnd);
	}

	private int layerOfTravel(int segment)
	{
		return layerWhere(segment, Layer::travelEnd);
	}

	/** The first layer whose segments end past {@code segment}. */
	private int layerWhere(int segment, java.util.function.ToIntFunction<Layer> end)
	{
		int low = 0;
		int high = layers.size() - 1;
		while (low < high)
		{
			int mid = (low + high) >>> 1;
			if (end.applyAsInt(layers.get(mid)) > segment)
				high = mid;
			else
				low = mid + 1;
		}
		return low;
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

		// time, as replayed from the written gcode: layer-local seconds, scaled in resolveTimeline
		final OutputTimeReplay replay = new OutputTimeReplay();
		float[] extrusionTimes = new float[2 * 4096];
		float[] travelTimes = new float[2 * 4096];
		// the executable line (1-based count) each segment came from — the printer's own line number
		int[] extrusionLines = new int[4096];
		int[] travelLines = new int[4096];
		int executableLines;
		final List<RawWait> rawWaits = new ArrayList<>();
		final List<Double> layerMoveSeconds = new ArrayList<>();
		final List<Double> layerWaitSeconds = new ArrayList<>();
		double clock;
		double lineStart;
		double lineEnd;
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
			if (isExecutable(line))
				executableLines++;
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
			lineStart = clock;
			lineEnd = clock;
			if (inLayers)
				time(replay.accept(line));
			int semicolon = line.indexOf(';');
			String code = (semicolon < 0 ? line : line.substring(0, semicolon)).trim();
			if (code.isEmpty())
				return;
			String comment = semicolon < 0 ? "" : line.substring(semicolon);
			acceptCommand(code, comment);
		}

		/** Advances the layer-local clock by what the line costs; a movement also sets {@link #lineStart}/{@link #lineEnd}. */
		private void time(OutputTimeReplay.LineTime time)
		{
			int layer = layerMoveSeconds.size() - 1;
			if (time.isWait())
			{
				String kind = switch (time.kind())
				{
					case DWELL -> WAIT_DWELL;
					case HEAT -> WAIT_HEAT;
					default -> WAIT_TOOL_CHANGE;
				};
				rawWaits.add(new RawWait(layer, clock, time.seconds(), kind));
				layerWaitSeconds.set(layer, layerWaitSeconds.get(layer) + time.seconds());
				clock += time.seconds();
				lineStart = clock;
				lineEnd = clock;
			}
			else if (time.kind() == OutputTimeReplay.Kind.MOVE)
			{
				lineStart = clock;
				clock += time.seconds();
				lineEnd = clock;
				layerMoveSeconds.set(layer, layerMoveSeconds.get(layer) + time.seconds());
			}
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
			clock = 0;
			layerMoveSeconds.add(0.0);
			layerWaitSeconds.add(0.0);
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
			// the post-processor writes 0.000 for a layer holding no Z move of its own (the move sits at the
			// end of the layer before), so only a positive height is trusted; otherwise the head is already there
			layerZ = Double.isNaN(height) || height <= 0 ? z : height;
			layerHeight = Math.max(layerZ - previousLayerZ, MIN_LENGTH_MM);
			if (layers.isEmpty())
				havePosition = false; // the first move of layer 0 only places the head
		}

		private void endLayer()
		{
			if (!inLayers)
				return;
			layers.add(new Layer((float) layerZ, (float) layerHeight, extrusionFloats / EXTRUSION_STRIDE,
					travelFloats / TRAVEL_STRIDE, 0, 0));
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
			int segment = extrusionFloats / EXTRUSION_STRIDE;
			if (2 * segment + 2 > extrusionTimes.length)
				extrusionTimes = Arrays.copyOf(extrusionTimes, extrusionTimes.length * 2);
			if (segment + 1 > extrusionLines.length)
				extrusionLines = Arrays.copyOf(extrusionLines, extrusionLines.length * 2);
			extrusionLines[segment] = executableLines;
			extrusionTimes[2 * segment] = (float) lineStart;
			extrusionTimes[2 * segment + 1] = (float) lineEnd;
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
			int segment = travelFloats / TRAVEL_STRIDE;
			if (2 * segment + 2 > travelTimes.length)
				travelTimes = Arrays.copyOf(travelTimes, travelTimes.length * 2);
			if (segment + 1 > travelLines.length)
				travelLines = Arrays.copyOf(travelLines, travelLines.length * 2);
			travelLines[segment] = executableLines;
			travelTimes[2 * segment] = (float) lineStart;
			travelTimes[2 * segment + 1] = (float) lineEnd;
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

		/** A stop as replayed: {@code layer}-local raw seconds, before the layer's move time is scaled. */
		private record RawWait(int layer, double start, double seconds, String kind)
		{
		}

		record Timeline(List<Layer> layers, float[] timeline, List<Wait> waits)
		{
		}

		/** Maps layer-local raw seconds to scaled ones: moves by {@code scale}, waits as they are. Calls must be non-decreasing. */
		private static final class Mapper
		{
			private final double scale;
			private final double offset;
			private final List<RawWait> waits;
			private int next;
			private double waitDone;

			Mapper(double scale, double offset, List<RawWait> waits)
			{
				this.scale = scale;
				this.offset = offset;
				this.waits = waits;
			}

			double map(double raw)
			{
				while (next < waits.size() && waits.get(next).start() + waits.get(next).seconds() <= raw)
				{
					waitDone += waits.get(next).seconds();
					next++;
				}
				double inside = next < waits.size() && waits.get(next).start() < raw ? raw - waits.get(next).start() : 0;
				double waited = waitDone + inside;
				return offset + scale * (raw - waited) + waited;
			}
		}

		/**
		 * Lays the replayed clock out on the estimate's: layer after layer, each as long as its
		 * {@code .statistics} figure says (its moves scaled to fit, its stops untouched), or as long
		 * as the replay measured when the file carries no statistics.
		 */
		Timeline resolveTimeline(PrintJobStatistics stats)
		{
			int extrusionCount = extrusionFloats / EXTRUSION_STRIDE;
			int travelCount = travelFloats / TRAVEL_STRIDE;
			float[] timeline = new float[2 * (extrusionCount + travelCount)];
			List<Layer> resolved = new ArrayList<>(layers.size());
			List<Wait> waits = new ArrayList<>();
			int extrusion = 0;
			int travel = 0;
			int rawWait = 0;
			double layerStart = 0;

			for (int i = 0; i < layers.size(); i++)
			{
				Layer layer = layers.get(i);
				double fixed = i == 0 ? HOMING_AND_PURGE_S : 0;
				double move = layerMoveSeconds.get(i);
				double stopped = layerWaitSeconds.get(i);
				double target = SlicePreviewJson.secondsOfLayer(stats, i);
				double scale = target > 0 && move > 0 && target - fixed - stopped > 0 ? (target - fixed - stopped) / move : 1;

				List<RawWait> layerWaits = new ArrayList<>();
				while (rawWait < rawWaits.size() && rawWaits.get(rawWait).layer() == i)
					layerWaits.add(rawWaits.get(rawWait++));

				if (i == 0)
					waits.add(new Wait(0, HOMING_AND_PURGE_S, WAIT_HOMING));
				Mapper stops = new Mapper(scale, fixed, layerWaits);
				for (RawWait w : layerWaits)
					waits.add(new Wait(layerStart + stops.map(w.start()), layerStart + stops.map(w.start() + w.seconds()), w.kind()));

				Mapper extrusions = new Mapper(scale, fixed, layerWaits);
				for (; extrusion < layer.extrusionEnd(); extrusion++)
				{
					timeline[2 * extrusion] = (float) extrusions.map(extrusionTimes[2 * extrusion]);
					timeline[2 * extrusion + 1] = (float) extrusions.map(extrusionTimes[2 * extrusion + 1]);
				}
				Mapper travels = new Mapper(scale, fixed, layerWaits);
				for (; travel < layer.travelEnd(); travel++)
				{
					int at = 2 * (extrusionCount + travel);
					timeline[at] = (float) travels.map(travelTimes[2 * travel]);
					timeline[at + 1] = (float) travels.map(travelTimes[2 * travel + 1]);
				}

				double length = fixed + stopped + move * scale;
				resolved.add(new Layer(layer.z(), layer.height(), layer.extrusionEnd(), layer.travelEnd(), layerStart,
						layerStart + length));
				layerStart += length;
			}
			return new Timeline(List.copyOf(resolved), timeline, List.copyOf(waits));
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
