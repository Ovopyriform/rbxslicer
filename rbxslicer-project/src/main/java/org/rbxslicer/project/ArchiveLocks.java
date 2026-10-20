package org.rbxslicer.project;

import java.nio.file.Path;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Per-archive reader/writer locks for {@code .rbxproj} files. Every open of an archive's ZIP file
 * system ({@code FileSystems.newFileSystem}) goes through here so that concurrent threads — one
 * per open project, plus slice workers rewriting the archive the project thread is reading — can
 * never have two ZIP file systems open on the same file with one of them writing. Different
 * archives never contend.
 *
 * <p>A lock is held only for the open-to-close span of one reader/writer call, never across a
 * slice. It is reentrant, and a thread holding the write lock may take the read lock (a writer
 * copying a model out of the very archive it is rewriting reaches {@code openContent()} →
 * {@link RbxprojReader#readModelContent}).
 */
final class ArchiveLocks {

	private static final ConcurrentHashMap<Path, ReentrantReadWriteLock> LOCKS = new ConcurrentHashMap<>();

	private ArchiveLocks() {
	}

	/** Held lock; {@link #close()} releases it. Meant for try-with-resources, placed before the ZIP file system. */
	static final class Hold implements AutoCloseable {

		private final Lock lock;

		private Hold(Lock lock) {
			this.lock = lock;
		}

		@Override
		public void close() {
			lock.unlock();
		}
	}

	static Hold read(Path archive) {
		Lock lock = lockFor(archive).readLock();
		lock.lock();
		return new Hold(lock);
	}

	static Hold write(Path archive) {
		Lock lock = lockFor(archive).writeLock();
		lock.lock();
		return new Hold(lock);
	}

	private static ReentrantReadWriteLock lockFor(Path archive) {
		return LOCKS.computeIfAbsent(archive.toAbsolutePath().normalize(), key -> new ReentrantReadWriteLock());
	}
}
