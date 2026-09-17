package org.rbxslicer.printer.manager;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Round-trip test for {@link ConnectivityPreferences} against a throwaway {@link Preferences} node
 * under a {@code /org/rbxslicer/test/...} path — never the real {@code /org/rbxslicer/connectivity}
 * node the production constructor resolves, via the package-private test seam constructor — so this
 * can never touch, let alone wipe, the user's real connectivity preferences. Wiped before and after
 * each test regardless, since the node is still a real OS preferences node that could carry leftover
 * state from a previous crashed run.
 */
class ConnectivityPreferencesTest
{
	private static final String TEST_NODE = "/org/rbxslicer/test/connectivity";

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

	private static ConnectivityPreferences newPreferences()
	{
		return new ConnectivityPreferences(Preferences.userRoot().node(TEST_NODE));
	}

	@Test
	void isAutoConnectSolePrinter_freshNode_defaultsToTrue()
	{
		assertThat(newPreferences().isAutoConnectSolePrinter()).isTrue();
	}

	@Test
	void setAutoConnectSolePrinter_false_roundTrips()
	{
		ConnectivityPreferences preferences = newPreferences();

		preferences.setAutoConnectSolePrinter(false);

		assertThat(preferences.isAutoConnectSolePrinter()).isFalse();
		assertThat(newPreferences().isAutoConnectSolePrinter())
				.as("persisted across a fresh instance backed by the same node").isFalse();
	}

	@Test
	void construct_freshNode_stampsSchemaVersion()
	{
		newPreferences();

		assertThat(Preferences.userRoot().node(TEST_NODE).getInt("schema", 0)).isEqualTo(1);
	}
}
