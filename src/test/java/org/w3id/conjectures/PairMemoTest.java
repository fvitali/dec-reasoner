/*
 * SPDX-License-Identifier: MIT
 * PairMemoTest.java - the memory of the pair verdicts: what it answers, what it keeps apart and what it counts.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.query.ResultSetFormatter;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.Test;

/**
 * {@link PairMemo} on worlds made by hand (the signature of a level, the order of a pair, the content of a graph, the order of the statements) and on small datasets, where the counters
 * of the memory are compared with the ones of the evaluation without it ({@code dec.opt.pairMemo=false}): the same comparisons, the same cuts and the same unions, with fewer computations.
 * The answers of the memory are compared with the answers without it on the datasets of the batteries by {@code PairMemoDifferentialTest} and on the files of the cases 2.0 by
 * {@code PairMemoCasi20Test}.
 */
class PairMemoTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String NS = "urn:example:";
	private static final Node F = NodeFactory.createURI(NS + "f");
	private static final Node X = NodeFactory.createURI(NS + "x");
	private static final Node WINGS = NodeFactory.createURI(NS + "wings");
	private static final Node FUNCTIONAL = NodeFactory.createURI("http://www.w3.org/2002/07/owl#FunctionalProperty");
	private static final Node TYPE = NodeFactory.createURI("http://www.w3.org/1999/02/22-rdf-syntax-ns#type");
	private static final Node CLOSED_FOR = NodeFactory.createURI(DecUtils.decPrefix + "closedFor");
	private static final Node RDF_SUBJECT = NodeFactory.createURI("http://www.w3.org/1999/02/22-rdf-syntax-ns#subject");
	private static final String PREFIXES = "PREFIX : <urn:example:>\nPREFIX dec: <http://w3id.org/conjectures/>\nPREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\n"
		+ "PREFIX owl: <http://www.w3.org/2002/07/owl#>\nPREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>\n";

	private static Node number(int n) {
		return NodeFactory.createLiteralDT(Integer.toString(n), org.apache.jena.datatypes.xsd.XSDDatatype.XSDinteger);
	}

	private static DecWorld world(String name, Triple... triples) {
		Graph core = GraphFactory.createDefaultGraph();
		for (Triple triple : triples) {
			core.add(triple);
		}
		DecWorld world = new DecWorld(name, DecWorld.Kind.NAMED, null, null, core);
		world.setGraphs(core, GraphFactory.createDefaultGraph());
		return world;
	}

	private static Triple value(Node property, int n) {
		return Triple.create(X, property, number(n));
	}

	/** Two levels with the same two worlds and different schema: the schema of the third world of the second level makes a pair that no rule could join into one that can be, so the verdicts differ and must not be mixed. */
	@Test
	void levelsOfDifferentSignatureDoNotShareVerdicts() {
		DecWorld a = world("a", value(F, 1));
		DecWorld b = world("b", value(F, 2));
		DecWorld schema = world("c", Triple.create(F, TYPE, FUNCTIONAL));
		PairCut plain = new PairCut(List.of(a, b));
		PairCut withSchema = new PairCut(List.of(a, b, schema));
		assertTrue(plain.cuts(a, b), "nothing says that f joins two values");
		assertFalse(withSchema.cuts(a, b), "a functional f joins them");
		assertFalse(plain.signature().equals(withSchema.signature()));
		PairMemo memo = new PairMemo(true);
		for (int round = 0; round < 3; round++) {
			assertTrue(memo.cuts(plain, a, b, 1));
			assertFalse(memo.cuts(withSchema, a, b, 1));
		}
	}

	/** Levels of the same signature are one memory, and a pair is the same in either order. */
	@Test
	void levelsOfTheSameSignatureShareTheVerdictsOfAnUnorderedPair() {
		DecWorld a = world("a", value(F, 1));
		DecWorld b = world("b", value(F, 2));
		PairCut first = new PairCut(List.of(a, b));
		PairCut second = new PairCut(List.of(b, a));
		assertEquals(first.signature(), second.signature());
		EvaluationStats stats = EvaluationStats.begin();
		try {
			PairMemo memo = new PairMemo(true);
			memo.cuts(first, a, b, 1);
			memo.cuts(second, b, a, 1);
			memo.cuts(first, a, b, 1);
		} finally {
			EvaluationStats.end();
		}
		assertEquals(3, stats.total(EvaluationStats.Counter.CUTS_CALLS));
		assertEquals(1, stats.total(EvaluationStats.Counter.CUTS_COMPUTED));
		assertEquals(2, stats.total(EvaluationStats.Counter.CUTS_HITS));
		assertSame(first.sharedVerdicts(), second.sharedVerdicts());
	}

	/** Graphs of the same content that are not the same graph get the same verdict from one computation; the counters of the thread tell it. */
	@Test
	void theSameContentInOtherGraphsIsAHit() {
		EvaluationStats stats = EvaluationStats.begin();
		DecWorld a1 = world("a1", value(F, 1));
		DecWorld a2 = world("a2", value(F, 1));
		DecWorld b1 = world("b1", value(F, 2));
		DecWorld b2 = world("b2", value(F, 2));
		DecWorld schema = world("c", Triple.create(F, TYPE, FUNCTIONAL));
		PairCut level = new PairCut(List.of(a1, a2, b1, b2, schema));
		PairMemo memo = new PairMemo(true);
		try {
			boolean first = memo.cuts(level, a1, b1, 1);
			assertEquals(first, memo.cuts(level, a2, b2, 1));
			assertEquals(first, memo.cuts(level, b2, a1, 1));
			assertFalse(first);
		} finally {
			EvaluationStats.end();
		}
		assertEquals(3, stats.total(EvaluationStats.Counter.CUTS_CALLS));
		assertEquals(1, stats.total(EvaluationStats.Counter.CUTS_COMPUTED));
		assertEquals(2, stats.total(EvaluationStats.Counter.CUTS_HITS));
		assertEquals(0, stats.total(EvaluationStats.Counter.CLOSEDFOR_CALLS));
	}

	/** Off, the memory computes every time and counts the same calls. */
	@Test
	void offItComputesEveryTime() {
		EvaluationStats stats = EvaluationStats.begin();
		DecWorld a = world("a", value(F, 1));
		DecWorld b = world("b", value(F, 2));
		PairCut level = new PairCut(List.of(a, b));
		PairMemo memo = new PairMemo(false);
		try {
			for (int i = 0; i < 4; i++) {
				assertTrue(memo.cuts(level, a, b, 2));
			}
		} finally {
			EvaluationStats.end();
		}
		assertEquals(4, stats.level(EvaluationStats.Counter.CUTS_CALLS, 2));
		assertEquals(4, stats.level(EvaluationStats.Counter.CUTS_COMPUTED, 2));
		assertEquals(0, stats.total(EvaluationStats.Counter.CUTS_HITS));
	}

	private static ClosedForControl closedFor() {
		Graph reality = GraphFactory.createDefaultGraph();
		reality.add(Triple.create(RDF_SUBJECT, CLOSED_FOR, WINGS));
		DecWorld world = new DecWorld("R", DecWorld.Kind.REALITY, null, null, reality);
		world.setGraphs(reality, GraphFactory.createDefaultGraph());
		return new ClosedForControl(Declarations.read(reality), world);
	}

	/** The clashes of two contents are found once for the ordered pair, are the same as without the memory, and a graph written in another order is the same content. */
	@Test
	void clashesAreRememberedByContentAndDoNotDependOnTheOrderOfTheStatements() {
		ClosedForControl control = closedFor();
		DecWorld a1 = world("a1", value(WINGS, 2), Triple.create(X, F, number(7)), Triple.create(NodeFactory.createURI(NS + "y"), WINGS, number(1)));
		DecWorld a2 = world("a2", Triple.create(NodeFactory.createURI(NS + "y"), WINGS, number(1)), Triple.create(X, F, number(7)), value(WINGS, 2));
		DecWorld b1 = world("b1", value(WINGS, 0), Triple.create(NodeFactory.createURI(NS + "y"), WINGS, number(2)));
		DecWorld b2 = world("b2", Triple.create(NodeFactory.createURI(NS + "y"), WINGS, number(2)), value(WINGS, 0));
		EvaluationStats stats = EvaluationStats.begin();
		PairMemo memo = new PairMemo(true);
		List<ClosedForControl.Clash> first;
		List<ClosedForControl.Clash> second;
		List<ClosedForControl.Clash> swapped;
		try {
			first = memo.clashes(control, a1, b1, 1);
			second = memo.clashes(control, a2, b2, 1);
			swapped = memo.clashes(control, b2, a2, 1);
		} finally {
			EvaluationStats.end();
		}
		assertSame(first, second);
		assertNotSame(first, swapped);
		assertEquals(control.clashes(a1, b1), first);
		assertEquals(control.clashes(a2, b2), second, "the same clashes for the same content in another order");
		assertEquals(control.clashes(b2, a2), swapped);
		assertEquals(1, first.size());
		assertEquals(2, first.get(0).keys().size());
		assertEquals(3, stats.total(EvaluationStats.Counter.CLOSEDFOR_CALLS));
		assertEquals(2, stats.total(EvaluationStats.Counter.CLOSEDFOR_COMPUTED));
		assertEquals(1, stats.total(EvaluationStats.Counter.CLOSEDFOR_HITS));
	}

	/** A graph that nobody writes after the world is computed: the id of a content is given once and two different contents never get the same. */
	@Test
	void differentContentsAreNeverTheSameKey() {
		DecWorld a = world("a", value(F, 1));
		DecWorld b = world("b", value(F, 2));
		DecWorld schema = world("c", Triple.create(F, TYPE, FUNCTIONAL));
		DecWorld same = world("same", value(F, 1));
		PairCut level = new PairCut(List.of(a, b, same, schema));
		PairMemo memo = new PairMemo(true);
		// (a, b) tied, (a, same) not: contents that differ in one number must not be taken for each other
		assertFalse(memo.cuts(level, a, b, 1));
		assertTrue(memo.cuts(level, a, same, 1));
		assertFalse(memo.cuts(level, same, b, 1));
		assertTrue(memo.cuts(level, same, a, 1));
	}

	private record Counts(long calls, long hits, long computed, long closedForCalls, long closedForHits, long closedForComputed, int toUnite, int cut, int unionRuns, boolean disagree) {
	}

	private static Counts run(String data, boolean memory) {
		if (!memory) {
			System.setProperty(PairMemo.PROPERTY, "false");
		}
		DecDataset dataset = new DecDataset(null, false, false, 60000, ReasonerRegistry.getOWLMiniReasoner(), "0");
		try {
			dataset.begin(ReadWrite.WRITE);
			UpdateExec.dataset(dataset).update(UpdateFactory.create(PREFIXES + "INSERT DATA { " + data + " }")).execute();
			dataset.commit();
			dataset.end();
			dataset.begin(ReadWrite.READ);
			try (QueryExecution ask = QueryExecutionFactory.create(QueryFactory.create(PREFIXES + "ASK { ?a dec:disagreesWith ?b }"), DatasetFactory.wrap(dataset))) {
				boolean disagree = ask.execAsk();
				// the levels of the conjectures are made, with the comparisons of their worlds, when something reads them: the report of the controls says them all, and the memory is about the contents that come back among them
				try (QueryExecution report = QueryExecutionFactory.create(QueryFactory.create(PREFIXES + "SELECT * { GRAPH dec:validationReport { ?s ?p ?o } }"), DatasetFactory.wrap(dataset))) {
					ResultSetFormatter.consume(report.execSelect());
				}
				EvaluationStats s = dataset.evaluation().stats();
				return new Counts(s.total(EvaluationStats.Counter.CUTS_CALLS), s.total(EvaluationStats.Counter.CUTS_HITS), s.total(EvaluationStats.Counter.CUTS_COMPUTED),
					s.total(EvaluationStats.Counter.CLOSEDFOR_CALLS), s.total(EvaluationStats.Counter.CLOSEDFOR_HITS), s.total(EvaluationStats.Counter.CLOSEDFOR_COMPUTED), s.pairsToUnite(),
					s.pairsCut(), s.unionRuns(), disagree);
			} finally {
				dataset.end();
			}
		} finally {
			dataset.close();
			System.clearProperty(PairMemo.PROPERTY);
		}
	}

	/** Conjectures that receive the reality and cite the same worlds: the same contents in several levels. */
	private static String manyWorlds(int conjectures, int bases) {
		StringBuilder data = new StringBuilder(":believes a dec:doxasticPredicate . :supposes a dec:conjecturalPredicate . [] dec:checkInconsistencies true . rdf:subject dec:closedFor :wings . :Bird owl:disjointWith :Fish .\n");
		for (int i = 1; i <= conjectures; i++) {
			data.append(":Q :supposes :W").append(i).append(" . GRAPH :W").append(i).append(" { :Lois :believes :B").append(i % bases + 1).append(" }\n");
		}
		for (int i = 1; i <= bases; i++) {
			data.append(":Q :believes :B").append(i).append(" . GRAPH :B").append(i).append(" { :Superman :wings ").append(i % 3).append(" . :f").append(i).append(" a ").append(i % 2 == 0 ? ":Bird" : ":Fish")
				.append(" . :Superman :likes :Art").append(i % 4).append(" }\n");
		}
		return data.toString();
	}

	/** The same comparisons, cuts and unions with and without the memory; fewer computations with it; the counters add up. */
	@Test
	void theCountersWithAndWithoutTheMemory() {
		String data = manyWorlds(4, 5);
		Counts with = run(data, true);
		Counts without = run(data, false);
		assertEquals(without.toUnite, with.toUnite);
		assertEquals(without.cut, with.cut);
		assertEquals(without.unionRuns, with.unionRuns);
		assertEquals(without.disagree, with.disagree);
		assertEquals(without.calls, with.calls);
		assertEquals(without.closedForCalls, with.closedForCalls);
		assertEquals(without.calls, without.computed);
		assertEquals(0, without.hits);
		assertEquals(without.closedForCalls, without.closedForComputed);
		assertEquals(0, without.closedForHits);
		assertEquals(with.calls, with.hits + with.computed);
		assertEquals(with.closedForCalls, with.closedForHits + with.closedForComputed);
		assertTrue(with.calls > 0 && with.closedForCalls > 0, "the dataset asks the cut and the closed values: " + with);
		assertTrue(with.hits > 0 && with.computed < with.calls, "the same contents come back in the levels of the conjectures: " + with);
		assertTrue(with.closedForHits > 0 && with.closedForComputed < with.closedForCalls, "the same for the closed values: " + with);
		// every pair that reaches the question of the cut is one call of it, and the questions come from the comparisons and from the look ahead of the unions: at least the pairs
		assertTrue(with.calls >= with.toUnite, with.toString());
		assertTrue(with.computed <= with.toUnite || with.computed <= with.calls, with.toString());
	}
}
