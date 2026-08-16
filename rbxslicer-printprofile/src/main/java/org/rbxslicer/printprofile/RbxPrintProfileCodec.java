package org.rbxslicer.printprofile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * Reads and writes {@link RbxPrintProfile} as JSON (the {@code .rbxprintprofile} file format).
 */
public final class RbxPrintProfileCodec
{
	private static final ObjectMapper MAPPER = new ObjectMapper()
			.enable(SerializationFeature.INDENT_OUTPUT);

	private RbxPrintProfileCodec()
	{
	}

	public static RbxPrintProfile read(InputStream in) throws IOException
	{
		return MAPPER.readValue(in, RbxPrintProfile.class);
	}

	public static RbxPrintProfile read(Path path) throws IOException
	{
		try (InputStream in = Files.newInputStream(path))
		{
			return read(in);
		}
	}

	public static void write(RbxPrintProfile profile, Path path) throws IOException
	{
		MAPPER.writeValue(path.toFile(), profile);
	}

	/**
	 * Write via a stream rather than a {@link Path} — {@link #write(RbxPrintProfile, Path)} calls
	 * {@code path.toFile()}, which throws {@link UnsupportedOperationException} for a zipfs
	 * {@code Path} (e.g. writing a {@code .rbxprintprofile} entry into a {@code .rbxproj} archive).
	 */
	public static void write(RbxPrintProfile profile, OutputStream out) throws IOException
	{
		MAPPER.writeValue(out, profile);
	}

	public static String toJson(RbxPrintProfile profile) throws IOException
	{
		return MAPPER.writeValueAsString(profile);
	}
}
