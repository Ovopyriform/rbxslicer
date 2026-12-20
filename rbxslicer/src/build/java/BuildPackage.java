import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Packages rbxslicer for the host OS with jpackage. A Java 25 single-file source program (JEP 330),
 * launched by exec-maven-plugin — same shape as rbxslicer-jvm's BuildJvm. Configured by
 * {@code -Dpkg.*} system properties (see pom.xml); one phase per invocation:
 *
 * <pre>
 *   app-image   unpack the JBR, write file associations, jpackage --type app-image, macOS fix-up
 *   installer   jpackage --type &lt;dmg|msi|deb|...&gt; from the app image
 *   verify      structure / signature / file-type checks on what was built
 * </pre>
 *
 * Only the host OS is built. macOS aarch64 and Windows x86_64 have been run — the Linux branch follows
 * jpackage's documented behaviour but is untested until run on that host.
 */
public class BuildPackage
{
	private static final String APP_NAME = "rbxslicer";
	private static final String MAIN_CLASS = "org.rbxslicer.App";
	private static final String BUNDLE_ID = "org.rbxslicer";

	/**
	 * The file types the application owns. {@code role} is the macOS CFBundleTypeRole: Editor for
	 * what the app opens and saves, Viewer for definition files it has an icon and association for
	 * but cannot yet import.
	 */
	private record FileType(String extension, String description, String mime, String role)
	{
	}

	private static final List<FileType> FILE_TYPES = List.of(
		new FileType("rbxproj", "rbxslicer project", "application/x-rbxslicer-project", "Editor"),
		new FileType("rbxmlib", "rbxslicer model library", "application/x-rbxslicer-model-library", "Editor"),
		new FileType("rbxmaterial", "rbxslicer material", "application/x-rbxslicer-material", "Viewer"),
		new FileType("rbxprinthead", "rbxslicer print head definition", "application/x-rbxslicer-print-head", "Viewer"),
		new FileType("rbxprintprofile", "rbxslicer print profile", "application/x-rbxslicer-print-profile", "Viewer"),
		new FileType("rbxprinter", "rbxslicer printer definition", "application/x-rbxslicer-printer", "Viewer"));

	private enum Os
	{
		MAC("macos", ".icns"), WINDOWS("windows", ".ico"), LINUX("linux", ".png");

		final String iconDir;
		final String iconExtension;

		Os(String iconDir, String iconExtension)
		{
			this.iconDir = iconDir;
			this.iconExtension = iconExtension;
		}

		static Os host()
		{
			String name = System.getProperty("os.name", "").toLowerCase();
			if (name.contains("mac"))
				return MAC;
			if (name.contains("win"))
				return WINDOWS;
			return LINUX;
		}
	}

