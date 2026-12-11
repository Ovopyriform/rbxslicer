package org.rbxslicer.postprocessor.nozzle;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.postprocessor.LayerPostProcessResult;
import org.rbxslicer.postprocessor.PostProcessorFeature;
import org.rbxslicer.postprocessor.PostProcessorFeatureSet;
import org.rbxslicer.postprocessor.geometry.Vec2;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.InnerPerimeterSectionNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.NodeProcessingException;
import org.rbxslicer.postprocessor.node.NozzleValvePositionNode;
import org.rbxslicer.postprocessor.node.OuterPerimeterSectionNode;
import org.rbxslicer.postprocessor.node.RetractNode;
import org.rbxslicer.postprocessor.node.SectionNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;
import org.rbxslicer.postprocessor.node.TravelNode;
import org.rbxslicer.postprocessor.node.iterator.IIteratorWithOrigin;
import org.rbxslicer.postprocessor.node.provider.Extrusion;
import org.rbxslicer.postprocessor.node.provider.IExtrusionProvider;
import org.rbxslicer.postprocessor.node.provider.IMovementProvider;
import org.rbxslicer.postprocessor.node.provider.INozzlePositionProvider;
import org.rbxslicer.postprocessor.node.provider.Movement;

/**
 * The nozzle open/close decision tree — the engineering core of the post processor. Ported from
 * the legacy {@code nouveau.CloseLogic} (§6 of {@code GCODE_POSTPROCESSING.md}).
 *
 * <p><b>Bug-compatible on purpose (decision 5):</b> the two B-ramp formulas in
 * {@link #overwriteClose} and {@link #copyClose}, and their in-place-mutate vs. clone-and-elide
 * distinction, are ported byte-for-byte — this is the real engineering content of the module and
 * the golden-diff's central subject. <b>Fixed (output-invisible):</b> ledger B-01 (NPE risk in
 * {@link #partialOpenAndCloseAtEndOfExtrusion}) and B-02 ({@link #overwriteClose} always reported
 * {@code CloseResult(1.0, ejectionVolume, ...)} regardless of the true starting
 * position/volume) — confirmed output-invisible because no caller in the whole pipeline reads
 * {@code CloseResult}'s position/volume fields, only {@code Optional::isPresent}. See
 * {@link CloseResult}'s javadoc for why {@link #copyClose}'s equivalent-looking
 * {@code (1.0, volumeToCloseOver, ...)} is not the same bug and was left as-is.
 */
public class CloseLogic
{
	private static final Logger LOGGER = LogManager.getLogger();

	private final PostProcessorFeatureSet featureSet;
	private final CloseUtilities closeUtilities;
	private final Supplier<String> idGenerator;

	/**
	 * @param idGenerator source of the 16-hex-ish IDs embedded in copy-close audit comments
	 * (replaces legacy's {@code SystemUtils.generate16DigitID()}) — injected so tests (and the
	 * golden harness) can use a deterministic counter instead of random IDs.
	 */
	public CloseLogic(PostProcessorFeatureSet featureSet, CloseUtilities closeUtilities, Supplier<String> idGenerator)
	{
		this.featureSet = featureSet;
		this.closeUtilities = closeUtilities;
		this.idGenerator = idGenerator;
	}

	/**
	 * Walks backwards through {@code sectionsToConsider} collecting {@link IMovementProvider}
	 * nodes and summing E extrusion (E only — ledger B-04, kept as a tracked inconsistency with
	 * {@link NozzleTreeSearch#findAvailableExtrusion}, which sums E+D). Leading travels are
	 * trimmed off the result.
	 */
	InScopeEvents extractAvailableMovements(
			GCodeEventNode startingNode,
			List<SectionNode> sectionsToConsider,
			boolean includeInternalPerimeters,
			boolean includeExternalPerimeters,
			boolean stopAtNozzlePositionEvent,
			boolean stopWhenPerimeterHit)
	{
		List<SectionNode> availableSectionsToCloseOver = sectionsToConsider;

		int sectionCounter = -1;
		boolean haveConsumedStartNode = true;

		if (startingNode.getParent().isPresent() && startingNode.getParent().get() instanceof SectionNode)
		{
			for (int i = 0; i < availableSectionsToCloseOver.size(); i++)
			{
				if (availableSectionsToCloseOver.get(i) == startingNode.getParent().get())
				{
					sectionCounter = i;
					haveConsumedStartNode = false;
					break;
				}
			}
		}

		if (sectionCounter < 0)
		{
			sectionCounter = availableSectionsToCloseOver.size() - 1;
		}

		List<GCodeEventNode> movementNodes = new ArrayList<>();
		boolean keepLooking = true;
		double availableExtrusion = 0;

		while (sectionCounter >= 0 && sectionCounter < availableSectionsToCloseOver.size() && keepLooking)
		{
			SectionNode sectionNode = availableSectionsToCloseOver.get(sectionCounter);

			if ((sectionNode instanceof InnerPerimeterSectionNode || sectionNode instanceof OuterPerimeterSectionNode)
					&& stopWhenPerimeterHit)
			{
				break;
			}

			sectionCounter -= 1;

			Iterator<GCodeEventNode> sectionIterator;
			if (!haveConsumedStartNode)
			{
				sectionIterator = startingNode.meAndSiblingsBackwardsIterator();
				haveConsumedStartNode = true;
			}
			else
			{
				sectionIterator = sectionNode.childBackwardsIterator();
			}

			while (sectionIterator.hasNext())
			{
				GCodeEventNode node = sectionIterator.next();

				if (node instanceof NozzleValvePositionNode && stopAtNozzlePositionEvent)
				{
					keepLooking = false;
					break;
				}
				else if (node instanceof INozzlePositionProvider provider
						&& provider.getNozzlePosition().isBSet() && stopAtNozzlePositionEvent)
				{
					keepLooking = false;
					break;
				}
				else if (node instanceof IMovementProvider)
				{
					if ((!(sectionNode instanceof OuterPerimeterSectionNode) && !(sectionNode instanceof InnerPerimeterSectionNode))
							|| (sectionNode instanceof OuterPerimeterSectionNode && includeExternalPerimeters)
							|| (sectionNode instanceof InnerPerimeterSectionNode && includeInternalPerimeters))
					{
						movementNodes.add(node);
						if (node instanceof ExtrusionNode extrusionNode)
						{
							availableExtrusion += extrusionNode.getExtrusion().getE();
						}
					}
				}
			}
		}

		List<GCodeEventNode> travelNodesToDelete = new ArrayList<>();
		for (GCodeEventNode node : movementNodes)
		{
			if (node instanceof TravelNode)
			{
				travelNodesToDelete.add(node);
			}
			else
			{
				break;
			}
		}
		movementNodes.removeAll(travelNodesToDelete);

		return new InScopeEvents(movementNodes, availableExtrusion);
	}

