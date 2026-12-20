import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Build-time orchestrator for rbxslicer-curaengine. Not shipped — launched directly via
 * Java's single-file source launcher (JEP 330) from exec-maven-plugin, one execution per
 * lifecycle phase, so the same implementation drives macOS/Linux/Windows builds.
 *
 * Usage: java BuildCuraEngine.java <phase> <basedir> <targetdir> <ref> <repo> <classifier> <skipBuild> <universal>
 *   phase: clone | build | relocate | verify
 *   universal: opt-in macOS arm64+x86_64 build (classifier must then be {@code osx-universal}); off by
 *              default, in which case every OS builds host-arch only exactly as before
 */
public class BuildCuraEngine
{
	private static final Set<String> MAC_SYSTEM_PREFIXES = Set.of("/usr/lib/", "/System/");

	private static final String MAC_UNIVERSAL_CLASSIFIER = "osx-universal";

	// Conan arch setting -> the name lipo/otool/arch use for the same slice.
	private static final Map<String, String> MAC_UNIVERSAL_ARCHS = Map.of("armv8", "arm64", "x86_64", "x86_64");

	// Minimum macOS for a CuraEngine 5 build, pinned for every macOS build (thin and universal). Without
	// it Conan targets the host SDK (macOS 26), which almost no Mac in the wild could run. Higher than
	// the bundled JBR's 11.0, so CuraEngine sets the floor for the app.
	private static final String MAC_MIN_OS = "13.0";

	// range-v3 0.12.0's meta.hpp forward-declares std::pair/hash/... on Apple clang; against the libc++
	// shipped with the Xcode 27 SDK (clang 21) that is "redefinition of 'pair' as different kind of
	// symbol". The header's own opt-out. A compiler flag, not a package_id input: no extra rebuilds.
	private static final String MAC_CXX_FLAGS = "tools.build:cxxflags=[\"-DMETA_NO_STD_FORWARD_DECLARATIONS\"]";

	private static final Set<String> LINUX_SYSTEM_LIBS = Set.of(
			"libc.so.6", "libm.so.6", "libpthread.so.0", "libdl.so.2", "librt.so.1",
			"libstdc++.so.6", "libgcc_s.so.1", "ld-linux-x86-64.so.2", "ld-linux-aarch64.so.1");

	public static void main(String[] args) throws Exception
	{
		if (args.length != 8)
		{
			throw new IllegalArgumentException(
					"usage: BuildCuraEngine <clone|build|relocate|verify> <basedir> <targetdir> <ref> <repo> <classifier> <skipBuild> <universal>");
		}

		String phase = args[0];
		Path basedir = Path.of(args[1]);
		Path targetDir = Path.of(args[2]);
		String ref = args[3];
		String repo = args[4];
		String classifier = args[5];
		boolean skipBuild = Boolean.parseBoolean(args[6]);
		boolean universalRequested = Boolean.parseBoolean(args[7]);

		boolean mac = classifier.startsWith("osx");
		if (universalRequested && !mac)
		{
			log("curaengine.universal ignored — only supported on macOS (classifier " + classifier + ")");
		}
		boolean universal = universalRequested && mac;
		// The classifier names the dist dir and natives jar, so it has to agree with what is built.
		if (universal != classifier.equals(MAC_UNIVERSAL_CLASSIFIER))
		{
			throw new IllegalStateException("classifier '" + classifier + "' does not match curaengine.universal=" + universalRequested
					+ " — universal builds use classifier '" + MAC_UNIVERSAL_CLASSIFIER + "' and nothing else does");
		}

		Path srcDir = targetDir.resolve("curaengine-src");
		Path deployDir = targetDir.resolve("deploy");
		// "curaengine/<classifier>/" namespacing (not just "<classifier>/") so the natives jar's
		// classpath resources can't collide with another module's own "<classifier>/" resources.
		Path distDir = targetDir.resolve("dist").resolve("curaengine").resolve(classifier);

		switch (phase)
		{
			case "clone" ->
			{
				if (skipBuild)
				{
					log("skipBuild=true — skipping clone");
					return;
				}
				clone(srcDir, ref, repo);
			}
			case "build" ->
			{
				if (skipBuild)
				{
					log("skipBuild=true — skipping conan build");
					return;
				}
				if (universal)
				{
					for (String conanArch : MAC_UNIVERSAL_ARCHS.keySet())
					{
						build(srcDir, universalDeployDir(targetDir, conanArch), ref,
								List.of("-s:h", "arch=" + conanArch, "-s:h", "os.version=" + MAC_MIN_OS, "-c", MAC_CXX_FLAGS));
					}
				}
				else
				{
					build(srcDir, deployDir, ref, mac ? List.of("-s:h", "os.version=" + MAC_MIN_OS, "-c", MAC_CXX_FLAGS) : List.of());
				}
			}
			case "relocate" ->
			{
				if (skipBuild)
				{
					log("skipBuild=true — skipping relocation, reusing " + distDir);
					return;
				}
				if (universal)
				{
					relocateUniversal(targetDir, distDir, classifier, ref, srcDir);
				}
				else
				{
					relocate(deployDir, distDir, classifier, ref, srcDir);
				}
			}
			case "verify" -> verify(distDir, classifier);
			default -> throw new IllegalArgumentException("unknown phase: " + phase);
		}
	}

	// ------------------------------------------------------------------ clone

	private static void clone(Path srcDir, String ref, String repo) throws Exception
	{
		Path marker = srcDir.resolve(".curaengine-ref");

		if (Files.isDirectory(srcDir) && Files.exists(marker))
		{
			String cachedRef = Files.readString(marker, StandardCharsets.UTF_8).strip();
			if (cachedRef.equals(ref))
			{
				log("reusing existing clone at " + srcDir + " (ref " + ref + " unchanged)");
				return;
			}
			log("cached clone is at ref '" + cachedRef + "', want '" + ref + "' — refetching");
		}

		deleteRecursive(srcDir);
		Files.createDirectories(srcDir.getParent());

		log("cloning " + repo + " @ " + ref + " into " + srcDir);
		run(srcDir.getParent(), "git", "clone", "--depth", "1", "--branch", ref, repo, srcDir.toString());

		Files.writeString(marker, ref, StandardCharsets.UTF_8);
	}

	// ------------------------------------------------------------------ build

