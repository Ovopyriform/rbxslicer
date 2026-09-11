package org.rbxslicer.printer.network.discovery;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Regression test for the start/cancel/start cycle. {@link ServerDiscoveryService#cancel()} used
 * to shut down a {@code final} scheduler field, so a second {@link ServerDiscoveryService#start()}
 * threw {@code RejectedExecutionException} — a dialog that starts discovery on open and cancels
 * on close must be reopenable without that.
 */
class ServerDiscoveryServiceRestartTest
{
	@Test
	void startCancelStart_deliversResultsBothTimes() throws InterruptedException
	{
		ServerDiscoveryService service = new ServerDiscoveryService(new ObjectMapper());

		CountDownLatch firstTick = new CountDownLatch(1);
		service.setOnResult(servers -> firstTick.countDown());
		service.start();
		assertThat(firstTick.await(10, TimeUnit.SECONDS)).as("first start delivers a tick").isTrue();
		service.cancel();

		CountDownLatch secondTick = new CountDownLatch(1);
		service.setOnResult(servers -> secondTick.countDown());
		service.start(); // must not throw RejectedExecutionException
		assertThat(secondTick.await(10, TimeUnit.SECONDS)).as("restart delivers a tick").isTrue();
		service.cancel();
	}

	@Test
	void cancelBeforeStart_isNoOp()
	{
		ServerDiscoveryService service = new ServerDiscoveryService(new ObjectMapper());
		service.cancel(); // must not throw — never started
	}

	@Test
	void doubleCancel_isNoOp() throws InterruptedException
	{
		ServerDiscoveryService service = new ServerDiscoveryService(new ObjectMapper());
		CountDownLatch firstTick = new CountDownLatch(1);
		service.setOnResult(servers -> firstTick.countDown());
		service.start();
		assertThat(firstTick.await(10, TimeUnit.SECONDS)).isTrue();

		service.cancel();
		service.cancel(); // must not throw a second time
	}
}