	/** The three-branch close decision tree (§6 of {@code GCODE_POSTPROCESSING.md}). */
	Optional<CloseResult> insertProgressiveNozzleClose(
			GCodeEventNode startingNode, List<SectionNode> sectionsToConsider, NozzleProxy nozzleInUse)
			throws NodeProcessingException, NotEnoughAvailableExtrusionException
	{
		nozzleInUse.setCurrentPosition(1.0);
		Optional<CloseResult> closeResult = Optional.empty();

		if (startingNode.getParent().isEmpty() || !(startingNode.getParent().get() instanceof SectionNode))
		{
			throw new NodeProcessingException("Close requested for a node with no section parent", startingNode);
		}

		SectionNode sectionContainingNodeToAppendClosesTo = (SectionNode) startingNode.getParent().get();
		float ejectionVolume = nozzleInUse.getNozzleSettings().ejectionVolumeMm3();

		if (!(sectionContainingNodeToAppendClosesTo instanceof OuterPerimeterSectionNode)
				&& !(sectionContainingNodeToAppendClosesTo instanceof InnerPerimeterSectionNode))
		{
			boolean processedOK = false;

			InScopeEvents unprioritisedNoPerimetersForOverwrite =
					extractAvailableMovements(startingNode, sectionsToConsider, false, false, true, true);

			if (unprioritisedNoPerimetersForOverwrite.getAvailableExtrusion() >= ejectionVolume)
			{
				processedOK = true;
				closeResult = overwriteClose(unprioritisedNoPerimetersForOverwrite, nozzleInUse, false);
			}

			if (!processedOK)
			{
				InScopeEvents unprioritisedNoOuterPerimeterForCopy =
						extractAvailableMovements(startingNode, sectionsToConsider, true, false, true, false);
				Optional<SearchSegment> finalSegment = NozzleTreeSearch.findPriorMovementPoints(startingNode);
				Optional<IntersectionResult> result = Optional.empty();

				if (finalSegment.isPresent())
				{
					result = closeUtilities.findClosestMovementNode(
							finalSegment.get(), unprioritisedNoOuterPerimeterForCopy.getInScopeEvents(), false);
				}

				if (result.isPresent())
				{
					try
					{
						closeResult = copyClose(unprioritisedNoOuterPerimeterForCopy, startingNode,
								Optional.of(result.get().getClosestNode()), nozzleInUse, false);
						processedOK = true;
					}
					catch (NotEnoughAvailableExtrusionException ex)
					{
						// Fallthrough to the next strategy — matches legacy.
					}
				}
			}

			if (!processedOK)
			{
				InScopeEvents unprioritisedAllForOverwrite =
						extractAvailableMovements(startingNode, sectionsToConsider, true, true, true, false);
				if (unprioritisedAllForOverwrite.getAvailableExtrusion() >= ejectionVolume)
				{
					processedOK = true;
					closeResult = overwriteClose(unprioritisedAllForOverwrite, nozzleInUse, false);
				}
			}

			if (!processedOK)
			{
				InScopeEvents unprioritisedAllFromLastClose =
						extractAvailableMovements(startingNode, sectionsToConsider, true, true, true, false);
				closeResult = partialOpenAndCloseAtEndOfExtrusion(unprioritisedAllFromLastClose, nozzleInUse);
			}
		}
		else if (sectionContainingNodeToAppendClosesTo instanceof InnerPerimeterSectionNode)
		{
			try
			{
				InScopeEvents unprioritisedNoOuterPerimeterAllOfInner =
						extractAvailableMovements(startingNode, sectionsToConsider, true, false, true, false);

				if (unprioritisedNoOuterPerimeterAllOfInner.getAvailableExtrusion() >= ejectionVolume)
				{
					closeResult = overwriteClose(unprioritisedNoOuterPerimeterAllOfInner, nozzleInUse, false);
				}
				else
				{
					InScopeEvents unprioritisedAllFromLastClose =
							extractAvailableMovements(startingNode, sectionsToConsider, true, true, true, false);

					if (unprioritisedAllFromLastClose.getAvailableExtrusion() >= ejectionVolume)
					{
						closeResult = overwriteClose(unprioritisedAllFromLastClose, nozzleInUse, false);
					}
					else
					{
						closeResult = partialOpenAndCloseAtEndOfExtrusion(unprioritisedAllFromLastClose, nozzleInUse);
					}
				}
			}
			catch (NotEnoughAvailableExtrusionException ex)
			{
				// Matches legacy: swallowed, close is left empty.
			}
		}
		else
		{
			boolean processedOK = false;

			InScopeEvents unprioritisedNoOuterPerimeterForCopy =
					extractAvailableMovements(startingNode, sectionsToConsider, true, false, true, false);

			Optional<SearchSegment> finalSegment = NozzleTreeSearch.findPriorMovementPoints(startingNode);
			Optional<IntersectionResult> result = Optional.empty();

			if (finalSegment.isPresent())
			{
				result = closeUtilities.findClosestMovementNode(
						finalSegment.get(), unprioritisedNoOuterPerimeterForCopy.getInScopeEvents(), true);
			}

			if (result.isPresent())
			{
				try
				{
					closeResult = copyClose(unprioritisedNoOuterPerimeterForCopy, startingNode,
							Optional.of(result.get().getClosestNode()), nozzleInUse, false);
					processedOK = true;
				}
				catch (NotEnoughAvailableExtrusionException ex)
				{
					// Fallthrough — matches legacy.
				}
			}

			if (!processedOK)
			{
				try
				{
					InScopeEvents unprioritisedForCopy =
							extractAvailableMovements(startingNode, sectionsToConsider, true, true, true, false);
					closeResult = copyClose(unprioritisedForCopy, startingNode, Optional.empty(), nozzleInUse, false);
					processedOK = true;
				}
				catch (NotEnoughAvailableExtrusionException ex)
				{
					// Fallthrough — matches legacy.
				}
			}

			if (!processedOK)
			{
				InScopeEvents unprioritisedAllForOverwrite =
						extractAvailableMovements(startingNode, sectionsToConsider, true, true, true, false);
				if (unprioritisedAllForOverwrite.getAvailableExtrusion() >= ejectionVolume)
				{
					processedOK = true;
					closeResult = overwriteClose(unprioritisedAllForOverwrite, nozzleInUse, false);
				}
			}

			if (!processedOK)
			{
				InScopeEvents unprioritisedAllFromLastClose =
						extractAvailableMovements(startingNode, sectionsToConsider, true, true, true, false);
				closeResult = partialOpenAndCloseAtEndOfExtrusion(unprioritisedAllFromLastClose, nozzleInUse);
			}
		}

		return closeResult;
	}