	/**
	 * @param hostSettings extra {@code conan} arguments appended after the profile — empty for the
	 *        default host-arch build, so that command line is unchanged; the universal build passes
	 *        {@code -s:h arch=... -s:h os.version=...} here, once per slice (macOS also adds the
	 *        {@link #MAC_CXX_FLAGS} conf)
	 */
	private static void build(Path srcDir, Path deployDir, String ref, List<String> hostSettings) throws Exception
	{
		if (!Files.isDirectory(srcDir))
		{
			throw new IllegalStateException("no source at " + srcDir + " — did the clone phase run?");
		}

		ensureConanConfig();

		// enable_plugins pulls curaengine_grpc_definitions -> grpc/1.54.3, which fails to
		// compile against modern Clang (see pom.xml module comment). arcus alone (protobuf,
		// no grpc) builds fine, and Robox only drives the `slice` CLI anyway.
		// with_cura_resources pulls in cura_resources/<version> (pinned by this clone's own
		// conandata.yml) purely as a Conan dependency — CuraEngine's own package()/deploy()
		// never copies it anywhere, so relocate() below fishes fdmprinter.def.json/
		// fdmextruder.def.json out of the full_deploy tree itself.
		log("conan create " + srcDir + " (version=" + ref + ")");
		run(srcDir, conanCommand(hostSettings, "create", ".",
				"--version=" + ref,
				"--build=missing",
				"-pr:a", "cura.jinja",
				"-c", "tools.build:skip_test=True",
				"-o", "&:enable_arcus=True",
				"-o", "&:enable_plugins=False",
				"-o", "&:with_cura_resources=True"));

		deleteRecursive(deployDir);
		Files.createDirectories(deployDir);

		log("conan install --deployer=full_deploy into " + deployDir);
		run(srcDir, conanCommand(hostSettings, "install",
				"--requires=curaengine/" + ref,
				"--deployer=full_deploy",
				"--deployer-folder=" + deployDir,
				"--build=missing",
				"-pr:a", "cura.jinja",
				"-c", "tools.build:skip_test=True",
				"-o", "curaengine/*:enable_arcus=True",
				"-o", "curaengine/*:enable_plugins=False",
				"-o", "curaengine/*:with_cura_resources=True"));
	}

	/** {@code conan <args...> <hostSettings...>}; {@code -s:h} must follow {@code -pr:a} to override it. */
	private static String[] conanCommand(List<String> hostSettings, String... args)
	{
		List<String> command = new ArrayList<>();
		command.add("conan");
		command.addAll(List.of(args));
		command.addAll(hostSettings);
		return command.toArray(String[]::new);
	}

	private static Path universalDeployDir(Path targetDir, String conanArch)
	{
		return targetDir.resolve("deploy-" + conanArch);
	}

	private static void ensureConanConfig() throws Exception
	{
		// Honour CONAN_HOME the same way conan itself does. On Windows it must be set to a path
		// without spaces whenever the user profile has one: conancenter's meson recipe writes an
		// unquoted `python %~dp0/meson.py` wrapper, so every meson-built dependency (pkgconf) fails.
		String conanHome = System.getenv("CONAN_HOME");
		Path home = conanHome != null && !conanHome.isBlank()
				? Path.of(conanHome)
				: Path.of(System.getProperty("user.home"), ".conan2");
		Path profile = home.resolve("profiles").resolve("cura.jinja");
		if (Files.exists(profile))
		{
			log("conan cura.jinja profile already installed, skipping conan config install");
		}
		else
		{
			log("installing Ultimaker conan config");
			run(null, "conan", "config", "install", "https://github.com/Ultimaker/conan-config.git");
		}
		run(null, "conan", "profile", "detect", "--exist-ok");
	}

	// ------------------------------------------------------------------ relocate

	private static void relocate(Path deployDir, Path distDir, String classifier, String ref, Path srcDir) throws Exception
	{
		if (!Files.isDirectory(deployDir))
		{
			throw new IllegalStateException("no deploy tree at " + deployDir + " — did the build phase run?");
		}

		boolean windows = classifier.startsWith("windows");
		boolean mac = classifier.startsWith("osx");
		String exeName = windows ? "CuraEngine.exe" : "CuraEngine";

		Path builtExe = findFile(deployDir, exeName)
				.orElseThrow(() -> new IllegalStateException("could not find " + exeName + " under " + deployDir));

		deleteRecursive(distDir);
		Files.createDirectories(distDir);
		Path distExe = distDir.resolve(exeName);
		Files.copy(builtExe, distExe, StandardCopyOption.REPLACE_EXISTING);
		makeExecutable(distExe);

		if (mac)
		{
			relocateMac(builtExe, distExe, distDir.resolve("lib"));
		}
		else if (!windows)
		{
			relocateLinux(builtExe, distExe, distDir.resolve("lib"));
		}
		else
		{
			relocateWindows(deployDir, distDir);
			bundleVcRuntime(distDir, classifier);
		}

		String curaResourcesVersion = copyDefinitions(deployDir, distDir);
		writeManifest(distDir, classifier, ref, srcDir, curaResourcesVersion);
		copyLicense(deployDir, distDir);

		log("relocated dist ready at " + distDir);
	}

	/**
	 * Copies the FDM base machine/extruder definitions (CuraEngine's own settings schema, needed
	 * for its {@code -j}/{@code -d} flags) out of the {@code cura_resources} package landed by
	 * {@code with_cura_resources=True}. Both files are confirmed self-contained roots (no
	 * {@code "inherits"} key), so no wider {@code res/definitions/} closure is needed.
	 *
	 * @return the {@code cura_resources} version actually resolved by Conan, read back from its
	 *         deploy path rather than re-parsed from conandata.yml — ground truth, and it tracks
	 *         a bumped module version automatically
	 */
	private static String copyDefinitions(Path deployDir, Path distDir) throws Exception
	{
		Path definitionsDir = distDir.resolve("definitions");
		Files.createDirectories(definitionsDir);

		Path fdmPrinter = findFile(deployDir, "fdmprinter.def.json")
				.orElseThrow(() -> new IllegalStateException(
						"could not find fdmprinter.def.json under " + deployDir + " — was with_cura_resources=True passed to conan?"));
		Path fdmExtruder = findFile(deployDir, "fdmextruder.def.json")
				.orElseThrow(() -> new IllegalStateException("could not find fdmextruder.def.json under " + deployDir));

		Files.copy(fdmPrinter, definitionsDir.resolve("fdmprinter.def.json"), StandardCopyOption.REPLACE_EXISTING);
		Files.copy(fdmExtruder, definitionsDir.resolve("fdmextruder.def.json"), StandardCopyOption.REPLACE_EXISTING);
		log("bundled fdmprinter.def.json + fdmextruder.def.json into " + definitionsDir);

		// .../cura_resources/<version>/res/definitions/fdmprinter.def.json
		return fdmPrinter.getParent().getParent().getParent().getFileName().toString();
	}

	// -- macOS universal: relocate each arch's deploy tree on its own, then lipo-merge

