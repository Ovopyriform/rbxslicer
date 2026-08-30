package org.rbxslicer.shell;

import java.awt.Frame;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import jakarta.inject.Singleton;

/**
 * Persists and restores window geometry (position, size, maximised state)
 * across sessions using the Java {@link Preferences} API (Rule P-2 / Rule P-3).
 *
 * <p>A schema version is stored alongside the geometry data so that
 * future format changes can be migrated forward (Rule P-4).
 * If the stored geometry is off-screen (e.g. a monitor was removed),
 * it is discarded and the frame shows at its default position.
 *
 * <p>Preferences are written to the OS-appropriate user preferences store:
 * <ul>
 *   <li>macOS: {@code ~/Library/Preferences/...plist}
 *   <li>Windows: registry under {@code HKCU\Software\JavaSoft\Prefs}
 *   <li>Linux: {@code ~/.java/.userPrefs/...}
 * </ul>
 */
@Singleton
public class WindowStateStore
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final int SCHEMA_VERSION = 1;
	private static final String PREF_NODE = "/org/rbxslicer/windowstate";

	private static final String KEY_SCHEMA = "schema";
	private static final String KEY_X = "x";
	private static final String KEY_Y = "y";
	private static final String KEY_WIDTH = "width";
	private static final String KEY_HEIGHT = "height";
	private static final String KEY_MAXIMIZED = "maximized";

	private static final double DEFAULT_WIDTH = 1280;
	private static final double DEFAULT_HEIGHT = 800;

	/**
	 * Saves the frame's current geometry into preferences.
	 *
	 * @param frame the frame to snapshot
	 */
	public void save(Frame frame)
	{
		try
		{
			Rectangle bounds = frame.getBounds();
			boolean maximized = (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH;

			Preferences prefs = Preferences.userRoot().node(PREF_NODE);
			prefs.putInt(KEY_SCHEMA, SCHEMA_VERSION);
			prefs.putDouble(KEY_X, bounds.getX());
			prefs.putDouble(KEY_Y, bounds.getY());
			prefs.putDouble(KEY_WIDTH, bounds.getWidth());
			prefs.putDouble(KEY_HEIGHT, bounds.getHeight());
			prefs.putBoolean(KEY_MAXIMIZED, maximized);
			prefs.flush();
			LOGGER.debug("Window state saved: x={} y={} w={} h={} max={}",
				bounds.getX(), bounds.getY(), bounds.getWidth(), bounds.getHeight(), maximized);
		}
		catch (BackingStoreException e)
		{
			LOGGER.warn("Failed to save window state", e);
		}
	}

	/**
	 * Restores the frame's geometry from preferences.
	 *
	 * <p>If no preferences exist, or the stored schema version is unknown,
	 * or the stored position is off-screen, the frame is left at its default
	 * size and position. Call this before {@link Frame#setVisible}.
	 *
	 * @param frame the frame to configure
	 */
	public void restore(Frame frame)
	{
		try
		{
			Preferences prefs = Preferences.userRoot().node(PREF_NODE);

			// Check if anything was ever saved
			if (!hasKey(prefs, KEY_SCHEMA))
			{
				LOGGER.debug("No saved window state found; using defaults");
				return;
			}

			int schema = prefs.getInt(KEY_SCHEMA, 0);
			if (schema != SCHEMA_VERSION)
			{
				LOGGER.info("Window state schema mismatch (stored={} current={}); discarding",
					schema, SCHEMA_VERSION);
				return;
			}

			double x = prefs.getDouble(KEY_X, Double.NaN);
			double y = prefs.getDouble(KEY_Y, Double.NaN);
			double width = prefs.getDouble(KEY_WIDTH, DEFAULT_WIDTH);
			double height = prefs.getDouble(KEY_HEIGHT, DEFAULT_HEIGHT);
			boolean maximized = prefs.getBoolean(KEY_MAXIMIZED, false);

			if (!Double.isNaN(x) && !Double.isNaN(y) && isOnScreen(x, y, width, height))
			{
				frame.setBounds((int) x, (int) y, (int) width, (int) height);
				if (maximized)
					frame.setExtendedState(frame.getExtendedState() | Frame.MAXIMIZED_BOTH);
				LOGGER.debug("Window state restored: x={} y={} w={} h={} max={}", x, y, width, height, maximized);
			}
			else
			{
				// Position is off-screen (e.g. monitor removed); fall back to defaults
				frame.setSize((int) width, (int) height);
				LOGGER.info("Saved window position is off-screen; using default position");
			}
		}
		catch (Exception e)
		{
			LOGGER.warn("Failed to restore window state", e);
		}
	}

	/**
	 * Returns {@code true} if the given rectangle intersects at least one screen.
	 * Used to reject saved positions that were on a now-absent monitor.
	 */
	private static boolean isOnScreen(double x, double y, double width, double height)
	{
		Rectangle saved = new Rectangle((int) x, (int) y, (int) width, (int) height);
		for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
		{
			if (device.getDefaultConfiguration().getBounds().intersects(saved))
				return true;
		}
		return false;
	}

	private static boolean hasKey(Preferences prefs, String key)
	{
		try
		{
			return prefs.get(key, null) != null || prefs.getInt(key, Integer.MIN_VALUE) != Integer.MIN_VALUE;
		}
		catch (Exception e)
		{
			return false;
		}
	}
}
