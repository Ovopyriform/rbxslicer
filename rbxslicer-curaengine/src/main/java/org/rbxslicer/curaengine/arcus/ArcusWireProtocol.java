package org.rbxslicer.curaengine.arcus;

import java.nio.charset.StandardCharsets;

import com.google.protobuf.Message;

/**
 * Frame-level constants and the message-type-id hash for the Arcus wire protocol — the
 * protobuf-over-socket protocol CuraEngine speaks in {@code connect} (socket) mode, as
 * implemented by Ultimaker's libArcus ({@code Socket_p.h}) and driven from the engine side by
 * CuraEngine's {@code ArcusCommunication}. See this module's CLAUDE.md "Arcus" section for the
 * full protocol citation.
 *
 * <p>One frame on the wire is, all fields big-endian (network byte order):
 * {@code [u32 header][u32 size][u32 type][size bytes of protobuf payload]}. {@code header} is
 * normally {@link #HEADER}; the peer also uses the all-zero header value as a periodic
 * keep-alive (skip, don't treat as a message) and {@link #SOCKET_CLOSE} as a graceful-close
 * handshake.
 */
public final class ArcusWireProtocol
{
	private ArcusWireProtocol()
	{
	}

	private static final int SIGNATURE = 0x2BAD;
	private static final int VERSION_MAJOR = 1;
	private static final int VERSION_MINOR = 0;

	/** The header value every real (non-keepalive, non-close) frame carries. */
	public static final int HEADER = (SIGNATURE << 16) | (VERSION_MAJOR << 8) | VERSION_MINOR;

	/** A frame whose header is all zero bits is a keep-alive — no size/type/data follow it. */
	public static final int KEEPALIVE_HEADER = 0;

	/** Sent in place of a header to request/acknowledge a graceful close of the connection. */
	public static final int SOCKET_CLOSE = 0xf0f0f0f0;

	/**
	 * @param header a frame's raw header word
	 * @return true if {@code header} is {@link #HEADER}'s signature/version, false for anything
	 *         else (including {@link #KEEPALIVE_HEADER}/{@link #SOCKET_CLOSE}, which callers
	 *         must check for separately before calling this)
	 */
	public static boolean isValidHeader(int header)
	{
		int signature = (header >>> 16) & 0xffff;
		int major = (header >>> 8) & 0xff;
		int minor = header & 0xff;
		return signature == SIGNATURE && major == VERSION_MAJOR && minor == VERSION_MINOR;
	}

	/**
	 * The wire type id for a protobuf message full name — libArcus's {@code MessageTypeStore}
	 * hashes the fully-qualified protobuf type name (e.g. {@code "cura.proto.Slice"}) with FNV-1a
	 * (32-bit, offset basis {@code 2166136261}, prime {@code 16777619}) rather than using a
	 * registration-order index; this must match that algorithm exactly bit-for-bit or every
	 * message this side sends is unrecognisable to the engine (and vice versa).
	 *
	 * @param protoFullName fully-qualified protobuf type name, e.g. {@code "cura.proto.Slice"}
	 * @return the wire type id
	 */
	public static int typeId(String protoFullName)
	{
		byte[] bytes = protoFullName.getBytes(StandardCharsets.UTF_8);
		int hash = 0x811c9dc5; // 2166136261 as a 32-bit signed int
		for (byte b : bytes)
		{
			hash ^= (b & 0xff);
			hash *= 0x01000193; // 16777619
		}
		return hash;
	}

	/**
	 * @param message a protobuf message
	 * @return the wire type id this message would be sent/received under
	 */
	public static int typeIdFor(Message message)
	{
		return typeId(message.getDescriptorForType().getFullName());
	}
}
