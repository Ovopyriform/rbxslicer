package org.rbxslicer.printer.direct;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.util.List;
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
 * of throwing — the documented call site is a {@link UsbPrinterMonitor#setOnResult} handler,
 * where an uncaught exception is not routed anywhere.
 */
@ExtendWith(MockitoExtension.class)
class UsbPrinterMonitorTest
{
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
	 * Pins the {@code scheduleWithFixedDelay} tick shape: an exception escaping one tick (here,
	 * from the {@code onResult} callback itself) must not silently cancel the schedule forever —
	 * {@code ScheduledExecutorService} does exactly that unless the tick body catches
	 * {@link Throwable} around the whole scan+callback, unlike the JavaFX {@code ScheduledService}
	 * this class used to extend.
	 */
	@Test
	void tickSurvivesAnExceptionFromThePreviousTick() throws InterruptedException
	{
		UsbPrinterMonitor monitor = new UsbPrinterMonitor(new ObjectMapper());
		AtomicInteger callCount = new AtomicInteger();
		monitor.setOnResult(printers ->
		{
			if (callCount.incrementAndGet() == 1)
				throw new RuntimeException("boom — simulated failure on the first tick");
		});

		monitor.start();
		try
		{
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
			while (callCount.get() < 2 && System.nanoTime() < deadline)
				Thread.sleep(50);

			assertThat(callCount.get()).isGreaterThanOrEqualTo(2);
		}
		finally
		{
			monitor.cancel();
		}
	}
}
