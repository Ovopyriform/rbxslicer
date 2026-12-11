package org.rbxslicer.printer.manager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printhead.PrintHeadLibraryManager;

/**
 * Periodically refreshes {@link RegisteredPrinter#getState()} for every
 * {@link ConnectionStatus#CONNECTED} printer, on a background {@link ScheduledExecutorService},
 * at an interval adapted per printer to whether it is the panel's active printer and whether it is
 * idle — see {@link PrinterPollPolicy}.
 *
 * <h3>Scheduling</h3>
 * The scheduler itself always wakes at the fixed base rate ({@link #PERIOD_MILLIS}, the finest
 * interval {@link PrinterPollPolicy} produces); every other interval is a whole multiple of it.
 * Each tick walks the tracked snapshot and polls only the {@code CONNECTED} printers whose own
 * {@link RegisteredPrinter#getNextPollDueAt()} has arrived, then re-arms that printer's due time
 * from {@link PrinterPollPolicy#interval} evaluated against its current active/idle state.
 * Per-printer {@link java.util.concurrent.ScheduledFuture} juggling was deliberately not used —
 * it would buy nothing here and adds a cancel/reschedule race on a path that already has
 * {@link RegisteredPrinter#beginPoll()}'s in-flight guard. The one exception where a stale due
 * time is overridden: a printer that just became the active one is always polled on this tick
 * (see {@code tick()}'s own {@code justBecameActive}) rather than riding out a due time computed
 * under its previous, possibly much slower, interval.
 *
 * <p>A printer whose connection is an {@link IStatePushSource} is skipped entirely — it pushes its
 * own state to {@link PrinterManager}, so it is neither polled nor liveness-checked here.
 *
 * <h3>Liveness</h3>
 * There is no separate heartbeat service — a successful {@code STATUS_REQUEST} round trip already
 * proves a printer is alive, so {@link PrinterStatePoll} records each poll's outcome directly on
 * {@link RegisteredPrinter} (see {@link RegisteredPrinter#recordPollSuccess}/
 * {@link RegisteredPrinter#recordPollFailure}), and this service turns a bad enough run of those
 * into a disconnect decision via {@link #setOnResult} — {@link PrinterManager} is still the sole
 * owner of that decision, unchanged from when a dedicated heartbeat service reported it. A printer
 * is declared dead when either 3 consecutive polls have failed, or no poll has succeeded within
 * {@code max(3 × its current interval, 15s)} — the latter is what covers a poll that never resolves
 * (so never increments the failure count) and scales with the adaptive interval, so a background
 * printer polled every 10s isn't declared dead after one slow tick.
 *
 * <p>Each tick fires {@link PrinterStatePoll#poll} for every printer whose poll is due and returns
 * immediately — each poll runs asynchronously on its own printer's {@link PrinterCommsChannel} and
 * applies its result independently, so this service's tick never blocks waiting for I/O.
 *
 * <p>Intended to run for the lifetime of the application — started by {@link PrinterManager#start()}
 * and cancelled by {@link PrinterManager#stop()}. {@link #start()}/{@link #cancel()} form a genuine
 * cycle, mirroring {@link org.rbxslicer.printer.network.discovery.ServerDiscoveryService} — each
 * start gets a freshly created scheduler, since a scheduler once shut down by cancel cannot be
 * reused.
 */
