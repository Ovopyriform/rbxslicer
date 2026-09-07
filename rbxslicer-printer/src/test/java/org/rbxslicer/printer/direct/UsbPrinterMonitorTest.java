package org.rbxslicer.printer.direct;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.rbxslicer.printer.DiscoveredPrinter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Verifies {@link UsbPrinterMonitor#toJson} degrades gracefully on serialisation failure instead
 * of throwing, and that the event-driven scan lifecycle (initial snapshot, hotplug-triggered
 * bursts, resilience, shutdown) behaves correctly against a {@link FakeUsbDeviceEventSource} —
 * no real USB hardware or JavaDoesUSB static state involved.
 */
@ExtendWith(MockitoExtension.class)
class UsbPrinterMonitorTest
{
	/** Comfortably longer than the monitor's longest settle delay (1500 ms). */
	private static final long AWAIT_MS = 4000;

	/** Just past the settle ladder's last delay (1500 ms) — enough for one burst to fully settle. */
	private static final long BURST_SETTLE_MS = 2000;

	@Mock
	private ObjectMapper failingMapper;

	@Test
	void toJson_returnsEmptyArray_whenSerialisationFails() throws JsonProcessingException
	{
		when(failingMapper.writeValueAsString(org.mockito.ArgumentMatchers.any()))
				.thenThrow(new JsonProcessingException("boom") {});

		UsbPrinterMonitor monitor = new UsbPrinterMonitor(failingMapper);

		String json = monitor.toJson(List.of());

		assertThat(json).isEqualTo("[]");
	}

	@Test
	void toJson_serialisesDiscoveredPrinters()
	{
		UsbPrinterMonitor monitor = new UsbPrinterMonitor(new ObjectMapper());

		DiscoveredPrinter printer = new DiscoveredPrinter(
				"USB", "/dev/ttyACM0", null, null, null, "0001", null, "Robox", null);

		String json = monitor.toJson(List.of(printer));

		assertThat(json).contains("\"portPath\":\"/dev/ttyACM0\"");
	}

	/**
	 * Pins the documented {@link UsbPrinterMonitor#start()} contract that a printer already
	 * plugged in at launch is found even though no attach event will ever fire for it — this is
	 * what {@code PrinterManager.restore()}'s USB reconnect path depends on.
	 */
	@Test
	void start_emitsInitialSnapshot_withNoEvent() throws InterruptedException
	{
		FakeUsbDeviceEventSource eventSource = new FakeUsbDeviceEventSource();
		UsbPrinterMonitor monitor = new UsbPrinterMonitor(new ObjectMapper(), eventSource);
		CountDownLatch firstResult = new CountDownLatch(1);
		monitor.setOnResult(printers -> firstResult.countDown());

		monitor.start();
		try
		{
			assertThat(firstResult.await(AWAIT_MS, TimeUnit.MILLISECONDS)).isTrue();
			assertThat(eventSource.isStarted()).isTrue();
		}
		finally
		{
			monitor.cancel();
		}
	}

	@Test
	void deviceEvent_triggersScan() throws InterruptedException
	{
		FakeUsbDeviceEventSource eventSource = new FakeUsbDeviceEventSource();
		UsbPrinterMonitor monitor = new UsbPrinterMonitor(new ObjectMapper(), eventSource);
		CountDownLatch initial = new CountDownLatch(1);
		monitor.setOnResult(printers -> initial.countDown());

		monitor.start();
		try
		{
			assertThat(initial.await(AWAIT_MS, TimeUnit.MILLISECONDS)).isTrue();

			CountDownLatch afterEvent = new CountDownLatch(1);
			monitor.setOnResult(printers -> afterEvent.countDown());
			eventSource.fireEvent();

			assertThat(afterEvent.await(AWAIT_MS, TimeUnit.MILLISECONDS)).isTrue();
		}
		finally
		{
			monitor.cancel();
		}
	}

	/**
	 * Pins the invariant carried over from the old timer-based test: one {@code onResult} handler
	 * that throws must not prevent later scans from running.
	 */
	@Test
	void throwingCallback_doesNotStopLaterScans() throws InterruptedException
	{
		FakeUsbDeviceEventSource eventSource = new FakeUsbDeviceEventSource();
		UsbPrinterMonitor monitor = new UsbPrinterMonitor(new ObjectMapper(), eventSource);
		AtomicInteger callCount = new AtomicInteger();
		CountDownLatch secondCall = new CountDownLatch(2);
		monitor.setOnResult(printers ->
		{
			secondCall.countDown();
			if (callCount.incrementAndGet() == 1)
				throw new RuntimeException("boom — simulated failure on the first scan");
		});

		monitor.start(); // scan #1 — throws
		try
		{
			eventSource.fireEvent(); // triggers scan #2 (and #3, #4 from the settle burst)

			assertThat(secondCall.await(AWAIT_MS, TimeUnit.MILLISECONDS)).isTrue();
			assertThat(callCount.get()).isGreaterThanOrEqualTo(2);
		}
		finally
		{
			monitor.cancel();
		}
	}

	/**
	 * One notification schedules a bounded settle/retry burst, not one scan per event — firing
	 * several events in quick succession must not fan out into an unbounded number of scans.
	 */
	@Test
	void eventBurst_isDebounced() throws InterruptedException
	{
		FakeUsbDeviceEventSource eventSource = new FakeUsbDeviceEventSource();
		UsbPrinterMonitor monitor = new UsbPrinterMonitor(new ObjectMapper(), eventSource);
		AtomicInteger callCount = new AtomicInteger();
		CountDownLatch initial = new CountDownLatch(1);
		monitor.setOnResult(printers ->
		{
			callCount.incrementAndGet();
			initial.countDown();
		});

		monitor.start();
		try
		{
			assertThat(initial.await(AWAIT_MS, TimeUnit.MILLISECONDS)).isTrue();
			callCount.set(0);

			for (int i = 0; i < 10; i++)
				eventSource.fireEvent();

			// Let the burst fully settle.
			Thread.sleep(BURST_SETTLE_MS);

			// One burst is at most 3 scans (the settle ladder) — 10 events must not produce 10+.
			assertThat(callCount.get()).isBetween(1, 3);
		}
		finally
		{
			monitor.cancel();
		}
	}

	@Test
	void cancel_stopsEventSource_andIgnoresLaterEvents() throws InterruptedException
	{
		FakeUsbDeviceEventSource eventSource = new FakeUsbDeviceEventSource();
		UsbPrinterMonitor monitor = new UsbPrinterMonitor(new ObjectMapper(), eventSource);
		CountDownLatch initial = new CountDownLatch(1);
		monitor.setOnResult(printers -> initial.countDown());

		monitor.start();
		assertThat(initial.await(AWAIT_MS, TimeUnit.MILLISECONDS)).isTrue();

		monitor.cancel();

		assertThat(eventSource.isStarted()).isFalse();

		AtomicInteger callsAfterCancel = new AtomicInteger();
		monitor.setOnResult(printers -> callsAfterCancel.incrementAndGet());
		eventSource.fireEvent(); // no-op: stop() cleared the fake's handler

		Thread.sleep(500);
		assertThat(callsAfterCancel.get()).isZero();
	}

	@Test
	void eventSourceFailingToStart_logsButStillEmitsInitialSnapshot() throws InterruptedException
	{
		FakeUsbDeviceEventSource eventSource = new FakeUsbDeviceEventSource();
		eventSource.failOnStart();
		UsbPrinterMonitor monitor = new UsbPrinterMonitor(new ObjectMapper(), eventSource);
		CountDownLatch initial = new CountDownLatch(1);
		monitor.setOnResult(printers -> initial.countDown());

		monitor.start();
		try
		{
			assertThat(initial.await(AWAIT_MS, TimeUnit.MILLISECONDS)).isTrue();
			assertThat(eventSource.isStarted()).isFalse();
		}
		finally
		{
			monitor.cancel();
		}
	}
}
