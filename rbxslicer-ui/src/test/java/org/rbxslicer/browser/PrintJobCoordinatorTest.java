package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.rbxslicer.macro.MacroExpander;
import org.rbxslicer.macro.MacroId;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.MaterialType;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.manager.PrintJobProgress;
import org.rbxslicer.printer.manager.PrintJobRequest;
import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.PrintingPreferences;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.state.ReelState;
import org.rbxslicer.project.data.GcodeMaterialRecord;
import org.rbxslicer.settings.NotificationPreferences.Event;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * What {@link PrintJobCoordinator} asks of {@link PrinterSubsystem} for a project's slice, what it
 * refuses to send, and what the UI is told along the way. The printer, the subsystem and the slice
 * extraction are mocks: the byte-level transfer is {@code PrintJobTest}'s, the extraction
 * {@code ProjectCoordinatorTest}'s.
 */
class PrintJobCoordinatorTest
{
	private static final String JOB_ID = "1234567890123456";
	private static final String IDENTITY = "printer-a";

	private final ProjectCoordinator projectCoordinator = mock(ProjectCoordinator.class);
	private final PrinterPanelCoordinator panelCoordinator = mock(PrinterPanelCoordinator.class);
	private final PrinterSubsystem subsystem = mock(PrinterSubsystem.class);
	private final MaterialLibraryManager materials = mock(MaterialLibraryManager.class);
	private final MacroExpander macros = mock(MacroExpander.class);
	private final PrintingPreferences preferences = mock(PrintingPreferences.class);
	private final NotificationCoordinator notifications = mock(NotificationCoordinator.class);
	private final RegisteredPrinter printer = mock(RegisteredPrinter.class);
	private final PrinterState state = mock(PrinterState.class);

	private final List<String> pushes = new ArrayList<>();
	private PrintJobCoordinator coordinator;
	private BiConsumer<RegisteredPrinter, PrinterState> onPrinterState;

	@TempDir
	Path dir;

	@SuppressWarnings("unchecked")
	@BeforeEach
	void setUp()
	{
		when(printer.getIdentity()).thenReturn(IDENTITY);
		when(printer.getState()).thenReturn(state);
		when(panelCoordinator.activePrinter()).thenReturn(Optional.of(printer));
		when(preferences.isSafetyFeaturesEnabled()).thenReturn(true);
		when(state.isHeadPowerOn()).thenReturn(true);
		when(state.isSdCardPresent()).thenReturn(true);
		when(state.isDoorOpen()).thenReturn(false);
		when(state.isExtruderEPresent()).thenReturn(true);
		when(state.isExtruderDPresent()).thenReturn(false);
		when(state.getReel0()).thenReturn(ReelState.absent(0));
		when(state.getReel1()).thenReturn(ReelState.absent(1));
		when(materials.findById(any())).thenReturn(Optional.empty());

		coordinator = new PrintJobCoordinator(projectCoordinator, panelCoordinator, subsystem, materials, macros, preferences,
				notifications);
		coordinator.setStateSink(pushes::add);
		coordinator.start();

		ArgumentCaptor<BiConsumer<RegisteredPrinter, PrinterState>> captor = ArgumentCaptor.forClass(BiConsumer.class);
		verify(panelCoordinator).addPrinterStateListener(captor.capture());
		onPrinterState = captor.getValue();
	}

	/** Five executable lines: a macro move, placing the head, two extrusions, a post-print move. */
	private static final String GCODE = """
			G28
			;LAYER:0 height:0.300
			G1 F12000 X0 Y0 Z0.3
			G1 F600 X10 Y0 E1.5 ; first wall
			G1 F600 X20 Y0 E1.5 ; second wall
			; Post print gcode
			G0 X200 Y200
			""";

	private ProjectCoordinator.PrintableSlice slice() throws IOException
	{
		return slice(List.of());
	}

	private ProjectCoordinator.PrintableSlice slice(List<GcodeMaterialRecord> sliceMaterials) throws IOException
	{
		return slice(GCODE, sliceMaterials);
	}

	private ProjectCoordinator.PrintableSlice slice(String text, List<GcodeMaterialRecord> sliceMaterials) throws IOException
	{
		Path gcode = Files.writeString(dir.resolve("output.gcode"), text);
		GcodeToolpath toolpath = GcodeToolpath.parse(new BufferedReader(new StringReader(text)));
		return new ProjectCoordinator.PrintableSlice(printer, "My project", gcode, JOB_ID, "{\"printJobID\":\"" + JOB_ID + "\"}",
				13974, 2, toolpath, sliceMaterials, "2026-10-20T10:00:00Z");
	}

