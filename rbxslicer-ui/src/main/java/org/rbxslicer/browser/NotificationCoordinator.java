package org.rbxslicer.browser;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.settings.NotificationPreferences;
import org.rbxslicer.settings.NotificationPreferences.Event;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Where every user notification goes: filters it through {@link NotificationPreferences}, keeps
 * the in-app list the title bar's bell shows, and hands it to the operating system's notification
 * centre when the preferences ask for that.
 *
 * <p>The list lives in memory only — it is gone when the app exits — and holds the newest
 * {@link #MAX_NOTIFICATIONS}. Every change to it is pushed whole as {@code {notifications: [...]}}
 * (Rule B-6), newest first; each entry is
 * {@code {id, kind, tone, icon?, title, body?, printer?, printerId?, projectId?, createdAt, unread}}
 * with {@code createdAt} in epoch milliseconds and {@code tone} one of {@code danger},
 * {@code warning}, {@code success}, {@code info}.
 *
 * <p>Event sources call {@link #post} from whatever thread they run on; everything here is
 * thread-safe.
 */
@Singleton
public class NotificationCoordinator extends APushCoordinator
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final ObjectMapper MAPPER = new ObjectMapper();

	/** The newest this many notifications are kept; older ones fall off the end. */
	static final int MAX_NOTIFICATIONS = 50;

	/** The operating system's notification centre, as far as this class needs it. */
	public interface NativeSink
	{
		/** Whether {@link #show} can currently put something on screen. */
		boolean isAvailable();

		/** @param tone {@code danger}, {@code warning}, {@code success} or {@code info} */
		void show(String title, String body, String tone);
	}

	private record Entry(String id, Event kind, String tone, String icon, String title, String body,
			String printer, String printerId, String projectId, long createdAt, boolean unread)
	{
		Entry seen()
		{
			return new Entry(id, kind, tone, icon, title, body, printer, printerId, projectId, createdAt, false);
		}
	}

	private final NotificationPreferences preferences;
	private final Object lock = new Object();
	private final List<Entry> entries = new ArrayList<>(); // newest first; guarded by lock
	private volatile NativeSink nativeSink;
	private volatile boolean warnedNativeUnavailable;

	@Inject
	public NotificationCoordinator(NotificationPreferences preferences)
	{
		this.preferences = preferences;
	}

	/** The preferences that decide what is posted and how — what the Settings page reads and writes. */
	public NotificationPreferences preferences()
	{
		return preferences;
	}

	/** Wires the operating system's notification centre. Safe to call from any thread. */
	public void setNativeSink(NativeSink nativeSink)
	{
		this.nativeSink = nativeSink;
	}

	/**
	 * Posts a notification, unless the master switch or {@code kind}'s own switch is off.
	 *
	 * @param kind        the event, which decides which preference gates it
	 * @param tone        {@code danger}, {@code warning}, {@code success} or {@code info}
	 * @param icon        an icon name overriding the tone's default glyph, or {@code null}
	 * @param body        the second line, or {@code null}
	 * @param printerName shown in the meta line, or {@code null}
	 * @param printerId   the printer a click jumps to ({@code PrinterSummary.identity}), or {@code null}
	 * @param projectId   the project a click activates, or {@code null}
	 */
	public void post(Event kind, String tone, String icon, String title, String body, String printerName,
			String printerId, String projectId)
	{
		if (!preferences.isEnabled() || !preferences.isEventEnabled(kind))
			return;

		boolean toApp = preferences.deliversToApp();
		boolean toNative = preferences.deliversNatively();
		NativeSink sink = nativeSink;
		boolean nativeOk = toNative && sink != null && sink.isAvailable();
		if (toNative && !nativeOk && !toApp)
		{
			// The user asked for system notifications only, and there are none to give: show it in the
			// app rather than lose it.
			if (!warnedNativeUnavailable)
			{
				warnedNativeUnavailable = true;
				LOGGER.info("System notifications are unavailable here — showing them in the app instead");
			}
			toApp = true;
		}

		if (toApp)
		{
			Entry entry = new Entry(UUID.randomUUID().toString(), kind, tone, icon, title, body, printerName,
					printerId, projectId, System.currentTimeMillis(), true);
			synchronized (lock)
			{
				entries.add(0, entry);
				while (entries.size() > MAX_NOTIFICATIONS)
					entries.remove(entries.size() - 1);
			}
			pushList();
		}
		if (nativeOk)
			sink.show(title, body == null ? "" : body, tone);
	}

	/** Removes one notification from the list. An unknown id is ignored. */
	public void dismiss(String id)
	{
		boolean removed;
		synchronized (lock)
		{
			removed = entries.removeIf(e -> e.id().equals(id));
		}
		if (removed)
			pushList();
	}

	/** Empties the list. */
	public void clear()
	{
		boolean had;
		synchronized (lock)
		{
			had = !entries.isEmpty();
			entries.clear();
		}
		if (had)
			pushList();
	}

	/** Marks every notification read. */
	public void markSeen()
	{
		boolean changed = false;
		synchronized (lock)
		{
			for (int i = 0; i < entries.size(); i++)
			{
				if (!entries.get(i).unread())
					continue;
				entries.set(i, entries.get(i).seen());
				changed = true;
			}
		}
		if (changed)
			pushList();
	}

	/** The list as the page shows it, newest first — also what {@code CMD_GET_APP_STATE} hydrates. */
	public ArrayNode notificationsJson()
	{
		List<Entry> snapshot;
		synchronized (lock)
		{
			snapshot = List.copyOf(entries);
		}
		ArrayNode array = MAPPER.createArrayNode();
		for (Entry e : snapshot)
		{
			ObjectNode node = array.addObject();
			node.put("id", e.id());
			node.put("kind", e.kind().key());
			node.put("tone", e.tone());
			if (e.icon() != null)
				node.put("icon", e.icon());
			node.put("title", e.title());
			if (e.body() != null)
				node.put("body", e.body());
			if (e.printer() != null)
				node.put("printer", e.printer());
			if (e.printerId() != null)
				node.put("printerId", e.printerId());
			if (e.projectId() != null)
				node.put("projectId", e.projectId());
			node.put("createdAt", e.createdAt());
			node.put("unread", e.unread());
		}
		return array;
	}

	private void pushList()
	{
		ObjectNode patch = MAPPER.createObjectNode();
		patch.set("notifications", notificationsJson());
		push(patch.toString());
	}
}
