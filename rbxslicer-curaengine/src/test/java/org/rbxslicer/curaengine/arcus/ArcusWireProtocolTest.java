package org.rbxslicer.curaengine.arcus;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import cura.proto.Cura;

/**
 * Pins {@link ArcusWireProtocol#typeId} against FNV-1a values computed independently (Python, not
 * copied from this class) for real Cura.proto type names — the one place a transcription mistake
 * in the hash algorithm would silently make every message unrecognisable to a real CuraEngine
 * while still passing any test that only round-trips through this same code.
 */
class ArcusWireProtocolTest
{
	@Test
	void typeIdMatchesIndependentlyComputedFnv1aHashes()
	{
		assertThat(ArcusWireProtocol.typeId("cura.proto.Slice")).isEqualTo(-383780444);
		assertThat(ArcusWireProtocol.typeId("cura.proto.Progress")).isEqualTo(-604679703);
		assertThat(ArcusWireProtocol.typeId("cura.proto.GCodeLayer")).isEqualTo(1928610119);
		assertThat(ArcusWireProtocol.typeId("cura.proto.SlicingFinished")).isEqualTo(-1847235599);
	}

	@Test
	void typeIdForUsesTheMessageSFullyQualifiedProtoName()
	{
		Cura.Progress progress = Cura.Progress.newBuilder().build();

		assertThat(ArcusWireProtocol.typeIdFor(progress)).isEqualTo(ArcusWireProtocol.typeId("cura.proto.Progress"));
	}

	@Test
	void isValidHeaderAcceptsOnlyTheRealSignatureAndVersion()
	{
		assertThat(ArcusWireProtocol.isValidHeader(ArcusWireProtocol.HEADER)).isTrue();
		assertThat(ArcusWireProtocol.isValidHeader(ArcusWireProtocol.KEEPALIVE_HEADER)).isFalse();
		assertThat(ArcusWireProtocol.isValidHeader(ArcusWireProtocol.SOCKET_CLOSE)).isFalse();
		assertThat(ArcusWireProtocol.isValidHeader(0xDEADBEEF)).isFalse();
	}
}
