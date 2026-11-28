package org.rbxslicer.postprocessor.time;

/**
 * Replays {@link TimeAndVolumeCalc}'s time estimate over post-processed <em>output</em> gcode, one
 * line at a time, so a consumer that only has the written file (the Preview's playback timeline)
 * gets the same clock the print-time estimate was built from — per-line, rather than per-layer.
 *
 * <p>The estimator walks the node tree; this maps each output line back to the node it was
 * rendered from and applies the identical rules, with the identical {@link MotionPlanner}:
 * <ul>
 * <li>{@code G0}/{@code G1} with X, Y or Z is a movement node. If it also carries E, D or B it was
 * an {@code ExtrusionNode}, which is a nozzle-position provider: its B is the line's B, or
 * {@code 0} when absent — so an extrusion without B closes the valve in the planner's eyes
 * (ledger N-07 and its neighbours, kept as the estimator keeps them). A movement node's feedrate
 * is its own F, or {@code 0} when the line has none;</li>
 * <li>{@code G1} with B but no X/Y/Z is a {@code NozzleValvePositionNode}: a B-only move at the
 * feedrate in force. Its {@code F150 E…} is the replenish, not a feedrate the estimator reads;</li>
 * <li>{@code G1} with E/D only is a retract/unretract: no time, but its F becomes the feedrate in
 * force;</li>
 * <li>a {@code T<n>} line (no movement words) is a {@code ToolSelectNode}:
 * {@link TimeAndVolumeCalc#TIME_FOR_NOZZLE_SELECT_S}. A merged {@code T<n> F… X… Y…} is only the
 * movement — its tool node renders as the {@code ; Suppressed Tool Node} comment after it, which
 * then costs the select. Any other suppressed comment is a redundant select of the nozzle already
 * in use: no time (ledger N-15). {@code T<n>; Reselect nozzle} is a {@code ToolReselectNode}: no
 * time;</li>
 * <li>{@code G4} is a dwell ({@code S} seconds, {@code P} milliseconds);</li>
 * <li>{@code M109}/{@code M190} are heat waits the estimator does <em>not</em> time: reported as a
 * zero-length {@link Kind#HEAT} so a consumer can mark where the printer will stop.</li>
 * </ul>
 * Feed it the lines from the first {@code ;LAYER:} up to (not including) the post-print macro; the
 * fixed {@link TimeAndVolumeCalc#TIME_FOR_INITIAL_HOMING_S homing} and
 * {@link TimeAndVolumeCalc#TIME_FOR_PURGE_AND_LEVELLING_S purge} costs are charged to layer 0's
 * duration by the estimator but to no node, so they are the caller's to add.
 */
public final class OutputTimeReplay
{
	private static final String SUPPRESSED_TOOL_COMMENT = "; Suppressed Tool Node";
	private static final String RESELECT_COMMENT = "Reselect nozzle";

	/** What a line costs. */
	public enum Kind
	{
		/** Nothing timed (a macro comment, a fan command, a retract…). */
		NONE,
		/** A movement; {@link LineTime#seconds()} is its run time (zero when it moves nothing). */
		MOVE,
		/** A nozzle select. */
		TOOL_CHANGE,
		/** A {@code G4} dwell. */
		DWELL,
		/** A {@code M109}/{@code M190} wait for temperature — not timed by the estimator, so zero. */
		HEAT
	}

	/** The cost of one line. */
	public record LineTime(Kind kind, double seconds)
	{
		private static final LineTime NONE = new LineTime(Kind.NONE, 0);

		/** Whether this is a stop (anything but a movement), as opposed to the head travelling. */
		public boolean isWait()
		{
			return kind == Kind.TOOL_CHANGE || kind == Kind.DWELL || kind == Kind.HEAT;
		}
	}

	// the estimator seeds its "previous movement" with a travel to the origin
	private double sourceX = 0;
	private double sourceY = 0;
	private double sourceZ = 0;
	private boolean sourceZSet = true;
	private double lastZ = 0;
	private double lastB = 0;
	private double feedrateInForce = 200;
	private MotionPlanner.TMove lastTMove = null;
	// a tool change was fused into a movement and its suppressed tool node has not been reached yet
	private boolean fusedToolChangePending = false;
	private final boolean chargeRedundantToolSelects;

	public OutputTimeReplay()
	{
		this(false);
	}

	/**
	 * @param chargeRedundantToolSelects legacy timing, for replaying output captured from the legacy
	 *        pipeline: see
	 *        {@link org.rbxslicer.postprocessor.PostProcessorFeature#CHARGE_REDUNDANT_TOOL_SELECTS}
	 */
	public OutputTimeReplay(boolean chargeRedundantToolSelects)
	{
		this.chargeRedundantToolSelects = chargeRedundantToolSelects;
	}

