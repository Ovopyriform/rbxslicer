package org.rbxslicer.browser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.Comparator;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.mesh.MeshBounds;
import org.rbxslicer.mesh.MeshSeparator;
import org.rbxslicer.mesh.MeshTransform;
import org.rbxslicer.mesh.ObjMeshReader;
import org.rbxslicer.mesh.StlMeshReader;
import org.rbxslicer.mesh.StlMeshWriter;
import org.rbxslicer.mesh.TriangleMesh;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.PrintingPreferences;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.state.ReelState;
import org.rbxslicer.printprofile.PrintProfileEntry;
import org.rbxslicer.printhead.HeadType;
import org.rbxslicer.printhead.Nozzle;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.printprofile.ProfileValidator;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.project.ProjectProfileCatalog;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectFactory;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.api.IProjectReader;
import org.rbxslicer.project.data.GcodeMaterialRecord;
import org.rbxslicer.project.data.GcodeSettingsData;
import org.rbxslicer.project.data.ModelTransformData;
import org.rbxslicer.project.data.ProfileRef;
import org.rbxslicer.project.manager.ProjectManager;
import org.rbxslicer.project.manager.ProjectSummary;

import org.rbxslicer.workflow.PrintContext;
import org.rbxslicer.workflow.SliceJob;
import org.rbxslicer.workflow.SliceOutcome;
import org.rbxslicer.workflow.SlicePhase;
import org.rbxslicer.workflow.SliceWorkflow;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Bridges {@link ProjectManager} to the JS layer for the printers panel's projects section — the
 * {@code ProjectManager} counterpart of {@link PrinterPanelCoordinator}, and the only class in
 * this module that touches it. Its project list always follows
 * {@link PrinterPanelCoordinator}'s active selection ({@link #start()} subscribes to
 * {@link PrinterPanelCoordinator#addActivePrinterListener}), so nothing else needs to know
 * which printer is selected to keep this section in sync.
 *
 * <p><b>Open vs. active.</b> {@code ProjectManager} distinguishes a project that's merely
 * <i>open</i> (a registered {@code ProjectSummary} — {@link #createProject}/{@link #openProject}
 * both register one) from a printer's one <i>active</i> project (a fully loaded {@code IProject}
 * — see {@link ProjectManager}'s own "Open vs. active" Javadoc). {@link #createProject}/
 * {@link #openProject} both activate the project they add; {@link #setActiveProject} is how a
 * row click activates a different already-open one.
 *
 * <p><b>"Close" means "forget."</b> {@link #closeProject} removes a list entry and never touches
 * the {@code .rbxproj} file on disk — matching {@code CMD_CLOSE_LIBRARY}'s convention for model
 * libraries, not the design source's "close an open editor tab."
 *
 * <p><b>Eject teardown.</b> {@link PrinterPanelCoordinator#addActivePrinterListener} only fires
 * for the panel's own selection — ejecting a printer that isn't currently active never touches it,
 * yet that printer's active project (if any) still needs to be closed. {@link #start()} also
 * subscribes {@link #onPrinterSetChanged} directly to {@link PrinterSubsystem}'s own printer-set
 * change (the same source {@link PrinterPanelCoordinator} itself listens to) to catch that case.
 *
 * <p><b>Print profile.</b> The Prepare view's Quality picker edits the active project's
 * {@link IProject#getSelectedProfile()}, offering the profiles for the active printer's fitted
 * head ({@link ProjectProfileCatalog#forHead}). Every {@link #pushProjects} first reconciles that
 * selection against the fitted head ({@link #reconcileSelectedProfile}: keep the same id if the
 * head has it, else {@code normal}, else the first option) and saves the project if it changed;
 * a head swap is detected from the active printer's state ticks and pushes the same way.
 *
 * <p><b>Print setting overrides.</b> The Print settings panel's per-setting edits are the active
 * project's {@link IProject#getSettingOverrides()} — a sparse map layered over the selected
 * profile (see {@link PrintSettings} for the whitelist and {@link #setPrintSettings}). They are
 * head- and profile-specific, so picking another profile or a head swap clears them.
 *
 * <p><b>Models.</b> {@link #addModelFromFile} adds a mesh file to the active project, centred on
 * the printer's print volume and resting on the bed, and saves the archive. The push carries
 * {@code projectModels}: one entry per top-level <i>leaf</i> of the active project with its
 * placement and an {@code app://project-mesh/} URL (content-addressed by archive entry path, so
 * the UI can cache geometry by URL). Top-level groups are skipped — nothing in rbxslicer creates
 * them yet, and composing group transforms is out of scope.
 *
 * <p><b>Slicing.</b> {@link #slice} runs {@link SliceWorkflow} on {@link #projectIo} — the
 * workflow rewrites the {@code .rbxproj} itself and must be serialised against every other save
 * of it, which is exactly what that thread already does. Only one slice runs at a time; its
 * progress reaches the UI as the push's {@code slice} field ({@code null} when idle). Safety
 * features follow {@link PrintingPreferences#isSafetyFeaturesEnabled()}
 * ({@link PrintContext#safetyFeaturesRequired()}).
 *
 * <p><b>Threading.</b> Code on {@link #projectIo} must never call back into
 * {@link PrinterPanelCoordinator}: its {@code synchronized} {@code selectPrinter} runs the
 * active-printer listeners (→ {@link #pushProjects}) while holding its monitor, so the active
 * printer is resolved on the calling thread and passed in. {@link ProjectManager} documents itself as not thread-safe ("call from a
 * single thread"). This class serialises every call into it onto its own dedicated
 * {@code project-io} thread (see {@link #projectIo}) — the same pattern {@code AppBridge} uses
 * for {@code MaterialLibraryManager}/{@code ModelLibraryManager} — rather than relying on every
 * caller to already be on some particular thread: {@link #pushProjects} is called both from
 * {@code AppBridge}'s {@code printer-io} thread (via {@link #closeProject}) and, via
 * {@link #onActivePrinterChanged}, synchronously on whatever thread
 * {@link PrinterPanelCoordinator}'s active-printer selection changed on — which is not always
 * {@code printer-io} (e.g. a background {@code PrinterState} poll reconciling an ejected
 * selection).
 */
@Singleton
public class ProjectCoordinator extends APushCoordinator
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final ObjectMapper MAPPER = new ObjectMapper();

	/** Uniform scale bounds for {@link #setModelScale} (10%–1000%, matching the model toolbar). */
	private static final double MIN_MODEL_SCALE = 0.1;
	private static final double MAX_MODEL_SCALE = 10.0;

	/**
	 * The most separate pieces an import is split into. A mesh with more is almost certainly an
	 * unwelded "every triangle loose" export, not a set of parts anyone wants to pick one by one,
	 * so it stays a single model.
	 */
	static final int MAX_GROUP_PARTS = 64;

	private final ProjectManager projectManager;
	private final PrinterPanelCoordinator panelCoordinator;
	private final PrinterSubsystem subsystem;
	private final PrintProfileLibraryManager profileLibrary;
	private final IProjectFactory projectFactory;
	private final SliceWorkflow sliceWorkflow;
	private final MaterialLibraryManager materialLibrary;
	private final PrintingPreferences printingPreferences;
	private final IProjectReader projectReader;

	/** The parsed gcode of one project's cached slice, keyed by where and when it was sliced. */
	private record CachedPreview(Path path, String slicedAt, GcodeToolpath toolpath, List<GcodeMaterialRecord> materials)
	{
	}

	/** The last slice parsed for Preview; touched only on {@link #projectIo}. */
	private CachedPreview preview;

	private final AtomicBoolean sliceRunning = new AtomicBoolean();
	private volatile boolean sliceCancelled;

	private final Runnable onActivePrinterChanged = this::pushProjects;
	private final Runnable onPrinterSetChanged = this::reconcileEjectedPrinters;
	private final BiConsumer<RegisteredPrinter, PrinterState> onPrinterState = this::onPrinterState;

	/** The active printer's fitted head type as of the last reconcile ({@code null} = none), so a
	 *  state tick only triggers work when the head actually changed. */
	private volatile String lastHeadType;

	/** Serialises all {@link ProjectManager} reads and writes onto one thread (see class Javadoc's
	 *  "Threading" section). Daemon, so a missed {@link #stop()} can never wedge JVM exit. */
	private final ExecutorService projectIo =
		Executors.newSingleThreadExecutor(r -> {
			Thread t = new Thread(r, "project-io");
			t.setDaemon(true);
			return t;
		});

	@Inject
	public ProjectCoordinator(ProjectManager projectManager, PrinterPanelCoordinator panelCoordinator,
			PrinterSubsystem subsystem, PrintProfileLibraryManager profileLibrary, IProjectFactory projectFactory,
			SliceWorkflow sliceWorkflow, MaterialLibraryManager materialLibrary,
			PrintingPreferences printingPreferences, IProjectReader projectReader)
	{
		this.projectManager = projectManager;
		this.panelCoordinator = panelCoordinator;
		this.subsystem = subsystem;
		this.profileLibrary = profileLibrary;
		this.projectFactory = projectFactory;
		this.sliceWorkflow = sliceWorkflow;
		this.materialLibrary = materialLibrary;
		this.printingPreferences = printingPreferences;
		this.projectReader = projectReader;
	}

	/** Subscribes to the active-printer selection and the printer set itself (see the class
	 *  Javadoc's "Eject teardown" section). Call once, at app startup. */
	public void start()
	{
		panelCoordinator.addActivePrinterListener(onActivePrinterChanged);
		subsystem.addPrinterChangeListener(onPrinterSetChanged);
		panelCoordinator.addPrinterStateListener(onPrinterState);
		LOGGER.info("ProjectCoordinator started");
	}

	/** Unsubscribes and shuts down the {@code project-io} thread. Call on window close. */
	public void stop()
	{
		panelCoordinator.removeActivePrinterListener(onActivePrinterChanged);
		subsystem.removePrinterChangeListener(onPrinterSetChanged);
		panelCoordinator.removePrinterStateListener(onPrinterState);
		projectIo.shutdown();
		LOGGER.info("ProjectCoordinator stopped");
	}

	/** The active printer's project list — {@code []} if none is selected or it has none. Each
	 *  row's own {@code active} flag names the printer's currently loaded project, if any. */
	public ArrayNode projectsArrayJson()
	{
		return panelCoordinator.activePrinter()
				.map(printer -> ProjectJson.projectsArray(projectsForPrinter(printer), activeSummaryFor(printer)))
				.orElseGet(() -> ProjectJson.projectsArray(List.of(), null));
	}

	/** The Quality picker's state for the active printer/project — see
	 *  {@link #printProfilesJsonOnIo}. */
	public ObjectNode printProfilesJson()
	{
		Optional<RegisteredPrinter> active = panelCoordinator.activePrinter();
		return callOnProjectIo(() -> printProfilesJsonOnIo(active));
	}

	/**
	 * Selects a print profile on the active project and saves it. See
	 * {@link BridgeContract#CMD_SET_PRINT_PROFILE}.
	 *
	 * @throws NoSuchElementException   if no printer is active, or it has no active project
	 * @throws IllegalStateException    if no head is fitted
	 * @throws IllegalArgumentException if {@code id} isn't one of the fitted head's profiles
	 */
	public void setPrintProfile(String id)
	{
		RegisteredPrinter printer = panelCoordinator.activePrinter()
				.orElseThrow(() -> new NoSuchElementException("No printer selected"));
		runOnProjectIo(() -> {
			IProject project = projectManager.getActiveProject(printer);
			if (project == null)
				throw new NoSuchElementException("No active project");
			String headType = headTypeOf(printer);
			if (headType == null)
				throw new IllegalStateException("No print head fitted");
			boolean offered = ProjectProfileCatalog.forHead(profileLibrary, project, headType).stream()
					.anyMatch(e -> e.getProfile().getId().equals(id));
			if (!offered)
				throw new IllegalArgumentException("Profile '" + id + "' is not available for head " + headType);
			project.setSelectedProfile(new ProfileRef(headType, id));
			project.setSettingOverrides(Map.of());
			try
			{
				saveIfPersisted(project);
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
		});
		pushProjects();
	}

	/**
	 * Sets or clears overrides of the selected print profile's settings on the active project and
	 * saves. See {@link BridgeContract#CMD_SET_PRINT_SETTINGS}. A {@code null} value clears that
	 * override; a value equal to the profile's own is dropped rather than stored, so an override
	 * always means "differs from the profile". All-or-nothing: on any failure the project is left
	 * as it was.
	 *
	 * @throws NoSuchElementException   if no printer is active, or it has no active project
	 * @throws IllegalStateException    if no head is fitted or the selected profile can't be resolved
	 * @throws IllegalArgumentException if a key isn't overridable, a value is out of range, or the
	 *                                  profile with the overrides applied fails validation
	 */
	public void setPrintSettings(Map<String, Object> changes)
	{
		RegisteredPrinter printer = panelCoordinator.activePrinter()
				.orElseThrow(() -> new NoSuchElementException("No printer selected"));
		runOnProjectIo(() -> {
			IProject project = projectManager.getActiveProject(printer);
			if (project == null)
				throw new NoSuchElementException("No active project");
			if (headTypeOf(printer) == null)
				throw new IllegalStateException("No print head fitted");
			RbxPrintProfile profile = ProjectProfileCatalog
					.resolveSelectedIgnoringOverrides(profileLibrary, project, project.getSelectedProfile())
					.orElseThrow(() -> new IllegalStateException("No print profile selected"));

			Map<String, Object> previous = project.getSettingOverrides();
			Map<String, Object> updated = new LinkedHashMap<>(previous);
			for (Map.Entry<String, Object> change : changes.entrySet())
			{
				String key = change.getKey();
				if (change.getValue() == null)
				{
					PrintSettings.requireKnown(key);
					updated.remove(key);
					continue;
				}
				Object value = PrintSettings.normalise(key, change.getValue());
				if (PrintSettings.sameValue(value, PrintSettings.valueOf(profile, key)))
					updated.remove(key);
				else
					updated.put(key, value);
			}
			PrintSettings.syncBrimLines(profile, changes, updated);
			PrintSettings.syncWallNozzle(profile, changes, updated);
			PrintSettings.syncWallLineWidth(profile, changes, updated, nozzleDiametersOf(printer));

			ProfileValidator.ValidationResult validation =
				ProfileValidator.validate(ProjectProfileCatalog.applyOverrides(profile, updated));
			if (!validation.isValid())
				throw new IllegalArgumentException("Settings rejected: " + String.join("; ", validation.errors()));

			project.setSettingOverrides(updated);
			try
			{
				saveIfPersisted(project);
			}
			catch (IOException e)
			{
				project.setSettingOverrides(previous);
				throw new UncheckedIOException(e);
			}
		});
		pushProjects();
	}

	/**
	 * Assigns a top-level model of the active project to an extruder and saves. See
	 * {@link BridgeContract#CMD_SET_PROJECT_MODEL_EXTRUDER}.
	 *
	 * @throws NoSuchElementException   if no printer/project is active or {@code index} is not a model
	 * @throws IllegalArgumentException if {@code extruder} is not 0 or 1
	 */
	public void setModelExtruder(int index, int extruder)
	{
		setModelExtruder(index, null, extruder);
	}

	/**
	 * As {@link #setModelExtruder(int, int)}, but {@code part} (when not {@code null}) names one part
	 * of the top-level group at {@code index}. With no {@code part}, a group has every one of its
	 * parts assigned.
	 *
	 * @throws NoSuchElementException   if no printer/project is active, or {@code index}/{@code part}
	 *                                  is not a model/part
	 * @throws IllegalArgumentException if {@code extruder} is not 0 or 1
	 */
	public void setModelExtruder(int index, Integer part, int extruder)
	{
		if (extruder != 0 && extruder != 1)
			throw new IllegalArgumentException("extruder must be 0 or 1");
		Optional<RegisteredPrinter> active = panelCoordinator.activePrinter();
		runOnProjectIo(() -> {
			IProject project = active.map(projectManager::getActiveProject).orElse(null);
			IProjectModel model = topLevelModel(active, index);
			if (part != null)
				partOf(model, part).setExtruder(extruder);
			else if (model.getChildren().isEmpty())
				model.setExtruder(extruder);
			else
				for (IProjectModel child : model.getChildren())
					child.setExtruder(extruder);
			saveQuietly(project);
		});
		pushProjects();
	}

	/**
	 * Removes a top-level model from the active project and saves. Later models' indices shift down
	 * by one. The model's stored mesh stays in the archive ({@code RbxprojWriter#write} never prunes
	 * it). See {@link BridgeContract#CMD_REMOVE_PROJECT_MODEL}.
	 *
	 * @throws NoSuchElementException if no printer/project is active or {@code index} is not a model
	 */
	public void removeModel(int index)
	{
		removeModel(index, null);
	}

	/**
	 * As {@link #removeModel(int)}, but {@code part} (when not {@code null}) names one part of the
	 * top-level group at {@code index} to remove instead of the whole group. A group left with no
	 * parts is removed; one left with a single untransformed part is replaced by that part, standing
	 * where the group stood, so the project doesn't keep a group of one.
	 *
	 * @throws NoSuchElementException if no printer/project is active, or {@code index}/{@code part}
	 *                                is not a model/part
	 */
	public void removeModel(int index, Integer part)
	{
		Optional<RegisteredPrinter> active = panelCoordinator.activePrinter();
		runOnProjectIo(() -> {
			IProject project = active.map(projectManager::getActiveProject).orElse(null);
			IProjectModel model = topLevelModel(active, index);
			if (part == null)
				project.getTopLevelModels().remove(model);
			else
				removePart(project.getTopLevelModels(), index, model, part);
			saveQuietly(project);
		});
		pushProjects();
	}

	private static IProjectModel partOf(IProjectModel group, int part)
	{
		List<IProjectModel> parts = group.getChildren();
		if (part < 0 || part >= parts.size())
			throw new NoSuchElementException("Unknown part: " + part);
		return parts.get(part);
	}

	private static void removePart(List<IProjectModel> topLevel, int index, IProjectModel group, int part)
	{
		IProjectModel removed = partOf(group, part);
		List<IProjectModel> parts = group.getChildren();
		parts.remove(removed);
		if (parts.isEmpty())
		{
			topLevel.remove(group);
			return;
		}
		if (parts.size() > 1)
			return;
		IProjectModel last = parts.get(0);
		if (!last.getChildren().isEmpty() || !isIdentity(last.getTransform()))
			return;
		last.applyTransform(group.getTransform()); // the group's placement becomes the survivor's own
		topLevel.set(index, last);
	}

	private static boolean isIdentity(ModelTransformData t)
	{
		return t.x == 0 && t.y == 0 && t.z == 0 && t.xScale == 1 && t.yScale == 1 && t.zScale == 1
				&& t.rotationTurn == 0 && t.rotationLean == 0 && t.rotationTwist == 0;
	}

	/**
	 * Uniformly rescales a top-level model of the active project and saves. The world-space
	 * bottom-centre of the placed model (centre x/y, min z) stays where it was, so a model resting
	 * on the bed keeps resting on it — unless the larger model would then poke out of the build
	 * volume, in which case it is shifted back inside (see {@link #fitToVolume}).
	 * See {@link BridgeContract#CMD_SET_PROJECT_MODEL_SCALE}.
	 *
	 * @throws NoSuchElementException   if no printer/project is active or {@code index} is not a model
	 * @throws IllegalArgumentException if {@code scale} is outside 0.1–10, or the model has no mesh to anchor on
	 */
	public void setModelScale(int index, double scale)
	{
		if (!(scale >= MIN_MODEL_SCALE && scale <= MAX_MODEL_SCALE))
			throw new IllegalArgumentException("scale must be between " + MIN_MODEL_SCALE + " and " + MAX_MODEL_SCALE);
		Optional<RegisteredPrinter> active = panelCoordinator.activePrinter();
		double[] volume = active.map(ProjectCoordinator::buildVolume).orElse(null);
		runOnProjectIo(() -> {
			IProject project = active.map(projectManager::getActiveProject).orElse(null);
			IProjectModel model = topLevelModel(active, index);
			requireStored(model, "scaled");

			ModelTransformData old = model.getTransform();
			ModelTransformData scaled = new ModelTransformData(old.x, old.y, old.z, scale, scale, scale,
					old.rotationTurn, old.rotationLean, old.rotationTwist);
			MeshBounds before = placedBounds(model, old);
			MeshBounds after = placedBounds(model, scaled);
			double[] at = fitToVolume(after, bottomCentreX(before), bottomCentreY(before), before.minZ(), volume);
			model.applyTransform(new ModelTransformData(
					old.x + at[0] - bottomCentreX(after),
					old.y + at[1] - bottomCentreY(after),
					old.z + at[2] - after.minZ(),
					scale, scale, scale, old.rotationTurn, old.rotationLean, old.rotationTwist));
			saveQuietly(project);
		});
		pushProjects();
	}

	/**
	 * Places and orients a top-level model of the active project and saves. The model keeps its
	 * scale; its world bounding-box bottom-centre (centre x, centre y, min z) lands on
	 * {@code (x, y, z)}, moved the least needed to keep the whole box inside the printer's build
	 * volume (see {@link #fitToVolume}). See {@link BridgeContract#CMD_SET_PROJECT_MODEL_PLACEMENT}.
	 *
	 * @throws NoSuchElementException   if no printer/project is active or {@code index} is not a model
	 * @throws IllegalArgumentException if a value is not finite, {@code z < 0}, an angle is outside
	 *                                  -180–180, or the model has no mesh to anchor on
	 */
	public void setModelPlacement(int index, double x, double y, double z, double turn, double lean, double twist)
	{
		for (double v : new double[] { x, y, z, turn, lean, twist })
			if (!Double.isFinite(v))
				throw new IllegalArgumentException("placement values must be finite");
		if (z < 0)
			throw new IllegalArgumentException("z must not be below the bed");
		for (double angle : new double[] { turn, lean, twist })
			if (angle < -180 || angle > 180)
				throw new IllegalArgumentException("angles must be between -180 and 180");
		Optional<RegisteredPrinter> active = panelCoordinator.activePrinter();
		double[] volume = active.map(ProjectCoordinator::buildVolume).orElse(null);
		runOnProjectIo(() -> {
			IProject project = active.map(projectManager::getActiveProject).orElse(null);
			IProjectModel model = topLevelModel(active, index);
			requireStored(model, "placed");

			ModelTransformData old = model.getTransform();
			ModelTransformData turned = new ModelTransformData(old.x, old.y, old.z, old.xScale, old.yScale, old.zScale,
					turn, lean, twist);
			MeshBounds b = placedBounds(model, turned);
			double[] at = fitToVolume(b, x, y, z, volume);
			model.applyTransform(new ModelTransformData(
					old.x + at[0] - bottomCentreX(b),
					old.y + at[1] - bottomCentreY(b),
					old.z + at[2] - b.minZ(),
					old.xScale, old.yScale, old.zScale, turn, lean, twist));
			saveQuietly(project);
		});
		pushProjects();
	}

	/**
	 * Throws unless {@code model} is something with a mesh to anchor on: a leaf stored in the archive,
	 * or a group (one level — import never nests) whose parts all are.
	 */
	private static void requireStored(IProjectModel model, String action)
	{
		List<IProjectModel> leaves = model.getChildren().isEmpty() ? List.of(model) : model.getChildren();
		for (IProjectModel leaf : leaves)
			if (leaf.getRbxprojEntryPath() == null || !leaf.getChildren().isEmpty())
				throw new IllegalArgumentException("Model '" + model.getModelName() + "' cannot be " + action);
	}

	/**
	 * The world bounds {@code node} would have if placed with {@code nodeTransform} — for a leaf,
	 * its mesh under that transform; for a group, the union of every part's mesh under the part's
	 * own transform and then the group's, the same composition order slicing uses
	 * ({@code CuraSettingsAssembler#collectMeshes}). Callers pass {@link #requireStored}-checked nodes.
	 */
	private static MeshBounds placedBounds(IProjectModel node, ModelTransformData nodeTransform)
	{
		if (node.getChildren().isEmpty())
			return MeshBounds.of(MeshTransform.apply(readLeafMesh(node), nodeTransform).vertices());

		float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
		float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
		for (IProjectModel part : node.getChildren())
		{
			TriangleMesh inGroup = MeshTransform.apply(readLeafMesh(part), part.getTransform());
			MeshBounds b = MeshBounds.of(MeshTransform.apply(inGroup, nodeTransform).vertices());
			minX = Math.min(minX, b.minX());
			minY = Math.min(minY, b.minY());
			minZ = Math.min(minZ, b.minZ());
			maxX = Math.max(maxX, b.maxX());
			maxY = Math.max(maxY, b.maxY());
			maxZ = Math.max(maxZ, b.maxZ());
		}
		return new MeshBounds(minX, minY, minZ, maxX, maxY, maxZ);
	}

	/** A leaf's untransformed mesh, read from its stored archive entry. */
	private static TriangleMesh readLeafMesh(IProjectModel leaf)
	{
		try (InputStream in = leaf.openContent())
		{
			return readMesh(leaf.getModelName(), leaf.getRbxprojEntryPath(), in);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * The volume the active printer's models may occupy {@code {width, depth, height}} in mm — the
	 * print volume less the fitted head's Z reduction, see {@link PrinterJson#buildVolume} — or
	 * {@code null} when it isn't known.
	 */
	private static double[] buildVolume(RegisteredPrinter printer)
	{
		return PrinterJson.buildVolume(printer);
	}

	/**
	 * The bottom-centre {@code (x, y, z)} moved the least needed to keep {@code box} (the model's
	 * world bounds, wherever they currently sit) inside {@code [0,w] × [0,d] × [0,h]}. {@code x}/{@code y}
	 * are the box centre and {@code z} its floor. An axis the model is longer than the volume can't
	 * be fitted, so it is locked centred ({@code x}/{@code y}) or on the bed ({@code z}). The input is
	 * returned unchanged when {@code volume} is {@code null}. Mirrors {@code fitToVolume} in the UI's
	 * {@code transform-handles.js}.
	 */
	static double[] fitToVolume(MeshBounds box, double x, double y, double z, double[] volume)
	{
		if (volume == null)
			return new double[] { x, y, z };
		return new double[] {
				fitAxis(x, box.maxX() - box.minX(), volume[0], true),
				fitAxis(y, box.maxY() - box.minY(), volume[1], true),
				fitAxis(z, box.maxZ() - box.minZ(), volume[2], false) };
	}

	private static double fitAxis(double v, double size, double limit, boolean centred)
	{
		if (size > limit)
			return centred ? limit / 2.0 : 0.0;
		double lo = centred ? size / 2.0 : 0.0;
		double hi = centred ? limit - size / 2.0 : limit - size;
		return Math.min(Math.max(v, lo), hi);
	}

	private static double bottomCentreX(MeshBounds b)
	{
		return (b.minX() + b.maxX()) / 2.0;
	}

	private static double bottomCentreY(MeshBounds b)
	{
		return (b.minY() + b.maxY()) / 2.0;
	}

	/** Saves in place if the project has a path; an {@link IOException} becomes unchecked for {@code runOnProjectIo}. */
	private void saveQuietly(IProject project)
	{
		try
		{
			saveIfPersisted(project);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Slices the active printer's active project in the background. See
	 * {@link BridgeContract#CMD_SLICE_PROJECT}. The returned future completes with the workflow's
	 * outcome (a failed slice is an outcome, not an exception); precondition failures complete it
	 * exceptionally with the exception types below.
	 *
	 * @throws NoSuchElementException (synchronously, or via the future) if no printer is active, or
	 *         it has no active project
	 * @throws IllegalStateException  (synchronously, or via the future) if a slice is already
	 *         running, the project was never saved or has no models, or the printer has no
	 *         resolved head/definition
	 */
	public CompletableFuture<SliceOutcome> slice()
	{
		RegisteredPrinter printer = panelCoordinator.activePrinter()
				.orElseThrow(() -> new NoSuchElementException("No printer selected"));
		if (!sliceRunning.compareAndSet(false, true))
			throw new IllegalStateException("A slice is already running");
		sliceCancelled = false;

		CompletableFuture<SliceOutcome> result = new CompletableFuture<>();
		try
		{
			projectIo.execute(() -> {
				SliceOutcome outcome = null;
				Throwable failure = null;
				try
				{
					outcome = sliceOnIo(printer);
				}
				catch (Throwable t)
				{
					failure = t;
				}
				finally
				{
					sliceRunning.set(false);
					push(reconcileAndBuildPatch(Optional.of(printer)));
					push("{\"slice\":null}");
				}
				// Complete last: a caller woken by the future sees the slice already idle (and may start another).
				if (failure != null)
					result.completeExceptionally(failure);
				else
					result.complete(outcome);
			});
		}
		catch (RejectedExecutionException e)
		{
			sliceRunning.set(false);
			throw new IllegalStateException("Shutting down", e);
		}
		return result;
	}

	/**
	 * Whether the active project has a cached slice and whether it is out of date: {@code null}
	 * (JSON) when there is none, else {@code {slicedAt, stale}}. See
	 * {@link BridgeContract#CMD_GET_SLICE_PREVIEW}.
	 */
	public JsonNode sliceStatusJson()
	{
		Optional<RegisteredPrinter> active = panelCoordinator.activePrinter();
		return callOnProjectIo(() -> sliceStatusJsonOnIo(active));
	}

	/** Must run on {@link #projectIo}. */
	private JsonNode sliceStatusJsonOnIo(Optional<RegisteredPrinter> active)
	{
		IProject project = active.map(projectManager::getActiveProject).orElse(null);
		if (project == null || project.getProjectPath() == null)
			return MAPPER.nullNode();
		Optional<GcodeSettingsData> cached = projectReader.readGcodeSettings(project.getProjectPath());
		if (cached.isEmpty())
			return MAPPER.nullNode();

		boolean stale;
		try
		{
			PrintContext context = PrintContext.fromRegisteredPrinter(active.get(), materialLibrary,
					printingPreferences.isSafetyFeaturesEnabled());
			stale = sliceWorkflow.isStale(project, project.getProjectPath(), context);
		}
		catch (IllegalStateException e)
		{
			// no head or definition to judge against right now — the cache can't be vouched for
			stale = true;
		}
		ObjectNode status = MAPPER.createObjectNode();
		status.put("slicedAt", cached.get().slicedAt());
		status.put("stale", stale);
		return status;
	}

	/**
	 * The active project's cached slice as the Preview screen's summary — see
	 * {@link SlicePreviewJson}. Parses the gcode once per slice; the binary buffers are then served
	 * from the same parse by {@link #readSlicePreviewBuffer}.
	 *
	 * @throws NoSuchElementException if no printer is active, it has no saved active project, or
	 *         that project has no cached slice
	 */
	public ObjectNode slicePreviewJson()
	{
		Optional<RegisteredPrinter> active = panelCoordinator.activePrinter();
		return callOnProjectIo(() -> {
			CachedPreview cached = previewOnIo(active);
			return SlicePreviewJson.of(cached.toolpath(), cached.materials(), cached.slicedAt());
		});
	}

	/**
	 * One of {@link SlicePreviewResourceHandler#EXTRUSIONS}/{@link SlicePreviewResourceHandler#TRAVELS}/
	 * {@link SlicePreviewResourceHandler#TIMELINE} as packed little-endian float32, or {@code null} if the active project has no cached slice.
	 */
	public byte[] readSlicePreviewBuffer(String name)
	{
		Optional<RegisteredPrinter> active = panelCoordinator.activePrinter();
		return callOnProjectIo(() -> {
			CachedPreview cached;
			try
			{
				cached = previewOnIo(active);
			}
			catch (NoSuchElementException e)
			{
				return null;
			}
			float[] buffer = switch (name)
			{
				case SlicePreviewResourceHandler.EXTRUSIONS -> cached.toolpath().extrusions();
				case SlicePreviewResourceHandler.TIMELINE -> cached.toolpath().timeline();
				default -> cached.toolpath().travels();
			};
			return MeshBuffer.toLittleEndianFloat32(buffer);
		});
	}

	/** The parsed cached slice of the active project, re-parsed only when it was re-sliced. Must run on {@link #projectIo}. */
	private CachedPreview previewOnIo(Optional<RegisteredPrinter> active)
	{
		IProject project = active.map(projectManager::getActiveProject).orElse(null);
		if (project == null || project.getProjectPath() == null)
			throw new NoSuchElementException("No saved active project");
		Path path = project.getProjectPath();
		GcodeSettingsData settings = projectReader.readGcodeSettings(path)
				.orElseThrow(() -> new NoSuchElementException("This project has not been sliced"));

		CachedPreview cached = preview;
		if (cached != null && cached.path().equals(path) && cached.slicedAt().equals(settings.slicedAt()))
			return cached;

		Path gcode = projectReader.readGcode(path)
				.orElseThrow(() -> new NoSuchElementException("This project has not been sliced"));
		try (BufferedReader reader = Files.newBufferedReader(gcode))
		{
			GcodeToolpath toolpath = GcodeToolpath.parse(reader);
			List<GcodeMaterialRecord> materials = settings.materials() == null ? List.of() : settings.materials();
			cached = new CachedPreview(path, settings.slicedAt(), toolpath, materials);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		finally
		{
			try
			{
				Files.deleteIfExists(gcode);
			}
			catch (IOException e)
			{
				LOGGER.warn("Could not delete extracted gcode {}", gcode, e);
			}
		}
		preview = cached;
		return cached;
	}

	/** Asks a running {@link #slice} to stop at its next checkpoint; a no-op when idle. */
	public void cancelSlice()
	{
		sliceCancelled = true;
	}

	/** Must run on {@link #projectIo}. */
	private SliceOutcome sliceOnIo(RegisteredPrinter printer) throws IOException
	{
		IProject project = projectManager.getActiveProject(printer);
		if (project == null)
			throw new NoSuchElementException("No active project");
		if (project.getProjectPath() == null)
			throw new IllegalStateException("Save the project before slicing");
		if (project.getTopLevelModels().isEmpty())
			throw new IllegalStateException("Add a model before slicing");

		PrintContext context = PrintContext.fromRegisteredPrinter(printer, materialLibrary,
				printingPreferences.isSafetyFeaturesEnabled());
		Path workDir = Files.createTempDirectory("rbxslicer-slice");
		int[] lastPercent = { -1 };
		try
		{
			return sliceWorkflow.run(new SliceJob(project, project.getProjectPath(), context, workDir, false),
					() -> sliceCancelled,
					fraction -> {
						int percent = (int) Math.round(fraction * 100);
						if (percent == lastPercent[0])
							return;
						lastPercent[0] = percent;
						pushSliceProgress(fraction);
					});
		}
		finally
		{
			deleteQuietly(workDir);
		}
	}

	private void pushSliceProgress(double fraction)
	{
		SlicePhase phase = fraction < 0.10 ? SlicePhase.PREPARE
				: fraction < 0.60 ? SlicePhase.SLICE
				: fraction < 0.95 ? SlicePhase.POSTPROCESS
				: SlicePhase.WRITE;
		ObjectNode patch = MAPPER.createObjectNode();
		patch.putObject("slice").put("phase", phase.name()).put("progress", fraction);
		push(patch.toString());
	}

	private static void deleteQuietly(Path dir)
	{
		try (Stream<Path> walk = Files.walk(dir))
		{
			walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
		}
		catch (IOException e)
		{
			LOGGER.warn("Could not clean slice work directory {}", dir, e);
		}
	}

	/**
	 * Closes one project on the active printer's list — see the class Javadoc on why "close"
	 * means "forget." If it was the printer's active project, the next entry in the list becomes
	 * active (see {@code ProjectManager#closeProject}).
	 *
	 * @throws NoSuchElementException if no printer is active, or it has no project matching
	 *         {@code path}
	 */
	public void closeProject(String path)
	{
		RegisteredPrinter printer = panelCoordinator.activePrinter()
				.orElseThrow(() -> new NoSuchElementException("No printer selected"));
		ProjectSummary summary = projectsForPrinter(printer).stream()
				.filter(s -> pathMatches(s, path))
				.findFirst()
				.orElseThrow(() -> new NoSuchElementException("Unknown project: " + path));
		runOnProjectIo(() -> projectManager.forgetProject(summary));
		pushProjects();
	}

	/**
	 * Makes one of the active printer's open projects its active (loaded) one — see the class
	 * Javadoc's "Open vs. active" section.
	 *
	 * @throws NoSuchElementException  if no printer is active, or it has no project matching
	 *         {@code path}
	 * @throws IllegalArgumentException if the archive fails to load — the previous active project,
	 *         if any, is left in place
	 */
	public void setActiveProject(String path)
	{
		RegisteredPrinter printer = panelCoordinator.activePrinter()
				.orElseThrow(() -> new NoSuchElementException("No printer selected"));
		ProjectSummary summary = projectsForPrinter(printer).stream()
				.filter(s -> pathMatches(s, path))
				.findFirst()
				.orElseThrow(() -> new NoSuchElementException("Unknown project: " + path));
		runOnProjectIo(() -> projectManager.setActiveProject(printer, summary));
		pushProjects();
	}

	/**
	 * Creates a new project against the active printer, saves it immediately to
	 * {@code targetPath}, and makes it that printer's active project — the "Create new project"
	 * branch of the "Add project" sidebar footer action. See
	 * {@link BridgeContract#CMD_CREATE_PROJECT}.
	 *
	 * @throws NoSuchElementException  if no printer is active
	 * @throws IllegalArgumentException if {@code targetPath} already exists — an existing archive
	 *         is never overwritten, {@link #openProject} is the way to open it
	 */
	public void createProject(Path targetPath, String projectName)
	{
		RegisteredPrinter printer = panelCoordinator.activePrinter()
				.orElseThrow(() -> new NoSuchElementException("No printer selected"));
		if (Files.exists(targetPath))
			throw new IllegalArgumentException("A project already exists at " + targetPath);

		runOnProjectIo(() -> {
			IProject project = projectManager.createProject(printer, projectName);
			project.setPrinterModelId(printer.getDefinition().map(RbxPrinter::getId).orElse(null));
			try
			{
				projectManager.saveProjectAs(project, targetPath, printer);
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
			projectManager.setActiveProject(printer, project);
		});
		pushProjects();
	}

	/**
	 * Registers an existing {@code .rbxproj} archive on the active printer's project list and
	 * makes it that printer's active project — the "Open existing project" branch of the "Add
	 * project" sidebar footer action. See {@link BridgeContract#CMD_OPEN_PROJECT}.
	 *
	 * @throws NoSuchElementException  if no printer is active
	 * @throws IllegalArgumentException if {@code rbxprojPath} isn't a readable {@code .rbxproj},
	 *         or its metadata reads but the full archive fails to load
	 */
	public void openProject(Path rbxprojPath)
	{
		RegisteredPrinter printer = panelCoordinator.activePrinter()
				.orElseThrow(() -> new NoSuchElementException("No printer selected"));
		runOnProjectIo(() -> {
			if (!projectManager.registerExistingProject(rbxprojPath, printer))
				throw new IllegalArgumentException("Not a readable .rbxproj: " + rbxprojPath);

			ProjectSummary summary = projectManager.getProjectsForPrinter(printer).stream()
					.filter(s -> rbxprojPath.equals(s.getPath()))
					.findFirst()
					.orElseThrow(() -> new IllegalStateException("Just-registered project vanished: " + rbxprojPath));
			projectManager.setActiveProject(printer, summary);
		});
		pushProjects();
	}

	/** A model's bytes on disk for re-import elsewhere; {@code temporary} files are the caller's to delete. */
	public record ExportedSource(Path path, boolean temporary) {}

	/** The active project's models as the push's {@code projectModels} array. */
	public ArrayNode projectModelsJson()
	{
		Optional<RegisteredPrinter> active = panelCoordinator.activePrinter();
		return callOnProjectIo(() -> projectModelsJsonOnIo(active));
	}

	/**
	 * Adds a mesh file to the active project, centred on the print volume (resting on the bed,
	 * {@code z = -minZ}) on the first present reel's extruder, and saves the archive. See {@link BridgeContract#CMD_ADD_PROJECT_MODEL_FROM_FILE}.
	 *
	 * <p>A mesh made of several separate pieces (see {@link MeshSeparator}) is added as one group of
	 * parts — one leaf per piece, the group carrying the placement — instead of a single leaf, so the
	 * pieces can be selected and given extruders individually but never move relative to each other.
	 * A mesh with more than {@link #MAX_GROUP_PARTS} pieces stays one model.
	 *
	 * @return the new model's top-level index
	 * @throws NoSuchElementException   if no printer is active, or it has no active project
	 * @throws IllegalStateException    if the project has never been saved
	 * @throws IllegalArgumentException if the file isn't a readable {@code .stl}/{@code .obj}; the
	 *         project is left unchanged
	 */
	public int addModelFromFile(Path source, String displayName)
	{
		RegisteredPrinter printer = panelCoordinator.activePrinter()
				.orElseThrow(() -> new NoSuchElementException("No printer selected"));
		double volumeX = printer.getDefinition().map(RbxPrinter::getPrintVolumeWidthMm).orElse(0).doubleValue();
		double volumeY = printer.getDefinition().map(RbxPrinter::getPrintVolumeDepthMm).orElse(0).doubleValue();
		int index = callOnProjectIo(() -> {
			IProject project = projectManager.getActiveProject(printer);
			if (project == null)
				throw new NoSuchElementException("No active project");
			if (project.getProjectPath() == null)
				throw new IllegalStateException("Save the project before adding models");

			TriangleMesh mesh = readMesh(source);
			MeshBounds bounds = mesh.bounds();
			double cx = (bounds.minX() + bounds.maxX()) / 2.0;
			double cy = (bounds.minY() + bounds.maxY()) / 2.0;
			ModelTransformData centred = new ModelTransformData(volumeX / 2.0 - cx, volumeY / 2.0 - cy, -bounds.minZ(),
					1, 1, 1, 0, 0, 0);
			int extruder = firstPresentReel(printer.getState());

			List<TriangleMesh> pieces = MeshSeparator.separate(mesh);
			if (pieces.size() > MAX_GROUP_PARTS)
				LOGGER.warn("'{}' has {} separate pieces (more than {}) — importing it as one model", displayName,
						pieces.size(), MAX_GROUP_PARTS);

			Path partsDirectory = null;
			try
			{
				IProjectModel model;
				if (pieces.size() < 2 || pieces.size() > MAX_GROUP_PARTS)
				{
					model = projectFactory.createModel(source, displayName);
					model.setExtruder(extruder);
					model.applyTransform(centred);
				}
				else
				{
					partsDirectory = Files.createTempDirectory("rbxslicer-parts");
					model = createGroupOfParts(pieces, partsDirectory, displayName, extruder, centred);
				}
				project.addModel(model);
				projectManager.saveProject(project); // records each part's archive entry, so the temp files can go
				return project.getTopLevelModels().size() - 1;
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
			finally
			{
				deleteDirectoryQuietly(partsDirectory);
			}
		});
		pushProjects();
		return index;
	}

	/**
	 * A group of one leaf per piece, named {@code "<displayName> N"}. Each piece is written to its
	 * own file in {@code directory} keeping its vertices exactly as they were in the source mesh and
	 * given an identity transform; the group carries {@code placement}. So the group sits exactly
	 * where the unsplit model would have, and nothing can move one part relative to another.
	 */
	private IProjectModel createGroupOfParts(List<TriangleMesh> pieces, Path directory, String displayName,
			int extruder, ModelTransformData placement) throws IOException
	{
		String fileStem = displayName.replaceAll("[\\\\/:*?\"<>|]", "_");
		List<IProjectModel> parts = new ArrayList<>(pieces.size());
		for (int i = 0; i < pieces.size(); i++)
		{
			Path file = directory.resolve(fileStem + " " + (i + 1) + ".stl");
			StlMeshWriter.writeBinary(pieces.get(i), file);
			IProjectModel part = projectFactory.createModel(file, displayName + " " + (i + 1));
			part.setExtruder(extruder);
			parts.add(part);
		}
		IProjectModel group = projectFactory.createGroup(parts, placement);
		group.setModelName(displayName);
		return group;
	}

	private static void deleteDirectoryQuietly(Path directory)
	{
		if (directory == null)
			return;
		try (Stream<Path> files = Files.walk(directory))
		{
			files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
		}
		catch (IOException e)
		{
			LOGGER.warn("Could not remove temporary directory {}", directory, e);
		}
	}

	/**
	 * The extruder a new model defaults to: the first reel physically present (reel 0, else reel 1),
	 * or 0 when there is none, so the viewport keeps its default colour.
	 */
	private static int firstPresentReel(PrinterState state)
	{
		if (state == null)
			return 0;
		if (isPresent(state.getReel0()))
			return 0;
		return isPresent(state.getReel1()) ? 1 : 0;
	}

	private static boolean isPresent(ReelState reel)
	{
		return reel != null && reel.getEepromState() != EEPROMState.NOT_PRESENT;
	}

	/**
	 * A file holding the bytes of the active project's top-level model {@code index}: its original
	 * source if that still exists, else a temporary copy extracted from the archive.
	 *
	 * @throws NoSuchElementException if no printer/project is active or {@code index} is not a model
	 */
	public ExportedSource exportModelSource(int index)
	{
		Optional<RegisteredPrinter> active = panelCoordinator.activePrinter();
		return callOnProjectIo(() -> {
			IProjectModel model = topLevelModel(active, index);
			if (!model.getChildren().isEmpty())
				return exportGroupSource(model);
			Path source = model.getSourcePath();
			if (source != null && Files.isRegularFile(source))
				return new ExportedSource(source, false);
			try
			{
				String entry = model.getRbxprojEntryPath();
				String fileName = entry == null ? model.getModelName() : entry.substring(entry.lastIndexOf('/') + 1);
				fileName = fileName.substring(fileName.indexOf('-') + 1); // drop the "<uuid8>-" prefix
				Path file = Files.createTempDirectory("rbxslicer-export").resolve(fileName);
				try (InputStream in = model.openContent())
				{
					Files.copy(in, file);
				}
				return new ExportedSource(file, true);
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
		});
	}

	/**
	 * A group's parts merged back into one temporary STL, each part under its own transform within
	 * the group (the group's own placement is not applied — like a leaf's export, it is the model's
	 * local geometry).
	 */
	private static ExportedSource exportGroupSource(IProjectModel group)
	{
		requireStored(group, "exported");
		List<float[]> pieces = new ArrayList<>();
		int total = 0;
		for (IProjectModel part : group.getChildren())
		{
			float[] vertices = MeshTransform.apply(readLeafMesh(part), part.getTransform()).vertices();
			pieces.add(vertices);
			total += vertices.length;
		}
		float[] merged = new float[total];
		int at = 0;
		for (float[] vertices : pieces)
		{
			System.arraycopy(vertices, 0, merged, at, vertices.length);
			at += vertices.length;
		}
		try
		{
			Path file = Files.createTempDirectory("rbxslicer-export")
					.resolve(group.getModelName().replaceAll("[\\\\/:*?\"<>|]", "_") + ".stl");
			StlMeshWriter.writeBinary(new TriangleMesh(merged), file);
			return new ExportedSource(file, true);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Packed vertices (local space — the placement rides in {@code projectModels}) of the active
	 * project's leaf stored at {@code entryPath}, or {@code null} if there is none.
	 */
	public byte[] readProjectMesh(String entryPath)
	{
		Optional<RegisteredPrinter> active = panelCoordinator.activePrinter();
		return callOnProjectIo(() -> {
			IProject project = active.map(projectManager::getActiveProject).orElse(null);
			if (project == null)
				return null;
			for (IProjectModel top : project.getTopLevelModels())
				for (IProjectModel leaf : top.getLeafModels())
					if (entryPath.equals(leaf.getRbxprojEntryPath()))
					{
						try (InputStream in = leaf.openContent())
						{
							return MeshBuffer.toLittleEndianFloat32(readMesh(leaf.getModelName(), entryPath, in).vertices());
						}
						catch (IOException e)
						{
							LOGGER.warn("Could not read project mesh {}", entryPath, e);
							return null;
						}
					}
			return null;
		});
	}

	private IProjectModel topLevelModel(Optional<RegisteredPrinter> active, int index)
	{
		IProject project = active.map(projectManager::getActiveProject).orElse(null);
		if (project == null)
			throw new NoSuchElementException("No active project");
		List<IProjectModel> top = project.getTopLevelModels();
		if (index < 0 || index >= top.size())
			throw new NoSuchElementException("Unknown model: " + index);
		return top.get(index);
	}

	/** Parses {@code source} by extension. Must not be given a group. */
	private static TriangleMesh readMesh(Path source)
	{
		try (InputStream in = Files.newInputStream(source))
		{
			return readMesh(source.getFileName().toString(), source.getFileName().toString(), in);
		}
		catch (IOException e)
		{
			throw new IllegalArgumentException("Cannot read " + source.getFileName() + ": " + e.getMessage(), e);
		}
	}

	private static TriangleMesh readMesh(String label, String fileName, InputStream in) throws IOException
	{
		String lower = fileName.toLowerCase(Locale.ROOT);
		try
		{
			if (lower.endsWith(".stl"))
				return StlMeshReader.read(in);
			if (lower.endsWith(".obj"))
				return ObjMeshReader.read(in);
		}
		catch (IOException e)
		{
			throw new IllegalArgumentException("Cannot read " + label + ": " + e.getMessage(), e);
		}
		throw new IllegalArgumentException("Unsupported model format: " + label);
	}

	/** Must run on {@link #projectIo}. */
	private ArrayNode projectModelsJsonOnIo(Optional<RegisteredPrinter> active)
	{
		IProject project = active.map(projectManager::getActiveProject).orElse(null);
		return ProjectJson.projectModelsArray(project == null ? List.of() : project.getTopLevelModels());
	}

	private List<ProjectSummary> projectsForPrinter(RegisteredPrinter printer)
	{
		return callOnProjectIo(() -> projectManager.getProjectsForPrinter(printer));
	}

	private ProjectSummary activeSummaryFor(RegisteredPrinter printer)
	{
		return callOnProjectIo(() -> projectManager.getActiveProjectSummary(printer));
	}

	/** Closes any active project belonging to a printer no longer tracked — see the class
	 *  Javadoc's "Eject teardown" section. */
	private void reconcileEjectedPrinters()
	{
		Set<String> trackedIds = subsystem.registeredPrinters().stream()
				.map(RegisteredPrinter::getIdentity)
				.collect(Collectors.toSet());
		runOnProjectIo(() -> {
			for (String printerId : projectManager.activePrinterIds())
				if (!trackedIds.contains(printerId))
					projectManager.clearActiveProject(printerId);
		});
		pushProjects();
	}

	/** Runs {@code task} on {@link #projectIo} and blocks for its result, unwrapping a thrown
	 *  {@link RuntimeException} (e.g. {@link NoSuchElementException}) so callers' existing
	 *  {@code catch} blocks still see it directly. */
	private <T> T callOnProjectIo(Callable<T> task)
	{
		try
		{
			return projectIo.submit(task).get();
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
		catch (ExecutionException e)
		{
			Throwable cause = e.getCause();
			if (cause instanceof RuntimeException re)
				throw re;
			throw new IllegalStateException(cause);
		}
	}

	private void runOnProjectIo(Runnable task)
	{
		callOnProjectIo(() -> {
			task.run();
			return null;
		});
	}

	private static boolean pathMatches(ProjectSummary summary, String path)
	{
		if (summary.getPath() == null)
			return path == null;
		return summary.getPath().toString().equals(path);
	}

	/** Fires whenever the active printer changes (selection, or an ejected selection's fallback —
	 *  see {@link PrinterDiscoveryCoordinator#addActivePrinterListener}), after
	 *  {@link #closeProject}/{@link #setActiveProject}/{@link #createProject}/{@link #openProject}/
	 *  {@link #setPrintProfile}, and after {@link #reconcileEjectedPrinters} — the only ways this
	 *  section's data can change, since {@link ProjectManager} has no change-listener of its own to
	 *  subscribe to instead. Reconciles the selected print profile against the fitted head first. */
	private void pushProjects()
	{
		Optional<RegisteredPrinter> active = panelCoordinator.activePrinter();
		push(callOnProjectIo(() -> reconcileAndBuildPatch(active)));
	}

	/** Active printer's state tick: re-evaluates only when its fitted head type changed. Never
	 *  blocks the poll thread — the work is queued onto {@link #projectIo}. */
	private void onPrinterState(RegisteredPrinter printer, PrinterState state)
	{
		if (!Objects.equals(printer.getIdentity(), panelCoordinator.activePrinterId()))
			return;
		if (Objects.equals(headTypeOf(printer), lastHeadType))
			return;
		try
		{
			projectIo.execute(() -> push(reconcileAndBuildPatch(Optional.of(printer))));
		}
		catch (RejectedExecutionException e)
		{
			LOGGER.debug("project-io already shut down; ignoring head change");
		}
	}

	/** Must run on {@link #projectIo}. */
	private String reconcileAndBuildPatch(Optional<RegisteredPrinter> active)
	{
		lastHeadType = active.map(this::headTypeOf).orElse(null);
		active.ifPresent(this::reconcileSelectedProfile);

		ObjectNode patch = MAPPER.createObjectNode();
		patch.set("projects", active
				.map(p -> ProjectJson.projectsArray(projectManager.getProjectsForPrinter(p),
						projectManager.getActiveProjectSummary(p)))
				.orElseGet(() -> ProjectJson.projectsArray(List.of(), null)));
		patch.set("printProfiles", printProfilesJsonOnIo(active));
		patch.set("projectModels", projectModelsJsonOnIo(active));
		patch.set("sliceStatus", sliceStatusJsonOnIo(active));
		return patch.toString();
	}

	/**
	 * Keeps the active project's selected profile valid for the fitted head: the same id if the
	 * head has it, else {@code normal}, else its first profile. A no-op without an active project,
	 * a programmed head, or any profiles for it. Must run on {@link #projectIo}.
	 */
	private void reconcileSelectedProfile(RegisteredPrinter printer)
	{
		IProject project = projectManager.getActiveProject(printer);
		String headType = headTypeOf(printer);
		if (project == null || headType == null)
			return;

		List<PrintProfileEntry> options = ProjectProfileCatalog.forHead(profileLibrary, project, headType);
		if (options.isEmpty())
			return;

		ProfileRef current = project.getSelectedProfile();
		String chosen = pickProfileId(options, current == null ? null : current.id());
		if (current != null && headType.equals(current.headType()) && chosen.equals(current.id()))
			return;

		project.setSelectedProfile(new ProfileRef(headType, chosen));
		project.setSettingOverrides(Map.of()); // head- and profile-specific: stale once either changes
		try
		{
			saveIfPersisted(project);
		}
		catch (IOException e)
		{
			LOGGER.warn("Could not save project after re-evaluating its print profile", e);
		}
	}

	private static String pickProfileId(List<PrintProfileEntry> options, String preferredId)
	{
		for (String wanted : new String[] { preferredId, "normal" })
			for (PrintProfileEntry option : options)
				if (option.getProfile().getId().equals(wanted))
					return wanted;
		return options.get(0).getProfile().getId();
	}

	/** Saves in place; a project that has never been saved (no path yet) has nothing to save to. */
	private void saveIfPersisted(IProject project) throws IOException
	{
		if (project.getProjectPath() != null)
			projectManager.saveProject(project);
	}

	/**
	 * {@code { headType, selectedId, options: [{id, name, origin}], unavailable }} where
	 * {@code unavailable} is {@code null} when the picker is usable, else {@code "noPrinter"},
	 * {@code "noProject"}, {@code "noHead"} or {@code "noProfiles"}. With a resolvable selection it
	 * also carries the Print settings panel's {@code settings}, {@code nozzleCount},
	 * {@code wallNozzleDiameter} and {@code wallNozzles} (see {@link #putSettings}). Must run on {@link #projectIo}.
	 */
	private ObjectNode printProfilesJsonOnIo(Optional<RegisteredPrinter> active)
	{
		ObjectNode json = MAPPER.createObjectNode();
		ArrayNode options = json.putArray("options");
		String unavailable;
		if (active.isEmpty())
			unavailable = "noPrinter";
		else
		{
			RegisteredPrinter printer = active.get();
			IProject project = projectManager.getActiveProject(printer);
			String headType = headTypeOf(printer);
			if (project == null)
				unavailable = "noProject";
			else if (headType == null)
				unavailable = "noHead";
			else
			{
				json.put("headType", headType);
				for (PrintProfileEntry entry : ProjectProfileCatalog.forHead(profileLibrary, project, headType))
				{
					RbxPrintProfile profile = entry.getProfile();
					options.addObject()
							.put("id", profile.getId())
							.put("name", profile.getName())
							.put("origin", entry.getOrigin().name());
				}
				ProfileRef selected = project.getSelectedProfile();
				if (selected != null && headType.equals(selected.headType()))
				{
					json.put("selectedId", selected.id());
					putSettings(json, printer, project, selected);
				}
				unavailable = options.isEmpty() ? "noProfiles" : null;
			}
		}
		json.put("unavailable", unavailable);
		return json;
	}

	/**
	 * Adds the Print settings panel's data to {@code json}: {@code settings} (see
	 * {@link PrintSettings#toJson}), the fitted head's {@code nozzleCount}, and
	 * {@code wallNozzleDiameter} — the diameter of the nozzle the profile prints walls with
	 * ({@code wall_extruder_nr}, clamped to the head's nozzles), which the wall line width slider
	 * is relative to. {@code null} when the head's definition isn't known. {@code wallNozzles} lists
	 * every nozzle's diameter, in nozzle order, when the walls' nozzle can be chosen — only a
	 * single-material head with two nozzle sizes on its one extruder — and is empty otherwise. Must
	 * run on {@link #projectIo}.
	 */
	private void putSettings(ObjectNode json, RegisteredPrinter printer, IProject project, ProfileRef selected)
	{
		Optional<RbxPrintProfile> profileOnly =
			ProjectProfileCatalog.resolveSelectedIgnoringOverrides(profileLibrary, project, selected);
		if (profileOnly.isEmpty())
			return;
		RbxPrintProfile effective = ProjectProfileCatalog.applyOverrides(profileOnly.get(), project.getSettingOverrides());
		json.set("settings", PrintSettings.toJson(MAPPER, effective, profileOnly.get()));

		PrinterState state = printer.getState();
		HeadState head = state == null ? null : state.getHead();
		Optional<RbxPrintHead> definition = head == null ? Optional.empty() : head.getHead();
		List<Nozzle> nozzles = definition.map(RbxPrintHead::getNozzles).orElse(List.of());
		json.put("nozzleCount", nozzles.size());
		ArrayNode wallNozzles = json.putArray("wallNozzles");
		if (definition.isPresent() && definition.get().getType() == HeadType.SINGLE_MATERIAL_HEAD && nozzles.size() > 1)
			nozzles.forEach(nozzle -> wallNozzles.add(nozzle.getDiameterMm()));
		if (nozzles.isEmpty())
		{
			json.putNull("wallNozzleDiameter");
			return;
		}
		int wallExtruder = effective.getSettings().get("wall_extruder_nr") instanceof Number n ? n.intValue() : 0;
		json.put("wallNozzleDiameter", nozzles.get(Math.max(0, Math.min(wallExtruder, nozzles.size() - 1))).getDiameterMm());
	}

	/** The fitted head's nozzle diameters in nozzle order; empty when its definition isn't known. */
	private List<Double> nozzleDiametersOf(RegisteredPrinter printer)
	{
		PrinterState state = printer.getState();
		HeadState head = state == null ? null : state.getHead();
		Optional<RbxPrintHead> definition = head == null ? Optional.empty() : head.getHead();
		return definition.map(RbxPrintHead::getNozzles).orElse(List.of()).stream()
				.map(nozzle -> (double) nozzle.getDiameterMm()).toList();
	}

	/** The fitted head's type code, or {@code null} unless a head's EEPROM is programmed. */
	private String headTypeOf(RegisteredPrinter printer)
	{
		PrinterState state = printer.getState();
		HeadState head = state == null ? null : state.getHead();
		if (head == null || head.getEepromState() != EEPROMState.PROGRAMMED)
			return null;
		String code = head.getTypeCode();
		return code == null || code.isBlank() ? null : code;
	}
}
