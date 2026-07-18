package org.rbxslicer.printer.protocol.json;

import java.io.IOException;

import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * {@link CommandCodec} for the future rbxslicer native print server
 * ({@link PrinterServerProtocol#NATIVE}).
 *
 * <p>Unlike the original Robox Root server, the native server has no celtech FQCN
 * backward-compatibility constraint. This codec uses clean rbxslicer types without the
 * {@code @class} ABI.
 *
 * <p><b>Status:</b> placeholder. The native server protocol is not yet defined. {@link #decode}
 * throws {@link UnsupportedOperationException} until the protocol spec is available and
 * {@link CeltechPacketRegistry} / response parsing are extended accordingly.
 */
public final class NativeCommandCodec implements CommandCodec
{
	private final ObjectMapper mapper;

	public NativeCommandCodec()
	{
		this(new ObjectMapper());
	}

	public NativeCommandCodec(ObjectMapper mapper)
	{
		this.mapper = mapper;
	}

	/**
	 * Serialises {@code tx} using standard Jackson (no celtech {@code @class} property).
	 */
	@Override
	public String encode(RoboxTxPacket tx) throws IOException
	{
		return mapper.writeValueAsString(tx);
	}

	/**
	 * Not yet implemented — the native server response protocol is not yet defined.
	 *
	 * @throws UnsupportedOperationException always
	 */
	@Override
	public RoboxRxPacket decode(String json) throws IOException
	{
		throw new UnsupportedOperationException(
				"NativeCommandCodec.decode not yet implemented — native server protocol pending");
	}
}
