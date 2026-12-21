/*
 * SPDX-License-Identifier: MIT
 * SharedTreeTest.java - the occurrences of the tree that several contexts cite are made once: what is shared, what is not, and what the counters say.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The tree of the worlds built with the extended sharing ({@link SharedOccurrences.Sharing}): a graph that a conjectural world receives from the reality ({@code :Q :believes :B1} in the
 * reality is a citation of {@code :B1} inside every conjecture) is one occurrence for all the conjectures that cite it, doxastic or epistemic, which gives to every container that cites it; the
 * occurrences with a circular counterpart below them, which has the name of its chain of contexts, are not shared (the registry says which, and the next tree is made without them); with the
 * controls on, no occurrence is shared where a context other than the reality holds a shared world. The same evaluations are compared with the system property
 * {@value SharedOccurrences#TREE_PROPERTY} {@code true}, {@code false} (as it was before the extension) and {@code none} (one occurrence for every path): the counters say what is shared, the answers
 * are the same (and are compared on many more datasets, for the five reasoners, by {@code SharedCounterpartsDifferentialTest}).
 */
class SharedTreeTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String PREFIXES = """
		@prefix : <http://example.org/> .
		@prefix dec: <http://w3id.org/conjectures/> .
		@prefix owl: <http://www.w3.org/2002/07/owl#> .
		@prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
		:believes a dec:doxasticPredicate . :knows a dec:epistemicPredicate . :supposes a dec:conjecturalPredicate .
		""";
	private static final String NS = "http://example.org/";

	@AfterEach
	void clear() {
		System.clearProperty(SharedOccurrences.TREE_PROPERTY);
		System.clearProperty(SharedLevels.PROPERTY);
		System.clearProperty(BackendView.PROPERTY);
	}

	private static Graph realityOf(DatasetGraph dataset) {
		return dataset.getDefaultGraph();
	}

	private static DatasetGraph parse(String trig) {
		DatasetGraph dataset = DatasetGraphFactory.create();
		RDFParser.create().source(new StringReader(PREFIXES + trig)).lang(Lang.TRIG).parse(dataset);
		return dataset;
	}

	private record Built(WorldRegistry registry, DecWorld reality) {
	}

	/** The tree that the registry builds for the data with the sharing, link included. */
	private static Built build(String trig, SharedOccurrences.Sharing sharing) {
		DatasetGraph dataset = parse(trig);
		Graph reality = realityOf(dataset);
		Map<Node, Graph> named = new HashMap<>();
		dataset.listGraphNodes().forEachRemaining(g -> named.put(g, dataset.getGraph(g)));
		WorldRegistry registry = new WorldRegistry(Declarations.read(reality), named, DecUtils.DEFAULT_GRAPH_TYPE, UseCounterparts.AUTO, new DerivedCitations(), WorldAliases.none(), sharing,
			Deadline.NONE);
		return new Built(registry, registry.build(reality));
	}

	/** The child of a context that is the occurrence of a graph. */
	private static DecWorld child(DecWorld context, String name) {
		return context.children().values().stream().filter(world -> world.origins().contains(NodeFactory.createURI(NS + name))).findFirst().orElse(null);
	}

	private static final SharedOccurrences.Sharing EXTENDED = new SharedOccurrences.Sharing(true, true, false, Set.of());
	private static final SharedOccurrences.Sharing EXTENDED_WITH_CONTROLS = new SharedOccurrences.Sharing(true, true, true, Set.of());

	private static final String CONJECTURES = """
		:Q :supposes :W1 . :Q :supposes :W2 . :Q :believes :B1 . :Q :knows :E1 .
		:W1 { :Lois :believes :B2 } :W2 { :Lois :believes :B2 }
		:B1 { :b a :T } :B2 { :b a :T } :E1 { :e a :T }
		""";

	@Test
	void aGraphThatTheConjecturesReceiveIsOneOccurrenceForAllOfThem() {
		DecWorld reality = build(CONJECTURES, EXTENDED_WITH_CONTROLS).reality();
		DecWorld w1 = child(reality, "W1");
		DecWorld w2 = child(reality, "W2");
		DecWorld received = child(w1, "B1");
		assertNotNull(received, "a conjecture receives the citation of the reality and so has the world");
		assertTrue(received.isInterned());
		assertSame(received, child(w2, "B1"), "received by both: one occurrence");
		assertSame(child(w1, "B2"), child(w2, "B2"), "written by both: one occurrence, as before");
		assertEquals(1, reality.descendants().stream().filter(world -> world == received).count(), "the occurrence is listed once");
	}

	@Test
	void withoutTheExtensionOnlyWhatIsWrittenIsShared() {
		DecWorld reality = build(CONJECTURES, SharedOccurrences.Sharing.on()).reality();
		DecWorld w1 = child(reality, "W1");
		DecWorld w2 = child(reality, "W2");
		assertSame(child(w1, "B2"), child(w2, "B2"), "what each conjecture writes is shared as it always was");
		assertNotSame(child(w1, "B1"), child(w2, "B1"), "what they receive is one occurrence for each");
		assertNotSame(child(w1, "E1"), child(w2, "E1"), "and an epistemic world was never shared");
	}

	@Test
	void withoutSharingEveryPathHasItsOccurrence() {
		DecWorld reality = build(CONJECTURES, SharedOccurrences.Sharing.off()).reality();
		DecWorld w1 = child(reality, "W1");
		DecWorld w2 = child(reality, "W2");
		assertNotSame(child(w1, "B2"), child(w2, "B2"));
		assertFalse(child(w1, "B2").isInterned());
	}

	@Test
	void anEpistemicOccurrenceIsSharedAndGivesToEveryContainer() {
		DecWorld reality = build(CONJECTURES, EXTENDED_WITH_CONTROLS).reality();
		DecWorld w1 = child(reality, "W1");
		DecWorld w2 = child(reality, "W2");
		DecWorld e1 = child(w1, "E1");
		assertTrue(e1.isInterned());
		assertSame(e1, child(w2, "E1"));
		assertTrue(w1.donors().contains(e1), "the first container receives it");
		assertTrue(w2.donors().contains(e1), "and the second one too: an epistemic world gives to the context that cites it, whoever made the occurrence");
		assertEquals(w1.donors().stream().filter(donor -> donor == e1).count(), 1, "once");
		assertTrue(e1.donors().stream().noneMatch(donor -> donor == w1 || donor == w2), "it receives nothing from a container");
	}

	/** A base that leads to a circle: the circular counterpart has the name of its chain of contexts, so the base is one occurrence for every path. */
	private static final String LEADING_TO_A_CIRCLE = """
		:Q :believes :b0 . :Q :believes :c0 . :Q :supposes :W1 . :Q :supposes :W2 .
		:b0 { :A2 :believes :g1 . :b a :T } :c0 { :c a :T }
		:g1 { :A3 :believes :g2 } :g2 { :A4 :believes :g1 }
		""";

	@Test
	void aBaseThatLeadsToACircleIsNotShared() {
		Built first = build(LEADING_TO_A_CIRCLE, EXTENDED);
		assertFalse(first.registry().sharingHolds(), "the tree has an occurrence shared by paths that would give a circular counterpart one name");
		assertTrue(first.registry().circularBelowShared().contains("g:" + NS + "b0"), "the base that leads to the circle");
		assertFalse(first.registry().circularBelowShared().contains("g:" + NS + "c0"), "the other base does not");
		Built second = build(LEADING_TO_A_CIRCLE, EXTENDED.without(first.registry().circularBelowShared()));
		assertTrue(second.registry().sharingHolds());
		DecWorld w1 = child(second.reality(), "W1");
		DecWorld w2 = child(second.reality(), "W2");
		assertNotSame(child(w1, "b0"), child(w2, "b0"), "one occurrence for every path");
		assertFalse(child(w1, "b0").isInterned());
		assertSame(child(w1, "c0"), child(w2, "c0"), "the one that leads to no circle is shared");
	}

	@Test
	void withTheControlsNoOccurrenceIsSharedWhereAConjectureHoldsASharedWorld() {
		String data = """
			:Q :supposes :W1 . :Q :supposes :W2 . :Q :believes :B1 .
			:W1 { :rulesW a dec:sharedWorld . :Lois :believes :B1 } :rulesW { :s a :T }
			:W2 { :Lois :believes :B1 } :B1 { :b a :T }
			""";
		DecWorld reality = build(data, EXTENDED_WITH_CONTROLS).reality();
		assertFalse(child(child(reality, "W1"), "B1").isInterned(), "the shared world of W1 reaches what W1 cites and no other conjecture: the worlds below W1 are its own");
		DecWorld withoutControls = child(build(data, EXTENDED).reality(), "W1");
		assertNotNull(withoutControls, "without the controls the shared world is part of the identity of the occurrence, and the worlds are shared as before");
	}

	// ---- the counters of an evaluation

	private record Result(Map<String, Set<String>> answers, long occurrences, long sharedCitations, long unsharedGraphs, long unionRuns) {
	}

	private static String mask(String row) {
		return row.replaceAll("_:[0-9a-fA-F]{8}-[0-9a-fA-F-]{27}|_:[0-9a-f]{32}", "_:loaded");
	}

	private static Set<String> rows(Graph graph) {
		Set<String> rows = new TreeSet<>();
		graph.find().forEachRemaining(t -> {
			if (!t.getPredicate().getURI().equals(DecUtils.decPrefix + "buildTime")) {
				rows.add(mask(t.toString()));
			}
		});
		return rows;
	}

	private static Result evaluate(String data, String tree) {
		if (tree != null) {
			System.setProperty(SharedOccurrences.TREE_PROPERTY, tree);
		}
		DecDataset dataset = new DecDataset(null, false, false, 120000, ReasonerRegistry.getOWLMiniReasoner(), "0");
		try {
			dataset.begin(ReadWrite.WRITE);
			DatasetGraph parsed = parse(data);
			parsed.find().forEachRemaining(dataset::add);
			dataset.commit();
			dataset.end();
			dataset.begin(ReadWrite.READ);
			try {
				Evaluation evaluation = dataset.evaluation();
				Map<String, Set<String>> answers = new TreeMap<>();
				answers.put("<default>", rows(evaluation.defaultView()));
				Set<Node> names = new TreeSet<>((a, b) -> a.toString().compareTo(b.toString()));
				names.addAll(evaluation.graphNames());
				evaluation.defaultView().find(Node.ANY, NodeFactory.createURI(DecUtils.counterpartOf), Node.ANY).forEachRemaining(t -> names.add(t.getSubject()));
				for (Node name : names) {
					answers.put(name.toString(), rows(evaluation.namedView(name)));
				}
				EvaluationStats s = evaluation.stats();
				return new Result(answers, s.occurrences(), s.total(EvaluationStats.Counter.SHARED_CITATIONS), s.total(EvaluationStats.Counter.UNSHARED_GRAPHS), s.unionRuns());
			} finally {
				dataset.end();
			}
		} finally {
			dataset.close();
			System.clearProperty(SharedOccurrences.TREE_PROPERTY);
		}
	}

	/** Conjectures that receive the reality, which cites the bases and an epistemic world; one base is inconsistent with the schema, the controls are on. */
	private static String manyConjectures(int conjectures) {
		StringBuilder data = new StringBuilder("[] dec:checkInconsistencies true . rdf:subject dec:closedFor :wings . :Bird owl:disjointWith :Fish .\n:Q :believes :B1 . :Q :believes :B2 . :Q :knows :E1 . :Q :knows :Bad .\n");
		for (int i = 1; i <= conjectures; i++) {
			data.append(":Q :supposes :W").append(i).append(" . :W").append(i).append(" { :Lois :believes :B").append(i % 2 + 1).append(" }\n");
		}
		data.append(":B1 { :Superman :wings 0 . :f a :Fish } :B2 { :Superman :wings 2 . :f a :Bird } :E1 { :Superman :wings 2 } :Bad { :f a :Bird . :f a :Fish }\n");
		return data.toString();
	}

	@Test
	void theCountersSayWhatIsSharedAndTheAnswersAreTheSame() {
		String data = manyConjectures(5);
		Result shared = evaluate(data, "true");
		Result before = evaluate(data, "false");
		Result none = evaluate(data, "none");
		assertEquals(none.answers(), shared.answers(), "the answers do not change");
		assertEquals(none.answers(), before.answers());
		assertTrue(shared.occurrences() < before.occurrences() && before.occurrences() <= none.occurrences(), "the tree is smaller: " + shared.occurrences() + ", " + before.occurrences() + ", " + none.occurrences());
		assertTrue(shared.sharedCitations() > 0, "citations found their occurrence made");
		assertEquals(0, none.sharedCitations());
		assertEquals(0, shared.unsharedGraphs());
	}

	@Test
	void aBaseThatLeadsToACircleIsCountedAndTheAnswersAreTheSame() {
		String data = LEADING_TO_A_CIRCLE.replace(":Q :believes :b0", "[] dec:checkInconsistencies true . :Q :believes :b0");
		// the counter of the occurrences is read when the evaluation ends: with the levels that are not built the controls make them later, so the count would depend on
		// when they are made, not on the sharing this test is about; the answers are the same (LazyNestedDifferentialTest)
		String lazy = System.getProperty(LazyLevel.PROPERTY);
		System.setProperty(LazyLevel.PROPERTY, "false");
		Result shared;
		Result none;
		try {
			shared = evaluate(data, "true");
			none = evaluate(data, "none");
		} finally {
			if (lazy == null) {
				System.clearProperty(LazyLevel.PROPERTY);
			} else {
				System.setProperty(LazyLevel.PROPERTY, lazy);
			}
		}
		assertEquals(none.answers(), shared.answers(), "the names of the circular counterparts are the ones of the chains");
		assertTrue(shared.unsharedGraphs() > 0, "the graphs of the occurrences that could not be shared are counted");
		assertTrue(shared.occurrences() <= none.occurrences());
	}
}
