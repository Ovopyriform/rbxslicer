package org.rbxslicer.settings;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Which events notify the user, and how: a master switch, the delivery mechanism (the in-app bell
 * list, the operating system's notification centre, or both), one switch per event, and the reel
 * level that counts as "running low".
 *
 * <p>Backed by {@link Preferences}, following the same schema-versioned, own-node pattern as
 * {@link ArrangePreferences}. Values cross the bridge as the keys and tokens defined here, which
 * are also what is stored. Writes are all-or-nothing: {@link #apply} validates every entry before
 * storing any.
 */
@Singleton
public class NotificationPreferences
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final int SCHEMA_VERSION = 1;
	private static final String PREF_NODE = "/org/rbxslicer/notifications";
	private static final String KEY_SCHEMA = "schema";

	public static final String ENABLED = "enabled";
	public static final String DELIVERY = "delivery";
	public static final String REEL_LOW_THRESHOLD_M = "reelLowThresholdM";

	/** Show in the app's bell list only. */
	public static final String DELIVERY_APP = "app";
	/** Show in the operating system's notification centre only. */
	public static final String DELIVERY_NATIVE = "native";
	/** Show in both (the default). */
	public static final String DELIVERY_BOTH = "both";

	public static final int DEFAULT_REEL_LOW_THRESHOLD_M = 20;
	public static final int MIN_REEL_LOW_THRESHOLD_M = 1;
	public static final int MAX_REEL_LOW_THRESHOLD_M = 200;

	/** Every event that can notify. The {@link #key} is the preference key and the bridge field name. */
	public enum Event
	{
		PRINT_FINISHED("printFinished"),
		PRINT_FAILED("printFailed"),
		PRINTER_OFFLINE("printerOffline"),
		REEL_LOW("reelLow"),
		SLICE_FINISHED("sliceFinished"),
		SLICE_FAILED("sliceFailed");

		private final String key;

		Event(String key)
		{
			this.key = key;
		}

		public String key()
		{
			return key;
		}
	}

	private final Preferences prefs;

	@Inject
	public NotificationPreferences()
	{
		this(Preferences.userRoot().node(PREF_NODE));
	}

	/** Points this store at {@code prefsNode} — a throwaway node, for tests. */
	public NotificationPreferences(Preferences prefsNode)
	{
		this.prefs = prefsNode;
		migrate();
	}

	/** Master switch. On by default. */
	public boolean isEnabled()
	{
		return prefs.getBoolean(ENABLED, true);
	}

	/** One of {@link #DELIVERY_APP}, {@link #DELIVERY_NATIVE}, {@link #DELIVERY_BOTH}. Defaults to both. */
	public String getDelivery()
	{
		String stored = prefs.get(DELIVERY, DELIVERY_BOTH);
		return isDelivery(stored) ? stored : DELIVERY_BOTH;
	}

	/** Whether {@code event} notifies. On by default. */
	public boolean isEventEnabled(Event event)
	{
		return prefs.getBoolean(event.key(), true);
	}

	/** Reel level, in metres of filament left, below which a reel counts as running low. */
	public int getReelLowThresholdM()
	{
		int stored = prefs.getInt(REEL_LOW_THRESHOLD_M, DEFAULT_REEL_LOW_THRESHOLD_M);
		return stored >= MIN_REEL_LOW_THRESHOLD_M && stored <= MAX_REEL_LOW_THRESHOLD_M
				? stored : DEFAULT_REEL_LOW_THRESHOLD_M;
	}

	/** Whether {@link #getDelivery} includes the app's own list. */
	public boolean deliversToApp()
	{
		return !DELIVERY_NATIVE.equals(getDelivery());
	}

	/** Whether {@link #getDelivery} includes the operating system's notification centre. */
	public boolean deliversNatively()
	{
		return !DELIVERY_APP.equals(getDelivery());
	}

	/**
	 * Stores every entry of {@code changes} — or none if any is invalid. Recognised keys are
	 * {@link #ENABLED}, {@link #DELIVERY}, {@link #REEL_LOW_THRESHOLD_M} and each {@link Event#key()}.
	 *
	 * @param changes the values to change, each a {@link Boolean}, {@link String} or {@link Number}
	 *        as the key requires
	 * @throws IllegalArgumentException for an unknown key or a value of the wrong type or range
	 */
	public void apply(Map<String, Object> changes)
	{
		for (Map.Entry<String, Object> change : changes.entrySet())
			validate(change.getKey(), change.getValue());

		for (Map.Entry<String, Object> change : changes.entrySet())
		{
			String key = change.getKey();
			Object value = change.getValue();
			if (DELIVERY.equals(key))
				prefs.put(key, (String) value);
			else if (REEL_LOW_THRESHOLD_M.equals(key))
				prefs.putInt(key, ((Number) value).intValue());
			else
				prefs.putBoolean(key, (Boolean) value);
		}
		flush();
	}

	/** Every preference as the bridge sends it: {@code enabled}, {@code delivery}, the events, the threshold. */
	public Map<String, Object> asMap()
	{
		Map<String, Object> all = new LinkedHashMap<>();
		all.put(ENABLED, isEnabled());
		all.put(DELIVERY, getDelivery());
		for (Event event : Event.values())
			all.put(event.key(), isEventEnabled(event));
		all.put(REEL_LOW_THRESHOLD_M, getReelLowThresholdM());
		return all;
	}

	private static void validate(String key, Object value)
	{
		if (DELIVERY.equals(key))
		{
			if (!(value instanceof String s) || !isDelivery(s))
				throw new IllegalArgumentException("delivery must be 'app', 'native' or 'both'");
			return;
		}
		if (REEL_LOW_THRESHOLD_M.equals(key))
		{
			if (!(value instanceof Number n) || n.doubleValue() != Math.rint(n.doubleValue())
					|| n.intValue() < MIN_REEL_LOW_THRESHOLD_M || n.intValue() > MAX_REEL_LOW_THRESHOLD_M)
				throw new IllegalArgumentException("reelLowThresholdM must be a whole number between "
						+ MIN_REEL_LOW_THRESHOLD_M + " and " + MAX_REEL_LOW_THRESHOLD_M);
			return;
		}
		if (!isBooleanKey(key))
			throw new IllegalArgumentException("unknown notification preference '" + key + "'");
		if (!(value instanceof Boolean))
			throw new IllegalArgumentException(key + " must be true or false");
	}

	private static boolean isBooleanKey(String key)
	{
		if (ENABLED.equals(key))
			return true;
		for (Event event : Event.values())
			if (event.key().equals(key))
				return true;
		return false;
	}

	private static boolean isDelivery(String token)
	{
		return DELIVERY_APP.equals(token) || DELIVERY_NATIVE.equals(token) || DELIVERY_BOTH.equals(token);
	}

	private void migrate()
	{
		if (prefs.getInt(KEY_SCHEMA, 0) >= SCHEMA_VERSION)
			return;
		prefs.putInt(KEY_SCHEMA, SCHEMA_VERSION);
		flush();
	}

	private void flush()
	{
		try
		{
			prefs.flush();
		}
		catch (BackingStoreException e)
		{
			LOGGER.warn("Failed to flush notification preferences: {}", e.getMessage());
		}
	}
}