	private static void relocateUniversal(Path targetDir, Path distDir, String classifier, String ref, Path srcDir) throws Exception
	{
		Path thinRoot = targetDir.resolve("dist-thin");
		deleteRecursive(thinRoot);

		// Two thin, fully relocated dists (exe + dylibs + definitions + LICENSE). otool/install_name_tool
		// don't care about the slice's arch, so relocateMac is reused as-is. No manifest yet: it carries
		// a build date, so the thin copies would never match each other.
		Map<String, Path> thinDirs = new java.util.TreeMap<>();
		Map<String, String> resourcesVersions = new java.util.TreeMap<>();
		for (String conanArch : MAC_UNIVERSAL_ARCHS.keySet())
		{
			Path deployDir = universalDeployDir(targetDir, conanArch);
			if (!Files.isDirectory(deployDir))
			{
				throw new IllegalStateException("no deploy tree at " + deployDir + " — did the build phase run?");
			}

			Path thinDir = thinRoot.resolve(conanArch);
			Files.createDirectories(thinDir);
			Path builtExe = findFile(deployDir, "CuraEngine")
					.orElseThrow(() -> new IllegalStateException("could not find CuraEngine under " + deployDir));
			Path thinExe = thinDir.resolve("CuraEngine");
			Files.copy(builtExe, thinExe, StandardCopyOption.REPLACE_EXISTING);
			makeExecutable(thinExe);

			relocateMac(builtExe, thinExe, thinDir.resolve("lib"));
			resourcesVersions.put(conanArch, copyDefinitions(deployDir, thinDir));
			copyLicense(deployDir, thinDir);
			thinDirs.put(conanArch, thinDir);
		}

		if (new HashSet<>(resourcesVersions.values()).size() != 1)
		{
			throw new IllegalStateException("the two slices resolved different cura_resources versions: " + resourcesVersions);
		}

		mergeUniversal(thinDirs.get("armv8"), thinDirs.get("x86_64"), distDir);
		writeManifest(distDir, classifier, ref, srcDir, resourcesVersions.get("armv8"));

		log("relocated universal dist ready at " + distDir);
	}

	/**
	 * Merges the arm64 and x86_64 thin dists into {@code outDir}. Same strictness as rbxslicer-jvm's
	 * {@code BuildJvm.merge}: any difference not covered below fails the build, listing every offender,
	 * rather than shipping a half-universal dist.
	 * <ul>
	 * <li>Mach-O at the same relative path in both: must be single-arch (arm64 / x86_64 respectively —
	 * guards against a cross-build that silently produced the host arch), then {@code lipo -create}d.</li>
	 * <li>anything else (definitions, LICENSE): must be byte-identical.</li>
	 * <li>present on one side only: fail.</li>
	 * </ul>
	 * Every merged Mach-O is re-signed ad hoc afterwards, since lipo output carries no valid signature.
	 */
	private static void mergeUniversal(Path armDir, Path x64Dir, Path outDir) throws Exception
	{
		Set<String> armFiles = relativeFiles(armDir);
		Set<String> x64Files = relativeFiles(x64Dir);
		List<String> problems = new ArrayList<>();

		for (String f : armFiles)
		{
			if (!x64Files.contains(f))
			{
				problems.add("only in arm64 build: " + f);
			}
		}
		for (String f : x64Files)
		{
			if (!armFiles.contains(f))
			{
				problems.add("only in x86_64 build: " + f);
			}
		}

		deleteRecursive(outDir);
		Files.createDirectories(outDir);

		List<Path> merged = new ArrayList<>();
		for (String rel : new java.util.TreeSet<>(armFiles))
		{
			if (!x64Files.contains(rel))
			{
				continue;
			}

			Path arm = armDir.resolve(rel);
			Path x64 = x64Dir.resolve(rel);
			Path out = outDir.resolve(rel);
			Files.createDirectories(out.getParent());

			boolean armMachO = isMachO(arm);
			if (armMachO != isMachO(x64))
			{
				problems.add("Mach-O in one build but not the other: " + rel);
			}
			else if (armMachO)
			{
				String armArchs = lipoArchs(arm);
				String x64Archs = lipoArchs(x64);
				if (!armArchs.equals("arm64") || !x64Archs.equals("x86_64"))
				{
					problems.add("unexpected slice arch for " + rel + " (arm64 build: '" + armArchs + "', x86_64 build: '" + x64Archs + "')");
					continue;
				}
				run(null, false, "lipo", "-create", "-output", out.toString(), arm.toString(), x64.toString());
				makeExecutable(out);
				merged.add(out);
			}
			else if (java.util.Arrays.equals(Files.readAllBytes(arm), Files.readAllBytes(x64)))
			{
				Files.copy(arm, out, StandardCopyOption.REPLACE_EXISTING);
			}
			else
			{
				problems.add("non-Mach-O file differs between builds: " + rel);
			}
		}

		if (!problems.isEmpty())
		{
			throw new IllegalStateException("universal merge failed:\n  " + String.join("\n  ", problems));
		}

		for (Path file : merged)
		{
			codesignAdHoc(file);
		}
		log("universal merge: lipo'd " + merged.size() + " Mach-O files into " + outDir);
	}

	private static Set<String> relativeFiles(Path root) throws IOException
	{
		try (Stream<Path> walk = Files.walk(root))
		{
			Set<String> files = new HashSet<>();
			walk.filter(Files::isRegularFile).forEach(p -> files.add(root.relativize(p).toString()));
			return files;
		}
	}

	/** Thin 64-bit Mach-O (either byte order) or a fat header. A Java class's CAFEBABE doesn't occur here. */
	private static boolean isMachO(Path file) throws IOException
	{
		byte[] magic = new byte[4];
		try (java.io.InputStream in = Files.newInputStream(file))
		{
			if (in.readNBytes(magic, 0, 4) < 4)
			{
				return false;
			}
		}
		int m = ((magic[0] & 0xFF) << 24) | ((magic[1] & 0xFF) << 16) | ((magic[2] & 0xFF) << 8) | (magic[3] & 0xFF);
		return m == 0xCFFAEDFE || m == 0xFEEDFACF || m == 0xCAFEBABE;
	}

	/** Space-joined {@code lipo -archs} output, e.g. {@code arm64} or {@code x86_64 arm64}. */
	private static String lipoArchs(Path macho) throws Exception
	{
		return String.join(" ", run(null, false, "lipo", "-archs", macho.toString())).strip();
	}

	// -- macOS: recursive otool -L / rpath closure, then rpath surgery + ad-hoc codesign

