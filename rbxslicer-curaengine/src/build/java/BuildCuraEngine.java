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
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Build-time orchestrator for rbxslicer-curaengine. Not shipped — launched directly via
 * Java's single-file source launcher (JEP 330) from exec-maven-plugin, one execution per
 * lifecycle phase, so the same implementation drives macOS/Linux/Windows builds.
 *
 * Usage: java BuildCuraEngine.java <phase> <basedir> <targetdir> <ref> <repo> <classifier> <skipBuild>
 *   phase: clone | build | relocate | verify
 */
public class BuildCuraEngine
{
	private static final Set<String> MAC_SYSTEM_PREFIXES = Set.of("/usr/lib/", "/System/");

	private static final Set<String> LINUX_SYSTEM_LIBS = Set.of(
			"libc.so.6", "libm.so.6", "libpthread.so.0", "libdl.so.2", "librt.so.1",
			"libstdc++.so.6", "libgcc_s.so.1", "ld-linux-x86-64.so.2", "ld-linux-aarch64.so.1");

	public static void main(String[] args) throws Exception
	{
		if (args.length != 7)
		{
			throw new IllegalArgumentException(
					"usage: BuildCuraEngine <clone|build|relocate|verify> <basedir> <targetdir> <ref> <repo> <classifier> <skipBuild>");
		}

		String phase = args[0];
		Path basedir = Path.of(args[1]);
		Path targetDir = Path.of(args[2]);
		String ref = args[3];
		String repo = args[4];
		String classifier = args[5];
		boolean skipBuild = Boolean.parseBoolean(args[6]);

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
				build(srcDir, deployDir, ref);
			}
			case "relocate" ->
			{
				if (skipBuild)
				{
					log("skipBuild=true — skipping relocation, reusing " + distDir);
					return;
				}
				relocate(deployDir, distDir, classifier, ref, srcDir);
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

	private static void build(Path srcDir, Path deployDir, String ref) throws Exception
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
		run(srcDir, "conan", "create", ".",
				"--version=" + ref,
				"--build=missing",
				"-pr:a", "cura.jinja",
				"-c", "tools.build:skip_test=True",
				"-o", "&:enable_arcus=True",
				"-o", "&:enable_plugins=False",
				"-o", "&:with_cura_resources=True");

		deleteRecursive(deployDir);
		Files.createDirectories(deployDir);

		log("conan install --deployer=full_deploy into " + deployDir);
		run(srcDir, "conan", "install",
				"--requires=curaengine/" + ref,
				"--deployer=full_deploy",
				"--deployer-folder=" + deployDir,
				"--build=missing",
				"-pr:a", "cura.jinja",
				"-c", "tools.build:skip_test=True",
				"-o", "curaengine/*:enable_arcus=True",
				"-o", "curaengine/*:enable_plugins=False",
				"-o", "curaengine/*:with_cura_resources=True");
	}

	private static void ensureConanConfig() throws Exception
	{
		Path profile = Path.of(System.getProperty("user.home"), ".conan2", "profiles", "cura.jinja");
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
	 *         {@code -Dcuraengine.ref} overrides automatically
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
				log("no rpath/loader-path concept on Windows — relying on the smoke test above");
			}
			else if (classifier.startsWith("osx"))
			{
				checkNoConanRpaths(distDir, true);
			}
			else
			{
				checkNoConanRpaths(distDir, false);
			}

			checkDefinitionsBundled(distDir);

			log("verify ok: " + distDir + " is relocatable (no .conan2 in load-command paths, binary runs standalone)");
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
