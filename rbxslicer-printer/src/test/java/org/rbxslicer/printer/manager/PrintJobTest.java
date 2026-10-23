package org.rbxslicer.printer.manager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.network.NetworkPrinterDiscoveryService;
import org.rbxslicer.printer.network.discovery.RegisteredServerStore;
import org.rbxslicer.printer.network.discovery.ServerDiscoveryService;
import org.rbxslicer.printer.network.discovery.ServerManager;
import org.rbxslicer.printer.protocol.domain.PauseStatus;
import org.rbxslicer.printer.protocol.packet.rx.AckResponse;
import org.rbxslicer.printer.protocol.packet.rx.FirmwareError;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;
import org.rbxslicer.printer.protocol.packet.tx.TxPacketTypeEnum;
import org.rbxslicer.printer.state.PrinterState;

/**
 * Behaviour of {@link PrinterSubsystem#startPrintJob}, {@link PrinterSubsystem#pausePrint},
 * {@link PrinterSubsystem#resumePrint} and {@link PrinterSubsystem#cancelPrint}: what reaches the
 * printer (or its Root), in what order, and what the host is told. The printer is a mock connection
 * that records every packet and acks cleanly unless a test says otherwise.
 */
class PrintJobTest
{
	private static final String JOB_ID = "1234567890123456";
	private static final String ABORT_JOB_ID = "M1--------------";
	private static final PrintJobRequest.FilamentFit E_ONLY = new PrintJobRequest.FilamentFit(true, 1.75);

	@TempDir
	Path dir;

	private final ExecutorService executor = Executors.newSingleThreadExecutor();
	private final List<RoboxTxPacket> sent = new CopyOnWriteArrayList<>();
	/** Everything that happened, in order: packets as {@code send:<type>} plus the Root host's calls. */
	private final List<String> events = new CopyOnWriteArrayList<>();

	private PrinterSubsystem subsystem;
	private IPrinterConnection connection;
	private RegisteredPrinter printer;

	@AfterEach
	void tearDown()
	{
		executor.shutdownNow();
	}

	// -------------------------------------------------------------------------
	// Rigs
	// -------------------------------------------------------------------------

	private void usbRig() throws Exception
	{
		rig(mock(IPrinterConnection.class), ConnectionType.USB);
	}

	private IRootPrintJobHost rootRig() throws Exception
	{
		IPrinterConnection root = mock(IPrinterConnection.class, withSettings().extraInterfaces(IRootPrintJobHost.class));
		rig(root, ConnectionType.NETWORK);
		return (IRootPrintJobHost) root;
	}

	private void rig(IPrinterConnection mockConnection, ConnectionType type) throws Exception
	{
		connection = mockConnection;
		when(connection.getType()).thenReturn(type);
		lenient().when(connection.send(any())).thenAnswer(inv ->
		{
			RoboxTxPacket packet = inv.getArgument(0);
			sent.add(packet);
			events.add("send:" + packet.getPacketType());
			return new AckResponse();
		});

		subsystem = new PrinterSubsystem(mock(PrinterManager.class), mock(ServerManager.class),
				mock(ServerDiscoveryService.class), mock(NetworkPrinterDiscoveryService.class),
				mock(RegisteredPrinterStore.class), mock(RegisteredServerStore.class),
				mock(ConnectivityPreferences.class));
		subsystem.cancelIdleTimeoutMillis = 150;

		DiscoveredPrinter info = new DiscoveredPrinter("USB", "/dev/ttyACM0", "", "RBX01", "sm", "0001",
				"D768", "My Robox", "FF8800");
		printer = new RegisteredPrinter("0001", info, new PrinterCommsChannel(connection, executor), null);
		printer.setStatus(ConnectionStatus.CONNECTED);
	}

	/** Answers every send with {@code behaviour}, still recording the packet. */
	private void onSend(java.util.function.Function<RoboxTxPacket, AckResponse> behaviour) throws Exception
	{
		doAnswer(inv ->
		{
			RoboxTxPacket packet = inv.getArgument(0);
			sent.add(packet);
			events.add("send:" + packet.getPacketType());
			return behaviour.apply(packet);
		}).when(connection).send(any());
	}

