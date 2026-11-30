import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Build orchestrator for rbxslicer-occt: builds the {@code step2mesh} helper against a statically
 * linked OpenCASCADE (via Conan 2 + CMake), stages it under {@code target/dist}, and verifies it.
 * A single-file source program (JEP 330), run by exec-maven-plugin — same shape as
 * rbxslicer-curaengine's BuildCuraEngine, whose process/minos helpers are repeated here because
 * each orchestrator has to stay a single file.
 *
 * <pre>usage: BuildOcct &lt;build|package|verify&gt; &lt;basedir&gt; &lt;targetdir&gt; &lt;occtVersion&gt; &lt;classifier&gt; &lt;skipBuild&gt;</pre>
 */
public class BuildOcct
{
	/** Same floor as the CuraEngine natives, which set the app's minimum macOS. */
	private static final String MAC_MIN_OS = "13.0";

	public static void main(String[] args) throws Exception
	{
		if (args.length != 6)
		{
			throw new IllegalArgumentException(
					"usage: BuildOcct <build|package|verify> <basedir> <targetdir> <occtVersion> <classifier> <skipBuild>");
		}

		String phase = args[0];
		Path basedir = Path.of(args[1]);
		Path targetDir = Path.of(args[2]);
		String version = args[3];
		String classifier = args[4];
		boolean skipBuild = Boolean.parseBoolean(args[5]);

		Path buildDir = targetDir.resolve("occt-build");
		// "occt/<classifier>/" so the natives jar's classpath resources can't collide with another module's.
		Path distDir = targetDir.resolve("dist").resolve("occt").resolve(classifier);

		switch (phase)
		{
			case "build" ->
			{
				if (skipBuild)
				{
					log("skipBuild=true — skipping conan/cmake build");
					return;
				}
				build(basedir.resolve("src/main/cpp"), buildDir, version, classifier);
			}
			case "package" ->
			{
				if (skipBuild)
				{
					log("skipBuild=true — reusing " + distDir);
					return;
				}
				stage(buildDir, distDir, version, classifier);
			}
			case "verify" -> verify(basedir, targetDir, distDir, version, classifier);
			default -> throw new IllegalArgumentException("unknown phase: " + phase);
		}
	}

	// ------------------------------------------------------------------ build

	private static void build(Path cppDir, Path buildDir, String version, String classifier) throws Exception
	{
		Files.createDirectories(buildDir);
		run(null, "conan", "profile", "detect", "--exist-ok");

		List<String> install = new ArrayList<>(List.of("conan", "install", cppDir.toString(),
				"--output-folder=" + buildDir,
				"--build=missing",
				"-pr:a", "default",
				"-s", "build_type=Release",
				"-s:h", "compiler.cppstd=17",
				"-c", "user.rbxslicer:occt_version=" + version,
				// Empty: otherwise conan writes a CMakeUserPresets.json into the source tree.
				"-c", "tools.cmake.cmaketoolchain:user_presets="));
		if (classifier.startsWith("osx"))
		{
			install.addAll(List.of("-s:h", "os.version=" + MAC_MIN_OS));
		}
		run(cppDir, install.toArray(String[]::new));

		List<String> configure = new ArrayList<>(List.of("cmake",
				"-S", cppDir.toString(),
				"-B", buildDir.toString(),
				"-DCMAKE_TOOLCHAIN_FILE=" + buildDir.resolve("conan_toolchain.cmake"),
				"-DCMAKE_BUILD_TYPE=Release"));
		if (!classifier.startsWith("windows"))
		{
			configure.addAll(List.of("-G", "Ninja"));
		}
		run(buildDir, configure.toArray(String[]::new));
		run(buildDir, "cmake", "--build", buildDir.toString(), "--config", "Release");
	}

	// ------------------------------------------------------------------ package

