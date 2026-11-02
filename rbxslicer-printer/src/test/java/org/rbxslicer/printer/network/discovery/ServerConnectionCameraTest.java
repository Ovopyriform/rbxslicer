package org.rbxslicer.printer.network.discovery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * {@link ServerConnection}'s two camera calls against a stub Root: what it asks for, and what it
 * does with the answer. The stub is a real socket server, so the wire format (path, Basic auth,
 * JSON body, binary response) is what is being pinned, not a mock of {@link RootHttpClient}.
 */
class ServerConnectionCameraTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private static final CameraInfo CAMERA = new CameraInfo("video-by-id-0", "Chamber cam", 2, "192.168.1.5");

	private StubRoot root;
	private ServerConnection connection;

	@BeforeEach
	void setUp() throws IOException
	{
		root = new StubRoot();
		connection = new ServerConnection("127.0.0.1", root.port(), "1111", MAPPER);
	}

	@AfterEach
	void tearDown() throws IOException
	{
		root.close();
	}

	// -------------------------------------------------------------------------
	// listCameras
	// -------------------------------------------------------------------------

	@Test
	void listCameras_asksListCamerasWithBasicAuth_andParsesTheAnswer()
	{
		root.answer(200, """
				{"cameras": [{"udevName": "video-by-id-0", "cameraName": "Chamber cam",
				              "cameraNumber": 2, "serverIP": "192.168.1.5"}]}
				""".getBytes(StandardCharsets.UTF_8));

		List<CameraInfo> cameras = connection.listCameras();

		assertThat(cameras).hasSize(1);
		assertThat(cameras.get(0).getUdevName()).isEqualTo("video-by-id-0");
		assertThat(cameras.get(0).getCameraNumber()).isEqualTo(2);
		StubRoot.Request request = root.onlyRequest();
		assertThat(request.line()).startsWith("GET /api/discovery/listCameras ");
		// root:1111
		assertThat(request.header("authorization")).isEqualTo("Basic cm9vdDoxMTEx");
	}

	@Test
	void listCameras_aRootThatRefusesIsNoCameras_notAnError()
	{
		// A Root that predates the endpoint, or a wrong PIN: the camera is an extra and must never
		// stop the Root connecting.
		root.answer(500, new byte[0]);

		assertThat(connection.listCameras()).isEmpty();
	}

	@Test
	void listCameras_anUnreachableRootIsNoCameras_notAnError() throws IOException
	{
		root.close();

		assertThat(connection.listCameras()).isEmpty();
	}

	// -------------------------------------------------------------------------
	// takeSnapshot
	// -------------------------------------------------------------------------

	@Test
	void takeSnapshot_postsTheCameraWithA1080pProfile_andReturnsTheBytesUntouched() throws Exception
	{
		// Not valid UTF-8: proves the image is carried as bytes, never through a String.
		byte[] jpeg = { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, (byte) 0x80, (byte) 0xFE };
		root.answer(200, jpeg);

		byte[] image = connection.takeSnapshot(CAMERA, 1920, 1080);

		assertThat(image).isEqualTo(jpeg);
		StubRoot.Request request = root.onlyRequest();
		// The path number must equal camera.cameraNumber or the Root answers 500.
		assertThat(request.line()).startsWith("POST /api/cameraControl/2/snapshot ");
		assertThat(request.header("authorization")).isEqualTo("Basic cm9vdDoxMTEx");
		assertThat(request.header("content-type")).isEqualTo("application/json");

		JsonNode body = MAPPER.readTree(request.body());
		assertThat(body.at("/profile/captureWidth").asInt()).isEqualTo(1920);
		assertThat(body.at("/profile/captureHeight").asInt()).isEqualTo(1080);
		// The Root calls controlSettings.forEach(...) with no null check, so it must be present
		// and an object — an absent one would 500 every snapshot.
		assertThat(body.at("/profile/controlSettings").isObject()).isTrue();
		assertThat(body.at("/profile/controlSettings").size()).isZero();
		// No light/move side effects on a snapshot.
		assertThat(body.at("/profile/headLightOff").asBoolean()).isFalse();
		assertThat(body.at("/profile/ambientLightOff").asBoolean()).isFalse();
		assertThat(body.at("/profile/moveBeforeCapture").asBoolean()).isFalse();
		// The camera goes back exactly as the Root listed it.
		assertThat(body.at("/camera/udevName").asText()).isEqualTo("video-by-id-0");
		assertThat(body.at("/camera/cameraName").asText()).isEqualTo("Chamber cam");
		assertThat(body.at("/camera/cameraNumber").asInt()).isEqualTo(2);
		assertThat(body.at("/camera/serverIP").asText()).isEqualTo("192.168.1.5");
	}

	@Test
	void takeSnapshot_aRefusalIsAnIOException()
	{
		// The Root answers a bare 500 for a wrong camera number, an unplugged camera, a failed
		// script and a non-Linux host alike.
		root.answer(500, new byte[0]);

		assertThatThrownBy(() -> connection.takeSnapshot(CAMERA, 1920, 1080))
				.isInstanceOf(IOException.class)
				.hasMessageContaining("camera 2");
	}

	@Test
	void takeSnapshot_anEmptyBodyIsAnIOException_notAZeroByteImage()
	{
		root.answer(200, new byte[0]);

		assertThatThrownBy(() -> connection.takeSnapshot(CAMERA, 1920, 1080))
				.isInstanceOf(IOException.class);
	}

	// -------------------------------------------------------------------------
	// A minimal HTTP/1.1 server that records requests and answers a configured status + body
	// -------------------------------------------------------------------------

	private static final class StubRoot implements AutoCloseable
	{
		record Request(String line, Map<String, String> headers, String body)
		{
			String header(String name)
			{
				return headers.get(name);
			}
		}

		private final ServerSocket socket = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
		private final List<Request> requests = new CopyOnWriteArrayList<>();
		private volatile int status = 200;
		private volatile byte[] responseBody = new byte[0];

		StubRoot() throws IOException
		{
			Thread thread = new Thread(this::serve, "stub-root");
			thread.setDaemon(true);
			thread.start();
		}

		int port()
		{
			return socket.getLocalPort();
		}

		void answer(int status, byte[] body)
		{
			this.status = status;
			this.responseBody = body;
		}

		Request onlyRequest()
		{
			assertThat(requests).hasSize(1);
			return requests.get(0);
		}

		private void serve()
		{
			while (!socket.isClosed())
			{
				try (Socket client = socket.accept())
				{
					handle(client);
				}
				catch (IOException ex)
				{
					if (socket.isClosed())
						return;
				}
			}
		}

		private void handle(Socket client) throws IOException
		{
			InputStream in = client.getInputStream();
			String requestLine = readLine(in);
			Map<String, String> headers = new HashMap<>();
			for (String line = readLine(in); !line.isEmpty(); line = readLine(in))
			{
				int colon = line.indexOf(':');
				headers.put(line.substring(0, colon).trim().toLowerCase(), line.substring(colon + 1).trim());
			}
			byte[] body = in.readNBytes(Integer.parseInt(headers.getOrDefault("content-length", "0")));
			requests.add(new Request(requestLine, headers, new String(body, StandardCharsets.UTF_8)));

			byte[] payload = responseBody;
			client.getOutputStream().write(("HTTP/1.1 " + status + " Stub\r\nContent-Length: " + payload.length
					+ "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
			client.getOutputStream().write(payload);
			client.getOutputStream().flush();
		}

		private static String readLine(InputStream in) throws IOException
		{
			StringBuilder line = new StringBuilder();
			for (int b = in.read(); b != -1 && b != '\n'; b = in.read())
				if (b != '\r')
					line.append((char) b);
			return line.toString();
		}

		@Override
		public void close() throws IOException
		{
			socket.close();
		}
	}
}
