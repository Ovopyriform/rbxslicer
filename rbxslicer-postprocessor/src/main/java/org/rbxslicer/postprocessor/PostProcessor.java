package org.rbxslicer.postprocessor;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.MCodeNode;
import org.rbxslicer.postprocessor.node.SectionNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;
import org.rbxslicer.postprocessor.node.provider.IFeedrateProvider;
import org.rbxslicer.postprocessor.node.provider.IMovementProvider;
import org.rbxslicer.postprocessor.node.provider.IRenderable;
import org.rbxslicer.postprocessor.nozzle.CloseLogic;
import org.rbxslicer.postprocessor.nozzle.CloseUtilities;
import org.rbxslicer.postprocessor.nozzle.NozzleProxy;
import org.rbxslicer.postprocessor.nozzle.OpenLogic;
import org.rbxslicer.postprocessor.nozzle.OpenResult;
import org.rbxslicer.postprocessor.nozzle.ToolAssignment;
import org.rbxslicer.postprocessor.nozzle.ToolchangeManager;
import org.rbxslicer.postprocessor.heater.NozzleHeaterScheduler;
import org.rbxslicer.postprocessor.output.FooterWriter;
import org.rbxslicer.postprocessor.output.HeaderWriter;
import org.rbxslicer.postprocessor.output.LayerWriter;
import org.rbxslicer.postprocessor.parse.CuraGCodeParser;
import org.rbxslicer.postprocessor.parse.GCodeParseException;
import org.rbxslicer.postprocessor.parse.LayerParseResult;
import org.rbxslicer.postprocessor.parse.LayerParseState;
import org.rbxslicer.postprocessor.pass.CameraTriggerInserter;
import org.rbxslicer.postprocessor.pass.NodeRehabilitation;
import org.rbxslicer.postprocessor.pass.SpiralPrintFixer;
import org.rbxslicer.postprocessor.settings.CameraTriggerInfo;
import org.rbxslicer.postprocessor.settings.HeadType;
import org.rbxslicer.postprocessor.settings.PostProcessorSettings;
import org.rbxslicer.postprocessor.settings.PrinterInfo;
import org.rbxslicer.postprocessor.stats.PrintJobStatistics;
import org.rbxslicer.postprocessor.time.TimeAndVolumeCalc;
import org.rbxslicer.postprocessor.time.TimeAndVolumeCalcResult;
import org.rbxslicer.postprocessor.verify.OutputVerifier;
import org.rbxslicer.postprocessor.verify.VerifierResult;

/**
 * Whole-file orchestrator — §2/§3 of {@code GCODE_POSTPROCESSING.md}. Ported from the legacy
 * {@code nouveau.PostProcessor}'s {@code processInput}/{@code parseLayer}/{@code postProcess}/
 * {@code determineLayerPostProcessResult}, with the coupling replacements from §19 decision 6
 * already threaded through the collaborators this class wires together (settings records,
 * {@link PrinterInfo}, {@link IMacroSource}, an injected ID generator, {@link DoubleConsumer}/
 * {@link BooleanSupplier} in place of {@code DoubleProperty}/{@code javafx.concurrent.Task}).
 *
 * <p><b>Filesystem-agnostic by design, unlike legacy:</b> legacy opens the input/output files
 * itself. This class takes a {@link BufferedReader} and an {@link IGCodeSink} instead — the
 * caller owns file I/O (or hands in an in-memory {@code StringReader}/{@code StringWriter} for
 * tests and the golden harness). The whole input is read into memory up front to get a line
 * count for progress reporting, replacing legacy's separate {@code SystemUtils.countLinesInFile}
 * pre-pass with a single read — behaviourally equivalent, one fewer pass.
 *
 * <p><b>Spec §2 fix applied: verify runs before write, and nothing is written on verification
 * failure.</b> Legacy writes the entire output file, then verifies, leaving a complete-looking
 * but potentially-invalid file on disk even when {@code success=false}. {@link OutputVerifier}
 * only ever reads the node tree (never the written file), so moving it earlier is free. This
 * changes no golden-rung output (every captured golden fixture is verification-clean already, so
 * this reordering is byte-diff neutral) — it only changes behaviour on a failing run, which no
 * golden fixture exercises.
 */
public class PostProcessor
{
	private static final Logger LOGGER = LogManager.getLogger();

