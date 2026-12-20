/*
 * SPDX-License-Identifier: MIT
 * ConcurrencyBatteryTest.java - concurrent reads and writes against the evaluation cache of the DEC dataset.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.P;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Profile.I0;
import static org.w3id.conjectures.batteria.Profile.IO;
import static org.w3id.conjectures.batteria.Profile.IR;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.apache.jena.query.ReadWrite;
import org.apache.jena.sparql.core.DatasetGraph;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Guarantee under test (reasoner/ARCHITETTURA.md, "La cache e la concorrenza"): a reader never gets from the cache an
 * evaluation older than the last completed commit. The order of the events is forced with latches, never with
 * sleeps, so the verdict does not depend on timing. Only the Jena {@code DatasetGraph}/{@code Transactional} API and
 * SPARQL are used, the way Fuseki uses them, on TDB2 storage (the in-memory default serialises readers and writers
 * with one lock, so a reader could not even hold a snapshot across a commit). These are plain tests: they must pass (no expected-failure gate).
 */
@Tag("gruppo-CONC")
class ConcurrencyBatteryTest {
	/** Longest wait for any latch or thread; a hit means a hang, reported as a failure. */
	private static final long LIMIT_SECONDS = 30;
	/**
	 * Most read transactions the stress opens on one dataset: TDB2 does not release one read lock per read transaction
	 * and fails at the 65535th with {@code Maximum lock count exceeded}, on Jena 4.8.0 and on 5.1.0 (checked with a plain
	 * TDB2 dataset and a bare begin and end), so the readers stop well before that.
	 */
	private static final int MAX_READ_TRANSACTIONS = 20_000;

	/**
	 * One write and one observation: a SPARQL update, and an ASK that is {@code before} on the old committed state
	 * and {@code after} on the new one.
	 *
	 * @param name readable name, also the display name
	 * @param initial TriG text loaded and committed before the test starts
	 * @param write SPARQL update run by the writer
	 * @param ask the ASK query the readers run
	 * @param before the answer on the old state
	 * @param after the answer on the new state
	 */
	record Change(String name, String initial, String write, String ask, boolean before, boolean after) {
		@Override
		public String toString() {
			return name;
		}
	}

	/** Ordinary triples and DEC qualifications, born and vanishing, by insertion and by deletion. */
	private static final List<Change> CHANGES = List.of(
		new Change("insert an ordinary triple", t(":a :p :b"), "INSERT DATA { :c :p :d }", "ASK { :c :p :d }", false, true),
		new Change("delete an ordinary triple", t(":a :p :b") + t(":c :p :d"), "DELETE DATA { :a :p :b }", "ASK { :a :p :b }", true, false),
		new Change("add the epistemic attribution of a world", GOV + world(":G", t(P)), "INSERT DATA { :A :knows :G }", "ASK { :item :p :v }", false, true),
		new Change("remove the epistemic attribution of a world", GOV + t(":A :knows :G") + world(":G", t(P)), "DELETE DATA { :A :knows :G }", "ASK { :item :p :v }", true, false),
		new Change("a closedFor disagreement is born", closedFor(":a", ":a"),
			"DELETE DATA { GRAPH :G2 { :item :value :a } } ; INSERT DATA { GRAPH :G2 { :item :value :b } }", "ASK { :G1 dec:disagreesWith :G2 }", false, true),
		new Change("a closedFor disagreement vanishes", closedFor(":a", ":b"),
			"DELETE DATA { rdf:subject dec:closedFor :value }", "ASK { :G1 dec:disagreesWith :G2 }", true, false));

	/**
	 * Two independent doxastic worlds with the given values of the closed predicate, and the closedFor declaration.
	 *
	 * @param first the value in G1
	 * @param second the value in G2
	 * @return the TriG text
	 */
	private static String closedFor(String first, String second) {
		return GOV + t("rdf:subject dec:closedFor :value") + t(":X :believes :G1") + t(":Y :believes :G2")
			+ world(":G1", t(":item :value " + first)) + world(":G2", t(":item :value " + second));
	}

