package org.rbxslicer.printer.network;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.network.discovery.RootBasicAuth;

/**
 * Tests for {@link RootBasicAuth}.
 */
class RootBasicAuthTest
{
	@Test
	void header_encodesMimeBase64ofRootColon()
	{
		String pin = "0000";
		String expected = "Basic " + Base64.getMimeEncoder()
				.encodeToString(("root:" + pin).getBytes(StandardCharsets.UTF_8));

		assertThat(RootBasicAuth.header(pin)).isEqualTo(expected);
	}

	@Test
	void header_startsWithBasicSpace()
	{
		assertThat(RootBasicAuth.header("1234")).startsWith("Basic ");
	}

	@Test
	void header_decodesToRootColonPin()
	{
		String pin = "9876";
		String header = RootBasicAuth.header(pin);
		String encoded = header.substring("Basic ".length());
		String decoded = new String(Base64.getMimeDecoder().decode(encoded), StandardCharsets.UTF_8);

		assertThat(decoded).isEqualTo("root:" + pin);
	}

	@Test
	void header_differentPinsProduceDifferentValues()
	{
		assertThat(RootBasicAuth.header("0000")).isNotEqualTo(RootBasicAuth.header("1111"));
	}
}
