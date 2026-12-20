/*
 * SPDX-License-Identifier: MIT
 * IncrementalEvaluationTest.java - an update recomputes what it touched and nothing else (step 3 of INVALIDAZIONE.md).
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The answers of an incremental evaluation are those of one from nothing ({@code IncrementalDifferentialTest}); these tests say that it is also
 * cheaper, which no comparison of the answers can tell (an evaluation that closes every world again answers the same). They count the closures
 * of the backend and the occurrences taken from the memo with {@link EvaluationStats}, on a small dataset where the worlds that an update
 * reaches can be counted by hand: a doxastic world, an epistemic world that gives to the reality, and a graph that nobody cites.
 */
class IncrementalEvaluationTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	/** The counts are those of the closures by statement of the RDFS backend ({@link RdfsClosure}), which give the fixed point and are used only with the option {@code dec.opt.fixedPoint} (default: one run of the backend for every world): the option is switched on for the class. */
	@BeforeAll
	static void fixedPointOn() {
		System.setProperty("dec.opt.fixedPoint", "true");
	}

	@AfterAll
	static void fixedPointOff() {
		System.clearProperty("dec.opt.fixedPoint");
	}

	private static final String PREFIXES = "PREFIX : <urn:example:>\nPREFIX dec: <http://w3id.org/conjectures/>\nPREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\n"
		+ "PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>\n";
	private static final String DATA = """
		INSERT DATA {
		  :believes a dec:doxasticPredicate . :knows a dec:epistemicPredicate .
		  :C rdfs:subClassOf :D .
		  :Alice :believes :W1 . :Bob :knows :W2 .
		  GRAPH :W1 { :a1 a :C }
		  GRAPH :W2 { :a2 a :C . :C rdfs:subClassOf :D }
		  GRAPH :W3 { :a3 a :C }
		}""";

	private DecDataset dataset;

	@BeforeEach
	void load() {
		dataset = new DecDataset(null, false, false, 60000, ReasonerRegistry.getRDFSReasoner(), "0");
		update(DATA);
		stats();
	}

	private void update(String text) {
		dataset.begin(ReadWrite.WRITE);
		try {
			UpdateExec.dataset(dataset).update(UpdateFactory.create(PREFIXES + text)).execute();
			dataset.commit();
		} finally {
			dataset.end();
		}
	}

	/** The counters of the evaluation that answers the next read, made if the store changed since the last one. */
	private EvaluationStats stats() {
		dataset.begin(ReadWrite.READ);
		try {
			return dataset.evaluation().stats();
		} finally {
			dataset.end();
		}
	}

	@Test
	void theFirstEvaluationClosesEveryWorldThatInfers() {
		EvaluationStats cold = firstStats();
		assertEquals(0, cold.reused(), "nothing to reuse the first time");
		assertTrue(cold.closures() >= 3, "the reality and the worlds of the data are closed: " + cold);
	}

	private EvaluationStats firstStats() {
		DecDataset fresh = new DecDataset(null, false, false, 60000, ReasonerRegistry.getRDFSReasoner(), "0");
		fresh.begin(ReadWrite.WRITE);
		UpdateExec.dataset(fresh).update(UpdateFactory.create(PREFIXES + DATA)).execute();
		fresh.commit();
		fresh.end();
		fresh.begin(ReadWrite.READ);
		try {
			return fresh.evaluation().stats();
		} finally {
			fresh.end();
		}
	}

	@Test
	void anUpdateThatChangesNothingClosesNothing() {
		update("INSERT DATA { GRAPH :W1 { :a1 a :C } }");
		EvaluationStats stats = stats();
		assertEquals(0, stats.closures(), stats.toString());
		assertEquals(stats.visits(), stats.reused(), "every occurrence is taken from the memo: " + stats);
	}

	@Test
	void aWriteThatIsUndoneInTheSameUpdateClosesNothing() {
		update("DELETE DATA { GRAPH :W1 { :a1 a :C } } ; INSERT DATA { GRAPH :W1 { :a1 a :C } }");
		assertEquals(0, stats().closures());
	}

	@Test
	void aGraphNobodyCitesIsNotClosed() {
		update("INSERT DATA { GRAPH :W3 { :a3 :p :b3 } }");
		EvaluationStats stats = stats();
		assertEquals(0, stats.closures(), "a graph that nobody cites is verbatim: nothing infers in it and it gives nothing to anyone: " + stats);
	}

	@Test
	void aDoxasticWorldIsClosedAloneBecauseItGivesToNoOne() {
		update("INSERT DATA { GRAPH :W1 { :a1 :p :b1 } }");
		EvaluationStats stats = stats();
		assertEquals(1, stats.closures(), "only the occurrence of W1 in the reality: " + stats);
		assertTrue(stats.reused() > 0, stats.toString());
	}

	@Test
	void anEpistemicWorldIsClosedAgainWithTheRealityThatReceivesIt() {
		update("INSERT DATA { GRAPH :W2 { :a2 :p :b2 } }");
		EvaluationStats stats = stats();
		// W2 and the reality, which receives what W2 hands on, are computed again: two visits that are not taken from the memo. The counter of closures counts the runs of the
		// backend, and the RDFS reasoner is served by statement (RdfsClosure), which is not a run: of the two closures one is by statement and one is a run, so the counter says 1
		// (it says 2 with -Ddec.rdfsClosure=false, checked by E07-T036b). The count of 2 was written before the closures by statement were left out of it
		assertEquals(2, stats.visits() - stats.reused(), "W2 and the reality, which receives what W2 hands on, are computed again: " + stats);
		assertEquals(1, stats.closures(), "one of the two is a run of the backend, the other is by statement: " + stats);
	}

	@Test
	void whatAWorldAlreadyDerivesChangesNothingBelowIt() {
		// :a2 a :D follows in W2 from :a2 a :C and :C rdfs:subClassOf :D, both written in W2: W2 is computed again, hands on the same, and the reality is not
		update("INSERT DATA { GRAPH :W2 { :a2 a :D } }");
		EvaluationStats stats = stats();
		assertEquals(1, stats.closures(), "the cut: the reality receives the same content as before: " + stats);
	}

	@Test
	void aStatementOfTheRealityClosesTheRealityAndTheWorldsThatReceiveIt() {
		update("INSERT DATA { :x :q :y }");
		EvaluationStats stats = stats();
		assertEquals(1, stats.closures(), "only the reality: no world here is conjectural, so none receives it: " + stats);
	}

	@Test
	void theCountersOfAnEmptyDatasetAreZero() {
		update("CLEAR ALL");
		EvaluationStats stats = stats();
		assertEquals(0, stats.closures());
	}

	/** A dataset that is not the shared one, with the data inserted; the evaluation is read inside a read transaction by the caller. */
	private static DecDataset lazyWith(String data) {
		DecDataset lazy = new DecDataset(null, false, false, 60000, ReasonerRegistry.getRDFSReasoner(), "0");
		lazy.begin(ReadWrite.WRITE);
		UpdateExec.dataset(lazy).update(UpdateFactory.create(PREFIXES + "INSERT DATA {\n" + data + "}")).execute();
		lazy.commit();
		lazy.end();
		return lazy;
	}

	@Test
	void aWorldThatIsTheGraphItselfIsNotComputed() {
		// no axiom of the schema in the data: the inference cannot derive a citation. The occurrence of :W2 inside :W1 receives nothing and closes the same statements as
		// the graph :W2 does, so it is the graph (a counterpart exists only if it is different, decision of 2026-11-29): it is not computed to know it
		DecDataset lazy = lazyWith("""
			  :believes a dec:doxasticPredicate .
			  :Alice :believes :W1 .
			  GRAPH :W1 { :a1 :p :b1 . :Bob :believes :W2 }
			  GRAPH :W2 { :a2 :p :b2 }
			""");
		lazy.begin(ReadWrite.READ);
		try {
			EvaluationStats stats = lazy.evaluation().stats();
			assertEquals(4, stats.occurrences(), stats.toString());
			assertEquals(3, stats.visits(), "the reality and the two graphs of its context; the occurrence of :W2 inside :W1 is not computed: " + stats);
			org.apache.jena.graph.Node counterpartOf = org.apache.jena.graph.NodeFactory.createURI("http://w3id.org/conjectures/counterpartOf");
			assertTrue(!lazy.evaluation().namedView(org.apache.jena.graph.NodeFactory.createURI("http://w3id.org/conjectures/counterparts")).find(org.apache.jena.graph.Node.ANY,
				counterpartOf, org.apache.jena.graph.NodeFactory.createURI("urn:example:W2")).hasNext(), "and it has no counterpart");
			assertEquals(3, stats.visits(), "naming it did not compute it: " + stats);
		} finally {
			lazy.end();
		}
	}

	@Test
	void aCounterpartThatNobodyReadsIsComputedWhenSomethingAsksForIt() {
		// the shared world in :W1 gives the doxastic :W2 inside :W1 what the graph :W2 does not hold, and the one in :W2 does the same for :W3 inside :W2: both occurrences
		// are counterparts (they differ from their graphs). The first is needed to show :W1, the second only to show the counterpart of :W2: nobody reads it, so it waits
		DecDataset lazy = lazyWith("""
			  :believes a dec:doxasticPredicate .
			  :Alice :believes :W1 .
			  GRAPH :W1 { :a1 :p :b1 . :Bob :believes :W2 . :S1 a dec:sharedWorld }
			  GRAPH :W2 { :a2 :p :b2 . :Carl :believes :W3 . :S2 a dec:sharedWorld }
			  GRAPH :W3 { :a3 :p :b3 }
			  GRAPH :S1 { :s1 :q :r1 }
			  GRAPH :S2 { :s2 :q :r2 }
			""");
		lazy.begin(ReadWrite.READ);
		try {
			EvaluationStats stats = lazy.evaluation().stats();
			int before = stats.visits();
			org.apache.jena.graph.Node believes = org.apache.jena.graph.NodeFactory.createURI("urn:example:believes");
			String w2 = lazy.evaluation().namedView(org.apache.jena.graph.NodeFactory.createURI("urn:example:W1")).find(org.apache.jena.graph.NodeFactory.createURI("urn:example:Bob"),
				believes, org.apache.jena.graph.Node.ANY).next().getObject().getURI();
			assertTrue(w2.startsWith("http://w3id.org/conjectures/counterpart/"), "in :W1 the world :W2 is a counterpart: " + w2);
			assertEquals(before, stats.visits(), "showing :W1 and naming the counterpart of :W2 does not compute the one of :W3, that nobody reads: " + stats);
			assertTrue(before < stats.occurrences(), "an occurrence waits: " + stats);
			String w3 = lazy.evaluation().namedView(org.apache.jena.graph.NodeFactory.createURI(w2)).find(org.apache.jena.graph.NodeFactory.createURI("urn:example:Carl"),
				believes, org.apache.jena.graph.Node.ANY).next().getObject().getURI();
			assertTrue(w3.startsWith("http://w3id.org/conjectures/counterpart/"), "in the counterpart of :W2 the world :W3 is a counterpart too: " + w3);
			assertTrue(stats.visits() > before, "now the counterpart of :W3 is computed, when the view of the counterpart of :W2 asks for it: " + stats);
			// 12 occurrences, 11 visits. The occurrence left over is, with certainty (probe of E07-T040a, which lists the occurrences that Permeation has computed and those it
			// has not), R/:W2/:W3: the world :W3 cited inside the graph :W2 itself, not inside :W1 (path reality, :W2, :W3). It is a doxastic occurrence, not a shared one: the three
			// occurrences of kind shared (:S1 inside :W1, :S2 inside :W2 and inside :W1/:W2) are all computed. Its counterpart is named (the view of :W2 gives a
			// counterpart for :W3, and naming does not compute, as in the test before) but nobody reads the view of that counterpart, so it waits; reading the view of :W2 does not
			// compute it either. The occurrence R/:W1/:W2/:W3 is computed because the test read the view of the counterpart of :W2 inside :W1.
			assertEquals(stats.occurrences() - 1, stats.visits(), "and nothing else waits but the occurrence of :W3 inside the graph :W2, whose view nobody reads: " + stats);
		} finally {
			lazy.end();
		}
	}

	@Test
	void aCounterpartThatReceivesSomethingIsComputedToBeNamed() {
		// a conjectural :W2 receives what :W1 holds, which the graph :W2 does not: the answer names it, so it is computed with the view of the world that cites it
		DecDataset lazy = lazyWith("""
			  :supposes a dec:conjecturalPredicate .
			  :Alice :supposes :W1 .
			  GRAPH :W1 { :a1 :p :b1 . :Bob :supposes :W2 }
			  GRAPH :W2 { :a2 :p :b2 }
			""");
		lazy.begin(ReadWrite.READ);
		try {
			org.apache.jena.graph.Node counterpartOf = org.apache.jena.graph.NodeFactory.createURI("http://w3id.org/conjectures/counterpartOf");
			String name = lazy.evaluation().namedView(org.apache.jena.graph.NodeFactory.createURI("http://w3id.org/conjectures/counterparts")).find(org.apache.jena.graph.Node.ANY,
				counterpartOf, org.apache.jena.graph.NodeFactory.createURI("urn:example:W2")).next().getSubject().getURI();
			assertTrue(lazy.evaluation().namedView(org.apache.jena.graph.NodeFactory.createURI(name)).contains(org.apache.jena.graph.Triple.create(
				org.apache.jena.graph.NodeFactory.createURI("urn:example:a1"), org.apache.jena.graph.NodeFactory.createURI("urn:example:p"),
				org.apache.jena.graph.NodeFactory.createURI("urn:example:b1"))), "a conjectural counterpart receives the content of the world that cites it");
		} finally {
			lazy.end();
		}
	}

	@Test
	void anUpdateOfContentTakesTheTreeOfTheWorldsFromTheEvaluationBefore() {
		update("INSERT DATA { GRAPH :W1 { :a1 :p :b1 } }");
		assertEquals(1, stats().treesReused(), "no citation, declaration or reification was touched");
		update("INSERT DATA { :C rdfs:subClassOf :E }");
		assertEquals(1, stats().treesReused(), "a statement of the reality that is not a declaration of the tree");
		update("DELETE DATA { GRAPH :W2 { :a2 a :C } }");
		assertEquals(1, stats().treesReused(), "a deletion of content");
	}

	@Test
	void anUpdateOfStructureBuildsTheTreeAgain() {
		update("INSERT DATA { :Carl :believes :W3 }");
		assertEquals(0, stats().treesReused(), "a new citation: a new world");
		update("DELETE DATA { :Carl :believes :W3 }");
		assertEquals(0, stats().treesReused(), "a citation less");
		update("INSERT DATA { :thinks a dec:doxasticPredicate }");
		assertEquals(0, stats().treesReused(), "a declaration of the reality");
		update("INSERT DATA { GRAPH :W4 { :a4 a :C } }");
		assertEquals(0, stats().treesReused(), "a graph that did not exist");
		update("INSERT DATA { GRAPH :W1 { :a1 :believes :W3 } }");
		assertEquals(0, stats().treesReused(), "a citation inside a world");
		update("INSERT DATA { :n a rdf:Statement ; rdf:subject :s ; rdf:predicate :p ; rdf:object :o }");
		assertEquals(0, stats().treesReused(), "the components of a reification");
	}

	@Test
	void theTreeTakenFromTheEvaluationBeforeStopsBeingTakenWhenTheLastEvaluationFailedToKeepIt() {
		update("INSERT DATA { GRAPH :W1 { :a1 :p :b1 } }");
		assertEquals(1, stats().treesReused());
		update("INSERT DATA { GRAPH :W1 { :a1 :p :b2 } }");
		assertEquals(1, stats().treesReused(), "a tree copied from a copy is kept in turn");
	}
}
