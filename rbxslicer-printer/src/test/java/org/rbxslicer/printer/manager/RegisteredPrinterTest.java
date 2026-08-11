package org.rbxslicer.printer.manager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.definition.RbxPrinterEdition;

class RegisteredPrinterTest
{
	/** Runs submitted tasks synchronously on the calling thread — channel futures resolve inline. */
	private static final ExecutorService INLINE_EXECUTOR = new InlineExecutor();

	private static DiscoveredPrinter usbPrinter(String serial)
	{
		return new DiscoveredPrinter("USB", "/dev/ttyACM0", "", "RBX01", "sm", serial, "D768", "My Robox", "FF8800");
	}

	private static PrinterCommsChannel mockChannel(ConnectionType type)
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		when(conn.getType()).thenReturn(type);
		return new PrinterCommsChannel(conn, INLINE_EXECUTOR);
	}

	@Test
	void initialStatusIsDisconnected()
	{
		RegisteredPrinter p = new RegisteredPrinter("0001", usbPrinter("0001"), mockChannel(ConnectionType.USB), null);
		assertThat(p.getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
	}

	@Test
	void setStatusTransitions()
	{
		RegisteredPrinter p = new RegisteredPrinter("0001", usbPrinter("0001"), mockChannel(ConnectionType.USB), null);
		p.setStatus(ConnectionStatus.CONNECTING);
		assertThat(p.getStatus()).isEqualTo(ConnectionStatus.CONNECTING);

		p.setStatus(ConnectionStatus.CONNECTED);
		assertThat(p.getStatus()).isEqualTo(ConnectionStatus.CONNECTED);

		p.setStatus(ConnectionStatus.DISCONNECTED);
		assertThat(p.getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
	}

	@Test
	void statusListenerFiresWithNewStatus()
	{
		RegisteredPrinter p = new RegisteredPrinter("0001", usbPrinter("0001"), mockChannel(ConnectionType.USB), null);
		java.util.List<ConnectionStatus> seen = new java.util.ArrayList<>();
		p.addStatusListener(seen::add);

		p.setStatus(ConnectionStatus.CONNECTED);

		assertThat(seen).containsExactly(ConnectionStatus.CONNECTED);
		assertThat(p.getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
	}

	@Test
	void removedStatusListenerStopsReceivingUpdates()
	{
		RegisteredPrinter p = new RegisteredPrinter("0001", usbPrinter("0001"), mockChannel(ConnectionType.USB), null);
		java.util.List<ConnectionStatus> seen = new java.util.ArrayList<>();
		java.util.function.Consumer<ConnectionStatus> listener = seen::add;
		p.addStatusListener(listener);
		p.setStatus(ConnectionStatus.CONNECTING);
		p.removeStatusListener(listener);

		p.setStatus(ConnectionStatus.CONNECTED);

		assertThat(seen).containsExactly(ConnectionStatus.CONNECTING);
	}

	@Test
	void identityAndConnectionTypeExposed()
	{
		PrinterCommsChannel channel = mockChannel(ConnectionType.USB);
		RegisteredPrinter p = new RegisteredPrinter("0001", usbPrinter("0001"), channel, null);

		assertThat(p.getIdentity()).isEqualTo("0001");
		assertThat(p.getType()).isEqualTo(ConnectionType.USB);
	}

	@Test
	void updateInfoRefreshesDiscoveredPrinter()
	{
		RegisteredPrinter p = new RegisteredPrinter("0001", usbPrinter("0001"), mockChannel(ConnectionType.USB), null);
		DiscoveredPrinter updated = new DiscoveredPrinter("USB", "/dev/ttyACM0", "", "RBX01", "sm", "0001", "D999", "New Name", "00FF00");
		p.updateInfo(updated);

		assertThat(p.getDiscoveredPrinter().getFirmwareVersion()).isEqualTo("D999");
		assertThat(p.getDiscoveredPrinter().getFriendlyName()).isEqualTo("New Name");
	}

	@Test
	void getDefinitionReturnsResolvedDefinitionWhenPresent()
	{
		RbxPrinter definition = new RbxPrinter("RBX01", "Robox",
				java.util.List.of(new RbxPrinterEdition("BK", "Robox (UK)")),
				java.util.List.of("RBX01-SM"), 210, 150, 100);
		RegisteredPrinter p = new RegisteredPrinter("0001", usbPrinter("0001"),
				mockChannel(ConnectionType.USB), definition);

		assertThat(p.getDefinition()).contains(definition);
	}

	@Test
	void getDefinitionEmptyWhenUnresolved()
	{
		RegisteredPrinter p = new RegisteredPrinter("0001", usbPrinter("0001"),
				mockChannel(ConnectionType.USB), null);

		assertThat(p.getDefinition()).isEmpty();
	}

	@Test
	void identityFallsBackToPortPath()
	{
		// Serial number blank → fall back to usb:portPath
		DiscoveredPrinter dp = new DiscoveredPrinter("USB", "/dev/ttyACM0", "", "RBX01", "sm", "", "D768", "Robox", "");
		String id = PrinterManager.identityFor(dp);
		assertThat(id).isEqualTo("usb:/dev/ttyACM0");
	}

	@Test
	void identityFallsBackToServerAddress()
	{
		DiscoveredPrinter dp = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "RBX01", "sm", "", "D768", "Root", "");
		String id = PrinterManager.identityFor(dp);
		assertThat(id).isEqualTo("net:192.168.1.5");
	}

	/** Runs submitted tasks synchronously on the calling thread. */
	private static final class InlineExecutor implements ExecutorService
	{
		@Override public void execute(Runnable command) { command.run(); }
		@Override public java.util.concurrent.Future<?> submit(Runnable task) { task.run(); return java.util.concurrent.CompletableFuture.completedFuture(null); }
		@Override public <T> java.util.concurrent.Future<T> submit(Callable<T> task) { try { return java.util.concurrent.CompletableFuture.completedFuture(task.call()); } catch (Exception e) { throw new RuntimeException(e); } }
		@Override public <T> java.util.concurrent.Future<T> submit(Runnable task, T result) { task.run(); return java.util.concurrent.CompletableFuture.completedFuture(result); }
		@Override public void shutdown() {}
		@Override public java.util.List<Runnable> shutdownNow() { return java.util.List.of(); }
		@Override public boolean isShutdown() { return false; }
		@Override public boolean isTerminated() { return false; }
		@Override public boolean awaitTermination(long timeout, java.util.concurrent.TimeUnit unit) { return true; }
		@Override public <T> java.util.List<java.util.concurrent.Future<T>> invokeAll(java.util.Collection<? extends Callable<T>> tasks) { throw new UnsupportedOperationException(); }
		@Override public <T> java.util.List<java.util.concurrent.Future<T>> invokeAll(java.util.Collection<? extends Callable<T>> tasks, long timeout, java.util.concurrent.TimeUnit unit) { throw new UnsupportedOperationException(); }
		@Override public <T> T invokeAny(java.util.Collection<? extends Callable<T>> tasks) { throw new UnsupportedOperationException(); }
		@Override public <T> T invokeAny(java.util.Collection<? extends Callable<T>> tasks, long timeout, java.util.concurrent.TimeUnit unit) { throw new UnsupportedOperationException(); }
	}
}
