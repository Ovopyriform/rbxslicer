package org.rbxslicer.printer.network;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.network.discovery.ListCamerasResponse;
import org.rbxslicer.printer.network.discovery.ListPrintersResponse;
import org.rbxslicer.printer.network.discovery.WhoAreYouResponse;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Tests that {@link WhoAreYouResponse}, {@link ListPrintersResponse} and {@link ListCamerasResponse}
 * deserialise correctly
 * from JSON matching the Robox Root API wire format.
 */
class NetworkResponsePojoTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	@Test
	void whoAreYouResponse_parsesAllFields() throws Exception
	{
		String json = """
				{
				  "name": "Workshop Root",
				  "serverVersion": "2.01.00",
				  "serverIP": "192.168.1.5",
				  "printerColours": ["FF8800", "0088FF"],
				  "rootUUID": "abc-123",
				  "upgradeStatus": "none"
				}
				""";

		WhoAreYouResponse r = MAPPER.readValue(json, WhoAreYouResponse.class);

		assertThat(r.getName()).isEqualTo("Workshop Root");
		assertThat(r.getServerVersion()).isEqualTo("2.01.00");
		assertThat(r.getServerIP()).isEqualTo("192.168.1.5");
		assertThat(r.getPrinterColours()).containsExactly("FF8800", "0088FF");
		assertThat(r.getRootUUID()).isEqualTo("abc-123");
		assertThat(r.getUpgradeStatus()).isEqualTo("none");
	}

	@Test
	void whoAreYouResponse_ignoresUnknownFields() throws Exception
	{
		String json = """
				{"name":"Root","serverVersion":"1.0","futureField":"ignored"}
				""";

		WhoAreYouResponse r = MAPPER.readValue(json, WhoAreYouResponse.class);
		assertThat(r.getName()).isEqualTo("Root");
	}

	@Test
	void listPrintersResponse_parsesIds() throws Exception
	{
		String json = """
				{"printerIDs": ["RBX01-sm-1426-RBX-0001-C", "RBX01-dk-1523-RBX-0042-X"]}
				""";

		ListPrintersResponse r = MAPPER.readValue(json, ListPrintersResponse.class);

		assertThat(r.getPrinterIDs()).containsExactly(
				"RBX01-sm-1426-RBX-0001-C",
				"RBX01-dk-1523-RBX-0042-X");
	}

	@Test
	void listPrintersResponse_emptyList() throws Exception
	{
		String json = """
				{"printerIDs": []}
				""";

		ListPrintersResponse r = MAPPER.readValue(json, ListPrintersResponse.class);
		assertThat(r.getPrinterIDs()).isEmpty();
	}

	@Test
	void listCamerasResponse_parsesCameras() throws Exception
	{
		// The shape a legacy Root sends: CameraInfo's four properties, server is @JsonIgnore'd there.
		String json = """
				{"cameras": [{"udevName": "video-by-id-0", "cameraName": "Chamber cam",
				              "cameraNumber": 2, "serverIP": "192.168.1.5"}]}
				""";

		ListCamerasResponse r = MAPPER.readValue(json, ListCamerasResponse.class);

		assertThat(r.getCameras()).hasSize(1);
		assertThat(r.getCameras().get(0).getUdevName()).isEqualTo("video-by-id-0");
		assertThat(r.getCameras().get(0).getCameraName()).isEqualTo("Chamber cam");
		assertThat(r.getCameras().get(0).getCameraNumber()).isEqualTo(2);
		assertThat(r.getCameras().get(0).getServerIP()).isEqualTo("192.168.1.5");
	}

	@Test
	void listCamerasResponse_emptyAndMissingListBothMeanNoCameras() throws Exception
	{
		assertThat(MAPPER.readValue("{\"cameras\": []}", ListCamerasResponse.class).getCameras()).isEmpty();
		assertThat(MAPPER.readValue("{}", ListCamerasResponse.class).getCameras()).isEmpty();
	}
}
