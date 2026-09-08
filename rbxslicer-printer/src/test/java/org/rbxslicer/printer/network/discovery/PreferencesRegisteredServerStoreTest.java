package org.rbxslicer.printer.network.discovery;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.protocol.json.PrinterServerProtocol;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Round-trip test for {@link PreferencesRegisteredServerStore} against a throwaway
 * {@link Preferences} node under a {@code /org/rbxslicer/test/...} path — never the real
 * {@code /org/rbxslicer/servers} node the production constructor resolves, via the
 * package-private test seam constructor — so this can never touch, let alone wipe or leave a real
 * PIN sitting in, the user's real server preferences. Wiped before and after each test regardless,
 * since the node is still a real OS preferences node that could carry leftover state from a
 * previous crashed run.
 */
class PreferencesRegisteredServerStoreTest
{
	private static final String TEST_NODE = "/org/rbxslicer/test/servers";

	@BeforeEach
	void cleanNode() throws BackingStoreException
	{
		Preferences.userRoot().node(TEST_NODE).removeNode();
	}

	@AfterEach
	void cleanUp() throws BackingStoreException
	{
		Preferences.userRoot().node(TEST_NODE).removeNode();
	}

	private static PreferencesRegisteredServerStore newStore()
	{
		return new PreferencesRegisteredServerStore(new ObjectMapper(), Preferences.userRoot().node(TEST_NODE));
	}

	@Test
	void save_thenLoad_roundTripsDiscoveredInfoPinAndProtocol()
	{
		PreferencesRegisteredServerStore store = newStore();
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
		PreferencesRegisteredServerStore store = newStore();
		DiscoveredServer discovered = new DiscoveredServer("192.168.1.5", "Root", "1.0", "uuid-1", 0, "");

		store.save(List.of(new PersistedServer(discovered, "1234", PrinterServerProtocol.ROOT_LEGACY)));
		store.save(List.of());

		assertThat(store.load()).isEmpty();
	}

	@Test
	void load_onFreshNode_returnsEmpty()
	{
		PreferencesRegisteredServerStore store = newStore();
		assertThat(store.load()).isEmpty();
	}
}
