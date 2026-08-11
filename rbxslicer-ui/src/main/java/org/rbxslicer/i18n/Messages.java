package org.rbxslicer.i18n;

import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Access point for Java-side localised strings (native menus, dialogs, tray).
 *
 * <p>The active locale is determined once at startup — on first access — using
 * the OS locale (Rule I-1 / Rule I-4). The locale is then passed to the Lit UI
 * as a query parameter on the load URL so both layers agree (Rule I-1).
 *
 * <p>Resource bundles live in {@code src/main/resources/i18n/messages*.properties}.
 * The base-name is lowercase per project naming convention.
 *
 * <p>Missing keys return the key itself wrapped in {@code [?...?]} so gaps are
 * visible during development without throwing.
 */
public final class Messages
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final String BUNDLE_BASE = "i18n.messages";

	private static volatile ResourceBundle bundle;

	private Messages() {}

	/**
	 * Returns the localised string for {@code key}, or {@code [?key?]} if missing.
	 *
	 * @param key message key defined in {@code messages.properties}
	 */
	public static String get(String key)
	{
		try
		{
			return bundle().getString(key);
		}
		catch (MissingResourceException e)
		{
			LOGGER.warn("Missing i18n key: {}", key);
			return "[?" + key + "?]";
		}
	}

	/**
	 * Returns the active locale used to load the bundle.
	 * Useful for passing the locale to the Lit UI on startup (Rule I-1).
	 */
	public static Locale getLocale()
	{
		return bundle().getLocale();
	}

	// -------------------------------------------------------------------------

	private static ResourceBundle bundle()
	{
		if (bundle == null)
		{
			synchronized (Messages.class)
			{
				if (bundle == null)
					bundle = ResourceBundle.getBundle(BUNDLE_BASE, Locale.getDefault());
			}
		}
		return bundle;
	}
}
