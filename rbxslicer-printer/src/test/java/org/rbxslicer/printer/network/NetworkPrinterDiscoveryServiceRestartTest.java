package org.rbxslicer.printer.network;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Regression test for the start/cancel/start cycle — the sibling of
 * {@code ServerDiscoveryServiceRestartTest} in {@code network.discovery}; see that class's Javadoc
 * for the bug this guards against.
 */
class NetworkPrinterDiscoveryServiceRestartTest
{
	@Test
	void startCancelStart_deliversResultsBothTimes() throws InterruptedException
	{
		NetworkPrinterDiscoveryService service =
				new NetworkPrinterDiscoveryService(List::of, new ObjectMapper());

		CountDownLatch firstTick = new CountDownLatch(1);
		service.setOnResult(printers -> firstTick.countDown());
		service.start();
		assertThat(firstTick.await(10, TimeUnit.SECONDS)).as("first start delivers a tick").isTrue();
		service.cancel();

		CountDownLatch secondTick = new CountDownLatch(1);
		service.setOnResult(printers -> secondTick.countDown());
		service.start(); // must not throw RejectedExecutionException
		assertThat(secondTick.await(10, TimeUnit.SECONDS)).as("restart delivers a tick").isTrue();
		service.cancel();
	}

	@Test
	void cancelBeforeStart_isNoOp()
	{
		NetworkPrinterDiscoveryService service =
				new NetworkPrinterDiscoveryService(List::of, new ObjectMapper());
		service.cancel(); // must not throw — never started
	}
}