	private PrintJobRequest job(List<String> gcode) throws Exception
	{
		return job(gcode, E_ONLY);
	}

	private PrintJobRequest job(List<String> gcode, PrintJobRequest.FilamentFit extruderE) throws Exception
	{
		Path file = Files.write(dir.resolve("job_robox.gcode"), gcode);
		return new PrintJobRequest(JOB_ID, file, "{\"printJobID\":\"" + JOB_ID + "\"}", gcode.size(), extruderE,
				PrintJobRequest.FilamentFit.ABSENT);
	}

	private List<TxPacketTypeEnum> sentTypes()
	{
		return sent.stream().map(RoboxTxPacket::getPacketType).collect(Collectors.toList());
	}

	private void awaitSent(TxPacketTypeEnum type) throws InterruptedException
	{
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (!sentTypes().contains(type) && System.nanoTime() < deadline)
			Thread.sleep(10);
		assertThat(sentTypes()).contains(type);
	}

	private List<RoboxTxPacket> sentOf(TxPacketTypeEnum... types)
	{
		List<TxPacketTypeEnum> wanted = List.of(types);
		return sent.stream().filter(p -> wanted.contains(p.getPacketType())).collect(Collectors.toList());
	}

	/** The throwable a future ends with, with {@link CompletionException} wrappers peeled off. */
	private static Throwable failureOf(CompletableFuture<?> future) throws Exception
	{
		Throwable failure = future.handle((value, error) -> error).get(5, TimeUnit.SECONDS);
		while (failure instanceof CompletionException && failure.getCause() != null)
			failure = failure.getCause();
		return failure;
	}

	private static AckResponse firmwareError()
	{
		AckResponse error = new AckResponse();
		error.setFirmwareErrors(List.of(FirmwareError.values()[0]));
		return error;
	}

	// -------------------------------------------------------------------------
	// USB: the packet sequence
	// -------------------------------------------------------------------------

	@Test
	void usb_neutralisesThenStartsThenStreamsThenInitiates_inThatOrder() throws Exception
	{
		usbRig();
		List<String> gcode = new ArrayList<>();
		gcode.add(";header comment");
		gcode.addAll(Collections.nCopies(100, "G1 X10 Y10"));
		List<PrintJobProgress> progress = new CopyOnWriteArrayList<>();

		subsystem.startPrintJob(printer, job(gcode), progress::add).get(5, TimeUnit.SECONDS);

		// 100 x "G1 X10 Y10\r" is 1100 chars: 512 + 512 + 76. The scalars are neutralised before anything streams.
		assertThat(sentTypes()).containsExactly(
				TxPacketTypeEnum.SET_E_FILAMENT_INFO,
				TxPacketTypeEnum.SET_E_FEED_RATE_MULTIPLIER,
				TxPacketTypeEnum.SEND_PRINT_FILE_START,
				TxPacketTypeEnum.DATA_FILE_CHUNK,
				TxPacketTypeEnum.DATA_FILE_CHUNK,
				TxPacketTypeEnum.END_OF_DATA_FILE,
				TxPacketTypeEnum.INITIATE_PRINT);
		assertThat(sentOf(TxPacketTypeEnum.SEND_PRINT_FILE_START).get(0).getMessagePayload()).isEqualTo(JOB_ID);
		assertThat(sentOf(TxPacketTypeEnum.INITIATE_PRINT).get(0).getMessagePayload()).isEqualTo(JOB_ID);

		List<RoboxTxPacket> data = sentOf(TxPacketTypeEnum.DATA_FILE_CHUNK, TxPacketTypeEnum.END_OF_DATA_FILE);
		assertThat(data).extracting(RoboxTxPacket::getSequenceNumber).containsExactly(0, 1, 2);
		assertThat(data).extracting(p -> p.getMessagePayload().length()).containsExactly(512, 512, 76);
		assertThat(data.stream().map(RoboxTxPacket::getMessagePayload).collect(Collectors.joining()))
				.isEqualTo("G1 X10 Y10\r".repeat(100));

		assertThat(progress).extracting(PrintJobProgress::phase).contains(PrintJobProgress.Phase.STARTING);
		assertThat(progress.stream().filter(p -> p.phase() == PrintJobProgress.Phase.TRANSFERRING)
				.map(PrintJobProgress::fraction)).isSorted().last().isEqualTo(1.0);
	}

