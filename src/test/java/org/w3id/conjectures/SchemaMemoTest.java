/*
 * SPDX-License-Identifier: MIT
 * SchemaMemoTest.java - what is computed from a schema alone is kept by the content of the schema and gives what the computation gives.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@link SchemaMemo}, and {@link Slicing#fineWitness} through it, on the worlds of the witnesses of OWL Full. */
class SchemaMemoTest {
	private static final Object[][] WORLDS = { { "W01", WitnessMergeLabTest.W01 }, { "W03", WitnessMergeLabTest.W03 }, { "H1", WitnessMergeLabTest.H1 }, { "H2", WitnessMergeLabTest.H2 },
		{ "CRIT-hasValue", WitnessMergeLabTest.CRIT_HASVALUE }, { "CRIT-IFP", WitnessMergeLabTest.CRIT_IFP }, { "CRIT-FP", WitnessMergeLabTest.CRIT_FP } };

	@BeforeEach
	void fresh() {
		SchemaMemo.clear();
		SchemaMemo.enabled = true;
	}

	@AfterEach
	void restore() {
		SchemaMemo.enabled = true;
		SchemaMemo.clear();
	}

	private static List<Triple> schemaOf(String turtle) {
		Graph g = GraphFactory.createDefaultGraph();
		RDFDataMgr.read(g, new StringReader(WitnessMergeKit.PRE + turtle), null, Lang.TURTLE);
		List<Triple> schema = new ArrayList<>();
		g.find().forEachRemaining(t -> {
			if (Slicing.isSchema(t)) {
				schema.add(t);
			}
		});
		return schema;
	}

	@Test
	void theMemoryGivesWhatTheComputationGivesAndIsHitTheSecondTime() {
		Reasoner backend = WitnessMergeKit.full();
		for (Object[] named : WORLDS) {
			List<Triple> schema = schemaOf((String) named[1]);
			SliceSchema read = SliceSchema.of(schema);
			SchemaMemo.enabled = false;
			String plain = Slicing.fineWitness(schema, backend, read);
			SchemaMemo.enabled = true;
			long hits = SchemaMemo.HITS.get();
			long misses = SchemaMemo.MISSES.get();
			String first = Slicing.fineWitness(schema, backend, read);
			String second = Slicing.fineWitness(new ArrayList<>(schema), backend, read);
			assertEquals(plain == null, first == null, named[0] + ": refusal as computed");
			assertEquals(first, second, named[0] + ": the same answer from the memory");
			assertEquals(misses + 1, SchemaMemo.MISSES.get(), named[0] + ": one computation");
			assertEquals(hits + 1, SchemaMemo.HITS.get(), named[0] + ": one hit");
		}
	}

	@Test
	void anotherSchemaAndAnotherBackendAreAnotherKey() {
		long before = SchemaMemo.MISSES.get();
		List<Triple> a = schemaOf(WitnessMergeLabTest.W01);
		List<Triple> b = schemaOf(WitnessMergeLabTest.CRIT_FP);
		Reasoner full = WitnessMergeKit.full();
		Slicing.fineWitness(a, full, SliceSchema.of(a));
		Slicing.fineWitness(b, full, SliceSchema.of(b));
		Slicing.fineWitness(a, SharedBaseKit.backend(SharedBaseKit.PROFILES[3]), SliceSchema.of(a));
		assertEquals(3, SchemaMemo.MISSES.get() - before, "three keys, three computations");
	}

	@Test
	void aResultThatIsNotToBeKeptIsComputedAgain() {
		Reasoner backend = WitnessMergeKit.full();
		List<Triple> schema = schemaOf(WitnessMergeLabTest.W01);
		AtomicInteger runs = new AtomicInteger();
		for (int i = 0; i < 3; i++) {
			SchemaMemo.of("t", backend, schema, () -> new SchemaMemo.Kept<>(runs.incrementAndGet(), false));
		}
		assertEquals(3, runs.get());
		for (int i = 0; i < 3; i++) {
			SchemaMemo.of("t", backend, schema, () -> new SchemaMemo.Kept<>(runs.incrementAndGet(), true));
		}
		assertEquals(4, runs.get(), "kept: one run more, then hits");
	}

	@Test
	void aFailureIsNotKept() {
		Reasoner backend = WitnessMergeKit.full();
		List<Triple> schema = schemaOf(WitnessMergeLabTest.W01);
		AtomicInteger runs = new AtomicInteger();
		for (int i = 0; i < 2; i++) {
			try {
				SchemaMemo.of("f", backend, schema, () -> {
					runs.incrementAndGet();
					throw new IllegalStateException("moment");
				});
			} catch (IllegalStateException expected) {
				assertEquals("moment", expected.getMessage());
			}
		}
		assertEquals(2, runs.get());
	}

	@Test
	void manyThreadsOnOneSchemaComputeOnce() throws Exception {
		Reasoner backend = WitnessMergeKit.full();
		List<Triple> schema = schemaOf(WitnessMergeLabTest.W03);
		SliceSchema read = SliceSchema.of(schema);
		String alone;
		SchemaMemo.enabled = false;
		alone = Slicing.fineWitness(schema, backend, read);
		SchemaMemo.enabled = true;
		long misses = SchemaMemo.MISSES.get();
		ExecutorService pool = Executors.newFixedThreadPool(8);
		try {
			CountDownLatch go = new CountDownLatch(1);
			List<Future<String>> all = new ArrayList<>();
			for (int i = 0; i < 8; i++) {
				all.add(pool.submit(() -> {
					go.await();
					return Slicing.fineWitness(schema, backend, read);
				}));
			}
			go.countDown();
			for (Future<String> f : all) {
				String got = f.get(60, TimeUnit.SECONDS);
				assertEquals(alone == null, got == null);
			}
		} finally {
			pool.shutdownNow();
		}
		assertEquals(misses + 1, SchemaMemo.MISSES.get(), "one computation for eight threads");
		assertTrue(SchemaMemo.HITS.get() >= 7);
	}
}