	private final String printJobUUID;
	private final String nameOfPrint;
	private final String profileName;
	private final PostProcessorFeatureSet featureSet;
	private final PostProcessorSettings settings;
	private final List<NozzleProxy> nozzleProxies;
	private final HeadType headType;
	private final String headTypeCode;
	private final PostProcessingMode postProcessingMode;
	private final boolean safetyFeaturesRequired;

	private final CuraGCodeParser parser = new CuraGCodeParser();
	private final PrinterInfo printerInfo;
	private final NodeRehabilitation nodeRehabilitation;
	private final ToolAssignment toolAssignment;
	private final CloseLogic closeLogic;
	private final OpenLogic openLogic;
	private final ToolchangeManager toolchangeManager;
	private final SpiralPrintFixer spiralPrintFixer = new SpiralPrintFixer();
	private final NozzleHeaterScheduler heaterScheduler = new NozzleHeaterScheduler(100, 120);
	private final OutputVerifier outputVerifier;
	private final HeaderWriter headerWriter;
	private final FooterWriter footerWriter;
	private final LayerWriter layerWriter = new LayerWriter();

	/**
	 * @param associatedExtruders extruder letter ("E"/"D") per tool number — replaces legacy's
	 * {@code HeadFile}/{@code NozzleData}/{@code HeadContainer} lookup chain (§19 decision 6).
	 * @param printerInfo always required (unlike legacy's nullable {@code Printer}) — a plain
	 * record is trivially constructible for the headless/estimation path too, so there is no
	 * null-object case to special-case.
	 * @param idGenerator source of {@link CloseLogic}'s copy-close audit-comment IDs — random in
	 * production, deterministic in tests/golden-diffs.
	 * @param safetyFeaturesRequired a job-scoped user preference (not a profile value — unlike
	 * {@link PostProcessorSettings#spiralPrint()}, this has no print-profile counterpart to
	 * shadow), passed straight through to the header/footer writers and {@link IMacroSource} for
	 * macro-variant selection.
	 */
	public PostProcessor(
			String printJobUUID,
			String nameOfPrint,
			String profileName,
			PostProcessorFeatureSet featureSet,
			PostProcessorSettings settings,
			HeadType headType,
			String headTypeCode,
			List<String> associatedExtruders,
			PrinterInfo printerInfo,
			Map<Integer, Integer> objectToNozzleNumberMap,
			CameraTriggerInfo cameraTriggerInfo,
			boolean safetyFeaturesRequired,
			IMacroSource macroSource,
			Supplier<String> idGenerator)
	{
		this.printJobUUID = printJobUUID;
		this.nameOfPrint = nameOfPrint;
		this.profileName = profileName;
		this.featureSet = featureSet;
		this.settings = settings;
		this.headType = headType;
		this.headTypeCode = headTypeCode;
		this.printerInfo = printerInfo;
		this.safetyFeaturesRequired = safetyFeaturesRequired;

		this.nozzleProxies = new ArrayList<>();
		for (int nozzleIndex = 0; nozzleIndex < settings.nozzles().size(); nozzleIndex++)
		{
			NozzleProxy proxy = new NozzleProxy(settings.nozzles().get(nozzleIndex));
			proxy.setNozzleReferenceNumber(nozzleIndex);
			nozzleProxies.add(proxy);
		}

		this.postProcessingMode = deriveProcessingMode(headType, printerInfo);

		this.nodeRehabilitation = new NodeRehabilitation(featureSet, nozzleProxies);
		this.toolAssignment = new ToolAssignment(nozzleProxies, settings, postProcessingMode, objectToNozzleNumberMap);
		CloseUtilities closeUtilities = new CloseUtilities(settings.numberOfPerimeters(), settings.perimeterExtrusionWidthMm());
		this.closeLogic = new CloseLogic(featureSet, closeUtilities, idGenerator);
		this.openLogic = new OpenLogic(featureSet, settings, associatedExtruders);
		this.toolchangeManager = new ToolchangeManager(featureSet, closeLogic, new CameraTriggerInserter(), cameraTriggerInfo);
		this.outputVerifier = new OutputVerifier(featureSet);
		this.headerWriter = new HeaderWriter(macroSource);
		this.footerWriter = new FooterWriter(macroSource);
	}

