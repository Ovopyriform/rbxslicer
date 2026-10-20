package org.rbxslicer.printer.network;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * The SSH identity used to log in to a Root server: a private key and its passphrase.
 *
 * <p>This is the single key every Root image accepts — shared by every install, not a per-user
 * secret — carried over unchanged from the legacy app ({@code openautomaker-base}'s
 * {@code SFTPUtils}, which carries the same "look at personal ssh keys rather than one size fits
 * all" TODO) so rbxslicer can reach the same Roots. Because it is shared, it authenticates nothing
 * about the user: it only gets a file onto a Root that is already on their network. Never log
 * either field.
 *
 * <p><b>Legacy-Root compatibility only.</b> This credential scheme exists solely to support existing legacy
 * Root servers. It is not the approach going forward and must not be reused or extended for new transports.
 *
 * @param privateKey the key file's bytes
 * @param passphrase the key's passphrase, as bytes
 */
record RootSshCredentials(byte[] privateKey, byte[] passphrase)
{
	private static final String KEY_RESOURCE = "openautomaker-root.ssh";

	/** The passphrase, split in two as legacy stored it — see {@link #bundledPassphrase()}. */
	private static final int[] PP1 = { 81, 86, 10, 93, 51, 78, 87, 120, 117 };
	private static final int[] PP2 = { -14, 155, 66, 138, 31, 189, 11, 231, 3 };

	/**
	 * The identity legacy shipped: the key bundled beside this class as a resource, and its
	 * passphrase.
	 *
	 * @throws UncheckedIOException if the bundled key resource can't be read
	 */
	static RootSshCredentials bundled()
	{
		try (InputStream in = RootSshCredentials.class.getResourceAsStream(KEY_RESOURCE))
		{
			if (in == null)
				throw new UncheckedIOException(new IOException("Bundled Root SSH key missing: " + KEY_RESOURCE));
			return new RootSshCredentials(in.readAllBytes(), bundledPassphrase().getBytes(StandardCharsets.UTF_8));
		}
		catch (IOException ex)
		{
			throw new UncheckedIOException(ex);
		}
	}

	/**
	 * Legacy's decode, unchanged: even positions are {@code PP1[i] + PP2[i]}, odd positions are
	 * {@code PP2[i] - PP1[i]}.
	 */
	static String bundledPassphrase()
	{
		StringBuilder passphrase = new StringBuilder();
		for (int i = 0; i < PP1.length; ++i)
			passphrase.append((char) ((i % 2) == 0 ? PP1[i] + PP2[i] : PP2[i] - PP1[i]));
		return passphrase.toString();
	}

	@Override
	public String toString()
	{
		return "RootSshCredentials[redacted]";
	}
}
