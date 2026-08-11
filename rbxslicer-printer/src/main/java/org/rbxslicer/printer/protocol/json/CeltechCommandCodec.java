package org.rbxslicer.printer.protocol.json;

import java.io.IOException;

import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeInfo.As;
import com.fasterxml.jackson.annotation.JsonTypeInfo.Id;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.json.JsonWriteFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.annotation.JsonTypeIdResolver;

/**
 * {@link CommandCodec} for the original Robox Root server ({@link PrinterServerProtocol#ROOT_LEGACY}).
 *
 * <p>The Root server's Jackson configuration uses JsonTypeInfo with Id.CLASS on both
 * RoboxTxPacket and RoboxRxPacket, emitting the fully-qualified celtech class name
 * (e.g. "celtech.roboxbase.comms.tx.QueryFirmwareVersion") as the "@class" property.
 * rbxslicer must emit and accept exactly those strings to remain wire-compatible.
 *
 * <p>This codec applies the type-info annotations via Jackson {@link ObjectMapper#addMixIn mixins}
 * rather than on the packet base classes, so the binary serial path and any future native-protocol
 * codec are completely unaffected.
 *
 * <p>Non-ASCII characters in the JSON body are escaped (ESCAPE_NON_ASCII enabled), matching
 * the behaviour of the original RemoteClient.writeToPrinter that applied unicode escaping
 * via SystemUtils.jsonEscape before POSTing.
 *
 * @see CeltechPacketRegistry
 * @see CeltechPacketTypeIdResolver
 */
public final class CeltechCommandCodec implements CommandCodec
{
	/** Jackson mixin applied to {@link RoboxTxPacket} — injects celtech {@code @class} on TX. */
	@JsonTypeInfo(use = Id.CUSTOM, include = As.PROPERTY, property = "@class")
	@JsonTypeIdResolver(CeltechPacketTypeIdResolver.class)
	private abstract static class CeltechTxMixin {}

	/** Jackson mixin applied to {@link RoboxRxPacket} — resolves celtech {@code @class} on RX. */
	@JsonTypeInfo(use = Id.CUSTOM, include = As.PROPERTY, property = "@class")
	@JsonTypeIdResolver(CeltechPacketTypeIdResolver.class)
	private abstract static class CeltechRxMixin {}

	private final ObjectMapper mapper;

	/**
	 * Creates a codec with a default {@link ObjectMapper}.
	 */
	public CeltechCommandCodec()
	{
		this(new ObjectMapper());
	}

	/**
	 * Creates a codec using a copy of the supplied {@link ObjectMapper}. The copy is configured
	 * with the celtech mixins and non-ASCII escape; the original mapper is not modified.
	 *
	 * @param base base mapper — injected for testability
	 */
	public CeltechCommandCodec(ObjectMapper base)
	{
		JsonFactory factory = base.getFactory().rebuild()
				.configure(JsonWriteFeature.ESCAPE_NON_ASCII, true)
				.build();

		this.mapper = base.copyWith(factory)
				.addMixIn(RoboxTxPacket.class, CeltechTxMixin.class)
				.addMixIn(RoboxRxPacket.class, CeltechRxMixin.class);
	}

	/**
	 * Serialises {@code tx} to JSON with a {@code @class} property containing the celtech FQCN.
	 *
	 * @param tx the command to encode
	 * @return JSON body to POST to the Root {@code writeData} endpoint
	 * @throws IOException if serialization fails or the packet type has no registry mapping
	 */
	@Override
	public String encode(RoboxTxPacket tx) throws IOException
	{
		return mapper.writeValueAsString(tx);
	}

	/**
	 * Deserialises the Root's JSON response into the matching rbxslicer RX packet type,
	 * resolving the celtech {@code @class} FQCN via {@link CeltechPacketRegistry}.
	 *
	 * @param json the response body from the Root writeData endpoint
	 * @return the parsed RX packet
	 * @throws IOException if the JSON is malformed or the {@code @class} value has no mapping
	 */
	@Override
	public RoboxRxPacket decode(String json) throws IOException
	{
		return mapper.readValue(json, RoboxRxPacket.class);
	}
}
