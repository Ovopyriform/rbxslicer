package org.rbxslicer.curaengine.arcus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import cura.proto.Cura;

/**
 * Exercises {@link ArcusConnection} over a real loopback TCP pair — the frame codec is small
 * enough, and TCP-over-loopback fast/reliable enough, that a real socket is simpler and more
 * honest here than mocking {@code InputStream}/{@code OutputStream}.
 */
class ArcusConnectionTest
{
	private ServerSocket serverSocket;

	@AfterEach
	void closeServer() throws IOException
	{
		if (serverSocket != null && !serverSocket.isClosed())
		{
			serverSocket.close();
		}
	}

	@Test
	void sendThenReceiveRoundTripsARealMessage() throws Exception
	{
		serverSocket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());

		try (Socket client = new Socket(InetAddress.getLoopbackAddress(), serverSocket.getLocalPort());
				Socket server = serverSocket.accept())
		{
			@SuppressWarnings("resource")
			ArcusConnection sender = new ArcusConnection(client, new ArcusMessageTypeRegistry());
			@SuppressWarnings("resource")
			ArcusConnection receiver = new ArcusConnection(server, new ArcusMessageTypeRegistry());

			sender.send(Cura.Progress.newBuilder().setAmount(0.75f).build());

			assertThat(receiver.receive()).isEqualTo(Cura.Progress.newBuilder().setAmount(0.75f).build());
		}
	}

	@Test
	void receiveSkipsKeepaliveFramesAndReturnsTheNextRealMessage() throws Exception
	{
		serverSocket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());

		try (Socket client = new Socket(InetAddress.getLoopbackAddress(), serverSocket.getLocalPort());
				Socket server = serverSocket.accept())
		{
			DataOutputStream rawOut = new DataOutputStream(client.getOutputStream());
			rawOut.writeInt(ArcusWireProtocol.KEEPALIVE_HEADER); // a bare keep-alive, no size/type/data
			rawOut.flush();

			@SuppressWarnings("resource")
			ArcusConnection sender = new ArcusConnection(client, new ArcusMessageTypeRegistry());
			sender.send(Cura.SlicingFinished.newBuilder().build());

			@SuppressWarnings("resource")
			ArcusConnection receiver = new ArcusConnection(server, new ArcusMessageTypeRegistry());
			assertThat(receiver.receive()).isEqualTo(Cura.SlicingFinished.newBuilder().build());
		}
	}

	@Test
	void receiveReturnsNullAndAcknowledgesAGracefulSocketClose() throws Exception
	{
		serverSocket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());

		try (Socket client = new Socket(InetAddress.getLoopbackAddress(), serverSocket.getLocalPort());
				Socket server = serverSocket.accept())
		{
			DataOutputStream rawOut = new DataOutputStream(client.getOutputStream());
			rawOut.writeInt(ArcusWireProtocol.SOCKET_CLOSE);
			rawOut.flush();

			@SuppressWarnings("resource")
			ArcusConnection receiver = new ArcusConnection(server, new ArcusMessageTypeRegistry());
			assertThat(receiver.receive()).isNull();

			// receiver must have echoed SOCKET_CLOSE back, per the Arcus close handshake
			java.io.DataInputStream rawIn = new java.io.DataInputStream(client.getInputStream());
			assertThat(rawIn.readInt()).isEqualTo(ArcusWireProtocol.SOCKET_CLOSE);
		}
	}

	@Test
	void receiveReturnsNullOnAnAbruptDisconnect() throws Exception
	{
		serverSocket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());

		try (Socket client = new Socket(InetAddress.getLoopbackAddress(), serverSocket.getLocalPort());
				Socket server = serverSocket.accept())
		{
			@SuppressWarnings("resource")
			ArcusConnection receiver = new ArcusConnection(server, new ArcusMessageTypeRegistry());
			client.close();

			assertThat(receiver.receive()).isNull();
		}
	}

	@Test
	void receiveRejectsAFrameWithTheWrongSignatureOrVersion() throws Exception
	{
		serverSocket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());

		try (Socket client = new Socket(InetAddress.getLoopbackAddress(), serverSocket.getLocalPort());
				Socket server = serverSocket.accept())
		{
			DataOutputStream rawOut = new DataOutputStream(client.getOutputStream());
			rawOut.writeInt(0xDEADBEEF);
			rawOut.flush();

			@SuppressWarnings("resource")
			ArcusConnection receiver = new ArcusConnection(server, new ArcusMessageTypeRegistry());
			assertThatThrownBy(receiver::receive).isInstanceOf(IOException.class).hasMessageContaining("header mismatch");
		}
	}
}