	private static void relocateMac(Path originalExe, Path distExe, Path libDir) throws Exception
	{
		Files.createDirectories(libDir);

		// name -> path-on-disk-in-conan-cache, seeded with the executable itself
		Map<String, Path> resolved = new HashMap<>();
		Deque<Path> worklist = new ArrayDeque<>();
		worklist.add(originalExe);

		while (!worklist.isEmpty())
		{
			Path original = worklist.poll();
			List<String> rpaths = macRpaths(original);
			for (String dep : macDependencies(original))
			{
				if (isMacSystemPath(dep))
				{
					continue;
				}
				String name = dep.substring(dep.lastIndexOf('/') + 1);
				if (resolved.containsKey(name))
				{
					continue;
				}

				Path depFile;
				if (dep.startsWith("/") && Files.exists(Path.of(dep)))
				{
					depFile = Path.of(dep);
				}
				else
				{
					depFile = rpaths.stream()
							.map(rp -> Path.of(rp, name))
							.filter(Files::exists)
							.findFirst()
							.orElseThrow(() -> new IllegalStateException(
									"could not resolve " + dep + " (referenced from " + original + ") in rpaths " + rpaths));
				}

				resolved.put(name, depFile);
				worklist.add(depFile);
			}
		}

		for (Map.Entry<String, Path> e : resolved.entrySet())
		{
			Path dest = libDir.resolve(e.getKey());
			Files.copy(e.getValue(), dest, StandardCopyOption.REPLACE_EXISTING);
			makeExecutable(dest);
		}

		// strip conan-cache rpaths, point everything at the co-located lib/ dir, re-sign
		rewriteMacRpaths(distExe, "@executable_path/lib");
		for (Path lib : resolved.keySet().stream().map(libDir::resolve).toList())
		{
			rewriteMacRpaths(lib, "@loader_path");
		}
		codesignAdHoc(distExe);
		for (Path lib : resolved.keySet().stream().map(libDir::resolve).toList())
		{
			codesignAdHoc(lib);
		}

		log("macOS relocation: bundled " + resolved.size() + " dylibs into " + libDir);
	}

	private static List<String> macDependencies(Path binary) throws Exception
	{
		List<String> lines = run(null, false, "otool", "-L", binary.toString());
		List<String> deps = new ArrayList<>();
		// first line is the file path (or, for a dylib, its own install name) — skip it
		for (int i = 1; i < lines.size(); i++)
		{
			String line = lines.get(i).strip();
			int space = line.indexOf(" (compatibility");
			if (space > 0)
			{
				deps.add(line.substring(0, space));
			}
		}
		return deps;
	}

	private static List<String> macRpaths(Path binary) throws Exception
	{
		List<String> lines = run(null, false, "otool", "-l", binary.toString());
		List<String> rpaths = new ArrayList<>();
		for (int i = 0; i < lines.size(); i++)
		{
			if (lines.get(i).strip().equals("cmd LC_RPATH"))
			{
				// path line is two lines further down: "path <dir> (offset N)"
				String pathLine = lines.get(i + 2).strip();
				String path = pathLine.substring("path ".length(), pathLine.indexOf(" (offset"));
				rpaths.add(path);
			}
		}
		return rpaths;
	}

	private static void rewriteMacRpaths(Path binary, String newRpath) throws Exception
	{
		for (String existing : macRpaths(binary))
		{
			runAllowFailure(null, "install_name_tool", "-delete_rpath", existing, binary.toString());
		}
		run(null, "install_name_tool", "-add_rpath", newRpath, binary.toString());
	}

	private static void codesignAdHoc(Path file) throws Exception
	{
		run(null, "codesign", "-s", "-", "--force", file.toString());
	}

	private static boolean isMacSystemPath(String dep)
	{
		return MAC_SYSTEM_PREFIXES.stream().anyMatch(dep::startsWith) || dep.startsWith("/System/Library/Frameworks/");
	}

	// -- Linux: patchelf-based DT_NEEDED / RPATH closure

	private static void relocateLinux(Path originalExe, Path distExe, Path libDir) throws Exception
	{
		Files.createDirectories(libDir);

		Map<String, Path> resolved = new HashMap<>();
		Deque<Path> worklist = new ArrayDeque<>();
		worklist.add(originalExe);

		while (!worklist.isEmpty())
		{
			Path original = worklist.poll();
			List<String> rpaths = patchelfRpath(original);
			for (String name : patchelfNeeded(original))
			{
				if (LINUX_SYSTEM_LIBS.contains(name) || resolved.containsKey(name))
				{
					continue;
				}

				Path depFile = rpaths.stream()
						.map(rp -> Path.of(rp, name))
						.filter(Files::exists)
						.findFirst()
						.orElseThrow(() -> new IllegalStateException(
								"could not resolve " + name + " (referenced from " + original + ") in rpaths " + rpaths));

				resolved.put(name, depFile);
				worklist.add(depFile);
			}
		}

		for (Map.Entry<String, Path> e : resolved.entrySet())
		{
			Path dest = libDir.resolve(e.getKey());
			Files.copy(e.getValue(), dest, StandardCopyOption.REPLACE_EXISTING);
			makeExecutable(dest);
		}

		run(null, "patchelf", "--set-rpath", "$ORIGIN/lib", distExe.toString());
		for (Path lib : resolved.keySet().stream().map(libDir::resolve).toList())
		{
			run(null, "patchelf", "--set-rpath", "$ORIGIN", lib.toString());
		}

		log("Linux relocation: bundled " + resolved.size() + " shared objects into " + libDir);
	}

	private static List<String> patchelfNeeded(Path binary) throws Exception
	{
		return run(null, false, "patchelf", "--print-needed", binary.toString());
	}

	private static List<String> patchelfRpath(Path binary) throws Exception
	{
		List<String> out = run(null, false, "patchelf", "--print-rpath", binary.toString());
		if (out.isEmpty() || out.get(0).isBlank())
		{
			return List.of();
		}
		Path binaryDir = binary.toAbsolutePath().getParent();
		return java.util.Arrays.stream(out.get(0).split(":"))
				.map(rp -> expandOrigin(rp, binaryDir))
				.toList();
	}

	/**
	 * {@code patchelf --print-rpath} returns RPATH/RUNPATH entries verbatim, {@code $ORIGIN} token
	 * included — ELF's own "directory containing this binary" placeholder, expanded by the dynamic
	 * linker at load time, never by patchelf itself. Conan/CMake-built binaries commonly carry
	 * $ORIGIN-relative entries (e.g. {@code "$ORIGIN/../lib"}); left unexpanded, resolving a
	 * dependency against one produces a bogus path literally containing "$ORIGIN" as a directory
	 * name, failing dependency resolution for every such binary.
	 */
	private static String expandOrigin(String rpathEntry, Path binaryDir)
	{
		return rpathEntry.replace("$ORIGIN", binaryDir.toString()).replace("${ORIGIN}", binaryDir.toString());
	}