	private record Config(Path basedir, Path build, String version, String mainJar, String jpackage,
		String type, String macSignIdentity, String winUpgradeUuid, Os os)
	{
		static Config fromProperties()
		{
			return new Config(
				Path.of(required("pkg.basedir")),
				Path.of(required("pkg.build")),
				required("pkg.version"),
				required("pkg.mainJar"),
				resolveJpackage(required("pkg.jpackage")),
				required("pkg.type"),
				System.getProperty("pkg.macSignIdentity", "").trim(),
				required("pkg.winUpgradeUuid"),
				Os.host());
		}

		Path pkg()
		{
			return build.resolve("package");
		}

		Path input()
		{
			return pkg().resolve("input");
		}

		Path runtimeTar()
		{
			return pkg().resolve("jbr.tar.gz");
		}

		/** Where the JBR tarball is unpacked; its single top-level directory is {@code jbr/}. */
		Path runtimeExtract()
		{
			return pkg().resolve("runtime");
		}

		Path runtimeImage()
		{
			return runtimeExtract().resolve("jbr");
		}

		Path associations()
		{
			return pkg().resolve("associations");
		}

		Path imageDir()
		{
			return pkg().resolve("image");
		}

		/** What jpackage produced: rbxslicer.app on macOS, rbxslicer/ elsewhere. */
		Path image()
		{
			return imageDir().resolve(os == Os.MAC ? APP_NAME + ".app" : APP_NAME);
		}

		Path installerDir()
		{
			return pkg().resolve("installer");
		}

		Path installer()
		{
			return installerDir().resolve(APP_NAME + "-installer." + type);
		}

		Path icons()
		{
			return basedir.resolve("src/packaging/icons").resolve(os.iconDir);
		}

		Path appIcon()
		{
			return icons().resolve(APP_NAME + os.iconExtension);
		}

		/** jpackage rejects "-SNAPSHOT" and anything non-numeric: 1.0-SNAPSHOT becomes 1.0. */
		String appVersion()
		{
			String numeric = version.replaceFirst("-.*$", "");
			if (!numeric.matches("\\d+(\\.\\d+){0,2}"))
				throw new IllegalStateException("cannot derive a numeric app version from '" + version + "'");
			return numeric;
		}

		private static String required(String key)
		{
			String value = System.getProperty(key);
			if (value == null)
				throw new IllegalStateException("missing -D" + key);
			return value;
		}

		/** The configured path if it exists (with .exe on Windows), else whatever is on PATH. */
		private static String resolveJpackage(String configured)
		{
			for (String candidate : new String[] { configured, configured + ".exe" })
				if (Files.isExecutable(Path.of(candidate)))
					return candidate;
			return "jpackage";
		}
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length != 1)
			throw new IllegalArgumentException("usage: BuildPackage.java <app-image|installer|verify>");

