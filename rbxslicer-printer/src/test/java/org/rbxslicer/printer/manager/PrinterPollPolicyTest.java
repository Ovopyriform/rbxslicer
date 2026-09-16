package org.rbxslicer.printer.manager;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link PrinterPollPolicy#interval} — pins the interval table from its own class
 * Javadoc, including the exact-boundary behaviour at {@link PrinterPollPolicy#ACTIVE_IDLE_GRACE}.
 */
class PrinterPollPolicyTest
{
	@Test
	void active_notIdle_isFast()
	{
		assertThat(PrinterPollPolicy.interval(true, false, Duration.ZERO))
				.isEqualTo(PrinterPollPolicy.ACTIVE_BUSY);
	}

	@Test
	void active_idleBelowGrace_staysFast()
	{
		Duration justBelow = PrinterPollPolicy.ACTIVE_IDLE_GRACE.minusSeconds(1);
		assertThat(PrinterPollPolicy.interval(true, true, justBelow))
				.isEqualTo(PrinterPollPolicy.ACTIVE_BUSY);
	}

	@Test
	void active_idleAtExactGrace_slowsDown()
	{
		assertThat(PrinterPollPolicy.interval(true, true, PrinterPollPolicy.ACTIVE_IDLE_GRACE))
				.isEqualTo(PrinterPollPolicy.ACTIVE_IDLE);
	}

	@Test
	void active_idlePastGrace_isSlow()
	{
		Duration wellPast = PrinterPollPolicy.ACTIVE_IDLE_GRACE.plusMinutes(5);
		assertThat(PrinterPollPolicy.interval(true, true, wellPast))
				.isEqualTo(PrinterPollPolicy.ACTIVE_IDLE);
	}

	@Test
	void background_notIdle_isMedium()
	{
		assertThat(PrinterPollPolicy.interval(false, false, Duration.ZERO))
				.isEqualTo(PrinterPollPolicy.BACKGROUND_BUSY);
	}

	@Test
	void background_idle_isSlowest()
	{
		// idleFor is irrelevant for a non-active printer — there is no grace period to cross.
		assertThat(PrinterPollPolicy.interval(false, true, Duration.ZERO))
				.isEqualTo(PrinterPollPolicy.BACKGROUND_IDLE);
		assertThat(PrinterPollPolicy.interval(false, true, Duration.ofHours(1)))
				.isEqualTo(PrinterPollPolicy.BACKGROUND_IDLE);
	}
}
