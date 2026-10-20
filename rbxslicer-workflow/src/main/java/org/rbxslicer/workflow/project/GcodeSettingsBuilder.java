package org.rbxslicer.workflow.project;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.rbxslicer.curaengine.CuraEngineManifest;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.project.MaterialDigest;
import org.rbxslicer.project.ProfileDigest;
import org.rbxslicer.project.RbxprojFile;
import org.rbxslicer.project.data.EngineInfo;
import org.rbxslicer.project.data.GcodeMaterialRecord;
import org.rbxslicer.project.data.GcodeSettingsData;
import org.rbxslicer.workflow.PrintContext;

/**
 * Builds the {@link GcodeSettingsData} snapshot a slice run is judged stale against — every input
 * that would change the sliced output, folded into one comparable record (see that class's
 * javadoc: {@code equals}, excluding {@link GcodeSettingsData#slicedAt()}, is the staleness test).
 */
public final class GcodeSettingsBuilder
{
	private GcodeSettingsBuilder()
	{
	}

	/**
	 * @param geometryHash from {@link ProjectArchiveFacts#geometryHash} against the just-written archive
	 * @param engineManifest the CuraEngine build actually used, or {@code null} if unknown (e.g. a
	 *        test double engine) — the resulting {@link GcodeSettingsData#engine()} is then also
	 *        {@code null}, which is a legitimate "unknown" state a cached settings snapshot may carry
	 */
	public static GcodeSettingsData build(PrintContext printContext, RbxPrintProfile resolvedProfile,
			String geometryHash, CuraEngineManifest engineManifest)
	{
		List<GcodeMaterialRecord> materials = new ArrayList<>();
		for (RbxMaterial material : printContext.materialsByExtruder())
			materials.add(material == null ? null
					: new GcodeMaterialRecord(material.getId(), material.getName(), material.getBrand(),
							material.getMaterial(), material.getDisplayColourHex(), MaterialDigest.of(material)));

		EngineInfo engineInfo = engineManifest != null
				? new EngineInfo(engineManifest.version(), engineManifest.commit())
				: null;

		return new GcodeSettingsData(
				RbxprojFile.GCODE_SETTINGS_VERSION,
				Instant.now().toString(),
				printContext.printerModelId(),
				printContext.head().getId(),
				resolvedProfile.getId(),
				ProfileDigest.of(resolvedProfile),
				geometryHash,
				materials,
				printContext.safetyFeaturesRequired(),
				engineInfo);
	}
}