public class PrinterStatePollService
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** Base tick — the finest interval {@link PrinterPollPolicy} produces ({@code COMMAND_PENDING}). */
	static final int PERIOD_MILLIS = 250;

	/** A printer is declared dead once this many consecutive polls have failed. */
	static final int DEAD_AFTER_CONSECUTIVE_FAILURES = 3;

	/** Floor for the "no successful poll in a while" liveness deadline — see the class Javadoc. */
	static final Duration MIN_DEAD_DEADLINE = Duration.ofSeconds(15);

	/**
	 * {@link #DEAD_AFTER_CONSECUTIVE_FAILURES} for a network printer whose Root is flagged
	 * {@link RegisteredServer#isNetworkUnstable()} — its polls are failing because the Root's
	 * network is flaky, not because the printer is gone, so it gets wider tolerance.
	 */
	static final int UNSTABLE_DEAD_AFTER_CONSECUTIVE_FAILURES = 6;

	/** {@link #MIN_DEAD_DEADLINE} under the same unstable-Root condition. */
	static final Duration UNSTABLE_MIN_DEAD_DEADLINE = Duration.ofSeconds(45);

	private final Supplier<List<RegisteredPrinter>> printerSnapshot;
	private final Consumer<Runnable> fxDispatcher;
	private final PrintHeadLibraryManager printHeads;

	/** Identity of the panel's currently active printer, or {@code null} if none — see {@link PrinterPollPolicy}. */
	private final Supplier<String> activeIdentity;

	/** Sampled once per tick for scheduling/liveness decisions, and passed to each poll for its own timestamp. */
	private final LongSupplier clock;

	private final int periodMillis;

	/** Non-null only while running — recreated by every {@link #start()}, shut down by {@link #cancel()}. */
	private ScheduledExecutorService scheduler;

	private final AtomicBoolean running = new AtomicBoolean();

	/** Receives the identities declared dead on each tick — see the class Javadoc's "Liveness" section. */
	private volatile Consumer<List<String>> onResult = failed -> {};

	/** Receives each reel EEPROM actually read by a poll, on the dispatcher — see {@link PrinterStatePoll}. */
	private volatile ReelReadObserver onReelRead = (p, reelNumber, eeprom) -> {};

	/**
	 * The active identity as of the previous tick — read and updated only from {@link #tick()},
	 * which always runs on the same scheduler thread, so no synchronization is needed. Lets a
	 * printer that just became active be caught this tick even though its own
	 * {@link RegisteredPrinter#getNextPollDueAt()} may still be far in the future from whatever
	 * interval it was scheduled under before (see {@link #tick()}'s {@code justBecameActive}) —
	 * without this, promoting a background-idle printer to active could leave it waiting up to
	 * {@link PrinterPollPolicy#BACKGROUND_IDLE} before the faster active interval took effect.
	 */
	private String previousActiveIdentity;

	/**
	 * @param printerSnapshot called on the service's background thread each tick to obtain the
	 *                        current list of tracked printers; must be thread-safe
	 * @param fxDispatcher    marshals each poll's resulting state update onto the event dispatch
	 *                        thread
	 * @param printHeads      resolves a head's type code to its {@code RbxPrintHead} definition
	 * @param activeIdentity  called on the service's background thread each tick to obtain the
	 *                        current active-printer identity; must be thread-safe
	 */
	public PrinterStatePollService(Supplier<List<RegisteredPrinter>> printerSnapshot,
			Consumer<Runnable> fxDispatcher, PrintHeadLibraryManager printHeads, Supplier<String> activeIdentity)
	{
		this(printerSnapshot, fxDispatcher, printHeads, activeIdentity, System::currentTimeMillis, PERIOD_MILLIS);
	}

	/**
	 * @param periodMillis overrides {@link #PERIOD_MILLIS} — test seam for fast restart tests.
	 *                      No active printer and the real wall clock — restart tests only care
	 *                      that the scheduler itself ticks, not about per-printer scheduling.
	 */
	PrinterStatePollService(Supplier<List<RegisteredPrinter>> printerSnapshot, Consumer<Runnable> fxDispatcher,
			PrintHeadLibraryManager printHeads, int periodMillis)
	{
		this(printerSnapshot, fxDispatcher, printHeads, () -> null, System::currentTimeMillis, periodMillis);
	}

	/** Full test seam — a fake {@code activeIdentity}/{@code clock} for deterministic scheduling/liveness tests. */
	PrinterStatePollService(Supplier<List<RegisteredPrinter>> printerSnapshot, Consumer<Runnable> fxDispatcher,
			PrintHeadLibraryManager printHeads, Supplier<String> activeIdentity, LongSupplier clock,
			int periodMillis)
	{
		this.printerSnapshot = printerSnapshot;
		this.fxDispatcher = fxDispatcher;
		this.printHeads = printHeads;
		this.activeIdentity = activeIdentity;
		this.clock = clock;
		this.periodMillis = periodMillis;
	}

	/** Sets the callback invoked with each reel EEPROM a poll reads; replaces any previous one. */
	void setOnReelRead(ReelReadObserver onReelRead)
	{
		this.onReelRead = onReelRead != null ? onReelRead : (p, reelNumber, eeprom) -> {};
	}

	/**
	 * Sets the callback invoked with the identities declared dead on each tick (see the class
	 * Javadoc's "Liveness" section) — {@link PrinterManager} wires this to mark them
	 * {@link ConnectionStatus#DISCONNECTED} and close their channel, the same role a dedicated
	 * heartbeat service's own {@code setOnResult} used to play.
	 *
	 * @param onResult receives the identities declared dead after each tick
	 */
	public void setOnResult(Consumer<List<String>> onResult)
	{
		this.onResult = onResult != null ? onResult : (failed -> {});
	}

	/**
	 * Starts periodic state polling on a freshly created background scheduler. No-op if already
	 * started. Safe to call again after {@link #cancel()}.
	 */
	public synchronized void start()
	{
		if (!running.compareAndSet(false, true))
			return;
		scheduler = Executors.newSingleThreadScheduledExecutor(r ->
		{
			Thread t = new Thread(r, "printer-state-poll");
			t.setDaemon(true);
			return t;
		});
		scheduler.scheduleWithFixedDelay(this::tick, periodMillis, periodMillis, TimeUnit.MILLISECONDS);
	}

	/** Stops periodic state polling and shuts down the background scheduler. No-op if not started. */
	public synchronized void cancel()
	{
		if (!running.compareAndSet(true, false))
			return;
		scheduler.shutdownNow();
		scheduler = null;
	}

	/**
	 * Test seam — marks this service as running (the state {@link #tick()}'s per-printer loop
	 * checks to bail out early on a concurrent {@link #cancel()}) without creating a real scheduler,
	 * so {@link #tick()} can be invoked directly and deterministically. Production code only ever
	 * reaches "running" via {@link #start()}.
	 */
	void markRunningForTest()
	{
		running.set(true);
	}

	/** Package-visible so tests can drive one tick deterministically without a scheduler thread. */
	void tick()
	{
		try
		{
			List<RegisteredPrinter> snapshot = printerSnapshot.get();
			LOGGER.debug("State poll tick - {} printer(s) in snapshot", snapshot.size());

			long now = clock.getAsLong();
			String active = activeIdentity.get();
			boolean activeChanged = !Objects.equals(active, previousActiveIdentity);
			List<String> dead = new ArrayList<>();

			for (RegisteredPrinter p : snapshot)
			{
				if (!running.get())
					break;

				if (p.getStatus() != ConnectionStatus.CONNECTED)
					continue;

				// Pushes its own state, and its liveness is the connection being open — nothing to poll.
				if (p.getChannel().getConnection() instanceof IStatePushSource)
					continue;

				boolean isActive = p.getIdentity().equals(active);
				// The pre-first-poll PrinterState.UNKNOWN placeholder reads structurally idle (no
				// paused/running-job/waiting/busy flag set) — treated as not-idle here so a printer
				// that hasn't been polled yet doesn't get the slower background-idle interval before
				// its first real result is in.
				PrinterState state = p.getState();
				boolean idle = state != PrinterState.UNKNOWN && !p.isLoadedUnverified() && state.isIdle();
				Duration interval = PrinterPollPolicy.interval(isActive, idle, p.idleFor(now), state.isCommandPending());

				if (isDead(p, now, interval))
				{
					LOGGER.warn("No response from {} - declaring dead", p.getIdentity());
					dead.add(p.getIdentity());
					continue;
				}

				// A printer that just became active is caught this tick even if its own due time,
				// set under its previous (non-active, or differently-idle) interval, is still in the
				// future — see previousActiveIdentity's own Javadoc.
				boolean justBecameActive = isActive && activeChanged;

				if (now >= p.getNextPollDueAt() || justBecameActive)
				{
					p.setNextPollDueAt(now + interval.toMillis());
					PrinterStatePoll.poll(p, fxDispatcher, printHeads, clock, onReelRead);
				}
			}

			if (!dead.isEmpty())
				onResult.accept(dead);

			previousActiveIdentity = active;
		}
		catch (Throwable t)
		{
			LOGGER.error("Printer state poll tick failed", t);
		}
	}

	/** @see #DEAD_AFTER_CONSECUTIVE_FAILURES and the class Javadoc's "Liveness" section */
	private static boolean isDead(RegisteredPrinter p, long now, Duration interval)
	{
		RegisteredServer via = p.getConnectedVia();
		boolean unstableRoot = via != null && via.isNetworkUnstable();
		int deadAfterFailures = unstableRoot ? UNSTABLE_DEAD_AFTER_CONSECUTIVE_FAILURES : DEAD_AFTER_CONSECUTIVE_FAILURES;
		Duration minDeadline = unstableRoot ? UNSTABLE_MIN_DEAD_DEADLINE : MIN_DEAD_DEADLINE;

		if (p.getConsecutivePollFailures() >= deadAfterFailures)
			return true;

		Long lastSuccess = p.getLastSuccessfulPollAt();
		if (lastSuccess == null)
			return false; // no successful poll yet since connecting — rely on the failure count alone

		long deadlineMillis = Math.max(interval.toMillis() * 3, minDeadline.toMillis());
		return now - lastSuccess > deadlineMillis;
	}
}
