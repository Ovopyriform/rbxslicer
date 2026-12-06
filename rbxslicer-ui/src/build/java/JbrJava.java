import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Carries the JDK picked by maven-toolchains-plugin over to {@code mvn exec:exec}, which runs no
 * lifecycle phase and so never has a toolchain selected. A single-file source program (JEP 330):
 * <ul>
 * <li>{@code record <file>} — run during the build under the toolchain's {@code java}; writes that
 * JDK's home to the file</li>
 * <li>{@code run <file> <java args...>} — runs the recorded JDK's {@code java} with the arguments
 * and exits with its exit code</li>
 * </ul>
 */
public final class JbrJava
{
	private JbrJava()
	{
	}

	public static void main(String[] args) throws IOException, InterruptedException
	{
		Path record = Path.of(args[1]);

		if (args[0].equals("record"))
		{
			Files.createDirectories(record.getParent());
			Files.writeString(record, System.getProperty("java.home"));
			return;
		}

		if (!Files.exists(record))
		{
			System.err.println("No toolchain JDK recorded at " + record + " - build first (mvn install).");
			System.exit(1);
		}

		List<String> command = new ArrayList<>();
		command.add(Path.of(Files.readString(record), "bin", "java").toString());
		command.addAll(Arrays.asList(args).subList(2, args.length));

		Process process = new ProcessBuilder(command).inheritIO().start();
		Runtime.getRuntime().addShutdownHook(new Thread(process::destroy));
		System.exit(process.waitFor());
	}
}