	@Test
	void usb_onceStarted_thePrinterShowsTheJobAsRunningAtOnce() throws Exception
	{
		usbRig();

		subsystem.startPrintJob(printer, job(List.of("G28")), p -> {}).get(5, TimeUnit.SECONDS);

		assertThat(printer.getState().getRunningPrintJobID()).isEqualTo(JOB_ID);
		assertThat(printer.getState().isIdle()).isFalse();
	}

	@Test
	void usb_dataEndingExactlyOnAChunkBoundary_stillFinishesWithAnEndPacket() throws Exception
	{
		usbRig();
		String line = "G1 X10 Y10 Z1 E";   // 15 chars + CR = 16; 32 lines = exactly 512
		subsystem.startPrintJob(printer, job(Collections.nCopies(32, line)), p -> {}).get(5, TimeUnit.SECONDS);

		assertThat(sentOf(TxPacketTypeEnum.DATA_FILE_CHUNK, TxPacketTypeEnum.END_OF_DATA_FILE))
				.extracting(RoboxTxPacket::getPacketType, p -> p.getMessagePayload().length())
				.containsExactly(org.assertj.core.groups.Tuple.tuple(TxPacketTypeEnum.END_OF_DATA_FILE, 512));
	}

	@Test
	void usb_twoFullChunksOfData_sendsOneChunkThenAFullEnd() throws Exception
	{
		usbRig();
		String line = "G1 X10 Y10 Z1 E";   // 15 chars + CR = 16; 64 lines = exactly 1024
		subsystem.startPrintJob(printer, job(Collections.nCopies(64, line)), p -> {}).get(5, TimeUnit.SECONDS);

		assertThat(sentOf(TxPacketTypeEnum.DATA_FILE_CHUNK, TxPacketTypeEnum.END_OF_DATA_FILE))
				.extracting(RoboxTxPacket::getPacketType, p -> p.getMessagePayload().length())
				.containsExactly(
						org.assertj.core.groups.Tuple.tuple(TxPacketTypeEnum.DATA_FILE_CHUNK, 512),
						org.assertj.core.groups.Tuple.tuple(TxPacketTypeEnum.END_OF_DATA_FILE, 512));
	}

	@Test
	void usb_aFileWithNoExecutableGcode_failsAndNeverStartsOrInitiates() throws Exception
	{
		usbRig();

		CompletableFuture<Void> result = subsystem.startPrintJob(printer, job(List.of(";only a comment", "  ")), p -> {});

		assertThat(failureOf(result)).isInstanceOf(IllegalArgumentException.class);
		assertThat(sentTypes()).doesNotContain(TxPacketTypeEnum.SEND_PRINT_FILE_START, TxPacketTypeEnum.INITIATE_PRINT);
	}

	@Test
	void usb_aFirmwareErrorOnAChunk_failsTheJobAndNeverInitiatesIt() throws Exception
	{
		usbRig();
		onSend(packet -> packet.getPacketType() == TxPacketTypeEnum.DATA_FILE_CHUNK ? firmwareError() : new AckResponse());

		CompletableFuture<Void> result = subsystem.startPrintJob(printer,
				job(Collections.nCopies(100, "G1 X10 Y10")), p -> {});

		assertThat(failureOf(result)).isInstanceOf(IllegalStateException.class);
		assertThat(sentTypes()).doesNotContain(TxPacketTypeEnum.INITIATE_PRINT);
		assertThat(printer.getState().getRunningPrintJobID()).isNotEqualTo(JOB_ID);
	}

