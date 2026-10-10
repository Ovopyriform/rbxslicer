package org.rbxslicer.printer.manager;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

/**
 * Regression test for the start/cancel/start cycle, mirroring
 * {@code ServerDiscoveryServiceRestartTest}. {@link PrinterStatePollService#cancel()} used to shut
 * down a {@code final} scheduler field, so a second {@link PrinterStatePollService#start()} would
 * have thrown {@code RejectedExecutionException} once given a restartable-looking facade in front
 * of it (see {@link PrinterSubsystem}).
 *
 * <p>{@link PrinterStatePollService} has no {@code setOnResult} — each tick is observed instead via
 * the printer-snapshot supplier, called once per tick regardless of its (here, always empty)
 * result. Uses a 1-second period (the package-visible test constructor) so each case runs quickly
 * rather than waiting out the real 250ms {@link PrinterStatePollService#PERIOD_MILLIS}.
 */
class PrinterStatePollServiceRestartTest
{
	private static final int FAST_PERIOD_MILLIS = 1000;

	@Test
	void startCancelStart_ticksBothTimes() throws InterruptedException
	{
		CountDownLatch firstTick = new CountDownLatch(1);
		CountDownLatch secondTick = new CountDownLatch(1);
		AtomicBoolean restarted = new AtomicBoolean(false);

		PrinterStatePollService service = new PrinterStatePollService(() ->
		{
			(restarted.get() ? secondTick : firstTick).countDown();
			return List.of();
		}, Runnable::run, null, FAST_PERIOD_MILLIS);

		service.start();
		assertThat(firstTick.await(10, TimeUnit.SECONDS)).as("first start ticks").isTrue();
		service.cancel();

		restarted.set(true);
		service.start(); // must not throw RejectedExecutionException
		assertThat(secondTick.await(10, TimeUnit.SECONDS)).as("restart ticks").isTrue();
		service.cancel();
	}

	@Test
	void cancelBeforeStart_isNoOp()
	{
		PrinterStatePollService service = new PrinterStatePollService(List::of, Runnable::run, null, FAST_PERIOD_MILLIS);
		service.cancel(); // must not throw — never started
	}

	@Test
	void doubleCancel_isNoOp() throws InterruptedException
	{
		CountDownLatch firstTick = new CountDownLatch(1);
		PrinterStatePollService service = new PrinterStatePollService(
				() -> { firstTick.countDown(); return List.of(); }, Runnable::run, null, FAST_PERIOD_MILLIS);
		service.start();
		assertThat(firstTick.await(10, TimeUnit.SECONDS)).isTrue();

		service.cancel();
		service.cancel(); // must not throw a second time
	}
}
