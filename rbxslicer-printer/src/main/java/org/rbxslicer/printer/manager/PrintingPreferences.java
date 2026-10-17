package org.rbxslicer.printer.manager;

import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import jakarta.inject.Singleton;

/**
 * User-facing printing preferences: whether a filled (abrasive) material may only be loaded on a
 * printer whose head is hardened (see
 * {@link PrinterManager#setVirtualReel(RegisteredPrinter, int, String, boolean)}), and whether
 * safety features are enabled when macros are resolved.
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
	private static final String KEY_SAFETY_FEATURES = "safetyFeaturesEnabled";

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

	/**
	 * Whether safety features are enabled. Chooses between the safe and the unsafe ({@code #U})
	 * variant of a macro wherever one is resolved. Defaults to {@code true}.
	 */
	public boolean isSafetyFeaturesEnabled()
	{
		return prefs.getBoolean(KEY_SAFETY_FEATURES, true);
	}

	/** Persists whether safety features are enabled. */
	public void setSafetyFeaturesEnabled(boolean enabled)
	{
		prefs.putBoolean(KEY_SAFETY_FEATURES, enabled);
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
