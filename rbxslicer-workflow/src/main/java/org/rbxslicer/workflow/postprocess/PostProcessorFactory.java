package org.rbxslicer.workflow.postprocess;

import java.io.Writer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

import org.rbxslicer.postprocessor.IGCodeSink;

import org.rbxslicer.macro.MacroExpander;
import org.rbxslicer.macro.postprocessor.MacroSourceAdapter;
import org.rbxslicer.postprocessor.IMacroSource;
import org.rbxslicer.postprocessor.PostProcessor;
import org.rbxslicer.postprocessor.PostProcessorFeature;
import org.rbxslicer.postprocessor.PostProcessorFeatureSet;
import org.rbxslicer.postprocessor.settings.CameraTriggerInfo;
import org.rbxslicer.postprocessor.settings.PostProcessorSettings;
import org.rbxslicer.postprocessor.settings.PrinterInfo;
import org.rbxslicer.printhead.Nozzle;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.printhead.ValveType;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.printprofile.postprocessor.PostProcessorSettingsAdapter;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.workflow.PrintContext;
import org.rbxslicer.workflow.settings.WholePrintNozzle;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Builds a {@link PostProcessor} — the fourteen-argument constructor call legacy's
 * {@code PostProcessorTask} assembles piecemeal
 * ({@code openautomaker-base/.../postProcessor/PostProcessorTask.java:67-157}), gathered here from
 * a resolved profile and a {@link PrintContext}.
 */
@Singleton
public final class PostProcessorFactory
{
	/** No camera-trigger info supplied — every field disabled/zero. */
	public static final CameraTriggerInfo NO_CAMERA_TRIGGER = new CameraTriggerInfo(false, false, 0, 0);

	/**
	 * Wraps {@code writer} as an {@link IGCodeSink} — {@code rbxslicer-postprocessor}'s own
	 * {@code output.BufferedGCodeWriter} isn't exported (see {@link FileGCodeSink}'s javadoc), so
	 * {@link org.rbxslicer.workflow.SliceWorkflow} reaches the local equivalent through here.
	 */
	public static IGCodeSink sinkFor(Writer writer)
	{
		return new FileGCodeSink(writer);
	}

	private final MacroExpander macroExpander;

	@Inject
	public PostProcessorFactory(MacroExpander macroExpander)
	{
		this.macroExpander = macroExpander;
	}

	/**
	 * @param orderedLeaves {@code project}'s leaf models with resolvable geometry, in the same
	 *        depth-first order used to build the {@code SliceRequest}'s mesh list — see
	 *        {@code org.rbxslicer.workflow.settings.CuraSettingsAssembler#leafModelsInGcodeOrder}.
	 *        A leaf's position in this list is CuraEngine's object index for
	 *        {@link #buildObjectToNozzleNumberMap}.
	 */
	public PostProcessor create(RbxPrintProfile resolvedProfile, PrintContext printContext, IProject project,
			List<IProjectModel> orderedLeaves, String printJobUUID, CameraTriggerInfo cameraTriggerInfo)
	{
		RbxPrintHead head = printContext.head();
		PostProcessorSettings settings = PostProcessorSettingsAdapter.toPostProcessorSettings(
				WholePrintNozzle.route(resolvedProfile, head));
		PostProcessorFeatureSet featureSet = buildFeatureSet(head);
		org.rbxslicer.postprocessor.settings.HeadType headType = mapHeadType(head.getType());
		@SuppressWarnings("null")
		List<String> associatedExtruders = head.getNozzles().stream().map(Nozzle::getAssociatedExtruder).toList();
		PrinterInfo printerInfo = new PrinterInfo(
				printContext.printer().getPrintVolumeWidthMm(), printContext.printer().getPrintVolumeDepthMm(),
				printContext.printer().getPrintVolumeHeightMm(), printContext.eFitted(), printContext.dFitted());
		Map<Integer, Integer> objectToNozzleNumberMap = buildObjectToNozzleNumberMap(orderedLeaves, head,
				WholePrintNozzle.of(resolvedProfile, head));
		IMacroSource macroSource = new MacroSourceAdapter(macroExpander, printContext.printerModelId());

		return new PostProcessor(printJobUUID, project.getProjectName(), resolvedProfile.getName(), featureSet,
				settings, headType, head.getId(), associatedExtruders, printerInfo, objectToNozzleNumberMap,
				cameraTriggerInfo, printContext.safetyFeaturesRequired(), macroSource, JobIdGenerator.asSupplier());
	}

