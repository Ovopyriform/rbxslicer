package org.rbxslicer.printer.network.discovery;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

/**
 * Regression test for the start/cancel/start cycle, mirroring
 * {@link ServerDiscoveryServiceRestartTest}. {@link ServerHeartbeatService#cancel()} used to shut
 * down a {@code final} scheduler field, so a second {@link ServerHeartbeatService#start()} would
 * have thrown {@code RejectedExecutionException} once given a restartable-looking facade in front
 * of it (see {@code PrinterSubsystem}).
 *
 * <p>Uses a 1-second period (the package-visible test constructor) so each case runs quickly
 * rather than waiting out the real 5s {@link ServerHeartbeatService#PERIOD_SECONDS}.
 */
class ServerHeartbeatServiceRestartTest
{
	private static final int FAST_PERIOD_SECONDS = 1;

	@Test
	void startCancelStart_deliversResultsBothTimes() throws InterruptedException
	{
		ServerHeartbeatService service = new ServerHeartbeatService(List::of, FAST_PERIOD_SECONDS);

		CountDownLatch firstTick = new CountDownLatch(1);
		service.setOnResult(result -> firstTick.countDown());
		service.start();
		assertThat(firstTick.await(10, TimeUnit.SECONDS)).as("first start delivers a tick").isTrue();
		service.cancel();

		CountDownLatch secondTick = new CountDownLatch(1);
		service.setOnResult(result -> secondTick.countDown());
		service.start(); // must not throw RejectedExecutionException
		assertThat(secondTick.await(10, TimeUnit.SECONDS)).as("restart delivers a tick").isTrue();
		service.cancel();
	}

	@Test
	void cancelBeforeStart_isNoOp()
	{
		ServerHeartbeatService service = new ServerHeartbeatService(List::of, FAST_PERIOD_SECONDS);
		service.cancel(); // must not throw — never started
	}

	@Test
	void doubleCancel_isNoOp() throws InterruptedException
	{
		ServerHeartbeatService service = new ServerHeartbeatService(List::of, FAST_PERIOD_SECONDS);
		CountDownLatch firstTick = new CountDownLatch(1);
		service.setOnResult(result -> firstTick.countDown());
		service.start();
		assertThat(firstTick.await(10, TimeUnit.SECONDS)).isTrue();

		service.cancel();
		service.cancel(); // must not throw a second time
	}
}