	/** Mirrors legacy's constructor-time mode derivation (`PostProcessor.java:184-227`). */
	private static PostProcessingMode deriveProcessingMode(HeadType headType, PrinterInfo printerInfo)
	{
		if (headType != HeadType.DUAL_MATERIAL_HEAD)
		{
			return PostProcessingMode.TASK_BASED_NOZZLE_SELECTION;
		}
		if (!printerInfo.eFitted() && !printerInfo.dFitted())
		{
			LOGGER.error("Attempt to postprocess with a DM head and no extruders fitted / available.");
			return PostProcessingMode.NO_AVAILABLE_EXTRUDERS;
		}
		if (!printerInfo.eFitted())
		{
			LOGGER.warn("Attempt to postprocess with a DM head and only the D extruder.");
			return PostProcessingMode.FORCED_USE_OF_D_EXTRUDER;
		}
		if (!printerInfo.dFitted())
		{
			LOGGER.warn("Attempt to postprocess with a DM head and only the E extruder.");
			return PostProcessingMode.FORCED_USE_OF_E_EXTRUDER;
		}
		return PostProcessingMode.LEAVE_TOOL_CHANGES_ALONE_DUAL;
	}

	public RoboxiserResult processInput(BufferedReader gcodeReader, IGCodeSink writer, BooleanSupplier isCancelled, DoubleConsumer taskProgress)
			throws IOException
	{
		RoboxiserResult result = new RoboxiserResult();
		result.setSuccess(false);

		if (postProcessingMode == PostProcessingMode.NO_AVAILABLE_EXTRUDERS)
		{
			return result;
		}

		List<String> allLines = new ArrayList<>();
		for (String line = gcodeReader.readLine(); line != null; line = gcodeReader.readLine())
		{
			allLines.add(line);
		}
		int totalLines = allLines.size();

		List<LayerPostProcessResult> postProcessResults = new ArrayList<>();
		LayerPostProcessResult lastPostProcessResult = new LayerPostProcessResult(null, 0, null, null, null, -1, 0);
		StringBuilder layerBuffer = new StringBuilder();
		int layerCounter = -1;
		double lastPercentSoFar = 0;

		for (int lineIndex = 0; lineIndex < totalLines; lineIndex++)
		{
			if (isCancelled.getAsBoolean())
			{
				return result;
			}

			double percentSoFar = ((double) (lineIndex + 1) / (double) totalLines) * 100;
			if (percentSoFar - lastPercentSoFar >= 1)
			{
				taskProgress.accept(percentSoFar);
				lastPercentSoFar = percentSoFar;
			}

			String lineRead = allLines.get(lineIndex).trim();

			if (layerCounter < 0 && lineRead.matches("T[0-1]"))
			{
				lastPostProcessResult.setLastObjectNumber(Integer.parseInt(lineRead.substring(1)));
			}

			if (lineRead.matches(";LAYER:[-]*[0-9]+"))
			{
				if (layerCounter >= 0)
				{
					LayerPostProcessResult parseResult = parseAndProcessLayer(layerBuffer, lastPostProcessResult);
					postProcessResults.add(parseResult);
					lastPostProcessResult = parseResult;
				}
				layerCounter++;
				layerBuffer = new StringBuilder();
				layerBuffer.append(lineRead).append('\n');
			}
			else if (!lineRead.isEmpty())
			{
				layerBuffer.append(lineRead).append('\n');
			}
		}

		LayerPostProcessResult lastLayerParseResult = parseAndProcessLayer(layerBuffer, lastPostProcessResult);
		postProcessResults.add(lastLayerParseResult);

		if (settings.spiralPrint())
		{
			spiralPrintFixer.fixSpiralPrint(postProcessResults);
		}

		OpenResult lastOpenResult = null;
		for (LayerPostProcessResult resultToBeProcessed : postProcessResults)
		{
			if (isCancelled.getAsBoolean())
			{
				return result;
			}

			toolAssignment.assignExtrusionToCorrectExtruder(resultToBeProcessed.getLayerData());

			if (featureSet.isEnabled(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES))
			{
				lastOpenResult = openLogic.insertOpens(resultToBeProcessed.getLayerData(), lastOpenResult);
			}
		}

		TimeAndVolumeCalc timeAndVolumeCalc = new TimeAndVolumeCalc(headType,
				featureSet.isEnabled(PostProcessorFeature.CHARGE_REDUNDANT_TOOL_SELECTS));
		TimeAndVolumeCalcResult timeAndVolumeCalcResult = timeAndVolumeCalc.calculateVolumeAndTime(postProcessResults);

		boolean nozzle0HeatRequired;
		boolean nozzle1HeatRequired;
		boolean eRequired;
		boolean dRequired;
		if (headType == HeadType.DUAL_MATERIAL_HEAD)
		{
			eRequired = nozzle1HeatRequired = timeAndVolumeCalcResult.getExtruderEStats().getVolume() > 0;
			dRequired = nozzle0HeatRequired = timeAndVolumeCalcResult.getExtruderDStats().getVolume() > 0;
		}
		else
		{
			nozzle0HeatRequired = false;
			nozzle1HeatRequired = false;
			eRequired = true;
			dRequired = false;
		}

		if (headType == HeadType.DUAL_MATERIAL_HEAD
				&& postProcessingMode != PostProcessingMode.FORCED_USE_OF_D_EXTRUDER
				&& postProcessingMode != PostProcessingMode.FORCED_USE_OF_E_EXTRUDER)
		{
			heaterScheduler.scheduleHeaters(postProcessResults, nozzle0HeatRequired, nozzle1HeatRequired);
		}

		List<VerifierResult> verificationResults = outputVerifier.verifyAllLayers(postProcessResults, headType);
		if (!verificationResults.isEmpty())
		{
			logVerificationErrors(verificationResults);
			result.setSuccess(false);
			return result;
		}

		headerWriter.prependPrePrintHeader(writer, headTypeCode, settings, nozzle0HeatRequired, nozzle1HeatRequired, safetyFeaturesRequired);

		List<Integer> layerNumberToLineNumber = new ArrayList<>();
		for (LayerPostProcessResult resultToBeProcessed : postProcessResults)
		{
			if (isCancelled.getAsBoolean())
			{
				return result;
			}

			LayerNode layerData = resultToBeProcessed.getLayerData();
			if (layerData.getLayerNumber() == 1)
			{
				if (headType == HeadType.SINGLE_MATERIAL_HEAD
						|| (headType == HeadType.DUAL_MATERIAL_HEAD
								&& (postProcessingMode == PostProcessingMode.FORCED_USE_OF_D_EXTRUDER
										|| postProcessingMode == PostProcessingMode.FORCED_USE_OF_E_EXTRUDER)))
				{
					writeSingleMaterialNozzleTemperatureCommand(writer, nozzle0HeatRequired, nozzle1HeatRequired);
				}

				MCodeNode bedTemp = new MCodeNode(140);
				bedTemp.setCommentText("Go to bed temperature from loaded reel - don't wait");
				writer.writeOutput(bedTemp.renderForOutput());
				writer.newLine();
			}

			layerWriter.writeLayerToFile(layerData, writer);
			updateLayerToLineNumber(layerData, layerNumberToLineNumber, writer);
		}

		footerWriter.appendPostPrintFooter(writer, timeAndVolumeCalcResult, headTypeCode, nozzle0HeatRequired, nozzle1HeatRequired, safetyFeaturesRequired);

		// N-02 fix: legacy unconditionally does layerNumberToLineNumber.set(size()-1, ...), an
		// IndexOutOfBoundsException on a layer-less input. Guarded here instead.
		if (!layerNumberToLineNumber.isEmpty())
		{
			layerNumberToLineNumber.set(layerNumberToLineNumber.size() - 1, writer.getNumberOfLinesOutput());
		}
		int numLines = writer.getNumberOfLinesOutput();

		PrintJobStatistics statistics = new PrintJobStatistics(
				headTypeCode,
				headType.name(),
				eRequired,
				dRequired,
				printJobUUID,
				nameOfPrint,
				profileName,
				settings.layerHeightMm(),
				numLines,
				timeAndVolumeCalcResult.getExtruderEStats().getVolume(),
				timeAndVolumeCalcResult.getExtruderDStats().getVolume(),
				0,
				layerNumberToLineNumber,
				timeAndVolumeCalcResult.getExtruderEStats().getDuration().getLayerNumberToPredictedDuration(),
				timeAndVolumeCalcResult.getExtruderDStats().getDuration().getLayerNumberToPredictedDuration(),
				timeAndVolumeCalcResult.getFeedrateIndependentDuration().getLayerNumberToPredictedDuration(),
				timeAndVolumeCalcResult.getExtruderEStats().getDuration().getTotalDuration()
						+ timeAndVolumeCalcResult.getExtruderDStats().getDuration().getTotalDuration()
						+ timeAndVolumeCalcResult.getFeedrateIndependentDuration().getTotalDuration());

		result.setPrintJobStatistics(statistics);
		result.setSuccess(true);
		return result;
	}