	// -- Windows: no dependency walker available without extra tooling — bundle every DLL
	//    found anywhere in the deploy tree next to the executable. Over-inclusive but safe:
	//    Windows resolves DLLs from the executable's own directory first.

	private static void relocateWindows(Path deployDir, Path distDir) throws Exception
	{
		// Group every .dll anywhere in the deploy tree by filename. Files.walk's visitation order
		// is unspecified, so picking "whichever is seen first" (the previous approach) is
		// nondeterministic across machines/runs whenever two differently-built same-named DLLs
		// exist anywhere in the tree (two transitive Conan packages, a debug/release leftover).
		// Sorting candidates makes the pick itself deterministic, and comparing content catches a
		// genuine conflict instead of resolving it silently.
		Map<String, List<Path>> byName = new java.util.TreeMap<>();
		try (Stream<Path> walk = Files.walk(deployDir))
		{
			walk.filter(Files::isRegularFile)
					.filter(p -> p.toString().toLowerCase().endsWith(".dll"))
					.forEach(p -> byName.computeIfAbsent(p.getFileName().toString(), k -> new ArrayList<>()).add(p));
		}

		int count = 0;
		for (Map.Entry<String, List<Path>> entry : byName.entrySet())
		{
			List<Path> candidates = entry.getValue();
			candidates.sort(Comparator.comparing(Path::toString));
			Path chosen = candidates.get(0);

			if (candidates.size() > 1 && !haveIdenticalContent(candidates))
			{
				log("WARNING: " + candidates.size() + " differing copies of " + entry.getKey()
						+ " found in the deploy tree — bundling " + chosen + "; candidates: " + candidates);
			}

			Files.copy(chosen, distDir.resolve(entry.getKey()), StandardCopyOption.REPLACE_EXISTING);
			count++;
		}
		log("Windows relocation: bundled " + count + " DLLs alongside the executable");
	}

	private static boolean haveIdenticalContent(List<Path> files) throws IOException
	{
		byte[] first = Files.readAllBytes(files.get(0));
		for (int i = 1; i < files.size(); i++)
		{
			if (!java.util.Arrays.equals(first, Files.readAllBytes(files.get(i))))
			{
				return false;
			}
		}
		return true;
	}

	// ------------------------------------------------------------------ manifest / license

	private static void writeManifest(Path distDir, String classifier, String ref, Path srcDir, String curaResourcesVersion) throws Exception
	{
		String commit = "unknown";
		try
		{
			List<String> out = run(null, "git", "-C", srcDir.toString(), "rev-parse", "HEAD");
			if (!out.isEmpty())
			{
				commit = out.get(0).strip();
			}
		}
		catch (Exception e)
		{
			log("could not resolve git commit for manifest: " + e.getMessage());
		}

		String content = """
				version=%s
				commit=%s
				classifier=%s
				enableArcus=true
				enablePlugins=false
				curaResourcesVersion=%s
				buildDate=%s
				""".formatted(ref, commit, classifier, curaResourcesVersion, Instant.now());

		Files.writeString(distDir.resolve("manifest.properties"), content, StandardCharsets.UTF_8);
	}

	private static void copyLicense(Path deployDir, Path distDir) throws Exception
	{
		// Prefer curaengine's own LICENSE over another package's — see findFile's javadoc.
		findFile(deployDir, "LICENSE", "curaengine").ifPresentOrElse(
				license ->
				{
					if (!license.toString().contains("curaengine"))
					{
						log("WARNING: no LICENSE found under curaengine's own package dir — bundling " + license
								+ " instead; verify this is still CuraEngine's (AGPL) license, not a dependency's");
					}
					try
					{
						Files.copy(license, distDir.resolve("LICENSE"), StandardCopyOption.REPLACE_EXISTING);
					}
					catch (IOException e)
					{
						throw new UncheckedIOException(e);
					}
				},
				() -> log("WARNING: no LICENSE file found under " + deployDir + " — dist will ship without one"));
	}

	// ------------------------------------------------------------------ verify

	private static void verify(Path distDir, String classifier) throws Exception
	{
		if (!Files.isDirectory(distDir))
		{
			throw new IllegalStateException("no dist at " + distDir + " — did the relocate phase run?");
		}

		Path tmp = Files.createTempDirectory("curaengine-verify-");
		try
		{
			copyTree(distDir, tmp);

			boolean windows = classifier.startsWith("windows");
			Path exe = tmp.resolve(windows ? "CuraEngine.exe" : "CuraEngine");
			makeExecutable(exe);

			// CuraEngine has no --version flag; every subcommand (including the trivial "help")
			// prints the "Cura_SteamEngine version ..." banner on startup and exits 0.
			ProcessBuilder pb = new ProcessBuilder(exe.toString(), "help");
			pb.environment().clear();
			pb.environment().put("PATH", System.getenv().getOrDefault("PATH", "/usr/bin:/bin"));
			pb.redirectErrorStream(true);
			Process p = pb.start();
			String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			int exit = p.waitFor();

			if (exit != 0 || !output.contains("Cura_SteamEngine version"))
			{
				throw new IllegalStateException("smoke test failed (exit=" + exit + "): " + output);
			}
			log("smoke test ok: " + output.strip());

			// Load-command paths are what actually matter for portability (LC_RPATH / LC_LOAD_DYLIB
			// on macOS, DT_NEEDED / RPATH on Linux). We deliberately do NOT byte-scan the whole file
			// for ".conan2" — statically-linked deps (protobuf inside libArcus) bake in __FILE__
			// source paths from the conan build tree as diagnostic string literals; those are inert
			// data, not a runtime search path, and will always be present in any Release C++ build
			// that doesn't use -ffile-prefix-map. What must NOT reference .conan2 is where the
			// dynamic linker actually looks.
			if (windows)
			{
				// No rpath/loader-path concept on Windows. The smoke test alone cannot prove portability:
				// the build machine has the VC++ runtime in System32, so a missing one would go unnoticed.
				checkWindowsDependencies(distDir);
			}
			else if (classifier.startsWith("osx"))
			{
				checkNoConanRpaths(distDir, true);
				if (!classifier.equals(MAC_UNIVERSAL_CLASSIFIER))
				{
					checkThinMinOs(distDir);
				}
			}
			else
			{
				checkNoConanRpaths(distDir, false);
			}

			if (classifier.equals(MAC_UNIVERSAL_CLASSIFIER))
			{
				verifyUniversal(distDir, exe);
			}

			checkDefinitionsBundled(distDir);

			log("verify ok:" + distDir + " is relocatable (no .conan2 in load-command paths, binary runs standalone)");
		}
		finally
		{
			// Was previously deleted only on the success path — any failure above (smoke test,
			// checkNoConanRpaths, checkDefinitionsBundled) leaked the copied dist tree into the OS
			// temp dir, accumulating across retries.
			deleteRecursive(tmp);
		}
	}