	private static RbxMaterial material(float diameterMm, int nozzleC, int firstLayerNozzleC, int bedC, int firstLayerBedC,
			int ambientC)
	{
		RbxMaterial material = mock(RbxMaterial.class);
		when(material.getDiameterMm()).thenReturn(diameterMm);
		when(material.getNozzleTemperatureC()).thenReturn(nozzleC);
		when(material.getFirstLayerNozzleTemperatureC()).thenReturn(firstLayerNozzleC);
		when(material.getBedTemperatureC()).thenReturn(bedC);
		when(material.getFirstLayerBedTemperatureC()).thenReturn(firstLayerBedC);
		when(material.getAmbientTemperatureC()).thenReturn(ambientC);
		return material;
	}

	/** Has {@code startPrintJob} hand back {@code result}, remembering the request and the progress callback. */
	@SuppressWarnings("unchecked")
	private ArgumentCaptor<Consumer<PrintJobProgress>> startReturns(CompletableFuture<Void> result,
			ArgumentCaptor<PrintJobRequest> request)
	{
		ArgumentCaptor<Consumer<PrintJobProgress>> progress = ArgumentCaptor.forClass(Consumer.class);
		when(subsystem.startPrintJob(eq(printer), request.capture(), progress.capture())).thenReturn(result);
		return progress;
	}

	private JsonNode job()
	{
		return coordinator.printJobsJson().get(IDENTITY);
	}

	// -------------------------------------------------------------------------
	// Sending
	// -------------------------------------------------------------------------

	@Test
	void sendToPrinter_asksTheSubsystemToPrintTheSlice_thenShowsTheJobAsPrinting() throws Exception
	{
		ProjectCoordinator.PrintableSlice slice = slice();
		when(projectCoordinator.printableSlice("p1")).thenReturn(slice);
		CompletableFuture<Void> sent = new CompletableFuture<>();
		ArgumentCaptor<PrintJobRequest> request = ArgumentCaptor.forClass(PrintJobRequest.class);
		startReturns(sent, request);

		CompletableFuture<Void> result = coordinator.sendToPrinter("p1");

		assertThat(request.getValue().jobId()).isEqualTo(JOB_ID);
		assertThat(request.getValue().gcodeFile()).isEqualTo(slice.gcode());
		assertThat(request.getValue().statisticsJson()).isEqualTo(slice.statisticsJson());
		assertThat(request.getValue().totalLines()).isEqualTo(2);   // the file's lines, for transfer progress
		assertThat(job().get("phase").asText()).isEqualTo("TRANSFERRING");
		assertThat(job().get("totalLines").asInt()).isEqualTo(13974);   // the statistics' count, for print progress

		sent.complete(null);

		assertThat(result).isCompleted();
		assertThat(job().get("phase").asText()).isEqualTo("PRINTING");
		assertThat(job().get("jobId").asText()).isEqualTo(JOB_ID);
		assertThat(slice.gcode()).as("the extracted copy is kept while the print runs, to follow it").exists();
		assertThat(pushes).last().asString().contains("\"printJobs\"").contains(IDENTITY);
	}

	@Test
	void sendToPrinter_passesTheLoadedFilamentsDiameterToTheNeutraliser() throws Exception
	{
		when(projectCoordinator.printableSlice(null)).thenReturn(slice());
		ReelState reel = new ReelState(0, EEPROMState.PROGRAMMED, "RBX-ABS-RD123", null, "ABS Red", "FF0000", 1000f);
		when(state.getReel0()).thenReturn(reel);
		RbxMaterial abs = material(2.85f, 250, 255, 110, 115, 40);
		when(materials.findById("RBX-ABS-RD123")).thenReturn(Optional.of(abs));
		ArgumentCaptor<PrintJobRequest> request = ArgumentCaptor.forClass(PrintJobRequest.class);
		startReturns(new CompletableFuture<>(), request);

		coordinator.sendToPrinter(null);

		assertThat(request.getValue().extruderE().fitted()).isTrue();
		assertThat(request.getValue().extruderE().diameterMm()).isEqualTo(2.85f);
		assertThat(request.getValue().extruderD()).isEqualTo(PrintJobRequest.FilamentFit.ABSENT);
	}

