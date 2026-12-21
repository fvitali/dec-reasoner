/*
 * SPDX-License-Identifier: MIT
 * RepeatableReadTest.java - a read transaction keeps one evaluation, consistent with its own snapshot.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.t;

import java.util.Set;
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

/**
 * Guarantee under test (reasoner/ARCHITETTURA.md, "The cache and concurrency"): a read transaction gets, for its whole
 * duration, one evaluation that is exactly the evaluation of its own snapshot, even when another thread has meanwhile
 * put into the shared cache the evaluation of a newer state. Plain tests on TDB2 storage, the way Fuseki uses it.
 */
@Tag("gruppo-ISO")
class RepeatableReadTest {
	private static final long LIMIT_SECONDS = 30;
	private static final String READ = "SELECT ?s ?o WHERE { ?s :p ?o }";

	private static void commit(ExecutorService pool, Harness h, String update) throws Exception {
		DatasetGraph store = h.dataset();
		pool.submit(() -> {
			store.begin(ReadWrite.WRITE);
			try {
				h.update(update);
				store.commit();
			} finally {
				store.end();
			}
		}).get(LIMIT_SECONDS, TimeUnit.SECONDS);
	}

	/**
	 * A transaction opens (and does not read yet); a commit follows; another thread reads and so puts the newer
	 * evaluation in the shared cache; only then the transaction reads. It must see its own, older state, twice.
	 */
	@Test
	void aReadTransactionIgnoresANewerSharedEvaluation() throws Exception {
		Harness h = HarnessFactories.onTdb2(Profile.I0).load(t(":a :p :b"));
		DatasetGraph store = h.dataset();
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			store.begin(ReadWrite.READ);
			try {
				commit(pool, h, "INSERT DATA { :c :p :d }");
				Set<String> newer = pool.submit(() -> h.rows(READ)).get(LIMIT_SECONDS, TimeUnit.SECONDS);
				assertEquals(2, newer.size(), "another thread sees the commit");
				Set<String> first = h.rows(READ);
				commit(pool, h, "INSERT DATA { :e :p :f }");
				Set<String> second = h.rows(READ);
				assertEquals(Set.of("?s=urn:example:a ?o=urn:example:b"), first, "the transaction sees its own snapshot");
				assertEquals(first, second, "and keeps it");
			} finally {
				store.end();
			}
			assertEquals(3, h.rows(READ).size(), "a new transaction sees every commit");
		} finally {
			pool.shutdownNow();
		}
	}

	/**
	 * Stress: a writer commits two statements at once, in and out; readers (inside a transaction, and outside one) read
	 * three times and must always see both statements or neither, and the same set in the three reads of a transaction.
	 */
	@Test
	void everyReadSeesWholeCommitsAndAReadTransactionStaysEqual() throws Exception {
		Harness h = HarnessFactories.onTdb2(Profile.I0).load(t(":seed :p :v"));
		DatasetGraph store = h.dataset();
		AtomicBoolean stop = new AtomicBoolean();
		AtomicInteger transactions = new AtomicInteger();
		ExecutorService pool = Executors.newFixedThreadPool(3);
		try {
			Future<?> writer = pool.submit(() -> {
				int k = 0;
				while (!stop.get()) {
					store.begin(ReadWrite.WRITE);
					try {
						h.update(k % 2 == 0 ? "INSERT DATA { :a :p :v . :b :p :v }" : "DELETE DATA { :a :p :v . :b :p :v }");
						store.commit();
					} finally {
						store.end();
					}
					k++;
				}
			});
			Future<String> inside = pool.submit(() -> {
				while (!stop.get() && transactions.get() < 5_000) {
					store.begin(ReadWrite.READ);
					try {
						Set<String> first = h.rows(READ);
						Set<String> second = h.rows(READ);
						Set<String> third = h.rows(READ);
						transactions.incrementAndGet();
						if (!first.equals(second) || !second.equals(third)) {
							return "two reads of one transaction differ: " + first + " / " + second + " / " + third;
						}
						if (first.contains("?s=urn:example:a ?o=urn:example:v") != first.contains("?s=urn:example:b ?o=urn:example:v")) {
							return "half a commit: " + first;
						}
					} finally {
						store.end();
					}
				}
				return "";
			});
			Future<String> outside = pool.submit(() -> {
				while (!stop.get() && transactions.get() < 5_000) {
					Set<String> rows = h.rows(READ);
					if (rows.contains("?s=urn:example:a ?o=urn:example:v") != rows.contains("?s=urn:example:b ?o=urn:example:v")) {
						return "half a commit outside a transaction: " + rows;
					}
				}
				return "";
			});
			String insideResult = inside.get(LIMIT_SECONDS, TimeUnit.SECONDS);
			stop.set(true);
			String outsideResult = outside.get(LIMIT_SECONDS, TimeUnit.SECONDS);
			writer.get(LIMIT_SECONDS, TimeUnit.SECONDS);
			assertTrue(insideResult.isEmpty(), insideResult);
			assertTrue(outsideResult.isEmpty(), outsideResult);
		} finally {
			stop.set(true);
			pool.shutdownNow();
		}
	}
}
