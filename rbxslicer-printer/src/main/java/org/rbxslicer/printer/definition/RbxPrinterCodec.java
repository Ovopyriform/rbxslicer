package org.rbxslicer.printer.definition;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * Reads and writes {@link RbxPrinter} as JSON (the {@code .rbxprinter} file format).
 */
public final class RbxPrinterCodec
{
	private static final ObjectMapper MAPPER = new ObjectMapper()
			.enable(SerializationFeature.INDENT_OUTPUT);

	private RbxPrinterCodec()
	{
	}

	public static RbxPrinter read(InputStream in) throws IOException
	{
		return MAPPER.readValue(in, RbxPrinter.class);
	}

	public static RbxPrinter read(Path path) throws IOException
	{
		try (InputStream in = Files.newInputStream(path))
		{
			return read(in);
		}
	}

	public static void write(RbxPrinter printer, Path path) throws IOException
	{
		MAPPER.writeValue(path.toFile(), printer);
	}

	public static String toJson(RbxPrinter printer) throws IOException
	{
		return MAPPER.writeValueAsString(printer);
	}
}
