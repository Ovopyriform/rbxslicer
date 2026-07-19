package org.rbxslicer.printer.manager;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.virtual.VirtualPrinterConfig;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Round-trip test for {@link PreferencesRegisteredPrinterStore} against a real (but throwaway)
 * {@link Preferences} node — removed in {@link #cleanUp()} so this never pollutes the user's real
 * printer preferences.
 */
class PreferencesRegisteredPrinterStoreTest
{
	@AfterEach
	void cleanUp() throws BackingStoreException
	{
		Preferences.userRoot().node("/org/rbxslicer/printers").removeNode();
	}

	@Test
	void save_thenLoad_roundTripsUsbNetworkAndVirtualEntries()
	{
		PreferencesRegisteredPrinterStore store = new PreferencesRegisteredPrinterStore(new ObjectMapper());

		DiscoveredPrinter usbDp = new DiscoveredPrinter("USB", "/dev/ttyACM0", "", "RBX01", "sm",
				"0001", "D768", "My Robox", "FF8800");
		DiscoveredPrinter netDp = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "RBX01", "sm",
				"0002", "D768", "Root", "FF8800", "0002");
		VirtualPrinterConfig virtualConfig = new VirtualPrinterConfig("RBX01", "VP0001", "My Virtual",
				"FF8800", null, null, null);

		store.save(List.of(
				PersistedPrinter.forUsb(usbDp),
				PersistedPrinter.forNetwork(netDp, "root-uuid-1"),
				PersistedPrinter.forVirtual(virtualConfig)));

		List<PersistedPrinter> loaded = store.load();

		assertThat(loaded).hasSize(3);
		assertThat(loaded).anySatisfy(p ->
		{
			assertThat(p.getType()).isEqualTo(ConnectionType.USB);
			assertThat(p.getDiscovered().getSerialNumber()).isEqualTo("0001");
		});
		assertThat(loaded).anySatisfy(p ->
		{
			assertThat(p.getType()).isEqualTo(ConnectionType.NETWORK);
			assertThat(p.getDiscovered().getSerialNumber()).isEqualTo("0002");
			assertThat(p.getOwningServerIdentity()).isEqualTo("root-uuid-1");
		});
		assertThat(loaded).anySatisfy(p ->
		{
			assertThat(p.getType()).isEqualTo(ConnectionType.VIRTUAL);
			assertThat(p.getVirtualSerialNumber()).isEqualTo("VP0001");
			assertThat(p.getVirtualFriendlyName()).isEqualTo("My Virtual");
		});
	}

	@Test
	void save_replacesPreviousEntries()
	{
		PreferencesRegisteredPrinterStore store = new PreferencesRegisteredPrinterStore(new ObjectMapper());
		DiscoveredPrinter dp = new DiscoveredPrinter("USB", "/dev/ttyACM0", "", "RBX01", "sm",
				"0001", "D768", "My Robox", "FF8800");

		store.save(List.of(PersistedPrinter.forUsb(dp)));
		store.save(List.of()); // empty set replaces the previous one

		assertThat(store.load()).isEmpty();
	}

	@Test
	void load_onFreshNode_returnsEmpty()
	{
		PreferencesRegisteredPrinterStore store = new PreferencesRegisteredPrinterStore(new ObjectMapper());
		assertThat(store.load()).isEmpty();
	}
}
