package org.rbxslicer.curaengine;

import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Locates the CuraEngine native distribution bundled as classpath resources under
 * {@code curaengine/<classifier>/} by a {@code rbxslicer-curaengine} {@code natives-<classifier>}
 * jar, and extracts it to a per-version cache directory on first use.
 *
 * <p>The classifier ({@code <os>-<arch>}, e.g. {@code osx-aarch_64}) is detected from
 * {@code os.name}/{@code os.arch} to match the {@code os-maven-plugin} naming the natives jar was
 * built with. If no natives jar for the running platform is on the classpath, {@link #isAvailable()}
 * returns false and {@link #resolve()}/{@link #manifest()} throw rather than returning a broken path.
 */
public final class CuraEngineDistribution
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** Overrides auto-extraction — points directly at an existing, already-relocated dist dir. */
	public static final String HOME_PROPERTY = "curaengine.home";

	private static final String MAC_UNIVERSAL_CLASSIFIER = "osx-universal";
	private static final String RESOURCE_ROOT = "curaengine";
	private static final String MANIFEST_FILE = "manifest.properties";
	private static final String WINDOWS_EXE = "CuraEngine.exe";
	private static final String UNIX_EXE = "CuraEngine";

	private CuraEngineDistribution()
	{
	}

	/**
	 * @return true if natives for the running platform are present on the classpath
	 */
	public static boolean isAvailable()
	{
		return isAvailable(currentClassifier(), classLoader());
	}

	/**
	 * Extracts (if not already cached) the bundled CuraEngine distribution for the running
	 * platform and returns the path to its executable. Honours the {@value #HOME_PROPERTY}
	 * system property as an override, bypassing extraction entirely.
	 *
	 * @return path to the CuraEngine executable, ready to run
	 * @throws IOException if no matching natives are on the classpath, or extraction fails
	 */
	public static Path resolve() throws IOException
	{
		String override = System.getProperty(HOME_PROPERTY);
		if (override != null)
		{
			Path home = Path.of(override);
			LOGGER.debug("using {} override: {}", HOME_PROPERTY, home);
			return home.resolve(exeName(currentClassifier()));
		}

		return resolve(currentClassifier(), classLoader(), defaultCacheRoot());
	}

	/**
	 * @return the manifest of the bundled distribution for the running platform
	 * @throws IOException if no matching natives are on the classpath
	 */
	public static CuraEngineManifest manifest() throws IOException
	{
		return manifest(currentClassifier(), classLoader());
	}

	/**
	 * Extracts (if needed, via {@link #resolve()}) and returns the directory holding CuraEngine's
	 * FDM settings schema — {@code fdmprinter.def.json} and {@code fdmextruder.def.json}, the
	 * base machine/extruder definitions its {@code -j}/{@code -d} flags need. Sibling of the
	 * executable {@link #resolve()} returns, not a separate resource — same {@link #HOME_PROPERTY}
	 * override applies.
	 *
	 * @return path to the {@code definitions} directory
	 * @throws IOException if no matching natives are on the classpath, or extraction fails
	 */
	public static Path resolveDefinitionsDir() throws IOException
	{
		return resolve().getParent().resolve("definitions");
	}

	// -------------------------------------------------- test seams (package-visible)
	//
	// Extraction depends on classpath resources shaped by a natives-<classifier> jar this
	// module's own tests don't have (it's built later, in this reactor's own package phase).
	// Tests drive these directly with a synthetic classloader + tree instead — the same
	// package-visible-seam convention rbxslicer-printer uses for its test constructors.

	static boolean isAvailable(String classifier, ClassLoader loader)
	{
		return loader.getResource(manifestResource(classifier)) != null;
	}

	static Path resolve(String classifier, ClassLoader loader, Path cacheRoot) throws IOException
	{
		CuraEngineManifest manifest = manifest(classifier, loader);
		Path cacheDir = cacheRoot.resolve(manifest.version() + "-" + classifier);
		Path marker = cacheDir.resolve(".extracted");

		if (Files.exists(marker))
		{
			LOGGER.debug("reusing cached CuraEngine extraction at {}", cacheDir);
			return cacheDir.resolve(exeName(classifier));
		}

		extract(classifier, loader, cacheDir);
		Files.writeString(marker, manifest.commit());
		return cacheDir.resolve(exeName(classifier));
	}

	static Path resolveDefinitionsDir(String classifier, ClassLoader loader, Path cacheRoot) throws IOException
	{
		return resolve(classifier, loader, cacheRoot).getParent().resolve("definitions");
	}

	static CuraEngineManifest manifest(String classifier, ClassLoader loader) throws IOException
	{
		String resource = manifestResource(classifier);
		try (InputStream in = loader.getResourceAsStream(resource))
		{
			if (in == null)
			{
				throw new IOException("no CuraEngine natives on the classpath for classifier '" + classifier
						+ "' (missing resource " + resource + " — is a rbxslicer-curaengine natives-" + classifier
						+ " jar on the classpath?)");
			}
			return CuraEngineManifest.parse(in);
		}
	}

	// -------------------------------------------------- extraction

	private static void extract(String classifier, ClassLoader loader, Path cacheDir) throws IOException
	{
		URL manifestUrl = loader.getResource(manifestResource(classifier));
		if (manifestUrl == null)
		{
			throw new IOException("no CuraEngine natives on the classpath for classifier '" + classifier + "'");
		}

		Files.createDirectories(cacheDir);

		if ("jar".equals(manifestUrl.getProtocol()))
		{
			JarURLConnection connection = (JarURLConnection) manifestUrl.openConnection();
			try
			{
				Path jarFile = Path.of(connection.getJarFileURL().toURI());
				try (FileSystem jarFs = FileSystems.newFileSystem(jarFile))
				{
					copyTree(jarFs.getPath("/" + RESOURCE_ROOT + "/" + classifier), cacheDir);
				}
			}
			catch (URISyntaxException e)
			{
				throw new IOException(e);
			}
		}
		else
		{
			// exploded classpath directory (test resources, IDE run, synthetic test tree)
			try
			{
				copyTree(Path.of(manifestUrl.toURI()).getParent(), cacheDir);
			}
			catch (URISyntaxException e)
			{
				throw new IOException(e);
			}
		}

		makeExecutable(cacheDir.resolve(exeName(classifier)));
		LOGGER.info("extracted CuraEngine ({}) to {}", classifier, cacheDir);
	}

	private static void copyTree(Path src, Path dest) throws IOException
	{
		try (Stream<Path> walk = Files.walk(src))
		{
			for (Path p : (Iterable<Path>) walk::iterator)
			{
				Path target = dest.resolve(src.relativize(p).toString());
				if (Files.isDirectory(p))
				{
					Files.createDirectories(target);
				}
				else
				{
					Files.createDirectories(target.getParent());
					Files.copy(p, target, StandardCopyOption.REPLACE_EXISTING);
				}
			}
		}
	}

	private static void makeExecutable(Path file) throws IOException
	{
		try
		{
			Set<PosixFilePermission> perms = new HashSet<>(Files.getPosixFilePermissions(file));
			perms.add(PosixFilePermission.OWNER_EXECUTE);
			perms.add(PosixFilePermission.GROUP_EXECUTE);
			perms.add(PosixFilePermission.OTHERS_EXECUTE);
			Files.setPosixFilePermissions(file, perms);
		}
		catch (UnsupportedOperationException e)
		{
			// Windows: no POSIX permission bits, executability is by file extension
		}
	}

	// -------------------------------------------------- platform detection

	private static String manifestResource(String classifier)
	{
		return RESOURCE_ROOT + "/" + classifier + "/" + MANIFEST_FILE;
	}

	private static String exeName(String classifier)
	{
		return classifier.startsWith("windows") ? WINDOWS_EXE : UNIX_EXE;
	}

	private static String currentClassifier()
	{
		return classifierFor(System.getProperty("os.name", ""), System.getProperty("os.arch", ""), classLoader());
	}

	/**
	 * On macOS, prefers the lipo-merged {@value #MAC_UNIVERSAL_CLASSIFIER} natives when they are on the
	 * classpath — the universal app's x86_64 JVM view reports {@code os.arch=x86_64} even on Apple
	 * silicon, and one jar serves both — else the per-arch classifier a default build produces.
	 */
	static String classifierFor(String osNameProperty, String osArchProperty, ClassLoader loader)
	{
		String osName = osNameProperty.toLowerCase();
		String osArch = osArchProperty.toLowerCase();

		String os;
		if (osName.contains("mac") || osName.contains("darwin"))
		{
			os = "osx";
		}
		else if (osName.contains("win"))
		{
			os = "windows";
		}
		else
		{
			os = "linux";
		}

		if (os.equals("osx") && isAvailable(MAC_UNIVERSAL_CLASSIFIER, loader))
		{
			return MAC_UNIVERSAL_CLASSIFIER;
		}

		String arch = (osArch.equals("aarch64") || osArch.equals("arm64")) ? "aarch_64" : "x86_64";

		return os + "-" + arch;
	}

	private static Path defaultCacheRoot()
	{
		return Path.of(System.getProperty("user.home"), ".rbxslicer", "curaengine");
	}

	private static ClassLoader classLoader()
	{
		ClassLoader ctx = Thread.currentThread().getContextClassLoader();
		return ctx != null ? ctx : CuraEngineDistribution.class.getClassLoader();
	}
}
