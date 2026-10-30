package org.rbxslicer.settings;

import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.mesh.arrange.ArrangeOptions;
import org.rbxslicer.mesh.arrange.ArrangeOptions.Anchor;
import org.rbxslicer.mesh.arrange.ArrangeOptions.RotationMode;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * How Prepare's Arrange packs models: the gap between them, whether it may turn them, where the
 * packed cluster ends up, and whether the members of a group made from several models are packed
 * one by one (and stay in their group) rather than moving as one block.
 *
 * <p>Backed by {@link Preferences}, following the same schema-versioned, own-node pattern as
 * {@code rbxslicer-printer}'s {@code PrintingPreferences}. Values cross the bridge as the short
 * tokens {@link #rotationToken} and {@link #anchorToken} define, which are also what is stored.
 */
@Singleton
public class ArrangePreferences
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final int SCHEMA_VERSION = 1;
	private static final String PREF_NODE = "/org/rbxslicer/arrange";
	private static final String KEY_SCHEMA = "schema";
	private static final String KEY_SPACING = "spacingMm";
	private static final String KEY_ROTATION = "rotation";
	private static final String KEY_ANCHOR = "anchor";
	private static final String KEY_REGROUP = "regroupUserGroups";

	/** The legacy layout's hard-coded gap. */
	public static final double DEFAULT_SPACING_MM = 2.5;
	public static final double MAX_SPACING_MM = 20.0;

	private final Preferences prefs;

	@Inject
	public ArrangePreferences()
	{
		this(Preferences.userRoot().node(PREF_NODE));
	}

	/** Points this store at {@code prefsNode} — a throwaway node, for tests. */
	public ArrangePreferences(Preferences prefsNode)
	{
		this.prefs = prefsNode;
		migrate();
	}

	/** The minimum gap between models, mm. Defaults to {@link #DEFAULT_SPACING_MM}. */
	public double getSpacingMm()
	{
		double stored = prefs.getDouble(KEY_SPACING, DEFAULT_SPACING_MM);
		return stored >= 0 && stored <= MAX_SPACING_MM ? stored : DEFAULT_SPACING_MM;
	}

	/**
	 * @throws IllegalArgumentException if {@code mm} is not a number between 0 and {@link #MAX_SPACING_MM}
	 */
	public void setSpacingMm(double mm)
	{
		requireSpacing(mm);
		prefs.putDouble(KEY_SPACING, mm);
		flush();
	}

	/** Which turns Arrange may try. Defaults to {@link RotationMode#QUARTER}, as the legacy layout did. */
	public RotationMode getRotation()
	{
		try
		{
			return rotationFromToken(prefs.get(KEY_ROTATION, rotationToken(RotationMode.QUARTER)));
		}
		catch (IllegalArgumentException e)
		{
			return RotationMode.QUARTER;
		}
	}

	public void setRotation(RotationMode rotation)
	{
		prefs.put(KEY_ROTATION, rotationToken(rotation));
		flush();
	}

	/** Where the packed cluster goes. Defaults to {@link Anchor#CENTRE}. */
	public Anchor getAnchor()
	{
		try
		{
			return anchorFromToken(prefs.get(KEY_ANCHOR, anchorToken(Anchor.CENTRE)));
		}
		catch (IllegalArgumentException e)
		{
			return Anchor.CENTRE;
		}
	}

	public void setAnchor(Anchor anchor)
	{
		prefs.put(KEY_ANCHOR, anchorToken(anchor));
		flush();
	}

	/**
	 * Whether the members of a group made from several models are packed separately (staying in
	 * their group). Off by default: the group moves as one block. A group split from a single
	 * imported model always moves as one block, whatever this says.
	 */
	public boolean isRegroupUserGroups()
	{
		return prefs.getBoolean(KEY_REGROUP, false);
	}

	public void setRegroupUserGroups(boolean regroup)
	{
		prefs.putBoolean(KEY_REGROUP, regroup);
		flush();
	}

	/** The packer's options as currently set. */
	public ArrangeOptions options()
	{
		return new ArrangeOptions(getSpacingMm(), getRotation(), getAnchor());
	}

	/** @throws IllegalArgumentException unless {@code mm} is a number in {@code [0, MAX_SPACING_MM]} */
	public static void requireSpacing(double mm)
	{
		if (!(mm >= 0 && mm <= MAX_SPACING_MM))
			throw new IllegalArgumentException("spacingMm must be between 0 and " + (int) MAX_SPACING_MM);
	}

	public static String rotationToken(RotationMode mode)
	{
		return switch (mode)
		{
			case NONE -> "none";
			case QUARTER -> "quarter";
			case FINE_15 -> "fine";
		};
	}

	/** @throws IllegalArgumentException for an unknown token */
	public static RotationMode rotationFromToken(String token)
	{
		return switch (token == null ? "" : token)
		{
			case "none" -> RotationMode.NONE;
			case "quarter" -> RotationMode.QUARTER;
			case "fine" -> RotationMode.FINE_15;
			default -> throw new IllegalArgumentException("rotation must be 'none', 'quarter' or 'fine'");
		};
	}

	public static String anchorToken(Anchor anchor)
	{
		return switch (anchor)
		{
			case CENTRE -> "centre";
			case FRONT_LEFT -> "frontLeft";
			case FRONT_RIGHT -> "frontRight";
			case BACK_LEFT -> "backLeft";
			case BACK_RIGHT -> "backRight";
		};
	}

	/** @throws IllegalArgumentException for an unknown token */
	public static Anchor anchorFromToken(String token)
	{
		return switch (token == null ? "" : token)
		{
			case "centre" -> Anchor.CENTRE;
			case "frontLeft" -> Anchor.FRONT_LEFT;
			case "frontRight" -> Anchor.FRONT_RIGHT;
			case "backLeft" -> Anchor.BACK_LEFT;
			case "backRight" -> Anchor.BACK_RIGHT;
			default -> throw new IllegalArgumentException(
					"anchor must be 'centre', 'frontLeft', 'frontRight', 'backLeft' or 'backRight'");
		};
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
			LOGGER.warn("Failed to flush arrange preferences: {}", e.getMessage());
		}
	}
}