	/**
	 * Maps each leaf model's {@code extruder} assignment (0/1) to its printing nozzle number, keyed
	 * by {@code orderedLeaves}' own index — the direct replacement for legacy's per-model
	 * {@code HeadFile.getNozzleNumberForExtruderNumber} loop
	 * ({@code PostProcessorTask.java:113-125}). Extruder-number-to-letter follows legacy's own
	 * fixed convention ({@code Extruder.getExtruderLetterForNumber}: {@code 0 -> "E"},
	 * {@code 1 -> "D"}).
	 *
	 * <p><b>Object numbering is an inference, not a value CuraEngine reports:</b> the Arcus
	 * protocol never echoes back which object index a mesh landed at — {@code CuraGCodeParser}
	 * assigns object numbers by parsing the gcode's own {@code ;MESH:} markers, which CuraEngine
	 * writes in the same order the {@code Slice} message's object list was received. Since this
	 * module builds that object list in exactly this same order (see
	 * {@code org.rbxslicer.workflow.settings.CuraSettingsAssembler#leafModelsInGcodeOrder}),
	 * positional index is a reliable proxy — confirmed end-to-end only by the real-engine
	 * integration test (see this module's CLAUDE.md).
	 */
	static Map<Integer, Integer> buildObjectToNozzleNumberMap(List<IProjectModel> orderedLeaves, RbxPrintHead head)
	{
		return buildObjectToNozzleNumberMap(orderedLeaves, head, OptionalInt.empty());
	}

	/** As above, but every object prints with {@code wholePrintNozzle} when the print is routed to one (see {@link WholePrintNozzle}). */
	static Map<Integer, Integer> buildObjectToNozzleNumberMap(List<IProjectModel> orderedLeaves, RbxPrintHead head,
			OptionalInt wholePrintNozzle)
	{
		Map<Integer, Integer> map = new LinkedHashMap<>();
		for (int i = 0; i < orderedLeaves.size(); i++)
		{
			int leafNozzle = PrintContext.nozzleIndexForExtruder(head, orderedLeaves.get(i).getExtruder());
			map.put(i, wholePrintNozzle.orElse(leafNozzle));
		}
		return map;
	}

	/**
	 * Only the features the legacy pipeline ever actually enables are turned on here —
	 * {@code rbxslicer-postprocessor}'s own CLAUDE.md confirms the rest have "no enabling code
	 * anywhere" in the ported pipeline, so setting them would be a no-op.
	 * {@link PostProcessorFeature#INSERT_CAMERA_CONTROL_POINTS} is deliberately <em>not</em> enabled:
	 * legacy gated it on the user turning the camera on, and there is no camera support here yet. Left on,
	 * it put an {@code M1 C} pause at every layer change and closed the valve at the end of every layer
	 * (see {@code PORTING_LEDGER.md} W-29). Stylus-head suppression
	 * of nozzle open/close mirrors {@code PostProcessorTask.java:87-107} — gated on
	 * {@link org.rbxslicer.printhead.HeadType#STYLUS_HEAD} itself rather than legacy's literal
	 * {@code "RBX01-SL"}/{@code "RBX01-DL"} id list, since neither id (nor any
	 * {@code STYLUS_HEAD}-typed head at all) exists in {@code rbxslicer-printhead}'s current
	 * bundled default set — gating on the structural type is correct regardless of which id a
	 * stylus head ships under.
	 *
	 * <p>A head with no valves ({@link ValveType#NOT_FITTED}, e.g. {@code RBXDV-S1}/{@code S3}) gets
	 * neither {@code REMOVE_ALL_UNRETRACTS} nor {@code OPEN_AND_CLOSE_NOZZLES}, as in legacy
	 * {@code PostProcessor}: Cura's retracts and unretracts are kept and rewritten to
	 * {@code ±ejectionVolume} rather than replaced by {@code B} open/close ramps there is no valve to
	 * act on.
	 */
	static PostProcessorFeatureSet buildFeatureSet(RbxPrintHead head)
	{
		PostProcessorFeatureSet featureSet = new PostProcessorFeatureSet();
		featureSet.enableFeature(PostProcessorFeature.REMOVE_ALL_UNRETRACTS);

		if (head.getType() != org.rbxslicer.printhead.HeadType.STYLUS_HEAD)
			featureSet.enableFeature(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES);

		if (head.getValves() == ValveType.NOT_FITTED)
		{
			featureSet.disableFeature(PostProcessorFeature.REMOVE_ALL_UNRETRACTS);
			featureSet.disableFeature(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES);
		}

		return featureSet;
	}

	private static org.rbxslicer.postprocessor.settings.HeadType mapHeadType(org.rbxslicer.printhead.HeadType type)
	{
		return switch (type)
		{
			case STYLUS_HEAD -> org.rbxslicer.postprocessor.settings.HeadType.STYLUS_HEAD;
			case SINGLE_MATERIAL_HEAD -> org.rbxslicer.postprocessor.settings.HeadType.SINGLE_MATERIAL_HEAD;
			case DUAL_MATERIAL_HEAD -> org.rbxslicer.postprocessor.settings.HeadType.DUAL_MATERIAL_HEAD;
		};
	}
}