	@Test
	void sendToPrinter_sendsTheSlicedMaterialsLibraryTemperatures_notWhatTheReelCarries() throws Exception
	{
		// The user edited RBX-PLA-NT001 in the library; the reel's EEPROM still holds the original values.
		// The printer heats to its reel's targets unless the host sends these, so they must ride the request.
		GcodeMaterialRecord sliced = new GcodeMaterialRecord("RBX-PLA-NT001", "PLA Natural", "Robox",
				MaterialType.PLA, "F0F0F0", "sha256:abc");
		when(projectCoordinator.printableSlice(null)).thenReturn(slice(List.of(sliced)));
		ReelState reel = new ReelState(0, EEPROMState.PROGRAMMED, "RBX-PLA-NT001", null, "PLA Natural", "F0F0F0", 1000f);
		when(state.getReel0()).thenReturn(reel);
		RbxMaterial edited = material(1.75f, 225, 230, 70, 75, 30);
		when(materials.findById("RBX-PLA-NT001")).thenReturn(Optional.of(edited));
		ArgumentCaptor<PrintJobRequest> request = ArgumentCaptor.forClass(PrintJobRequest.class);
		startReturns(new CompletableFuture<>(), request);

		coordinator.sendToPrinter(null);

		assertThat(request.getValue().extruderE().temperatures())
				.isEqualTo(new PrintJobRequest.MaterialTemperatures(225, 230, 70, 75, 30));
	}

	/** Reels E and D both loaded and in the library; PLA on E, ABS on D. Returns after stubbing the printer. */
	private void bothReelsLoaded() throws Exception
	{
		when(state.isExtruderDPresent()).thenReturn(true);
		ReelState pla = new ReelState(0, EEPROMState.PROGRAMMED, "RBX-PLA-NT001", null, "PLA", "F0F0F0", 1000f);
		ReelState abs = new ReelState(1, EEPROMState.PROGRAMMED, "RBX-ABS-RD123", null, "ABS", "FF0000", 1000f);
		when(state.getReel0()).thenReturn(pla);
		when(state.getReel1()).thenReturn(abs);
		RbxMaterial plaMaterial = material(1.75f, 210, 215, 60, 65, 30);
		RbxMaterial absMaterial = material(1.75f, 250, 255, 110, 115, 60);
		when(materials.findById("RBX-PLA-NT001")).thenReturn(Optional.of(plaMaterial));
		when(materials.findById("RBX-ABS-RD123")).thenReturn(Optional.of(absMaterial));
	}

	@Test
	void sendToPrinter_aLoadedReelTheJobNeverExtrudesFrom_contributesNoTemperatures() throws Exception
	{
		// The ABS reel on D is loaded but the gcode only ever extrudes on E. If its 110°C bed and 60°C chamber
		// counted, the idle reel would drag a PLA print's bed and chamber towards ABS.
		bothReelsLoaded();
		when(projectCoordinator.printableSlice(null)).thenReturn(slice(List.of()));
		ArgumentCaptor<PrintJobRequest> request = ArgumentCaptor.forClass(PrintJobRequest.class);
		startReturns(new CompletableFuture<>(), request);

		coordinator.sendToPrinter(null);

		assertThat(request.getValue().extruderE().temperatures())
				.isEqualTo(new PrintJobRequest.MaterialTemperatures(210, 215, 60, 65, 30));
		assertThat(request.getValue().extruderD().fitted()).as("still neutralised").isTrue();
		assertThat(request.getValue().extruderD().temperatures()).isNull();
	}

	@Test
	void sendToPrinter_whenBothExtrudersPrint_bothContributeTemperatures() throws Exception
	{
		bothReelsLoaded();
		String both = GCODE.replace("; Post print gcode", "G1 F600 X30 Y0 D1.5 ; the second material\n; Post print gcode");
		when(projectCoordinator.printableSlice(null)).thenReturn(slice(both, List.of()));
		ArgumentCaptor<PrintJobRequest> request = ArgumentCaptor.forClass(PrintJobRequest.class);
		startReturns(new CompletableFuture<>(), request);

		coordinator.sendToPrinter(null);

		assertThat(request.getValue().extruderE().temperatures()).isNotNull();
		assertThat(request.getValue().extruderD().temperatures())
				.isEqualTo(new PrintJobRequest.MaterialTemperatures(250, 255, 110, 115, 60));
	}