	/**
	 * Universal-only checks: every Mach-O carries exactly the arm64 and x86_64 slices, both built for
	 * {@link #MAC_MIN_OS}, and each slice actually runs ({@code arch -<a>}; the x86_64 one needs Rosetta
	 * on Apple silicon and is skipped with a loud warning if absent, like rbxslicer-jvm's verify).
	 * The {@code .conan2} load-command check in {@link #checkNoConanRpaths} already covers both slices —
	 * {@code otool} prints every slice of a fat file.
	 *
	 * @param exe the executable in a scratch copy of the dist (with its exec bit set)
	 */
	private static void verifyUniversal(Path distDir, Path exe) throws Exception
	{
		List<Path> machOs;
		try (Stream<Path> walk = Files.walk(distDir))
		{
			machOs = walk.filter(Files::isRegularFile).filter(p ->
			{
				try
				{
					return isMachO(p);
				}
				catch (IOException e)
				{
					throw new UncheckedIOException(e);
				}
			}).toList();
		}

		Set<String> wantArchs = new HashSet<>(MAC_UNIVERSAL_ARCHS.values());
		List<String> problems = new ArrayList<>();
		for (Path macho : machOs)
		{
			if (!new HashSet<>(List.of(lipoArchs(macho).split("\\s+"))).equals(wantArchs))
			{
				problems.add(distDir.relativize(macho) + " has archs '" + lipoArchs(macho) + "', want " + wantArchs);
				continue;
			}
			for (String arch : wantArchs)
			{
				String minos = macMinOs(macho, arch);
				if (!MAC_MIN_OS.equals(minos))
				{
					problems.add(distDir.relativize(macho) + " " + arch + " slice has minos " + minos + ", want " + MAC_MIN_OS);
				}
			}
		}
		if (machOs.isEmpty())
		{
			problems.add("no Mach-O files found under " + distDir);
		}
		if (!problems.isEmpty())
		{
			throw new IllegalStateException("universal verify failed:\n  " + String.join("\n  ", problems));
		}
		log("universal ok: " + machOs.size() + " Mach-O files, all " + wantArchs + " at minos " + MAC_MIN_OS);

		for (String arch : wantArchs)
		{
			if (!canRunAs(arch))
			{
				log("WARNING: cannot run " + arch + " code on this machine (Rosetta missing?) — " + arch
						+ " slice NOT runtime-verified");
				continue;
			}
			String output = String.join("\n", runCleanEnv("/usr/bin/arch", "-" + arch, exe.toString(), "help"));
			if (!output.contains("Cura_SteamEngine version"))
			{
				throw new IllegalStateException(arch + " slice smoke test failed: " + output);
			}
			log(arch + " slice smoke test ok");
		}
	}

	/** Every Mach-O in a thin (single-arch) macOS dist must target {@link #MAC_MIN_OS}. */
	private static void checkThinMinOs(Path distDir) throws Exception
	{
		List<String> problems = new ArrayList<>();
		List<Path> files;
		try (Stream<Path> walk = Files.walk(distDir))
		{
			files = walk.filter(Files::isRegularFile).sorted().toList();
		}
		int checked = 0;
		for (Path file : files)
		{
			if (!isMachO(file))
			{
				continue;
			}
			checked++;
			String minos = macMinOs(file, null);
			if (!MAC_MIN_OS.equals(minos))
			{
				problems.add(distDir.relativize(file) + " has minos " + minos + ", want " + MAC_MIN_OS);
			}
		}
		if (checked == 0)
		{
			problems.add("no Mach-O files found under " + distDir);
		}
		if (!problems.isEmpty())
		{
			throw new IllegalStateException("macOS deployment target check failed:\n  " + String.join("\n  ", problems));
		}
		log("minos ok: " + checked + " Mach-O files at " + MAC_MIN_OS);
	}

	/**
	 * The {@code minos} (or legacy {@code version}) of one slice of a Mach-O, or null if it has neither.
	 *
	 * @param arch the slice to read, or null for a thin file (no {@code -arch} flag)
	 */
	private static String macMinOs(Path binary, String arch) throws Exception
	{
		List<String> lines = arch == null
				? run(null, false, "otool", "-l", binary.toString())
				: run(null, false, "otool", "-arch", arch, "-l", binary.toString());
		for (int i = 0; i < lines.size(); i++)
		{
			String cmd = lines.get(i).strip();
			String key = cmd.equals("cmd LC_BUILD_VERSION") ? "minos " : cmd.equals("cmd LC_VERSION_MIN_MACOSX") ? "version " : null;
			if (key == null)
			{
				continue;
			}
			for (int j = i + 1; j < Math.min(i + 8, lines.size()); j++)
			{
				String line = lines.get(j).strip();
				if (line.startsWith(key))
				{
					return line.substring(key.length());
				}
			}
		}
		return null;
	}

	private static boolean canRunAs(String arch) throws Exception
	{
		try
		{
			Process p = new ProcessBuilder("/usr/bin/arch", "-" + arch, "/usr/bin/true").redirectErrorStream(true).start();
			p.getInputStream().readAllBytes();
			return p.waitFor() == 0;
		}
		catch (IOException e)
		{
			return false;
		}
	}

