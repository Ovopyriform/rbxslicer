package org.rbxslicer.printer.manager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.withSettings;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.definition.RbxPrinterEdition;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.protocol.domain.BusyStatus;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.protocol.packet.rx.StatusResponse;
import org.rbxslicer.printhead.PrintHeadLibraryManager;

/**
 * Unit tests for {@link PrinterStatePollService}'s per-tick scheduling (driven by
 * {@link PrinterPollPolicy}) and liveness detection (see its own class Javadoc's "Liveness"
 * section). Drives {@link PrinterStatePollService#tick()} directly with a fake clock and a fake
 * active-printer identity, rather than a real scheduler thread — deterministic, and fast.
 *
 * <p>{@link InlineExecutor} + an inline {@code fxDispatcher} (both synchronous) mean every poll
 * this test fires completes — success or failure — before {@code tick()} itself returns, so
 * assertions immediately after a {@code tick()} call see that tick's full effect.
 */
class PrinterStatePollServiceTest
{
	private static final PrintHeadLibraryManager PRINT_HEADS = new PrintHeadLibraryManager(null);
	private static final ExecutorService INLINE_EXECUTOR = new InlineExecutor();

	private static DiscoveredPrinter usbPrinter(String serial)
	{
		return new DiscoveredPrinter("USB", "/dev/ttyACM0", "", "RBX01", "sm", serial, "D768", "My Robox", "FF8800");
	}

	private static RbxPrinter definition()
	{
		return new RbxPrinter("RBX01", "Robox", List.of(new RbxPrinterEdition("BK", "Robox (UK)")),
				List.of("RBX01-SM"), 210, 150, 100);
	}

	/** A {@code CONNECTED} tracked printer over {@code conn} — {@code setStatus} resets its poll bookkeeping. */
	private static RegisteredPrinter connectedPrinter(String identity, IPrinterConnection conn)
	{
		PrinterCommsChannel channel = new PrinterCommsChannel(conn, INLINE_EXECUTOR);
		RegisteredPrinter p = new RegisteredPrinter(identity, usbPrinter(identity), channel, definition());
		p.setStatus(ConnectionStatus.CONNECTED);
		return p;
	}

	private static StatusResponse idleStatus()
	{
		StatusResponse status = new StatusResponse();
		status.setHeadEEPROMState(EEPROMState.NOT_PRESENT);
		status.setReel0EEPROMState(EEPROMState.NOT_PRESENT);
		status.setReel1EEPROMState(EEPROMState.NOT_PRESENT);
		return status; // busy/pause/waiting/job fields already default to "idle"
	}

	private static StatusResponse busyStatus()
	{
		StatusResponse status = idleStatus();
		status.setBusyStatus(BusyStatus.BUSY);
		return status;
	}

	// -------------------------------------------------------------------------
	// Scheduling
	// -------------------------------------------------------------------------

	@Test
	void activePrinter_busy_pollsEveryBaseTick() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		when(conn.send(any())).thenReturn(busyStatus());
		RegisteredPrinter printer = connectedPrinter("0001", conn);

		AtomicLong clock = new AtomicLong(0);
		PrinterStatePollService service = new PrinterStatePollService(
				() -> List.of(printer), Runnable::run, PRINT_HEADS, () -> "0001", clock::get, 1);
		service.markRunningForTest();

		service.tick(); // t=0
		clock.set(1000);
		service.tick(); // t=1000
		clock.set(2000);
		service.tick(); // t=2000