	@Test
	void sendToPrinter_usesTheSlicesMaterial_whenTheReelCarriesNoId() throws Exception
	{
		GcodeMaterialRecord sliced = new GcodeMaterialRecord("RBX-PLA-NT001", "PLA Natural", "Robox",
				MaterialType.PLA, "F0F0F0", "sha256:abc");
		when(projectCoordinator.printableSlice(null)).thenReturn(slice(List.of(sliced)));
		RbxMaterial edited = material(1.75f, 225, 230, 70, 75, 30);
		when(materials.findById("RBX-PLA-NT001")).thenReturn(Optional.of(edited));
		ArgumentCaptor<PrintJobRequest> request = ArgumentCaptor.forClass(PrintJobRequest.class);
		startReturns(new CompletableFuture<>(), request);

		coordinator.sendToPrinter(null);

		assertThat(request.getValue().extruderE().temperatures()).isNotNull();
	}

	@Test
	void sendToPrinter_assumesStandardFilamentForAReelItsLibraryDoesNotKnow() throws Exception
	{
		when(projectCoordinator.printableSlice(null)).thenReturn(slice());
		ArgumentCaptor<PrintJobRequest> request = ArgumentCaptor.forClass(PrintJobRequest.class);
		startReturns(new CompletableFuture<>(), request);

		coordinator.sendToPrinter(null);

		assertThat(request.getValue().extruderE()).isEqualTo(new PrintJobRequest.FilamentFit(true, 1.75));
	}

	@Test
	void progressReportedByTheSubsystem_reachesTheUiAsThePushedJob() throws Exception
	{
		when(projectCoordinator.printableSlice(null)).thenReturn(slice());
		ArgumentCaptor<Consumer<PrintJobProgress>> progress = startReturns(new CompletableFuture<>(),
				ArgumentCaptor.forClass(PrintJobRequest.class));
		coordinator.sendToPrinter(null);
		int pushesBefore = pushes.size();

		progress.getValue().accept(new PrintJobProgress(PrintJobProgress.Phase.TRANSFERRING, 0.5));

		assertThat(job().get("phase").asText()).isEqualTo("TRANSFERRING");
		assertThat(job().get("progress").asDouble()).isEqualTo(0.5);
		assertThat(pushes).hasSize(pushesBefore + 1);

		// a change too small to move the percentage is not worth another push
		progress.getValue().accept(new PrintJobProgress(PrintJobProgress.Phase.TRANSFERRING, 0.5001));
		assertThat(pushes).hasSize(pushesBefore + 1);

		progress.getValue().accept(new PrintJobProgress(PrintJobProgress.Phase.STARTING, 1.0));
		assertThat(job().get("phase").asText()).isEqualTo("STARTING");
	}

	@Test
	void aFailedSend_dropsTheJobAndDeletesTheExtractedGcode() throws Exception
	{
		ProjectCoordinator.PrintableSlice slice = slice();
		when(projectCoordinator.printableSlice(null)).thenReturn(slice);
		CompletableFuture<Void> sent = new CompletableFuture<>();
		startReturns(sent, ArgumentCaptor.forClass(PrintJobRequest.class));

		CompletableFuture<Void> result = coordinator.sendToPrinter(null);
		sent.completeExceptionally(new IllegalStateException("Root refused"));

		assertThat(result).isCompletedExceptionally();
		assertThat(coordinator.printJobsJson()).isEmpty();
		assertThat(slice.gcode()).doesNotExist();
	}

	@Test
	void aSubsystemRefusal_dropsTheJobAndDeletesTheExtractedGcode() throws Exception
	{
		ProjectCoordinator.PrintableSlice slice = slice();
		when(projectCoordinator.printableSlice(null)).thenReturn(slice);
		when(subsystem.startPrintJob(any(), any(), any())).thenThrow(new IllegalStateException("Printer is not idle"));

		assertThatThrownBy(() -> coordinator.sendToPrinter(null)).isInstanceOf(IllegalStateException.class);

		assertThat(coordinator.printJobsJson()).isEmpty();
		assertThat(slice.gcode()).doesNotExist();
	}

	// -------------------------------------------------------------------------
	// What it refuses to send
	// -------------------------------------------------------------------------

