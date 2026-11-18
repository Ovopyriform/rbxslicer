package org.rbxslicer.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.rbxslicer.settings.NotificationPreferences.Event;

class NotificationPreferencesTest
{
	private Preferences node;

	@BeforeEach
	void setUp()
	{
		node = Preferences.userRoot().node("/org/rbxslicer/notifications-test-" + System.nanoTime());
	}

	@AfterEach
	void tearDown() throws BackingStoreException
	{
		node.removeNode();
	}

	@Test
	void freshInstall_notifiesEverythingBothWaysWithTheDocumentedThreshold()
	{
		NotificationPreferences prefs = new NotificationPreferences(node);

		assertThat(prefs.isEnabled()).isTrue();
		assertThat(prefs.getDelivery()).isEqualTo(NotificationPreferences.DELIVERY_BOTH);
		assertThat(prefs.deliversToApp()).isTrue();
		assertThat(prefs.deliversNatively()).isTrue();
		for (Event event : Event.values())
			assertThat(prefs.isEventEnabled(event)).as(event.key()).isTrue();
		assertThat(prefs.getReelLowThresholdM()).isEqualTo(NotificationPreferences.DEFAULT_REEL_LOW_THRESHOLD_M);
	}

	@Test
	void deliveryChoice_decidesWhichMechanismsAreUsed()
	{
		NotificationPreferences prefs = new NotificationPreferences(node);

		prefs.apply(Map.of(NotificationPreferences.DELIVERY, NotificationPreferences.DELIVERY_APP));
		assertThat(prefs.deliversToApp()).isTrue();
		assertThat(prefs.deliversNatively()).isFalse();

		prefs.apply(Map.of(NotificationPreferences.DELIVERY, NotificationPreferences.DELIVERY_NATIVE));
		assertThat(prefs.deliversToApp()).isFalse();
		assertThat(prefs.deliversNatively()).isTrue();
	}

	@Test
	void choices_surviveARestart()
	{
		Map<String, Object> changes = new LinkedHashMap<>();
		changes.put(NotificationPreferences.ENABLED, false);
		changes.put(Event.REEL_LOW.key(), false);
		changes.put(NotificationPreferences.REEL_LOW_THRESHOLD_M, 35);
		new NotificationPreferences(node).apply(changes);

		NotificationPreferences reopened = new NotificationPreferences(node);
		assertThat(reopened.isEnabled()).isFalse();
		assertThat(reopened.isEventEnabled(Event.REEL_LOW)).isFalse();
		assertThat(reopened.isEventEnabled(Event.PRINT_FINISHED)).isTrue();
		assertThat(reopened.getReelLowThresholdM()).isEqualTo(35);
	}

	@Test
	void aRefusedWrite_changesNothing()
	{
		NotificationPreferences prefs = new NotificationPreferences(node);
		Map<String, Object> changes = new LinkedHashMap<>();
		changes.put(Event.PRINT_FINISHED.key(), false); // valid, and listed first
		changes.put(NotificationPreferences.DELIVERY, "carrier-pigeon");

		assertThatThrownBy(() -> prefs.apply(changes)).isInstanceOf(IllegalArgumentException.class);

		assertThat(prefs.isEventEnabled(Event.PRINT_FINISHED)).isTrue();
		assertThat(prefs.getDelivery()).isEqualTo(NotificationPreferences.DELIVERY_BOTH);
	}

	@Test
	void thresholdOutsideTheRange_orNotWhole_isRefused()
	{
		NotificationPreferences prefs = new NotificationPreferences(node);

		for (Object bad : new Object[] { 0, 201, -5, 2.5, "20" })
			assertThatThrownBy(() -> prefs.apply(Map.of(NotificationPreferences.REEL_LOW_THRESHOLD_M, bad)))
					.as(String.valueOf(bad)).isInstanceOf(IllegalArgumentException.class);
		assertThat(prefs.getReelLowThresholdM()).isEqualTo(NotificationPreferences.DEFAULT_REEL_LOW_THRESHOLD_M);
	}

	@Test
	void unknownKeysAndWrongTypes_areRefused()
	{
		NotificationPreferences prefs = new NotificationPreferences(node);

		assertThatThrownBy(() -> prefs.apply(Map.of("sound", true))).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> prefs.apply(Map.of(Event.REEL_LOW.key(), "yes")))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void aStoredValueTheUiCannotRender_fallsBackToTheDefault()
	{
		node.put(NotificationPreferences.DELIVERY, "smoke-signals");
		node.putInt(NotificationPreferences.REEL_LOW_THRESHOLD_M, 9999);

		NotificationPreferences prefs = new NotificationPreferences(node);
		assertThat(prefs.getDelivery()).isEqualTo(NotificationPreferences.DELIVERY_BOTH);
		assertThat(prefs.getReelLowThresholdM()).isEqualTo(NotificationPreferences.DEFAULT_REEL_LOW_THRESHOLD_M);
	}

	@Test
	void asMap_isTheWholeShapeTheBridgeSends()
	{
		Map<String, Object> all = new NotificationPreferences(node).asMap();

		assertThat(all).containsKeys("enabled", "delivery", "printFinished", "printFailed", "printerOffline",
				"reelLow", "sliceFinished", "sliceFailed", "reelLowThresholdM");
	}
}
