package org.rbxslicer.workflow.settings;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

import org.rbxslicer.curaengine.arcus.ArcusExtruderSettings;
import org.rbxslicer.curaengine.arcus.ArcusMesh;
import org.rbxslicer.curaengine.arcus.SliceRequest;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.mesh.MeshTransform;
import org.rbxslicer.mesh.TriangleMesh;
import org.rbxslicer.printhead.HeadType;
import org.rbxslicer.printhead.Nozzle;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.printprofile.CuraSettingDefinition;
import org.rbxslicer.printprofile.CuraSettingSchema;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.printprofile.curaengine.CuraConfig;
import org.rbxslicer.printprofile.curaengine.CuraConfigEmitter;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.data.ModelTransformData;
import org.rbxslicer.workflow.PrintContext;

/**
 * Builds a fully-resolved {@link SliceRequest} — every setting CuraEngine's {@code connect} mode
 * could ever look up, since that mode has no settings-default fallback (see
 * {@code rbxslicer-curaengine}'s CLAUDE.md "Arcus protocol client" section).
 *
 * <p><b>Global vs. per-extruder layering is not a duplication choice — it mirrors CuraEngine's
 * own runtime.</b> Confirmed directly against the real source
 * ({@code ArcusCommunicationPrivate.cpp:readExtruderSettingsMessage} — pulled locally post-build,
 * see {@code rbxslicer-curaengine}'s CLAUDE.md): each {@code ExtruderTrain}'s {@code Settings} is
 * constructed with the scene's global {@code Settings} as its <em>parent</em>
 * ({@code slice->scene.extruders.emplace_back(extruder_nr, &slice->scene.settings)}), and
 * {@code Settings::get} walks up that parent chain on a miss. So the global map here carries the
 * complete distilled schema's literal defaults (every key CuraEngine might resolve, from any
 * extruder, with no explicit override) plus the resolved profile's own global settings, machine
 * geometry, and the ABS raft hack plus the highest bridge fan speed among the loaded reels; the per-extruder maps carry only genuine
 * per-extruder overrides (profile deltas, nozzle geometry, material temperatures/flow/part-cooling fan) — nothing
 * here needs to duplicate the schema defaults per extruder.
 *
 * <p>{@code machine_extruder_count} must land in the <em>global</em> map — confirmed by the same
 * source: the engine reads it from {@code scene.settings} (not per-extruder) before it even
 * constructs the extruder list.
 */
public final class CuraSettingsAssembler
{
	private CuraSettingsAssembler()
	{
	}

	/**
	 * @param project supplies the placement tree — every leaf model under {@link IProject#getTopLevelModels()}
	 *        present in {@code meshes} becomes one {@link ArcusMesh}, transformed into bed
	 *        placement by its own (and its ancestors') {@code ModelTransformData} via
	 *        {@link MeshTransform}
	 * @param meshes geometry for {@code project}'s leaf models — see {@code ProjectMeshLoader.loadAll}
	 * @param orderedLeaves {@code project}'s leaf models in the same depth-first, left-to-right
	 *        order {@link #collectMeshes} builds {@link ArcusMesh} entries in — the caller's own
	 *        {@link #leafModelsInGcodeOrder} result, passed in rather than recomputed here since
	 *        every caller (this class's own {@code SliceWorkflow}) already needs it separately for
	 *        {@code PostProcessorFactory}'s object-number inference
	 * @param resolvedProfile the fully resolved (base + delta) profile — see {@code ProfileResolver}
	 * @param printContext hardware inputs — printer, head, per-extruder materials
	 * @param curaVersion informational only — see {@link SliceRequest#curaVersion()}
	 */
	public static SliceRequest assemble(IProject project, Map<IProjectModel, TriangleMesh> meshes,
			List<IProjectModel> orderedLeaves, RbxPrintProfile resolvedProfile, PrintContext printContext,
			String curaVersion)
	{
		int nozzleCount = printContext.head().getNozzles().size();
		OptionalInt wholePrintNozzle = WholePrintNozzle.of(resolvedProfile, printContext.head());
		CuraConfig config = CuraConfigEmitter.emit(WholePrintNozzle.route(resolvedProfile, printContext.head()));

		Map<String, Object> global = new LinkedHashMap<>();
		putSchemaDefaults(global);
		global.putAll(printContext.printer().getCuraSettings());
		global.putAll(config.global());
		DerivedProfileSettings.apply(global, resolvedProfile.getSettings());
		global.putAll(MachineSettings.global(printContext.printer(), nozzleCount));
		RbxMaterial[] materials = printContext.materialsByExtruder().toArray(new RbxMaterial[0]);
		MaterialSettingsOverlay.applyBridgeFanSpeed(global, config.global(), materials);
		MaterialSettingsOverlay.applyAbsRaftHack(global, resolvedProfile.getId(), materials);
		followMeshExtruderOnDualMaterialHead(global, printContext.head());
		forceSingleExtruderIfUnambiguous(global, orderedLeaves, printContext.head(), wholePrintNozzle);

		List<ArcusExtruderSettings> extruders = new ArrayList<>(nozzleCount);
		for (int i = 0; i < nozzleCount; i++)
		{
			Map<String, Object> perExtruder = new LinkedHashMap<>();
			Map<String, Object> profileExtruder = i < config.perExtruder().size() ? config.perExtruder().get(i) : Map.of();
			perExtruder.putAll(profileExtruder);
			Nozzle nozzle = printContext.head().getNozzles().get(i);
			perExtruder.putAll(MachineSettings.perExtruder(nozzle));
			// the reel feeding this nozzle's extruder — materialsByExtruder is indexed by extruder (0 = E,
			// 1 = D), not by nozzle, and a nozzle's position in the head says nothing about which it is
			int extruderIndex = "D".equalsIgnoreCase(nozzle.getAssociatedExtruder()) ? 1 : 0;
			printContext.material(extruderIndex).ifPresent(material ->
			{
				perExtruder.putAll(MaterialSettingsOverlay.perExtruder(material));
				MaterialSettingsOverlay.applyCooling(perExtruder, config.global(), profileExtruder, material);
				MaterialSettingsOverlay.applyMaterialScalars(global, perExtruder, material);
			});
			extruders.add(new ArcusExtruderSettings(i, formatAll(perExtruder)));
		}

		List<ArcusMesh> arcusMeshes = collectMeshes(project, meshes, printContext.head(), wholePrintNozzle);

		return new SliceRequest(arcusMeshes, formatAll(global), extruders, curaVersion);
	}

