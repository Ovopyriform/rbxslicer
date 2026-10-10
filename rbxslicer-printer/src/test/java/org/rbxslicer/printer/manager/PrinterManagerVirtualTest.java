package org.rbxslicer.printer.manager;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.rbxslicer.material.MaterialType;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.definition.PrinterDefinitionLibrary;
import org.rbxslicer.printer.direct.UsbPrinterMonitor;
import org.rbxslicer.printer.virtual.VirtualPrinterConfig;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printhead.RbxPrintHead;
import org.mockito.Mockito;

/**
 * Integration-style tests for {@link PrinterManager#connectVirtual}, exercising a real
 * {@link PrinterConnectionFactory} + virtual connection end to end (unlike {@link PrinterManagerTest},
 * which mocks {@link IPrinterConnection}) — this is the path that has no hardware/network to fake.
 */
class PrinterManagerVirtualTest
{
	/** Runs submitted tasks synchronously on the calling thread. */
	private static final ExecutorService INLINE_EXECUTOR = new InlineExecutor();
	private static final java.util.function.Consumer<Runnable> INLINE_DISPATCHER = Runnable::run;
	private static final PrintHeadLibraryManager PRINT_HEADS = new PrintHeadLibraryManager(null);

	private static RbxPrintHead singleMaterialHead()
	{
		return PRINT_HEADS.findById("RBX01-SM").orElseThrow();
	}

	private static RbxMaterial pla()
	{
		return new RbxMaterial("RBX-PLA-NT001", "Robox PLA White", MaterialType.PLA, "Robox", "Generic",
				1.75f, 1.0f, 1.0f, 20, 55, 45, 210, 200, "FFFFFF", 24.5f, 240, false);
	}

	private static RbxMaterial abs()
	{
		return new RbxMaterial("RBX-ABS-BK001", "Robox ABS Black", MaterialType.ABS, "Robox", "Generic",
				1.75f, 0.95f, 1.0f, 60, 115, 125, 235, 245, "0A0A0D", 42.2f, 240, false);
	}

	private PrinterManager newManager()
	{
		return new PrinterManager(Mockito.mock(UsbPrinterMonitor.class), new PrinterConnectionFactory(),
				new PrinterDefinitionLibrary(), PRINT_HEADS,
				(identity, conn) -> new PrinterCommsChannel(conn, INLINE_EXECUTOR), INLINE_DISPATCHER);
	}

