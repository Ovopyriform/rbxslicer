package org.rbxslicer.project;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.printprofile.RbxPrintProfileCodec;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectFactory;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.api.IProjectReader;
import org.rbxslicer.project.api.ModelOriginal;
import org.rbxslicer.project.data.GcodeSettingsData;
import org.rbxslicer.project.data.GroupOrigin;
import org.rbxslicer.project.data.GroupPlacementNode;
import org.rbxslicer.project.data.ModelFileEntry;
import org.rbxslicer.project.data.ModelPlacementNode;
import org.rbxslicer.project.data.ModelsManifest;
import org.rbxslicer.project.data.PlacementNode;
import org.rbxslicer.project.data.PlacementsData;
import org.rbxslicer.project.data.ProfileRef;
import org.rbxslicer.project.data.ProjectMetadata;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Loads a {@code .rbxproj} ZIP archive into an {@link IProject}.
 *
 * <p>Call {@link #read(Path)} from a background thread — model import is not JavaFX-thread-safe.
 */
public class RbxprojReader implements IProjectReader {

	private static final Logger LOGGER = LogManager.getLogger();

	private final IProjectFactory projectFactory;
	private final Path tempDirectory;
	private final ObjectMapper mapper;

	public RbxprojReader(
			IProjectFactory projectFactory,
			Path tempDirectory) {
		this.projectFactory = projectFactory;
		this.tempDirectory = tempDirectory;
		this.mapper = new ObjectMapper();
	}

	/**
	 * For the archive-only reads that need neither collaborator ({@link #readMetadata},
	 * {@link #readGcodeSettings}, {@link #readGeometryHash}, {@link #readGcodeProfile},
	 * {@link #readModelContent}) — {@link #read} and {@link #readGcode} throw
	 * {@link IllegalStateException} if called on an instance built this way.
	 */
	RbxprojReader() {
		this(null, null);
	}

	/**
	 * Load a {@code .rbxproj} archive.
	 *
	 * @param rbxprojPath path on the base filesystem to the {@code .rbxproj} file
	 * @return populated project, or {@code null} if loading failed (including an archive version
	 *         this build cannot read — see {@link RbxprojFile#requireSupportedVersion(int)})
	 */
	@Override
	public IProject read(Path rbxprojPath) {
		if (projectFactory == null)
			throw new IllegalStateException("read() requires an IProjectFactory — this reader was built without one");
		try (ArchiveLocks.Hold ignored = ArchiveLocks.read(rbxprojPath); FileSystem zip = FileSystems.newFileSystem(rbxprojPath)) {
			ProjectMetadata metadata = readEntry(zip, RbxprojFile.PROJECT_JSON_ENTRY, ProjectMetadata.class);
			RbxprojFile.requireSupportedVersion(metadata.version);

			PlacementsData placements = readEntry(zip, RbxprojFile.PLACEMENTS_JSON_ENTRY, PlacementsData.class);
			Map<String, ModelFileEntry> manifest = loadManifest(zip);
			List<RbxPrintProfile> profiles = readProfiles(zip);

			IProject project = projectFactory.create();
			project.setProjectPath(rbxprojPath);
			if (metadata.projectName != null) {
				project.setProjectName(metadata.projectName);
			}
			project.setPrinterModelId(metadata.printerModelId);
			project.setSelectedProfile(metadata.selectedProfile);
			project.setRecommendedMaterials(metadata.recommendedMaterials);
			project.setSettingOverrides(metadata.settingOverrides);
			project.setProfiles(profiles);

			for (PlacementNode root : placements.placements) {
				IProjectModel model = loadNode(zip, root, manifest);
				if (model != null) {
					project.addModel(model);
				}
			}

			validateSelectedProfile(metadata.selectedProfile, profiles);

			return project;
		}
		catch (Exception ex) {
			LOGGER.error("Failed to load .rbxproj from {}", rbxprojPath, ex);
			return null;
		}
	}

	/**
	 * Read only {@code project.json} from a {@code .rbxproj} archive — no model placements are
	 * loaded, so this works without an {@link IProjectFactory}.
	 * Intended for listing/registering known projects without paying for a full load.
	 *
	 * @param rbxprojPath path on the base filesystem to the {@code .rbxproj} file
	 * @return the project metadata, or empty if the archive can't be read or its version is unsupported
	 */
	@Override
	public Optional<ProjectMetadata> readMetadata(Path rbxprojPath) {
		try (ArchiveLocks.Hold ignored = ArchiveLocks.read(rbxprojPath); FileSystem zip = FileSystems.newFileSystem(rbxprojPath)) {
			ProjectMetadata metadata = readEntry(zip, RbxprojFile.PROJECT_JSON_ENTRY, ProjectMetadata.class);
			RbxprojFile.requireSupportedVersion(metadata.version);
			return Optional.of(metadata);
		}
		catch (Exception ex) {
			LOGGER.error("Failed to read metadata from {}", rbxprojPath, ex);
			return Optional.empty();
		}
	}

	/**
	 * Extract this project's cached GCode to a temp file on the base filesystem. A project holds
	 * at most one slice at a time.
	 *
	 * @param rbxprojPath path on the base filesystem to the {@code .rbxproj} file
	 * @return path to the extracted GCode file, or empty if no GCode is cached
	 */
	@Override
	public Optional<Path> readGcode(Path rbxprojPath) {
		if (tempDirectory == null)
			throw new IllegalStateException("readGcode() requires a temp directory — this reader was built without one");
		try (ArchiveLocks.Hold ignored = ArchiveLocks.read(rbxprojPath); FileSystem zip = FileSystems.newFileSystem(rbxprojPath)) {
			Path entry = zip.getPath(RbxprojFile.GCODE_ENTRY);
			if (!Files.exists(entry)) return Optional.empty();

			Files.createDirectories(tempDirectory);
			// Unique per call: two projects with the same file name (different folders), or two
			// readers of one project, must never share — and delete — each other's extracted copy.
			Path outFile = tempDirectory.resolve(projectBaseName(rbxprojPath) + "-" + UUID.randomUUID() + "-output.gcode");
			Files.copy(entry, outFile, StandardCopyOption.REPLACE_EXISTING);
			return Optional.of(outFile);
		}
		catch (IOException ex) {
			LOGGER.error("Failed to read GCode from {}", rbxprojPath, ex);
			return Optional.empty();
		}
	}

	/**
	 * Read the settings snapshot stored alongside the cached GCode.
	 * Compare against a freshly built snapshot to determine if the cache is stale — see
	 * {@link GcodeSettingsData#isStaleAgainst(GcodeSettingsData)}.
	 *
	 * @param rbxprojPath path on the base filesystem to the {@code .rbxproj} file
	 * @return the settings used when the GCode was generated, or empty if none stored
	 */
	@Override
	public Optional<GcodeSettingsData> readGcodeSettings(Path rbxprojPath) {
		try (ArchiveLocks.Hold ignored = ArchiveLocks.read(rbxprojPath); FileSystem zip = FileSystems.newFileSystem(rbxprojPath)) {
			Path entry = zip.getPath(RbxprojFile.GCODE_SETTINGS_ENTRY);
			if (!Files.exists(entry)) return Optional.empty();
			return Optional.of(mapper.readValue(Files.readAllBytes(entry), GcodeSettingsData.class));
		}
		catch (IOException ex) {
			LOGGER.error("Failed to read GCode settings from {}", rbxprojPath, ex);
			return Optional.empty();
		}
	}

	@Override
	public Optional<String> readGeometryHash(Path rbxprojPath) {
		try (ArchiveLocks.Hold ignored = ArchiveLocks.read(rbxprojPath); FileSystem zip = FileSystems.newFileSystem(rbxprojPath)) {
			PlacementsData placements = readEntry(zip, RbxprojFile.PLACEMENTS_JSON_ENTRY, PlacementsData.class);
			ModelsManifest manifest = readEntry(zip, RbxprojFile.MODELS_MANIFEST_ENTRY, ModelsManifest.class);
			return Optional.of(GeometryHasher.hash(placements, manifest));
		}
		catch (IOException ex) {
			LOGGER.error("Failed to read geometry from {}", rbxprojPath, ex);
			return Optional.empty();
		}
	}

	@Override
	public Optional<RbxPrintProfile> readGcodeProfile(Path rbxprojPath) {
		try (ArchiveLocks.Hold ignored = ArchiveLocks.read(rbxprojPath); FileSystem zip = FileSystems.newFileSystem(rbxprojPath)) {
			Path entry = zip.getPath(RbxprojFile.GCODE_PROFILE_ENTRY);
			if (!Files.exists(entry)) return Optional.empty();
			try (InputStream in = Files.newInputStream(entry)) {
				return Optional.of(RbxPrintProfileCodec.read(in));
			}
		}
		catch (IOException ex) {
			LOGGER.error("Failed to read GCode profile from {}", rbxprojPath, ex);
			return Optional.empty();
		}
	}

	@Override
	public Optional<byte[]> readModelContent(Path rbxprojPath, String entryPath) {
		try (ArchiveLocks.Hold ignored = ArchiveLocks.read(rbxprojPath); FileSystem zip = FileSystems.newFileSystem(rbxprojPath)) {
			Path entry = zip.getPath(entryPath);
			if (!Files.exists(entry)) return Optional.empty();
			return Optional.of(Files.readAllBytes(entry));
		}
		catch (IOException ex) {
			LOGGER.error("Failed to read model content '{}' from {}", entryPath, rbxprojPath, ex);
			return Optional.empty();
		}
	}

	private static String projectBaseName(Path rbxprojPath) {
		String name = rbxprojPath.getFileName().toString();
		return name.endsWith(RbxprojFile.EXTENSION)
				? name.substring(0, name.length() - RbxprojFile.EXTENSION.length())
				: name;
	}

	private Map<String, ModelFileEntry> loadManifest(FileSystem zip) {
		Map<String, ModelFileEntry> result = new HashMap<>();
		Path manifestPath = zip.getPath(RbxprojFile.MODELS_MANIFEST_ENTRY);
		if (!Files.exists(manifestPath)) return result;
		try {
			ModelsManifest manifest = readEntry(zip, RbxprojFile.MODELS_MANIFEST_ENTRY, ModelsManifest.class);
			manifest.entries.forEach(e -> result.put(e.filePath, e));
		}
		catch (IOException ex) {
			LOGGER.warn("Could not read models manifest - falling back to filename heuristic", ex);
		}
		return result;
	}

	/** Reads every {@code profiles/*.rbxprintprofile} entry. No {@code index.json} — zipfs lists directories directly. */
	private List<RbxPrintProfile> readProfiles(FileSystem zip) throws IOException {
		List<RbxPrintProfile> profiles = new ArrayList<>();
		Path profilesDir = zip.getPath(RbxprojFile.PROFILES_DIR);
		if (!Files.exists(profilesDir))
			return profiles;

		try (var files = Files.list(profilesDir)) {
			for (Path file : files.filter(p -> p.toString().endsWith(RbxprojFile.PROFILE_EXTENSION)).toList()) {
				try (InputStream in = Files.newInputStream(file)) {
					profiles.add(RbxPrintProfileCodec.read(in));
				}
			}
		}
		return profiles;
	}

	/**
	 * Checks {@code selectedProfile} for internal consistency against this archive's own
	 * {@code profiles/} — a {@code P...} id naming no project profile, or a project profile whose
	 * {@code headType} disagrees with the reference, means the archive is self-contradictory and
	 * {@link #read} should fail. A reference to a library profile (a bundled quality or a
	 * {@code U...} user profile) cannot be verified here — this reader has no
	 * {@code PrintProfileLibraryManager} — so it is logged, not failed; a project selecting a
	 * profile that doesn't resolve on this machine is expected and must not block opening.
	 */
	private void validateSelectedProfile(ProfileRef selected, List<RbxPrintProfile> projectProfiles) throws IOException {
		if (selected == null)
			return;

		Optional<RbxPrintProfile> matching = projectProfiles.stream()
				.filter(p -> Objects.equals(p.getId(), selected.id()))
				.findFirst();

		if (matching.isPresent()) {
			if (!Objects.equals(matching.get().getHeadType(), selected.headType()))
				throw new IOException("selectedProfile headType '" + selected.headType()
						+ "' does not match project profile '" + selected.id() + "'s own headType '"
						+ matching.get().getHeadType() + "'");
			return;
		}

		if (selected.id() != null && selected.id().startsWith("P"))
			throw new IOException("selectedProfile references project profile '" + selected.id()
					+ "' but no such profile exists in " + RbxprojFile.PROFILES_DIR);

		LOGGER.warn("selectedProfile '{}' for head '{}' is a library reference - not verified at read time",
				selected.id(), selected.headType());
	}

	private <T> T readEntry(FileSystem zip, String entryName, Class<T> type) throws IOException {
		return mapper.readValue(Files.readAllBytes(zip.getPath(entryName)), type);
	}

	/** Recursively rebuild one node of the placement tree — a leaf model or a group of children. */
	private IProjectModel loadNode(FileSystem zip, PlacementNode node, Map<String, ModelFileEntry> manifest) throws IOException {
		if (node instanceof ModelPlacementNode modelNode) {
			IProjectModel model = loadModel(zip, modelNode, manifest);
			if (model == null) return null;

			model.applyTransform(modelNode.transform);
			model.setExtruder(modelNode.extruder);
			model.setModelName(modelNode.modelName);
			return model;
		}
		if (node instanceof GroupPlacementNode groupNode) {
			List<IProjectModel> children = new ArrayList<>();
			for (PlacementNode child : groupNode.children) {
				IProjectModel childModel = loadNode(zip, child, manifest);
				if (childModel != null) {
					children.add(childModel);
				}
			}
			IProjectModel group = projectFactory.createGroup(children, groupNode.transform, groupNode.origin());
			if (groupNode.name != null)
				group.setModelName(groupNode.name);
			if (groupNode.isLocked() && groupNode.origin() == GroupOrigin.USER)
				group.setLocked(true);
			return group;
		}
		throw new IllegalStateException("Unknown placement node type: " + node.getClass());
	}

	private IProjectModel loadModel(FileSystem zip, ModelPlacementNode placement,
			Map<String, ModelFileEntry> manifest) throws IOException {
		Path entry = zip.getPath(placement.modelFile);
		if (!Files.exists(entry)) {
			LOGGER.warn("Model file not found in archive: {}", placement.modelFile);
			return null;
		}

		ModelFileEntry manifestEntry = manifest.get(placement.modelFile);
		String originalName;
		if (manifestEntry != null) {
			originalName = manifestEntry.originalName;
		}
		else {
			// Fallback for archives written before the manifest was introduced
			originalName = Path.of(placement.modelFile).getFileName().toString();
			if (originalName.length() > 9 && originalName.charAt(8) == '-') {
				originalName = originalName.substring(9);
			}
		}

		// sourcePath is null — content is read back later via openContent(), against this
		// archive's rbxprojEntryPath, not a path on the base filesystem.
		IProjectModel model = projectFactory.createModel(null, originalName);
		model.setRbxprojEntryPath(placement.modelFile);
		if (manifestEntry != null) {
			model.setRbxprojContentHash(manifestEntry.contentHash);
		}
		if (placement.originalFile != null) {
			if (Files.exists(zip.getPath(placement.originalFile))) {
				ModelFileEntry originalEntry = manifest.get(placement.originalFile);
				model.setOriginal(new ModelOriginal(null, placement.originalFile,
						originalEntry != null ? originalEntry.contentHash : null,
						placement.originalPart != null ? placement.originalPart : 0));
			}
			else {
				LOGGER.warn("Original file not found in archive: {}", placement.originalFile);
			}
		}
		return model;
	}
}
