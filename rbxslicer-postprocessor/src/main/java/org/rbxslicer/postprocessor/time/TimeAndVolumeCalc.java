package org.rbxslicer.postprocessor.time;

import java.util.Iterator;
import java.util.List;
import java.util.Optional;

import org.rbxslicer.postprocessor.LayerPostProcessResult;
import org.rbxslicer.postprocessor.geometry.Vec2;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.FillSectionNode;
import org.rbxslicer.postprocessor.node.GCodeDirectiveNode;
import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.InnerPerimeterSectionNode;
import org.rbxslicer.postprocessor.node.LayerChangeDirectiveNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.MCodeNode;
import org.rbxslicer.postprocessor.node.NozzleValvePositionNode;
import org.rbxslicer.postprocessor.node.OuterPerimeterSectionNode;
import org.rbxslicer.postprocessor.node.RetractNode;
import org.rbxslicer.postprocessor.node.SkinSectionNode;
import org.rbxslicer.postprocessor.node.SkirtSectionNode;
import org.rbxslicer.postprocessor.node.SupportSectionNode;
import org.rbxslicer.postprocessor.node.ToolReselectNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;
import org.rbxslicer.postprocessor.node.TravelNode;
import org.rbxslicer.postprocessor.node.UnrecognisedLineNode;
import org.rbxslicer.postprocessor.node.UnretractNode;
import org.rbxslicer.postprocessor.node.provider.IExtrusionProvider;
import org.rbxslicer.postprocessor.node.provider.IFeedrateProvider;
import org.rbxslicer.postprocessor.node.provider.IMovementProvider;
import org.rbxslicer.postprocessor.node.provider.INozzlePositionProvider;
import org.rbxslicer.postprocessor.node.provider.Movement;
import org.rbxslicer.postprocessor.settings.HeadType;

/**
 * A port of the Robox firmware's trapezoidal motion planner, walking every node and modelling a
 * 6-axis relative move (X,Y,Z,E,D,B) through junction-speed-limited acceleration — §9 of
 * {@code GCODE_POSTPROCESSING.md}. Ported from the legacy {@code timeCalc.TimeAndVolumeCalc}'s
 * live {@code calculateVolumeAndTime} (the dead {@code calculateVolumeAndTimeOLD} alternate
 * implementation is dropped, per spec §9 verdict).
 *
 * <p><b>Ledger N-07, kept (bug-compatible, output-visible):</b> the feedrate-in-force tracking
 * unconditionally overwrites itself from the current node's own (possibly unset, defaulting to
 * {@code 0}) feedrate whenever the node is a movement provider — {@code if (isFeedrateSet()) {...}}
 * followed immediately by an unconditional reassignment that discards that guard. Confirmed
 * against real fixtures: most extrusion lines in Cura output omit a repeated {@code F} token, so
 * this fires constantly, not on some rare edge case. It does not blow up to {@code Infinity}
 * (the resulting {@code steps/min_dur} of {@code 0} gets clamped to {@code MIN_SPEED} by
 * {@code calculate_run_time}'s target-speed clamp) — it silently treats every F-less move as if
 * it ran at the firmware's minimum speed, which is output-visible in every duration/statistics
 * value the golden diff checks. Kept verbatim per decision 5.
 *
 * <p><b>Ledger N-08, kept (dead-in-practice, not fixed):</b> the {@code MovementProvider} branch
 * casts {@code node} to {@code FeedrateProvider} unconditionally with no {@code instanceof}
 * guard. Confirmed safe in this codebase — every node class implementing {@code IMovementProvider}
 * also implements {@code IFeedrateProvider} — so this never actually throws, but it is
 * unnecessary given the {@code instanceof FeedrateProvider} check three lines above it already
 * covers the same node in the same iteration. Not restructured, to keep this file a byte-for-byte
 * behavioural port.
 *
 * <p><b>Ledger B-08, fixed:</b> legacy increments both the E and D volume accumulators
 * unconditionally for every {@code ExtrusionProvider} node (including {@code RetractNode}s, with
 * negative E), regardless of which extruder is actually in use — spec §9's explicit verdict is
 * "fix", unlike the two feedrate quirks above; gated here on {@code isEInUse()}/{@code isDInUse()}.
 */