		// ACTIVE_BUSY == the 1s base tick itself, so a busy active printer is polled every tick.
		verify(conn, times(3)).send(any());
	}

	@Test
	void backgroundIdlePrinter_pollsEveryTenthBaseTickOnceIdleIsObserved() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		List<Long> sendTimes = new ArrayList<>();
		AtomicLong clock = new AtomicLong(0);
		when(conn.send(any())).thenAnswer(inv ->
		{
			sendTimes.add(clock.get());
			return idleStatus();
		});
		RegisteredPrinter printer = connectedPrinter("0002", conn);

		// No active printer at all — this one is always "background".
		PrinterStatePollService service = new PrinterStatePollService(
				() -> List.of(printer), Runnable::run, PRINT_HEADS, () -> null, clock::get, 1);
		service.markRunningForTest();

		for (long t = 0; t <= 25_000; t += 1000)
		{
			clock.set(t);
			service.tick();
		}

		// t=0: first-ever poll (still UNKNOWN, so treated as not-idle — BACKGROUND_BUSY's 5s).
		// t=5000: now observed idle — BACKGROUND_IDLE's 10s takes over from here.
		// t=15000, t=25000: steady 10s cadence.
		assertThat(sendTimes).containsExactly(0L, 5000L, 15000L, 25000L);
	}

	@Test
	void becomingActive_isPolledOnTheVeryNextTick_evenIfNotYetDueUnderBackground() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		when(conn.send(any())).thenReturn(idleStatus());
		RegisteredPrinter printer = connectedPrinter("0003", conn);

		AtomicLong clock = new AtomicLong(0);
		AtomicReference<String> active = new AtomicReference<>(null);
		PrinterStatePollService service = new PrinterStatePollService(
				() -> List.of(printer), Runnable::run, PRINT_HEADS, active::get, clock::get, 1);
		service.markRunningForTest();

		service.tick(); // t=0 — background, first poll, becomes idle
		clock.set(5000);
		service.tick(); // t=5000 — due under BACKGROUND_BUSY; now idle, re-armed for +10s
		assertThat(printer.getNextPollDueAt()).isEqualTo(15_000L);

		clock.set(6000);
		active.set("0003"); // promoted to active — not due again until t=15000 under the old schedule
		service.tick(); // t=6000

		verify(conn, times(3)).send(any()); // t=0, t=5000, and this forced t=6000 poll
		assertThat(printer.getNextPollDueAt()).isEqualTo(7000L); // ACTIVE_BUSY (1s) took over immediately
	}

	@Test
	void disconnectedPrinter_isNeitherPolledNorReported() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		PrinterCommsChannel channel = new PrinterCommsChannel(conn, INLINE_EXECUTOR);
		RegisteredPrinter printer = new RegisteredPrinter("0006", usbPrinter("0006"), channel, definition());
		// left DISCONNECTED — never moved to CONNECTED

		AtomicLong clock = new AtomicLong(0);
		List<List<String>> results = new ArrayList<>();
		PrinterStatePollService service = new PrinterStatePollService(
				() -> List.of(printer), Runnable::run, PRINT_HEADS, () -> null, clock::get, 1);
		service.markRunningForTest();
		service.setOnResult(results::add);

		service.tick();

		// RegisteredPrinter's/PrinterCommsChannel's own construction already called getType() —
		// this asserts specifically that no exchange was attempted, not that the mock is untouched.
		verify(conn, never()).send(any());
		assertThat(results).isEmpty();
	}

	@Test
	void statePushingPrinter_isNeverPolledOrDeclaredDead() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class, withSettings().extraInterfaces(IStatePushSource.class));
		RegisteredPrinter printer = connectedPrinter("0007", conn);
		for (int i = 0; i < 5; i++)
			printer.recordPollFailure(); // would exceed the dead-after-failures limit for a polled printer

		AtomicLong clock = new AtomicLong(0);
		List<List<String>> results = new ArrayList<>();
		PrinterStatePollService service = new PrinterStatePollService(
				() -> List.of(printer), Runnable::run, PRINT_HEADS, () -> "0007", clock::get, 1);
		service.markRunningForTest();
		service.setOnResult(results::add);

		service.tick();

		verify(conn, never()).send(any());
		assertThat(results).isEmpty();
	}

	// -------------------------------------------------------------------------
	// Liveness
	// -------------------------------------------------------------------------

	@Test
	void threeConsecutiveFailures_reportsIdentityAsDeadOnceRecorded() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		when(conn.send(any())).thenThrow(new PrinterConnectionException("timeout"));
		RegisteredPrinter printer = connectedPrinter("0004", conn);

		AtomicLong clock = new AtomicLong(0);
		List<List<String>> results = new ArrayList<>();
		PrinterStatePollService service = new PrinterStatePollService(
				() -> List.of(printer), Runnable::run, PRINT_HEADS, () -> "0004", clock::get, 1);
		service.markRunningForTest();
		service.setOnResult(results::add);

		service.tick(); // t=0 — fails (1)
		clock.set(1000);
		service.tick(); // t=1000 — fails (2)
		clock.set(2000);
		service.tick(); // t=2000 — fails (3), recorded; a dead-check on THIS tick still saw only 2
		assertThat(results).isEmpty();

		clock.set(3000);
		service.tick(); // t=3000 — this tick's dead-check now sees the 3rd failure
		assertThat(results).hasSize(1);
		assertThat(results.get(0)).containsExactly("0004");
	}

	/** Ticks once a second, failing every poll, and returns the number of ticks before {@code printer} was reported dead. */
	private static int ticksUntilDead(RegisteredPrinter printer, String identity)
	{
		AtomicLong clock = new AtomicLong(0);
		List<List<String>> results = new ArrayList<>();
		PrinterStatePollService service = new PrinterStatePollService(
				() -> List.of(printer), Runnable::run, PRINT_HEADS, () -> identity, clock::get, 1);
		service.markRunningForTest();
		service.setOnResult(results::add);

		for (int tick = 1; tick <= 20; tick++)
		{
			service.tick();
			if (!results.isEmpty())
				return tick;
			clock.addAndGet(1000);
		}
		return -1;
	}

	@Test
	void printerBehindUnstableRoot_getsWiderToleranceBeforeBeingDeclaredDead() throws Exception
	{
		IPrinterConnection stableConn = mock(IPrinterConnection.class);
		when(stableConn.send(any())).thenThrow(new PrinterConnectionException("timeout"));
		RegisteredPrinter stable = connectedPrinter("0006", stableConn);
		RegisteredServer stableRoot = mock(RegisteredServer.class);
		stable.setConnectedVia(stableRoot);

		IPrinterConnection flakyConn = mock(IPrinterConnection.class);
		when(flakyConn.send(any())).thenThrow(new PrinterConnectionException("timeout"));
		RegisteredPrinter flaky = connectedPrinter("0007", flakyConn);
		RegisteredServer flakyRoot = mock(RegisteredServer.class);
		when(flakyRoot.isNetworkUnstable()).thenReturn(true);
		flaky.setConnectedVia(flakyRoot);

		int stableTicks = ticksUntilDead(stable, "0006");
		int flakyTicks = ticksUntilDead(flaky, "0007");

		assertThat(stableTicks).isPositive();
		assertThat(flakyTicks).isGreaterThan(stableTicks);
		assertThat(flakyTicks - stableTicks)
				.isEqualTo(PrinterStatePollService.UNSTABLE_DEAD_AFTER_CONSECUTIVE_FAILURES
						- PrinterStatePollService.DEAD_AFTER_CONSECUTIVE_FAILURES);
	}

	@Test
	void noSuccessfulPollWithinDeadline_reportsIdentityAsDead() throws Exception
	{
		// A poll that never resolves records neither success nor failure — the consecutive-failure
		// count alone would never catch it, so this exercises the deadline branch instead. Pinning
		// nextPollDueAt far in the future isolates that branch: the printer is never actually due
		// for a real poll attempt in this test.
		IPrinterConnection conn = mock(IPrinterConnection.class);
		RegisteredPrinter printer = connectedPrinter("0005", conn);
		printer.recordPollSuccess(0L);
		printer.setNextPollDueAt(Long.MAX_VALUE);

		AtomicLong clock = new AtomicLong(0);
		List<List<String>> results = new ArrayList<>();
		PrinterStatePollService service = new PrinterStatePollService(
				() -> List.of(printer), Runnable::run, PRINT_HEADS, () -> null, clock::get, 1);
		service.markRunningForTest();
		service.setOnResult(results::add);

		// Background + never-idle-observed interval is BACKGROUND_BUSY (5s); deadline floors at 15s.
		clock.set(14_000);
		service.tick();
		assertThat(results).isEmpty();

		clock.set(20_000);
		service.tick();
		assertThat(results).hasSize(1);
		assertThat(results.get(0)).containsExactly("0005");

		// The deadline branch declared it dead before the per-tick due-check was ever reached.
		verify(conn, never()).send(any());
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
