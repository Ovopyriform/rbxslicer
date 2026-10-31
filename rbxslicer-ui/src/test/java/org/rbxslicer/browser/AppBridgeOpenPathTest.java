package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.nio.file.Path;

import org.cef.callback.CefQueryCallback;
import org.junit.jupiter.api.Test;

/**
 * How an open command's {@code path} payload (a file the OS asked the app to open) is validated
 * before it is opened without a dialog: only a path of the command's own file type is accepted, so
 * the bridge can't be used to register an arbitrary file as a project or library.
 */
class AppBridgeOpenPathTest
{
	private final CefQueryCallback callback = mock(CefQueryCallback.class);

	@Test
	void aPathOfTheExpectedType_isAcceptedAsIs()
	{
		Path path = AppBridge.requestedPath("/home/me/bracket.rbxproj", ".rbxproj", callback);

		assertThat(path).isEqualTo(Path.of("/home/me/bracket.rbxproj"));
		verify(callback, never()).failure(anyInt(), anyString());
	}

	@Test
	void theExtensionIsMatchedIgnoringCase_becauseWindowsAndMacFilesystemsAre()
	{
		assertThat(AppBridge.requestedPath("/home/me/BRACKET.RBXPROJ", ".rbxproj", callback)).isNotNull();
	}

	@Test
	void aFileOfAnotherType_isRefusedWith400AndNamesWhatWasExpected()
	{
		Path path = AppBridge.requestedPath("/home/me/passwd", ".rbxproj", callback);

		assertThat(path).isNull();
		verify(callback).failure(eq(400), contains(".rbxproj"));
	}

	@Test
	void aProjectIsNotAcceptedWhereALibraryIsExpected()
	{
		assertThat(AppBridge.requestedPath("/home/me/bracket.rbxproj", ".rbxmlib", callback)).isNull();
		verify(callback).failure(eq(400), anyString());
	}

	@Test
	void textThatIsNotAPath_isRefusedWith400RatherThanThrowing()
	{
		Path path = AppBridge.requestedPath("bad\0name.rbxproj", ".rbxproj", callback);

		assertThat(path).isNull();
		verify(callback).failure(eq(400), contains("valid path"));
	}
}
