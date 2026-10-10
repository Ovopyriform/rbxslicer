package org.rbxslicer.printer.manager;

import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import jakarta.inject.Singleton;

/**
 * User-facing printing preferences — currently just whether a filled (abrasive) material may only
 * be loaded on a printer whose head is hardened (see
 * {@link PrinterManager#setVirtualReel(RegisteredPrinter, int, String, boolean)}).
 *
 * <p>Backed by {@link Preferences}, following the same schema-versioned, own-node pattern as
 * {@link ConnectivityPreferences}.
 */
@Singleton
public class PrintingPreferences
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final int SCHEMA_VERSION = 1;
	private static final String PREF_NODE = "/org/rbxslicer/printing";
	private static final String KEY_SCHEMA = "schema";
	private static final String KEY_ENFORCE_HARDENED = "enforceHardenedHeadForFilled";

	private final Preferences prefs;

	public PrintingPreferences()
	{
		this(Preferences.userRoot().node(PREF_NODE));
	}

	/** Test-only seam: points this store at a throwaway {@link Preferences} node. */
	PrintingPreferences(Preferences prefsNode)
	{
		this.prefs = prefsNode;
		migrate();
	}

	/**
	 * Whether a filled (abrasive) material requires a hardened print head. Defaults to
	 * {@code true}.
	 */
	public boolean isEnforceHardenedHeadForFilled()
	{
		return prefs.getBoolean(KEY_ENFORCE_HARDENED, true);
	}

	/** Persists whether a filled material requires a hardened print head. */
	public void setEnforceHardenedHeadForFilled(boolean enforce)
	{
		prefs.putBoolean(KEY_ENFORCE_HARDENED, enforce);
		flush();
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
			LOGGER.warn("Failed to flush printing preferences: {}", e.getMessage());
		}
	}
}