		Config cfg = Config.fromProperties();
		switch (args[0])
		{
			case "app-image" -> appImage(cfg);
			case "installer" -> installer(cfg);
			case "verify" -> verify(cfg);
			default -> throw new IllegalArgumentException("unknown phase: " + args[0]);
		}
	}

	// ------------------------------------------------------------- app-image

	private static void appImage(Config cfg) throws Exception
	{
		if (!Files.isRegularFile(cfg.runtimeTar()))
			throw new IllegalStateException(cfg.runtimeTar() + " missing — the copy-runtime-image dependency step did not run");
		if (!Files.isRegularFile(cfg.input().resolve(cfg.mainJar())))
			throw new IllegalStateException(cfg.input().resolve(cfg.mainJar()) + " missing — the copy-app-classpath step did not run");

		deleteTree(cfg.runtimeExtract());
		deleteTree(cfg.imageDir());
		Files.createDirectories(cfg.runtimeExtract());
		Files.createDirectories(cfg.imageDir());

		// System tar, not a Java unpacker: symlinks and Mach-O modes must survive exactly.
		// Relative paths: a GNU tar (Git for Windows puts one on PATH) reads "C:\..." as host "C".
		run(cfg.pkg(), "tar", "-xzf", cfg.pkg().relativize(cfg.runtimeTar()).toString(),
			"-C", cfg.pkg().relativize(cfg.runtimeExtract()).toString());
		if (!Files.isDirectory(cfg.runtimeImage()))
			throw new IllegalStateException("expected " + cfg.runtimeImage() + " after unpacking the runtime");
		log("runtime image: " + cfg.runtimeImage());

		List<String> command = new ArrayList<>(List.of(cfg.jpackage(),
			"--type", "app-image",
			"--name", APP_NAME,
			"--dest", cfg.imageDir().toString(),
			"--input", cfg.input().toString(),
			"--main-jar", cfg.mainJar(),
			"--main-class", MAIN_CLASS,
			"--runtime-image", cfg.runtimeImage().toString(),
			"--app-version", cfg.appVersion(),
			"--icon", cfg.appIcon().toString(),
			// Same JVM flags rbxslicer-ui's exec:exec passes. JCEF's natives need native access, and
			// the JUL manager must be set before anything first touches java.util.logging.
			"--java-options", "--enable-native-access=ALL-UNNAMED",
			"--java-options", "-Djava.util.logging.manager=org.apache.logging.log4j.jul.LogManager"));
		if (cfg.os() == Os.MAC)
		{
			// macOS records associations in the app image (Info.plist); elsewhere the installer does.
			addAssociations(cfg, command);
			command.addAll(List.of("--mac-package-identifier", BUNDLE_ID, "--mac-package-name", APP_NAME));
			if (!cfg.macSignIdentity().isEmpty())
				command.addAll(List.of("--mac-sign", "--mac-signing-key-user-name", cfg.macSignIdentity()));
		}
		run(cfg.pkg(), command.toArray(String[]::new));

		if (cfg.os() == Os.MAC)
			restoreJcefFrameworks(cfg);
		// jpackage writes the launcher read-only, which makes the next "mvn clean" fail on Windows
		if (cfg.os() == Os.WINDOWS && !cfg.image().resolve(APP_NAME + ".exe").toFile().setWritable(true))
			throw new IllegalStateException("could not make " + APP_NAME + ".exe writable");

		log("app image: " + cfg.image());
	}

	private static void addAssociations(Config cfg, List<String> command) throws IOException
	{
		for (Path file : writeAssociations(cfg))
			command.addAll(List.of("--file-associations", file.toString()));
	}

	/** One jpackage --file-associations properties file per type; icons are absolute paths. */
	private static List<Path> writeAssociations(Config cfg) throws IOException
	{
		Files.createDirectories(cfg.associations());
		List<Path> files = new ArrayList<>();
		for (FileType type : FILE_TYPES)
		{
			Path icon = cfg.icons().resolve(type.extension() + cfg.os().iconExtension);
			if (!Files.isRegularFile(icon))
				throw new IllegalStateException(icon + " missing — re-run ui/scripts/render-app-icons.mjs");

			StringBuilder text = new StringBuilder()
				.append("extension=").append(type.extension()).append('\n')
				.append("mime-type=").append(type.mime()).append('\n')
				.append("description=").append(type.description()).append('\n')
				// forward slashes: in a .properties file "\" is an escape, so "C:\Users" reads as "C:Users"
				.append("icon=").append(icon.toString().replace('\\', '/')).append('\n');
			if (cfg.os() == Os.MAC)
			{
				text.append("mac.CFBundleTypeRole=").append(type.role()).append('\n');
				text.append("mac.LSHandlerRank=Owner\n");
			}
			Path file = cfg.associations().resolve(type.extension() + ".properties");
			Files.writeString(file, text.toString(), StandardCharsets.UTF_8);
			files.add(file);
		}
		return files;
	}

	/**
	 * jpackage's --runtime-image keeps only the JDK bundle's Contents/Home. JBR's JCEF (Chromium and
	 * its helper apps) lives beside it in Contents/Frameworks and is found relative to java.home, so
	 * without it the browser can't start. Confirmed by running jpackage on the JBR: the app image
	 * has no Frameworks. Copy it back, then re-sign — adding it broke the seal jpackage had made.
	 */
	private static void restoreJcefFrameworks(Config cfg) throws Exception
	{
		Path source = cfg.runtimeImage().resolve("Contents/Frameworks");
		Path target = cfg.image().resolve("Contents/runtime/Contents/Frameworks");
		if (!Files.isDirectory(source))
			throw new IllegalStateException(source + " missing — the runtime has no JCEF (is it a jbr_jcef build?)");
		if (!Files.isDirectory(target))
		{
			// ditto, not cp: keeps symlinks, modes and extended attributes of the helper app bundles
			run(cfg.pkg(), "ditto", source.toString(), target.toString());
			log("restored JCEF frameworks into the runtime");
		}

		boolean identity = !cfg.macSignIdentity().isEmpty();
		List<String> sign = new ArrayList<>(List.of("codesign", "--force", "--deep",
			"--preserve-metadata=entitlements", "-s", identity ? cfg.macSignIdentity() : "-"));
		if (identity)
			sign.addAll(List.of("--options", "runtime", "--timestamp"));
		sign.add(cfg.image().toString());
		run(cfg.pkg(), sign.toArray(String[]::new));
		log("re-signed " + (identity ? "with '" + cfg.macSignIdentity() + "'" : "ad hoc"));
	}

	// ------------------------------------------------------------- installer

	private static void installer(Config cfg) throws Exception
	{
		if (!Files.isDirectory(cfg.image()))
			throw new IllegalStateException(cfg.image() + " missing — run the app-image phase");

		deleteTree(cfg.installerDir());
		Files.createDirectories(cfg.installerDir());

		List<String> command = new ArrayList<>(List.of(cfg.jpackage(),
			"--type", cfg.type(),
			"--name", APP_NAME,
			"--app-image", cfg.image().toString(),
			"--app-version", cfg.appVersion(),
			"--dest", cfg.installerDir().toString()));
		switch (cfg.os())
		{
			case WINDOWS ->
			{
				if (cfg.type().equals("msi"))
					requireWixExtensions();
				// vendor and menu group default to "Unknown"; per-machine install is jpackage's default
				command.addAll(List.of("--vendor", APP_NAME, "--win-menu", "--win-menu-group", APP_NAME,
					"--win-shortcut", "--win-dir-chooser", "--win-upgrade-uuid", cfg.winUpgradeUuid()));
				addAssociations(cfg, command);
			}
			case LINUX ->
			{
				command.addAll(List.of("--linux-shortcut", "--linux-package-name", APP_NAME));
				addAssociations(cfg, command);
			}
			case MAC ->
			{
				// the signed app image is what gets installed; nothing to add for dmg
			}
		}
		run(cfg.pkg(), command.toArray(String[]::new));

		// jpackage names it rbxslicer-<numeric version>.<ext> (deb/rpm add arch); normalise so the
		// pom's attach-artifact doesn't have to know.
		Path produced;
		try (Stream<Path> files = Files.list(cfg.installerDir()))
		{
			List<Path> candidates = files.filter(p -> p.getFileName().toString().endsWith("." + cfg.type())).toList();
			if (candidates.size() != 1)
				throw new IllegalStateException("expected exactly one ." + cfg.type() + " in " + cfg.installerDir() + ", found " + candidates);
			produced = candidates.get(0);
		}
		Files.move(produced, cfg.installer());
		log("installer: " + cfg.installer() + " (" + Files.size(cfg.installer()) / (1024 * 1024) + " MB)");
	}

	/**
	 * WiX 4+ needs the two extensions jpackage passes with -ext, and WiX 7 refuses every command until
	 * its EULA is accepted; both otherwise surface deep in jpackage's output. Without a "wix" command
	 * on PATH there is nothing to check (jpackage may be using WiX 3).
	 */
	private static void requireWixExtensions() throws Exception
	{
		String extensions;
		try
		{
			extensions = capture("wix", "extension", "list", "-g");
		}
		catch (IOException e)
		{
			return;
		}
		catch (IllegalStateException e)
		{
			extensions = e.getMessage();
		}
		if (extensions.contains("WixToolset.Util.wixext") && extensions.contains("WixToolset.UI.wixext"))
			return;
		throw new IllegalStateException("WiX is not ready for jpackage: " + extensions.strip()
			+ "\nRun once (version = your WiX version; 'eula accept' is WiX 7+ only):"
			+ "\n  wix eula accept wix7"
			+ "\n  wix extension add -g WixToolset.Util.wixext/7.0.1"
			+ "\n  wix extension add -g WixToolset.UI.wixext/7.0.1");
	}

	// ---------------------------------------------------------------- verify

	private static void verify(Config cfg) throws Exception
	{
		if (!Files.isDirectory(cfg.image()))
			throw new IllegalStateException(cfg.image() + " missing — run the app-image phase");
		if (!Files.isRegularFile(cfg.installer()) || Files.size(cfg.installer()) == 0)
			throw new IllegalStateException(cfg.installer() + " missing or empty — run the installer phase");

		List<String> failures = new ArrayList<>();

		if (findFiles(cfg.image(), p -> p.getFileName().toString().matches("rbxslicer-curaengine-.*-natives-.*\\.jar")).isEmpty())
			failures.add("the CuraEngine natives jar is not in the application (Slice would report \"CuraEngine is not available\")");

		if (findFiles(cfg.image(), p -> p.getFileName().toString().matches("rbxslicer-occt-.*-natives-.*\\.jar")).isEmpty())
			failures.add("the STEP tessellator natives jar is not in the application (STEP import would fail)");

		List<Path> javas = findFiles(cfg.image(), p -> p.toString().replace('\\', '/').matches(".*/runtime/.*bin/java(\\.exe)?$"));
		if (javas.isEmpty())
		{
			failures.add("no runtime bin/java in the app image");
		}
		else
		{
			String version = capture(javas.get(0).toString(), "-version");
			if (!version.contains("JBR"))
				failures.add("the bundled runtime is not a JetBrains Runtime: " + version.strip());
			else
				log("runtime reports: " + version.lines().filter(l -> l.contains("JBR")).findFirst().orElse("").strip());
		}

		if (cfg.os() == Os.MAC)
			verifyMac(cfg, failures);
		if (cfg.os() == Os.WINDOWS)
			verifyWindows(cfg, failures);

		if (!failures.isEmpty())
			throw new IllegalStateException("verify failed:\n  - " + String.join("\n  - ", failures));
		log("verify ok");
	}

	private static void verifyWindows(Config cfg, List<String> failures)
	{
		for (String file : List.of(APP_NAME + ".exe", "runtime/bin/jcef.dll", "runtime/bin/libcef.dll",
			"runtime/bin/jcef_helper.exe"))
			if (!Files.isRegularFile(cfg.image().resolve(file)))
				failures.add(file + " is missing from the app image — the app or its browser cannot start");
	}

	private static void verifyMac(Config cfg, List<String> failures) throws Exception
	{
		Path app = cfg.image();

		if (!Files.isDirectory(app.resolve("Contents/runtime/Contents/Frameworks/cef_server.app")))
			failures.add("JCEF (Contents/runtime/Contents/Frameworks/cef_server.app) is missing — the browser cannot start");

		try
		{
			run(cfg.pkg(), "codesign", "--verify", "--deep", "--strict", app.toString());
			log("codesign --verify --deep --strict ok");
		}
		catch (IllegalStateException e)
		{
			failures.add("codesign --verify --deep --strict failed on the app");
		}

		String plist = capture("plutil", "-convert", "json", "-o", "-", app.resolve("Contents/Info.plist").toString());
		if (!plist.contains("CFBundleDocumentTypes"))
			failures.add("Info.plist has no CFBundleDocumentTypes — no file type is associated");
		for (FileType type : FILE_TYPES)
		{
			if (!plist.contains("\"" + type.extension() + "\""))
				failures.add("Info.plist does not associate ." + type.extension());
			if (!Files.isRegularFile(app.resolve("Contents/Resources/" + type.extension() + ".icns")))
				failures.add("no icon for ." + type.extension() + " in Contents/Resources");
		}
	}

	// --------------------------------------------------------------- helpers

	private static List<Path> findFiles(Path root, java.util.function.Predicate<Path> filter) throws IOException
	{
		try (Stream<Path> paths = Files.walk(root))
		{
			return paths.filter(Files::isRegularFile).filter(filter).toList();
		}
	}

	private static void deleteTree(Path root) throws IOException
	{
		if (!Files.exists(root))
			return;
		try (Stream<Path> paths = Files.walk(root))
		{
			for (Path p : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator)
				Files.delete(p);
		}
	}

	private static void run(Path cwd, String... command) throws Exception
	{
		log("$ " + String.join(" ", command));
		Process process = new ProcessBuilder(command).directory(cwd.toFile()).inheritIO().start();
		int exit = process.waitFor();
		if (exit != 0)
			throw new IllegalStateException(command[0] + " exited " + exit);
	}

	/** stdout + stderr of a command that must succeed (java -version writes to stderr). */
	private static String capture(String... command) throws Exception
	{
		Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
		String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		int exit = process.waitFor();
		if (exit != 0)
			throw new IllegalStateException(command[0] + " exited " + exit + ": " + output);
		return output;
	}

	private static void log(String message)
	{
		System.out.println("[package] " + message);
	}
}
