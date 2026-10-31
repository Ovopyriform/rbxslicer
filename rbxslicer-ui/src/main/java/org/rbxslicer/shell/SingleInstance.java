package org.rbxslicer.shell;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Keeps a second launch from starting a second application — which on Windows and Linux is what a
 * double-click on an associated file does when rbxslicer is already open. Two instances would share
 * one JCEF cache directory, and Chromium's process singleton does not tolerate that. Not needed on
 * macOS: Launch Services hands the file to the running app as an open-file event.
 *
 * <p>The first instance holds an OS file lock on {@code instance.lock} (released by the OS if it
 * dies, so there is no stale-lock case) and listens on a loopback port, recording the port and a
 * random token in {@code instance.port}. A second launch fails to get the lock, connects, sends the
 * token and the files it was asked to open (possibly none — it still means "come to the front"), and
 * exits. The token stops anything else on the machine that finds the port from injecting paths; the
 * port file is created owner-only where the filesystem has owners.
 *
 * <p>Wire format: UTF-8 lines — the token, then one absolute path per line; the primary answers
 * {@code ok} once it has the whole message, and says nothing to a bad token.
 */
public final class SingleInstance implements AutoCloseable
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final String LOCK_FILE = "instance.lock";
	private static final String PORT_FILE = "instance.port";
	private static final String ACK = "ok";
	private static final int FORWARD_ATTEMPTS = 20;
	private static final int FORWARD_RETRY_MS = 100;
	private static final int SOCKET_TIMEOUT_MS = 2_000;
	private static final int MAX_PATHS = 1_000;

	private final FileChannel lockChannel;
	private final FileLock lock;
	private final ServerSocket server;
	private final Path portFile;
	private final byte[] token;
	private final Consumer<List<Path>> onLaunch;

	private SingleInstance(FileChannel lockChannel, FileLock lock, ServerSocket server, Path portFile,
		String token, Consumer<List<Path>> onLaunch)
	{
		this.lockChannel = lockChannel;
		this.lock = lock;
		this.server = server;
		this.portFile = portFile;
		this.token = token.getBytes(StandardCharsets.UTF_8);
		this.onLaunch = onLaunch;
	}

	/**
	 * Becomes the primary instance if no other holds the lock.
	 *
	 * @param userDir  the application's user directory ({@code ~/.rbxslicer})
	 * @param onLaunch called on a listener thread whenever a later launch forwards to this one, with
	 *                 the files it was given (empty if none); the caller brings the window forward
	 * @return the primary instance (close it on exit), or {@code null} if another instance is already
	 *         running — {@link #forwardToPrimary} then hands it this launch's files
	 */
	public static SingleInstance tryBecomePrimary(Path userDir, Consumer<List<Path>> onLaunch) throws IOException
	{
		Files.createDirectories(userDir);
		FileChannel channel = FileChannel.open(userDir.resolve(LOCK_FILE),
			StandardOpenOption.CREATE, StandardOpenOption.WRITE);
		FileLock lock;
		try
		{
			lock = channel.tryLock();
		}
		catch (OverlappingFileLockException e)
		{
			lock = null; // already held — by another SingleInstance in this very JVM
		}
		if (lock == null)
		{
			channel.close();
			return null;
		}

		ServerSocket server = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
		byte[] random = new byte[16];
		new SecureRandom().nextBytes(random);
		String token = HexFormat.of().formatHex(random);

		Path portFile = userDir.resolve(PORT_FILE);
		writeOwnerOnly(portFile, server.getLocalPort() + "\n" + token + "\n");

		SingleInstance instance = new SingleInstance(channel, lock, server, portFile, token, onLaunch);
		Thread listener = new Thread(instance::listen, "single-instance-listener");
		listener.setDaemon(true);
		listener.start();
		LOGGER.info("Primary instance listening on 127.0.0.1:{}", server.getLocalPort());
		return instance;
	}

	/**
	 * Hands this launch's files to the running instance. Retries briefly: a primary that holds the
	 * lock may not have written its port yet.
	 *
	 * @return true if the running instance accepted them — the caller should exit
	 */
	public static boolean forwardToPrimary(Path userDir, List<Path> files)
	{
		for (int attempt = 0; attempt < FORWARD_ATTEMPTS; attempt++)
		{
			try
			{
				List<String> lines = Files.readAllLines(userDir.resolve(PORT_FILE), StandardCharsets.UTF_8);
				if (lines.size() >= 2 && send(Integer.parseInt(lines.get(0).trim()), lines.get(1).trim(), files))
					return true;
			}
			catch (IOException | NumberFormatException e)
			{
				LOGGER.debug("Forward attempt {} failed: {}", attempt, e.toString());
			}
			try
			{
				Thread.sleep(FORWARD_RETRY_MS);
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
				return false;
			}
		}
		LOGGER.warn("Another instance holds the lock but did not accept the launch");
		return false;
	}

	private static boolean send(int port, String token, List<Path> files) throws IOException
	{
		try (Socket socket = new Socket())
		{
			socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), SOCKET_TIMEOUT_MS);
			socket.setSoTimeout(SOCKET_TIMEOUT_MS);
			Writer out = new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8);
			out.write(token + "\n");
			for (Path file : files)
			{
				String text = file.toAbsolutePath().toString();
				if (text.indexOf('\n') < 0)
					out.write(text + "\n");
			}
			out.flush();
			socket.shutdownOutput();
			// Only an explicit ack counts: a primary that rejected the token just closes.
			BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
			return ACK.equals(in.readLine());
		}
	}

	private void listen()
	{
		while (!server.isClosed())
		{
			try (Socket socket = server.accept())
			{
				socket.setSoTimeout(SOCKET_TIMEOUT_MS);
				handle(socket);
			}
			catch (IOException e)
			{
				if (!server.isClosed())
					LOGGER.warn("Single-instance connection failed", e);
			}
		}
	}

	private void handle(Socket socket) throws IOException
	{
		BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
		String presented = in.readLine();
		if (presented == null || !MessageDigest.isEqual(token, presented.getBytes(StandardCharsets.UTF_8)))
		{
			LOGGER.warn("Single-instance connection rejected: bad token");
			return;
		}

		List<Path> files = new ArrayList<>();
		String line;
		while (files.size() < MAX_PATHS && (line = in.readLine()) != null)
		{
			try
			{
				files.add(Path.of(line));
			}
			catch (InvalidPathException e)
			{
				LOGGER.debug("Ignoring unparsable forwarded path");
			}
		}
		Writer out = new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8);
		out.write(ACK + "\n");
		out.flush();

		LOGGER.info("Second launch forwarded {} file(s)", files.size());
		onLaunch.accept(files);
	}

	@Override
	public void close()
	{
		try
		{
			server.close();
			Files.deleteIfExists(portFile);
			lock.release();
			lockChannel.close();
		}
		catch (IOException e)
		{
			LOGGER.debug("Closing single-instance state failed", e);
		}
	}

	/** Creates the file readable by its owner only where POSIX permissions exist; plain otherwise. */
	private static void writeOwnerOnly(Path file, String text) throws IOException
	{
		Files.deleteIfExists(file);
		try
		{
			Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
		}
		catch (UnsupportedOperationException e)
		{
			Files.createFile(file); // Windows: the user profile's own ACL applies
		}
		Files.writeString(file, text, StandardCharsets.UTF_8);
	}
}
