package org.rbxslicer.material;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * Reads and writes {@link RbxMaterial} as JSON (the {@code .rbxmaterial} file format).
 */
public final class RbxMaterialCodec
{
	private static final ObjectMapper MAPPER = new ObjectMapper()
			.enable(SerializationFeature.INDENT_OUTPUT);

	private RbxMaterialCodec()
	{
	}

	public static RbxMaterial read(InputStream in) throws IOException
	{
		return MAPPER.readValue(in, RbxMaterial.class);
	}

	public static RbxMaterial read(Path path) throws IOException
	{
		try (InputStream in = Files.newInputStream(path))
		{
			return read(in);
		}
	}

	public static void write(RbxMaterial material, Path path) throws IOException
	{
		MAPPER.writeValue(path.toFile(), material);
	}

	public static String toJson(RbxMaterial material) throws IOException
	{
		return MAPPER.writeValueAsString(material);
	}
}
