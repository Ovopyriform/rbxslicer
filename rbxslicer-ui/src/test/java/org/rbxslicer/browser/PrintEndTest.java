package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.rbxslicer.browser.PrintEnd.Kind;

class PrintEndTest
{
	@Test
	void aCancelTheUserAskedFor_isNotNews_whateverTheLineSays()
	{
		assertThat(PrintEnd.classify(true, true, 100, 100)).isEqualTo(Kind.CANCELLED_BY_USER);
		assertThat(PrintEnd.classify(true, false, 0, 100)).isEqualTo(Kind.CANCELLED_BY_USER);
	}

	@Test
	void aJobThePrinterNeverReported_neverStarted()
	{
		assertThat(PrintEnd.classify(false, false, 0, 100)).isEqualTo(Kind.DID_NOT_START);
	}

	@Test
	void reachingTheEndOfTheFile_isFinished()
	{
		assertThat(PrintEnd.classify(false, true, 100, 100)).isEqualTo(Kind.FINISHED);
	}

	@Test
	void theLastFewLinesBeingUnreported_stillCountsAsFinished()
	{
		// the printer's last tick before the job id clears need not be the very last line
		assertThat(PrintEnd.classify(false, true, 99, 100)).isEqualTo(Kind.FINISHED);
		assertThat(PrintEnd.classify(false, true, 9_900, 10_000)).isEqualTo(Kind.FINISHED);
	}

	@Test
	void stoppingPartWay_isStopped()
	{
		assertThat(PrintEnd.classify(false, true, 98, 100)).isEqualTo(Kind.STOPPED);
		assertThat(PrintEnd.classify(false, true, 312, 516)).isEqualTo(Kind.STOPPED);
	}

	@Test
	void whenTheTotalIsUnknown_itCannotBeCalledFinished()
	{
		assertThat(PrintEnd.classify(false, true, 500, 0)).isEqualTo(Kind.STOPPED);
	}

	@Test
	void elapsed_readsAsHoursAndMinutes()
	{
		assertThat(PrintEnd.formatElapsed(30_000)).isEqualTo("under a minute");
		assertThat(PrintEnd.formatElapsed(18 * 60_000L)).isEqualTo("18m");
		assertThat(PrintEnd.formatElapsed((3 * 60 + 12) * 60_000L)).isEqualTo("3h 12m");
		assertThat(PrintEnd.formatElapsed(-5)).isEqualTo("under a minute");
	}
}