	/**
	 * The project's leaf models in the same depth-first, left-to-right order {@link #collectMeshes}
	 * builds {@link ArcusMesh} entries in — i.e. the same order CuraEngine will encounter each
	 * object's {@code ;MESH:} marker in its output. {@code org.rbxslicer.workflow.postprocess.PostProcessorFactory}
	 * calls this too, so a leaf model's position in this list is a reliable proxy for the object
	 * number {@code CuraGCodeParser} assigns it — see that class's javadoc for why this is an
	 * inference, not a value CuraEngine reports explicitly anywhere in the Arcus protocol.
	 */
	public static List<IProjectModel> leafModelsInGcodeOrder(IProject project, Map<IProjectModel, TriangleMesh> meshes)
	{
		List<IProjectModel> leaves = new ArrayList<>();
		for (IProjectModel root : project.getTopLevelModels())
			collectLeaves(root, leaves);
		leaves.removeIf(leaf -> !meshes.containsKey(leaf));
		return leaves;
	}

	private static void collectLeaves(IProjectModel node, List<IProjectModel> out)
	{
		if (node.getChildren().isEmpty())
		{
			out.add(node);
			return;
		}
		for (IProjectModel child : node.getChildren())
			collectLeaves(child, out);
	}

	/**
	 * When every leaf model in {@code project} is assigned to the same extruder, forces every
	 * Cura per-feature extruder-assignment setting (schema type {@code extruder}/
	 * {@code optional_extruder} — {@code infill_extruder_nr}, {@code wall_0_extruder_nr},
	 * {@code support_extruder_nr}, …) to that extruder. <b>Confirmed necessary by real-engine
	 * testing:</b> a per-feature setting left unset by the resolved profile falls back to its
	 * distilled-schema default — {@code -1} ("use the mesh's own extruder") for
	 * {@code optional_extruder}-typed keys, {@code 0} for {@code extruder}-typed keys — neither of
	 * which is guaranteed to equal whichever single extruder a project's meshes actually use, so a
	 * project that only ever uses extruder 1 could still see a schema-defaulted key point back at
	 * extruder 0, producing an unrequested tool change — which in turn triggered a nozzle-switch
	 * prime/wipe move landing outside the bed, rejected by {@code CuraGCodeParser}'s own bounds
	 * check. Left alone (not forced) whenever more than one extruder is actually in use, since
	 * there is no single correct value to force in that case — the resolved profile is expected to
	 * already assign each feature correctly itself (validated by
	 * {@code rbxslicer-printprofile}'s {@code ProfileValidator}, which rejects an out-of-range
	 * {@code *_extruder_nr} before a slice ever reaches this method).
	 */
	private static void forceSingleExtruderIfUnambiguous(Map<String, Object> global, List<IProjectModel> orderedLeaves,
			RbxPrintHead head, OptionalInt wholePrintNozzle)
	{
		java.util.Set<Integer> extrudersInUse = new java.util.LinkedHashSet<>();
		for (IProjectModel leaf : orderedLeaves)
			extrudersInUse.add(nozzleFor(head, leaf, wholePrintNozzle));

		if (extrudersInUse.size() != 1)
			return;

		int onlyExtruder = extrudersInUse.iterator().next();
		for (String id : CuraSettingSchema.allSettingIds())
		{
			String type = CuraSettingSchema.get(id).orElseThrow().type();
			if (("extruder".equals(type) || "optional_extruder".equals(type)) && id.endsWith("_extruder_nr"))
				global.put(id, onlyExtruder);
		}
	}

