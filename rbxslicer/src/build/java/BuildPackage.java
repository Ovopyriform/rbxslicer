import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Packages rbxslicer for the host OS with jpackage. A Java 25 single-file source program (JEP 330),
 * launched by exec-maven-plugin — same shape as rbxslicer-jvm's BuildJvm. Configured by
 * {@code -Dpkg.*} system properties (see pom.xml); one phase per invocation:
 *
 * <pre>
 *   app-image   unpack the JBR, write file associations, jpackage --type app-image, macOS fix-up
 *   installer   jpackage --type &lt;msi|deb|...&gt; from the app image; a macOS .dmg (and a signed .pkg)
 *               is packed with hdiutil / pkgbuild instead, and can be notarized and stapled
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

	/** Where a jar keeps 32-bit macOS natives (jSerialComm's layout). */
	private static final String I386_NATIVES = "/OSX/x86";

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
		String type, String macSignIdentity, String macInstallerIdentity, String macNotaryProfile,
		String winUpgradeUuid, Os os)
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
				System.getProperty("pkg.macInstallerIdentity", "").trim(),
				System.getProperty("pkg.macNotaryProfile", "").trim(),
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

		/** A "-" identity is an ad hoc rehearsal of signing: hardened runtime, but no certificate. */
		boolean macCertificate()
		{
			return !macSignIdentity.isEmpty() && !macSignIdentity.equals("-");
		}

		Path entitlements()
		{
			return basedir.resolve("src/packaging/macos/entitlements.plist");
		}

		/** The .dmg window's committed layout; see make-dmg-layout.sh there. */
		Path dmgAssets()
		{
			return basedir.resolve("src/packaging/macos/dmg");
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

	/** Fails before the slow part: a build must not end less signed than was asked for. */
	private static void checkMacSigning(Config cfg)
	{
		if (cfg.os() != Os.MAC)
			return;
		if (cfg.type().equals("pkg") && cfg.macSignIdentity().isEmpty() != cfg.macInstallerIdentity().isEmpty())
			throw new IllegalStateException("a signed .pkg needs both -Dmac.sign.identity=\"Developer ID Application: ...\""
				+ " and -Dmac.installer.identity=\"Developer ID Installer: ...\"");
		if (cfg.macNotaryProfile().isEmpty())
			return;
		if (!cfg.macCertificate())
			throw new IllegalStateException("notarizing needs -Dmac.sign.identity=\"Developer ID Application: ...\"");
		if (cfg.type().equals("pkg") && cfg.macInstallerIdentity().equals("-"))
			throw new IllegalStateException("notarizing a .pkg needs -Dmac.installer.identity=\"Developer ID Installer: ...\"");
	}

	private static void appImage(Config cfg) throws Exception
	{
		if (!Files.isRegularFile(cfg.runtimeTar()))
			throw new IllegalStateException(cfg.runtimeTar() + " missing — the copy-runtime-image dependency step did not run");
		if (!Files.isRegularFile(cfg.input().resolve(cfg.mainJar())))
			throw new IllegalStateException(cfg.input().resolve(cfg.mainJar()) + " missing — the copy-app-classpath step did not run");

		checkMacSigning(cfg);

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
		}
		run(cfg.pkg(), command.toArray(String[]::new));

		if (cfg.os() == Os.MAC)
		{
			remove32BitNatives(cfg);
			restoreJcefFrameworks(cfg);
		}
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
	 * jSerialComm's jar carries an i386 macOS library. No macOS the app supports can run 32-bit code,
	 * and notarization would still inspect it. Before the re-sign, which seals the jars.
	 */
	private static void remove32BitNatives(Config cfg) throws IOException
	{
		for (Path jar : appJars(cfg.image()))
		{
			try (FileSystem zip = FileSystems.newFileSystem(jar))
			{
				Path i386 = zip.getPath(I386_NATIVES);
				if (Files.exists(i386))
				{
					deleteTree(i386);
					log("removed 32-bit natives from " + jar.getFileName());
				}
			}
		}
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

		if (cfg.macSignIdentity().isEmpty())
		{
			run(cfg.pkg(), "codesign", "--force", "--deep", "--preserve-metadata=entitlements", "-s", "-",
				cfg.image().toString());
			log("re-signed ad hoc");
		}
		else
		{
			signApp(cfg);
		}
	}

	// --------------------------------------------------------------- signing

	/**
	 * Signs inside out with the hardened runtime: loose Mach-O files, then nested bundles deepest
	 * first, then the app. Not {@code --deep}, which skips code outside the standard bundle
	 * locations. JBR's Frameworks keep the entitlements JetBrains gave each helper; everything else
	 * gets ours. Those helper entitlements keep library validation on, which needs one Team ID across
	 * the app, so an ad hoc rehearsal (no Team ID) gives the Frameworks ours too. Natives inside jars
	 * are signed first, as the app's seal covers the jars.
	 */
	private static void signApp(Config cfg) throws Exception
	{
		Path app = cfg.image();
		Path frameworks = app.resolve("Contents/runtime/Contents/Frameworks");
		List<Path> paths;
		try (Stream<Path> walk = Files.walk(app))
		{
			paths = walk.filter(p -> !Files.isSymbolicLink(p) && !p.equals(app)).toList();
		}

		List<String> ours = new ArrayList<>();
		List<String> theirs = new ArrayList<>();
		for (Path path : paths)
			if (Files.isRegularFile(path) && !isBundleExecutable(path) && isMachO(path))
				(path.startsWith(frameworks) ? theirs : ours).add(path.toString());
		signJarNatives(cfg);
		codesign(cfg, false, ours);
		codesign(cfg, cfg.macCertificate(), theirs);

		List<Path> bundles = paths.stream()
			.filter(p -> Files.isDirectory(p) && isBundle(app, p))
			.sorted(Comparator.comparingInt(Path::getNameCount).reversed())
			.toList();
		for (Path bundle : bundles)
			codesign(cfg, cfg.macCertificate() && bundle.startsWith(frameworks), List.of(bundle.toString()));
		codesign(cfg, false, List.of(app.toString()));

		log("signed " + (cfg.macCertificate() ? "with '" + cfg.macSignIdentity() + "'" : "ad hoc, hardened runtime"));
	}

	/**
	 * Notarization checks inside jars too: CuraEngine, step2mesh and jSerialComm ship their natives
	 * that way and extract them at run time.
	 */
	private static void signJarNatives(Config cfg) throws Exception
	{
		for (Path jar : appJars(cfg.image()))
		{
			try (FileSystem zip = FileSystems.newFileSystem(jar))
			{
				for (Path entry : machOEntries(zip))
				{
					Path copy = extract(entry);
					codesign(cfg, false, List.of(copy.toString()));
					Files.copy(copy, entry, StandardCopyOption.REPLACE_EXISTING);
					deleteTree(copy.getParent());
				}
			}
		}
	}

	private static List<Path> appJars(Path app) throws IOException
	{
		return findFiles(app.resolve("Contents/app"), p -> p.getFileName().toString().endsWith(".jar"));
	}

	private static List<Path> machOEntries(FileSystem zip) throws IOException
	{
		List<Path> entries = new ArrayList<>();
		try (Stream<Path> walk = Files.walk(zip.getPath("/")))
		{
			for (Path entry : (Iterable<Path>) walk::iterator)
				if (Files.isRegularFile(entry) && isMachO(entry))
					entries.add(entry);
		}
		return entries;
	}

	/** A copy of a jar entry, under its own name, in a new temporary directory. */
	private static Path extract(Path entry) throws IOException
	{
		Path copy = Files.createTempDirectory("rbxslicer-sign").resolve(entry.getFileName().toString());
		Files.copy(entry, copy);
		return copy;
	}

	private static void codesign(Config cfg, boolean keepEntitlements, List<String> targets) throws Exception
	{
		if (targets.isEmpty())
			return;
		List<String> command = new ArrayList<>(List.of("codesign", "--force", "--options", "runtime",
			"-s", cfg.macSignIdentity()));
		if (cfg.macCertificate())
			command.add("--timestamp");
		if (keepEntitlements)
			command.add("--preserve-metadata=entitlements");
		else
			command.addAll(List.of("--entitlements", cfg.entitlements().toString()));
		command.addAll(targets);
		run(cfg.pkg(), command.toArray(String[]::new));
	}

	/** Nested code bundles; Contents/runtime is jpackage's, a bundle despite having no extension. */
	private static boolean isBundle(Path app, Path dir)
	{
		return dir.getFileName().toString().matches(".*\\.(app|framework|xpc|bundle)")
			|| dir.equals(app.resolve("Contents/runtime"));
	}

	/** A bundle's main executable is signed by signing the bundle, after what is nested in it. */
	private static boolean isBundleExecutable(Path file)
	{
		Path parent = file.getParent();
		String name = file.getFileName().toString();
		if (parent.endsWith("Contents/MacOS"))
		{
			Path bundle = parent.getParent().getParent();
			String bundleName = bundle.getFileName().toString();
			return bundleName.equals(name + ".app")
				|| (bundleName.equals("runtime") && name.equals("libjli.dylib"));
		}
		// Name.framework/Versions/X/Name
		Path versions = parent.getParent();
		return versions != null && versions.endsWith("Versions")
			&& versions.getParent().getFileName().toString().equals(name + ".framework");
	}

	/** Thin (64- or 32-bit) or universal Mach-O. The universal magic is also Java's class file magic. */
	private static boolean isMachO(Path file) throws IOException
	{
		try (var in = new DataInputStream(Files.newInputStream(file)))
		{
			byte[] head = in.readNBytes(8);
			if (head.length < 8)
				return false;
			ByteBuffer buffer = ByteBuffer.wrap(head);
			int magic = buffer.getInt();
			return magic == 0xCFFAEDFE || magic == 0xCEFAEDFE || (magic == 0xCAFEBABE && buffer.getInt() < 20);
		}
	}

	// ------------------------------------------------------------- installer

	private static void installer(Config cfg) throws Exception
	{
		if (!Files.isDirectory(cfg.image()))
			throw new IllegalStateException(cfg.image() + " missing — run the app-image phase");
		checkMacSigning(cfg);
		if (cfg.os() == Os.MAC && cfg.type().equals("dmg"))
			for (String asset : List.of("background.tiff", "DS_Store"))
				if (!Files.isRegularFile(cfg.dmgAssets().resolve(asset)))
					throw new IllegalStateException(cfg.dmgAssets().resolve(asset) + " missing — see make-dmg-layout.sh beside it");

		deleteTree(cfg.installerDir());
		Files.createDirectories(cfg.installerDir());

		if (cfg.os() == Os.MAC && (cfg.type().equals("dmg") || !cfg.macSignIdentity().isEmpty()))
		{
			macInstaller(cfg);
			log("installer: " + cfg.installer() + " (" + Files.size(cfg.installer()) / (1024 * 1024) + " MB)");
			return;
		}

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
				// unsigned .pkg: nothing to add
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
	 * Not jpackage: given --app-image it re-signs its copy of the app ad hoc (seen for both dmg and
	 * pkg), which throws a signature away; and it lays out a .dmg by scripting Finder, which without
	 * Automation permission fails while jpackage still exits 0. These tools pack the app as it is.
	 */
	private static void macInstaller(Config cfg) throws Exception
	{
		if (!cfg.type().equals("dmg") && !cfg.type().equals("pkg"))
			throw new IllegalStateException("signing supports -Dpackage.type=dmg or pkg, not " + cfg.type());

		Path root = cfg.pkg().resolve("installer-root");
		deleteTree(root);
		Files.createDirectories(root);
		run(cfg.pkg(), "ditto", cfg.image().toString(), root.resolve(APP_NAME + ".app").toString());

		if (cfg.type().equals("dmg"))
			macDmg(cfg, root);
		else
			macPkg(cfg, root);
		deleteTree(root);

		if (!cfg.macNotaryProfile().isEmpty())
			notarize(cfg);
	}

	/** Adds the Applications link and the committed window layout to {@code root}, and packs it. */
	private static void macDmg(Config cfg, Path root) throws Exception
	{
		Files.createSymbolicLink(root.resolve("Applications"), Path.of("/Applications"));
		Files.createDirectory(root.resolve(".background"));
		Files.copy(cfg.dmgAssets().resolve("background.tiff"), root.resolve(".background/background.tiff"));
		Files.copy(cfg.dmgAssets().resolve("DS_Store"), root.resolve(".DS_Store"));
		Files.copy(cfg.appIcon(), root.resolve(".VolumeIcon.icns"));

		// Writable first: the volume's custom-icon flag can only be set on a mounted volume.
		Path writable = cfg.pkg().resolve("writable.dmg");
		Files.deleteIfExists(writable);
		run(cfg.pkg(), "hdiutil", "create", "-volname", APP_NAME, "-fs", "HFS+", "-format", "UDRW",
			"-srcfolder", root.toString(), writable.toString());
		useVolumeIcon(cfg, writable);
		run(cfg.pkg(), "hdiutil", "convert", writable.toString(), "-format", "UDZO", "-o", cfg.installer().toString());
		Files.delete(writable);

		if (cfg.macSignIdentity().isEmpty())
			return;
		List<String> command = new ArrayList<>(List.of("codesign", "-s", cfg.macSignIdentity()));
		if (cfg.macCertificate())
			command.add("--timestamp");
		command.add(cfg.installer().toString());
		run(cfg.pkg(), command.toArray(String[]::new));
	}

	private static void useVolumeIcon(Config cfg, Path writable) throws Exception
	{
		Path mounted = cfg.pkg().resolve("writable");
		run(cfg.pkg(), "hdiutil", "attach", "-quiet", "-nobrowse", "-mountpoint", mounted.toString(), writable.toString());
		try
		{
			run(cfg.pkg(), "xcrun", "SetFile", "-a", "C", mounted.toString());
		}
		catch (IllegalStateException e)
		{
			log("warning: SetFile failed, the .dmg volume has no custom icon: " + e.getMessage());
		}
		finally
		{
			run(cfg.pkg(), "hdiutil", "detach", "-quiet", mounted.toString());
		}
	}

	private static void macPkg(Config cfg, Path root) throws Exception
	{
		// Not relocatable, else Installer "upgrades" any copy it finds, such as this build's own.
		Path components = cfg.pkg().resolve("components.plist");
		Files.writeString(components, """
			<?xml version="1.0" encoding="UTF-8"?>
			<plist version="1.0"><array><dict>
				<key>RootRelativeBundlePath</key><string>%s.app</string>
				<key>BundleIsRelocatable</key><false/>
				<key>BundleOverwriteAction</key><string>upgrade</string>
			</dict></array></plist>
			""".formatted(APP_NAME), StandardCharsets.UTF_8);
		List<String> command = new ArrayList<>(List.of("pkgbuild",
			"--root", root.toString(),
			"--component-plist", components.toString(),
			"--install-location", "/Applications",
			"--identifier", BUNDLE_ID,
			"--version", cfg.appVersion()));
		if (!cfg.macInstallerIdentity().equals("-"))
			command.addAll(List.of("--sign", cfg.macInstallerIdentity(), "--timestamp"));
		command.add(cfg.installer().toString());
		run(cfg.pkg(), command.toArray(String[]::new));
	}

	/**
	 * Submits the installer to Apple, waits, and staples the ticket to it. The profile is one saved
	 * with {@code xcrun notarytool store-credentials}, so no credential passes through the build.
	 */
	private static void notarize(Config cfg) throws Exception
	{
		log("notarizing " + cfg.installer().getFileName() + " — waits for Apple, usually minutes");
		String result = capture("xcrun", "notarytool", "submit", cfg.installer().toString(),
			"--keychain-profile", cfg.macNotaryProfile(), "--wait");
		log(result.strip());
		// --wait can exit 0 for a rejected submission, so read the status.
		if (!result.contains("status: Accepted"))
		{
			Matcher id = Pattern.compile("id: ([0-9a-f-]{36})").matcher(result);
			if (id.find())
				run(cfg.pkg(), "xcrun", "notarytool", "log", id.group(1), "--keychain-profile", cfg.macNotaryProfile());
			throw new IllegalStateException("notarization was not accepted");
		}
		run(cfg.pkg(), "xcrun", "stapler", "staple", cfg.installer().toString());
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

		if (!cfg.macNotaryProfile().isEmpty())
			run(cfg.pkg(), "xcrun", "stapler", "validate", cfg.installer().toString());
		if (cfg.type().equals("dmg"))
			verifyDmg(cfg, failures);
		else if (!cfg.macSignIdentity().isEmpty())
			verifySignedPkg(cfg, failures);

		for (Path jar : appJars(app))
		{
			try (FileSystem zip = FileSystems.newFileSystem(jar))
			{
				if (Files.exists(zip.getPath(I386_NATIVES)))
					failures.add(jar.getFileName() + " still has 32-bit natives");
			}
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

	/** Mounts the .dmg: the app, the Applications link and the window layout; signatures if signed. */
	private static void verifyDmg(Config cfg, List<String> failures) throws Exception
	{
		if (!cfg.macSignIdentity().isEmpty())
			run(cfg.pkg(), "codesign", "--verify", "--strict", cfg.installer().toString());
		Path mounted = cfg.pkg().resolve("verify");
		deleteTree(mounted);
		run(cfg.pkg(), "hdiutil", "attach", "-quiet", "-nobrowse", "-readonly",
			"-mountpoint", mounted.toString(), cfg.installer().toString());
		try
		{
			Path applications = mounted.resolve("Applications");
			if (!Files.isSymbolicLink(applications) || !Files.readSymbolicLink(applications).equals(Path.of("/Applications")))
				failures.add("the .dmg has no Applications link");
			for (String file : List.of(".background/background.tiff", ".DS_Store"))
				if (!Files.isRegularFile(mounted.resolve(file)))
					failures.add("the .dmg has no " + file);

			Path app = mounted.resolve(APP_NAME + ".app");
			if (!Files.isDirectory(app))
				failures.add("the .dmg has no " + APP_NAME + ".app");
			else if (!cfg.macSignIdentity().isEmpty())
				verifySignedApp(cfg, app, failures);
		}
		finally
		{
			run(cfg.pkg(), "hdiutil", "detach", "-quiet", mounted.toString());
		}
	}

	/** Checks the installer and, because packing can re-sign, the app it actually carries. */
	private static void verifySignedPkg(Config cfg, List<String> failures) throws Exception
	{
		Path unpacked = cfg.pkg().resolve("verify");
		deleteTree(unpacked);
		if (!cfg.macInstallerIdentity().equals("-"))
			run(cfg.pkg(), "pkgutil", "--check-signature", cfg.installer().toString());
		run(cfg.pkg(), "pkgutil", "--expand-full", cfg.installer().toString(), unpacked.toString());
		verifySignedApp(cfg, unpacked.resolve("Payload/" + APP_NAME + ".app"), failures);
		deleteTree(unpacked);
	}

	private static void verifySignedApp(Config cfg, Path app, List<String> failures) throws Exception
	{
		run(cfg.pkg(), "codesign", "--verify", "--deep", "--strict", app.toString());
		String signature = capture("codesign", "-d", "--verbose=2", "--entitlements", "-", app.toString());
		if (!signature.contains("runtime)"))
			failures.add("the app in the installer is not signed with the hardened runtime");
		if (!signature.contains("com.apple.security.cs.allow-jit"))
			failures.add("the app in the installer has no allow-jit entitlement, so the JVM cannot start");
		if (cfg.macCertificate() && signature.contains("Signature=adhoc"))
			failures.add("the app in the installer is signed ad hoc, not with " + cfg.macSignIdentity());

		for (Path jar : appJars(app))
		{
			try (FileSystem zip = FileSystems.newFileSystem(jar))
			{
				for (Path entry : machOEntries(zip))
				{
					Path copy = extract(entry);
					if (!capture("codesign", "-d", "--verbose=2", copy.toString()).contains("runtime)"))
						failures.add(jar.getFileName() + "!" + entry + " is not signed with the hardened runtime");
					deleteTree(copy.getParent());
				}
			}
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