	@Test
	void connectVirtual_newPrinter_connectsWithResolvedDefinition()
	{
		PrinterManager manager = newManager();
		VirtualPrinterConfig config = new VirtualPrinterConfig("RBX01", "VP0001", "Test Virtual Printer",
				"FF8800", singleMaterialHead(), pla(), abs());

		manager.connectVirtual(config);

		assertThat(manager.getRegisteredPrinters()).hasSize(1);
		RegisteredPrinter printer = manager.getRegisteredPrinters().get(0);
		assertThat(printer.getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
		assertThat(printer.getType()).isEqualTo(ConnectionType.VIRTUAL);
		assertThat(printer.getIdentity()).isEqualTo("VP0001");
		assertThat(printer.getDefinition()).isPresent();
		assertThat(printer.getDefinition().get().getId()).isEqualTo("RBX01");
	}

	@Test
	void connectVirtual_alreadyConnected_noop()
	{
		PrinterManager manager = newManager();
		VirtualPrinterConfig config = new VirtualPrinterConfig("RBX01", "VP0001", "Test Virtual Printer",
				"FF8800", singleMaterialHead(), pla(), null);

		manager.connectVirtual(config);
		manager.connectVirtual(config);

		assertThat(manager.getRegisteredPrinters()).hasSize(1);
	}

	@Test
	void disconnect_isNoopForVirtualPrinter()
	{
		PrinterManager manager = newManager();
		VirtualPrinterConfig config = new VirtualPrinterConfig("RBX01", "VP0001", "Test Virtual Printer",
				"FF8800", singleMaterialHead(), pla(), null);

		manager.connectVirtual(config);
		manager.disconnect(manager.getRegisteredPrinters().get(0));

		assertThat(manager.getRegisteredPrinters()).hasSize(1);
		assertThat(manager.getRegisteredPrinters().get(0).getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
	}

	@Test
	void forgetVirtual_removesEntry_andConnectVirtualReAdds()
	{
		PrinterManager manager = newManager();
		VirtualPrinterConfig config = new VirtualPrinterConfig("RBX01", "VP0001", "Test Virtual Printer",
				"FF8800", singleMaterialHead(), pla(), null);

		manager.connectVirtual(config);
		manager.forgetVirtual(manager.getRegisteredPrinters().get(0));

		assertThat(manager.getRegisteredPrinters()).isEmpty();

		manager.connectVirtual(config);

		assertThat(manager.getRegisteredPrinters()).hasSize(1);
		assertThat(manager.getRegisteredPrinters().get(0).getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
	}

	@Test
	void connectVirtualByModel_connectsWithResolvedDefinitionAndDefaultHead()
	{
		PrinterManager manager = newManager();

		manager.connectVirtual("RBX01", "My Test Printer");

		assertThat(manager.getRegisteredPrinters()).hasSize(1);
		RegisteredPrinter printer = manager.getRegisteredPrinters().get(0);
		assertThat(printer.getType()).isEqualTo(ConnectionType.VIRTUAL);
		assertThat(printer.getDefinition()).isPresent();
		assertThat(printer.getDefinition().get().getId()).isEqualTo("RBX01");
		assertThat(printer.getVirtualConfig().getFriendlyName()).isEqualTo("My Test Printer");
		assertThat(printer.getVirtualConfig().getHead()).isNotNull()
				.extracting(RbxPrintHead::getId).isEqualTo("RBX01-SM");
	}

	@Test
	void connectVirtualByModel_twoOfSameModel_produceDistinctPrinters()
	{
		PrinterManager manager = newManager();

		manager.connectVirtual("RBX01", "First");
		manager.connectVirtual("RBX01", "Second");

		assertThat(manager.getRegisteredPrinters()).hasSize(2);
		assertThat(manager.getRegisteredPrinters())
				.extracting(RegisteredPrinter::getIdentity)
				.doesNotHaveDuplicates();
	}

	@Test
	void connectVirtualByModel_unknownModel_throwsAndTracksNothing()
	{
		PrinterManager manager = newManager();

		org.assertj.core.api.Assertions.assertThatIllegalArgumentException()
				.isThrownBy(() -> manager.connectVirtual("NOT-A-MODEL", "Whatever"));

		assertThat(manager.getRegisteredPrinters()).isEmpty();
	}

	@Test
	void connectVirtualByModel_blankDisplayName_fallsBackToDefinitionName()
	{
		PrinterManager manager = newManager();

		manager.connectVirtual("RBX01", "  ");

		assertThat(manager.getRegisteredPrinters().get(0).getVirtualConfig().getFriendlyName())
				.isEqualTo("Robox");
	}

	@Test
	void forgetVirtual_usbPrinter_throws()
	{
		PrinterManager manager = newManager();
		org.rbxslicer.printer.DiscoveredPrinter dp = new org.rbxslicer.printer.DiscoveredPrinter(
				"USB", "/dev/ttyACM0", "", "RBX01", "sm", "SN123", "D768", "My Robox", "FF8800");
		manager.onUsbDiscovery(List.of(dp));
		RegisteredPrinter usb = manager.getRegisteredPrinters().get(0);

		assertThat(usb.getType()).isEqualTo(ConnectionType.USB);
		org.assertj.core.api.Assertions.assertThatIllegalArgumentException()
				.isThrownBy(() -> manager.forgetVirtual(usb));
	}

	@Test
	void statePoll_reflectsConfiguredReels() throws Exception
	{
		PrinterManager manager = newManager();
		VirtualPrinterConfig config = new VirtualPrinterConfig("RBX01", "VP0001", "Test Virtual Printer",
				"FF8800", singleMaterialHead(), pla(), abs());

		manager.connectVirtual(config);
		RegisteredPrinter printer = manager.getRegisteredPrinters().get(0);

		PrinterStatePoll.poll(printer, INLINE_DISPATCHER, PRINT_HEADS, System::currentTimeMillis);
		awaitState(printer);

		assertThat(printer.getState().getReel0().getFilamentId()).isEqualTo("RBX-PLA-NT001");
		assertThat(printer.getState().getReel0().getMaterialType()).isEqualTo(MaterialType.PLA);
		assertThat(printer.getState().getReel1().getFilamentId()).isEqualTo("RBX-ABS-BK001");
		assertThat(printer.getState().getReel1().getMaterialType()).isEqualTo(MaterialType.ABS);
		assertThat(printer.getState().getHead().getHead()).isPresent()
				.get().extracting(RbxPrintHead::getId).isEqualTo("RBX01-SM");
	}

	private PrinterManager newManagerWithMaterials()
	{
		return new PrinterManager(Mockito.mock(UsbPrinterMonitor.class), new PrinterConnectionFactory(),
				new PrinterDefinitionLibrary(), PRINT_HEADS,
				(identity, conn) -> new PrinterCommsChannel(conn, INLINE_EXECUTOR), INLINE_DISPATCHER,
				new org.rbxslicer.material.MaterialLibraryManager(null), null);
	}

	private static RegisteredPrinter addVirtual(PrinterManager manager)
	{
		manager.connectVirtual("RBX01", "Test");
		return manager.getRegisteredPrinters().get(0);
	}

	/** Polls until {@code done} holds for the printer's state, or fails after 2s. */
	private static void pollUntil(RegisteredPrinter printer,
			java.util.function.Predicate<org.rbxslicer.printer.state.PrinterState> done) throws Exception
	{
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
		do
		{
			PrinterStatePoll.poll(printer, INLINE_DISPATCHER, PRINT_HEADS, System::currentTimeMillis);
			if (done.test(printer.getState()))
				return;
			Thread.sleep(5);
		}
		while (System.nanoTime() < deadline);
		throw new AssertionError("state never satisfied the condition: " + printer.getState());
	}

	@Test
	void setVirtualHead_swapsHeadOnNextPoll_evenThoughOneWasAlreadyKnown() throws Exception
	{
		PrinterManager manager = newManagerWithMaterials();
		RegisteredPrinter printer = addVirtual(manager);
		pollUntil(printer, st -> st.getHead().getTypeCode().equals("RBX01-SM"));

		manager.setVirtualHead(printer, "RBX01-DM");

		pollUntil(printer, st -> st.getHead().getTypeCode().equals("RBX01-DM"));
	}

	@Test
	void setVirtualHead_headNotCompatibleOrUnknown_rejected()
	{
		PrinterManager manager = newManagerWithMaterials();
		RegisteredPrinter printer = addVirtual(manager);

		org.assertj.core.api.Assertions.assertThatThrownBy(() -> manager.setVirtualHead(printer, "NOPE"))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(printer.getVirtualConfig().getHead().getId()).isEqualTo("RBX01-SM");
	}

	@Test
	void setVirtualReel_loadsAndEmptiesReel() throws Exception
	{
		PrinterManager manager = newManagerWithMaterials();
		RegisteredPrinter printer = addVirtual(manager);
		pollUntil(printer, st -> st.getReel0().getFilamentId().isEmpty());

		manager.setVirtualReel(printer, 0, "RBX-PLA-NT001", true);
		pollUntil(printer, st -> st.getReel0().getFilamentId().equals("RBX-PLA-NT001"));

		manager.setVirtualReel(printer, 0, null, true);
		pollUntil(printer, st -> st.getReel0().getFilamentId().isEmpty());
	}

	@Test
	void setVirtualReel_filledMaterialOnSoftHead_rejectedUnlessRuleOff()
	{
		PrinterManager manager = newManagerWithMaterials();
		RegisteredPrinter printer = addVirtual(manager);

		org.assertj.core.api.Assertions
				.assertThatThrownBy(() -> manager.setVirtualReel(printer, 0, "RBX-PTG-CFBK1", true))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("hardened");
		assertThat(printer.getVirtualConfig().getReel0()).isNull();

		manager.setVirtualReel(printer, 0, "RBX-PTG-CFBK1", false);
		assertThat(printer.getVirtualConfig().getReel0().getId()).isEqualTo("RBX-PTG-CFBK1");
	}

	@Test
	void setVirtualReel_filledMaterialOnHardenedHead_allowed()
	{
		PrinterManager manager = newManagerWithMaterials();
		RegisteredPrinter printer = addVirtual(manager);
		manager.setVirtualHead(printer, "RBXDV-S1");

		manager.setVirtualReel(printer, 0, "RBX-PTG-CFBK1", true);

		assertThat(printer.getVirtualConfig().getReel0().getId()).isEqualTo("RBX-PTG-CFBK1");
	}

	@Test
	void connectVirtualWithHead_fitsRequestedHead_andRejectsIncompatible()
	{
		PrinterManager manager = newManagerWithMaterials();

		manager.connectVirtual("RBX01", "Dual", "RBX01-DM");

		assertThat(manager.getRegisteredPrinters().get(0).getVirtualConfig().getHead().getId())
				.isEqualTo("RBX01-DM");
		org.assertj.core.api.Assertions
				.assertThatThrownBy(() -> manager.connectVirtual("RBX01", "Bad", "NOPE"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	/** Blocks the calling thread until {@code printer}'s state stops being {@code UNKNOWN}. */
	private static void awaitState(RegisteredPrinter printer) throws Exception
	{
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
		while (printer.getState() == org.rbxslicer.printer.state.PrinterState.UNKNOWN)
		{
			if (System.nanoTime() > deadline)
				throw new AssertionError("state was never updated");
			Thread.sleep(5);
		}
	}

	// -------------------------------------------------------------------------
	// Inline executor — runs submitted tasks synchronously on the calling thread
	// -------------------------------------------------------------------------

	private static final class InlineExecutor implements ExecutorService
	{
		@Override public void execute(Runnable command) { command.run(); }
		@Override public Future<?> submit(Runnable task) { task.run(); return java.util.concurrent.CompletableFuture.completedFuture(null); }
		@Override public <T> Future<T> submit(Callable<T> task) { try { return java.util.concurrent.CompletableFuture.completedFuture(task.call()); } catch (Exception e) { throw new RuntimeException(e); } }
		@Override public <T> Future<T> submit(Runnable task, T result) { task.run(); return java.util.concurrent.CompletableFuture.completedFuture(result); }
		@Override public void shutdown() {}
		@Override public List<Runnable> shutdownNow() { return List.of(); }
		@Override public boolean isShutdown() { return false; }
		@Override public boolean isTerminated() { return false; }
		@Override public boolean awaitTermination(long timeout, TimeUnit unit) { return true; }
		@Override public <T> List<Future<T>> invokeAll(java.util.Collection<? extends Callable<T>> tasks) { throw new UnsupportedOperationException(); }
		@Override public <T> List<Future<T>> invokeAll(java.util.Collection<? extends Callable<T>> tasks, long timeout, TimeUnit unit) { throw new UnsupportedOperationException(); }
		@Override public <T> T invokeAny(java.util.Collection<? extends Callable<T>> tasks) { throw new UnsupportedOperationException(); }
		@Override public <T> T invokeAny(java.util.Collection<? extends Callable<T>> tasks, long timeout, TimeUnit unit) { throw new UnsupportedOperationException(); }
	}
}
