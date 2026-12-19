import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Build-time orchestrator for rbxslicer-jvm. Not shipped — launched directly via Java's
 * single-file source launcher (JEP 330) from exec-maven-plugin, one execution per lifecycle
 * phase.
 *
 * Usage: java BuildJvm.java <phase> <basedir> <targetdir> <flavour> <version> <build>
 *                           <downloadDir> <osName> <osArch> <universal> [<artifactBase> <expectedClassifier>]
 *   phase: download | assemble | verify | package   (the last two extra args are package-only)
 *   universal: opt-in macOS aarch64+x64 build (classifier must then be {@code osx-universal}); off by
 *              default, ignored (with a log line) off macOS
 *
 *        java BuildJvm.java sdk <same ten args> <installDir> <toolchainsFile> <writeToolchain>
 *   Not part of the build: installs the host's JBR SDK (flavour {@code jbrsdk_jcef}) as the
 *   developer JDK behind rbxslicer-ui's jetbrains/25 Maven toolchain — see {@link #sdk}.
 *
 * Default, every OS: the host's own tarball, as is. macOS with universal=true: downloads the
 * osx-aarch64 and osx-x64 JBR tarballs and lipo-merges them into one universal runtime, then
 * re-signs it ad hoc.
 */
public class BuildJvm
{
	private static final String BASE_URL = "https://cache-redirector.jetbrains.com/intellij-jbr/";

	/** Everything under a bundle's signature directory: CodeResources plus any detached CodeDirectory etc. */
	private static final String SIGNATURE_DIR = "_CodeSignature/";

	/**
	 * Mach-O files that are thin x86_64 in <em>both</em> the aarch64 and x64 JBR builds (JOGL/gluegen
	 * natives JetBrains only builds for x86_64). Listed by name rather than matched by pattern so
	 * a new thin file turning up in a future JBR fails the build instead of passing silently.
	 */
	private static final Set<String> IDENTICAL_THIN_X86 = Set.of(
			"Contents/Home/lib/libgluegen_rt.dylib",
			"Contents/Home/lib/libjogl_desktop.dylib",
			"Contents/Home/lib/libjogl_mobile.dylib",
			"Contents/Home/lib/libnativewindow_awt.dylib",
			"Contents/Home/lib/libnativewindow_macosx.dylib",
			"Contents/Home/lib/libnewt_head.dylib");

	private static final String HOME = "Contents/Home";

	private static final String X64_VIEW = "Contents/Home-x64";

	/**
	 * Non-Mach-O files that legitimately differ between the two builds because they are
	 * arch-specific. Each is emitted twice: the aarch64 copy under {@code Home}, the x64 copy
	 * under {@code Home-x64}. Anything else that differs fails the build — extend this only with
	 * a reason.
	 * <ul>
	 * <li>{@code lib/modules}: the class image bakes in {@code PlatformProps}/{@code Architecture}
	 * constants and a per-module {@code macos-aarch64}/{@code macos-amd64} target. One file would
	 * make Java code on Intel see itself as aarch64.</li>
	 * <li>{@code *.jsa}: CDS archives are arch-specific and are validated against {@code modules}.</li>
	 * <li>{@code release}: informational ({@code OS_ARCH}).</li>
	 * </ul>
	 */
	private static final Set<String> ARCH_SPECIFIC = Set.of(
			HOME + "/lib/modules",
			HOME + "/release",
			HOME + "/lib/server/classes.jsa",
			HOME + "/lib/server/classes_nocoops.jsa");

	/**
	 * Files that must be real (not symlinks) in the x64 view. The JVM derives {@code java.home}
	 * from the realpath of the launcher, libjli and libjvm, so a symlink to the shared {@code Home}
	 * collapses the view back into it and the view's own {@code lib/modules} is never read.
	 * Verified by probe (view with these three real: java.home = the view, Architecture.current()
	 * = X64 from the view's modules; with them symlinked: java.home = shared Home). Everything
	 * else is read by path, so a symlink is fine.
	 */
	private static final Set<String> X64_VIEW_REAL = Set.of(
			"bin/java",
			"lib/libjli.dylib",
			"lib/server/libjvm.dylib");

	/**
	 * Files that legitimately exist in only one of the two builds, copied from whichever has them.
	 * CEF picks the {@code v8_context_snapshot.<arch>.bin} matching its process architecture at
	 * runtime; zlib.md is a legal notice that only the aarch64 build happens to carry.
	 */
	private static final Set<String> ONE_SIDED_OK = Set.of(
			"Contents/Frameworks/cef_server.app/Contents/Frameworks/Chromium Embedded Framework.framework/Resources/v8_context_snapshot.arm64.bin",
			"Contents/Frameworks/cef_server.app/Contents/Frameworks/Chromium Embedded Framework.framework/Resources/v8_context_snapshot.x86_64.bin",
			"Contents/Home/legal/java.base/zlib.md");

	private record Config(Path basedir, Path targetDir, String flavour, String version, String build,
			Path downloadDir, Host host)
	{
		Path jvmDir()
		{
			return targetDir.resolve("jvm");
		}

		Path distRoot()
		{
			return jvmDir().resolve("dist").resolve("jbr");
		}

		String tarballName(String platform)
		{
			return flavour + "-" + version + "-" + platform + "-" + build + ".tar.gz";
		}
	}

