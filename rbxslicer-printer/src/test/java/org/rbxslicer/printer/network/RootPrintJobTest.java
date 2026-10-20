package org.rbxslicer.printer.network;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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
import org.rbxslicer.printer.manager.PrinterConnectionException;
import org.rbxslicer.printer.network.discovery.DiscoveredServer;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.network.discovery.RootBasicAuth;
import org.rbxslicer.printer.network.discovery.RootHttpClient;
import org.rbxslicer.printer.protocol.json.CeltechCommandCodec;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.KeyPair;

/**
 * What {@link NetworkPrinterConnection} sends a Root to run a print job, against a stub Root that
 * records raw HTTP requests; and the SFTP side's remote paths and bundled SSH identity. The SFTP
 * transfer itself is only exercised manually against a real Root.
 */
class RootPrintJobTest
{
	private static final String PRINTER_ID = "RBX01-sm-1426-RBX-0001-C";
	private static final String PIN = "1111";
	private static final String JOB_ID = "1234567890123456";

	private StubRoot root;
	private NetworkPrinterConnection connection;

	@BeforeEach
	void setUp() throws IOException
	{
		root = new StubRoot();
		connection = connectionTo(root.port());
	}

	@AfterEach
	void tearDown() throws IOException
	{
		root.close();
	}

	private static NetworkPrinterConnection connectionTo(int port)
	{
		RegisteredServer server = mock(RegisteredServer.class);
		when(server.getDiscoveredRoot()).thenReturn(new DiscoveredServer("127.0.0.1", "Test Root", "2.01.00", "uuid-1", 1, ""));
		when(server.getPin()).thenReturn(PIN);
		RootHttpClient client = new RootHttpClient(() -> "127.0.0.1", port, new ObjectMapper());
		return new NetworkPrinterConnection(server, PRINTER_ID, new CeltechCommandCodec(), client, null);
	}

	// -------------------------------------------------------------------------
	// Root HTTP endpoints
	// -------------------------------------------------------------------------

	@Test
	void startPrintJob_postsTheBareJobIdToPrintJob_withBasicAuth() throws Exception
	{
		connection.startPrintJob(JOB_ID);

		StubRoot.Request request = root.onlyRequest();
		assertThat(request.line()).isEqualTo("POST /api/" + PRINTER_ID + "/remoteControl/printJob HTTP/1.1");
		assertThat(request.body()).isEqualTo(JOB_ID);   // not JSON-quoted
		assertThat(request.header("authorization")).isEqualTo(RootBasicAuth.header(PIN));
		assertThat(request.header("content-type")).isEqualTo("application/json");
	}

	@Test
	void cancelPrint_postsTheSafetyFlagAsAQuotedBoolean() throws Exception
	{
		connection.cancelPrint(true);

		StubRoot.Request request = root.onlyRequest();
		assertThat(request.line()).isEqualTo("POST /api/" + PRINTER_ID + "/remoteControl/cancel/ HTTP/1.1");
		assertThat(request.body()).isEqualTo("\"true\"");   // Root only accepts it quoted
	}

	@Test
	void sendStatistics_postsToSendStatistics_escapingNonAsciiAsJsonUnicodeEscapes() throws Exception
	{
		connection.sendStatistics("{\"projectName\":\"Caf" + (char) 0xE9 + "\"}");

		StubRoot.Request request = root.onlyRequest();
		assertThat(request.line()).isEqualTo("POST /api/" + PRINTER_ID + "/printerControl/sendStatistics HTTP/1.1");
		assertThat(request.body()).isEqualTo("{\"projectName\":\"Caf" + "\\" + "u00e9\"}");
		assertThat(request.body().chars()).allMatch(c -> c <= 0x7F);
	}

	@Test
	void aRootThatRefuses_isAPrinterConnectionException() throws Exception
	{
		root.status = 500;

		assertThatThrownBy(() -> connection.startPrintJob(JOB_ID))
				.isInstanceOf(PrinterConnectionException.class).hasMessageContaining("refused");
	}

	@Test
	void aRootThatCannotBeReached_isAPrinterConnectionException() throws Exception
	{
		int deadPort;
		try (ServerSocket closed = new ServerSocket(0, 1, InetAddress.getLoopbackAddress()))
		{
			deadPort = closed.getLocalPort();
		}
		NetworkPrinterConnection unreachable = connectionTo(deadPort);

		assertThatThrownBy(() -> unreachable.cancelPrint(true))
				.isInstanceOf(PrinterConnectionException.class).hasMessageContaining("unreachable");
	}

	// -------------------------------------------------------------------------
	// SFTP side
	// -------------------------------------------------------------------------

	@Test
	void theRootLooksAJobUpByItsFolderAndItsRoboxGcodeFileName()
	{
		assertThat(RootSftpUploader.remoteJobDirectory(JOB_ID))
				.isEqualTo("/home/pi/CEL Root/PrintJobs/" + JOB_ID);
		assertThat(RootSftpUploader.remoteGCodePath(JOB_ID))
				.isEqualTo("/home/pi/CEL Root/PrintJobs/" + JOB_ID + "/" + JOB_ID + "_robox.gcode");
	}

	// JSch sends a session's algorithm list verbatim: "+ssh-rsa" went to the Root as an algorithm named
	// "+ssh-rsa" and negotiation failed even though the Root offered rsa-sha2-512.
	@Test
	void legacyRsaIsAppendedToJschsDefaultsNotSentAsAPlusPrefix()
	{
		String defaults = com.jcraft.jsch.JSch.getConfig("server_host_key");

		String proposal = RootSftpUploader.withLegacyRsa(defaults);

		assertThat(proposal).startsWith(defaults).endsWith(",ssh-rsa").doesNotContain("+");
		assertThat(proposal.split(",")).contains("rsa-sha2-512", "rsa-sha2-256", "ssh-rsa");
		assertThat(RootSftpUploader.withLegacyRsa(proposal)).isEqualTo(proposal);
	}

	// JSch's addIdentity doesn't check the passphrase until authentication, so decrypt the key directly.
	@Test
	void theBundledPassphraseDecryptsTheBundledKey() throws Exception
	{
		RootSshCredentials bundled = RootSshCredentials.bundled();

		KeyPair key = KeyPair.load(new JSch(), bundled.privateKey(), null);

		assertThat(key.isEncrypted()).isTrue();
		assertThat(key.decrypt(bundled.passphrase())).isTrue();
	}

	@Test
	void aWrongPassphraseDoesNotDecryptTheBundledKey() throws Exception
	{
		KeyPair key = KeyPair.load(new JSch(), RootSshCredentials.bundled().privateKey(), null);

		assertThat(key.decrypt("not the passphrase".getBytes(StandardCharsets.UTF_8))).isFalse();
	}

	@Test
	void credentialsNeverPrintTheirSecrets()
	{
		assertThat(RootSshCredentials.bundled().toString()).doesNotContain(RootSshCredentials.bundledPassphrase());
	}

	// -------------------------------------------------------------------------
	// A minimal HTTP/1.1 server that records requests and answers an empty body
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
		volatile int status = 200;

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

			client.getOutputStream().write(("HTTP/1.1 " + status + " Stub\r\nContent-Length: 0\r\n"
					+ "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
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
