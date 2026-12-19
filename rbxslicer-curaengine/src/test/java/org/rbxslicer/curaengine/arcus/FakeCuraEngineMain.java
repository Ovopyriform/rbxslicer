package org.rbxslicer.curaengine.arcus;

import java.net.Socket;

import com.google.protobuf.ByteString;
import com.google.protobuf.Message;

import cura.proto.Cura;

/**
 * A stand-in for a real {@code CuraEngine connect <host:port>} process, used only by
 * {@link ArcusClientTest}. Speaks just enough real Arcus wire protocol (via the very classes
 * under test) to prove {@link ArcusClient}'s process-spawn/listen/accept/send/receive plumbing
 * end to end, without needing a native CuraEngine binary or a fully resolved ~700-setting
 * profile (see this module's CLAUDE.md "Arcus" section for why the real engine needs one and this
 * fake doesn't).
 *
 * <p>Launched as a real child process (see {@link ArcusClientTest}'s wrapper script) — this class
 * only ever runs in that child JVM, never called directly from test code.
 */
public final class FakeCuraEngineMain
{
	private FakeCuraEngineMain()
	{
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length != 2 || !"connect".equals(args[0]))
		{
			System.err.println("usage: FakeCuraEngineMain connect <host:port>");
			System.exit(2);
			return;
		}

		String[] hostPort = args[1].split(":", 2);
		try (Socket socket = new Socket(hostPort[0], Integer.parseInt(hostPort[1]));
				ArcusConnection connection = new ArcusConnection(socket, new ArcusMessageTypeRegistry()))
		{
			Message received = connection.receive();
			if (!(received instanceof Cura.Slice))
			{
				System.err.println("expected a Slice message, got " + received);
				System.exit(3);
				return;
			}

			connection.send(Cura.Progress.newBuilder().setAmount(0.5f).build());
			connection.send(Cura.PrintTimeMaterialEstimates.newBuilder().setTimeInsetX(12.5f).build());
			connection.send(Cura.InitialExtruder.newBuilder().setExtruderNr(0).build());
			connection.send(Cura.GCodeLayer.newBuilder().setData(ByteString.copyFromUtf8("; header\n")).build());
			connection.send(Cura.GCodeLayer.newBuilder().setData(ByteString.copyFromUtf8("G28\n")).build());
			connection.send(Cura.SlicingFinished.newBuilder().build());
		}
	}
}
