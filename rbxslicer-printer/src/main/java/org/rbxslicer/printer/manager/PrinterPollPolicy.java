package org.rbxslicer.printer.manager;

import java.time.Duration;

/**
 * The adaptive state-poll interval table {@link PrinterStatePollService} evaluates for each
 * tracked printer on every tick.
 *
 * <table>
 *   <caption>Interval by (active, idle, time spent idle)</caption>
 *   <tr><th>active</th><th>idle</th><th>interval</th></tr>
 *   <tr><td>yes</td><td>no</td><td>{@link #ACTIVE_BUSY}</td></tr>
 *   <tr><td>yes</td><td>yes, &lt; {@link #ACTIVE_IDLE_GRACE}</td><td>{@link #ACTIVE_BUSY}</td></tr>
 *   <tr><td>yes</td><td>yes, &ge; {@link #ACTIVE_IDLE_GRACE}</td><td>{@link #ACTIVE_IDLE}</td></tr>
 *   <tr><td>no</td><td>no</td><td>{@link #BACKGROUND_BUSY}</td></tr>
 *   <tr><td>no</td><td>yes</td><td>{@link #BACKGROUND_IDLE}</td></tr>
 * </table>
 *
 * <p>Pure function of its three inputs — no clock, no state, no I/O — so the whole table is
 * unit-testable without a scheduler. {@code idleFor} is meaningless (and ignored) when
 * {@code idle} is {@code false}.
 */
final class PrinterPollPolicy
{
	/** Active printer, or active printer idle for less than {@link #ACTIVE_IDLE_GRACE}. */
	static final Duration ACTIVE_BUSY = Duration.ofSeconds(1);

	/** Active printer idle for at least {@link #ACTIVE_IDLE_GRACE}. */
	static final Duration ACTIVE_IDLE = Duration.ofSeconds(5);

	/** Non-active printer doing something. */
	static final Duration BACKGROUND_BUSY = Duration.ofSeconds(5);

	/** Non-active printer, idle. */
	static final Duration BACKGROUND_IDLE = Duration.ofSeconds(10);

	/** How long an active printer must have been idle before it drops to {@link #ACTIVE_IDLE}. */
	static final Duration ACTIVE_IDLE_GRACE = Duration.ofSeconds(30);

	private PrinterPollPolicy() {}

	/**
	 * @param active  whether this is the panel's currently selected printer
	 * @param idle    {@link org.rbxslicer.printer.state.PrinterState#isIdle()} for this printer's
	 *                current state
	 * @param idleFor how long the printer has continuously been idle; ignored when {@code idle}
	 *                is {@code false}
	 * @return the poll interval this printer should use on its next tick
	 */
	static Duration interval(boolean active, boolean idle, Duration idleFor)
	{
		if (!active)
			return idle ? BACKGROUND_IDLE : BACKGROUND_BUSY;

		if (idle && idleFor.compareTo(ACTIVE_IDLE_GRACE) >= 0)
			return ACTIVE_IDLE;

		return ACTIVE_BUSY;
	}
}
