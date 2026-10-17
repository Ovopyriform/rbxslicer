package org.rbxslicer.printer.manager;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Round-trip test for {@link PrintingPreferences} against a throwaway {@link Preferences} node. */
class PrintingPreferencesTest
{
	private static final String TEST_NODE = "/org/rbxslicer/test/printing";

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

	private static PrintingPreferences newPreferences()
	{
		return new PrintingPreferences(Preferences.userRoot().node(TEST_NODE));
	}

	@Test
	void isEnforceHardenedHeadForFilled_freshNode_defaultsToTrue()
	{
		assertThat(newPreferences().isEnforceHardenedHeadForFilled()).isTrue();
	}

	@Test
	void setEnforceHardenedHeadForFilled_false_survivesANewInstance()
	{
		newPreferences().setEnforceHardenedHeadForFilled(false);

		assertThat(newPreferences().isEnforceHardenedHeadForFilled()).isFalse();
	}

	@Test
	void isSafetyFeaturesEnabled_freshNode_defaultsToTrue()
	{
		assertThat(newPreferences().isSafetyFeaturesEnabled()).isTrue();
	}

	@Test
	void setSafetyFeaturesEnabled_false_survivesANewInstanceWithoutTouchingTheHardenedPreference()
	{
		newPreferences().setSafetyFeaturesEnabled(false);

		PrintingPreferences reopened = newPreferences();
		assertThat(reopened.isSafetyFeaturesEnabled()).isFalse();
		assertThat(reopened.isEnforceHardenedHeadForFilled()).isTrue();
	}
}