	private void writeSingleMaterialNozzleTemperatureCommand(IGCodeSink writer, boolean useNozzle0Heater, boolean useNozzle1Heater)
			throws IOException
	{
		MCodeNode nozzleTemp = new MCodeNode(104);
		if (useNozzle0Heater || (!useNozzle0Heater && !useNozzle1Heater))
		{
			nozzleTemp.setSOnly(true);
		}
		if (useNozzle1Heater)
		{
			nozzleTemp.setTOnly(true);
		}
		nozzleTemp.setCommentText(" Go to nozzle temperature from loaded reel - don't wait");
		writer.writeOutput(nozzleTemp.renderForOutput());
		writer.newLine();
	}

	/** Ported from the dissolved legacy {@code UtilityMethods.updateLayerToLineNumber}. */
	private void updateLayerToLineNumber(LayerNode layerData, List<Integer> layerNumberToLineNumber, IGCodeSink writer)
	{
		int layerNumber = layerData.getLayerNumber();
		if (layerNumber < 0)
		{
			return;
		}
		int nLines = writer.getNumberOfLinesOutput();
		for (int i = layerNumberToLineNumber.size(); i < layerNumber; ++i)
		{
			LOGGER.warn("Adding missing layer number {} to layer to line number map", i);
			layerNumberToLineNumber.add(nLines);
		}
		layerNumberToLineNumber.add(layerNumber, nLines);
	}

