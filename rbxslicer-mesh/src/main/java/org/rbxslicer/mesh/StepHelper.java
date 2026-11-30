package org.rbxslicer.mesh;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Finds and runs {@code step2mesh}. The {@value #EXECUTABLE_PROPERTY} system property names an
 * executable directly; otherwise the helper is taken from an {@code rbxslicer-occt}
 * {@code natives-<classifier>} jar on the classpath and extracted to
 * {@code ~/.rbxslicer/occt/<version>-<classifier>-<hash>/} on first use (the hash comes from the
 * jar's manifest, so a rebuilt helper replaces a cached one). The classifier and extraction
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

	/**
	 * Runs the helper over pipes: the STEP bytes on its stdin, the mesh back on its stdout. No path is
	 * passed to it, so a file's name meets no platform's argument encoding or quoting.
	 *
	 * @param label names the input in log messages
	 * @return the helper's mesh stream — see {@link StepMeshStream}
	 */
	static byte[] tessellate(byte[] input, String label, String linearDeflection, String angularDeflection)
			throws IOException
	{
		Process process = new ProcessBuilder(locate().toString(), linearDeflection, angularDeflection).start();
		try
		{
			// All three pipes are serviced at once: a full one would otherwise stall the helper for good.
			FutureTask<byte[]> output = drain(process.getInputStream(), "step2mesh-stdout");
			FutureTask<byte[]> errors = drain(process.getErrorStream(), "step2mesh-stderr");
			start("step2mesh-stdin", () -> feed(process, input));
			await(process);

			List<String> messages = new String(result(errors), StandardCharsets.UTF_8).lines()
					.filter(line -> !line.isBlank())
					.toList();
			if (process.exitValue() != 0)
				throw new MeshFormatException("Could not read STEP file: " + (messages.isEmpty()
						? "the tessellator failed with exit code " + process.exitValue()
						: messages.getLast()));

			messages.stream()
					.filter(line -> line.startsWith("warning:"))
					.forEach(line -> LOGGER.warn("STEP import of {}: {}", label, line));
			return result(output);
		}
		finally
		{
			process.destroyForcibly(); // no-op once it has exited
		}
	}

	private static void feed(Process process, byte[] input)
	{
		try (OutputStream stdin = process.getOutputStream())
		{
			stdin.write(input);
		}
		catch (IOException ex)
		{
			// The helper stopped reading; its exit code and stderr say why.
			LOGGER.debug("step2mesh closed its input early", ex);
		}
	}

	private static FutureTask<byte[]> drain(InputStream in, String threadName)
	{
		FutureTask<byte[]> task = new FutureTask<>(() ->
		{
			try (in)
			{
				return in.readAllBytes();
			}
		});
		start(threadName, task);
		return task;
	}

	private static void start(String threadName, Runnable task)
	{
		Thread.ofPlatform().daemon().name(threadName).start(task);
	}

	private static byte[] result(FutureTask<byte[]> task) throws IOException
	{
		try
		{
			return task.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
		}
		catch (InterruptedException ex)
		{
			Thread.currentThread().interrupt();
			throw new InterruptedIOException("Interrupted while tessellating a STEP file");
		}
		catch (ExecutionException | TimeoutException ex)
		{
			throw new IOException("Could not read the STEP tessellator's output", ex);
		}
	}

	private static void await(Process process) throws IOException
	{
		try
		{
			if (process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS))
				return;
			throw new MeshFormatException("Could not read STEP file: tessellation took longer than "
					+ TIMEOUT_SECONDS + " seconds");
		}
		catch (InterruptedException ex)
		{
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
		String hash = manifest.getProperty("sha256", "");
		Path directory = cacheRoot.resolve(manifest.getProperty("version") + "-" + classifier
				+ (hash.length() < 12 ? "" : "-" + hash.substring(0, 12)));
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
