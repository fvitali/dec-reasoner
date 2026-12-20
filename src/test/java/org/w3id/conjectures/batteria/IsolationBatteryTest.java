/*
 * SPDX-License-Identifier: MIT
 * IsolationBatteryTest.java - circles reported by the dataset, and repeatable reads inside a read transaction.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Profile.I0;
import static org.w3id.conjectures.batteria.Profile.IR;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.jena.query.ReadWrite;
import org.apache.jena.sparql.core.DatasetGraph;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Two groups. The {@code circles_*} tests are plain tests of {@code DecDataset#getCircles()}. The {@code REG05} and
 * {@code REG06} cases are regression cases outside the plan (listed in {@code regressioni.tsv}), classified against
 * {@code attesi.tsv} like the battery: they check that a read transaction keeps one state, which is the snapshot
 * isolation that TDB2 gives to Fuseki.
 */
@Tag("gruppo-ISO")
@ExtendWith(ExpectedOutcome.class)
class IsolationBatteryTest {
	/** Longest wait for any latch or thread; a hit means a hang, reported as a failure. */
	private static final long LIMIT_SECONDS = 30;
	/**
	 * Most read transactions the window search opens on one dataset. TDB2 does not release one read lock per read
	 * transaction and fails at the 65535th with {@code Maximum lock count exceeded}: seen on Jena 4.8.0 and again on 5.1.0,
	 * with a plain TDB2 dataset and a bare begin and end of a read transaction, so the search stays well below that.
	 */
	private static final int MAX_READ_TRANSACTIONS = 20_000;
	/** The query both reads of a repeatable-read check run. */
	private static final String READ = "SELECT ?s ?o WHERE { ?s :p ?o }";

	/**
	 * A world that cites itself through its own chain of contexts is one circle, reported with its name.
	 */
	@Test
	void circles_selfCitationIsReported() {
		Harness h = Harness.fresh(IR).load(GOV + t(":Alice :believes :g") + world(":g", t(":Bruno :believes :g"), t(":a :b :c")));
		List<String> circles = h.circles();
		assertFalse(circles.isEmpty(), "the self-citation of :g is reported");
		assertTrue(circles.stream().allMatch(c -> c.startsWith("circular attribution dropped")), "every message names the dropped attribution: " + circles);
		assertTrue(circles.stream().anyMatch(c -> c.contains(":g") || c.contains("urn:example:g")), "the message names the world: " + circles);
	}

	/**
	 * Two worlds that cite each other make a circle, reported by the evaluation.
	 */
	@Test
	void circles_mutualCitationIsReported() {
		Harness h = Harness.fresh(IR).load(GOV + t(":A :knows :G1") + t(":B :knows :G2")
			+ world(":G1", t(":C :knows :G2"), t(":s1 :a :b")) + world(":G2", t(":D :knows :G1"), t(":s2 :a :b")));
		List<String> circles = h.circles();
		assertFalse(circles.isEmpty(), "the circle of the two worlds is reported");
		assertTrue(circles.stream().allMatch(c -> c.startsWith("circular attribution dropped")), "every message names the dropped attribution: " + circles);
	}

	/**
	 * Without circular attributions the list is empty, nested chains included.
	 */
	@Test
	void circles_noneWhenThereAreNone() {
		Harness h = Harness.fresh(IR).load(GOV + t(":A :knows :G1") + world(":G1", t(":B :knows :G2")) + world(":G2", t(":s :a :b")));
		assertEquals(List.of(), h.circles(), "a chain without a circle reports none");
	}

	/**
	 * The list describes the last evaluation: once the circular citation is deleted, the next evaluation reports none.
	 */
	@Test
	void circles_vanishWhenTheCauseIsDeleted() {
		Harness h = Harness.fresh(IR).load(GOV + t(":Alice :believes :g") + world(":g", t(":Bruno :believes :g"), t(":a :b :c")));
		assertFalse(h.circles().isEmpty(), "the circle exists first");
		h.remove(world(":g", t(":Bruno :believes :g")));
		assertEquals(List.of(), h.circles(), "after the deletion the last evaluation has no circle");
	}

