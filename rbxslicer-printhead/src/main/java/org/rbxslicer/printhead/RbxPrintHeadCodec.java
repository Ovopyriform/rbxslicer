package org.rbxslicer.printhead;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * Reads and writes {@link RbxPrintHead} as JSON (the {@code .rbxprinthead} file format).
 */
public final class RbxPrintHeadCodec
{
	private static final ObjectMapper MAPPER = new ObjectMapper()
			.enable(SerializationFeature.INDENT_OUTPUT);

	private RbxPrintHeadCodec()
	{
	}

	public static RbxPrintHead read(InputStream in) throws IOException
	{
		return MAPPER.readValue(in, RbxPrintHead.class);
	}

	public static RbxPrintHead read(Path path) throws IOException
	{
		try (InputStream in = Files.newInputStream(path))
		{
			return read(in);
		}
	}

	public static void write(RbxPrintHead head, Path path) throws IOException
	{
		MAPPER.writeValue(path.toFile(), head);
	}

	public static String toJson(RbxPrintHead head) throws IOException
	{
		return MAPPER.writeValueAsString(head);
	}
}