	/** Runs with a scrubbed environment (PATH only), so a dist that leans on the build machine's env fails. */
	private static List<String> runCleanEnv(String... command) throws Exception
	{
		ProcessBuilder pb = new ProcessBuilder(command);
		pb.environment().clear();
		pb.environment().put("PATH", System.getenv().getOrDefault("PATH", "/usr/bin:/bin"));
		pb.redirectErrorStream(true);
		Process p = pb.start();
		List<String> lines = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).lines().toList();
		int exit = p.waitFor();
		if (exit != 0)
		{
			throw new IllegalStateException("command failed (exit=" + exit + "): " + String.join(" ", command) + "\n" + String.join("\n", lines));
		}
		return lines;
	}

	/**
	 * Structural sanity check only, not a real JSON parse — {@code BuildCuraEngine.java} has no
	 * JSON library on its classpath by design (single-file source, no dependencies).
	 */
	private static void checkDefinitionsBundled(Path distDir) throws IOException
	{
		for (String name : List.of("fdmprinter.def.json", "fdmextruder.def.json"))
		{
			Path file = distDir.resolve("definitions").resolve(name);
			if (!Files.isRegularFile(file))
			{
				throw new IllegalStateException("missing bundled definition file: " + file);
			}

			long size = Files.size(file);
			if (size < 1024)
			{
				throw new IllegalStateException("bundled definition file suspiciously small (" + size + " bytes): " + file);
			}

			assertBalancedJsonObject(file);
		}
		log("definitions ok: fdmprinter.def.json + fdmextruder.def.json bundled and well-formed-looking");
	}

	/**
	 * Confirms the file starts with '{', ends with '}', and every brace outside a string literal is
	 * balanced — enough to catch a truncated download. The previous check (size floor + first-char
	 * only) passed a file truncated mid-object, since the truncated prefix still starts with '{' and
	 * clears the size floor.
	 */
	private static void assertBalancedJsonObject(Path file) throws IOException
	{
		String trimmed = Files.readString(file, StandardCharsets.UTF_8).strip();
		if (trimmed.isEmpty() || trimmed.charAt(0) != '{' || trimmed.charAt(trimmed.length() - 1) != '}')
		{
			throw new IllegalStateException("bundled definition file doesn't look like a JSON object: " + file);
		}

		int depth = 0;
		boolean inString = false;
		boolean escaped = false;
		for (int i = 0; i < trimmed.length(); i++)
		{
			char c = trimmed.charAt(i);
			if (inString)
			{
				if (escaped)
				{
					escaped = false;
				}
				else if (c == '\\')
				{
					escaped = true;
				}
				else if (c == '"')
				{
					inString = false;
				}
				continue;
			}

			switch (c)
			{
				case '"' -> inString = true;
				case '{' -> depth++;
				case '}' -> depth--;
				default ->
				{
				}
			}

			if (depth < 0)
			{
				throw new IllegalStateException("bundled definition file has unbalanced braces: " + file);
			}
		}

		if (depth != 0 || inString)
		{
			throw new IllegalStateException("bundled definition file is truncated or malformed (unbalanced braces): " + file);
		}
	}

	private static void checkNoConanRpaths(Path distDir, boolean mac) throws Exception
	{
		List<Path> binaries;
		try (Stream<Path> walk = Files.walk(distDir))
		{
			binaries = walk.filter(Files::isRegularFile)
					.filter(p -> p.getFileName().toString().equals("CuraEngine")
							|| p.getFileName().toString().contains(".dylib")
							|| p.getFileName().toString().contains(".so"))
					.toList();
		}

		for (Path binary : binaries)
		{
			List<String> rpaths = mac ? macRpaths(binary) : patchelfRpath(binary);
			for (String rpath : rpaths)
			{
				if (rpath.contains(".conan2"))
				{
					throw new IllegalStateException("relocation incomplete — " + binary + " still has a search path into .conan2: " + rpath);
				}
			}
			if (mac)
			{
				for (String dep : macDependencies(binary))
				{
					if (dep.contains(".conan2"))
					{
						throw new IllegalStateException("relocation incomplete — " + binary + " still loads a dependency from .conan2: " + dep);
					}
				}
			}
		}
	}

	// ------------------------------------------------------------------ Windows: VC++ runtime
	//
	// The binaries link the VC++ runtime dynamically (the profile's compiler.runtime=dynamic). Those DLLs
	// belong to the VC++ Redistributable, not to Windows, so they ship beside the binaries, copied from the
	// redistributable of the Visual Studio that built them. Windows loads a DLL from the executable's own
	// directory before System32, so an older runtime installed on the user's machine cannot shadow them.
	// Repeated in BuildCuraEngine and BuildOcct: each orchestrator has to stay a single file.

	/** VC++ runtime DLL names: never part of Windows, so every one a binary imports must be bundled. */
	private static final Pattern VC_RUNTIME_DLL = Pattern.compile("(?i)(msvcp|vcruntime|concrt|vccorlib|vcomp|msvcr)\\d.*\\.dll");

	/**
	 * Copies into {@code distDir} every VC++ runtime DLL its {@code .exe}/{@code .dll} files import,
	 * transitively (the runtime DLLs import one another).
	 *
	 * @return the file names bundled, sorted
	 */
	private static List<String> bundleVcRuntime(Path distDir, String classifier) throws Exception
	{
		Path vs = visualStudio();
		Path crtDir = vcRuntimeDir(vs, classifier);
		Map<String, Path> redistributable = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		try (Stream<Path> files = Files.list(crtDir))
		{
			files.forEach(file -> redistributable.put(file.getFileName().toString(), file));
		}

		Set<String> bundled = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		Deque<Path> pending = new ArrayDeque<>(windowsBinaries(distDir));
		while (!pending.isEmpty())
		{
			for (String dependency : dllDependencies(vs, pending.pop()))
			{
				Path source = redistributable.get(dependency);
				if (source == null || !bundled.add(source.getFileName().toString()))
					continue;
				Path target = distDir.resolve(source.getFileName().toString());
				Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
				pending.add(target);
			}
		}
		log("bundled VC++ runtime from " + crtDir + ": " + bundled);
		return List.copyOf(bundled);
	}

	/**
	 * Fails unless every DLL a binary in {@code distDir} imports is bundled beside it or is part of
	 * Windows. A VC++ runtime DLL counts as missing even when the build machine has one in System32.
	 */
	private static void checkWindowsDependencies(Path distDir) throws Exception
	{
		Path vs = visualStudio();
		Set<String> present = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		try (Stream<Path> files = Files.list(distDir))
		{
			files.forEach(file -> present.add(file.getFileName().toString()));
		}
		Path system32 = Path.of(System.getenv().getOrDefault("SystemRoot", "C:\\Windows"), "System32");

		List<String> problems = new ArrayList<>();
		for (Path binary : windowsBinaries(distDir))
		{
			for (String dependency : dllDependencies(vs, binary))
			{
				if (present.contains(dependency))
					continue;
				String lower = dependency.toLowerCase(Locale.ROOT);
				boolean windows = lower.startsWith("api-ms-win-") || lower.startsWith("ext-ms-")
						|| Files.isRegularFile(system32.resolve(dependency));
				if (VC_RUNTIME_DLL.matcher(dependency).matches() || !windows)
				{
					problems.add(binary.getFileName() + " -> " + dependency);
				}
			}
		}
		if (!problems.isEmpty())
		{
			throw new IllegalStateException("DLLs neither bundled nor part of Windows:\n  " + String.join("\n  ", problems));
		}
		log("Windows dependencies ok: every imported DLL is bundled or part of Windows");
	}

	private static List<Path> windowsBinaries(Path dir) throws IOException
	{
		try (Stream<Path> files = Files.list(dir))
		{
			return files.filter(Files::isRegularFile)
					.filter(file ->
					{
						String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
						return name.endsWith(".exe") || name.endsWith(".dll");
					})
					.sorted()
					.toList();
		}
	}

	/** Every DLL a PE file imports, delay-loaded ones included, read with {@code dumpbin /dependents}. */
	private static List<String> dllDependencies(Path vs, Path binary) throws Exception
	{
		Path dumpbin = vs.resolve("VC/Tools/MSVC").resolve(vsDefaultVersion(vs, "Microsoft.VCToolsVersion.default.txt"))
				.resolve("bin/Hostx64/x64/dumpbin.exe");
		return runQuiet(dumpbin.toString(), "/nologo", "/dependents", binary.toString()).stream()
				.map(String::strip)
				// the dependency lines are bare file names; "Dump of file <path>" and the rest have spaces
				.filter(line -> line.toLowerCase(Locale.ROOT).endsWith(".dll") && !line.contains(" "))
				.toList();
	}

	/** The newest Visual Studio with the C++ x64 tools, found with vswhere at its fixed location. */
	private static Path visualStudio() throws Exception
	{
		Path vswhere = Path.of(System.getenv().getOrDefault("ProgramFiles(x86)", "C:\\Program Files (x86)"),
				"Microsoft Visual Studio", "Installer", "vswhere.exe");
		if (!Files.isRegularFile(vswhere))
		{
			throw new IllegalStateException("no vswhere at " + vswhere + " — is Visual Studio installed?");
		}
		List<String> found = runQuiet(vswhere.toString(), "-latest", "-products", "*",
				"-requires", "Microsoft.VisualStudio.Component.VC.Tools.x86.x64", "-property", "installationPath");
		if (found.isEmpty() || found.get(0).isBlank())
		{
			throw new IllegalStateException("vswhere found no Visual Studio with the C++ x64 tools");
		}
		return Path.of(found.get(0).strip());
	}

	private static String vsDefaultVersion(Path vs, String file) throws IOException
	{
		return Files.readString(vs.resolve("VC/Auxiliary/Build").resolve(file)).strip();
	}

	/** {@code VC/Redist/MSVC/<default redist version>/<x64|arm64>/Microsoft.VC<toolset>.CRT}. */
	private static Path vcRuntimeDir(Path vs, String classifier) throws IOException
	{
		Path archDir = vs.resolve("VC/Redist/MSVC").resolve(vsDefaultVersion(vs, "Microsoft.VCRedistVersion.default.txt"))
				.resolve(classifier.endsWith("aarch_64") ? "arm64" : "x64");
		try (Stream<Path> dirs = Files.list(archDir))
		{
			return dirs.filter(dir -> dir.getFileName().toString().matches("Microsoft\\.VC\\d+\\.CRT"))
					.findFirst()
					.orElseThrow(() -> new IllegalStateException("no Microsoft.VC*.CRT under " + archDir));
		}
	}

	// ------------------------------------------------------------------ shell / fs helpers

	private static List<String> run(Path cwd, String... command) throws Exception
	{
		return run(cwd, true, command);
	}

	/**
	 * @param echoOutput false for high-frequency introspection calls (otool -l/-L, patchelf
	 *                    --print-*) whose raw output is only ever parsed, never worth showing.
	 */
	private static List<String> run(Path cwd, boolean echoOutput, String... command) throws Exception
	{
		log("$ " + String.join(" ", command) + (cwd != null ? "  (in " + cwd + ")" : ""));
		ProcessBuilder pb = new ProcessBuilder(command);
		if (cwd != null)
		{
			pb.directory(cwd.toFile());
		}
		pb.redirectErrorStream(true);
		Process p = pb.start();
		List<String> lines = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).lines().toList();
		int exit = p.waitFor();
		if (echoOutput)
		{
			lines.forEach(BuildCuraEngine::log);
		}
		if (exit != 0)
		{
			throw new IllegalStateException("command failed (exit=" + exit + "): " + String.join(" ", command));
		}
		return lines;
	}

	private static List<String> runQuiet(String... command) throws Exception
	{
		return run(null, false, command);
	}

	private static void runAllowFailure(Path cwd, String... command) throws Exception
	{
		try
		{
			run(cwd, command);
		}
		catch (IllegalStateException e)
		{
			log("(ignored) " + e.getMessage());
		}
	}

	private static java.util.Optional<Path> findFile(Path root, String fileName) throws IOException
	{
		return findFile(root, fileName, null);
	}

	/**
	 * @param preferredPathSegment when given, a match whose path contains this segment (e.g. the
	 *        owning Conan package's name, {@code "curaengine"}) wins over any other match with the
	 *        same file name, before falling back to the shortest-path tiebreak. The full_deploy
	 *        tree holds many packages (curaengine, arcus, protobuf, boost, spdlog, fmt, libpng,
	 *        onetbb, cura_resources...), several of which ship their own file with the same generic
	 *        name (e.g. {@code LICENSE}) — without this, the shortest-path tiebreak alone can pick
	 *        a dependency's file instead of the package that's actually supposed to own it.
	 */
	private static java.util.Optional<Path> findFile(Path root, String fileName, String preferredPathSegment) throws IOException
	{
		List<Path> matches;
		try (Stream<Path> walk = Files.walk(root))
		{
			matches = walk.filter(Files::isRegularFile)
					.filter(p -> p.getFileName().toString().equals(fileName))
					.toList();
		}

		if (preferredPathSegment != null)
		{
			java.util.Optional<Path> preferred = matches.stream()
					.filter(p -> p.toString().contains(preferredPathSegment))
					.min(Comparator.comparingInt(p -> p.toString().length()));
			if (preferred.isPresent())
			{
				return preferred;
			}
		}

		return matches.stream().min(Comparator.comparingInt(p -> p.toString().length()));
	}

	private static void copyTree(Path src, Path dest) throws IOException
	{
		try (Stream<Path> walk = Files.walk(src))
		{
			for (Path p : (Iterable<Path>) walk::iterator)
			{
				Path target = dest.resolve(src.relativize(p));
				if (Files.isDirectory(p))
				{
					Files.createDirectories(target);
				}
				else
				{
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

	private static void deleteRecursive(Path root) throws IOException
	{
		if (!Files.exists(root))
		{
			return;
		}
		Files.walkFileTree(root, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException
			{
				// git's pack files are read-only, which Windows refuses to delete
				if (!attrs.isSymbolicLink())
					file.toFile().setWritable(true);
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
		System.out.println("[curaengine] " + message);
	}
}