	/**
	 * Waits for a latch, failing the test on a hang.
	 *
	 * @param latch the latch
	 * @param what what is awaited, for the message
	 */
	private static void await(CountDownLatch latch, String what) {
		try {
			assertTrue(latch.await(LIMIT_SECONDS, TimeUnit.SECONDS), "timed out waiting for " + what);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
	}

	/**
	 * Commits one update from another thread, in its own write transaction, and waits for it.
	 *
	 * @param pool the pool to run the writer in
	 * @param h the dataset under test
	 * @param update the SPARQL update
	 */
	private static void commitFromAnotherThread(ExecutorService pool, Harness h, String update) {
		DatasetGraph store = h.dataset();
		try {
			pool.submit(() -> {
				store.begin(ReadWrite.WRITE);
				try {
					h.update(update);
					store.commit();
				} finally {
					store.end();
				}
			}).get(LIMIT_SECONDS, TimeUnit.SECONDS);
		} catch (Exception e) {
			throw new AssertionError("the writer failed: " + e, e);
		}
	}

	/**
	 * Repeatable read: a reader opens a read transaction and reads; a writer commits (an insertion, and in a second
	 * round a deletion); the reader reads again in the same transaction. The two reads must be equal, because TDB2
	 * gives snapshot isolation to a transaction. After the transaction a new one must see the committed state.
	 *
	 * <p>Requirement: R10. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR })
	void REG05_twoReadsInOneTransactionAreEqualAcrossACommit(Profile profile) {
		Harness h = HarnessFactories.onTdb2(profile).load(t(":a :p :b") + t(":e :p :f"));
		DatasetGraph store = h.dataset();
		ExecutorService pool = Executors.newSingleThreadExecutor();
		try {
			String[] updates = { "INSERT DATA { :c :p :d }", "DELETE DATA { :a :p :b }" };
			for (String update : updates) {
				store.begin(ReadWrite.READ);
				Set<String> first;
				Set<String> second;
				try {
					first = h.rows(READ);
					commitFromAnotherThread(pool, h, update);
					second = h.rows(READ);
				} finally {
					store.end();
				}
				assertEquals(first, second, "two reads in one transaction around the commit of " + update + ": first read vs second read");
				assertEquals(h.rows(READ).size() > 0, true, "a new transaction answers");
			}
			assertEquals(Set.of("?s=urn:example:c ?o=urn:example:d", "?s=urn:example:e ?o=urn:example:f"), h.rows(READ),
				"after the transactions the committed state is seen");
		} finally {
			pool.shutdownNow();
		}
	}

	/**
	 * Search for the window at the opening of a read transaction (a commit between reading the store version and
	 * opening the storage transaction). The interface offers no hook inside {@code begin}, so the order cannot be
	 * forced: a writer commits continuously while readers open transactions and read twice. The test never fails by
	 * bad luck, only if some transaction really saw two different states, in which case the message names the first
	 * difference. A pass does not prove the window is closed.
	 *
	 * <p>Requirement: R10. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0 })
	void REG06_openingWindowSearch(Profile profile) {
		Harness h = HarnessFactories.onTdb2(profile).load(t(":seed :p :v"));
		DatasetGraph store = h.dataset();
		AtomicBoolean stop = new AtomicBoolean();
		AtomicInteger reads = new AtomicInteger();
		ExecutorService pool = Executors.newFixedThreadPool(3);
		try {
			Future<?> writer = pool.submit(() -> {
				int k = 0;
				while (!stop.get()) {
					store.begin(ReadWrite.WRITE);
					try {
						h.update(k % 2 == 0 ? "INSERT DATA { :x" + k + " :p :v }" : "DELETE DATA { :x" + (k - 1) + " :p :v }");
						store.commit();
					} finally {
						store.end();
					}
					k++;
				}
			});
			List<Future<String>> readers = List.of(pool.submit(() -> search(h, store, stop, reads)), pool.submit(() -> search(h, store, stop, reads)));
			long deadline = System.nanoTime() + 3_000_000_000L;
			String difference = "";
			while (System.nanoTime() < deadline && difference.isEmpty()) {
				for (Future<String> reader : readers) {
					if (reader.isDone()) {
						difference = reader.get();
					}
				}
				Thread.sleep(10);
			}
			stop.set(true);
			writer.get(LIMIT_SECONDS, TimeUnit.SECONDS);
			for (Future<String> reader : readers) {
				String result = reader.get(LIMIT_SECONDS, TimeUnit.SECONDS);
				difference = difference.isEmpty() ? result : difference;
			}
			assertTrue(difference.isEmpty(), "a read transaction saw two states (" + reads.get() + " transactions tried): " + difference);
		} catch (Exception e) {
			throw new AssertionError("the search failed: " + e, e);
		} finally {
			stop.set(true);
			pool.shutdownNow();
		}
	}

	/**
	 * One reader: opens read transactions and reads twice in each, until told to stop or until a difference is seen.
	 *
	 * @param h the dataset under test
	 * @param store the same dataset as a {@code DatasetGraph}
	 * @param stop set when the search is over
	 * @param reads counts the transactions tried
	 * @return empty if no transaction differed, otherwise the difference between its two reads
	 */
	private static String search(Harness h, DatasetGraph store, AtomicBoolean stop, AtomicInteger reads) {
		while (!stop.get() && reads.get() < MAX_READ_TRANSACTIONS) {
			store.begin(ReadWrite.READ);
			try {
				Set<String> first = h.rows(READ);
				Set<String> second = h.rows(READ);
				reads.incrementAndGet();
				if (!first.equals(second)) {
					Set<String> added = new java.util.TreeSet<>(second);
					added.removeAll(first);
					Set<String> removed = new java.util.TreeSet<>(first);
					removed.removeAll(second);
					return "second read gained " + added + " and lost " + removed;
				}
			} finally {
				store.end();
			}
		}
		return "";
	}
}
