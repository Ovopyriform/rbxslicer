package org.rbxslicer.mesh;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Finds and runs {@code step2mesh}. The {@value #EXECUTABLE_PROPERTY} system property names an
 * executable directly; otherwise the helper is taken from an {@code rbxslicer-occt}
 * {@code natives-<classifier>} jar on the classpath and extracted to
 * {@code ~/.rbxslicer/occt/<version>-<classifier>/} on first use. The classifier and extraction
 * rules follow {@code rbxslicer-curaengine}'s {@code CuraEngineDistribution}.
 */
final class StepHelper
{
	static final String EXECUTABLE_PROPERTY = "rbxslicer.step2mesh.executable";

	private static final Logger LOGGER = LogManager.getLogger();
	private static final long TIMEOUT_SECONDS = 120;

	private StepHelper()
	{
	}

	/** @return the helper's mesh stream for {@code input} — see {@link StepMeshStream} */
	static byte[] tessellate(Path input, String linearDeflection, String angularDeflection) throws IOException
	{
		Path executable = locate();
		Path output = Files.createTempFile("rbxslicer-step-", ".mesh");
		Path errors = Files.createTempFile("rbxslicer-step-", ".log");
		try
		{
			Process process = new ProcessBuilder(executable.toString(), input.toAbsolutePath().toString(),
					output.toString(), linearDeflection, angularDeflection)
					.redirectOutput(ProcessBuilder.Redirect.DISCARD)
					.redirectError(errors.toFile())
					.start();
			await(process);

			List<String> messages = new String(Files.readAllBytes(errors), StandardCharsets.UTF_8).lines()
					.filter(line -> !line.isBlank())
					.toList();
			if (process.exitValue() != 0)
				throw new MeshFormatException("Could not read STEP file: " + (messages.isEmpty()
						? "the tessellator failed with exit code " + process.exitValue()
						: messages.getLast()));

			messages.stream()
					.filter(line -> line.startsWith("warning:"))
					.forEach(line -> LOGGER.warn("STEP import of {}: {}", input.getFileName(), line));
			return Files.readAllBytes(output);
		}
		finally
		{
			Files.deleteIfExists(output);
			Files.deleteIfExists(errors);
		}
	}

	private static void await(Process process) throws IOException
	{
		try
		{
			if (process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS))
				return;
			process.destroyForcibly();
			throw new MeshFormatException("Could not read STEP file: tessellation took longer than "
					+ TIMEOUT_SECONDS + " seconds");
		}
		catch (InterruptedException ex)
		{
			process.destroyForcibly();
			Thread.currentThread().interrupt();
			throw new InterruptedIOException("Interrupted while tessellating a STEP file");
		}
	}

	private static Path locate() throws IOException
	{
		String override = System.getProperty(EXECUTABLE_PROPERTY);
		if (override != null && !override.isBlank())
			return Path.of(override);

		return extract(classifier(), classLoader(), Path.of(System.getProperty("user.home"), ".rbxslicer", "occt"));
	}

	/** Synchronized: projects run on their own threads, and two may first need the helper at once. */
	static synchronized Path extract(String classifier, ClassLoader loader, Path cacheRoot) throws IOException
	{
		String root = "occt/" + classifier + "/";
		Properties manifest = new Properties();
		try (InputStream in = loader.getResourceAsStream(root + "manifest.properties"))
		{
			if (in == null)
				throw new MeshFormatException("STEP support is not installed (no rbxslicer-occt natives for "
						+ classifier + " on the classpath)");
			manifest.load(in);
		}

		String name = classifier.startsWith("windows") ? "step2mesh.exe" : "step2mesh";
		Path directory = cacheRoot.resolve(manifest.getProperty("version") + "-" + classifier);
		Path executable = directory.resolve(name);
		if (Files.isExecutable(executable))
			return executable;

		Files.createDirectories(directory);
		Path partial = Files.createTempFile(directory, name, ".partial");
		try (InputStream in = loader.getResourceAsStream(root + name))
		{
			if (in == null)
				throw new MeshFormatException("STEP support is not installed (" + root + name + " is missing)");
			Files.copy(in, partial, StandardCopyOption.REPLACE_EXISTING);
			partial.toFile().setExecutable(true);
			// Moved into place whole, so a run that dies mid-copy never leaves a truncated helper behind.
			Files.move(partial, executable, StandardCopyOption.ATOMIC_MOVE);
		}
		finally
		{
			Files.deleteIfExists(partial);
		}
		LOGGER.info("Extracted STEP tessellator to {}", executable);
		return executable;
	}

	private static String classifier()
	{
		String name = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
		String os = name.contains("mac") || name.contains("darwin") ? "osx" : name.contains("win") ? "windows" : "linux";
		return os + "-" + (arch.equals("aarch64") || arch.equals("arm64") ? "aarch_64" : "x86_64");
	}

	private static ClassLoader classLoader()
	{
		ClassLoader context = Thread.currentThread().getContextClassLoader();
		return context != null ? context : StepHelper.class.getClassLoader();
	}
}
