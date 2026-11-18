package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.rbxslicer.settings.NotificationPreferences;
import org.rbxslicer.settings.NotificationPreferences.Event;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

class NotificationCoordinatorTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	/** Records what reaches the operating system. */
	private static final class FakeNative implements NotificationCoordinator.NativeSink
	{
		boolean available = true;
		final List<String> shown = new ArrayList<>();

		@Override
		public boolean isAvailable()
		{
			return available;
		}

		@Override
		public void show(String title, String body, String tone)
		{
			shown.add(title + "|" + body + "|" + tone);
		}
	}

	private Preferences node;
	private NotificationPreferences prefs;
	private NotificationCoordinator coordinator;
	private final FakeNative nativeSink = new FakeNative();
	private final List<String> pushes = new ArrayList<>();

	@BeforeEach
	void setUp()
	{
		node = Preferences.userRoot().node("/org/rbxslicer/notification-coordinator-test-" + System.nanoTime());
		prefs = new NotificationPreferences(node);
		coordinator = new NotificationCoordinator(prefs);
		coordinator.setNativeSink(nativeSink);
		coordinator.setStateSink(pushes::add);
	}

	@AfterEach
	void tearDown() throws BackingStoreException
	{
		node.removeNode();
	}

	private void finished(String title)
	{
		coordinator.post(Event.PRINT_FINISHED, "success", null, title, "body", "RBX-01", "id-1", null);
	}

	private JsonNode list()
	{
		return coordinator.notificationsJson();
	}

	@Test
	void both_putsItInTheListAndOnTheDesktop()
	{
		finished("Print finished");

		assertThat(list()).hasSize(1);
		assertThat(list().get(0).get("title").asText()).isEqualTo("Print finished");
		assertThat(list().get(0).get("unread").asBoolean()).isTrue();
		assertThat(nativeSink.shown).containsExactly("Print finished|body|success");
		assertThat(pushes).hasSize(1);
	}

	@Test
	void appOnly_neverReachesTheDesktop()
	{
		prefs.apply(Map.of(NotificationPreferences.DELIVERY, NotificationPreferences.DELIVERY_APP));

		finished("Print finished");

		assertThat(list()).hasSize(1);
		assertThat(nativeSink.shown).isEmpty();
	}

	@Test
	void nativeOnly_leavesTheBellEmpty()
	{
		prefs.apply(Map.of(NotificationPreferences.DELIVERY, NotificationPreferences.DELIVERY_NATIVE));

		finished("Print finished");

		assertThat(list()).isEmpty();
		assertThat(pushes).isEmpty();
		assertThat(nativeSink.shown).hasSize(1);
	}

	@Test
	void nativeOnly_withNoDesktopToShowOn_fallsBackToTheBellRatherThanLoseIt()
	{
		prefs.apply(Map.of(NotificationPreferences.DELIVERY, NotificationPreferences.DELIVERY_NATIVE));
		nativeSink.available = false;

		finished("Print finished");

		assertThat(list()).hasSize(1);
		assertThat(nativeSink.shown).isEmpty();
	}

	@Test
	void masterSwitchOff_silencesEverything()
	{
		prefs.apply(Map.of(NotificationPreferences.ENABLED, false));

		finished("Print finished");

		assertThat(list()).isEmpty();
		assertThat(nativeSink.shown).isEmpty();
		assertThat(pushes).isEmpty();
	}

	@Test
	void anEventSwitchedOff_isDroppedWhileTheOthersStillNotify()
	{
		prefs.apply(Map.of(Event.PRINT_FINISHED.key(), false));

		finished("Print finished");
		coordinator.post(Event.SLICE_FAILED, "danger", null, "Slice failed", null, null, null, null);

		assertThat(list()).hasSize(1);
		assertThat(list().get(0).get("title").asText()).isEqualTo("Slice failed");
	}

	@Test
	void newestComesFirst_andOnlyTheNewestFiftyAreKept()
	{
		for (int i = 0; i < NotificationCoordinator.MAX_NOTIFICATIONS + 5; i++)
			finished("n" + i);

		assertThat(list()).hasSize(NotificationCoordinator.MAX_NOTIFICATIONS);
		assertThat(list().get(0).get("title").asText()).isEqualTo("n" + (NotificationCoordinator.MAX_NOTIFICATIONS + 4));
		assertThat(list().get(NotificationCoordinator.MAX_NOTIFICATIONS - 1).get("title").asText()).isEqualTo("n5");
	}

	@Test
	void dismiss_removesOnlyThatOne_andAnUnknownIdChangesNothing() throws Exception
	{
		finished("first");
		finished("second");
		String secondId = list().get(0).get("id").asText();
		pushes.clear();

		coordinator.dismiss("no-such-id");
		assertThat(pushes).isEmpty();

		coordinator.dismiss(secondId);
		assertThat(list()).hasSize(1);
		assertThat(list().get(0).get("title").asText()).isEqualTo("first");
		assertThat(MAPPER.readTree(pushes.get(0)).get("notifications")).hasSize(1);
	}

	@Test
	void clear_emptiesTheList_andPushesIt() throws Exception
	{
		finished("first");
		pushes.clear();

		coordinator.clear();

		assertThat(list()).isEmpty();
		assertThat(MAPPER.readTree(pushes.get(0)).get("notifications")).isEmpty();
	}

	@Test
	void markSeen_clearsTheUnreadFlags_andIsSilentWhenThereIsNothingToMark()
	{
		finished("first");
		pushes.clear();

		coordinator.markSeen();
		assertThat(list().get(0).get("unread").asBoolean()).isFalse();
		assertThat(pushes).hasSize(1);

		coordinator.markSeen();
		assertThat(pushes).hasSize(1);
	}

	@Test
	void aNotificationCarriesWhereAClickShouldGo()
	{
		coordinator.post(Event.SLICE_FINISHED, "success", null, "Slice finished", "ready", "RBX-02", "printer-9", "proj-3");

		JsonNode n = list().get(0);
		assertThat(n.get("printerId").asText()).isEqualTo("printer-9");
		assertThat(n.get("projectId").asText()).isEqualTo("proj-3");
		assertThat(n.get("printer").asText()).isEqualTo("RBX-02");
		assertThat(n.get("kind").asText()).isEqualTo("sliceFinished");
	}
}