	/**
	 * Every change in every profile.
	 *
	 * @return the arguments (change, profile)
	 */
	static Stream<Arguments> changes() {
		return CHANGES.stream().flatMap(c -> Stream.of(I0, IR, IO).map(p -> Arguments.of(c, p)));
	}

	/**
	 * Runs a task in another thread.
	 *
	 * @param pool the pool to use
	 * @param task what the thread does
	 * @return its future
	 */
	private static Future<Void> start(ExecutorService pool, Runnable task) {
		return pool.submit((Callable<Void>) () -> {
			task.run();
			return null;
		});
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
	 * Waits for a thread and rethrows what it threw.
	 *
	 * @param thread the future of the thread
	 */
	private static void finish(Future<Void> thread) {
		try {
			thread.get(LIMIT_SECONDS, TimeUnit.SECONDS);
		} catch (TimeoutException e) {
			throw new AssertionError("a thread did not finish within " + LIMIT_SECONDS + " s", e);
		} catch (Exception e) {
			throw new AssertionError("a thread failed: " + e.getCause(), e.getCause());
		}
	}

	/**
	 * (1) Writer W opens a write transaction, writes and does not commit; reader R (no transaction) still sees the old
	 * state; W commits; R must now see the new state, not an evaluation cached before the commit.
	 *
	 * @param change what is written and observed
	 * @param profile the profile of the dataset
	 */
	@ParameterizedTest(name = "{0} [{1}]")
	@MethodSource("changes")
	void readerSeesTheCommitAfterAnUncommittedWrite(Change change, Profile profile) {
		Harness h = HarnessFactories.onTdb2(profile).load(change.initial());
		assertEquals(change.before(), h.ask(change.ask()), "the old state, before anything starts");
		DatasetGraph store = h.dataset();
		CountDownLatch written = new CountDownLatch(1);
		CountDownLatch readerLooked = new CountDownLatch(1);
		CountDownLatch committed = new CountDownLatch(1);
		ExecutorService pool = Executors.newSingleThreadExecutor();
		try {
			Future<Void> writer = start(pool, () -> {
				store.begin(ReadWrite.WRITE);
				try {
					h.update(change.write());
					written.countDown();
					await(readerLooked, "the reader to look");
					store.commit();
				} finally {
					store.end();
					committed.countDown();
				}
			});
			await(written, "the writer to write");
			assertEquals(change.before(), h.ask(change.ask()), "an uncommitted write is invisible to another thread");
			readerLooked.countDown();
			await(committed, "the writer to commit");
			finish(writer);
			assertEquals(change.after(), h.ask(change.ask()), "the commit is visible: no stale evaluation in the cache");
		} finally {
			pool.shutdownNow();
		}
	}

	/**
	 * (2) Reader R opens a read transaction before the commit and keeps seeing the old state through it, even when
	 * another reader has meanwhile evaluated (and cached) the new state; after R's transaction ends, a new reader sees
	 * the new state, and R's older evaluation has not dirtied the cache.
	 *
	 * @param change what is written and observed
	 * @param profile the profile of the dataset
	 */
	@ParameterizedTest(name = "{0} [{1}]")
	@MethodSource("changes")
	void openReadTransactionKeepsItsSnapshot(Change change, Profile profile) {
		Harness h = HarnessFactories.onTdb2(profile).load(change.initial());
		DatasetGraph store = h.dataset();
		store.begin(ReadWrite.READ);
		try {
			assertEquals(change.before(), h.ask(change.ask()), "the old state inside the read transaction");
			ExecutorService pool = Executors.newSingleThreadExecutor();
			try {
				finish(start(pool, () -> {
					store.begin(ReadWrite.WRITE);
					try {
						h.update(change.write());
						store.commit();
					} finally {
						store.end();
					}
				}));
				CountDownLatch otherReader = new CountDownLatch(1);
				boolean[] seenByOther = new boolean[1];
				finish(start(pool, () -> {
					seenByOther[0] = h.ask(change.ask());
					otherReader.countDown();
				}));
				await(otherReader, "the other reader");
				assertEquals(change.after(), seenByOther[0], "a reader that starts after the commit sees the new state");
				assertEquals(change.before(), h.ask(change.ask()), "the open read transaction still sees its own snapshot");
			} finally {
				pool.shutdownNow();
			}
		} finally {
			store.end();
		}
		assertEquals(change.after(), h.ask(change.ask()), "after the transaction ended the new state is seen: the cache is not dirty");
	}

	/**
	 * (4) Short stress: writers insert pairs of triples and delete half of them, in write transactions, while readers
	 * query inside read transactions. Writers touch disjoint triples, so the final state does not depend on the
	 * interleaving: it must equal a fresh load of what remains (the oracle of the deletion tests). No thread may fail or
	 * hang.
	 *
	 * @param profile the profile of the dataset
	 */
	@ParameterizedTest(name = "[{0}]")
	@MethodSource("stressProfiles")
	void stressEndsAsAFreshLoadOfWhatRemains(Profile profile) {
		int writers = 3;
		int rounds = 8;
		Harness h = HarnessFactories.onTdb2(profile).load(t(":seed :p :v"));
		DatasetGraph store = h.dataset();
		AtomicBoolean stop = new AtomicBoolean();
		AtomicInteger readTransactions = new AtomicInteger();
		ExecutorService pool = Executors.newFixedThreadPool(writers + 3);
		List<Future<Void>> readers = new ArrayList<>();
		List<Future<Void>> writing = new ArrayList<>();
		try {
			for (int r = 0; r < 3; r++) {
				readers.add(start(pool, () -> {
					while (!stop.get() && readTransactions.incrementAndGet() < MAX_READ_TRANSACTIONS) {
						store.begin(ReadWrite.READ);
						try {
							h.rows("SELECT ?s WHERE { ?s :p :v }");
						} finally {
							store.end();
						}
					}
				}));
			}
			for (int w = 0; w < writers; w++) {
				int id = w;
				writing.add(start(pool, () -> {
					for (int k = 0; k < rounds; k++) {
						write(h, store, "INSERT DATA { :w" + id + "_" + k + " :p :v . :w" + id + "_" + k + " :q :v }");
					}
					for (int k = 0; k < rounds; k += 2) {
						write(h, store, "DELETE DATA { :w" + id + "_" + k + " :p :v . :w" + id + "_" + k + " :q :v }");
					}
				}));
			}
			writing.forEach(ConcurrencyBatteryTest::finish);
			stop.set(true);
			readers.forEach(ConcurrencyBatteryTest::finish);
		} finally {
			stop.set(true);
			pool.shutdownNow();
		}
		StringBuilder remaining = new StringBuilder(t(":seed :p :v"));
		for (int w = 0; w < writers; w++) {
			for (int k = 1; k < rounds; k += 2) {
				remaining.append(t(":w" + w + "_" + k + " :p :v")).append(t(":w" + w + "_" + k + " :q :v"));
			}
		}
		Map<String, Set<String>> expected = Harness.fresh(profile).load(remaining.toString()).snapshot();
		assertEquals(expected, h.snapshot(), "after the stress the state equals a fresh load of what remains");
	}

	/**
	 * The profiles of the stress test.
	 *
	 * @return the profiles
	 */
	static Stream<Profile> stressProfiles() {
		return Stream.of(I0, IR);
	}

	/**
	 * One update in its own write transaction.
	 *
	 * @param h the dataset under test
	 * @param store the same dataset as a {@code DatasetGraph}
	 * @param update the SPARQL update
	 */
	private static void write(Harness h, DatasetGraph store, String update) {
		store.begin(ReadWrite.WRITE);
		try {
			h.update(update);
			store.commit();
		} finally {
			store.end();
		}
	}
}