	@Test
	void usb_cancellingMidTransfer_stopsSendingChunksAndFailsTheJobAsCancelled() throws Exception
	{
		usbRig();
		onSend(packet ->
		{
			// Cancel while the first chunk is still on the wire.
			if (packet.getPacketType() == TxPacketTypeEnum.DATA_FILE_CHUNK && packet.getSequenceNumber() == 0)
				subsystem.cancelPrint(printer, ABORT_JOB_ID, List.of(), true);
			return new AckResponse();
		});

		CompletableFuture<Void> result = subsystem.startPrintJob(printer,
				job(Collections.nCopies(100, "G1 X10 Y10")), p -> {});

		assertThat(failureOf(result)).isInstanceOf(CancellationException.class);
		assertThat(sentOf(TxPacketTypeEnum.DATA_FILE_CHUNK)).hasSize(1);
		// The cancel's own packets are queued behind the chunk in flight, so they land just after the job fails.
		awaitSent(TxPacketTypeEnum.ABORT_PRINT);
		assertThat(sentTypes()).doesNotContain(TxPacketTypeEnum.END_OF_DATA_FILE, TxPacketTypeEnum.INITIATE_PRINT);
	}

	@Test
	void aPrinterThatIsNotConnected_isRejectedAndSentNothing() throws Exception
	{
		usbRig();
		printer.setStatus(ConnectionStatus.DISCONNECTED);

		assertThatThrownBy(() -> subsystem.startPrintJob(printer, job(List.of("G28")), p -> {}))
				.isInstanceOf(IllegalStateException.class);
		assertThat(sent).isEmpty();
	}

	@Test
	void aPrinterThatIsAlreadyRunningAJob_isRejectedAndSentNothing() throws Exception
	{
		usbRig();
		printer.applyCommanded(state -> state.withRunningPrintJobID("M13-------------"));

		assertThatThrownBy(() -> subsystem.startPrintJob(printer, job(List.of("G28")), p -> {}))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("not idle");
		assertThat(sent).isEmpty();
	}

	@Test
	void aSecondJobWhileOneIsStillBeingSent_isRejected() throws Exception
	{
		usbRig();
		CountDownLatch startReached = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		onSend(packet ->
		{
			if (packet.getPacketType() == TxPacketTypeEnum.SEND_PRINT_FILE_START)
			{
				startReached.countDown();
				try
				{
					release.await(5, TimeUnit.SECONDS);
				}
				catch (InterruptedException e)
				{
					Thread.currentThread().interrupt();
				}
			}
			return new AckResponse();
		});

		CompletableFuture<Void> first = subsystem.startPrintJob(printer, job(List.of("G28")), p -> {});
		assertThat(startReached.await(5, TimeUnit.SECONDS)).isTrue();

		assertThatThrownBy(() -> subsystem.startPrintJob(printer, job(List.of("G28")), p -> {}))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("already being sent");

		release.countDown();
		first.get(5, TimeUnit.SECONDS);
	}

	// -------------------------------------------------------------------------
	// Root: whole-file hand-off
	// -------------------------------------------------------------------------

	@Test
	void usb_materialTemperatures_areLoadedAfterNeutralisingAndBeforeAnythingStreams() throws Exception
	{
		usbRig();
		PrintJobRequest.FilamentFit pla = new PrintJobRequest.FilamentFit(true, 1.75,
				new PrintJobRequest.MaterialTemperatures(210, 215, 60, 65, 25));

		subsystem.startPrintJob(printer, job(List.of("G1 X10 Y10"), pla), progress -> { }).get(5, TimeUnit.SECONDS);

		// Without these the firmware heats to the reel EEPROM's targets, whatever the library says; and a
		// reel/head EEPROM interaction after them would reload the reel's own, so they go last before streaming.
		List<TxPacketTypeEnum> types = sentTypes();
		assertThat(types.indexOf(TxPacketTypeEnum.SET_TEMPERATURES))
				.isGreaterThan(types.indexOf(TxPacketTypeEnum.SET_E_FEED_RATE_MULTIPLIER))
				.isLessThan(types.indexOf(TxPacketTypeEnum.SEND_PRINT_FILE_START));
		assertThat(types).containsOnlyOnce(TxPacketTypeEnum.SET_TEMPERATURES);
	}