	private boolean replaceOpenNozzleWithPartialOpen(InScopeEvents inScopeEvents, double partialOpenValue, double idealPartialOpenValue)
	{
		DecimalFormat df = new DecimalFormat("#.###");

		for (GCodeEventNode eventNode : inScopeEvents.getInScopeEvents())
		{
			if (eventNode instanceof NozzleValvePositionNode nozzlePosition)
			{
				nozzlePosition.setCommentText("Partial open B" + df.format(idealPartialOpenValue));
				nozzlePosition.getNozzlePosition().setB(partialOpenValue);
				nozzlePosition.getNozzlePosition().setPartialOpen(true);
				return true;
			}
		}

		NozzleValvePositionNode nozzlePosition = new NozzleValvePositionNode();
		nozzlePosition.setCommentText("Partial open B" + df.format(idealPartialOpenValue));
		nozzlePosition.getNozzlePosition().setB(partialOpenValue);
		nozzlePosition.getNozzlePosition().setPartialOpen(true);

		int nodeToInsertBeforeIndex = inScopeEvents.getInScopeEvents().size() - 1;
		for (int i = inScopeEvents.getInScopeEvents().size() - 1; i >= 0; i--)
		{
			if (inScopeEvents.getInScopeEvents().get(i) instanceof ExtrusionNode)
			{
				nodeToInsertBeforeIndex = i;
				break;
			}
		}
		inScopeEvents.getInScopeEvents().get(nodeToInsertBeforeIndex).addSiblingBefore(nozzlePosition);

		return false;
	}

	/**
	 * Last-resort close: not enough volume to fully close, so the valve only opens partially.
	 * <b>Ledger B-01, fixed:</b> legacy calls {@code .get()} unconditionally on the (possibly
	 * empty) result of its internal {@code overwriteClose} call — an NPE risk if that call
	 * throws and is swallowed. Fixed by propagating the failure instead of assuming success.
	 */
	private Optional<CloseResult> partialOpenAndCloseAtEndOfExtrusion(InScopeEvents inScopeEvents, NozzleProxy nozzleInUse)
	{
		float ejectionVolume = nozzleInUse.getNozzleSettings().ejectionVolumeMm3();

		if (inScopeEvents.getAvailableExtrusion() >= ejectionVolume)
		{
			// We shouldn't have been asked to partial open — there is enough material available.
			return Optional.empty();
		}

		double idealBValue = Math.min(1, inScopeEvents.getAvailableExtrusion() / ejectionVolume);
		double bValue = Math.max(idealBValue, nozzleInUse.getNozzleSettings().partialBMinimum());

		double nozzleStartPosition = bValue;
		double nozzleCloseOverVolume = inScopeEvents.getAvailableExtrusion();

		Optional<CloseResult> overwriteResult;
		try
		{
			nozzleInUse.setCurrentPosition(nozzleStartPosition);
			overwriteResult = overwriteClose(inScopeEvents, nozzleInUse, true);
			replaceOpenNozzleWithPartialOpen(inScopeEvents, bValue, idealBValue);
		}
		catch (NotEnoughAvailableExtrusionException ex)
		{
			LOGGER.error("Not got enough available extrusion for partial open - shouldn't see this", ex);
			return Optional.empty();
		}

		// B-01 fix: don't blindly .get() — overwriteClose above always succeeds when it returns
		// normally (it only ever returns Optional.empty() via the else-branch this call path
		// never takes), but propagate defensively rather than assuming that invariant forever.
		if (overwriteResult.isEmpty())
		{
			LOGGER.error("overwriteClose returned no result during partial open - cannot proceed");
			return Optional.empty();
		}

		return Optional.of(new CloseResult(nozzleStartPosition, nozzleCloseOverVolume, overwriteResult.get().getNodeContainingFinalClose()));
	}

