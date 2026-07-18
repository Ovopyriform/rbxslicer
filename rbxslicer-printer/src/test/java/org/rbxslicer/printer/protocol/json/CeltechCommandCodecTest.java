package org.rbxslicer.printer.protocol.json;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.protocol.packet.rx.ReelEEPROM0DataResponse;
import org.rbxslicer.printer.protocol.packet.tx.QueryFirmwareVersion;
import org.rbxslicer.printer.protocol.packet.tx.ReadPrinterID;
import org.rbxslicer.printer.protocol.packet.tx.ReadReel0EEPROM;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Verifies the {@code encode} direction of {@link CeltechCommandCodec}, which had no direct test
 * coverage — only exercised indirectly via {@code decode} in {@code PrinterIDResponseTest}.
 *
 * <p>The Root server matches TX commands by the celtech FQCN in the {@code "@class"} property, so
 * getting this wrong silently breaks every outgoing network command.
 */
class CeltechCommandCodecTest
{
	private final CeltechCommandCodec codec = new CeltechCommandCodec();
	private final ObjectMapper plainMapper = new ObjectMapper();

	@Test
	void encode_queryFirmwareVersion_emitsCeltechClassProperty() throws Exception
	{
		String json = codec.encode(new QueryFirmwareVersion());

		JsonNode node = plainMapper.readTree(json);
		assertThat(node.get("@class").asText())
				.isEqualTo("celtech.roboxbase.comms.tx.QueryFirmwareVersion");
	}

	@Test
	void encode_readPrinterID_emitsCeltechClassProperty() throws Exception
	{
		String json = codec.encode(new ReadPrinterID());

		JsonNode node = plainMapper.readTree(json);
		assertThat(node.get("@class").asText())
				.isEqualTo("celtech.roboxbase.comms.tx.ReadPrinterID");
	}

	@Test
	void encode_readReel0EEPROM_emitsCeltechClassProperty() throws Exception
	{
		String json = codec.encode(new ReadReel0EEPROM());

		JsonNode node = plainMapper.readTree(json);
		assertThat(node.get("@class").asText())
				.isEqualTo("celtech.roboxbase.comms.tx.ReadReel0EEPROM");
	}

	@Test
	void decode_reelEEPROM0DataResponse_resolvesCeltechClassProperty() throws Exception
	{
		String json = "{\"@class\":\"celtech.roboxbase.comms.rx.ReelEEPROM0DataResponse\"}";

		assertThat(codec.decode(json)).isInstanceOf(ReelEEPROM0DataResponse.class);
	}
}