	@Test
	void usb_aMaterialTemperatureAboveALimit_failsTheJobBeforeAnythingStreams() throws Exception
	{
		usbRig();
		PrintJobRequest.FilamentFit tooHotBed = new PrintJobRequest.FilamentFit(true, 1.75,
				new PrintJobRequest.MaterialTemperatures(210, 215, 160, 160, 25));

		assertThatThrownBy(() -> subsystem.startPrintJob(printer, job(List.of("G1 X10 Y10"), tooHotBed), progress -> { })
				.get(5, TimeUnit.SECONDS)).hasRootCauseInstanceOf(IllegalArgumentException.class);

		assertThat(sentTypes()).doesNotContain(TxPacketTypeEnum.SET_TEMPERATURES,
				TxPacketTypeEnum.SEND_PRINT_FILE_START, TxPacketTypeEnum.INITIATE_PRINT);
	}

	@Test
	void root_materialTemperatures_areLoadedAfterNeutralisingAndBeforeTheRootIsAskedToPrint() throws Exception
	{
		IRootPrintJobHost host = rootRig();
		doAnswer(inv -> { events.add("host:statistics"); return null; }).when(host).sendStatistics(any());
		doAnswer(inv -> { events.add("host:upload"); return null; }).when(host).uploadJobFile(any(), any(), any(), any());
		doAnswer(inv -> { events.add("host:print " + inv.getArgument(0)); return null; }).when(host).startPrintJob(any());
		PrintJobRequest.FilamentFit pla = new PrintJobRequest.FilamentFit(true, 1.75,
				new PrintJobRequest.MaterialTemperatures(210, 215, 60, 65, 25));

		subsystem.startPrintJob(printer, job(List.of("G1 X10 Y10"), pla), progress -> { }).get(5, TimeUnit.SECONDS);

		assertThat(events).containsExactly(
				"host:statistics",
				"host:upload",
				"send:SET_E_FILAMENT_INFO",
				"send:SET_E_FEED_RATE_MULTIPLIER",
				"send:SET_TEMPERATURES",
				"host:print " + JOB_ID);
	}

	@Test
	void root_sendsStatisticsThenUploadsThenNeutralisesThenAsksTheRootToPrint_andStreamsNothing() throws Exception
	{
		IRootPrintJobHost host = rootRig();
		doAnswer(inv -> { events.add("host:statistics"); return null; }).when(host).sendStatistics(any());
		doAnswer(inv ->
		{
			events.add("host:upload");
			((LongConsumer) inv.getArgument(2)).accept(Files.size(inv.getArgument(1)));
			return null;
		}).when(host).uploadJobFile(any(), any(), any(), any());
		doAnswer(inv -> { events.add("host:print " + inv.getArgument(0)); return null; }).when(host).startPrintJob(any());
		List<PrintJobProgress> progress = new CopyOnWriteArrayList<>();

		subsystem.startPrintJob(printer, job(Collections.nCopies(100, "G1 X10 Y10")), progress::add)
				.get(5, TimeUnit.SECONDS);

		assertThat(events).containsExactly(
				"host:statistics",
				"host:upload",
				"send:SET_E_FILAMENT_INFO",
				"send:SET_E_FEED_RATE_MULTIPLIER",
				"host:print " + JOB_ID);
		assertThat(sentTypes()).doesNotContain(TxPacketTypeEnum.SEND_PRINT_FILE_START,
				TxPacketTypeEnum.DATA_FILE_CHUNK, TxPacketTypeEnum.INITIATE_PRINT);
		assertThat(progress.get(0)).isEqualTo(new PrintJobProgress(PrintJobProgress.Phase.TRANSFERRING, 1.0));
		assertThat(progress.get(progress.size() - 1).phase()).isEqualTo(PrintJobProgress.Phase.STARTING);
		assertThat(printer.getState().getRunningPrintJobID()).isEqualTo(JOB_ID);
	}

