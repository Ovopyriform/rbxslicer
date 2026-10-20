package org.rbxslicer.printer.manager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.rbxslicer.material.MaterialType;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.definition.RbxPrinterEdition;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.protocol.domain.HeaterMode;
import org.rbxslicer.printer.protocol.packet.rx.HeadEEPROMDataResponse;
import org.rbxslicer.printer.protocol.packet.rx.ReelEEPROM0DataResponse;
import org.rbxslicer.printer.protocol.packet.rx.StatusResponse;
import org.rbxslicer.printer.protocol.packet.tx.TxPacketTypeEnum;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.state.ReelState;
import org.rbxslicer.printhead.PrintHeadLibraryManager;

/**
 * Unit tests for {@link PrinterStatePoll} — the per-printer sequence
 * {@link PrinterStatePollService} runs each tick to refresh {@link RegisteredPrinter#getState()}.
 */
class PrinterStatePollTest
{
	private static DiscoveredPrinter usbPrinter()
	{
		return new DiscoveredPrinter("USB", "/dev/ttyACM0", "", "RBX01", "sm", "0001", "D768", "My Robox", "FF8800");
	}

	private static RbxPrinter definitionWithCompatibleHeads(String... heads)
	{
		return new RbxPrinter("RBX01", "Robox",
				List.of(new RbxPrinterEdition("BK", "Robox (UK)")),
				List.of(heads), 210, 150, 100);
	}

	private static RegisteredPrinter printerWith(IPrinterConnection conn, RbxPrinter definition)
	{
		PrinterCommsChannel channel = new PrinterCommsChannel(conn, INLINE_EXECUTOR);
		return new RegisteredPrinter("0001", usbPrinter(), channel, definition);
	}

	private static final ExecutorService INLINE_EXECUTOR = new InlineExecutor();
	private static final PrintHeadLibraryManager PRINT_HEADS = new PrintHeadLibraryManager(null);

	private static StatusResponse statusWith(EEPROMState headState, EEPROMState reel0State, EEPROMState reel1State)
	{
		StatusResponse status = new StatusResponse();
		status.setHeadEEPROMState(headState);
		status.setReel0EEPROMState(reel0State);
		status.setReel1EEPROMState(reel1State);
		status.setNozzle0HeaterMode(HeaterMode.NORMAL);
		status.setNozzle0Temperature(205);
		status.setNozzle0TargetTemperature(210);
		status.setBedTemperature(58);
		status.setBedTargetTemperature(60);
		return status;
	}

	/** Blocks the calling thread until {@code printer}'s state stops being {@link PrinterState#UNKNOWN}. */
	private static PrinterState awaitState(RegisteredPrinter printer) throws Exception
	{
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
		while (printer.getState() == PrinterState.UNKNOWN)
		{
			if (System.nanoTime() > deadline)
				throw new AssertionError("state was never updated");
			Thread.sleep(5);
		}
		return printer.getState();
	}

	@Test
	void statusOnly_noHeadOrReel_composesTemperaturesAndAbsentHeadReel() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		when(conn.send(any())).thenReturn(
				statusWith(EEPROMState.NOT_PRESENT, EEPROMState.NOT_PRESENT, EEPROMState.NOT_PRESENT));
		RegisteredPrinter printer = printerWith(conn, definitionWithCompatibleHeads("RBX01-SM"));

		PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);
		PrinterState state = awaitState(printer);

		assertThat(state.getNozzle0().getMode()).isEqualTo(HeaterMode.NORMAL);
		assertThat(state.getNozzle0().getCurrentTemperature()).isEqualTo(205);
		assertThat(state.getNozzle0().getTargetTemperature()).isEqualTo(210);
		assertThat(state.getBed().getCurrentTemperature()).isEqualTo(58);
		assertThat(state.getHead()).isSameAs(HeadState.ABSENT);
		assertThat(state.getReel0().getEepromState()).isEqualTo(EEPROMState.NOT_PRESENT);
		assertThat(state.getReel1().getEepromState()).isEqualTo(EEPROMState.NOT_PRESENT);

		// Only STATUS_REQUEST was sent — no EEPROM reads when nothing is present
		verify(conn).send(argThat(TxPacketTypeEnum.STATUS_REQUEST));
		verify(conn, never()).send(argThat(TxPacketTypeEnum.READ_HEAD_EEPROM));
	}

	@Test
	void aUsbPoll_alsoSendsReportErrors_beforeTheStatusRequest() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		when(conn.getType()).thenReturn(ConnectionType.USB);
		when(conn.send(any())).thenReturn(
				statusWith(EEPROMState.NOT_PRESENT, EEPROMState.NOT_PRESENT, EEPROMState.NOT_PRESENT));
		RegisteredPrinter printer = printerWith(conn, definitionWithCompatibleHeads("RBX01-SM"));

		PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);
		awaitState(printer);

		// The firmware's host watchdog is fed by REPORT_ERRORS; it must not wait on the status round trip.
		InOrder order = inOrder(conn);
		order.verify(conn).send(argThat(TxPacketTypeEnum.REPORT_ERRORS));
		order.verify(conn).send(argThat(TxPacketTypeEnum.STATUS_REQUEST));
	}

	@Test
	void aNetworkPoll_doesNotSendReportErrors_becauseTheRootPollsItsOwnPrinter() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		when(conn.getType()).thenReturn(ConnectionType.NETWORK);
		when(conn.send(any())).thenReturn(
				statusWith(EEPROMState.NOT_PRESENT, EEPROMState.NOT_PRESENT, EEPROMState.NOT_PRESENT));
		RegisteredPrinter printer = printerWith(conn, definitionWithCompatibleHeads("RBX01-SM"));

		PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);
		awaitState(printer);

		verify(conn, never()).send(argThat(TxPacketTypeEnum.REPORT_ERRORS));
	}

	@Test
	void headProgrammed_readsHeadEeprom_andFlagsCompatible() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		when(conn.send(argThat(TxPacketTypeEnum.STATUS_REQUEST))).thenReturn(
				statusWith(EEPROMState.PROGRAMMED, EEPROMState.NOT_PRESENT, EEPROMState.NOT_PRESENT));

		HeadEEPROMDataResponse headResponse = new HeadEEPROMDataResponse();
		headResponse.setHeadTypeCode("RBX01-SM");
		headResponse.setUniqueID("ABCDEF0123456789ABCDEF01");
		when(conn.send(argThat(TxPacketTypeEnum.READ_HEAD_EEPROM))).thenReturn(headResponse);

		RegisteredPrinter printer = printerWith(conn, definitionWithCompatibleHeads("RBX01-SM"));

		PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);
		PrinterState state = awaitState(printer);

		assertThat(state.getHead().getTypeCode()).isEqualTo("RBX01-SM");
		assertThat(state.getHead().getEepromState()).isEqualTo(EEPROMState.PROGRAMMED);
		assertThat(state.getHead().isCompatible()).isTrue();
		assertThat(state.getHead().getHead()).isPresent()
				.get().extracting(org.rbxslicer.printhead.RbxPrintHead::getId).isEqualTo("RBX01-SM");
	}

	@Test
	void headProgrammed_notInCompatibleHeadsList_flagsIncompatible() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		when(conn.send(argThat(TxPacketTypeEnum.STATUS_REQUEST))).thenReturn(
				statusWith(EEPROMState.PROGRAMMED, EEPROMState.NOT_PRESENT, EEPROMState.NOT_PRESENT));

		HeadEEPROMDataResponse headResponse = new HeadEEPROMDataResponse();
		headResponse.setHeadTypeCode("RBX01-DM"); // not in the printer's compatible-heads list
		headResponse.setUniqueID("ABCDEF0123456789ABCDEF01");
		when(conn.send(argThat(TxPacketTypeEnum.READ_HEAD_EEPROM))).thenReturn(headResponse);

		RegisteredPrinter printer = printerWith(conn, definitionWithCompatibleHeads("RBX01-SM"));

		PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);
		PrinterState state = awaitState(printer);

		assertThat(state.getHead().getTypeCode()).isEqualTo("RBX01-DM");
		assertThat(state.getHead().isCompatible()).isFalse();
	}

	@Test
	void reel0Programmed_readsReelEeprom_capturesMaterialIdentity() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		when(conn.send(argThat(TxPacketTypeEnum.STATUS_REQUEST))).thenReturn(
				statusWith(EEPROMState.NOT_PRESENT, EEPROMState.PROGRAMMED, EEPROMState.NOT_PRESENT));

		ReelEEPROM0DataResponse reelResponse = new ReelEEPROM0DataResponse();
		reelResponse.setFilamentID("RBX-PLA-NT001");
		reelResponse.setMaterialType(MaterialType.PLA);
		reelResponse.setFriendlyName("Natural White PLA");
		reelResponse.setDisplayColourHex("FFFFFF");
		when(conn.send(argThat(TxPacketTypeEnum.READ_REEL_0_EEPROM))).thenReturn(reelResponse);

		RegisteredPrinter printer = printerWith(conn, definitionWithCompatibleHeads("RBX01-SM"));

		PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);
		PrinterState state = awaitState(printer);

		assertThat(state.getReel0().getFilamentId()).isEqualTo("RBX-PLA-NT001");
		assertThat(state.getReel0().getMaterialType()).isEqualTo(MaterialType.PLA);
		assertThat(state.getReel0().getFriendlyName()).isEqualTo("Natural White PLA");
		assertThat(state.getReel1().getEepromState()).isEqualTo(EEPROMState.NOT_PRESENT);
	}

	@Test
	void reelRemaining_isCaptured_andReReadOnlyWhenAPrintEnds() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		StatusResponse printing = statusWith(EEPROMState.NOT_PRESENT, EEPROMState.PROGRAMMED, EEPROMState.NOT_PRESENT);
		printing.setRunningPrintJobID("JOB1");
		StatusResponse idle = statusWith(EEPROMState.NOT_PRESENT, EEPROMState.PROGRAMMED, EEPROMState.NOT_PRESENT);

		ReelEEPROM0DataResponse reelResponse = new ReelEEPROM0DataResponse();
		reelResponse.setFilamentID("RBX-PLA-NT001");
		reelResponse.setMaterialType(MaterialType.PLA);
		reelResponse.setFriendlyName("Natural White PLA");
		reelResponse.setDisplayColourHex("FFFFFF");
		reelResponse.setRemainingFilament(200000f);
		when(conn.send(argThat(TxPacketTypeEnum.READ_REEL_0_EEPROM))).thenReturn(reelResponse);

		RegisteredPrinter printer = printerWith(conn, definitionWithCompatibleHeads("RBX01-SM"));

		when(conn.send(argThat(TxPacketTypeEnum.STATUS_REQUEST))).thenReturn(printing);
		PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);
		awaitState(printer);
		assertThat(printer.getState().getReel0().getRemainingFilamentMm()).isEqualTo(200000f);

		// Mid-print ticks don't re-read.
		PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);
		Thread.sleep(50);
		verify(conn, org.mockito.Mockito.times(1)).send(argThat(TxPacketTypeEnum.READ_REEL_0_EEPROM));

		// Print ends: the firmware has used filament, so the reel is read again.
		reelResponse.setRemainingFilament(150000f);
		when(conn.send(argThat(TxPacketTypeEnum.STATUS_REQUEST))).thenReturn(idle);
		PrinterState before = printer.getState();
		PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);
		waitUntilChanged(printer, before);

		verify(conn, org.mockito.Mockito.times(2)).send(argThat(TxPacketTypeEnum.READ_REEL_0_EEPROM));
		assertThat(printer.getState().getReel0().getRemainingFilamentMm()).isEqualTo(150000f);

		// Idle ticks afterwards don't re-read.
		PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);
		Thread.sleep(50);
		verify(conn, org.mockito.Mockito.times(2)).send(argThat(TxPacketTypeEnum.READ_REEL_0_EEPROM));
	}

	@Test
	void rememberedHead_isReReadOnFirstPoll_soASwapWhileOfflineIsNotMissed() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		// Same EEPROM presence as when the head was remembered — only a re-read can tell it changed.
		when(conn.send(any())).thenReturn(
				statusWith(EEPROMState.PROGRAMMED, EEPROMState.NOT_PRESENT, EEPROMState.NOT_PRESENT));
		HeadEEPROMDataResponse swapped = new HeadEEPROMDataResponse();
		swapped.setHeadTypeCode("RBX01-DM");
		swapped.setUniqueID("FEDCBA9876543210FEDCBA98");
		when(conn.send(argThat(TxPacketTypeEnum.READ_HEAD_EEPROM))).thenReturn(swapped);

		RegisteredPrinter printer = printerWith(conn, definitionWithCompatibleHeads("RBX01-SM", "RBX01-DM"));
		printer.restoreLoaded(new HeadState(EEPROMState.PROGRAMMED, "RBX01-SM", "OLD", true, null),
				ReelState.absent(0), ReelState.absent(1));

		PrinterState remembered = printer.getState();

		PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);
		waitUntilChanged(printer, remembered);

		assertThat(printer.getState().getHead().getTypeCode()).isEqualTo("RBX01-DM");
		assertThat(printer.isLoadedUnverified()).isFalse();
	}

	@Test
	void headAlreadyKnown_noPresenceTransition_doesNotReReadEeprom() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		when(conn.send(any())).thenReturn(
				statusWith(EEPROMState.PROGRAMMED, EEPROMState.NOT_PRESENT, EEPROMState.NOT_PRESENT));

		HeadEEPROMDataResponse headResponse = new HeadEEPROMDataResponse();
		headResponse.setHeadTypeCode("RBX01-SM");
		headResponse.setUniqueID("ABCDEF0123456789ABCDEF01");
		when(conn.send(argThat(TxPacketTypeEnum.READ_HEAD_EEPROM))).thenReturn(headResponse);

		RegisteredPrinter printer = printerWith(conn, definitionWithCompatibleHeads("RBX01-SM"));

		// First poll: head transitions to present → EEPROM read fires once
		PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);
		awaitState(printer);
		verify(conn, org.mockito.Mockito.times(1)).send(argThat(TxPacketTypeEnum.READ_HEAD_EEPROM));

		// Second poll: still PROGRAMMED, identity already known → no re-read
		PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);
		Thread.sleep(50);
		verify(conn, org.mockito.Mockito.times(1)).send(argThat(TxPacketTypeEnum.READ_HEAD_EEPROM));
	}

	@Test
	void headRemoved_afterBeingPresent_revertsToAbsent() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);

		HeadEEPROMDataResponse headResponse = new HeadEEPROMDataResponse();
		headResponse.setHeadTypeCode("RBX01-SM");
		headResponse.setUniqueID("ABCDEF0123456789ABCDEF01");
		when(conn.send(argThat(TxPacketTypeEnum.READ_HEAD_EEPROM))).thenReturn(headResponse);

		RegisteredPrinter printer = printerWith(conn, definitionWithCompatibleHeads("RBX01-SM"));

		when(conn.send(argThat(TxPacketTypeEnum.STATUS_REQUEST))).thenReturn(
				statusWith(EEPROMState.PROGRAMMED, EEPROMState.NOT_PRESENT, EEPROMState.NOT_PRESENT));
		PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);
		awaitState(printer);
		assertThat(printer.getState().getHead().getTypeCode()).isEqualTo("RBX01-SM");

		when(conn.send(argThat(TxPacketTypeEnum.STATUS_REQUEST))).thenReturn(
				statusWith(EEPROMState.NOT_PRESENT, EEPROMState.NOT_PRESENT, EEPROMState.NOT_PRESENT));
		PrinterState before = printer.getState();
		PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);
		waitUntilChanged(printer, before);

		assertThat(printer.getState().getHead()).isSameAs(HeadState.ABSENT);
	}

	@Test
	void secondPollSkipped_whilePreviousStillInFlight() throws Exception
	{
		// Backpressure guard: a printer whose exchange latency outlasts the poll period must not
		// accumulate queued sends on its channel — the overlapping tick is skipped instead.
		IPrinterConnection conn = mock(IPrinterConnection.class);
		CountDownLatch entered = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		when(conn.send(any())).thenAnswer(inv ->
		{
			entered.countDown();
			release.await(2, TimeUnit.SECONDS);
			return statusWith(EEPROMState.NOT_PRESENT, EEPROMState.NOT_PRESENT, EEPROMState.NOT_PRESENT);
		});

		ExecutorService realExecutor = Executors.newSingleThreadExecutor();
		try
		{
			PrinterCommsChannel channel = new PrinterCommsChannel(conn, realExecutor);
			RegisteredPrinter printer =
					new RegisteredPrinter("0001", usbPrinter(), channel, definitionWithCompatibleHeads("RBX01-SM"));

			PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);
			assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();

			// Fired while the first tick's send() is still blocked — must be skipped, not queued.
			PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);

			release.countDown();
			awaitState(printer);

			verify(conn, org.mockito.Mockito.times(1)).send(any());
		}
		finally
		{
			realExecutor.shutdownNow();
		}
	}

	@Test
	void statusReadFails_stateUnchanged() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		when(conn.send(any())).thenThrow(new PrinterConnectionException("timeout"));
		RegisteredPrinter printer = printerWith(conn, definitionWithCompatibleHeads("RBX01-SM"));

		PrinterStatePoll.poll(printer, Runnable::run, PRINT_HEADS, System::currentTimeMillis);
		Thread.sleep(50);

		assertThat(printer.getState()).isSameAs(PrinterState.UNKNOWN);
	}

	private static void waitUntilChanged(RegisteredPrinter printer, PrinterState before) throws Exception
	{
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
		while (printer.getState() == before)
		{
			if (System.nanoTime() > deadline)
				throw new AssertionError("state never changed");
			Thread.sleep(5);
		}
	}

	/** Matches a TX packet by its {@link TxPacketTypeEnum}, since the factory instances aren't equal. */
	private static org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket argThat(TxPacketTypeEnum type)
	{
		return org.mockito.ArgumentMatchers.argThat(tx -> tx != null && tx.getPacketType() == type);
	}

	/** Runs submitted tasks synchronously on the calling thread. */
	private static final class InlineExecutor implements ExecutorService
	{
		@Override public void execute(Runnable command) { command.run(); }
		@Override public java.util.concurrent.Future<?> submit(Runnable task) { task.run(); return java.util.concurrent.CompletableFuture.completedFuture(null); }
		@Override public <T> java.util.concurrent.Future<T> submit(java.util.concurrent.Callable<T> task) { try { return java.util.concurrent.CompletableFuture.completedFuture(task.call()); } catch (Exception e) { throw new RuntimeException(e); } }
		@Override public <T> java.util.concurrent.Future<T> submit(Runnable task, T result) { task.run(); return java.util.concurrent.CompletableFuture.completedFuture(result); }
		@Override public void shutdown() {}
		@Override public List<Runnable> shutdownNow() { return List.of(); }
		@Override public boolean isShutdown() { return false; }
		@Override public boolean isTerminated() { return false; }
		@Override public boolean awaitTermination(long timeout, TimeUnit unit) { return true; }
		@Override public <T> List<java.util.concurrent.Future<T>> invokeAll(java.util.Collection<? extends java.util.concurrent.Callable<T>> tasks) { throw new UnsupportedOperationException(); }
		@Override public <T> List<java.util.concurrent.Future<T>> invokeAll(java.util.Collection<? extends java.util.concurrent.Callable<T>> tasks, long timeout, TimeUnit unit) { throw new UnsupportedOperationException(); }
		@Override public <T> T invokeAny(java.util.Collection<? extends java.util.concurrent.Callable<T>> tasks) { throw new UnsupportedOperationException(); }
		@Override public <T> T invokeAny(java.util.Collection<? extends java.util.concurrent.Callable<T>> tasks, long timeout, TimeUnit unit) { throw new UnsupportedOperationException(); }
	}
}
