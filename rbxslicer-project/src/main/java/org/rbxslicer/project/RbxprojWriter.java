package org.rbxslicer.project;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.printprofile.ProfileResolver;
import org.rbxslicer.printprofile.ProfileValidator;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.printprofile.RbxPrintProfileCodec;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.api.ModelOriginal;
import org.rbxslicer.project.api.IProjectWriter;
import org.rbxslicer.project.data.GcodeSettingsData;
import org.rbxslicer.project.data.GroupOrigin;
import org.rbxslicer.project.data.GroupPlacementNode;
import org.rbxslicer.project.data.ModelFileEntry;
import org.rbxslicer.project.data.ModelPlacementNode;
import org.rbxslicer.project.data.ModelsManifest;
import org.rbxslicer.project.data.PlacementNode;
import org.rbxslicer.project.data.PlacementsData;
import org.rbxslicer.project.data.ProjectMetadata;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Saves an {@link IProject} to a {@code .rbxproj} ZIP archive.
 *
 * <p>Identical model files (same SHA-256 content hash) are stored only once. Files already
 * present in the archive are never re-copied; only new models are added. Metadata, placements,
 * and project profiles are always overwritten. The archive is created on first save and updated
 * incrementally on subsequent saves.
 *
 * <p>Archive layout:
 * <pre>
 *   project.json          — identity, printer, selected profile reference, recommended materials
 *   placements.json       — nested tree of bed placements (models and groups)
 *   profiles/
 *     &lt;id&gt;.rbxprintprofile — this project's own print profiles
 *   models/
 *     manifest.json       — original filename → stored filename mapping + content hashes
 *     &lt;uuid&gt;-name.stl    — deduplicated model files
 *   gcode/
 *     output.gcode         — added post-slice via {@link #updateGcode} — one slice per project
 *     settings.json         — every input that produced it
 *     profile.rbxprintprofile — the fully resolved profile used
 * </pre>
 */
@Singleton
public class RbxprojWriter implements IProjectWriter {

	private static final Logger LOGGER = LogManager.getLogger();

	private final ObjectMapper mapper;
	private final PrintProfileLibraryManager profileLibrary;

	/** No profile validation on write — nothing to resolve a project profile's base against. */
	public RbxprojWriter() {
		this(null);
	}

	/**
	 * @param profileLibrary supplies each project profile's head base for validation on
	 *                       {@link #write}; {@code null} disables validation entirely (a project
	 *                       profile naming an unknown head type is also silently unvalidated,
	 *                       since there is no base to resolve against)
	 */
	@Inject
	public RbxprojWriter(PrintProfileLibraryManager profileLibrary) {
		this.profileLibrary = profileLibrary;
		mapper = new ObjectMapper();
		mapper.configure(SerializationFeature.INDENT_OUTPUT, true);
	}

	/**
	 * Write {@code project} to a {@code .rbxproj} archive at {@code targetPath}.
	 * Creates the archive if absent. Model files already present (matched by SHA-256) are
	 * reused; only new models are added. Metadata, placements, and profiles are always overwritten.
	 *
	 * @param project    the project to save
	 * @param targetPath path on the base filesystem (should end with {@link RbxprojFile#EXTENSION})
	 * @return {@code project}'s geometry hash ({@link GeometryHasher#hash}), computed from exactly
	 *         the {@code PlacementsData}/{@code ModelsManifest} just written — a caller that needs
	 *         it (e.g. a staleness check right after saving) gets it for free instead of reopening
	 *         the archive it just closed to re-derive the same value via {@link RbxprojReader#readGeometryHash}
	 * @throws IOException if writing fails, or (when this writer was constructed with a
	 *                      {@link PrintProfileLibraryManager}) if a project profile fails
	 *                      {@link ProfileValidator} — see {@link #RbxprojWriter(PrintProfileLibraryManager)}
	 */
	@Override
	public String write(IProject project, Path targetPath) throws IOException {
		if (profileLibrary != null)
			validateProfiles(project);

		Files.createDirectories(targetPath.getParent());

		String geometryHash;
		try (ArchiveLocks.Hold ignored = ArchiveLocks.write(targetPath);
				FileSystem zip = FileSystems.newFileSystem(targetPath, Map.of("create", "true"))) {
			Files.createDirectories(zip.getPath(RbxprojFile.MODELS_DIR));

			IdentityHashMap<IProjectModel, String> modelToZipPath = new IdentityHashMap<>();
			ModelsManifest manifest = writeModels(project, zip, modelToZipPath);
			PlacementsData placements = buildPlacementsData(project, modelToZipPath);

			writeJson(zip, RbxprojFile.PROJECT_JSON_ENTRY, buildMetadata(project));
			writeJson(zip, RbxprojFile.PLACEMENTS_JSON_ENTRY, placements);
			writeJson(zip, RbxprojFile.MODELS_MANIFEST_ENTRY, manifest);

			writeProfiles(project, zip);

			geometryHash = GeometryHasher.hash(placements, manifest);
		}

		LOGGER.info("Saved project to {}", targetPath);
		return geometryHash;
	}

	/**
	 * Add a model to an existing {@code .rbxproj} archive, reusing an already-stored copy if
	 * identical content (by SHA-256, or by {@link IProjectModel#getRbxprojContentHash()} when the
	 * model was itself loaded from a {@code .rbxproj}) is already present. On success, records the
	 * stored entry path (and content hash, if newly computed) back onto {@code model} via
	 * {@link IProjectModel#setRbxprojEntryPath} / {@link IProjectModel#setRbxprojContentHash}.
	 * Does not touch {@code placements.json} — the caller is responsible for adding a placement
	 * that references {@link IProjectModel#getRbxprojEntryPath()} on the next {@link #write}.
	 *
	 * @param rbxprojPath path on the base filesystem to the existing {@code .rbxproj} file
	 * @param model       the model to add — must have an accessible {@link IProjectModel#getSourcePath()}
	 *                    unless it already carries a {@link IProjectModel#getRbxprojContentHash()}
	 *                    matching an entry already in the archive
	 * @return the manifest entry for the stored file — newly created, or the existing match
	 */
	@Override
	public ModelFileEntry addModel(Path rbxprojPath, IProjectModel model) throws IOException {
		try (ArchiveLocks.Hold ignored = ArchiveLocks.write(rbxprojPath); FileSystem zip = FileSystems.newFileSystem(rbxprojPath)) {
			LinkedHashMap<String, ModelFileEntry> entriesByPath = new LinkedHashMap<>();
			Map<String, String> hashToZipPath = new HashMap<>();
			loadExistingManifest(zip, entriesByPath, hashToZipPath);

			// Before the content's early returns: deduplicated content can still bring a new original.
			Files.createDirectories(zip.getPath(RbxprojFile.MODELS_DIR));
			if (storeOriginal(model, zip, entriesByPath, hashToZipPath))
				writeJson(zip, RbxprojFile.MODELS_MANIFEST_ENTRY, new ModelsManifest(new ArrayList<>(entriesByPath.values())));

			String hash = model.getRbxprojContentHash();
			if (hash != null && !hash.isBlank()) {
				String existingZipPath = hashToZipPath.get(hash);
				if (existingZipPath != null) {
					LOGGER.debug("Model already stored as {}", existingZipPath);
					model.setRbxprojEntryPath(existingZipPath);
					return entriesByPath.get(existingZipPath);
				}
			}

			Path sourceFile = model.getSourcePath();
			if (sourceFile == null || !Files.exists(sourceFile))
				throw new IOException("Model '" + model.getModelName() + "' has no accessible source file");

			hash = sha256(sourceFile);
			String existingZipPath = hashToZipPath.get(hash);
			if (existingZipPath != null) {
				LOGGER.debug("Model already stored as {}", existingZipPath);
				model.setRbxprojEntryPath(existingZipPath);
				model.setRbxprojContentHash(hash);
				return entriesByPath.get(existingZipPath);
			}

			ModelFileEntry entry = copyIn(sourceFile, hash, zip, entriesByPath, hashToZipPath);
			String originalName = entry.originalName;
			String zipEntryPath = entry.filePath;
			writeJson(zip, RbxprojFile.MODELS_MANIFEST_ENTRY, new ModelsManifest(new ArrayList<>(entriesByPath.values())));

			model.setRbxprojEntryPath(zipEntryPath);
			model.setRbxprojContentHash(hash);

			LOGGER.info("Added model {} to {}", originalName, rbxprojPath);
			return entry;
		}
	}

	/**
	 * Remove a model from an existing {@code .rbxproj} archive, but only if no placement in the
	 * archive's current {@code placements.json} still references its stored file — stored files
	 * are shared across placements when content is deduplicated, so removing one placement's
	 * model does not necessarily mean the underlying file is unused. Does not touch
	 * {@code placements.json} itself; the caller removes the placement and calls {@link #write}
	 * before pruning the now-orphaned file with this method. On success, clears
	 * {@code model}'s {@link IProjectModel#getRbxprojEntryPath()}.
	 *
	 * @param rbxprojPath path on the base filesystem to the existing {@code .rbxproj} file
	 * @param model       the model to remove — must carry a {@link IProjectModel#getRbxprojEntryPath()}
	 *                    set by a prior {@link #addModel} or by {@link RbxprojReader}
	 * @return {@code true} if the file was removed, {@code false} if it's still referenced by a
	 *         placement and was left in place
	 */
	@Override
	public boolean removeModel(Path rbxprojPath, IProjectModel model) throws IOException {
		String zipEntryPath = model.getRbxprojEntryPath();
		if (zipEntryPath == null)
			throw new IllegalArgumentException("Model '" + model.getModelName() + "' has no stored archive entry");

		try (ArchiveLocks.Hold ignored = ArchiveLocks.write(rbxprojPath); FileSystem zip = FileSystems.newFileSystem(rbxprojPath)) {
			if (isReferencedByPlacement(zip, zipEntryPath)) {
				LOGGER.debug("Model {} still referenced by a placement - not removing", zipEntryPath);
				return false;
			}

			Files.deleteIfExists(zip.getPath(zipEntryPath));

			LinkedHashMap<String, ModelFileEntry> entriesByPath = new LinkedHashMap<>();
			Map<String, String> hashToZipPath = new HashMap<>();
			loadExistingManifest(zip, entriesByPath, hashToZipPath);
			entriesByPath.remove(zipEntryPath);

			// Its original goes with it, unless another placement (a sibling solid) still uses it.
			ModelOriginal original = model.getOriginal();
			if (original != null && original.entryPath() != null && !isReferencedByPlacement(zip, original.entryPath())) {
				Files.deleteIfExists(zip.getPath(original.entryPath()));
				entriesByPath.remove(original.entryPath());
			}
			writeJson(zip, RbxprojFile.MODELS_MANIFEST_ENTRY, new ModelsManifest(new ArrayList<>(entriesByPath.values())));

			model.setRbxprojEntryPath(null);

			LOGGER.info("Removed model {} from {}", zipEntryPath, rbxprojPath);
			return true;
		}
	}

	/**
	 * Returns {@code true} if {@code placements.json} in the given archive contains a placement,
	 * anywhere in the nested tree, whose {@code modelFile} equals {@code zipEntryPath}. A missing
	 * {@code placements.json} is treated as nothing being referenced.
	 */
	private boolean isReferencedByPlacement(FileSystem zip, String zipEntryPath) throws IOException {
		Path placementsPath = zip.getPath(RbxprojFile.PLACEMENTS_JSON_ENTRY);
		if (!Files.exists(placementsPath))
			return false;

		PlacementsData placements = mapper.readValue(Files.readAllBytes(placementsPath), PlacementsData.class);
		for (PlacementNode root : placements.placements)
			if (referencesPath(root, zipEntryPath))
				return true;
		return false;
	}

	private boolean referencesPath(PlacementNode node, String zipEntryPath) {
		if (node instanceof ModelPlacementNode model)
			return zipEntryPath.equals(model.modelFile) || zipEntryPath.equals(model.originalFile);
		if (node instanceof GroupPlacementNode group)
			return group.children.stream().anyMatch(child -> referencesPath(child, zipEntryPath));
		return false;
	}

	/**
	 * Replace this project's cached slice — GCode, the settings that produced it, and the fully
	 * resolved profile used — inside an existing {@code .rbxproj} archive. A project holds at most
	 * one slice at a time; any prior GCode/settings/profile are overwritten.
	 *
	 * @param rbxprojPath      path on the base filesystem to the existing {@code .rbxproj} file
	 * @param gcodeFile        path on the base filesystem to the generated {@code .gcode} file
	 * @param gcodeSettings    every input that produced this slice — see {@link GcodeSettingsData}
	 * @param resolvedProfile  the fully resolved (base + delta) profile actually used to slice
	 */
	@Override
	public void updateGcode(Path rbxprojPath, Path gcodeFile, GcodeSettingsData gcodeSettings,
			RbxPrintProfile resolvedProfile) throws IOException {
		try (ArchiveLocks.Hold ignored = ArchiveLocks.write(rbxprojPath); FileSystem zip = FileSystems.newFileSystem(rbxprojPath)) {
			Path entry = zip.getPath(RbxprojFile.GCODE_ENTRY);
			Files.createDirectories(entry.getParent());
			Files.copy(gcodeFile, entry, StandardCopyOption.REPLACE_EXISTING);
			writeJson(zip, RbxprojFile.GCODE_SETTINGS_ENTRY, gcodeSettings);

			try (OutputStream out = Files.newOutputStream(zip.getPath(RbxprojFile.GCODE_PROFILE_ENTRY))) {
				RbxPrintProfileCodec.write(resolvedProfile, out);
			}
		}
		LOGGER.info("Updated cached GCode in {}", rbxprojPath);
	}

	/**
	 * Copy new model files into the archive, skipping any already present by SHA-256 hash.
	 * Models loaded from a {@code .rbxproj} are identified by their stored hash and entry path,
	 * avoiding any dependency on the original base-filesystem import location.
	 * Populates {@code modelToZipPath} as a side effect.
	 *
	 * @return updated manifest (existing entries preserved, new entries appended)
	 */
	private ModelsManifest writeModels(IProject project, FileSystem targetZip,
			IdentityHashMap<IProjectModel, String> modelToZipPath) throws IOException {

		// Seed from existing manifest so already-stored files are never re-copied.
		LinkedHashMap<String, ModelFileEntry> entriesByPath = new LinkedHashMap<>();
		Map<String, String> hashToZipPath = new HashMap<>();
		loadExistingManifest(targetZip, entriesByPath, hashToZipPath);

		for (IProjectModel model : project.getTopLevelModels()) {
			for (IProjectModel leaf : model.getLeafModels()) {
				storeOriginal(leaf, targetZip, entriesByPath, hashToZipPath);

				String hash = leaf.getRbxprojContentHash();

				if (hash != null && !hash.isBlank()) {
					// Model was loaded from a .rbxproj — use stored hash, no base-filesystem access needed
					String existingZipPath = hashToZipPath.get(hash);
					if (existingZipPath != null) {
						modelToZipPath.put(leaf, existingZipPath);
						LOGGER.debug("Model {} already in archive as {}", leaf.getModelName(), existingZipPath);
						continue;
					}
				}

				// No existing hash, or hash mapped to a path — must be a new model not loaded from a .rbxproj, so hash the source file

				// Freshly imported model — hash the source file on the base filesystem
				Path sourceFile = leaf.getSourcePath();
				if (sourceFile == null || !Files.exists(sourceFile)) {
					LOGGER.warn("Model {} has no accessible source file - skipping", leaf.getModelName());
					continue;
				}

				hash = sha256(sourceFile);
				String existingZipPath = hashToZipPath.get(hash);

				// If a file with the same content hash is already in the archive, reuse it instead of copying again
				if (existingZipPath != null) {
					modelToZipPath.put(leaf, existingZipPath);
					remember(leaf, existingZipPath, hash);
					LOGGER.debug("Model {} already stored as {}", leaf.getModelName(), existingZipPath);
					continue;
				}

				// New model file — copy into archive and record in manifest
				String zipEntryPath = copyIn(sourceFile, hash, targetZip, entriesByPath, hashToZipPath).filePath;
				modelToZipPath.put(leaf, zipEntryPath);
				remember(leaf, zipEntryPath, hash);
			}
		}

		return new ModelsManifest(new ArrayList<>(entriesByPath.values()));
	}

	/** Copies a file into {@code models/} under a unique name and records it in the manifest maps. */
	private ModelFileEntry copyIn(Path sourceFile, String hash, FileSystem zip,
			Map<String, ModelFileEntry> entriesByPath, Map<String, String> hashToZipPath) throws IOException {
		String originalName = sourceFile.getFileName().toString();
		String zipEntryPath = RbxprojFile.MODELS_DIR
				+ UUID.randomUUID().toString().replace("-", "").substring(0, 8)
				+ "-" + originalName;

		Files.copy(sourceFile, zip.getPath(zipEntryPath));

		ModelFileEntry entry = new ModelFileEntry(zipEntryPath, originalName, hash);
		entriesByPath.put(zipEntryPath, entry);
		hashToZipPath.put(hash, zipEntryPath);
		return entry;
	}

	/**
	 * Stores the leaf's original file (see {@link ModelOriginal}), deduplicated by hash like any
	 * model file, and records where it went back onto the leaf.
	 *
	 * @return whether a file was added to the archive
	 */
	private boolean storeOriginal(IProjectModel leaf, FileSystem zip,
			Map<String, ModelFileEntry> entriesByPath, Map<String, String> hashToZipPath) throws IOException {
		ModelOriginal original = leaf.getOriginal();
		if (original == null)
			return false;

		String hash = original.contentHash();
		String zipEntryPath = hash != null ? hashToZipPath.get(hash) : null;
		boolean added = false;
		if (zipEntryPath == null) {
			Path sourceFile = original.sourcePath();
			if (sourceFile == null || !Files.exists(sourceFile)) {
				LOGGER.warn("Original file of model {} is not accessible - not stored", leaf.getModelName());
				return false;
			}
			hash = sha256(sourceFile);
			zipEntryPath = hashToZipPath.get(hash);
			if (zipEntryPath == null) {
				zipEntryPath = copyIn(sourceFile, hash, zip, entriesByPath, hashToZipPath).filePath;
				added = true;
			}
		}
		leaf.setOriginal(new ModelOriginal(original.sourcePath(), zipEntryPath, hash, original.part()));
		return added;
	}

	/**
	 * Records where a leaf's content is now stored, so {@link IProjectModel#openContent()} can
	 * still reach it once the original source file is gone (e.g. a temp export).
	 */
	private static void remember(IProjectModel leaf, String zipEntryPath, String hash) {
		leaf.setRbxprojEntryPath(zipEntryPath);
		leaf.setRbxprojContentHash(hash);
	}

	/**
	 * Load the existing models manifest from the ZIP filesystem.
	 *
	 * @param zip ZIP filesystem to read from
	 * @param entriesByPath mapping of ZIP entry paths to model file entries
	 * @param hashToZipPath mapping of SHA-256 hashes to ZIP entry paths
	 */
	private void loadExistingManifest(FileSystem zip, LinkedHashMap<String, ModelFileEntry> entriesByPath,
			Map<String, String> hashToZipPath) {
		Path manifestPath = zip.getPath(RbxprojFile.MODELS_MANIFEST_ENTRY);

		if (!Files.exists(manifestPath))
			return;

		try {
			ModelsManifest existing = mapper.readValue(Files.readAllBytes(manifestPath), ModelsManifest.class);
			existing.entries.forEach(e -> {
				entriesByPath.put(e.filePath, e);
				hashToZipPath.put(e.contentHash, e.filePath);
			});
		}
		catch (IOException ex) {
			LOGGER.warn("Could not read existing models manifest - treating as empty", ex);
		}
	}

	/**
	 * Write JSON data to a file in the ZIP filesystem.
	 *
	 * @param zip - ZIP filesystem to write to
	 * @param entryName - name of the entry to write
	 * @param value - object to serialize
	 * @throws IOException if writing fails
	 */
	private void writeJson(FileSystem zip, String entryName, Object value) throws IOException {
		Path target = zip.getPath(entryName);
		Path parent = target.getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Files.write(target, mapper.writeValueAsBytes(value));
	}

	/** Overwrite {@code profiles/} with exactly {@code project.getProfiles()} — deleted profiles are not carried forward. */
	private void writeProfiles(IProject project, FileSystem zip) throws IOException {
		Path profilesDir = zip.getPath(RbxprojFile.PROFILES_DIR);
		if (Files.exists(profilesDir)) {
			try (var existing = Files.list(profilesDir)) {
				for (Path file : existing.toList())
					Files.deleteIfExists(file);
			}
		}
		else {
			Files.createDirectories(profilesDir);
		}

		for (RbxPrintProfile profile : project.getProfiles()) {
			Path target = zip.getPath(RbxprojFile.profileEntry(profile.getId()));
			try (OutputStream out = Files.newOutputStream(target)) {
				RbxPrintProfileCodec.write(profile, out);
			}
		}
	}

	/**
	 * Validate each of {@code project}'s own profiles, resolved against its head's base profile
	 * from {@link #profileLibrary}, against {@link ProfileValidator} — and, when the project has
	 * setting overrides, the selected profile with those overrides applied. A profile naming a head type
	 * with no known base is skipped — there is nothing to resolve it against, and referential
	 * integrity of {@code selectedProfile} is a separate, read-time concern (see {@code RbxprojReader}).
	 *
	 * @throws IOException naming the profile and its validation errors, on the first failure
	 */
	private void validateProfiles(IProject project) throws IOException {
		for (RbxPrintProfile profile : project.getProfiles()) {
			Optional<RbxPrintProfile> base = profileLibrary.findById(profile.getHeadType(), RbxPrintProfile.BASE_PROFILE_ID);
			if (base.isEmpty())
				continue;

			RbxPrintProfile resolved = ProfileResolver.resolve(base.get(), profile);
			ProfileValidator.ValidationResult result = ProfileValidator.validate(resolved);
			if (!result.isValid())
				throw new IOException("Profile '" + profile.getHeadType() + "/" + profile.getId()
						+ "' failed validation: " + String.join("; ", result.errors()));
		}

		if (project.getSettingOverrides().isEmpty())
			return;

		Optional<RbxPrintProfile> effective = ProjectProfileCatalog.resolveSelected(profileLibrary, project, project.getSelectedProfile());
		if (effective.isEmpty())
			return;

		ProfileValidator.ValidationResult result = ProfileValidator.validate(effective.get());
		if (!result.isValid())
			throw new IOException("Setting overrides on profile '" + effective.get().getHeadType() + "/"
					+ effective.get().getId() + "' failed validation: " + String.join("; ", result.errors()));
	}

	/**
	 * Build the project metadata object from the given project.
	 *
	 * @param project the project to extract metadata from
	 * @return a ProjectMetadata instance populated with data from the project
	 */
	private ProjectMetadata buildMetadata(IProject project) {
		return new ProjectMetadata(
				RbxprojFile.CURRENT_VERSION,
				project.getProjectName(),
				Instant.now().toString(),
				project.getPrinterModelId(),
				project.getSelectedProfile(),
				project.getRecommendedMaterials(),
				project.getSettingOverrides());
	}

	/**
	 * Build the nested placement tree from the given project.
	 *
	 * @param project        the project to extract placements from
	 * @param modelToZipPath mapping of leaf models to their stored ZIP paths, from {@link #writeModels}
	 * @return a PlacementsData instance populated with data from the project
	 */
	private PlacementsData buildPlacementsData(IProject project, IdentityHashMap<IProjectModel, String> modelToZipPath) {
		List<PlacementNode> roots = new ArrayList<>();
		for (IProjectModel model : project.getTopLevelModels()) {
			PlacementNode node = buildNode(model, modelToZipPath);
			if (node != null)
				roots.add(node);
		}
		return new PlacementsData(roots);
	}

	/** @return {@code null} if {@code node} is a leaf with no stored file (skipped by {@link #writeModels}) */
	private PlacementNode buildNode(IProjectModel node, IdentityHashMap<IProjectModel, String> modelToZipPath) {
		List<IProjectModel> children = node.getChildren();
		if (children.isEmpty()) {
			String zipPath = modelToZipPath.get(node);
			if (zipPath == null)
				return null;
			ModelOriginal original = node.getOriginal();
			// An original that could not be stored is left out: a path to nothing helps no reader.
			boolean stored = original != null && original.entryPath() != null;
			return new ModelPlacementNode(zipPath, node.getModelName(), node.getExtruder(), node.getTransform(),
					stored ? original.entryPath() : null, stored ? original.part() : null);
		}

		List<PlacementNode> childNodes = new ArrayList<>();
		for (IProjectModel child : children) {
			PlacementNode childNode = buildNode(child, modelToZipPath);
			if (childNode != null)
				childNodes.add(childNode);
		}
		return new GroupPlacementNode(node.getModelName(), node.getTransform(), childNodes,
				node.getGroupOrigin() == GroupOrigin.USER ? GroupOrigin.USER : null,
				node.isLocked() ? Boolean.TRUE : null);
	}

	private static String sha256(Path file) throws IOException {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			try (InputStream is = Files.newInputStream(file)) {
				byte[] buffer = new byte[8192];
				int read;
				while ((read = is.read(buffer)) != -1) {
					digest.update(buffer, 0, read);
				}
			}
			return HexFormat.of().formatHex(digest.digest());
		}
		catch (NoSuchAlgorithmException e) {
			throw new RuntimeException("SHA-256 unavailable", e);
		}
	}
}
