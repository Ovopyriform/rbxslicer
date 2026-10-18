package org.rbxslicer.postprocessor.time;

/**
 * The Robox firmware's trapezoidal motion planner (junction-speed-limited acceleration over a
 * 6-axis relative move, 1-move lookahead) — §9 of {@code GCODE_POSTPROCESSING.md}. Extracted
 * verbatim from {@link TimeAndVolumeCalc} so {@link OutputTimeReplay} runs the very same
 * arithmetic over output gcode; no behaviour change.
 */
final class MotionPlanner
{
	static final int N_AXES = 6; // X,Y,Z,E,D,B

	private static final double TIMER_FREQ = 96.0e6 / 32.0;
	private static final double SPEED_UNITS = TIMER_FREQ / 65536.0;
	private static final double ACCELERATION_UNITS = TIMER_FREQ * SPEED_UNITS / 4096.0;

	private static final double MAX_SPEED = 1200 * SPEED_UNITS;
	private static final double MIN_SPEED = 2 * SPEED_UNITS;
	private static final double ACCELERATION = 12 * ACCELERATION_UNITS;

	private static final double FILAMENT_CROSS_SECTIONAL_AREA = 1.75 * 1.75 * Math.PI / 4.0;

	private static final double[] MAX_SPEEDS = {200.0, 200.0, 3.5, 35.0, 35.0, 6.0}; // mm/sec
	private static final double[] STEPS_PER_UNIT = {133.7, 133.7, 6400.0, 747.0, 747.0, 2500.0}; // steps/mm

	private MotionPlanner()
	{
	}

	record TMoveResult(TMove tMove, double duration)
	{
	}

	static final class TMove
	{
		double[] inc = new double[N_AXES];
		double steps;
		double target_speed;
		double end_speed;
	}

	private static double calculateEndSpeed(TMove thisMove, TMove nextMove)
	{
		double v = nextMove.end_speed * nextMove.end_speed;
		v += 2.0 * nextMove.steps * ACCELERATION;
		double endSpeed = Math.sqrt(v);

		v = 0.0;
		for (int i = 0; i < N_AXES; i++)
		{
			v = Math.max(v, Math.abs(thisMove.inc[i] - nextMove.inc[i]));
		}

		if (v > 0.0)
		{
			endSpeed = Math.min(endSpeed, Math.sqrt(2.0 * ACCELERATION) / v);
		}

		endSpeed = Math.min(endSpeed, thisMove.target_speed);
		endSpeed = Math.min(endSpeed, nextMove.target_speed);
		endSpeed = Math.min(endSpeed, MAX_SPEED);
		endSpeed = Math.max(endSpeed, MIN_SPEED);
		return endSpeed;
	}

	private static double calculateDuration(TMove m)
	{
		double startSpeed = 0.0;
		double peakSpeed = Math.max(m.target_speed, Math.max(startSpeed, m.end_speed));
		double accelDist = (peakSpeed - startSpeed) * (peakSpeed + startSpeed) / (2.0 * ACCELERATION);
		double decelDist = (peakSpeed - m.end_speed) * (peakSpeed + m.end_speed) / (2.0 * ACCELERATION);
		double peakDist = m.steps - (accelDist + decelDist);

		if (peakDist < 0.0)
		{
			peakSpeed = Math.sqrt((ACCELERATION * m.steps) + (((startSpeed * startSpeed) + (m.end_speed * m.end_speed)) / 2.0));
			accelDist = (peakSpeed - startSpeed) * (peakSpeed + startSpeed) / (2.0 * ACCELERATION);
			decelDist = (peakSpeed - m.end_speed) * (peakSpeed + m.end_speed) / (2.0 * ACCELERATION);
			peakDist = 0.0;
		}

		double t = accelDist / (0.5 * (startSpeed + peakSpeed));
		t += peakDist / peakSpeed;
		t += decelDist / (0.5 * (peakSpeed + m.end_speed));
		return t;
	}

	/**
	 * Adds a move and calculates its run time given what preceded it (1-move lookahead only —
	 * not a faithful reproduction of the firmware's real multi-move lookahead, per spec §9).
	 * {@code moves[0..5]} are relative X,Y,Z (mm), E,D (mm³), B.
	 */
	static TMoveResult calculateRunTime(TMove lastTMove, double feedRate, double[] moves)
	{
		TMove newMove = null;
		double time = 0.0;

		moves[3] /= FILAMENT_CROSS_SECTIONAL_AREA;
		moves[4] /= FILAMENT_CROSS_SECTIONAL_AREA;

		double minDur = 0.0;
		double steps = 0.0;

		for (int i = 0; i < N_AXES; i++)
		{
			minDur = Math.max(minDur, Math.abs(moves[i]) / Math.min(feedRate, MAX_SPEEDS[i]));
			steps = Math.max(steps, Math.abs(moves[i]) * STEPS_PER_UNIT[i]);
		}

		if (steps > 0.0)
		{
			newMove = new TMove();

			for (int i = 0; i < N_AXES; i++)
			{
				newMove.inc[i] = moves[i] * STEPS_PER_UNIT[i] / steps;
			}

			double v = 0.0;
			for (int i = 0; i <= 2; i++)
			{
				v += moves[i] * moves[i];
			}
			v = Math.sqrt(v);
			minDur = Math.max(minDur, v / feedRate);
			newMove.target_speed = Math.max(MIN_SPEED, Math.min(MAX_SPEED, steps / minDur));
			newMove.end_speed = 0.0;
			newMove.steps = steps;
		}

		if (newMove != null)
		{
			if (lastTMove != null)
			{
				newMove.end_speed = calculateEndSpeed(lastTMove, newMove);
			}
			time = calculateDuration(newMove);
		}

		return new TMoveResult(newMove, time);
	}
}