	@Test
	void anOpenDoor_blocksTheJobWhileSafetyFeaturesAreOn() throws Exception
	{
		ProjectCoordinator.PrintableSlice slice = slice();
		when(projectCoordinator.printableSlice(null)).thenReturn(slice);
		when(state.isDoorOpen()).thenReturn(true);

		assertThatThrownBy(() -> coordinator.sendToPrinter(null))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("door");

		verify(subsystem, never()).startPrintJob(any(), any(), any());
		assertThat(slice.gcode()).doesNotExist();
	}

	@Test
	void anOpenDoor_isAllowedWhenSafetyFeaturesAreOff() throws Exception
	{
		when(projectCoordinator.printableSlice(null)).thenReturn(slice());
		when(state.isDoorOpen()).thenReturn(true);
		when(preferences.isSafetyFeaturesEnabled()).thenReturn(false);
		startReturns(new CompletableFuture<>(), ArgumentCaptor.forClass(PrintJobRequest.class));

		coordinator.sendToPrinter(null);

		verify(subsystem).startPrintJob(eq(printer), any(), any());
	}

	@Test
	void aHeadWithNoPower_blocksTheJob() throws Exception
	{
		when(projectCoordinator.printableSlice(null)).thenReturn(slice());
		when(state.isHeadPowerOn()).thenReturn(false);

		assertThatThrownBy(() -> coordinator.sendToPrinter(null))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("head");
		verify(subsystem, never()).startPrintJob(any(), any(), any());
	}

	@Test
	void aMissingSdCard_blocksTheJob() throws Exception
	{
		when(projectCoordinator.printableSlice(null)).thenReturn(slice());
		when(state.isSdCardPresent()).thenReturn(false);

		assertThatThrownBy(() -> coordinator.sendToPrinter(null))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("SD card");
		verify(subsystem, never()).startPrintJob(any(), any(), any());
	}

	// -------------------------------------------------------------------------
	// Following the printer
	// -------------------------------------------------------------------------

	private void startedAndPrinting() throws Exception
	{
		when(projectCoordinator.printableSlice(null)).thenReturn(slice());
		startReturns(CompletableFuture.completedFuture(null), ArgumentCaptor.forClass(PrintJobRequest.class));
		coordinator.sendToPrinter(null);
		assertThat(job().get("phase").asText()).isEqualTo("PRINTING");
	}

	@Test
	void theJobStaysWhileThePrinterReportsIt_andGoesOnceItStops() throws Exception
	{
		startedAndPrinting();

		when(state.getRunningPrintJobID()).thenReturn(JOB_ID);
		onPrinterState.accept(printer, state);
		assertThat(job()).isNotNull();

		when(state.getRunningPrintJobID()).thenReturn("");
		int pushesBefore = pushes.size();
		onPrinterState.accept(printer, state);

		assertThat(coordinator.printJobsJson()).isEmpty();
		assertThat(pushes).hasSize(pushesBefore + 1);
		assertThat(pushes).last().asString().isEqualTo("{\"printJobs\":{}}");
	}

	@Test
	void aBlankJobIdBeforeThePrinterHasReportedTheJob_isNotTakenForTheEndOfIt() throws Exception
	{
		// A Root's cached status can still read idle for a moment after it was told to print.
		startedAndPrinting();

		when(state.getRunningPrintJobID()).thenReturn("");
		onPrinterState.accept(printer, state);

		assertThat(job()).isNotNull();
	}

	@Test
	void aJobStillTransferring_isNotDroppedByThePrintersIdleStatus() throws Exception
	{
		when(projectCoordinator.printableSlice(null)).thenReturn(slice());
		startReturns(new CompletableFuture<>(), ArgumentCaptor.forClass(PrintJobRequest.class));
		coordinator.sendToPrinter(null);

		when(state.getRunningPrintJobID()).thenReturn("");
		onPrinterState.accept(printer, state);

		assertThat(job().get("phase").asText()).isEqualTo("TRANSFERRING");
	}

	@Test
	void aPrintingJobCarriesWhatTheLiveViewNeedsToStartWith() throws Exception
	{
		startedAndPrinting();

		assertThat(job().get("projectName").asText()).isEqualTo("My project");
		assertThat(job().get("layerCount").asInt()).isEqualTo(1);
		assertThat(job().get("duration").asDouble()).isGreaterThan(0);
		assertThat(job().get("startedAt").asLong()).isGreaterThan(0);
		assertThat(job().get("line").asInt()).as("nothing taken yet").isZero();
		assertThat(job().get("time").asDouble()).isZero();
		// before the first line, the first lines of the file
		assertThat(job().get("gcode")).extracting(l -> l.get("line").asInt()).containsExactly(1, 2, 3);
	}

