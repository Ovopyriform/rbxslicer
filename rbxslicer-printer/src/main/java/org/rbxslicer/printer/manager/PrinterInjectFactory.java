package org.rbxslicer.printer.manager;

import org.rbxslicer.printer.direct.UsbPrinterMonitor;
import org.rbxslicer.printer.network.NetworkPrinterDiscoveryService;
import org.rbxslicer.printer.network.discovery.PreferencesRegisteredServerStore;
import org.rbxslicer.printer.network.discovery.RegisteredServerStore;
import org.rbxslicer.printer.network.discovery.ServerDiscoveryService;
import org.rbxslicer.printer.network.discovery.ServerManager;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.avaje.inject.Bean;
import io.avaje.inject.Factory;

/**
 * Provides the {@code rbxslicer-printer} collaborators that take an {@link ObjectMapper} or a
 * lambda and so can't be plain {@code @Singleton} classes.
 *
 * <p>A single {@link ObjectMapper} instance is shared across every subsystem below rather than
 * each allocating its own — {@code ObjectMapper} is thread-safe and heavyweight, matching the
 * convention {@code PrinterManagerTestApp} followed before this class existed.
 */
@Factory
public class PrinterInjectFactory
{
	private final ObjectMapper mapper = new ObjectMapper();

	@Bean
	public UsbPrinterMonitor usbPrinterMonitor()
	{
		return new UsbPrinterMonitor(mapper);
	}

	@Bean
	public PrinterConnectionFactory printerConnectionFactory()
	{
		return new PrinterConnectionFactory(mapper);
	}

	@Bean
	public RegisteredPrinterStore registeredPrinterStore()
	{
		return new PreferencesRegisteredPrinterStore(mapper);
	}

	@Bean
	public RegisteredServerStore registeredServerStore()
	{
		return new PreferencesRegisteredServerStore(mapper);
	}

	@Bean
	public ServerManager serverManager(RegisteredServerStore store)
	{
		return new ServerManager(mapper, store);
	}

	@Bean
	public ServerDiscoveryService serverDiscoveryService()
	{
		return new ServerDiscoveryService(mapper);
	}

	@Bean
	public NetworkPrinterDiscoveryService networkPrinterDiscoveryService(ServerManager serverManager)
	{
		return new NetworkPrinterDiscoveryService(serverManager::connectedTargets, mapper);
	}
}