	/**
	 * Close along the existing extrusion, mutating nodes in place (splitting one extrusion node
	 * into two when the target volume falls mid-node). B ramps down from
	 * {@code nozzleStartingPosition} to {@code 0} in printed order.
	 */
	Optional<CloseResult> overwriteClose(InScopeEvents inScopeEvents, NozzleProxy nozzleInUse, boolean useAvailableExtrusion)
			throws NotEnoughAvailableExtrusionException
	{
		float ejectionVolume = nozzleInUse.getNozzleSettings().ejectionVolumeMm3();
		double volumeToCloseOver = useAvailableExtrusion ? inScopeEvents.getAvailableExtrusion() : ejectionVolume;
		double nozzleStartingPosition = nozzleInUse.getCurrentPosition();

		ExtrusionNode finalCloseNode = null;
		boolean closeStarted = false;

		if (!(useAvailableExtrusion || inScopeEvents.getAvailableExtrusion() >= ejectionVolume))
		{
			throw new NotEnoughAvailableExtrusionException("When closing towards end of extrusion");
		}

		double runningTotalOfExtrusion = 0;

		for (int i = 0; i < inScopeEvents.getInScopeEvents().size(); i++)
		{
			if (!(inScopeEvents.getInScopeEvents().get(i) instanceof ExtrusionNode extrusionNodeBeingExamined))
			{
				continue;
			}

			int comparisonResult = org.rbxslicer.postprocessor.geometry.Geometry2D.compareDouble(
					runningTotalOfExtrusion + extrusionNodeBeingExamined.getExtrusion().getE(), volumeToCloseOver, 0.00001);

			if (comparisonResult == org.rbxslicer.postprocessor.geometry.Geometry2D.LESS_THAN)
			{
				double bValue = (runningTotalOfExtrusion / volumeToCloseOver) * nozzleStartingPosition;
				extrusionNodeBeingExamined.getNozzlePosition().setB(bValue);
				runningTotalOfExtrusion += extrusionNodeBeingExamined.getExtrusion().getE();
				extrusionNodeBeingExamined.getExtrusion().eNotInUse();
				extrusionNodeBeingExamined.getExtrusion().dNotInUse();
				extrusionNodeBeingExamined.appendCommentText(" PROC LESS");
				if (finalCloseNode == null)
				{
					finalCloseNode = extrusionNodeBeingExamined;
				}
				closeStarted = true;
			}
			else if (comparisonResult == org.rbxslicer.postprocessor.geometry.Geometry2D.EQUAL)
			{
				double bValue = (runningTotalOfExtrusion / volumeToCloseOver) * nozzleStartingPosition;
				extrusionNodeBeingExamined.getNozzlePosition().setB(bValue);
				runningTotalOfExtrusion += extrusionNodeBeingExamined.getExtrusion().getE();
				extrusionNodeBeingExamined.getExtrusion().eNotInUse();
				extrusionNodeBeingExamined.getExtrusion().dNotInUse();
				extrusionNodeBeingExamined.appendCommentText(" PROC EQUAL");
				if (finalCloseNode == null)
				{
					finalCloseNode = extrusionNodeBeingExamined;
				}
				break;
			}
			else
			{
				IMovementProvider priorMovement;
				if (i == inScopeEvents.getInScopeEvents().size() - 1
						|| !(inScopeEvents.getInScopeEvents().get(i + 1) instanceof IMovementProvider))
				{
					Optional<IMovementProvider> priorSectionMovement = NozzleTreeSearch.findPriorMovement(extrusionNodeBeingExamined);
					if (priorSectionMovement.isEmpty())
					{
						throw new IllegalStateException(
								"Unable to find prior node when splitting extrusion at node " + extrusionNodeBeingExamined.renderForOutput());
					}
					priorMovement = priorSectionMovement.get();
				}
				else
				{
					priorMovement = (IMovementProvider) inScopeEvents.getInScopeEvents().get(i + 1);
				}

				Vec2 firstPoint = new Vec2(priorMovement.getMovement().getX(), priorMovement.getMovement().getY());
				Vec2 secondPoint = new Vec2(extrusionNodeBeingExamined.getMovement().getX(), extrusionNodeBeingExamined.getMovement().getY());

				double extrusionInFirstSection = runningTotalOfExtrusion + extrusionNodeBeingExamined.getExtrusion().getE() - volumeToCloseOver;
				double extrusionInSecondSection = extrusionNodeBeingExamined.getExtrusion().getE() - extrusionInFirstSection;
				double proportionOfDistanceInSecondSection = extrusionInFirstSection / extrusionNodeBeingExamined.getExtrusion().getE();

				Vec2 actualVector = secondPoint.minus(firstPoint);
				Vec2 firstSegment = firstPoint.plus(actualVector.scale(proportionOfDistanceInSecondSection));

				ExtrusionNode newExtrusionNode = new ExtrusionNode();
				newExtrusionNode.setCommentText("Remainder pre close towards end");
				newExtrusionNode.getExtrusion().setE((float) extrusionInFirstSection);
				newExtrusionNode.getMovement().setX(firstSegment.getX());
				newExtrusionNode.getMovement().setY(firstSegment.getY());
				newExtrusionNode.getFeedrate().setFeedRate_mmPerMin(extrusionNodeBeingExamined.getFeedrate().getFeedRate_mmPerMin());
				newExtrusionNode.appendCommentText(" MORE REM");

				extrusionNodeBeingExamined.addSiblingBefore(newExtrusionNode);

				extrusionNodeBeingExamined.getExtrusion().setE((float) extrusionInSecondSection);
				extrusionNodeBeingExamined.appendCommentText("Start of overwrite close towards end");
				double bValue;
				if (closeStarted)
				{
					bValue = (runningTotalOfExtrusion / volumeToCloseOver) * nozzleStartingPosition;
					extrusionNodeBeingExamined.getNozzlePosition().setB(bValue);
				}
				else
				{
					extrusionNodeBeingExamined.getNozzlePosition().setB(0);
				}
				extrusionNodeBeingExamined.appendCommentText(" PROC MORE START");

				runningTotalOfExtrusion += extrusionNodeBeingExamined.getExtrusion().getE();
				extrusionNodeBeingExamined.getExtrusion().eNotInUse();
				extrusionNodeBeingExamined.getExtrusion().dNotInUse();
				if (finalCloseNode == null)
				{
					finalCloseNode = extrusionNodeBeingExamined;
				}
				break;
			}
		}

		if (finalCloseNode != null)
		{
			finalCloseNode.setElidedExtrusion(volumeToCloseOver);
		}

		// B-02 fix: report the TRUE starting position/volume, not a hardcoded (1.0,
		// ejectionVolume) — confirmed output-invisible (no caller reads these fields; see class
		// javadoc), so this is a safe, behaviour-preserving correction.
		return Optional.of(new CloseResult(nozzleStartingPosition, volumeToCloseOver, finalCloseNode));
	}