	private static void stage(Path buildDir, Path distDir, String version, String classifier) throws Exception
	{
		String exeName = exeName(classifier);
		Path built;
		try (Stream<Path> walk = Files.walk(buildDir))
		{
			built = walk.filter(Files::isRegularFile)
					.filter(p -> p.getFileName().toString().equals(exeName))
					.findFirst()
					.orElseThrow(() -> new IllegalStateException("no " + exeName + " under " + buildDir + " — did the build phase run?"));
		}

		deleteRecursive(distDir);
		Files.createDirectories(distDir);
		Path exe = distDir.resolve(exeName);
		Files.copy(built, exe, StandardCopyOption.REPLACE_EXISTING);
		makeExecutable(exe);

		if (classifier.startsWith("osx"))
		{
			run(null, "strip", exe.toString());
			// strip invalidates the signature, and arm64 refuses to run an unsigned binary
			run(null, "codesign", "--force", "-s", "-", exe.toString());
		}
		else if (classifier.startsWith("linux"))
		{
			run(null, "strip", exe.toString());
		}

		copyTree(buildDir.resolve("licenses"), distDir.resolve("licenses"));
		Files.writeString(distDir.resolve("manifest.properties"),
				"version=" + version + "\n"
						// Names the extraction directory, so a rebuilt helper is never shadowed by a cached one.
						+ "sha256=" + sha256(exe) + "\n"
						+ "classifier=" + classifier + "\n"
						+ "built=" + LocalDate.now() + "\n",
				StandardCharsets.UTF_8);
		log("dist ready at " + distDir);
	}

	// ------------------------------------------------------------------ verify

	private static void verify(Path basedir, Path targetDir, Path distDir, String version, String classifier) throws Exception
	{
		Path exe = distDir.resolve(exeName(classifier));
		for (Path required : List.of(exe, distDir.resolve("manifest.properties"), distDir.resolve("licenses")))
		{
			if (!Files.exists(required))
			{
				throw new IllegalStateException("missing from dist: " + required);
			}
		}

		if (classifier.startsWith("osx"))
		{
			checkMacSystemLibsOnly(exe);
			checkMinOs(exe);
		}
		else if (classifier.startsWith("linux"))
		{
			checkLinuxLibs(exe);
		}
		else
		{
			log("WARNING: shared library dependencies are NOT checked on Windows");
		}

		List<String> reported = runCleanEnv(exe.toString(), "--version");
		if (reported.stream().noneMatch(line -> line.contains(version)))
		{
			throw new IllegalStateException("helper does not report OpenCASCADE " + version + ": " + reported);
		}

		// A real tessellation: a cube is two triangles on each of six faces.
		if (!Files.readString(distDir.resolve("manifest.properties")).contains("sha256=" + sha256(exe)))
		{
			throw new IllegalStateException("manifest.properties does not match the helper");
		}
		Path output = targetDir.resolve("verify-cube.mesh");
		tessellate(exe, basedir.resolve("src/test/resources/cube.step"), output);
		ByteBuffer mesh = ByteBuffer.wrap(Files.readAllBytes(output)).order(ByteOrder.LITTLE_ENDIAN);
		byte[] magic = new byte[4];
		mesh.get(magic);
		int formatVersion = mesh.getInt();
		int parts = mesh.getInt();
		int nameLength = mesh.getInt();
		mesh.position(mesh.position() + nameLength);
		int triangles = mesh.getInt();
		if (!"RBXM".equals(new String(magic, StandardCharsets.US_ASCII)) || formatVersion != 1 || parts != 1 || triangles != 12)
		{
			throw new IllegalStateException("cube tessellated wrongly: version=" + formatVersion + " parts=" + parts
					+ " triangles=" + triangles);
		}
		log("verify ok: " + reported + ", cube -> 1 part, 12 triangles");
	}

	/** STEP on stdin, mesh on stdout, from a scrubbed environment — the way rbxslicer-mesh runs it. */
	private static void tessellate(Path exe, Path input, Path output) throws Exception
	{
		Path errors = output.resolveSibling(output.getFileName() + ".log");
		ProcessBuilder pb = new ProcessBuilder(exe.toString(), "0.02", "0.2")
				.redirectInput(input.toFile())
				.redirectOutput(output.toFile())
				.redirectError(errors.toFile());
		pb.environment().clear();
		int exit = pb.start().waitFor();
		if (exit != 0)
		{
			throw new IllegalStateException("tessellation failed (exit=" + exit + "):\n" + Files.readString(errors));
		}
	}

