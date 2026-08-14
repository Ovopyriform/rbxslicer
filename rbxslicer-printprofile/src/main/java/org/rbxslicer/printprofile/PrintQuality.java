package org.rbxslicer.printprofile;

/**
 * Standard print quality levels, ported from the legacy
 * {@code org.openautomaker.base.services.slicer.PrintQualityEnumeration}. {@link #CUSTOM} has no
 * fixed profile id — a custom profile's id is whatever name the user gave it.
 */
public enum PrintQuality
{
	DRAFT("Draft", "draft"),
	NORMAL("Normal", "normal"),
	FINE("Fine", "fine"),
	CUSTOM("Custom", null);

	private final String friendlyName;
	private final String profileId;

	PrintQuality(String friendlyName, String profileId)
	{
		this.friendlyName = friendlyName;
		this.profileId = profileId;
	}

	public String getFriendlyName()
	{
		return friendlyName;
	}

	/** The bundled profile id for this quality (e.g. {@code "draft"}), or {@code null} for {@link #CUSTOM}. */
	public String getProfileId()
	{
		return profileId;
	}

	@Override
	public String toString()
	{
		return friendlyName;
	}
}