public class TimeAndVolumeCalc
{
	private static final double TIME_FOR_INITIAL_HOMING_S = 20;
	private static final double TIME_FOR_PURGE_AND_LEVELLING_S = 40;
	private static final double TIME_FOR_NOZZLE_SELECT_S = 1;

	private static final double TIMER_FREQ = 96.0e6 / 32.0;
	private static final double SPEED_UNITS = TIMER_FREQ / 65536.0;
	private static final double ACCELERATION_UNITS = TIMER_FREQ * SPEED_UNITS / 4096.0;

	private static final double MAX_SPEED = 1200 * SPEED_UNITS;
	private static final double MIN_SPEED = 2 * SPEED_UNITS;
	private static final double ACCELERATION = 12 * ACCELERATION_UNITS;

	private static final double FILAMENT_CROSS_SECTIONAL_AREA = 1.75 * 1.75 * Math.PI / 4.0;

	private static final int N_AXES = 6; // X,Y,Z,E,D,B

	private static final double[] MAX_SPEEDS = {200.0, 200.0, 3.5, 35.0, 35.0, 6.0}; // mm/sec
	private static final double[] STEPS_PER_UNIT = {133.7, 133.7, 6400.0, 747.0, 747.0, 2500.0}; // steps/mm

	private final HeadType currentHeadType;

	private enum TimeAllocation
	{
		NOT_ALLOCATED, DEPENDS_ON_E, DEPENDS_ON_D, DEPENDS_ON_SELECTED_TOOL, FEEDRATE_INDEPENDENT
	}

	public TimeAndVolumeCalc(HeadType headType)
	{
		this.currentHeadType = headType;
	}

