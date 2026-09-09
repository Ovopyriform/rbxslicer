package org.rbxslicer.curaengine.arcus;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;
import java.net.SocketTimeoutException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Message;

/**
 * Reads and writes Arcus wire frames over a connected {@link Socket}. {@code DataInputStream}/
 * {@code DataOutputStream} already read/write {@code int} big-endian, matching the wire's network
 * byte order, so no manual byte-order handling is needed here — see {@link ArcusWireProtocol} for
 * the frame layout this follows.
 */
final class ArcusConnection implements AutoCloseable
{
	private static final Logger LOGGER = LogManager.getLogger();

	/**
	 * Sanity bound on a decoded frame's {@code size} field — real Arcus payloads (a settings list,
	 * one buffered gcode layer) are nowhere near this; without a bound, a malformed/corrupted frame
	 * can drive {@code new byte[size]} straight into an OOM or an undeclared
	 * {@code NegativeArraySizeException} instead of a clean {@link IOException}.
	 */
	private static final int MAX_FRAME_SIZE = 512 * 1024 * 1024;

	private final Socket socket;
	private final DataInputStream in;
	private final DataOutputStream out;
	private final ArcusMessageTypeRegistry registry;

	ArcusConnection(Socket socket, ArcusMessageTypeRegistry registry) throws IOException
	{
		this.socket = socket;
		this.registry = registry;

		DataInputStream in;
		DataOutputStream out;
		try
		{
			in = new DataInputStream(socket.getInputStream());
			out = new DataOutputStream(socket.getOutputStream());
		}
		catch (IOException e)
		{
			// getInputStream()/getOutputStream() can throw after the socket is already live (e.g.
			// one succeeds, the other fails) — without this, the caller's try-with-resources never
			// takes ownership of the socket (this constructor never completed), leaking its fd.
			socket.close();
			throw e;
		}
		this.in = in;
		this.out = out;
	}

	void send(Message message) throws IOException
	{
		byte[] data = message.toByteArray();
		out.writeInt(ArcusWireProtocol.HEADER);
		out.writeInt(data.length);
		out.writeInt(ArcusWireProtocol.typeIdFor(message));
		out.write(data);
		out.flush();
	}

	/**
	 * Blocks until one real (non-keepalive) message is decoded, or the peer ends the connection.
	 *
	 * @return the next message, or {@code null} if the peer closed the connection — either via
	 *         Arcus's own {@code SOCKET_CLOSE} handshake (this replies in kind, matching
	 *         libArcus's {@code Closing} state) or by dropping the TCP connection outright (an
	 *         {@link EOFException} mid-header is treated the same as a clean close, rather than
	 *         surfaced as an error — a crashed/killed engine process looks like this)
	 * @throws IOException on a malformed frame (bad header signature/version, or a payload that
	 *         fails to parse as its declared type)
	 */
	Message receive() throws IOException
	{
		while (true)
		{
			int header;
			try
			{
				header = in.readInt();
			}
			catch (SocketTimeoutException e)
			{
				// The plain blocking read below has no timeout of its own — the socket's
				// SO_TIMEOUT (set by the caller) is what turns "peer went silent" into a clean
				// failure here instead of hanging this thread forever (e.g. an empty-object-list
				// Slice, which per this module's CLAUDE.md makes CuraEngine loop waiting for the
				// next Slice with no response at all, not an error).
				throw new IOException("no Arcus data received within the read timeout — CuraEngine appears stuck", e);
			}
			catch (EOFException e)
			{
				return null;
			}

			if (header == ArcusWireProtocol.KEEPALIVE_HEADER)
			{
				continue;
			}

			if (header == ArcusWireProtocol.SOCKET_CLOSE)
			{
				out.writeInt(ArcusWireProtocol.SOCKET_CLOSE);
				out.flush();
				return null;
			}

			if (!ArcusWireProtocol.isValidHeader(header))
			{
				throw new IOException("Arcus header mismatch: 0x" + Integer.toHexString(header));
			}

			int size = in.readInt();
			int type = in.readInt();
			if (size < 0 || size > MAX_FRAME_SIZE)
			{
				throw new IOException("Arcus frame size out of range: " + size + " bytes");
			}
			byte[] data = new byte[size];
			in.readFully(data);

			if (!registry.hasType(type))
			{
				LOGGER.warn("dropping unrecognised Arcus message, type id {} ({} bytes)", type, size);
				continue;
			}

			try
			{
				return registry.parse(type, data);
			}
			catch (InvalidProtocolBufferException e)
			{
				throw new IOException("failed to parse Arcus message of type id " + type, e);
			}
		}
	}

	@Override
	public void close() throws IOException
	{
		socket.close();
	}
}