	/**
	 * @param line one line of output gcode, comment included
	 * @return what the line costs; never {@code null}
	 */
	public LineTime accept(String line)
	{
		int semicolon = line.indexOf(';');
		String code = (semicolon < 0 ? line : line.substring(0, semicolon)).trim();
		String comment = semicolon < 0 ? "" : line.substring(semicolon);

		if (code.isEmpty())
		{
			if (line.startsWith(SUPPRESSED_TOOL_COMMENT) && (fusedToolChangePending || chargeRedundantToolSelects))
			{
				fusedToolChangePending = false;
				return new LineTime(Kind.TOOL_CHANGE, TimeAndVolumeCalc.TIME_FOR_NOZZLE_SELECT_S);
			}
			return LineTime.NONE;
		}

		String[] words = code.split("\\s+");
		String head = words[0];
		boolean toolWord = head.length() > 1 && head.charAt(0) == 'T' && Character.isDigit(head.charAt(1));
		if (toolWord && words.length == 1)
		{
			if (comment.contains(RESELECT_COMMENT))
				return LineTime.NONE;
			return new LineTime(Kind.TOOL_CHANGE, TimeAndVolumeCalc.TIME_FOR_NOZZLE_SELECT_S);
		}

		if (toolWord)
			fusedToolChangePending = true;
		if (toolWord || head.equals("G1") || head.equals("G0"))
			return acceptMotion(words);
		if (head.equals("G4"))
			return acceptDwell(words);
		if (head.equals("M109") || head.equals("M190"))
			return new LineTime(Kind.HEAT, 0);
		return LineTime.NONE;
	}

	private LineTime acceptMotion(String[] words)
	{
		double x = 0;
		double y = 0;
		double z = 0;
		double e = 0;
		double d = 0;
		double b = 0;
		double f = 0;
		boolean xSet = false;
		boolean ySet = false;
		boolean zSet = false;
		boolean eSet = false;
		boolean dSet = false;
		boolean bSet = false;
		boolean fSet = false;
		for (int i = 1; i < words.length; i++)
		{
			String w = words[i];
			if (w.length() < 2)
				continue;
			double value = parse(w.substring(1));
			if (Double.isNaN(value))
				continue;
			switch (w.charAt(0))
			{
				case 'X' ->
				{
					x = value;
					xSet = true;
				}
				case 'Y' ->
				{
					y = value;
					ySet = true;
				}
				case 'Z' ->
				{
					z = value;
					zSet = true;
				}
				case 'E' ->
				{
					e = value;
					eSet = true;
				}
				case 'D' ->
				{
					d = value;
					dSet = true;
				}
				case 'B' ->
				{
					b = value;
					bSet = true;
				}
				case 'F' ->
				{
					f = value;
					fSet = true;
				}
				default ->
				{
				}
			}
		}

		if (xSet || ySet || zSet)
			return acceptMovement(x, y, z, e, d, b, f, xSet, ySet, zSet, eSet || dSet || bSet, fSet);

		if (bSet)
		{
			// a NozzleValvePositionNode: not a feedrate provider, so the feedrate in force stands
			double[] moves = new double[MotionPlanner.N_AXES];
			moves[5] = b - lastB;
			lastB = b;
			return run(moves);
		}

		// a retract/unretract moves nothing but is a feedrate provider
		if (fSet && (eSet || dSet))
			feedrateInForce = f / 60.0;
		return LineTime.NONE;
	}

	private LineTime acceptMovement(double x, double y, double z, double e, double d, double b, double f,
			boolean xSet, boolean ySet, boolean zSet, boolean extrudes, boolean fSet)
	{
		// ledger N-07: a movement node's own feedrate, 0 when the line carries none
		feedrateInForce = fSet ? f / 60.0 : 0;

		double[] moves = new double[MotionPlanner.N_AXES];
		if (xSet && ySet)
		{
			moves[0] = x - sourceX;
			moves[1] = y - sourceY;
		}
		if (zSet)
		{
			moves[2] = sourceZSet ? z - sourceZ : z - lastZ;
			lastZ = z;
		}
		if (extrudes)
		{
			// an ExtrusionNode: a nozzle-position provider whose B is 0 unless the line sets it
			moves[3] = e;
			moves[4] = d;
			moves[5] = b - lastB;
			lastB = b;
		}

		sourceX = x;
		sourceY = y;
		sourceZ = z;
		sourceZSet = zSet;
		return run(moves);
	}

	private LineTime run(double[] moves)
	{
		MotionPlanner.TMoveResult result = MotionPlanner.calculateRunTime(lastTMove, feedrateInForce, moves);
		lastTMove = result.tMove();
		return new LineTime(Kind.MOVE, result.duration());
	}

	private static LineTime acceptDwell(String[] words)
	{
		double seconds = -1;
		for (int i = 1; i < words.length; i++)
		{
			String w = words[i];
			if (w.length() < 2)
				continue;
			double value = parse(w.substring(1));
			if (Double.isNaN(value))
				continue;
			if (w.charAt(0) == 'S')
				seconds = (int) value;
			else if (w.charAt(0) == 'P')
				seconds = ((int) value) / 1000.0;
		}
		return seconds > 0 ? new LineTime(Kind.DWELL, seconds) : LineTime.NONE;
	}

	private static double parse(String s)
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
}
