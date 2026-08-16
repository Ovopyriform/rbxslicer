package org.rbxslicer.curaengine.arcus;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;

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

	private final Socket socket;
	private final DataInputStream in;
	private final DataOutputStream out;
	private final ArcusMessageTypeRegistry registry;

	ArcusConnection(Socket socket, ArcusMessageTypeRegistry registry) throws IOException
	{
		this.socket = socket;
		this.registry = registry;
		this.in = new DataInputStream(socket.getInputStream());
		this.out = new DataOutputStream(socket.getOutputStream());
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
