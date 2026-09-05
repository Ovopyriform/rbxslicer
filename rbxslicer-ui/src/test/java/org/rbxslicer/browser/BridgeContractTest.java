package org.rbxslicer.browser;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards Rule B-7/TE-4: {@link BridgeContract} (Java) and {@code bridge-contract.js} (JS) must
 * define the same {@code VERSION} and the same set of command names, or the two sides silently
 * drift — a UI calling a command Java no longer handles, or vice versa.
 *
 * <p>Reflects over {@code BridgeContract}'s own {@code public static final String CMD_*}
 * fields rather than hand-maintaining a second list here, so a new command constant is
 * automatically included in the comparison.
 */
class BridgeContractTest
{
	private static final Pattern JS_VERSION =
		Pattern.compile("export const BRIDGE_VERSION = (\\d+);");
	private static final Pattern JS_COMMAND =
		Pattern.compile("export const (CMD_\\w+) = '([^']+)';");

	@Test
	void javaAndJsAgreeOnVersionAndCommandNames() throws IOException
	{
		String js = Files.readString(bridgeContractJs());

		Matcher versionMatcher = JS_VERSION.matcher(js);
		assertThat(versionMatcher.find())
			.as("bridge-contract.js must declare BRIDGE_VERSION")
			.isTrue();
		int jsVersion = Integer.parseInt(versionMatcher.group(1));

		assertThat(jsVersion)
			.as("BridgeContract.VERSION (Java) vs BRIDGE_VERSION (JS) — Rule B-7: bump both together")
			.isEqualTo(BridgeContract.VERSION);

		Set<String> javaCommands = commandFieldValues();
		Set<String> jsCommands = new HashSet<>();
		Matcher commandMatcher = JS_COMMAND.matcher(js);
		while (commandMatcher.find())
			jsCommands.add(commandMatcher.group(2));

		assertThat(javaCommands)
			.as("BridgeContract's CMD_* values vs bridge-contract.js's exported command names")
			.isEqualTo(jsCommands);
	}

	/** Every {@code public static final String CMD_*} field's value on {@link BridgeContract}. */
	private static Set<String> commandFieldValues() throws IOException
	{
		Set<String> values = new HashSet<>();
		for (Field field : BridgeContract.class.getDeclaredFields())
		{
			if (!field.getName().startsWith("CMD_"))
				continue;
			if (!Modifier.isStatic(field.getModifiers()) || !Modifier.isFinal(field.getModifiers()))
				continue;
			try
			{
				values.add((String) field.get(null));
			}
			catch (IllegalAccessException e)
			{
				throw new IOException("Could not read " + field.getName(), e);
			}
		}
		return values;
	}

	/** {@code rbxslicer-ui/ui/src/bridge/bridge-contract.js}, relative to this module's basedir. */
	private static Path bridgeContractJs()
	{
		return Path.of("ui", "src", "bridge", "bridge-contract.js");
	}
}
