package org.rbxslicer.printer.manager;

import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import jakarta.inject.Singleton;

/**
 * User-facing connectivity preferences — currently just whether a Root's sole printer is
 * auto-connected on {@link PrinterSubsystem}'s root-connected cascade (see that class).
 *
 * <p>Backed by {@link Preferences}, following the same schema-versioned, own-node pattern as
 * {@link PreferencesRegisteredPrinterStore} — a separate node from
 * {@code /org/rbxslicer/printers}/{@code /org/rbxslicer/servers} since this is a user toggle, not
 * machine-written registry data.
 */
@Singleton
public class ConnectivityPreferences
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final int SCHEMA_VERSION = 1;
	private static final String PREF_NODE = "/org/rbxslicer/connectivity";
	private static final String KEY_SCHEMA = "schema";
	private static final String KEY_AUTO_CONNECT_SOLE = "autoConnectSolePrinter";

	private final Preferences prefs;

	public ConnectivityPreferences()
	{
		this(Preferences.userRoot().node(PREF_NODE));
	}

	/**
	 * Test-only seam: lets a test point this store at a throwaway {@link Preferences} node instead
	 * of the real per-user node the no-arg constructor resolves, so tests never touch this
	 * machine's real connectivity preferences.
	 */
	ConnectivityPreferences(Preferences prefsNode)
	{
		this.prefs = prefsNode;
		migrate();
	}

	/**
	 * Whether {@link PrinterSubsystem} should auto-connect a Root's sole printer when the Root
	 * reaches {@link org.rbxslicer.printer.ConnectionStatus#CONNECTED}. Defaults to {@code true}.
	 */
	public boolean isAutoConnectSolePrinter()
	{
		return prefs.getBoolean(KEY_AUTO_CONNECT_SOLE, true);
	}

	/** Persists whether a Root's sole printer should be auto-connected. */
	public void setAutoConnectSolePrinter(boolean autoConnect)
	{
		prefs.putBoolean(KEY_AUTO_CONNECT_SOLE, autoConnect);
		flush();
	}

	private void migrate()
	{
		int stored = prefs.getInt(KEY_SCHEMA, 0);
		if (stored == SCHEMA_VERSION)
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
		catch (BackingStoreException ex)
		{
			LOGGER.warn("Failed to persist connectivity preferences", ex);
		}
	}
}