	private void logVerificationErrors(List<VerifierResult> verificationResults)
	{
		LOGGER.error("Fatal errors found in post-processed file");
		for (VerifierResult verifierResult : verificationResults)
		{
			GCodeEventNode nodeInError = verifierResult.getNodeInError();
			String nodeDescription = nodeInError instanceof IRenderable renderable
					? renderable.renderForOutput()
					: nodeInError.toString();
			LOGGER.error("{} at Layer:{} Tool:{} Node:{}",
					verifierResult.getResultType().getDescription(), verifierResult.getLayerNumber(),
					verifierResult.getToolNumber(), nodeDescription);
		}
		LOGGER.error("======================================");
	}

	private LayerPostProcessResult parseAndProcessLayer(StringBuilder layerBuffer, LayerPostProcessResult lastLayerParseResult)
	{
		if (layerBuffer.length() == 0)
		{
			return lastLayerParseResult;
		}

		LayerParseState stateIn = new LayerParseState(
				lastLayerParseResult.getLastLineNumber(),
				lastLayerParseResult.getLastFeedrateInForce(),
				lastLayerParseResult.getLastObjectNumber().orElse(-1),
				lastLayerParseResult.getLastSection(),
				lastLayerParseResult.getLastXPosition(),
				lastLayerParseResult.getLastYPosition(),
				lastLayerParseResult.getLastHeadHeight());

		LayerParseResult parseResult;
		try
		{
			parseResult = parser.parseLayer(layerBuffer.toString(), stateIn, printerInfo);
		}
		catch (GCodeParseException ex)
		{
			throw new RuntimeException("Parsing failure", ex);
		}

		LayerPostProcessResult postProcessResult = postProcess(parseResult.layer(), lastLayerParseResult);
		LayerParseState stateOut = parseResult.stateOut();
		postProcessResult.setLastFeedrateInForce(stateOut.feedrateInForce());
		postProcessResult.setLastLineNumber(stateOut.startingLineNumber());
		postProcessResult.setLastObjectNumber(stateOut.currentObject());
		postProcessResult.setLastSection(stateOut.currentSection());
		postProcessResult.setLastXPosition(stateOut.currentX());
		postProcessResult.setLastYPosition(stateOut.currentY());
		postProcessResult.setLastHeadHeight(stateOut.currentZ());
		return postProcessResult;
	}