	/**
	 * Close by cloning nodes and appending the clones after the close point, eliding the
	 * originals' extrusion. B ramps down from {@code 1} to {@code 0} directly in printed order.
	 * Direction (forwards/backwards) is chosen by whichever direction actually reaches the
	 * target volume.
	 */
	Optional<CloseResult> copyClose(
			InScopeEvents extractedMovements,
			GCodeEventNode nodeToAddClosesTo,
			Optional<GCodeEventNode> nodeToStartCopyingFrom,
			NozzleProxy nozzleInUse,
			boolean preferForwards)
			throws NotEnoughAvailableExtrusionException
	{
		String id = idGenerator.get();
		String additionalComment = "";
		float ejectionVolume = nozzleInUse.getNozzleSettings().ejectionVolumeMm3();

		double volumeToCloseOver = ejectionVolume;
		double runningTotalOfExtrusion = 0;
		double currentNozzlePosition = nozzleInUse.getCurrentPosition();
		double closePermm3Volume = currentNozzlePosition / volumeToCloseOver;
		double requiredVolumeToCloseOver = currentNozzlePosition / closePermm3Volume;

		int nodeToStartCopyingFromIndex = 0;
		double availableExtrusion = 0;

		Extrusion previousNodeExtrusion = new Extrusion();
		boolean goingBackwards = true;

		TravelNode travelToStart = null;
		GCodeEventNode nodeToAddToPlaceholder = nodeToAddClosesTo;

		if (nodeToStartCopyingFrom.isPresent())
		{
			for (int i = 0; i < extractedMovements.getInScopeEvents().size(); i++)
			{
				if (extractedMovements.getInScopeEvents().get(i) == nodeToStartCopyingFrom.get())
				{
					nodeToStartCopyingFromIndex = i;
					break;
				}
			}

			NozzleTreeSearch.AvailableExtrusion availableExtrusionBackward =
					NozzleTreeSearch.findAvailableExtrusion(extractedMovements, nodeToStartCopyingFromIndex, false);
			double availableExtrusionBackwardsToStartOfExtrusion = availableExtrusionBackward.availableExtrusion();

			NozzleTreeSearch.AvailableExtrusion availableExtrusionForward =
					NozzleTreeSearch.findAvailableExtrusion(extractedMovements, nodeToStartCopyingFromIndex, true);
			double availableExtrusionForwardsToEndOfExtrusion = availableExtrusionForward.availableExtrusion();

			if (availableExtrusionBackwardsToStartOfExtrusion >= volumeToCloseOver)
			{
				additionalComment = "backwards to start";
				availableExtrusion = availableExtrusionBackwardsToStartOfExtrusion;
			}
			else if (availableExtrusionForwardsToEndOfExtrusion >= volumeToCloseOver)
			{
				additionalComment = "forwards to end";
				availableExtrusion = availableExtrusionForwardsToEndOfExtrusion;
				goingBackwards = false;
			}
			else
			{
				throw new NotEnoughAvailableExtrusionException("Not enough extrusion forward or back");
			}
		}
		else
		{
			GCodeEventNode startToLookBackFrom = nodeToAddClosesTo;
			if (nodeToAddClosesTo instanceof RetractNode retractNode)
			{
				startToLookBackFrom = retractNode.getPriorExtrusionNode();
			}

			int indexOfNodeToLookBackFrom = 0;
			for (int i = 0; i < extractedMovements.getInScopeEvents().size(); i++)
			{
				if (extractedMovements.getInScopeEvents().get(i) == startToLookBackFrom)
				{
					indexOfNodeToLookBackFrom = i;
					break;
				}
			}

			NozzleTreeSearch.AvailableExtrusion availableExtrusionTowardsStart =
					NozzleTreeSearch.findAvailableExtrusion(extractedMovements, indexOfNodeToLookBackFrom, false);

			if (availableExtrusionTowardsStart.availableExtrusion() >= volumeToCloseOver)
			{
				for (int i = indexOfNodeToLookBackFrom; i < extractedMovements.getInScopeEvents().size(); i++)
				{
					if (extractedMovements.getInScopeEvents().get(i) == availableExtrusionTowardsStart.lastNodeExamined())
					{
						nodeToStartCopyingFromIndex = i;
						break;
					}
				}
				goingBackwards = false;
				availableExtrusion = availableExtrusionTowardsStart.availableExtrusion();
			}
			else
			{
				throw new NotEnoughAvailableExtrusionException("Not enough extrusion when considering extrusion from start");
			}
		}

		if (!goingBackwards && nodeToStartCopyingFromIndex == extractedMovements.getInScopeEvents().size() - 1)
		{
			nodeToStartCopyingFromIndex--;
		}

		if (extractedMovements.getInScopeEvents().get(nodeToStartCopyingFromIndex) instanceof IMovementProvider)
		{
			if (extractedMovements.getInScopeEvents().get(nodeToStartCopyingFromIndex) instanceof IExtrusionProvider extrusionProvider)
			{
				Extrusion extrusionInFirstPart = extrusionProvider.getExtrusion();

				if (goingBackwards)
				{
					previousNodeExtrusion = extrusionInFirstPart.copy();
					extrusionInFirstPart.eNotInUse();
					extrusionInFirstPart.dNotInUse();
				}
			}

			Movement firstMovement;
			if (!goingBackwards)
			{
				firstMovement = ((IMovementProvider) extractedMovements.getInScopeEvents().get(nodeToStartCopyingFromIndex + 1)).getMovement();
			}
			else
			{
				firstMovement = ((IMovementProvider) extractedMovements.getInScopeEvents().get(nodeToStartCopyingFromIndex)).getMovement();
			}

			travelToStart = new TravelNode();
			travelToStart.getMovement().setX(firstMovement.getX());
			travelToStart.getMovement().setY(firstMovement.getY());
			travelToStart.appendCommentText("Travel to start of close");
			travelToStart.getFeedrate().setFeedRate_mmPerMin(12000);

			if (goingBackwards && nodeToStartCopyingFromIndex < extractedMovements.getInScopeEvents().size() - 1)
			{
				nodeToStartCopyingFromIndex++;
			}
		}

		ExtrusionNode finalCloseNode = null;

		if (availableExtrusion >= ejectionVolume)
		{
			int directionIterator = goingBackwards ? 1 : -1;

			outer:
			for (int i = nodeToStartCopyingFromIndex; i >= 0 && i < extractedMovements.getInScopeEvents().size(); i += directionIterator)
			{
				ExtrusionNode convertedTravelNode = null;

				if (extractedMovements.getInScopeEvents().get(i) instanceof TravelNode travelNode)
				{
					if (goingBackwards)
					{
						convertedTravelNode = new ExtrusionNode();
						convertedTravelNode.getMovement().setX(travelNode.getMovement().getX());
						convertedTravelNode.getMovement().setY(travelNode.getMovement().getY());
						convertedTravelNode.getFeedrate().setFeedRate_mmPerMin(travelNode.getFeedrate().getFeedRate_mmPerMin());
						convertedTravelNode.getExtrusion().setE(0);
					}
					else
					{
						TravelNode copy = travelNode.copy();
						nodeToAddToPlaceholder.addSiblingAfter(copy);
						nodeToAddToPlaceholder = copy;
					}
				}

				if (extractedMovements.getInScopeEvents().get(i) instanceof ExtrusionNode || convertedTravelNode != null)
				{
					ExtrusionNode extrusionNodeBeingExamined = convertedTravelNode != null
							? convertedTravelNode
							: (ExtrusionNode) extractedMovements.getInScopeEvents().get(i);

					ExtrusionNode copy = extrusionNodeBeingExamined.copy();
					nodeToAddToPlaceholder.addSiblingAfter(copy);
					nodeToAddToPlaceholder = copy;

					if (goingBackwards)
					{
						copy.getExtrusion().setE(previousNodeExtrusion.getE());
						previousNodeExtrusion = extrusionNodeBeingExamined.getExtrusion().copy();
					}

					int comparisonResult = org.rbxslicer.postprocessor.geometry.Geometry2D.compareDouble(
							runningTotalOfExtrusion + copy.getExtrusion().getE(), requiredVolumeToCloseOver, 0.00001);

					if (comparisonResult == org.rbxslicer.postprocessor.geometry.Geometry2D.LESS_THAN)
					{
						runningTotalOfExtrusion += copy.getExtrusion().getE();
						double bValue = 1 - (runningTotalOfExtrusion / volumeToCloseOver);
						copy.getNozzlePosition().setB(bValue);
						copy.getExtrusion().eNotInUse();
						copy.getExtrusion().dNotInUse();
						copy.appendCommentText("copied node <" + id);
						finalCloseNode = copy;
						extrusionNodeBeingExamined.getExtrusion().eNotInUse();
						extrusionNodeBeingExamined.getExtrusion().dNotInUse();
						extrusionNodeBeingExamined.appendCommentText("Elided-" + id);
					}
					else if (comparisonResult == org.rbxslicer.postprocessor.geometry.Geometry2D.EQUAL)
					{
						runningTotalOfExtrusion += copy.getExtrusion().getE();
						copy.getNozzlePosition().setB(0);
						copy.getExtrusion().eNotInUse();
						copy.getExtrusion().dNotInUse();
						copy.appendCommentText("copied node =" + id);
						finalCloseNode = copy;
						extrusionNodeBeingExamined.getExtrusion().eNotInUse();
						extrusionNodeBeingExamined.getExtrusion().dNotInUse();
						extrusionNodeBeingExamined.appendCommentText("Elided-" + id);
						break outer;
					}
					else
					{
						IMovementProvider priorMovement;
						if (goingBackwards)
						{
							if (i == 0)
							{
								Optional<SectionNode> parentSection = NozzleTreeSearch.lookForParentSectionNode(extrusionNodeBeingExamined);
								Optional<IMovementProvider> movement = Optional.empty();
								if (parentSection.isPresent())
								{
									movement = NozzleTreeSearch.findNextMovement(parentSection.get().getParent().get(), extrusionNodeBeingExamined);
								}
								if (movement.isEmpty())
								{
									throw new IllegalStateException("Nowhere to go while copy-closing backwards from the start of the tree");
								}
								priorMovement = movement.get();
							}
							else
							{
								priorMovement = (IMovementProvider) extractedMovements.getInScopeEvents().get(i - 1);
							}
						}
						else
						{
							if (i == extractedMovements.getInScopeEvents().size() - 1
									|| !(extractedMovements.getInScopeEvents().get(i + 1) instanceof IMovementProvider))
							{
								Optional<IMovementProvider> movement =
										NozzleTreeSearch.findPriorMovement(extractedMovements.getInScopeEvents().get(i));
								if (movement.isEmpty())
								{
									throw new IllegalStateException("Nowhere to go while copy-closing forwards past the end of the tree");
								}
								priorMovement = movement.get();
							}
							else
							{
								priorMovement = (IMovementProvider) extractedMovements.getInScopeEvents().get(i + 1);
							}
						}

						Vec2 firstPoint = new Vec2(priorMovement.getMovement().getX(), priorMovement.getMovement().getY());
						Vec2 secondPoint = new Vec2(extrusionNodeBeingExamined.getMovement().getX(), extrusionNodeBeingExamined.getMovement().getY());

						double extrusionInFirstSection = requiredVolumeToCloseOver - runningTotalOfExtrusion;
						double extrusionInSecondSection = copy.getExtrusion().getE() - extrusionInFirstSection;
						double proportionOfDistanceInFirstSection = extrusionInFirstSection / copy.getExtrusion().getE();

						Vec2 actualVector = secondPoint.minus(firstPoint);
						Vec2 firstSegment = firstPoint.plus(actualVector.scale(proportionOfDistanceInFirstSection));

						copy.getMovement().setX(firstSegment.getX());
						copy.getMovement().setY(firstSegment.getY());
						runningTotalOfExtrusion += copy.getExtrusion().getE();
						copy.getExtrusion().setE(0);
						copy.getExtrusion().setD(0);
						copy.getNozzlePosition().bNotInUse();
						copy.appendCommentText("End of copy close segment - " + additionalComment + " " + id);
						copy.getNozzlePosition().setB(0);
						copy.getExtrusion().eNotInUse();
						copy.getExtrusion().dNotInUse();
						finalCloseNode = copy;

						if (goingBackwards)
						{
							ExtrusionNode remainderSection = new ExtrusionNode();
							remainderSection.getExtrusion().setE(extrusionInSecondSection);
							remainderSection.getMovement().setX(firstSegment.getX());
							remainderSection.getMovement().setY(firstSegment.getY());
							remainderSection.getFeedrate().setFeedRate_mmPerMin(extrusionNodeBeingExamined.getFeedrate().getFeedRate_mmPerMin());
							extrusionNodeBeingExamined.addSiblingAfter(remainderSection);
						}
						else
						{
							TravelNode newTravel = new TravelNode();
							newTravel.getMovement().setX(firstSegment.getX());
							newTravel.getMovement().setY(firstSegment.getY());
							newTravel.getFeedrate().setFeedRate_mmPerMin(extrusionNodeBeingExamined.getFeedrate().getFeedRate_mmPerMin());
							extrusionNodeBeingExamined.addSiblingBefore(newTravel);
							extrusionNodeBeingExamined.getExtrusion().setE(extrusionInSecondSection);
						}

						break outer;
					}
				}
			}

			if (travelToStart != null)
			{
				nodeToAddClosesTo.addSiblingAfter(travelToStart);
			}
		}
		else
		{
			throw new NotEnoughAvailableExtrusionException("Not enough extrusion when attempting to copy close");
		}

		if (finalCloseNode != null)
		{
			finalCloseNode.setElidedExtrusion(volumeToCloseOver);
		}
		else
		{
			LOGGER.error("No final node from copy close");
		}

		return Optional.of(new CloseResult(1.0, volumeToCloseOver, finalCloseNode));
	}

