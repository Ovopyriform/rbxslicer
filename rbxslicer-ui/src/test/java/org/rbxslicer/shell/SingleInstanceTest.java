package org.rbxslicer.shell;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A second launch (a double-click on an associated file while rbxslicer is open, on Windows/Linux)
 * must reach the running instance rather than start a second one, and only a launch that knows the
 * token may inject files. Both "instances" live in this JVM, which is enough: the lock is per
 * channel and the hand-over is a real loopback socket.
 */
class SingleInstanceTest
{
	@TempDir
	Path userDir;

	private final BlockingQueue<List<Path>> launches = new LinkedBlockingQueue<>();

	@Test
	void theFirstInstanceBecomesPrimary_aSecondFindsItAlreadyRunning() throws IOException
	{
		try (SingleInstance first = SingleInstance.tryBecomePrimary(userDir, launches::add))
		{
			assertThat(first).isNotNull();
			assertThat(SingleInstance.tryBecomePrimary(userDir, launches::add)).isNull();
		}
	}

	@Test
	void aSecondLaunchHandsItsFilesToThePrimary() throws Exception
	{
		Path project = Files.writeString(userDir.resolve("bracket.rbxproj"), "x");
		try (SingleInstance primary = SingleInstance.tryBecomePrimary(userDir, launches::add))
		{
			boolean delivered = SingleInstance.forwardToPrimary(userDir, List.of(project));

			assertThat(delivered).isTrue();
			assertThat(launches.poll(2, TimeUnit.SECONDS)).containsExactly(project);
		}
	}

	@Test
	void aSecondLaunchWithNoFilesStillReachesThePrimary_soItCanComeToTheFront() throws Exception
	{
		try (SingleInstance primary = SingleInstance.tryBecomePrimary(userDir, launches::add))
		{
			assertThat(SingleInstance.forwardToPrimary(userDir, List.of())).isTrue();
			assertThat(launches.poll(2, TimeUnit.SECONDS)).isEmpty();
		}
	}

	@Test
	void aConnectionWithoutTheToken_isIgnoredAndGetsNoAck() throws Exception
	{
		try (SingleInstance primary = SingleInstance.tryBecomePrimary(userDir, launches::add))
		{
			int port = Integer.parseInt(Files.readAllLines(userDir.resolve("instance.port")).get(0).trim());
			try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port))
			{
				Writer out = new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8);
				out.write("not-the-token\n/etc/passwd.rbxproj\n");
				out.flush();
				socket.shutdownOutput();
				socket.setSoTimeout(2_000);

				String reply = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)).readLine();
				assertThat(reply).isNull();
			}
			assertThat(launches.poll(300, TimeUnit.MILLISECONDS)).isNull();
		}
	}

	@Test
	void withNoPrimaryRunning_forwardingFailsSoTheCallerStartsNormally() throws Exception
	{
		// no instance.port at all: the retry loop gives up rather than claiming success
		assertThat(SingleInstance.forwardToPrimary(userDir, List.of())).isFalse();
	}

	@Test
	void closingThePrimaryFreesTheLockForTheNextLaunch() throws IOException
	{
		SingleInstance first = SingleInstance.tryBecomePrimary(userDir, launches::add);
		first.close();

		try (SingleInstance next = SingleInstance.tryBecomePrimary(userDir, launches::add))
		{
			assertThat(next).isNotNull();
		}
	}

	@Test
	void thePortFileIsReadableByItsOwnerOnly_onFilesystemsWithOwners() throws IOException
	{
		try (SingleInstance primary = SingleInstance.tryBecomePrimary(userDir, launches::add))
		{
			Path portFile = userDir.resolve("instance.port");
			if (Files.getFileStore(portFile).supportsFileAttributeView("posix"))
				assertThat(java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(portFile)))
					.isEqualTo("rw-------");
		}
	}
}
