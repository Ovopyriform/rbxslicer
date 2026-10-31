package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The OS can hand the app a file before there is a page to open it in, so what matters is that a
 * file added early is not lost and not duplicated when the page becomes ready, and that nothing
 * but a real file is ever forwarded.
 */
class OpenFileQueueTest
{
	@TempDir
	Path dir;

	private Path file(String name) throws IOException
	{
		return Files.writeString(dir.resolve(name), "x");
	}

	@Test
	void filesAddedBeforeThePageIsReady_areDeliveredOnceInOrderWhenItIs() throws IOException
	{
		OpenFileQueue queue = new OpenFileQueue();
		queue.add(List.of(file("a.rbxproj")));
		queue.add(List.of(file("b.rbxmlib"), file("c.rbxproj")));

		List<List<Path>> delivered = new ArrayList<>();
		queue.setSink(delivered::add);

		assertThat(delivered).hasSize(1);
		assertThat(delivered.get(0)).extracting(p -> p.getFileName().toString())
			.containsExactly("a.rbxproj", "b.rbxmlib", "c.rbxproj");
	}

	@Test
	void whatWasHeldIsNotDeliveredAgainIfThePageReloads() throws IOException
	{
		OpenFileQueue queue = new OpenFileQueue();
		queue.add(List.of(file("a.rbxproj")));

		List<List<Path>> delivered = new ArrayList<>();
		queue.setSink(delivered::add);
		queue.setSink(delivered::add); // handshake runs again after a reload

		assertThat(delivered).hasSize(1);
	}

	@Test
	void filesAddedAfterThePageIsReady_goStraightThrough() throws IOException
	{
		OpenFileQueue queue = new OpenFileQueue();
		List<List<Path>> delivered = new ArrayList<>();
		queue.setSink(delivered::add);

		queue.add(List.of(file("late.rbxproj")));

		assertThat(delivered).hasSize(1);
		assertThat(delivered.get(0).get(0).getFileName().toString()).isEqualTo("late.rbxproj");
	}

	@Test
	void aPathThatIsNotAnExistingFile_isDropped() throws IOException
	{
		OpenFileQueue queue = new OpenFileQueue();
		List<List<Path>> delivered = new ArrayList<>();
		queue.setSink(delivered::add);

		queue.add(List.of(dir.resolve("deleted.rbxproj"), dir)); // gone; and a directory

		assertThat(delivered).isEmpty();
	}

	@Test
	void deliveredPathsAreAbsolute() throws IOException
	{
		OpenFileQueue queue = new OpenFileQueue();
		List<List<Path>> delivered = new ArrayList<>();
		queue.setSink(delivered::add);

		queue.add(List.of(file("a.rbxproj")));

		assertThat(delivered.get(0).get(0).isAbsolute()).isTrue();
	}
}