	@Test
	void root_aFailedUpload_failsTheJobAndNeverAsksTheRootToPrint() throws Exception
	{
		IRootPrintJobHost host = rootRig();
		doAnswer(inv -> { throw new PrinterConnectionException("sftp refused"); })
				.when(host).uploadJobFile(any(), any(), any(), any());

		CompletableFuture<Void> result = subsystem.startPrintJob(printer, job(List.of("G28")), p -> {});

		assertThat(failureOf(result)).isInstanceOf(PrinterConnectionException.class).hasMessage("sftp refused");
		verify(host, never()).startPrintJob(any());
		assertThat(sentTypes()).isEmpty();
	}

	@Test
	void root_cancellingDuringTheUpload_stopsItAndTheRootIsToldToCancel() throws Exception
	{
		IRootPrintJobHost host = rootRig();
		CountDownLatch uploading = new CountDownLatch(1);
		doAnswer(inv ->
		{
			uploading.countDown();
			BooleanSupplier cancelled = inv.getArgument(3);
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
			while (!cancelled.getAsBoolean() && System.nanoTime() < deadline)
				Thread.sleep(10);
			throw new PrinterConnectionException("upload cancelled");
		}).when(host).uploadJobFile(any(), any(), any(), any());

		CompletableFuture<Void> result = subsystem.startPrintJob(printer, job(List.of("G28")), p -> {});
		assertThat(uploading.await(5, TimeUnit.SECONDS)).isTrue();
		subsystem.cancelPrint(printer, ABORT_JOB_ID, List.of("G28"), true).get(5, TimeUnit.SECONDS);

		assertThat(failureOf(result)).isInstanceOf(CancellationException.class);
		verify(host, never()).startPrintJob(any());
		verify(host).cancelPrint(true);
		// A Root runs its own cancel sequence: nothing is streamed from here.
		assertThat(sentTypes()).doesNotContain(TxPacketTypeEnum.ABORT_PRINT, TxPacketTypeEnum.START_OF_DATA_FILE);
	}

	// -------------------------------------------------------------------------
	// Pause / resume
	// -------------------------------------------------------------------------

	@Test
	void pausePrint_sendsPauseOnARunningJob() throws Exception
	{
		usbRig();
		printer.applyCommanded(state -> state.withRunningPrintJobID(JOB_ID));

		subsystem.pausePrint(printer).get(5, TimeUnit.SECONDS);

		assertThat(sentTypes()).containsExactly(TxPacketTypeEnum.PAUSE_RESUME_PRINT);
		assertThat(sent.get(0).getMessagePayload()).isEqualTo("1");
	}

	@Test
	void pausePrint_withNothingRunning_isRejected() throws Exception
	{
		usbRig();

		assertThatThrownBy(() -> subsystem.pausePrint(printer)).isInstanceOf(IllegalStateException.class);
		assertThat(sent).isEmpty();
	}

	@Test
	void resumePrint_sendsResumeOnAPausedPrinter_andIsRejectedOtherwise() throws Exception
	{
		usbRig();
		assertThatThrownBy(() -> subsystem.resumePrint(printer)).isInstanceOf(IllegalStateException.class);

		PrinterState u = PrinterState.UNKNOWN;
		printer.updateState(new PrinterState(u.getNozzle0(), u.getNozzle1(), u.getBed(), 0, 0, false,
				u.getHead(), u.getReel0(), u.getReel1(), false, false, 0,
				u.getBusyStatus(), PauseStatus.PAUSED, u.getWhyAreWeWaitingState(),
				JOB_ID, 0, false, false, false, false, false), System.currentTimeMillis());
		subsystem.resumePrint(printer).get(5, TimeUnit.SECONDS);

		assertThat(sentTypes()).containsExactly(TxPacketTypeEnum.PAUSE_RESUME_PRINT);
		assertThat(sent.get(0).getMessagePayload()).isEqualTo("0");
	}

	// -------------------------------------------------------------------------
	// Cancel
	// -------------------------------------------------------------------------