	@Test
	void aTransferringJobHasNoPositionYet() throws Exception
	{
		when(projectCoordinator.printableSlice(null)).thenReturn(slice());
		startReturns(new CompletableFuture<>(), ArgumentCaptor.forClass(PrintJobRequest.class));

		coordinator.sendToPrinter(null);

		assertThat(job().get("projectName").asText()).isEqualTo("My project");
		assertThat(job().has("line")).isFalse();
		assertThat(job().has("gcode")).isFalse();
	}

	@Test
	void thePrintersLineNumberIsFollowedOntoTheSliceAndItsGcode() throws Exception
	{
		startedAndPrinting();
		when(state.getRunningPrintJobID()).thenReturn(JOB_ID);
		when(state.getPrintJobLineNumber()).thenReturn(4);
		int pushesBefore = pushes.size();

		onPrinterState.accept(printer, state);

		assertThat(job().get("line").asInt()).isEqualTo(4);
		assertThat(job().get("layer").asInt()).isZero();
		assertThat(job().get("z").asDouble()).isEqualTo(0.3, org.assertj.core.api.Assertions.within(1e-6));
		assertThat(job().get("time").asDouble()).isGreaterThan(0);
		assertThat(job().get("time").asDouble()).isLessThanOrEqualTo(job().get("duration").asDouble());
		// three before the line, the line, two after — clipped at the end of the file
		assertThat(job().get("gcode")).extracting(l -> l.get("line").asInt()).containsExactly(1, 2, 3, 4, 5);
		assertThat(job().get("gcode").get(3).get("text").asText()).isEqualTo("G1 F600 X20 Y0 E1.5 ; second wall");
		assertThat(pushes).hasSize(pushesBefore + 1);

		// the same line again is nothing new
		onPrinterState.accept(printer, state);
		assertThat(pushes).hasSize(pushesBefore + 1);
	}

	@Test
	void theKeptGcodeIsDeletedWhenThePrinterStopsReportingTheJob() throws Exception
	{
		ProjectCoordinator.PrintableSlice slice = slice();
		when(projectCoordinator.printableSlice(null)).thenReturn(slice);
		startReturns(CompletableFuture.completedFuture(null), ArgumentCaptor.forClass(PrintJobRequest.class));
		coordinator.sendToPrinter(null);
		when(state.getRunningPrintJobID()).thenReturn(JOB_ID);
		onPrinterState.accept(printer, state);
		assertThat(slice.gcode()).exists();

		when(state.getRunningPrintJobID()).thenReturn("");
		onPrinterState.accept(printer, state);

		assertThat(coordinator.printJobsJson()).isEmpty();
		assertThat(slice.gcode()).doesNotExist();
	}

	@Test
	void stoppingDeletesTheGcodeOfJobsStillKept() throws Exception
	{
		ProjectCoordinator.PrintableSlice slice = slice();
		when(projectCoordinator.printableSlice(null)).thenReturn(slice);
		startReturns(CompletableFuture.completedFuture(null), ArgumentCaptor.forClass(PrintJobRequest.class));
		coordinator.sendToPrinter(null);

		coordinator.stop();

		assertThat(slice.gcode()).doesNotExist();
	}

	@Test
	void aGcodeFileThatCantBeReadStillPrints_justWithoutLiveLines() throws Exception
	{
		ProjectCoordinator.PrintableSlice slice = slice();
		when(projectCoordinator.printableSlice(null)).thenReturn(slice);
		startReturns(CompletableFuture.completedFuture(null), ArgumentCaptor.forClass(PrintJobRequest.class));
		Files.delete(slice.gcode());   // gone before it can be indexed

		coordinator.sendToPrinter(null);

		assertThat(job().get("phase").asText()).isEqualTo("PRINTING");
		assertThat(job().get("gcode")).isEmpty();
	}