	private record Host(boolean mac, boolean windows, boolean universal, List<String> platforms, String classifier)
	{
		static Host of(String osName, String osArch, boolean universalRequested)
		{
			boolean mac = osName.equals("osx");
			boolean windows = osName.equals("windows");
			if (!mac && !windows && !osName.equals("linux"))
				throw new IllegalArgumentException("unsupported OS: " + osName);

			if (universalRequested && !mac)
				log("jvm.universal ignored — only supported on macOS (host " + osName + ")");

			if (universalRequested && mac)
				return new Host(true, false, true, List.of("osx-aarch64", "osx-x64"), "osx-universal");

			String arch = switch (osArch)
			{
				case "x86_64" -> "x64";
				case "aarch_64" -> "aarch64";
				default -> throw new IllegalArgumentException("unsupported architecture: " + osArch);
			};
			return new Host(mac, windows, false, List.of(osName + "-" + arch), osName + "-" + arch);
		}
	}

	public static void main(String[] args) throws Exception
	{
		int expectedArgs = switch (args.length == 0 ? "" : args[0])
		{
			case "package" -> 12;
			case "sdk" -> 13;
			default -> 10;
		};
		if (args.length != expectedArgs)
		{
			throw new IllegalArgumentException(
					"usage: BuildJvm <download|assemble|verify|package|sdk> <basedir> <targetdir> <flavour> <version> <build> "
							+ "<downloadDir> <osName> <osArch> <universal> "
							+ "[package: <artifactBase> <expectedClassifier> | sdk: <installDir> <toolchainsFile> <writeToolchain>]");
		}

		Config cfg = new Config(Path.of(args[1]), Path.of(args[2]), args[3], args[4], args[5],
				Path.of(args[6]), Host.of(args[7], args[8], Boolean.parseBoolean(args[9])));

		switch (args[0])
		{
			case "download" -> download(cfg);
			case "assemble" -> assemble(cfg);
			case "verify" -> verify(cfg);
			case "package" -> pack(cfg, args[10], args[11]);
			case "sdk" -> sdk(cfg, Path.of(args[10]), Path.of(args[11]), Boolean.parseBoolean(args[12]));
			default -> throw new IllegalArgumentException("unknown phase: " + args[0]);
		}
	}

	// ---------------------------------------------------------------- download

	private static void download(Config cfg) throws Exception
	{
		Files.createDirectories(cfg.downloadDir());
		HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS).build();