	private LayerPostProcessResult postProcess(LayerNode layerNode, LayerPostProcessResult lastLayerParseResult)
	{
		linkMovementBeforeLayer(layerNode, lastLayerParseResult);

		if (lastLayerParseResult.getLayerData() == null)
		{
			nodeRehabilitation.removeFirstUnretractWithNoRetract(layerNode);
		}

		nodeRehabilitation.rehabilitateUnretractNodes(layerNode);
		nodeRehabilitation.rehomeOrphanObjects(layerNode, lastLayerParseResult);

		int lastObjectNumber = toolAssignment.insertNozzleControlSectionsByObject(layerNode, lastLayerParseResult);

		nodeRehabilitation.recalculateSectionExtrusion(layerNode);
		nodeRehabilitation.calculatePerRetractExtrusionAndNode(layerNode);

		closeLogic.insertCloseNodes(layerNode, lastLayerParseResult, nozzleProxies);
		toolchangeManager.suppressUnnecessaryToolChangesAndInsertToolchangeCloses(
				layerNode, lastLayerParseResult::getLastToolSelectInForce, nozzleProxies);

		if (featureSet.isEnabled(PostProcessorFeature.INSERT_CAMERA_CONTROL_POINTS))
		{
			toolchangeManager.insertCameraTriggersAndCloses(layerNode, nozzleProxies);
		}

		LayerPostProcessResult postProcessResult = determineLayerPostProcessResult(layerNode, lastLayerParseResult);
		postProcessResult.setLastObjectNumber(lastObjectNumber);
		return postProcessResult;
	}

	/**
	 * Hands {@code layerNode} the last X/Y-positioned movement of the layer before it, so a close
	 * that has to split the layer's first extrusion can still find the point that extrusion starts
	 * from (see {@link LayerNode#getMovementBeforeLayer()}).
	 */
	private void linkMovementBeforeLayer(LayerNode layerNode, LayerPostProcessResult lastLayerParseResult)
	{
		LayerNode previousLayer = lastLayerParseResult.getLayerData();
		if (previousLayer == null)
		{
			return;
		}

		Iterator<GCodeEventNode> backwards = previousLayer.getAbsolutelyTheLastEvent().treeSpanningBackwardsAndMeIterator();
		while (backwards.hasNext())
		{
			if (backwards.next() instanceof IMovementProvider movementProvider
					&& movementProvider.getMovement().isXSet() && movementProvider.getMovement().isYSet())
			{
				layerNode.setMovementBeforeLayer(movementProvider);
				return;
			}
		}
	}

	/** Ported verbatim from legacy {@code PostProcessor.determineLayerPostProcessResult}. */
	private LayerPostProcessResult determineLayerPostProcessResult(LayerNode layerNode, LayerPostProcessResult lastLayerPostProcessResult)
	{
		Iterator<GCodeEventNode> layerIterator = layerNode.treeSpanningIterator(null);

		double lastFeedrate = -1;
		SectionNode lastSectionNode = null;
		ToolSelectNode lastToolSelectNode = null;
		ToolSelectNode firstToolSelectNodeWithSameNumber = null;

		while (layerIterator.hasNext())
		{
			GCodeEventNode foundNode = layerIterator.next();

			if (foundNode instanceof IFeedrateProvider feedrateProvider)
			{
				if (feedrateProvider.getFeedrate().getFeedRate_mmPerMin() < 0)
				{
					if (lastFeedrate < 0)
					{
						feedrateProvider.getFeedrate().setFeedRate_mmPerMin(lastLayerPostProcessResult.getLastFeedrateInForce());
					}
					else
					{
						feedrateProvider.getFeedrate().setFeedRate_mmPerMin(lastFeedrate);
					}
				}
				lastFeedrate = feedrateProvider.getFeedrate().getFeedRate_mmPerMin();
			}

			if (foundNode instanceof ToolSelectNode newToolSelectNode)
			{
				if (lastToolSelectNode != null)
				{
					if (newToolSelectNode.getToolNumber() != lastToolSelectNode.getToolNumber())
					{
						firstToolSelectNodeWithSameNumber = newToolSelectNode;
					}
				}
				else
				{
					firstToolSelectNodeWithSameNumber = newToolSelectNode;
				}
				lastToolSelectNode = newToolSelectNode;
			}
			else if (foundNode instanceof SectionNode sectionNode)
			{
				lastSectionNode = sectionNode;
			}
		}

		if (lastSectionNode == null)
		{
			lastSectionNode = lastLayerPostProcessResult.getLastSectionNodeInForce();
		}
		if (lastToolSelectNode == null)
		{
			lastToolSelectNode = lastLayerPostProcessResult.getLastToolSelectInForce();
		}

		return new LayerPostProcessResult(
				layerNode, -1, lastSectionNode, lastToolSelectNode, firstToolSelectNodeWithSameNumber, lastFeedrate, 0);
	}
}