	@Test
	void theKeptSliceIsServedPerPrinter() throws Exception
	{
		assertThat(coordinator.previewJson(IDENTITY)).as("no job yet").isNull();
		assertThat(coordinator.readPreviewBuffer(IDENTITY, "extrusions")).isNull();

		startedAndPrinting();

		JsonNode preview = coordinator.previewJson(IDENTITY);
		assertThat(preview.get("slicedAt").asText()).isEqualTo("2026-10-20T10:00:00Z");
		assertThat(preview.get("extrusionsUrl").asText())
				.startsWith("app://print-job-preview/printer-a/extrusions").contains("rev=" + JOB_ID);
		assertThat(preview.get("layers")).hasSize(1);
		// two extrusions of 11 float32s
		assertThat(coordinator.readPreviewBuffer(IDENTITY, "extrusions")).hasSize(2 * GcodeToolpath.EXTRUSION_STRIDE * 4);
		assertThat(coordinator.readPreviewBuffer("another-printer", "extrusions")).isNull();
	}

	// -------------------------------------------------------------------------
	// Pause / resume / cancel
	// -------------------------------------------------------------------------

	@Test
	void pauseAndResume_actOnTheActivePrinter() throws Exception
	{
		when(subsystem.pausePrint(printer)).thenReturn(CompletableFuture.completedFuture(null));
		when(subsystem.resumePrint(printer)).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.pause();
		coordinator.resume();

		verify(subsystem).pausePrint(printer);
		verify(subsystem).resumePrint(printer);
	}

	@Test
	void pause_withNoActivePrinter_isNotFound()
	{
		when(panelCoordinator.activePrinter()).thenReturn(Optional.empty());

		assertThatThrownBy(() -> coordinator.pause()).isInstanceOf(NoSuchElementException.class);
	}

	@Test
	void aRefusedPause_surfacesTheSubsystemsReason() throws Exception
	{
		when(subsystem.pausePrint(printer)).thenThrow(new IllegalStateException("Printer can't be paused"));

		assertThatThrownBy(() -> coordinator.pause())
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("can't be paused");
	}

	@Test
	void cancel_expandsTheAbortMacroForThePrintersModelAndHead_andHandsItToTheSubsystem() throws Exception
	{
		DiscoveredPrinter discovered = mock(DiscoveredPrinter.class);
		when(discovered.getModel()).thenReturn("RBX01");
		when(printer.getDiscoveredPrinter()).thenReturn(discovered);
		HeadState head = mock(HeadState.class);
		when(head.getTypeCode()).thenReturn("RBXDV-S1");
		when(state.getHead()).thenReturn(head);
		List<String> abortLines = List.of("M104 S0", "G28 Z");
		when(macros.expand("abort_print", "RBX01", "RBXDV-S1", false, false, true)).thenReturn(abortLines);
		CompletableFuture<Void> cancelled = CompletableFuture.completedFuture(null);
		when(subsystem.cancelPrint(printer, MacroId.CANCEL_PRINT.getMacroJobId(), abortLines, true)).thenReturn(cancelled);

		assertThat(coordinator.cancel()).isSameAs(cancelled);
	}

	@Test
	void cancel_followsTheSafetyFeaturesPreference() throws Exception
	{
		DiscoveredPrinter discovered = mock(DiscoveredPrinter.class);
		when(printer.getDiscoveredPrinter()).thenReturn(discovered);
		HeadState head = mock(HeadState.class);
		when(state.getHead()).thenReturn(head);
		when(preferences.isSafetyFeaturesEnabled()).thenReturn(false);
		when(macros.expand(any(), any(), any(), eq(false), eq(false), eq(false))).thenReturn(List.of("G28"));
		when(subsystem.cancelPrint(any(), any(), any(), eq(false))).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.cancel();

		verify(subsystem).cancelPrint(eq(printer), eq(MacroId.CANCEL_PRINT.getMacroJobId()), any(), eq(false));
	}

	// -------------------------------------------------------------------------
	// Telling the user how a print ended
	// -------------------------------------------------------------------------

	/** Gives the printer the name the notifications should carry. */
	private void printerNamed(String name)
	{
		DiscoveredPrinter discovered = mock(DiscoveredPrinter.class);
		when(discovered.getFriendlyName()).thenReturn(name);
		when(printer.getDiscoveredPrinter()).thenReturn(discovered);
	}

	private void printerReports(int line)
	{
		when(state.getRunningPrintJobID()).thenReturn(JOB_ID);
		when(state.getPrintJobLineNumber()).thenReturn(line);
		onPrinterState.accept(printer, state);
	}