		for (String platform : cfg.host().platforms())
		{
			String file = cfg.tarballName(platform);
			Path dest = cfg.downloadDir().resolve(file);
			expectedChecksum(cfg, file); // fail before downloading anything we couldn't verify

			if (Files.exists(dest))
				log("cached " + file);
			else
			{
				log("downloading " + file);
				Path part = cfg.downloadDir().resolve(file + ".part");
				HttpResponse<Path> response = client.send(
						HttpRequest.newBuilder(URI.create(BASE_URL + file)).GET().build(),
						HttpResponse.BodyHandlers.ofFile(part));
				if (response.statusCode() != 200)
				{
					Files.deleteIfExists(part);
					throw new IOException("HTTP " + response.statusCode() + " downloading " + BASE_URL + file);
				}
				Files.move(part, dest, StandardCopyOption.REPLACE_EXISTING);
			}
			verifiedTarball(cfg, platform);
		}
	}

	private static String expectedChecksum(Config cfg, String file) throws IOException
	{
		Properties checksums = new Properties();
		try (InputStream in = Files.newInputStream(
				cfg.basedir().resolve("src/build/resources/jbr-checksums.properties")))
		{
			checksums.load(in);
		}
		String expected = checksums.getProperty(file);
		if (expected == null)
			throw new IllegalStateException("No pinned sha512 for " + file
					+ " in jbr-checksums.properties — add it from " + BASE_URL + file + ".checksum");
		return expected.trim();
	}

	/** Returns the cached tarball for the platform after re-checking it against the pinned sha512. */
	private static Path verifiedTarball(Config cfg, String platform) throws Exception
	{
		String file = cfg.tarballName(platform);
		Path tarball = cfg.downloadDir().resolve(file);
		if (!Files.isRegularFile(tarball))
			throw new IllegalStateException(tarball + " missing — run the download phase");

		String actual = sha512(tarball);
		if (!actual.equalsIgnoreCase(expectedChecksum(cfg, file)))
			throw new IllegalStateException("sha512 mismatch for " + tarball + "\n  expected "
					+ expectedChecksum(cfg, file) + "\n  actual   " + actual + "\nDelete the file to re-download.");
		log("sha512 ok " + file);
		return tarball;
	}

	private static String sha512(Path file) throws Exception
	{
		MessageDigest digest = MessageDigest.getInstance("SHA-512");
		try (InputStream in = Files.newInputStream(file))
		{
			byte[] buffer = new byte[1 << 16];
			int read;
			while ((read = in.read(buffer)) != -1)
				digest.update(buffer, 0, read);
		}
		StringBuilder hex = new StringBuilder();
		for (byte b : digest.digest())
			hex.append(String.format("%02x", b));
		return hex.toString();
	}

	// ---------------------------------------------------------------- assemble

	private static void assemble(Config cfg) throws Exception
	{
		Path extractDir = cfg.jvmDir().resolve("extract");
		deleteRecursive(extractDir);
		deleteRecursive(cfg.jvmDir().resolve("dist"));

		Map<String, Path> roots = new TreeMap<>();
		for (String platform : cfg.host().platforms())
		{
			Path tarball = verifiedTarball(cfg, platform);
			Path into = extractDir.resolve(platform);
			Files.createDirectories(into);
			log("extracting " + tarball.getFileName());
			run(into, "tar", "-xzf", tarball.toString(), "-C", into.toString());
			roots.put(platform, findRuntimeRoot(into, cfg.host()));
		}

		if (cfg.host().universal())
		{
			Path arm = roots.get("osx-aarch64");
			merge(arm, roots.get("osx-x64"), cfg.distRoot());
			sign(cfg, arm, cfg.distRoot());
		}
		else
			copyTree(roots.values().iterator().next(), cfg.distRoot());

		log("assembled " + cfg.distRoot());
	}

	private static Path findRuntimeRoot(Path extracted, Host host) throws IOException
	{
		String marker = host.mac() ? "Contents/Home/bin/java"
				: host.windows() ? "bin/java.exe"
				: "bin/java";
		try (Stream<Path> paths = Files.walk(extracted, 4))
		{
			return paths.filter(Files::isDirectory)
					.filter(p -> Files.isRegularFile(p.resolve(marker)))
					.findFirst()
					.orElseThrow(() -> new IllegalStateException("no runtime (" + marker + ") found under " + extracted));
		}
	}

	// ---------------------------------------------------------------- macOS merge

	private static void merge(Path arm, Path x64, Path out) throws Exception
	{
		Map<String, Path> armEntries = listEntries(arm);
		Map<String, Path> x64Entries = listEntries(x64);
		List<String> problems = new ArrayList<>();

		Set<String> all = new java.util.TreeSet<>(armEntries.keySet());
		all.addAll(x64Entries.keySet());

		int merged = 0;
		int copied = 0;
		for (String rel : all)
		{
			Path a = armEntries.get(rel);
			Path x = x64Entries.get(rel);
			Path o = out.resolve(rel);

			if (a == null || x == null)
			{
				if (isSeal(rel))
					continue;
				Path only = a != null ? a : x;
				if (!ONE_SIDED_OK.contains(rel) && !Files.isDirectory(only))
					problems.add("only in " + (a != null ? "aarch64" : "x64") + " build: " + rel);
				else if (Files.isDirectory(only))
					Files.createDirectories(o);
				else
				{
					Files.createDirectories(o.getParent());
					copyFile(only, o);
					copied++;
				}
				continue;
			}

			if (Files.isSymbolicLink(a))
			{
				if (!Files.isSymbolicLink(x) || !Files.readSymbolicLink(a).equals(Files.readSymbolicLink(x)))
					problems.add("symlink differs between builds: " + rel);
				else
				{
					Files.createDirectories(o.getParent());
					Files.createSymbolicLink(o, Files.readSymbolicLink(a));
				}
				continue;
			}
			if (Files.isDirectory(a))
			{
				if (!Files.isDirectory(x, LinkOption.NOFOLLOW_LINKS))
					problems.add("directory in aarch64 build, not in x64: " + rel);
				else
					Files.createDirectories(o);
				continue;
			}
			if (Files.isSymbolicLink(x) || Files.isDirectory(x))
			{
				problems.add("file in aarch64 build, not a file in x64: " + rel);
				continue;
			}
			if (isSeal(rel))
				continue; // stale seal; re-signing regenerates it

			Files.createDirectories(o.getParent());
			boolean aMach = isMachO(a);
			if (aMach != isMachO(x))
			{
				problems.add("Mach-O in one build only: " + rel);
				continue;
			}

			if (aMach)
			{
				Set<String> aArchs = lipoArchs(a);
				Set<String> xArchs = lipoArchs(x);
				if (Collections.disjoint(aArchs, xArchs))
				{
					Files.deleteIfExists(o);
					run(out, "lipo", "-create", "-output", o.toString(), x.toString(), a.toString());
					Files.setPosixFilePermissions(o, Files.getPosixFilePermissions(a));
					merged++;
					continue;
				}
				if (!aArchs.equals(xArchs))
					problems.add("overlapping architectures " + aArchs + " / " + xArchs + ": " + rel);
				else if (!IDENTICAL_THIN_X86.contains(rel))
					problems.add("same architecture " + aArchs + " in both builds, not on the allowlist: " + rel);
				else if (!identicalIgnoringSignature(a, x))
					problems.add("expected-identical thin file differs between builds (beyond its signature): " + rel);
				else
				{
					copyFile(a, o);
					copied++;
				}
				continue;
			}

			if (Files.mismatch(a, x) == -1)
			{
				copyFile(a, o);
				copied++;
			}
			else if (ARCH_SPECIFIC.contains(rel))
			{
				Path xo = out.resolve(X64_VIEW + rel.substring(HOME.length()));
				Files.createDirectories(xo.getParent());
				copyFile(a, o);
				copyFile(x, xo);
				copied += 2;
			}
			else
				problems.add("non-Mach-O file differs between builds, not on the allowlist: " + rel);
		}

		if (!problems.isEmpty())
			throw new IllegalStateException("universal merge failed:\n  " + String.join("\n  ", problems));
		log("merged " + merged + " Mach-O files with lipo, copied " + copied + " others");

		buildX64View(out);
	}

	/**
	 * Creates {@code Home-x64}: the x64 java.home view. Arch-specific files were already placed
	 * by {@link #merge}; the path-defining binaries are real copies of the universal files; every
	 * other entry is a relative symlink into {@code Home}.
	 */
	private static void buildX64View(Path out) throws IOException
	{
		Path home = out.resolve(HOME);
		Path view = out.resolve(X64_VIEW);
		int links = 0;
		try (Stream<Path> paths = Files.walk(home))
		{
			for (Path p : (Iterable<Path>) paths.filter(q -> !q.equals(home))::iterator)
			{
				Path target = view.resolve(home.relativize(p).toString());
				if (Files.exists(target, LinkOption.NOFOLLOW_LINKS))
					continue;
				Files.createDirectories(target.getParent());
				if (Files.isSymbolicLink(p))
					Files.createSymbolicLink(target, Files.readSymbolicLink(p));
				else if (Files.isDirectory(p))
					Files.createDirectories(target);
				else if (X64_VIEW_REAL.contains(home.relativize(p).toString().replace('\\', '/')))
					copyFile(p, target);
				else
				{
					Files.createSymbolicLink(target, target.getParent().relativize(p));
					links++;
				}
			}
		}
		log("built x64 view: " + links + " symlinks into Home");
	}

	private static boolean isSeal(String rel)
	{
		return rel.contains(SIGNATURE_DIR) || rel.equals("Contents/CodeResources");
	}

	/** JetBrains signs each build separately, so otherwise-identical binaries differ by signature timestamp. */
	private static boolean identicalIgnoringSignature(Path a, Path b) throws Exception
	{
		Path tmp = Files.createTempDirectory("rbxslicer-jvm-cmp");
		try
		{
			Path ca = tmp.resolve("a");
			Path cb = tmp.resolve("b");
			Files.copy(a, ca);
			Files.copy(b, cb);
			run(tmp, "codesign", "--remove-signature", ca.toString());
			run(tmp, "codesign", "--remove-signature", cb.toString());
			return Files.mismatch(ca, cb) == -1;
		}
		finally
		{
			deleteRecursive(tmp);
		}
	}

	/** Every entry under {@code root} (dirs, files, symlinks — links not followed), keyed by '/' relative path. */
	private static Map<String, Path> listEntries(Path root) throws IOException
	{
		Map<String, Path> entries = new TreeMap<>();
		try (Stream<Path> paths = Files.walk(root))
		{
			paths.filter(p -> !p.equals(root))
					.forEach(p -> entries.put(root.relativize(p).toString().replace('\\', '/'), p));
		}
		return entries;
	}

	private static Set<String> lipoArchs(Path macho) throws Exception
	{
		return new HashSet<>(List.of(String.join(" ", run(macho.getParent(), "lipo", "-archs", macho.toString())).trim().split("\\s+")));
	}

	/**
	 * Thin Mach-O by magic, or fat by {@code CAFEBABE} followed by a small architecture count —
	 * a Java class file shares that magic but its next word (minor/major version) is &ge; 45.
	 */
	private static boolean isMachO(Path file) throws IOException
	{
		if (Files.size(file) < 8)
			return false;
		byte[] head = new byte[8];
		try (InputStream in = Files.newInputStream(file))
		{
			if (in.readNBytes(head, 0, 8) < 8)
				return false;
		}
		int magic = beInt(head, 0);
		return switch (magic)
		{
			case 0xFEEDFACF, 0xCFFAEDFE -> true;
			case 0xCAFEBABE, 0xCAFEBABF ->
			{
				int count = beInt(head, 4);
				yield count > 0 && count < 45;
			}
			default -> false;
		};
	}

	private static int beInt(byte[] b, int offset)
	{
		return (b[offset] & 0xFF) << 24 | (b[offset + 1] & 0xFF) << 16 | (b[offset + 2] & 0xFF) << 8 | (b[offset + 3] & 0xFF);
	}

	// ---------------------------------------------------------------- macOS signing

	/**
	 * Ad hoc re-sign, inside-out: every Mach-O, then nested bundles deepest-first, then the outer
	 * bundle. Required on arm64 (the kernel kills a process whose signature is invalid) and the
	 * merge invalidated JetBrains' seals. No hardened runtime — that is the bundling iteration's
	 * Developer ID signing; the original entitlements are carried over for it.
	 */
	private static void sign(Config cfg, Path arm, Path out) throws Exception
	{
		Path entitlementsDir = cfg.jvmDir().resolve("entitlements");
		Files.createDirectories(entitlementsDir);

		List<Path> machos = new ArrayList<>();
		try (Stream<Path> paths = Files.walk(out))
		{
			for (Path p : (Iterable<Path>) paths::iterator)
				if (!Files.isSymbolicLink(p) && Files.isRegularFile(p) && isMachO(p))
					machos.add(p);
		}
		int n = 0;
		for (Path macho : machos)
		{
			String rel = out.relativize(macho).toString();
			// Home-x64's real copies are the universal Home files; their entitlements come from there
			Path source = arm.resolve(rel.startsWith(X64_VIEW + "/") ? HOME + rel.substring(X64_VIEW.length()) : rel);
			Path entitlements = extractEntitlements(source, entitlementsDir.resolve((n++) + ".plist"));
			codesign(macho, entitlements, false);
		}

		List<Path> bundles = new ArrayList<>();
		try (Stream<Path> paths = Files.walk(out))
		{
			paths.filter(Files::isDirectory)
					.filter(p -> p.getFileName().toString().endsWith(".app") || p.getFileName().toString().endsWith(".framework"))
					.forEach(bundles::add);
		}
		bundles.sort(Comparator.comparingInt(Path::getNameCount).reversed());
		for (Path bundle : bundles)
			codesign(bundle, null, true);

		codesign(out, null, true);
		log("signed " + machos.size() + " Mach-O files, " + (bundles.size() + 1) + " bundles (ad hoc)");
	}

	/** Entitlements XML of the original signed file, or null if it had none. */
	private static Path extractEntitlements(Path source, Path into) throws Exception
	{
		ProcessBuilder pb = new ProcessBuilder("codesign", "-d", "--entitlements", ":-", source.toString());
		pb.redirectError(ProcessBuilder.Redirect.DISCARD);
		Process process = pb.start();
		String xml = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		process.waitFor();
		if (!xml.contains("<plist"))
			return null;
		Files.writeString(into, xml);
		return into;
	}

	private static void codesign(Path target, Path entitlements, boolean bundle) throws Exception
	{
		// codesign rewrites the file in place; the JBR ships some read-only
		Set<PosixFilePermission> original = Files.getPosixFilePermissions(target);
		Set<PosixFilePermission> writable = new HashSet<>(original);
		writable.add(PosixFilePermission.OWNER_WRITE);
		Files.setPosixFilePermissions(target, writable);
		try
		{
			List<String> command = new ArrayList<>(List.of("codesign", "--force", "-s", "-"));
			if (entitlements != null)
				command.addAll(List.of("--entitlements", entitlements.toString()));
			if (bundle)
				command.add("--preserve-metadata=entitlements");
			command.add(target.toString());
			run(target.getParent(), command.toArray(String[]::new));
		}
		finally
		{
			Files.setPosixFilePermissions(target, original);
		}
	}

	// ---------------------------------------------------------------- verify

	private static void verify(Config cfg) throws Exception
	{
		Path root = cfg.distRoot();
		if (!Files.isDirectory(root))
			throw new IllegalStateException(root + " missing — run the assemble phase");

		if (cfg.host().universal())
		{
			int checked = 0;
			List<String> problems = new ArrayList<>();
			try (Stream<Path> paths = Files.walk(root))
			{
				for (Path p : (Iterable<Path>) paths::iterator)
				{
					if (Files.isSymbolicLink(p) || !Files.isRegularFile(p) || !isMachO(p))
						continue;
					String rel = root.relativize(p).toString();
					Set<String> expected = IDENTICAL_THIN_X86.contains(rel) ? Set.of("x86_64") : Set.of("arm64", "x86_64");
					Set<String> actual = lipoArchs(p);
					if (!actual.equals(expected))
						problems.add(rel + ": " + actual + ", expected " + expected);
					checked++;
				}
			}
			if (!problems.isEmpty())
				throw new IllegalStateException("architecture check failed:\n  " + String.join("\n  ", problems));
			log("architectures ok: " + checked + " Mach-O files");

			run(root, "codesign", "--verify", "--deep", "--strict", root.toString());
			log("codesign --verify --deep --strict ok");
		}

		if (!cfg.host().universal())
		{
			// Host-only runtime, JetBrains' own signature and layout untouched
			if (cfg.host().mac())
			{
				run(root, "codesign", "--verify", "--deep", "--strict", root.toString());
				log("codesign --verify --deep --strict ok");
			}
			Path java = root.resolve(cfg.host().mac() ? "Contents/Home/bin/java"
					: cfg.host().windows() ? "bin/java.exe"
					: "bin/java");
			checkJavaVersion(cfg, "native", List.of(java.toString(), "-XshowSettings:properties", "-version"),
					cfg.host().mac() ? HOME : null, true);
			return;
		}

		// Each view must be its own java.home (not collapsed into the other through a symlink).
		// The CDS archive only matches the view of the CPU we're running on, so a mismatch
		// warning from the other view's native run is expected and not checked there.
		boolean armHost = System.getProperty("os.arch").equals("aarch64");
		checkJavaVersion(cfg, "aarch64 view", viewCommand(cfg, "Home", false), "Contents/Home", armHost);
		checkJavaVersion(cfg, "x64 view (native slice)", viewCommand(cfg, "Home-x64", false), "Contents/Home-x64", !armHost);

		if (rosettaAvailable())
			checkJavaVersion(cfg, "x64 view (Rosetta)", viewCommand(cfg, "Home-x64", true), "Contents/Home-x64", true);
		else
			log("WARNING: x86_64 slice NOT runtime-verified (Rosetta not installed) — "
					+ "the Intel half of this runtime has only been checked structurally and via its java.home view");
	}

	private static List<String> viewCommand(Config cfg, String view, boolean rosetta)
	{
		List<String> command = new ArrayList<>();
		if (rosetta)
			command.addAll(List.of("arch", "-x86_64"));
		command.addAll(List.of(cfg.distRoot().resolve("Contents").resolve(view).resolve("bin/java").toString(),
				"-XshowSettings:properties", "-version"));
		return command;
	}

	private static boolean rosettaAvailable() throws Exception
	{
		Process process = new ProcessBuilder("arch", "-x86_64", "/usr/bin/true")
				.redirectErrorStream(true).start();
		process.getInputStream().readAllBytes();
		return process.waitFor() == 0;
	}

	/**
	 * Runs {@code java -XshowSettings:properties -version}. {@code homeSuffix}, when given, must be
	 * the end of the reported {@code java.home} — proof the view did not collapse into another one.
	 */
	private static void checkJavaVersion(Config cfg, String label, List<String> command, String homeSuffix, boolean cdsMustBeClean)
			throws Exception
	{
		List<String> output = runProcess(new ProcessBuilder(command));
		String text = String.join("\n", output);
		String buildNumber = cfg.build().substring(1); // b635.117 -> 635.117
		if (!text.contains("JBR-" + cfg.version()) || !text.contains(buildNumber) || !text.contains("jcef"))
			throw new IllegalStateException(label + " java -version is not JBR " + cfg.version() + " " + cfg.build()
					+ " jcef:\n" + text);
		if (homeSuffix != null)
		{
			String home = output.stream().map(String::trim).filter(l -> l.startsWith("java.home = ")).findFirst().orElse("");
			if (!home.endsWith("/" + homeSuffix))
				throw new IllegalStateException(label + " java.home is '" + home + "', expected it to end with /" + homeSuffix
						+ " — the view collapsed into another java.home");
		}
		String lower = text.toLowerCase();
		if (cdsMustBeClean && (lower.contains("[warning][cds") || lower.contains("shared archive")))
			throw new IllegalStateException(label + " java -version printed CDS warnings:\n" + text);
		log(label + " java -version ok: " + output.stream().filter(l -> l.contains("JBR-")).findFirst().orElse("").trim());
	}

	// ---------------------------------------------------------------- package

	private static void pack(Config cfg, String artifactBase, String expectedClassifier) throws Exception
	{
		if (!cfg.host().classifier().equals(expectedClassifier))
			throw new IllegalStateException("pom classifier profile '" + expectedClassifier
					+ "' disagrees with BuildJvm's '" + cfg.host().classifier() + "' — fix the pom's classifier profiles");

		Path archive = cfg.jvmDir().resolve(artifactBase + "-jbr.tar.gz");
		Files.deleteIfExists(archive);
		// COPYFILE_DISABLE keeps macOS tar from adding ._ AppleDouble entries
		ProcessBuilder pb = new ProcessBuilder("tar", "-czf", archive.toString(), "-C",
				cfg.distRoot().getParent().toString(), "jbr");
		pb.environment().put("COPYFILE_DISABLE", "1");
		runProcess(pb);
		log("packaged " + archive + " (" + Files.size(archive) / (1024 * 1024) + " MB, classifier jbr-" + expectedClassifier + ")");
	}

	// ---------------------------------------------------------------- sdk (developer toolchain)

	private static final String TOOLCHAIN_VENDOR = "jetbrains";

	private static final String TOOLCHAIN_VERSION = "25";

	private static final String XML_DECLARATION = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n";

	/**
	 * Installs the host's JBR SDK ({@code jbrsdk_jcef}, the same pinned version as the runtime) as
	 * {@code <installDir>/<tarball name>} and reports the jetbrains/25 entry rbxslicer-ui's
	 * maven-toolchains-plugin execution resolves from {@code toolchainsFile}; with
	 * {@code writeToolchain} it also creates or updates that entry. Download and sha512 check are
	 * the build's own ({@link #download}). An existing install is re-verified, never overwritten.
	 */
	private static void sdk(Config cfg, Path installDir, Path toolchainsFile, boolean writeToolchain) throws Exception
	{
		download(cfg);

		String platform = cfg.host().platforms().getFirst();
		String name = cfg.tarballName(platform).replace(".tar.gz", "");
		Path install = installDir.toAbsolutePath().normalize().resolve(name);

		if (Files.exists(install, LinkOption.NOFOLLOW_LINKS))
			log("already installed " + install);
		else
			extractSdk(cfg, platform, install);

		Path home = cfg.host().mac() ? install.resolve(HOME) : install;
		try
		{
			verifySdk(cfg, home);
		}
		catch (Exception e)
		{
			throw new IllegalStateException(install + " is not a working " + name + " - delete it and re-run.\n"
					+ e.getMessage(), e);
		}
		log("JBR SDK ready: " + home);

		System.out.println();
		System.out.println("Toolchain entry (in " + toolchainsFile + "):");
		System.out.println();
		System.out.print(toolchainXml(home, ""));
		System.out.println();

		updateToolchains(toolchainsFile.toAbsolutePath().normalize(), home, writeToolchain);
		log("rebuild rbxslicer-ui after a toolchain change (cd ../rbxslicer-ui && mvn clean install): "
				+ "mvn exec:exec runs the JDK its last build recorded");
	}

	/** Extracts into a sibling staging directory, then moves the SDK into place, so a failure leaves no partial install. */
	private static void extractSdk(Config cfg, String platform, Path install) throws Exception
	{
		Path tarball = verifiedTarball(cfg, platform);
		Path staging = install.resolveSibling(install.getFileName() + ".tmp");
		deleteRecursive(staging);
		Files.createDirectories(staging);
		try
		{
			log("extracting " + tarball.getFileName() + " to " + install);
			run(staging, "tar", "-xzf", tarball.toString(), "-C", staging.toString());
			Files.move(findRuntimeRoot(staging, cfg.host()), install, StandardCopyOption.ATOMIC_MOVE);
		}
		finally
		{
			deleteRecursive(staging);
		}
	}

	/** The SDK must carry JCEF and a compiler (rbxslicer-ui compiles against {@code requires jcef;}) and be the pinned JBR. */
	private static void verifySdk(Config cfg, Path home) throws Exception
	{
		Path java = home.resolve("bin").resolve(cfg.host().windows() ? "java.exe" : "java");
		if (!Files.isRegularFile(java))
			throw new IllegalStateException(java + " missing");

		List<String> modules = runProcess(new ProcessBuilder(java.toString(), "--list-modules"));
		for (String module : List.of("jcef", "jdk.compiler"))
		{
			// "jcef" is an unversioned module: listed bare, without "@<version>"
			if (modules.stream().map(String::strip).noneMatch(line -> line.equals(module) || line.startsWith(module + "@")))
				throw new IllegalStateException(java + " --list-modules has no " + module);
		}
		log("modules ok: jcef, jdk.compiler");
		checkJavaVersion(cfg, "sdk", List.of(java.toString(), "-XshowSettings:properties", "-version"), null, true);
	}

	private static String toolchainXml(Path home, String indent)
	{
		String jdkHome = home.toString().replace("&", "&amp;").replace("<", "&lt;");
		return indent + "<toolchain>\n"
				+ indent + "\t<type>jdk</type>\n"
				+ indent + "\t<provides>\n"
				+ indent + "\t\t<version>" + TOOLCHAIN_VERSION + "</version>\n"
				+ indent + "\t\t<vendor>" + TOOLCHAIN_VENDOR + "</vendor>\n"
				+ indent + "\t</provides>\n"
				+ indent + "\t<configuration>\n"
				+ indent + "\t\t<jdkHome>" + jdkHome + "</jdkHome>\n"
				+ indent + "\t</configuration>\n"
				+ indent + "</toolchain>\n";
	}

	/**
	 * Reports whether {@code file}'s first jdk toolchain providing jetbrains/25 (the one Maven picks)
	 * points at {@code home}; with {@code write}, makes it so — creating the file, updating that
	 * entry's {@code jdkHome}, or appending an entry, after copying the old file to {@code .bak}.
	 * Every other entry, comment and whitespace is kept. A file that doesn't parse fails the run
	 * and is never touched.
	 */
	private static void updateToolchains(Path file, Path home, boolean write) throws Exception
	{
		String hint = "re-run with -Djbrsdk.writeToolchain=true to ";
		if (!Files.exists(file))
		{
			if (!write)
			{
				log(file + " does not exist - " + hint + "create it with this entry");
				return;
			}
			Files.createDirectories(file.getParent());
			writeAtomically(file, XML_DECLARATION + "<toolchains>\n" + toolchainXml(home, "\t") + "</toolchains>\n");
			log("created " + file + " with the " + TOOLCHAIN_VENDOR + "/" + TOOLCHAIN_VERSION + " toolchain");
			return;
		}

		file = file.toRealPath(); // write through a symlinked dotfile, not over the link
		Document doc = parseXml(Files.readString(file), file.toString());
		Element root = doc.getDocumentElement();
		if (!localName(root).equals("toolchains"))
			throw new IllegalStateException(file + ": root element is <" + root.getNodeName() + ">, not <toolchains> - left unchanged");

		List<Element> matches = jetbrainsToolchains(root);
		if (matches.size() > 1)
			log("WARNING: " + file + " has " + matches.size() + " " + TOOLCHAIN_VENDOR + "/" + TOOLCHAIN_VERSION
					+ " jdk entries; Maven uses the first, so only that one is checked/updated");

		if (matches.isEmpty())
		{
			if (!write)
			{
				log(file + " has no " + TOOLCHAIN_VENDOR + "/" + TOOLCHAIN_VERSION + " entry - " + hint + "add this one");
				return;
			}
			Element entry = (Element) doc.importNode(
					parseXml(toolchainXml(home, "\t").strip(), "toolchain entry").getDocumentElement(), true);
			Node last = root.getLastChild();
			if (last != null && last.getNodeType() == Node.TEXT_NODE && last.getTextContent().isBlank())
			{
				root.insertBefore(doc.createTextNode("\n\t"), last);
				root.insertBefore(entry, last);
			}
			else
			{
				root.appendChild(doc.createTextNode("\n\t"));
				root.appendChild(entry);
				root.appendChild(doc.createTextNode("\n"));
			}
			saveToolchains(file, doc);
			log("added a " + TOOLCHAIN_VENDOR + "/" + TOOLCHAIN_VERSION + " entry to " + file);
			return;
		}

		Element toolchain = matches.getFirst();
		Element configuration = child(toolchain, "configuration");
		Element jdkHome = configuration == null ? null : child(configuration, "jdkHome");
		String current = jdkHome == null ? null : jdkHome.getTextContent().strip();
		if (home.toString().equals(current))
		{
			log(file + " already uses this SDK - nothing to change");
			return;
		}
		if (!write)
		{
			log(file + "'s " + TOOLCHAIN_VENDOR + "/" + TOOLCHAIN_VERSION + " entry points at " + current
					+ " - " + hint + "point it at this SDK");
			return;
		}

		if (configuration == null)
			configuration = (Element) toolchain.appendChild(doc.createElement("configuration"));
		if (jdkHome == null)
			jdkHome = (Element) configuration.appendChild(doc.createElement("jdkHome"));
		jdkHome.setTextContent(home.toString());
		saveToolchains(file, doc);
		log("updated " + file + ": jdkHome " + current + " -> " + home);
	}

	private static List<Element> jetbrainsToolchains(Element root)
	{
		List<Element> matches = new ArrayList<>();
		for (Element toolchain : children(root, "toolchain"))
		{
			Element type = child(toolchain, "type");
			Element provides = child(toolchain, "provides");
			if (type == null || provides == null || !type.getTextContent().strip().equals("jdk"))
				continue;
			Element vendor = child(provides, "vendor");
			Element version = child(provides, "version");
			if (vendor != null && version != null
					&& vendor.getTextContent().strip().equals(TOOLCHAIN_VENDOR)
					&& version.getTextContent().strip().equals(TOOLCHAIN_VERSION))
				matches.add(toolchain);
		}
		return matches;
	}

	private static Document parseXml(String xml, String source) throws Exception
	{
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		DocumentBuilder builder = factory.newDocumentBuilder();
		builder.setErrorHandler(new DefaultHandler()); // throw on fatal errors without printing [Fatal Error] to stderr
		try
		{
			return builder.parse(new InputSource(new StringReader(xml)));
		}
		catch (SAXException e)
		{
			throw new IllegalStateException(source + " is not valid XML - left unchanged: " + e.getMessage(), e);
		}
	}

	private static void saveToolchains(Path file, Document doc) throws Exception
	{
		Transformer transformer = TransformerFactory.newInstance().newTransformer();
		// Declaration written by hand: the transformer's own has no line break before the root element
		transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
		transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
		StringWriter out = new StringWriter();
		transformer.transform(new DOMSource(doc), new StreamResult(out));
		String xml = XML_DECLARATION + out + (out.toString().endsWith("\n") ? "" : "\n");

		Path backup = file.resolveSibling(file.getFileName() + ".bak");
		Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING);
		log("previous " + file.getFileName() + " saved as " + backup);
		writeAtomically(file, xml);
	}

	private static void writeAtomically(Path file, String content) throws IOException
	{
		Path temp = file.resolveSibling(file.getFileName() + ".tmp");
		Files.writeString(temp, content);
		Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	private static List<Element> children(Element parent, String name)
	{
		List<Element> result = new ArrayList<>();
		NodeList nodes = parent.getChildNodes();
		for (int i = 0; i < nodes.getLength(); i++)
		{
			if (nodes.item(i) instanceof Element element && localName(element).equals(name))
				result.add(element);
		}
		return result;
	}

	private static Element child(Element parent, String name)
	{
		List<Element> found = children(parent, name);
		return found.isEmpty() ? null : found.getFirst();
	}

	/** Parsed namespace-unaware, so a prefixed name ({@code tc:toolchain}) keeps its prefix in the node name. */
	private static String localName(Element element)
	{
		String name = element.getNodeName();
		return name.substring(name.indexOf(':') + 1);
	}

	// ---------------------------------------------------------------- helpers

	private static List<String> run(Path cwd, String... command) throws Exception
	{
		return runProcess(new ProcessBuilder(command).directory(cwd.toFile()));
	}

	private static List<String> runProcess(ProcessBuilder pb) throws Exception
	{
		pb.redirectErrorStream(true);
		Process process = pb.start();
		List<String> lines = new ArrayList<>(new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).lines().toList());
		if (process.waitFor() != 0)
			throw new IOException("command failed (" + process.exitValue() + "): " + String.join(" ", pb.command())
					+ "\n" + String.join("\n", lines));
		return lines;
	}

	private static void copyFile(Path from, Path to) throws IOException
	{
		Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
	}

	/** Copies a tree preserving symlinks and POSIX modes. */
	private static void copyTree(Path src, Path dest) throws IOException
	{
		Files.walkFileTree(src, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException
			{
				Files.createDirectories(dest.resolve(src.relativize(dir).toString()));
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException
			{
				Path to = dest.resolve(src.relativize(file).toString());
				Files.copy(file, to, LinkOption.NOFOLLOW_LINKS, StandardCopyOption.COPY_ATTRIBUTES);
				return FileVisitResult.CONTINUE;
			}
		});
	}

	private static void deleteRecursive(Path root) throws IOException
	{
		if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS))
			return;
		Files.walkFileTree(root, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException
			{
				// extracted trees can contain read-only directories
				dir.toFile().setWritable(true);
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException
			{
				Files.delete(file);
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException
			{
				Files.delete(dir);
				return FileVisitResult.CONTINUE;
			}
		});
	}

	private static void log(String message)
	{
		System.out.println("[rbxslicer-jvm] " + message);
	}
}
