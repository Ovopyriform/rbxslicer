package org.rbxslicer.workflow.settings;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.rbxslicer.curaengine.arcus.ArcusExtruderSettings;
import org.rbxslicer.curaengine.arcus.ArcusMesh;
import org.rbxslicer.curaengine.arcus.SliceRequest;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.mesh.MeshTransform;
import org.rbxslicer.mesh.TriangleMesh;
import org.rbxslicer.printhead.Nozzle;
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
 * geometry, and the two legacy material hacks; the per-extruder maps carry only genuine
 * per-extruder overrides (profile deltas, nozzle geometry, material temperatures/flow) — nothing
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
	 * @param resolvedProfile the fully resolved (base + delta) profile — see {@code ProfileResolver}
	 * @param printContext hardware inputs — printer, head, per-extruder materials
	 * @param curaVersion informational only — see {@link SliceRequest#curaVersion()}
	 */
	public static SliceRequest assemble(IProject project, Map<IProjectModel, TriangleMesh> meshes,
			RbxPrintProfile resolvedProfile, PrintContext printContext, String curaVersion)
	{
		int nozzleCount = printContext.head().getNozzles().size();
		CuraConfig config = CuraConfigEmitter.emit(resolvedProfile);

		Map<String, Object> global = new LinkedHashMap<>();
		putSchemaDefaults(global);
		global.putAll(config.global());
		global.putAll(MachineSettings.global(printContext.printer(), nozzleCount));
		RbxMaterial[] materials = printContext.materialsByExtruder().toArray(new RbxMaterial[0]);
		MaterialSettingsOverlay.applyPlaCoolingHack(global, materials);
		MaterialSettingsOverlay.applyAbsRaftHack(global, resolvedProfile.getId(), materials);
		forceSingleExtruderIfUnambiguous(global, project, meshes);

		List<ArcusExtruderSettings> extruders = new ArrayList<>(nozzleCount);
		for (int i = 0; i < nozzleCount; i++)
		{
			Map<String, Object> perExtruder = new LinkedHashMap<>();
			if (i < config.perExtruder().size())
				perExtruder.putAll(config.perExtruder().get(i));
			Nozzle nozzle = printContext.head().getNozzles().get(i);
			perExtruder.putAll(MachineSettings.perExtruder(nozzle));
			printContext.material(i).ifPresent(material ->
			{
				perExtruder.putAll(MaterialSettingsOverlay.perExtruder(material));
				MaterialSettingsOverlay.applyMaterialScalars(global, perExtruder, material);
			});
			extruders.add(new ArcusExtruderSettings(i, formatAll(perExtruder)));
		}

		List<ArcusMesh> arcusMeshes = collectMeshes(project, meshes);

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
	 * testing:</b> those settings default (per the distilled schema) to extruder {@code 1}
	 * regardless of which extruder a mesh itself is assigned to, so a project that only ever uses
	 * extruder 0 still produced an unrequested tool change to extruder 1 for walls/infill — which
	 * in turn triggered a nozzle-switch prime/wipe move landing outside the bed, rejected by
	 * {@code CuraGCodeParser}'s own bounds check. Left alone (not forced) whenever more than one
	 * extruder is actually in use, since there is no single correct value to force in that case.
	 */
	private static void forceSingleExtruderIfUnambiguous(Map<String, Object> global, IProject project,
			Map<IProjectModel, TriangleMesh> meshes)
	{
		List<IProjectModel> leaves = leafModelsInGcodeOrder(project, meshes);
		java.util.Set<Integer> extrudersInUse = new java.util.LinkedHashSet<>();
		for (IProjectModel leaf : leaves)
			extrudersInUse.add(leaf.getExtruder());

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
	 * style used for a single node's own turn/lean/twist.
	 */
	private static List<ArcusMesh> collectMeshes(IProject project, Map<IProjectModel, TriangleMesh> meshes)
	{
		List<ArcusMesh> out = new ArrayList<>();
		for (IProjectModel root : project.getTopLevelModels())
			collectMeshes(root, meshes, List.of(), out);
		return out;
	}

	private static void collectMeshes(IProjectModel node, Map<IProjectModel, TriangleMesh> meshes,
			List<ModelTransformData> ancestorsInnerToOuter, List<ArcusMesh> out)
	{
		if (!node.getChildren().isEmpty())
		{
			List<ModelTransformData> withThisGroup = new ArrayList<>();
			withThisGroup.add(node.getTransform());
			withThisGroup.addAll(ancestorsInnerToOuter);
			for (IProjectModel child : node.getChildren())
				collectMeshes(child, meshes, withThisGroup, out);
			return;
		}

		TriangleMesh mesh = meshes.get(node);
		if (mesh == null)
			return;

		TriangleMesh placed = MeshTransform.apply(mesh, node.getTransform());
		for (ModelTransformData ancestorTransform : ancestorsInnerToOuter)
			placed = MeshTransform.apply(placed, ancestorTransform);

		Map<String, String> meshSettings = Map.of("extruder_nr", Integer.toString(node.getExtruder()));
		out.add(new ArcusMesh(node.getModelName() != null ? node.getModelName() : "model-" + out.size(),
				toEngineFrame(placed.vertices()), meshSettings));
	}

	/**
	 * Converts {@code rbxslicer-mesh}'s local frame (X=width, Y=height/"drop-to-bed", Z=depth —
	 * see {@code TriangleMesh}'s javadoc) into CuraEngine's own engine-internal frame (X=width,
	 * Y=depth, Z=height/build direction). <b>Confirmed by real-engine testing, not assumed:</b>
	 * {@code MeshGroup.cpp}'s {@code mesh_position_x/y/z} handling applies a plain
	 * {@code Point3LL(x, y, z)} offset with no relabeling — so whichever local axis a caller sends
	 * as the third vertex component becomes the layer/build (Z) axis CuraEngine actually slices
	 * along. Sending vertices unswapped (this class's original implementation) passed every unit
	 * test but produced a real slice with the object's local "depth" becoming the engine's build
	 * height and the object's local "height" landing in the engine's Y-bed-depth range, which
	 * {@code CuraGCodeParser}'s own Y-bounds check on the resulting gcode correctly rejected —
	 * see {@code PORTING_LEDGER.md} W-09 and {@code SliceWorkflowIT}, the only test that can
	 * actually catch this class of bug.
	 *
	 * <p><b>Swapping two axes mirrors the mesh (determinant -1), so triangle winding is reversed
	 * to compensate.</b> A first version of this fix swapped only the axes, which still parsed and
	 * still produced a bed-bounds violation — but a very different one: unrelated to the axis swap
	 * itself, real-engine output showed a bounding box far larger than the input cube
	 * (`;MAXX`/`;MAXY` in the hundreds of mm for a 20mm cube), the signature of a slicer computing
	 * garbage cross-sections from an inside-out mesh. Reversing the last two vertices of each
	 * triangle restores a consistent outward winding in the new frame.
	 */
	private static float[] toEngineFrame(float[] localFrame)
	{
		float[] engineFrame = new float[localFrame.length];
		for (int i = 0; i < localFrame.length; i += 9)
		{
			// vertex 0 unchanged; vertices 1 and 2 swapped, both axis-swapped, to undo the
			// winding reversal the axis swap itself introduces.
			engineFrame[i] = localFrame[i];
			engineFrame[i + 1] = localFrame[i + 2];
			engineFrame[i + 2] = localFrame[i + 1];

			engineFrame[i + 3] = localFrame[i + 6];
			engineFrame[i + 4] = localFrame[i + 8];
			engineFrame[i + 5] = localFrame[i + 7];

			engineFrame[i + 6] = localFrame[i + 3];
			engineFrame[i + 7] = localFrame[i + 5];
			engineFrame[i + 8] = localFrame[i + 4];
		}
		return engineFrame;
	}
}