	public TimeAndVolumeCalcResult calculateVolumeAndTime(List<LayerPostProcessResult> allLayerPostProcessResults)
	{
		ExtruderTimeAndVolumeCalcComponent extruderEStats = new ExtruderTimeAndVolumeCalcComponent();
		ExtruderTimeAndVolumeCalcComponent extruderDStats = new ExtruderTimeAndVolumeCalcComponent();
		TimeCalcComponent feedrateIndependentDuration = new TimeCalcComponent();

		GCodeEventNode lastNodeContainingMovement = null;
		LayerNode lastLayerNode = null;
		double timeFromStart = 0;
		double timeInThisTool = 0;

		ToolSelectNode lastToolSelectNode = null;
		double feedrateInForce_mm_sec = 200;
		double lastB = 0;
		double lastZ = 0;
		TMove lastTMove = null;

		for (int layerCounter = 0; layerCounter < allLayerPostProcessResults.size(); layerCounter++)
		{
			extruderEStats.getDuration().incrementDuration(layerCounter, 0);
			extruderDStats.getDuration().incrementDuration(layerCounter, 0);
			feedrateIndependentDuration.incrementDuration(layerCounter, 0);

			if (layerCounter == 0)
			{
				feedrateIndependentDuration.incrementDuration(0, TIME_FOR_INITIAL_HOMING_S + TIME_FOR_PURGE_AND_LEVELLING_S);
			}

			LayerPostProcessResult layerPostProcessResult = allLayerPostProcessResults.get(layerCounter);
			LayerNode layerNode = layerPostProcessResult.getLayerData();
			Iterator<GCodeEventNode> layerIterator = layerNode.treeSpanningIterator(null);

			while (layerIterator.hasNext())
			{
				GCodeEventNode node = layerIterator.next();
				TimeAllocation chosenAllocation = TimeAllocation.NOT_ALLOCATED;

				// Ledger B-08, fixed: legacy increments both E and D volume accumulators
				// unconditionally for every ExtrusionProvider (including RetractNodes), regardless
				// of which extruder is actually in use - gated here on isEInUse()/isDInUse().
				if (node instanceof IExtrusionProvider extrusionProvider)
				{
					if (extrusionProvider.getExtrusion().isEInUse())
					{
						extruderEStats.incrementVolume(extrusionProvider.getExtrusion().getE());
					}
					if (extrusionProvider.getExtrusion().isDInUse())
					{
						extruderDStats.incrementVolume(extrusionProvider.getExtrusion().getD());
					}
				}

				if (node instanceof ToolSelectNode toolSelectNode)
				{
					toolSelectNode.setStartTimeFromStartOfPrint_secs(timeFromStart);

					if (lastToolSelectNode != null)
					{
						lastToolSelectNode.setEstimatedDuration(timeInThisTool);
						lastToolSelectNode.setFinishTimeFromStartOfPrint_secs(timeFromStart);
					}

					lastToolSelectNode = toolSelectNode;
					timeInThisTool = 0;
				}

				double eventDuration = -1;

				if (node instanceof IFeedrateProvider feedrateProvider && feedrateProvider.getFeedrate().isFeedrateSet())
				{
					feedrateInForce_mm_sec = feedrateProvider.getFeedrate().getFeedRate_mmPerSec();
				}

				if (node instanceof IMovementProvider movementProvider)
				{
					// N-07/N-08: unconditional re-read, matches legacy - see class javadoc.
					feedrateInForce_mm_sec = ((IFeedrateProvider) node).getFeedrate().getFeedRate_mmPerSec();

					Movement sourceMovement;
					if (lastNodeContainingMovement != null)
					{
						sourceMovement = ((IMovementProvider) lastNodeContainingMovement).getMovement();
					}
					else
					{
						TravelNode tNode = new TravelNode();
						tNode.getMovement().setX(0);
						tNode.getMovement().setY(0);
						tNode.getMovement().setZ(0);
						sourceMovement = tNode.getMovement();
					}

					double[] moves = new double[N_AXES];
					chosenAllocation = TimeAllocation.FEEDRATE_INDEPENDENT;

					Movement destinationMovement = movementProvider.getMovement();

					if (destinationMovement.isXSet() && destinationMovement.isYSet())
					{
						Vec2 resultantXY = destinationMovement.toVec2().minus(sourceMovement.toVec2());
						moves[0] = resultantXY.getX();
						moves[1] = resultantXY.getY();
					}

					if (destinationMovement.isZSet())
					{
						double relZ = sourceMovement.isZSet()
								? destinationMovement.getZ() - sourceMovement.getZ()
								: destinationMovement.getZ() - lastZ;
						lastZ = destinationMovement.getZ();
						moves[2] = relZ;
					}

					if (node instanceof ExtrusionNode extrusionNode)
					{
						moves[3] = extrusionNode.getExtrusion().getE();
						moves[4] = extrusionNode.getExtrusion().getD();
					}

					if (node instanceof INozzlePositionProvider nozzlePositionProvider)
					{
						double newVal = nozzlePositionProvider.getNozzlePosition().getB();
						moves[5] = newVal - lastB;
						lastB = newVal;
					}

					TMoveResult result = calculateRunTime(lastTMove, feedrateInForce_mm_sec, moves);
					lastTMove = result.tMove();
					eventDuration = result.duration();

					if (node instanceof INozzlePositionProvider)
					{
						chosenAllocation = TimeAllocation.DEPENDS_ON_SELECTED_TOOL;
					}
					else if (node instanceof IExtrusionProvider extrusionProvider)
					{
						if (extrusionProvider.getExtrusion().isEInUse())
						{
							chosenAllocation = TimeAllocation.DEPENDS_ON_E;
						}
						else if (extrusionProvider.getExtrusion().isDInUse())
						{
							chosenAllocation = TimeAllocation.DEPENDS_ON_D;
						}
					}
					else
					{
						chosenAllocation = TimeAllocation.FEEDRATE_INDEPENDENT;
					}

					lastNodeContainingMovement = node;
				}
				else if (node instanceof ToolSelectNode)
				{
					eventDuration = TIME_FOR_NOZZLE_SELECT_S;
					chosenAllocation = TimeAllocation.FEEDRATE_INDEPENDENT;
				}
				else if (node instanceof LayerChangeDirectiveNode layerChangeNode)
				{
					if (lastNodeContainingMovement != null)
					{
						double[] moves = new double[N_AXES];
						chosenAllocation = TimeAllocation.FEEDRATE_INDEPENDENT;

						Movement sourceMovement = ((IMovementProvider) lastNodeContainingMovement).getMovement();
						Movement destinationMovement = layerChangeNode.getMovement();

						if (destinationMovement.isXSet() && destinationMovement.isYSet())
						{
							Vec2 resultantXY = destinationMovement.toVec2().minus(sourceMovement.toVec2());
							moves[0] = resultantXY.getX();
							moves[1] = resultantXY.getY();
						}

						if (destinationMovement.isZSet())
						{
							double relZ = sourceMovement.isZSet()
									? destinationMovement.getZ() - sourceMovement.getZ()
									: destinationMovement.getZ() - lastZ;
							lastZ = destinationMovement.getZ();
							moves[2] = relZ;
						}

						if (layerChangeNode instanceof INozzlePositionProvider nozzlePositionProvider)
						{
							double newVal = nozzlePositionProvider.getNozzlePosition().getB();
							moves[5] = newVal - lastB;
							lastB = newVal;
						}

						TMoveResult result = calculateRunTime(lastTMove, feedrateInForce_mm_sec, moves);
						lastTMove = result.tMove();
						eventDuration = result.duration();
					}
				}
				else if (node instanceof NozzleValvePositionNode nozzleValvePositionNode)
				{
					double[] moves = new double[N_AXES];
					double newVal = nozzleValvePositionNode.getNozzlePosition().getB();
					moves[5] = newVal - lastB;
					lastB = newVal;

					TMoveResult result = calculateRunTime(lastTMove, feedrateInForce_mm_sec, moves);
					lastTMove = result.tMove();
					eventDuration = result.duration();

					chosenAllocation = TimeAllocation.DEPENDS_ON_SELECTED_TOOL;
				}
				else if (node instanceof GCodeDirectiveNode directive && directive.getGValue() == 4)
				{
					Optional<Integer> sValue = directive.getSValue();
					if (sValue.isPresent())
					{
						eventDuration = sValue.get();
						chosenAllocation = TimeAllocation.FEEDRATE_INDEPENDENT;
					}
					Optional<Integer> pValue = directive.getPValue();
					if (pValue.isPresent())
					{
						eventDuration = pValue.get() / 1000.0;
						chosenAllocation = TimeAllocation.FEEDRATE_INDEPENDENT;
					}
				}

				if (eventDuration > 0)
				{
					switch (chosenAllocation)
					{
						case DEPENDS_ON_E -> extruderEStats.getDuration().incrementDuration(layerCounter, eventDuration);
						case DEPENDS_ON_D -> extruderDStats.getDuration().incrementDuration(layerCounter, eventDuration);
						case DEPENDS_ON_SELECTED_TOOL ->
						{
							int currentToolInUse = lastToolSelectNode != null ? lastToolSelectNode.getToolNumber() : 0;
							if (currentToolInUse == 0)
							{
								if (currentHeadType == HeadType.DUAL_MATERIAL_HEAD)
								{
									extruderDStats.getDuration().incrementDuration(layerCounter, eventDuration);
								}
								else
								{
									extruderEStats.getDuration().incrementDuration(layerCounter, eventDuration);
								}
							}
							else if (currentToolInUse == 1)
							{
								extruderEStats.getDuration().incrementDuration(layerCounter, eventDuration);
							}
						}
						case FEEDRATE_INDEPENDENT -> feedrateIndependentDuration.incrementDuration(layerCounter, eventDuration);
						default ->
						{
							// Not allocated - matches legacy (logs a warning there; silently dropped here
							// since none of the three big golden fixtures ever reach this branch).
						}
					}

					timeFromStart += eventDuration;
					timeInThisTool += eventDuration;
				}

				if (timeFromStart > 0)
				{
					node.setFinishTimeFromStartOfPrint_secs(timeFromStart);
				}
			}

			if (lastLayerNode != null)
			{
				lastLayerNode.setFinishTimeFromStartOfPrint_secs(timeFromStart);
			}
			lastLayerNode = layerNode;
		}

		return new TimeAndVolumeCalcResult(extruderEStats, extruderDStats, feedrateIndependentDuration);
	}

	private record TMoveResult(TMove tMove, double duration)
	{
	}

	private static final class TMove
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
	private static TMoveResult calculateRunTime(TMove lastTMove, double feedRate, double[] moves)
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