	/** Puts the rig's printer into {@code pause} while it runs {@link #JOB_ID}. */
	private void setPauseStatus(PauseStatus pause)
	{
		PrinterState u = PrinterState.UNKNOWN;
		printer.updateState(new PrinterState(u.getNozzle0(), u.getNozzle1(), u.getBed(), 0, 0, false,
				u.getHead(), u.getReel0(), u.getReel1(), false, false, 0,
				u.getBusyStatus(), pause, u.getWhyAreWeWaitingState(),
				JOB_ID, 0, false, false, false, false, false), System.currentTimeMillis());
	}

	@Test
	void cancelPrint_ofARunningPrintThatIsNotPaused_isRejectedAndSentNothing() throws Exception
	{
		usbRig();
		for (PauseStatus pause : List.of(PauseStatus.NOT_PAUSED, PauseStatus.PAUSE_PENDING,
				PauseStatus.RESUME_PENDING, PauseStatus.SELFIE_PAUSE))
		{
			setPauseStatus(pause);
			assertThatThrownBy(() -> subsystem.cancelPrint(printer, ABORT_JOB_ID, List.of("G28 Y"), true))
					.as(pause.name()).isInstanceOf(IllegalStateException.class);
		}
		assertThat(sent).isEmpty();
	}

	@Test
	void root_cancelPrint_ofARunningPrintThatIsNotPaused_isRejectedWithoutAskingTheRoot() throws Exception
	{
		IRootPrintJobHost host = rootRig();
		setPauseStatus(PauseStatus.NOT_PAUSED);

		assertThatThrownBy(() -> subsystem.cancelPrint(printer, ABORT_JOB_ID, List.of("G28 Y"), false))
				.isInstanceOf(IllegalStateException.class);
		verify(host, never()).cancelPrint(anyBoolean());
	}

	@Test
	void usb_cancelPrint_switchesHeatersOff_aborts_thenRunsTheCancelMacro() throws Exception
	{
		usbRig();
		setPauseStatus(PauseStatus.PAUSED);

		CompletableFuture<Void> cancel = subsystem.cancelPrint(printer, ABORT_JOB_ID, List.of("G28 Y"), true);
		// The abort leaves a command pending; only a state poll clears it, so stand in for the poll.
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (!cancel.isDone() && System.nanoTime() < deadline)
		{
			printer.updateState(PrinterState.UNKNOWN, System.currentTimeMillis());
			Thread.sleep(20);
		}
		cancel.get(1, TimeUnit.SECONDS);

		assertThat(sentTypes()).containsExactly(
				TxPacketTypeEnum.EXECUTE_GCODE,
				TxPacketTypeEnum.EXECUTE_GCODE,
				TxPacketTypeEnum.ABORT_PRINT,
				TxPacketTypeEnum.START_OF_DATA_FILE,
				TxPacketTypeEnum.END_OF_DATA_FILE,
				TxPacketTypeEnum.INITIATE_PRINT);
		assertThat(sent.get(0).getMessagePayload()).isEqualTo("M140 S0\n");
		assertThat(sent.get(1).getMessagePayload()).isEqualTo("M104 S0\n");
		assertThat(sent.get(3).getMessagePayload()).isEqualTo(ABORT_JOB_ID);
	}

	@Test
	void usb_cancelPrint_whenThePrinterNeverGoesIdle_failsRatherThanHanging() throws Exception
	{
		usbRig();
		setPauseStatus(PauseStatus.PAUSED);

		CompletableFuture<Void> cancel = subsystem.cancelPrint(printer, ABORT_JOB_ID, List.of("G28 Y"), true);

		assertThat(failureOf(cancel)).isInstanceOf(java.util.concurrent.TimeoutException.class);
		assertThat(sentTypes()).doesNotContain(TxPacketTypeEnum.START_OF_DATA_FILE);
	}

	@Test
	void root_cancelPrint_asksTheRootToCancel_andSendsNoPacketsOfItsOwn() throws Exception
	{
		IRootPrintJobHost host = rootRig();
		setPauseStatus(PauseStatus.PAUSED);

		subsystem.cancelPrint(printer, ABORT_JOB_ID, List.of("G28 Y"), false).get(5, TimeUnit.SECONDS);

		verify(host).cancelPrint(false);
		assertThat(sent).isEmpty();
	}
}
