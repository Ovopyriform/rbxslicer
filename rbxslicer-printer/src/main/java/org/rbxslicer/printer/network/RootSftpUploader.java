package org.rbxslicer.printer.network;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.manager.PrinterConnectionException;

import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.SftpException;
import com.jcraft.jsch.SftpProgressMonitor;

/**
 * Copies a print job's gcode onto a Root server over SFTP — how legacy handed a network printer
 * its job (see {@code openautomaker-base}'s {@code SFTPUtils}/{@code TransferGCodeToPrinterTask}).
 * The Root then prints it itself once told to via {@code remoteControl/printJob}.
 *
 * <p>The Root is a Raspberry Pi: SSH on port 22 as {@code pi}, key-authenticated with the key
 * {@link RootSshCredentials#bundled()} supplies, into the spool {@link #SPOOL_DIRECTORY} — the same
 * directory the Root's own {@code PrintJobsPath} preference resolves to. The host key is not
 * verified (legacy set {@code StrictHostKeyChecking=no}: a Root has no stable, published host key
 * to pin, and is on the user's own network).
 *
 * <p><b>Legacy-Root compatibility only.</b> The shared key, the unverified host key and the SFTP-to-a-Pi
 * hand-off exist solely to talk to existing legacy Root servers. This is not the approach going forward;
 * do not build new transport or security on it.
 *
 * <p>Blocking; run on a worker thread.
 */
final class RootSftpUploader
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** The Root's job spool — legacy {@code BaseConfiguration}'s remote print-jobs path. */
	static final String SPOOL_DIRECTORY = "/home/pi/CEL Root/PrintJobs";

	static final String USER = "pi";
	static final int PORT = 22;
	private static final int CONNECT_TIMEOUT_MS = 10_000;
	private static final String LEGACY_RSA = "ssh-rsa";

	private final RootSshCredentials credentials;

	RootSftpUploader(RootSshCredentials credentials)
	{
		this.credentials = credentials;
	}

	/** The directory on the Root a job's files live in: {@code <spool>/<jobId>}. */
	static String remoteJobDirectory(String jobId)
	{
		return SPOOL_DIRECTORY + "/" + jobId;
	}

	/**
	 * The post-processed gcode's path on the Root. The name matters: the Root looks a job up by
	 * {@code <jobId>/<jobId>_robox.gcode}.
	 */
	static String remoteGCodePath(String jobId)
	{
		return remoteJobDirectory(jobId) + "/" + jobId + "_robox.gcode";
	}

	/**
	 * Uploads {@code gcodeFile} as {@link #remoteGCodePath} on the Root at {@code host}.
	 *
	 * @param host             the Root's address
	 * @param jobId            the 16-character job id
	 * @param gcodeFile        the local post-processed gcode
	 * @param bytesTransferred receives the cumulative bytes sent
	 * @param cancelled        polled as bytes move; once {@code true} the upload stops
	 * @throws PrinterConnectionException if the login, the transfer or the cancel check fails
	 */
	void upload(String host, String jobId, Path gcodeFile, LongConsumer bytesTransferred,
			BooleanSupplier cancelled) throws PrinterConnectionException
	{
		Session session = null;
		ChannelSftp sftp = null;
		try
		{
			long size = Files.size(gcodeFile);
			session = openSession(host);
			sftp = (ChannelSftp) session.openChannel("sftp");
			sftp.connect(CONNECT_TIMEOUT_MS);

			makeDirectories(sftp, remoteJobDirectory(jobId));
			LOGGER.info("Uploading {} ({} bytes) to {}:{}", gcodeFile.getFileName(), size, host, remoteGCodePath(jobId));
			sftp.put(gcodeFile.toString(), remoteGCodePath(jobId), new ProgressMonitor(bytesTransferred, cancelled));
		}
		catch (SftpException | JSchException | java.io.IOException ex)
		{
			if (cancelled.getAsBoolean())
				throw new PrinterConnectionException("Upload of job " + jobId + " cancelled", ex);
			throw new PrinterConnectionException(
					"Could not upload job " + jobId + " to Root at " + host + ": " + ex.getMessage(), ex);
		}
		finally
		{
			if (sftp != null)
				sftp.disconnect();
			if (session != null)
				session.disconnect();
		}
	}

	private Session openSession(String host) throws JSchException
	{
		JSch jsch = new JSch();
		jsch.addIdentity("rbxslicer-root", credentials.privateKey(), null, credentials.passphrase());

		Session session = jsch.getSession(USER, host, PORT);
		session.setConfig("StrictHostKeyChecking", "no");
		// A Root's sshd can be old enough to offer only SHA-1 RSA, which current JSch turns off by default.
		session.setConfig("server_host_key", withLegacyRsa(JSch.getConfig("server_host_key")));
		session.setConfig("PubkeyAcceptedAlgorithms", withLegacyRsa(JSch.getConfig("PubkeyAcceptedAlgorithms")));
		session.connect(CONNECT_TIMEOUT_MS);
		return session;
	}

	/**
	 * {@code defaults} with {@code ssh-rsa} appended. JSch takes a session's algorithm list verbatim:
	 * OpenSSH's {@code +alg} append syntax is not expanded and is sent to the server as an algorithm named
	 * {@code "+ssh-rsa"}, which no server offers.
	 */
	static String withLegacyRsa(String defaults)
	{
		if (defaults == null || defaults.isEmpty())
			return LEGACY_RSA;
		if (defaults.contains(LEGACY_RSA))
			return defaults;
		return defaults + "," + LEGACY_RSA;
	}

	/** {@code mkdir -p}: creates each missing component of {@code directory}. */
	private static void makeDirectories(ChannelSftp sftp, String directory) throws SftpException
	{
		StringBuilder built = new StringBuilder();
		for (String part : directory.split("/"))
		{
			if (part.isEmpty())
				continue;
			built.append('/').append(part);
			try
			{
				sftp.stat(built.toString());
			}
			catch (SftpException missing)
			{
				sftp.mkdir(built.toString());
			}
		}
	}

	/** Bridges JSch's progress callback to a byte counter and a cancel check. */
	private static final class ProgressMonitor implements SftpProgressMonitor
	{
		private final LongConsumer bytesTransferred;
		private final BooleanSupplier cancelled;
		private long total;

		ProgressMonitor(LongConsumer bytesTransferred, BooleanSupplier cancelled)
		{
			this.bytesTransferred = bytesTransferred;
			this.cancelled = cancelled;
		}

		@Override
		public void init(int op, String src, String dest, long max)
		{
		}

		@Override
		public boolean count(long count)
		{
			total += count;
			bytesTransferred.accept(total);
			return !cancelled.getAsBoolean();
		}

		@Override
		public void end()
		{
		}
	}
}