	private void printerStopsReportingTheJob()
	{
		when(state.getRunningPrintJobID()).thenReturn("");
		onPrinterState.accept(printer, state);
	}

	private void verifyNothingPosted()
	{
		verify(notifications, never()).post(any(), any(), any(), any(), any(), any(), any(), any());
	}

	@Test
	void aPrintThatReachesTheEndOfItsFile_notifiesThatItFinished() throws Exception
	{
		printerNamed("RBX-01");
		startedAndPrinting();

		printerReports(5); // all five executable lines
		printerStopsReportingTheJob();

		verify(notifications).post(eq(Event.PRINT_FINISHED), eq("success"), isNull(), eq("Print finished"),
				contains("My project completed in"), eq("RBX-01"), eq(IDENTITY), isNull());
	}

	@Test
	void aPrintThatStopsPartWay_notifiesWhereItStopped() throws Exception
	{
		printerNamed("RBX-01");
		startedAndPrinting();

		printerReports(2);
		printerStopsReportingTheJob();

		verify(notifications).post(eq(Event.PRINT_FAILED), eq("danger"), isNull(), eq("Print stopped"),
				eq("My project stopped at layer 1 of 1."), eq("RBX-01"), eq(IDENTITY), isNull());
	}

	@Test
	void aPrintTheUserCancelled_isNotNews() throws Exception
	{
		printerNamed("RBX-01");
		startedAndPrinting();
		stubCancelMacro();
		when(subsystem.cancelPrint(any(), any(), any(), eq(true))).thenReturn(CompletableFuture.completedFuture(null));

		printerReports(2);
		coordinator.cancel();
		printerStopsReportingTheJob();

		verifyNothingPosted();
	}

	@Test
	void aCancelThePrinterRefused_leavesTheEndOfThePrintNews() throws Exception
	{
		printerNamed("RBX-01");
		startedAndPrinting();
		stubCancelMacro();
		when(subsystem.cancelPrint(any(), any(), any(), eq(true))).thenThrow(new IllegalStateException("not paused"));

		printerReports(2);
		assertThatThrownBy(() -> coordinator.cancel()).isInstanceOf(IllegalStateException.class);
		printerStopsReportingTheJob();

		verify(notifications).post(eq(Event.PRINT_FAILED), eq("danger"), isNull(), eq("Print stopped"),
				any(), eq("RBX-01"), eq(IDENTITY), isNull());
	}

	@Test
	void aSendThatFails_notifiesWhy() throws Exception
	{
		printerNamed("RBX-01");
		when(projectCoordinator.printableSlice(null)).thenReturn(slice());
		CompletableFuture<Void> sent = new CompletableFuture<>();
		startReturns(sent, ArgumentCaptor.forClass(PrintJobRequest.class));

		coordinator.sendToPrinter(null);
		sent.completeExceptionally(new IllegalStateException("Root refused"));

		verify(notifications).post(eq(Event.PRINT_FAILED), eq("danger"), isNull(), eq("Print failed"),
				eq("My project couldn't be sent: Root refused"), eq("RBX-01"), eq(IDENTITY), isNull());
	}

	@Test
	void aTransferTheUserCancelled_isNotNews() throws Exception
	{
		printerNamed("RBX-01");
		when(projectCoordinator.printableSlice(null)).thenReturn(slice());
		CompletableFuture<Void> sent = new CompletableFuture<>();
		startReturns(sent, ArgumentCaptor.forClass(PrintJobRequest.class));

		coordinator.sendToPrinter(null);
		sent.cancel(true);

		verifyNothingPosted();
	}

	private void stubCancelMacro()
	{
		DiscoveredPrinter discovered = mock(DiscoveredPrinter.class);
		when(discovered.getFriendlyName()).thenReturn("RBX-01");
		when(discovered.getModel()).thenReturn("RBX01");
		when(printer.getDiscoveredPrinter()).thenReturn(discovered);
		HeadState head = mock(HeadState.class);
		when(head.getTypeCode()).thenReturn("RBXDV-S1");
		when(state.getHead()).thenReturn(head);
		when(macros.expand(any(), any(), any(), eq(false), eq(false), eq(true))).thenReturn(List.of("M104 S0"));
	}

	@Test
	void stop_unsubscribesFromThePrinterStateTick()
	{
		coordinator.stop();

		verify(panelCoordinator).removePrinterStateListener(onPrinterState);
	}
}
