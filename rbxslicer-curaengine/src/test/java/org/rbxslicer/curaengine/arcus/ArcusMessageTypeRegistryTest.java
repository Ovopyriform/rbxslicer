package org.rbxslicer.curaengine.arcus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import cura.proto.Cura;

class ArcusMessageTypeRegistryTest
{
	private final ArcusMessageTypeRegistry registry = new ArcusMessageTypeRegistry();

	@Test
	void hasTypeIsTrueForEveryMessageArcusCommunicationRegistersOnTheEngineSide()
	{
		assertThat(registry.hasType(ArcusWireProtocol.typeId("cura.proto.Slice"))).isTrue();
		assertThat(registry.hasType(ArcusWireProtocol.typeId("cura.proto.Layer"))).isTrue();
		assertThat(registry.hasType(ArcusWireProtocol.typeId("cura.proto.LayerOptimized"))).isTrue();
		assertThat(registry.hasType(ArcusWireProtocol.typeId("cura.proto.Progress"))).isTrue();
		assertThat(registry.hasType(ArcusWireProtocol.typeId("cura.proto.GCodeLayer"))).isTrue();
		assertThat(registry.hasType(ArcusWireProtocol.typeId("cura.proto.PrintTimeMaterialEstimates"))).isTrue();
		assertThat(registry.hasType(ArcusWireProtocol.typeId("cura.proto.SettingList"))).isTrue();
		assertThat(registry.hasType(ArcusWireProtocol.typeId("cura.proto.InitialExtruder"))).isTrue();
		assertThat(registry.hasType(ArcusWireProtocol.typeId("cura.proto.SlicingFinished"))).isTrue();
		assertThat(registry.hasType(ArcusWireProtocol.typeId("cura.proto.SettingExtruder"))).isTrue();
		assertThat(registry.hasType(ArcusWireProtocol.typeId("cura.proto.SliceUUID"))).isTrue();
	}

	@Test
	void hasTypeIsFalseForAnUnregisteredId()
	{
		assertThat(registry.hasType(ArcusWireProtocol.typeId("cura.proto.NotARealMessage"))).isFalse();
	}

	@Test
	void parseRoundTripsARealMessageThroughItsRegisteredParser() throws Exception
	{
		Cura.Progress original = Cura.Progress.newBuilder().setAmount(0.42f).build();
		int typeId = ArcusWireProtocol.typeIdFor(original);

		Cura.Progress parsed = (Cura.Progress) registry.parse(typeId, original.toByteArray());

		assertThat(parsed.getAmount()).isEqualTo(0.42f);
	}

	@Test
	void parseRejectsAnUnregisteredTypeIdRatherThanGuessing()
	{
		int unregistered = ArcusWireProtocol.typeId("cura.proto.NotARealMessage");

		assertThatThrownBy(() -> registry.parse(unregistered, new byte[0]))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining(String.valueOf(unregistered));
	}
}
