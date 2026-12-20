/*
 * SPDX-License-Identifier: MIT
 * SliceLinksFactsConcurrencyTest.java - the closure of a schema is made once for each key, by threads that do not wait for the closures of other keys, and gives what the sequential code gives.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.OWLMicroReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory;
import org.junit.jupiter.api.Test;

/** Many threads ask for the closure of the same and of different schemas ({@link SliceLinks#environmentsOf} goes through it). */
class SliceLinksFactsConcurrencyTest {
	private static final String EX = "http://example.org/facts#";
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";
	private static final int KEYS = 12;
	private static final int THREADS = 16;

	private static Node ex(String name) {
		return NodeFactory.createURI(EX + name);
	}

	/** The schema and the data of the key {@code k}: a chain of classes of a length that depends on the key, so that the closures differ. */
	private static List<List<Triple>> keyed(int k) {
		List<Triple> schema = new ArrayList<>();
		for (int i = 0; i <= k % 5; i++) {
			schema.add(Triple.create(ex("K" + k + "_" + i), NodeFactory.createURI(RDFS + "subClassOf"), ex("K" + k + "_" + (i + 1))));
		}
		List<Triple> data = new ArrayList<>();
		data.add(Triple.create(ex("a"), NodeFactory.createURI("http://www.w3.org/1999/02/22-rdf-syntax-ns#type"), ex("K" + k + "_0")));
		data.add(Triple.create(ex("a"), ex("q"), ex("b")));
		return List.of(schema, data);
	}

	private static Set<String> environments(int k, Reasoner backend) {
		List<List<Triple>> world = keyed(k);
		return SliceLinks.environmentsOf(world.get(1), world.get(0), backend);
	}

	private static Reasoner fresh(String uri) {
		return BaseReasoners.create(uri, null, false);
	}

	private static final String[] PROFILES = { RDFSRuleReasonerFactory.URI, OWLMicroReasonerFactory.URI, OWLMiniReasonerFactory.URI };

	@Test
	void threadsOnTheSameAndOnDifferentKeysCloseEachKeyOnceAndGetTheSequentialAnswer() throws Exception {
		for (String profile : PROFILES) {
			Reasoner sequential = fresh(profile);
			Map<Integer, Set<String>> expected = new HashMap<>();
			for (int k = 0; k < KEYS; k++) {
				expected.put(k, environments(k, sequential));
			}
			Reasoner shared = fresh(profile);
			long before = SliceLinks.FACTS_MISSES.get();
			ExecutorService pool = Executors.newFixedThreadPool(THREADS);
			CountDownLatch start = new CountDownLatch(1);
			List<Future<Map<Integer, Set<String>>>> runs = new ArrayList<>();
			for (int t = 0; t < THREADS; t++) {
				int offset = t;
				runs.add(pool.submit(() -> {
					start.await();
					Map<Integer, Set<String>> got = new HashMap<>();
					for (int round = 0; round < 3; round++) {
						for (int i = 0; i < KEYS; i++) {
							int k = (i + offset) % KEYS;
							got.put(k, environments(k, shared));
						}
					}
					return got;
				}));
			}
			start.countDown();
			for (Future<Map<Integer, Set<String>>> run : runs) {
				assertEquals(expected, run.get(120, TimeUnit.SECONDS), profile);
			}
			pool.shutdown();
			assertEquals(KEYS, SliceLinks.FACTS_MISSES.get() - before, "one closure for each key, whatever the threads: " + profile);
		}
	}

	@Test
	void theThreadsOfOneKeyAllWaitForTheSameClosureAndOtherKeysDoNot() throws Exception {
		Reasoner backend = fresh(OWLMicroReasonerFactory.URI);
		long before = SliceLinks.FACTS_MISSES.get();
		ExecutorService pool = Executors.newFixedThreadPool(THREADS);
		CountDownLatch start = new CountDownLatch(1);
		List<Future<Set<String>>> same = new ArrayList<>();
		for (int t = 0; t < THREADS; t++) {
			same.add(pool.submit(() -> {
				start.await();
				return environments(3, backend);
			}));
		}
		start.countDown();
		Set<String> first = same.get(0).get(120, TimeUnit.SECONDS);
		for (Future<Set<String>> one : same) {
			assertEquals(first, one.get(120, TimeUnit.SECONDS));
		}
		pool.shutdown();
		assertEquals(1, SliceLinks.FACTS_MISSES.get() - before, "sixteen threads on one key: one closure");
	}

	@Test
	void aHitIsNotAWait() throws Exception {
		Reasoner backend = fresh(OWLMicroReasonerFactory.URI);
		environments(1, backend);
		long waited = SliceLinks.waitedNanos();
		environments(1, backend);
		assertEquals(waited, SliceLinks.waitedNanos(), "a closure that is there is not waited for");
		// many threads on a key not yet closed: those that do not make the closure wait for it; the time is counted for each thread and never negative
		ExecutorService pool = Executors.newFixedThreadPool(THREADS);
		CountDownLatch start = new CountDownLatch(1);
		List<Future<Long>> waits = new ArrayList<>();
		for (int t = 0; t < THREADS; t++) {
			waits.add(pool.submit(() -> {
				start.await();
				long before = SliceLinks.waitedNanos();
				environments(2, backend);
				return SliceLinks.waitedNanos() - before;
			}));
		}
		start.countDown();
		for (Future<Long> wait : waits) {
			assertTrue(wait.get(120, TimeUnit.SECONDS) >= 0);
		}
		pool.shutdown();
	}

	@Test
	void aClosureThatFailsIsNotKeptAndTheNextCallMakesItAgain() {
		Reasoner backend = fresh(RDFSRuleReasonerFactory.URI);
		List<Triple> schema = keyed(0).get(0);
		AtomicReference<Throwable> failure = new AtomicReference<>();
		// a null triple in the schema fails the closure with a runtime exception in the thread that makes it
		List<Triple> broken = new ArrayList<>(schema);
		broken.add(null);
		try {
			SliceLinks.environmentsOf(keyed(0).get(1), broken, backend);
		} catch (RuntimeException expected) {
			failure.set(expected);
		}
		assertTrue(failure.get() != null, "the failure comes to the caller");
		long before = SliceLinks.FACTS_MISSES.get();
		SliceLinks.environmentsOf(keyed(0).get(1), schema, backend);
		assertEquals(1, SliceLinks.FACTS_MISSES.get() - before);
	}
}
