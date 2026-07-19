package org.rbxslicer.printer.network.discovery;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.protocol.json.PrinterServerProtocol;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Round-trip test for {@link PreferencesRegisteredServerStore} against a real (but throwaway)
 * {@link Preferences} node — removed in {@link #cleanUp()} so this never pollutes the user's real
 * server preferences (or leaves a real PIN sitting in it).
 */
class PreferencesRegisteredServerStoreTest
{
	@AfterEach
	void cleanUp() throws BackingStoreException
	{
		Preferences.userRoot().node("/org/rbxslicer/servers").removeNode();
	}

	@Test
	void save_thenLoad_roundTripsDiscoveredInfoPinAndProtocol()
	{
		PreferencesRegisteredServerStore store = new PreferencesRegisteredServerStore(new ObjectMapper());
		DiscoveredServer discovered = new DiscoveredServer("192.168.1.5", "Root", "1.0", "uuid-1", 2, "");

		store.save(List.of(new PersistedServer(discovered, "1234", PrinterServerProtocol.ROOT_LEGACY)));

		List<PersistedServer> loaded = store.load();

		assertThat(loaded).hasSize(1);
		PersistedServer p = loaded.get(0);
		assertThat(p.getDiscovered().getRootUUID()).isEqualTo("uuid-1");
		assertThat(p.getDiscovered().getServerAddress()).isEqualTo("192.168.1.5");
		assertThat(p.getPin()).isEqualTo("1234");
		assertThat(p.getProtocol()).isEqualTo(PrinterServerProtocol.ROOT_LEGACY);
	}

	@Test
	void save_replacesPreviousEntries()
	{
		PreferencesRegisteredServerStore store = new PreferencesRegisteredServerStore(new ObjectMapper());
		DiscoveredServer discovered = new DiscoveredServer("192.168.1.5", "Root", "1.0", "uuid-1", 0, "");

		store.save(List.of(new PersistedServer(discovered, "1234", PrinterServerProtocol.ROOT_LEGACY)));
		store.save(List.of());

		assertThat(store.load()).isEmpty();
	}

	@Test
	void load_onFreshNode_returnsEmpty()
	{
		PreferencesRegisteredServerStore store = new PreferencesRegisteredServerStore(new ObjectMapper());
		assertThat(store.load()).isEmpty();
	}
}
