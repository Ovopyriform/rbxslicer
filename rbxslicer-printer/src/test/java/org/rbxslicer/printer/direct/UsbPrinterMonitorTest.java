package org.rbxslicer.printer.direct;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.rbxslicer.printer.DiscoveredPrinter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Verifies {@link UsbPrinterMonitor#toJson} degrades gracefully on serialisation failure instead
 * of throwing — the documented call site is a JavaFX {@code setOnSucceeded} handler on the
 * Application Thread, where an uncaught exception is not routed anywhere.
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
}
