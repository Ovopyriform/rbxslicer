package org.rbxslicer.project;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

import org.rbxslicer.printprofile.RbxPrintProfile;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * A content digest of a <em>resolved</em> {@link RbxPrintProfile}'s settings, recorded in
 * {@link org.rbxslicer.project.data.GcodeSettingsData} so a cached slice goes stale when what was
 * sliced with changes even though the profile's id did not (an edited project profile, or the
 * project's setting overrides).
 *
 * <p>Covers the three settings maps only — not the id or name, which {@code GcodeSettingsData}
 * tracks separately and which do not change the sliced output. Map keys are sorted so the digest
 * does not depend on insertion order.
 */
public final class ProfileDigest
{
	private static final ObjectMapper MAPPER = new ObjectMapper()
			.configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);

	private ProfileDigest()
	{
	}

	/** @return {@code "sha256:"} followed by the lowercase hex digest */
	public static String of(RbxPrintProfile resolved)
	{
		Map<String, Object> content = new LinkedHashMap<>();
		content.put("settings", resolved.getSettings());
		content.put("extruderSettings", resolved.getExtruderSettings());
		content.put("roboxSettings", resolved.getRoboxSettings());

		try
		{
			byte[] json = MAPPER.writeValueAsBytes(content);
			return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json));
		}
		catch (JsonProcessingException | NoSuchAlgorithmException e)
		{
			throw new IllegalStateException("Cannot digest profile " + resolved.getId(), e);
		}
	}
}
