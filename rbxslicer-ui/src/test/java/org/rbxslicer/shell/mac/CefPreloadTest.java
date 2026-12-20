package org.rbxslicer.shell.mac;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CefPreloadTest
{
	/** A runtime laid out differently must cost only the early load, never the launch. */
	@Test
	void aRuntimeWithoutTheFrameworkIsSkipped(@TempDir Path javaHome)
	{
		assertThat(CefPreload.load(javaHome)).isFalse();
	}
}
