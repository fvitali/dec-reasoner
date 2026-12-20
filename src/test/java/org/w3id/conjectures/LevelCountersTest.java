/*
 * SPDX-License-Identifier: MIT
 * LevelCountersTest.java - the counters per level of nesting of EvaluationStats, with exact values on small nested datasets.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.IntStream;

import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The counters per level of nesting ({@link EvaluationStats.Counter}): the level of a world is the number of contexts above it (the reality 0, the graphs of the dataset 1, a world cited in
 * one of them 2, and so on). The datasets are the chains of {@code NestedCounterpartsTest} cut to depth 2 and 3, with a shared world in each world so that the world cited inside another
 * one holds more than the graph it stands for and is a counterpart:
 * <ul>
 * <li>depth 2: Alice believes {@code :g1}, in which Bruno believes {@code :g2} and a shared {@code :sh} is cited. Worlds: the reality; at level 1 {@code :g1}, {@code :g2}, {@code :sh};
 * at level 2 {@code :g2} as {@code :g1} cites it (it holds the rule of {@code :sh}, so it is a counterpart) and {@code :sh} as cited in {@code :g1};</li>
 * <li>depth 3: {@code :g2} cites {@code :g3} and a shared {@code :sh2}. Level 1: five graphs; level 2: {@code :g2} in {@code :g1}, {@code :sh} in {@code :g1}, {@code :g3} in the real
 * {@code :g2} (it holds the rule of {@code :sh2}: a counterpart), {@code :sh2} in {@code :g2}; level 3: {@code :g3} in {@code :g2} in {@code :g1} (rules of both: a counterpart) and
 * {@code :sh2} there.</li>
 * </ul>
 * Every world is computed ({@code dec.eagerWorlds}). The counters of the closures, the runs, the memo and the pairs are also checked against the totals of the evaluation, which they
 * must add up to.
 */
class LevelCountersTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String PREFIXES = "PREFIX : <urn:example:>\nPREFIX dec: <http://w3id.org/conjectures/>\nPREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\n"
		+ "PREFIX owl: <http://www.w3.org/2002/07/owl#>\n";
	private static final String GOV = ":believes a dec:doxasticPredicate . [] dec:checkInconsistencies true .\n";
	private static final String DEPTH_2 = GOV + ":Alice :believes :g1 . GRAPH :g1 { :Bruno :believes :g2 . :sh a dec:sharedWorld . :a1 :v :one } GRAPH :g2 { :a2 :v :two } "
		+ "GRAPH :sh { :rule :v :shared }";
	private static final String DEPTH_3 = GOV + ":Alice :believes :g1 . GRAPH :g1 { :Bruno :believes :g2 . :sh a dec:sharedWorld . :a1 :v :one } "
		+ "GRAPH :g2 { :Dora :believes :g3 . :sh2 a dec:sharedWorld . :a2 :v :two } GRAPH :g3 { :a3 :v :three } GRAPH :sh { :rule :v :shared } GRAPH :sh2 { :rule2 :v :shared2 }";
	/** Two worlds that disagree through an OWL axiom of the reality. */
	private static final String DISJOINT = GOV + ":A owl:disjointWith :B . :Alice :believes :W1 . :Bob :believes :W2 . GRAPH :W1 { :x a :A } GRAPH :W2 { :x a :B }";

	@BeforeAll
	static void eager() {
		System.setProperty("dec.eagerWorlds", "true");
		// the counters of closures are the runs of the backend: an RDFS world closed by statement over the shared reality is not a run, so these counts are of the closures of before
		System.setProperty("dec.opt.sharedReality", "false");
	}

	@AfterAll
	static void lazy() {
		System.clearProperty("dec.eagerWorlds");
		System.clearProperty("dec.opt.sharedReality");
	}

	private static DecDataset load(String data, Reasoner reasoner) {
		DecDataset dataset = new DecDataset(null, false, false, 60000, reasoner, "0");
		update(dataset, data);
		return dataset;
	}

	private static void update(DecDataset dataset, String data) {
		dataset.begin(ReadWrite.WRITE);
		try {
			UpdateExec.dataset(dataset).update(UpdateFactory.create(PREFIXES + "INSERT DATA { " + data + " }")).execute();
			dataset.commit();
		} finally {
			dataset.end();
		}
	}

	/** The counters of the evaluation of the data, after the counterparts were asked for (the index of the counterparts is built when something needs it). */
	private static EvaluationStats stats(DecDataset dataset) {
		EvaluationStats stats;
		dataset.begin(ReadWrite.READ);
		try {
			stats = dataset.evaluation().stats();
		} finally {
			dataset.end();
		}
		MeasureRunner.count(dataset);
		return stats;
	}

	private static long[] at(EvaluationStats stats, EvaluationStats.Counter counter, int levels) {
		return IntStream.range(0, levels).mapToLong(level -> stats.level(counter, level)).toArray();
	}

	private static void assertLevels(long[] expected, EvaluationStats stats, EvaluationStats.Counter counter) {
		long[] seen = at(stats, counter, expected.length);
		assertEquals(java.util.Arrays.toString(expected), java.util.Arrays.toString(seen), counter.name());
		// nothing at a deeper level or outside a visit than the expected ones
		for (int slot = expected.length; slot < EvaluationStats.SLOTS; slot++) {
			assertEquals(0, stats.level(counter, slot), counter.name() + " at slot " + slot);
		}
	}

	private static long sum(EvaluationStats stats, EvaluationStats.Counter counter) {
		return IntStream.range(0, EvaluationStats.SLOTS).mapToLong(slot -> stats.level(counter, slot)).sum();
	}

	@Test
	void depthTwo() {
		DecDataset dataset = load(DEPTH_2, ReasonerRegistry.getRDFSReasoner());
		EvaluationStats stats = stats(dataset);
		assertLevels(new long[] { 1, 3, 2 }, stats, EvaluationStats.Counter.WORLDS);
		assertLevels(new long[] { 1, 3, 2 }, stats, EvaluationStats.Counter.VISITS);
		assertLevels(new long[] { 1, 3, 1 }, stats, EvaluationStats.Counter.CLOSURES);
		assertLevels(new long[] { 0, 0, 0 }, stats, EvaluationStats.Counter.REUSED);
		assertLevels(new long[] { 0, 0, 1 }, stats, EvaluationStats.Counter.COUNTERPARTS);
		assertLevels(new long[] { 0, 0, 1 }, stats, EvaluationStats.Counter.COUNTERPART_FORMS);
		// the pairs of the controls: level 1 has the reality and three graphs (3 with the reality, 3 between the graphs); level 2 is the container :g1 and its two worlds, of which the
		// shared one takes no part: one pair with the container
		assertLevels(new long[] { 0, 3, 0 }, stats, EvaluationStats.Counter.PAIRS_SIBLINGS);
		assertLevels(new long[] { 0, 3, 1 }, stats, EvaluationStats.Counter.PAIRS_CONTEXT);
		// the statements the closures were given: the reality has the one written there, the world :g2 in :g1 its own and the rule it receives from the shared world
		assertEquals(1, stats.level(EvaluationStats.Counter.TRIPLES_IN, 0));
		assertEquals(2, stats.level(EvaluationStats.Counter.TRIPLES_IN, 2));
		assertEquals(1, stats.level(EvaluationStats.Counter.SIZED, 0));
		assertEquals(1, stats.level(EvaluationStats.Counter.SIZED, 2));
		totals(stats);
		assertEquals(1, dataset.evaluationsMade());
		dataset.close();
	}

	@Test
	void depthThree() {
		DecDataset dataset = load(DEPTH_3, ReasonerRegistry.getRDFSReasoner());
		EvaluationStats stats = stats(dataset);
		assertLevels(new long[] { 1, 5, 4, 2 }, stats, EvaluationStats.Counter.WORLDS);
		assertLevels(new long[] { 1, 5, 4, 2 }, stats, EvaluationStats.Counter.VISITS);
		assertLevels(new long[] { 1, 5, 2, 1 }, stats, EvaluationStats.Counter.CLOSURES);
		// the world :g3 in :g2 in :g1 takes its closure from the memo: the same graph with the same input was computed
		assertLevels(new long[] { 0, 0, 0, 1 }, stats, EvaluationStats.Counter.REUSED);
		assertLevels(new long[] { 0, 0, 2, 1 }, stats, EvaluationStats.Counter.COUNTERPARTS);
		assertLevels(new long[] { 0, 0, 2, 1 }, stats, EvaluationStats.Counter.COUNTERPART_FORMS);
		// level 1: the reality and five graphs, 5 pairs with the reality and 10 between the graphs; level 2: :g1 and :g2 with one non-shared world each; level 3: :g2 in :g1 and :g3
		assertLevels(new long[] { 0, 10, 0, 0 }, stats, EvaluationStats.Counter.PAIRS_SIBLINGS);
		assertLevels(new long[] { 0, 5, 2, 1 }, stats, EvaluationStats.Counter.PAIRS_CONTEXT);
		totals(stats);
		dataset.close();
	}

	/** One run of the backend for every closure when it is run once (as Jena does), and the closures counted at their level add up to the total. */
	private static void totals(EvaluationStats stats) {
		assertEquals(stats.visits(), sum(stats, EvaluationStats.Counter.VISITS));
		assertEquals(stats.closures(), sum(stats, EvaluationStats.Counter.CLOSURES));
		assertEquals(stats.reused(), sum(stats, EvaluationStats.Counter.REUSED));
		assertEquals(stats.backendRuns(), sum(stats, EvaluationStats.Counter.BACKEND_RUNS));
		assertEquals(sum(stats, EvaluationStats.Counter.CLOSURES), sum(stats, EvaluationStats.Counter.BACKEND_RUNS));
		assertEquals(sum(stats, EvaluationStats.Counter.CLOSURES), sum(stats, EvaluationStats.Counter.SIZED));
		assertEquals(1, IntStream.range(0, EvaluationStats.SLOTS).mapToLong(slot -> stats.level(EvaluationStats.Counter.MAX_RUNS, slot)).max().getAsLong());
		for (int slot = 0; slot < EvaluationStats.SLOTS; slot++) {
			assertTrue(stats.level(EvaluationStats.Counter.TRIPLES_OUT, slot) >= stats.level(EvaluationStats.Counter.TRIPLES_IN, slot));
			assertTrue(stats.level(EvaluationStats.Counter.TRIPLES_MAX, slot) <= stats.level(EvaluationStats.Counter.TRIPLES_OUT, slot));
		}
		assertEquals(stats.pairsToUnite(), sum(stats, EvaluationStats.Counter.PAIRS_TO_UNITE));
		assertEquals(stats.pairsCut(), sum(stats, EvaluationStats.Counter.PAIRS_CUT));
	}

	/** Run to its fixed point, a closure takes more than one run: the runs are counted at the level of the world, the most one closure needed is kept. */
	@Test
	void fixedPoint() {
		System.setProperty("dec.opt.fixedPoint", "true");
		try {
			DecDataset dataset = load(DEPTH_2, ReasonerRegistry.getRDFSReasoner());
			EvaluationStats stats = stats(dataset);
			assertEquals(stats.backendRuns(), sum(stats, EvaluationStats.Counter.BACKEND_RUNS));
			assertTrue(sum(stats, EvaluationStats.Counter.BACKEND_RUNS) > sum(stats, EvaluationStats.Counter.CLOSURES));
			assertTrue(stats.level(EvaluationStats.Counter.MAX_RUNS, 1) >= 2);
			assertLevels(new long[] { 1, 3, 2 }, stats, EvaluationStats.Counter.WORLDS);
			dataset.close();
		} finally {
			System.clearProperty("dec.opt.fixedPoint");
		}
	}

	/** The unions asked of the backend are counted at the level of the pair, and add up to the total of the evaluation. */
	@Test
	void pairsOfAnOwlControl() {
		DecDataset dataset = load(DISJOINT, ReasonerRegistry.getOWLMiniReasoner());
		EvaluationStats stats = stats(dataset);
		// level 1: the reality and the two worlds
		assertLevels(new long[] { 0, 1, 0 }, stats, EvaluationStats.Counter.PAIRS_SIBLINGS);
		assertLevels(new long[] { 0, 2, 0 }, stats, EvaluationStats.Counter.PAIRS_CONTEXT);
		assertTrue(stats.level(EvaluationStats.Counter.PAIRS_TO_UNITE, 1) >= 1);
		assertEquals(0, stats.level(EvaluationStats.Counter.PAIRS_TO_UNITE, 0));
		assertEquals(0, stats.level(EvaluationStats.Counter.PAIRS_TO_UNITE, 2));
		assertTrue(stats.pairsToUnite() > 0);
		assertEquals(stats.pairsToUnite(), sum(stats, EvaluationStats.Counter.PAIRS_TO_UNITE));
		assertEquals(stats.pairsCut(), sum(stats, EvaluationStats.Counter.PAIRS_CUT));
		dataset.close();
	}

	/** The evaluations of a dataset: reading the same state again is not one, an update is. */
	@Test
	void evaluationsOfADataset() {
		DecDataset dataset = load(DEPTH_2, ReasonerRegistry.getRDFSReasoner());
		stats(dataset);
		stats(dataset);
		assertEquals(1, dataset.evaluationsMade());
		update(dataset, ":Carol :believes :g2");
		stats(dataset);
		assertEquals(2, dataset.evaluationsMade());
		dataset.close();
	}

	/** The keys written to the file of a cell: only the counters that are not zero, by level. */
	@Test
	void keysOfTheCell() {
		DecDataset dataset = load(DEPTH_3, ReasonerRegistry.getRDFSReasoner());
		EvaluationStats stats = stats(dataset);
		assertEquals(Long.valueOf(2), stats.levelCounters().get("level.2.counterparts"));
		assertEquals(Long.valueOf(2), stats.levelCounters().get("level.3.worlds"));
		assertTrue(!stats.levelCounters().containsKey("level.0.counterparts"));
		dataset.close();
	}
}
