package org.rbxslicer.project.manager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.rbxslicer.project.RbxProjectFactory;
import org.rbxslicer.project.api.IProject;

class ProjectSessionTest {

	private final List<ProjectSession> opened = new ArrayList<>();

	@AfterEach
	void closeSessions() {
		opened.forEach(ProjectSession::close);
	}

	private ProjectSession session(String name) {
		ProjectSession session = new ProjectSession(
				new ProjectSummary("printer", Path.of(name + ".rbxproj"), name, null), new RbxProjectFactory().create());
		opened.add(session);
		return session;
	}

	@Test
	void tasksOfOneProject_runInSubmissionOrder_onOneThread() throws Exception {
		ProjectSession session = session("ordered");
		List<Integer> order = Collections.synchronizedList(new ArrayList<>());
		List<String> threads = Collections.synchronizedList(new ArrayList<>());

		List<java.util.concurrent.CompletableFuture<Void>> futures = new ArrayList<>();
		for (int i = 0; i < 50; i++) {
			int n = i;
			futures.add(session.submit(p -> {
				order.add(n);
				threads.add(Thread.currentThread().getName());
				return null;
			}));
		}
		for (var f : futures)
			f.get(10, TimeUnit.SECONDS);

		assertThat(order).isSorted().hasSize(50);
		assertThat(threads).containsOnly(threads.get(0));
		assertThat(threads.get(0)).startsWith("project-ordered");
	}

	@Test
	void aBusyProject_doesNotDelayAnotherProject() throws Exception {
		ProjectSession busy = session("busy");
		ProjectSession idle = session("idle");
		CountDownLatch release = new CountDownLatch(1);
		CountDownLatch busyStarted = new CountDownLatch(1);
		busy.submit(p -> {
			busyStarted.countDown();
			await(release);
			return null;
		});
		assertThat(busyStarted.await(5, TimeUnit.SECONDS)).isTrue();

		// would hang until the busy task is released if projects shared a thread
		String ranOn = idle.call(p -> Thread.currentThread().getName());

		assertThat(ranOn).startsWith("project-idle");
		release.countDown();
	}

	@Test
	void editsAreRejectedWhileSlicing_atSubmitTime_butReadsStillRun() {
		ProjectSession session = session("slicing");
		AtomicInteger applied = new AtomicInteger();
		assertThat(session.beginSlice()).isTrue();

		assertThatThrownBy(() -> session.runEdit(p -> applied.incrementAndGet()))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("being sliced");
		assertThat(session.<String>call(p -> "read")).isEqualTo("read");
		assertThat(applied).hasValue(0); // never queued, so it can't land after the slice ends either

		session.endSlice();
		session.runEdit(p -> applied.incrementAndGet());
		assertThat(applied).hasValue(1);
	}

	@Test
	void secondSliceOfTheSameProject_isRefused_andCancelIsPerProject() {
		ProjectSession a = session("a");
		ProjectSession b = session("b");
		assertThat(a.beginSlice()).isTrue();
		assertThat(b.beginSlice()).isTrue(); // another project may slice at the same time
		assertThat(a.beginSlice()).isFalse();

		a.cancelSlice();

		assertThat(a.isSliceCancelled()).isTrue();
		assertThat(b.isSliceCancelled()).isFalse();
	}

	@Test
	void beginSlice_clearsAStaleCancelRequest() {
		ProjectSession session = session("again");
		session.beginSlice();
		session.cancelSlice();
		session.endSlice();

		session.beginSlice();

		assertThat(session.isSliceCancelled()).isFalse();
	}

	@Test
	void projectLoadsLazily_onTheSessionThread_andOnlyOnce() {
		AtomicInteger loads = new AtomicInteger();
		List<String> loadThread = Collections.synchronizedList(new ArrayList<>());
		IProject loaded = new RbxProjectFactory().create();
		ProjectSession session = new ProjectSession(new ProjectSummary("printer", Path.of("lazy.rbxproj"), "lazy", null), () -> {
			loads.incrementAndGet();
			loadThread.add(Thread.currentThread().getName());
			return loaded;
		});
		opened.add(session);
		assertThat(session.isLoaded()).isFalse();
		assertThat(loads).hasValue(0);

		assertThat(session.<IProject>call(p -> p)).isSameAs(loaded);
		assertThat(session.<IProject>call(p -> p)).isSameAs(loaded);

		assertThat(loads).hasValue(1);
		assertThat(loadThread).singleElement().asString().startsWith("project-lazy");
		assertThat(session.isLoaded()).isTrue();
	}

	@Test
	void unloadableProject_failsWithIllegalArgument_andTryLoadReportsIt() {
		ProjectSession session = new ProjectSession(new ProjectSummary("printer", Path.of("bad.rbxproj"), "bad", null), () -> null);
		opened.add(session);

		assertThat(session.tryLoad()).isFalse();
		assertThatThrownBy(() -> session.call(p -> p)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void aTaskMayCallBackIntoItsOwnSession_withoutDeadlocking() {
		ProjectSession session = session("reentrant");

		String result = session.call(p -> session.call(q -> "inner"));

		assertThat(result).isEqualTo("inner");
	}

	@Test
	void taskExceptions_surfaceToTheCaller_unwrapped() {
		ProjectSession session = session("throws");

		assertThatThrownBy(() -> session.call(p -> {
			throw new java.util.NoSuchElementException("nope");
		})).isInstanceOf(java.util.NoSuchElementException.class).hasMessage("nope");
	}

	@Test
	void close_cancelsSlice_drainsQueuedTasks_andRejectsNewOnes() throws Exception {
		ProjectSession session = session("closing");
		session.beginSlice();
		AtomicInteger ran = new AtomicInteger();
		var queued = session.submit(p -> ran.incrementAndGet());

		session.close();

		assertThat(session.isSliceCancelled()).isTrue();
		assertThat(session.isClosed()).isTrue();
		assertThat(queued.get(5, TimeUnit.SECONDS)).isEqualTo(1);
		assertThatThrownBy(() -> session.call(p -> p)).isInstanceOf(IllegalStateException.class);
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await(10, TimeUnit.SECONDS);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