	/** The per-feature settings that decide which extruder prints a model's own walls, skin and infill. */
	private static final List<String> MODEL_MATERIAL_EXTRUDER_KEYS = List.of("wall_extruder_nr", "wall_0_extruder_nr",
			"wall_x_extruder_nr", "top_bottom_extruder_nr", "roofing_extruder_nr", "infill_extruder_nr");

	/**
	 * On a dual-extruder head the model-material features belong to <em>whichever extruder each mesh
	 * is assigned to</em>, not to one fixed nozzle: the bundled {@code RBX01-DM} profile names a single
	 * Robox nozzle for them (what {@code rbxslicer-postprocessor} reads for a task-based head), and
	 * sent to CuraEngine as-is that pins every mesh's walls/skin/infill to that nozzle — a two-material
	 * project then slices entirely in one material with no tool change at all. {@code -1} is
	 * CuraEngine's own "use the mesh's {@code extruder_nr}" (confirmed against
	 * {@code Settings::get<ExtruderTrain&>}, which honours a negative index for any extruder-typed
	 * key). Support and adhesion keep the profile's fixed nozzle. A project that turns out to use only
	 * one extruder is pinned to it afterwards by {@link #forceSingleExtruderIfUnambiguous}.
	 */
	private static void followMeshExtruderOnDualMaterialHead(Map<String, Object> global, RbxPrintHead head)
	{
		if (head.getType() != HeadType.DUAL_MATERIAL_HEAD)
			return;
		for (String key : MODEL_MATERIAL_EXTRUDER_KEYS)
			global.put(key, -1);
	}

	/** The nozzle a leaf prints with: the whole-print nozzle when the print is routed to one, else its extruder's. */
	private static int nozzleFor(RbxPrintHead head, IProjectModel leaf, OptionalInt wholePrintNozzle)
	{
		return wholePrintNozzle.orElseGet(() -> PrintContext.nozzleIndexForExtruder(head, leaf.getExtruder()));
	}

	/** Every schema entry with a literal (non-{@code null}) default — see {@link CuraSettingSchema}. */
	private static void putSchemaDefaults(Map<String, Object> global)
	{
		for (String id : CuraSettingSchema.allSettingIds())
		{
			CuraSettingDefinition definition = CuraSettingSchema.get(id).orElseThrow();
			if (definition.defaultValue() != null)
				global.put(id, definition.defaultValue());
		}
	}

	private static Map<String, String> formatAll(Map<String, Object> settings)
	{
		Map<String, String> formatted = new LinkedHashMap<>(settings.size());
		for (Map.Entry<String, Object> entry : settings.entrySet())
			if (entry.getValue() != null)
				formatted.put(entry.getKey(), CuraValueFormatter.format(entry.getKey(), entry.getValue()));
		return formatted;
	}

	/**
	 * Flattens every leaf model in {@code project}'s placement tree into one {@link ArcusMesh}
	 * each. A group's own transform positions the group as a whole, not its individual children
	 * (see {@link IProjectModel#getChildren()}'s javadoc), so each leaf's effective placement is
	 * its own transform composed with every ancestor group's transform, nearest ancestor applied
	 * first — matching {@link MeshTransform#apply}'s "already-transformed vertex" composition
	 * style used for a single node's own lean/twist/turn. No further conversion is applied before
	 * handing vertices to {@link ArcusMesh} — {@code rbxslicer-mesh}'s local frame already <em>is</em>
	 * CuraEngine's own frame (right-handed, {@code Z}-up; see
	 * {@code rbxslicer-parent/COORDINATES.md}).
	 */
	private static List<ArcusMesh> collectMeshes(IProject project, Map<IProjectModel, TriangleMesh> meshes, RbxPrintHead head,
			OptionalInt wholePrintNozzle)
	{
		List<ArcusMesh> out = new ArrayList<>();
		for (IProjectModel root : project.getTopLevelModels())
			collectMeshes(root, meshes, head, wholePrintNozzle, List.of(), out);
		return out;
	}

	private static void collectMeshes(IProjectModel node, Map<IProjectModel, TriangleMesh> meshes, RbxPrintHead head,
			OptionalInt wholePrintNozzle, List<ModelTransformData> ancestorsInnerToOuter, List<ArcusMesh> out)
	{
		if (!node.getChildren().isEmpty())
		{
			List<ModelTransformData> withThisGroup = new ArrayList<>();
			withThisGroup.add(node.getTransform());
			withThisGroup.addAll(ancestorsInnerToOuter);
			for (IProjectModel child : node.getChildren())
				collectMeshes(child, meshes, head, wholePrintNozzle, withThisGroup, out);
			return;
		}

		TriangleMesh mesh = meshes.get(node);
		if (mesh == null)
			return;

		TriangleMesh placed = MeshTransform.apply(mesh, node.getTransform());
		for (ModelTransformData ancestorTransform : ancestorsInnerToOuter)
			placed = MeshTransform.apply(placed, ancestorTransform);

		Map<String, String> meshSettings = Map.of("extruder_nr",
				Integer.toString(nozzleFor(head, node, wholePrintNozzle)));
		out.add(new ArcusMesh(node.getModelName() != null ? node.getModelName() : "model-" + out.size(),
				placed.vertices(), meshSettings));
	}
}