	/** Per-layer entry point: closes every retract's nozzle, then deletes the retract unconditionally. */
	public void insertCloseNodes(LayerNode layerNode, LayerPostProcessResult lastLayerParseResult, List<NozzleProxy> nozzleProxies)
	{
		if (!featureSet.isEnabled(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES))
		{
			return;
		}

		Iterator<GCodeEventNode> layerChildIterator = layerNode.childIterator();

		ToolSelectNode lastToolSelectNode = lastLayerParseResult != null ? lastLayerParseResult.getLastToolSelectInForce() : null;

		List<RetractHolder> retractNodes = new ArrayList<>();

		while (layerChildIterator.hasNext())
		{
			GCodeEventNode layerChild = layerChildIterator.next();

			if (layerChild instanceof RetractNode retractNode)
			{
				if (lastToolSelectNode != null)
				{
					NozzleProxy nozzleInUse = nozzleProxies.get(lastToolSelectNode.getToolNumber());
					retractNodes.add(new RetractHolder(retractNode, nozzleInUse));
				}
				else
				{
					LOGGER.warn("Removed retract on layer {} with no prior tool selected", layerNode.getLayerNumber());
					retractNodes.add(new RetractHolder(retractNode, null));
				}
			}
			else if (layerChild instanceof ToolSelectNode toolSelectNode)
			{
				NozzleProxy nozzleInUse = nozzleProxies.get(toolSelectNode.getToolNumber());
				Iterator<GCodeEventNode> toolSelectChildren = toolSelectNode.treeSpanningIterator(null);
				while (toolSelectChildren.hasNext())
				{
					GCodeEventNode toolSelectChild = toolSelectChildren.next();
					if (toolSelectChild instanceof RetractNode retractNode)
					{
						retractNodes.add(new RetractHolder(retractNode, nozzleInUse));
					}
				}
			}
		}

		for (RetractHolder retractHolder : retractNodes)
		{
			if (retractHolder.getNozzle() != null)
			{
				boolean success = processRetractNode(retractHolder.getNode(), retractHolder.getNozzle(), layerNode, lastLayerParseResult);
				if (!success)
				{
					LOGGER.warn("Close failed - removing retract anyway on layer {}", layerNode.getLayerNumber());
				}
			}
			retractHolder.getNode().removeFromParent();
		}
	}

