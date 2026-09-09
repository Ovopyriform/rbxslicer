package org.rbxslicer.curaengine.arcus;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleConsumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.protobuf.ByteString;
import com.google.protobuf.Message;

import cura.proto.Cura;

/**
 * Drives one CuraEngine slice over the Arcus socket protocol, in place of the CLI's
 * {@code -j}/{@code -o} file-based invocation — CuraEngine only ever reports slicing progress
 * over this protocol, never via the CLI, which is why this exists (see this module's CLAUDE.md
 * "Arcus" section).
 *
 * <p>CuraEngine is the socket <em>client</em> in this protocol ({@code CuraEngine connect
 * host:port} — see {@code Application::connect()}), so this class is the server: it binds a
 * loopback port, spawns the engine pointed at that port, and accepts the single incoming
 * connection. One {@code ArcusClient} instance drives exactly one slice; construct a new one per
 * call.
 */
public final class ArcusClient
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final Duration ACCEPT_TIMEOUT = Duration.ofSeconds(30);

	/**
	 * Read timeout applied to the accepted Arcus connection, distinct from {@link #ACCEPT_TIMEOUT}.
	 * CuraEngine sends periodic keepalive frames while connected — see {@code ArcusConnection},
	 * whose {@code receive()} loop skips them transparently — so any read resets this timer as long
	 * as the engine is alive; only genuine silence (a stuck/crashed engine, or the empty-object-list
	 * case documented in this module's CLAUDE.md where CuraEngine loops with no response at all)
	 * trips it. Without this, {@code ArcusConnection.receive()}'s blocking read has no bound and
	 * {@link #slice} can hang the calling thread forever.
	 */
	private static final Duration READ_TIMEOUT = Duration.ofSeconds(60);

	/** How long to wait for the child process to exit after the Arcus connection is closed, before forcing termination. */
	private static final Duration EXIT_TIMEOUT = Duration.ofSeconds(10);

	private final Path curaEngineExecutable;

	public ArcusClient(Path curaEngineExecutable)
	{
		this.curaEngineExecutable = curaEngineExecutable;
	}

	/**
	 * Spawns {@code CuraEngine connect}, sends {@code request} as a {@code Slice} message, and
	 * blocks until the engine reports {@code SlicingFinished} or the connection ends.
	 *
	 * @param request what to slice
	 * @param progressListener called with each {@code Progress} the engine reports, as a
	 *        fraction in {@code [0, 1]}; may be a no-op consumer if the caller doesn't need it
	 * @return the assembled gcode and the engine's own time/material estimates
	 * @throws IOException if the engine process can't be started, the connection never comes up
	 *         within {@link #ACCEPT_TIMEOUT}, or the connection ends before {@code
	 *         SlicingFinished} arrives
	 * @throws InterruptedException if interrupted while waiting for the engine process to exit
	 */
	public SliceResult slice(SliceRequest request, DoubleConsumer progressListener) throws IOException, InterruptedException
	{
		try (ServerSocket serverSocket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress()))
		{
			serverSocket.setSoTimeout((int) ACCEPT_TIMEOUT.toMillis());
			int port = serverSocket.getLocalPort();

			// CuraEngine logs heavily to stdout/stderr via spdlog. Nothing here reads either
			// stream, so an unredirected child fills the OS pipe buffer and blocks on write(),
			// deadlocking this method forever (confirmed: a real slice hangs indefinitely without
			// this). DISCARD (Java 9+) sends both straight to the null device with no draining
			// thread needed.
			Process process = new ProcessBuilder(curaEngineExecutable.toString(), "connect", "127.0.0.1:" + port)
					.redirectOutput(ProcessBuilder.Redirect.DISCARD)
					.redirectError(ProcessBuilder.Redirect.DISCARD)
					.start();

			try
			{
				return sliceOverAcceptedConnection(serverSocket, process, request, progressListener);
			}
			finally
			{
				if (process.isAlive())
				{
					process.destroyForcibly();
				}
			}
		}
	}

	private SliceResult sliceOverAcceptedConnection(ServerSocket serverSocket, Process process, SliceRequest request,
			DoubleConsumer progressListener) throws IOException, InterruptedException
	{
		Socket socket;
		try
		{
			socket = serverSocket.accept();
		}
		catch (SocketTimeoutException e)
		{
			throw new IOException("CuraEngine never connected back within " + ACCEPT_TIMEOUT, e);
		}
		socket.setSoTimeout((int) READ_TIMEOUT.toMillis());

		SliceResult result;
		try (ArcusConnection connection = new ArcusConnection(socket, new ArcusMessageTypeRegistry()))
		{
			connection.send(buildSliceMessage(request));
			result = receiveUntilFinished(connection, progressListener);
		}
		// Connection (and socket) closed above, before waiting for the process — CuraEngine's
		// `connect` mode stays alive waiting for either another Slice message or the client
		// disconnecting; waiting for it to exit *before* closing our end left it with nothing to
		// react to and hung this method forever (confirmed with a thread dump against the real
		// binary, not assumed). The bounded wait below is a second, independent safety net: even
		// with the connection closed first, a real subprocess exiting on its own time deserves a
		// timeout rather than another unbounded block.
		int exitCode = waitForExit(process);
		return new SliceResult(result.gcode(), result.estimates(), exitCode);
	}

	private static int waitForExit(Process process) throws InterruptedException
	{
		if (process.waitFor(EXIT_TIMEOUT.toSeconds(), TimeUnit.SECONDS))
		{
			return process.exitValue();
		}

		LOGGER.warn("CuraEngine did not exit within {} of the connection closing — forcing termination", EXIT_TIMEOUT);
		process.destroyForcibly();
		process.waitFor(EXIT_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
		return process.isAlive() ? -1 : process.exitValue();
	}

	private SliceResult receiveUntilFinished(ArcusConnection connection, DoubleConsumer progressListener) throws IOException
	{
		StringBuilder gcode = new StringBuilder();
		Cura.PrintTimeMaterialEstimates estimates = null;

		while (true)
		{
			Message message = connection.receive();
			if (message == null)
			{
				throw new IOException("CuraEngine closed the Arcus connection before sending SlicingFinished");
			}

			switch (message)
			{
				case Cura.Progress progress -> progressListener.accept(progress.getAmount());
				case Cura.GCodePrefix prefix -> gcode.insert(0, prefix.getData().toStringUtf8());
				case Cura.GCodeLayer layer -> gcode.append(layer.getData().toStringUtf8());
				case Cura.PrintTimeMaterialEstimates e -> estimates = e;
				case @SuppressWarnings("unused") Cura.SlicingFinished ignored ->
				{
					return new SliceResult(gcode.toString(), estimates, 0);
				}
				default -> LOGGER.debug("ignoring Arcus message with no consumer yet: {}", message.getClass().getSimpleName());
			}
		}
	}

	private static Cura.Slice buildSliceMessage(SliceRequest request)
	{
		Cura.Slice.Builder slice = Cura.Slice.newBuilder()
				.setCuraVersion(request.curaVersion())
				.setGlobalSettings(toSettingList(request.globalSettings()));

		for (ArcusExtruderSettings extruder : request.extruders())
		{
			slice.addExtruders(Cura.Extruder.newBuilder()
					.setId(extruder.id())
					.setSettings(toSettingList(extruder.settings())));
		}

		Cura.ObjectList.Builder objectList = Cura.ObjectList.newBuilder();
		long objectId = 1;
		for (ArcusMesh mesh : request.meshes())
		{
			objectList.addObjects(Cura.Object.newBuilder()
					.setId(objectId++)
					.setName(mesh.name())
					.setVertices(floatsToBytes(mesh.vertices()))
					.addAllSettings(toSettings(mesh.settings())));
		}
		slice.addObjectLists(objectList);

		return slice.build();
	}

	private static Cura.SettingList toSettingList(Map<String, String> settings)
	{
		return Cura.SettingList.newBuilder().addAllSettings(toSettings(settings)).build();
	}

	private static Iterable<Cura.Setting> toSettings(Map<String, String> settings)
	{
		return settings.entrySet().stream()
				.map(entry -> Cura.Setting.newBuilder()
						.setName(entry.getKey())
						.setValue(ByteString.copyFromUtf8(entry.getValue()))
						.build())
				.toList();
	}

	/**
	 * CuraEngine's {@code Object.vertices} is a raw {@code float[3*N]} memory dump, not a
	 * length-prefixed or otherwise self-describing encoding — little-endian, matching every
	 * platform this module builds CuraEngine for (x86_64/aarch64, all little-endian).
	 */
	private static ByteString floatsToBytes(float[] values)
	{
		ByteBuffer buffer = ByteBuffer.allocate(values.length * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
		for (float v : values)
		{
			buffer.putFloat(v);
		}
		return ByteString.copyFrom(buffer.array());
	}
}