	private static String sha256(Path file) throws Exception
	{
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
	}

	private static void checkMacSystemLibsOnly(Path exe) throws Exception
	{
		List<String> lines = run(null, "otool", "-L", exe.toString());
		for (String line : lines.subList(1, lines.size()))
		{
			String dependency = line.strip().split(" ")[0];
			if (!dependency.startsWith("/usr/lib/") && !dependency.startsWith("/System/"))
			{
				throw new IllegalStateException("helper depends on a non-system library: " + dependency);
			}
		}
	}

	private static void checkMinOs(Path exe) throws Exception
	{
		List<String> lines = run(null, "otool", "-l", exe.toString());
		boolean pinned = lines.stream().map(String::strip).anyMatch(line -> line.equals("minos " + MAC_MIN_OS));
		if (!pinned)
		{
			throw new IllegalStateException("helper is not built for minos " + MAC_MIN_OS);
		}
	}

	private static void checkLinuxLibs(Path exe) throws Exception
	{
		for (String line : run(null, "ldd", exe.toString()))
		{
			if (line.contains(".conan2") || line.contains("not found"))
			{
				throw new IllegalStateException("helper is not portable: " + line.strip());
			}
		}
	}

	// ------------------------------------------------------------------ helpers

	private static String exeName(String classifier)
	{
		return classifier.startsWith("windows") ? "step2mesh.exe" : "step2mesh";
	}

	private static List<String> run(Path cwd, String... command) throws Exception
	{
		log("$ " + String.join(" ", command));
		ProcessBuilder pb = new ProcessBuilder(command).redirectErrorStream(true);
		if (cwd != null)
		{
			pb.directory(cwd.toFile());
		}
		Process p = pb.start();
		// Streamed, not collected-then-printed: a cold OpenCASCADE build runs for a long time.
		List<String> lines = new ArrayList<>();
		try (var reader = p.inputReader(StandardCharsets.UTF_8))
		{
			reader.lines().forEach(line ->
			{
				lines.add(line);
				log(line);
			});
		}
		int exit = p.waitFor();
		if (exit != 0)
		{
			throw new IllegalStateException("command failed (exit=" + exit + "): " + String.join(" ", command));
		}
		return lines;
	}

	/** Runs with a scrubbed environment (PATH only), so a helper that leans on the build machine's env fails. */
	private static List<String> runCleanEnv(String... command) throws Exception
	{
		ProcessBuilder pb = new ProcessBuilder(command).redirectErrorStream(true);
		pb.environment().clear();
		pb.environment().put("PATH", System.getenv().getOrDefault("PATH", "/usr/bin:/bin"));
		Process p = pb.start();
		List<String> lines = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).lines().toList();
		int exit = p.waitFor();
		if (exit != 0)
		{
			throw new IllegalStateException("command failed (exit=" + exit + "): " + String.join(" ", command) + "\n"
					+ String.join("\n", lines));
		}
		return lines;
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
			Set<PosixFilePermission> permissions = new HashSet<>(Files.getPosixFilePermissions(file));
			permissions.add(PosixFilePermission.OWNER_EXECUTE);
			permissions.add(PosixFilePermission.GROUP_EXECUTE);
			permissions.add(PosixFilePermission.OTHERS_EXECUTE);
			Files.setPosixFilePermissions(file, permissions);
		}
		catch (UnsupportedOperationException e)
		{
			// Windows: executability is by file extension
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
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
			{
				Files.delete(file);
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult postVisitDirectory(Path directory, IOException failure) throws IOException
			{
				Files.delete(directory);
				return FileVisitResult.CONTINUE;
			}
		});
	}

	private static void log(String message)
	{
		System.out.println("[occt] " + message);
	}
}