	private boolean processRetractNode(
			RetractNode retractNode, NozzleProxy nozzleInUse, LayerNode thisLayer, LayerPostProcessResult lastLayerParseResult)
	{
		Optional<CloseResult> closeResult = Optional.empty();
		boolean processedClose = false;
		boolean succeeded = false;

		try
		{
			if (retractNode.getPriorExtrusionNode() != null)
			{
				closeResult = insertProgressiveNozzleClose(retractNode, retractNode.getSectionsToConsider(), nozzleInUse);
				processedClose = true;
			}
			else
			{
				LayerNode lastLayer = lastLayerParseResult.getLayerData();

				if (lastLayer == null)
				{
					LOGGER.warn("Discarding retract from layer {}", thisLayer.getLayerNumber());
				}
				else
				{
					ExtrusionNode extrusionToCloseFrom = null;
					List<SectionNode> sectionsToConsider = new ArrayList<>();
					GCodeEventNode lastNodeOnLastLayer = lastLayer.getAbsolutelyTheLastEvent();
					IIteratorWithOrigin<GCodeEventNode> layerBackwardsIterator = lastNodeOnLastLayer.treeSpanningBackwardsAndMeIterator();
					SectionNode lastSectionNode = null;
					boolean foundExtrusionBeforeNozzleClose = false;

					while (layerBackwardsIterator.hasNext())
					{
						GCodeEventNode node = layerBackwardsIterator.next();
						if (node instanceof ExtrusionNode exNode)
						{
							if (exNode.getNozzlePosition().isBSet())
							{
								break;
							}
							else
							{
								foundExtrusionBeforeNozzleClose = true;
								if (extrusionToCloseFrom == null)
								{
									extrusionToCloseFrom = exNode;
								}
								Optional<SectionNode> parentSection = NozzleTreeSearch.lookForParentSectionNode(node);
								if (parentSection.isPresent() && lastSectionNode != parentSection.get())
								{
									sectionsToConsider.add(0, parentSection.get());
									lastSectionNode = parentSection.get();
								}
							}
						}
					}

					if (foundExtrusionBeforeNozzleClose)
					{
						processedClose = true;
						if (!sectionsToConsider.isEmpty())
						{
							closeResult = insertProgressiveNozzleClose(extrusionToCloseFrom, sectionsToConsider, nozzleInUse);
						}
						else if (extrusionToCloseFrom != null)
						{
							sectionsToConsider.add((SectionNode) extrusionToCloseFrom.getParent().get());
							closeResult = insertProgressiveNozzleClose(extrusionToCloseFrom, sectionsToConsider, nozzleInUse);
						}
					}
				}
			}

			if (processedClose)
			{
				if (closeResult.isPresent())
				{
					succeeded = true;
				}
				else
				{
					throw new NodeProcessingException("Failed to close after retract",
							(org.rbxslicer.postprocessor.node.provider.IRenderable) retractNode);
				}
			}
			else
			{
				succeeded = true;
			}
		}
		catch (NodeProcessingException | NotEnoughAvailableExtrusionException ex)
		{
			throw new RuntimeException(
					"Failed to process retract on layer " + thisLayer.getLayerNumber() + " this will affect open and close", ex);
		}

		return succeeded;
	}
}
