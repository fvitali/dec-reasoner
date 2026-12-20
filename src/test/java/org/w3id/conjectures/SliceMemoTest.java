/*
 * SPDX-License-Identifier: MIT
 * SliceMemoTest.java - the stable packing of the groups and the memory of the slices already closed.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMicroReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The two parts of the memory of the slices ({@link SliceMemo}): the packing of the groups in slices, which must give the same slice to the same groups whatever the other groups are (a group that
 * grows by one statement changes one slice, not all of them), and the memory itself, which must give a closure the runs that an earlier closure of the evaluation made on the same content, with the
 * blank nodes that the backend invented renamed so that two worlds never hold one of them. The worlds are small and the size of the slices is lowered ({@value SliceMemo#SIZE_PROPERTY}) so that the
 * stable packing acts on them. The comparison with the closures made without the memory, on random worlds, is {@code SliceMemoDifferentialTest}.
 */
class SliceMemoTest {
	private static final String EX = "urn:example:memo:";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";

	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	static Stream<String> profiles() {
		return Stream.of(RDFSRuleReasonerFactory.URI, OWLMicroReasonerFactory.URI, OWLMiniReasonerFactory.URI, OWLFBRuleReasonerFactory.URI);
	}

	@BeforeEach
	void settings() {
		System.setProperty(Slicing.PROPERTY, "true");
		System.setProperty(Slicing.MIN_PROPERTY, "12");
		System.setProperty(Slicing.SLICES_PROPERTY, "4");
		System.setProperty(SliceMemo.SIZE_PROPERTY, "10");
	}

	@AfterEach
	void restore() {
		System.clearProperty(Slicing.PROPERTY);
		System.clearProperty(Slicing.MIN_PROPERTY);
		System.clearProperty(Slicing.SLICES_PROPERTY);
		System.clearProperty(SliceMemo.SIZE_PROPERTY);
		System.clearProperty(SliceMemo.PROPERTY);
		Slicing.observer = null;
	}

	private static Node ex(String name) {
		return NodeFactory.createURI(EX + name);
	}

	private static Node uri(String iri) {
		return NodeFactory.createURI(iri);
	}

	private static Triple t(Node s, Node p, Node o) {
		return Triple.create(s, p, o);
	}

	/** A schema with a domain and a range, and {@code individuals} individuals with three statements each (a type, a friend, a name): one group each, no ties between them. */
	private static Graph world(int individuals, Triple... more) {
		Graph graph = GraphFactory.createDefaultGraph();
		graph.add(t(ex("knows"), uri(RDFS + "domain"), ex("Person")));
		graph.add(t(ex("knows"), uri(RDFS + "range"), ex("Person")));
		graph.add(t(ex("Person"), uri(RDFS + "subClassOf"), ex("Agent")));
		for (int i = 0; i < individuals; i++) {
			graph.add(t(ex("i" + i), uri(RDF + "type"), ex("Person")));
			graph.add(t(ex("i" + i), ex("knows"), ex("f" + i)));
			graph.add(t(ex("i" + i), ex("name"), NodeFactory.createLiteralString("n" + i)));
		}
		for (Triple extra : more) {
			graph.add(extra);
		}
		return graph;
	}

	private static Set<Set<Triple>> slicesOf(Graph graph, Reasoner backend) {
		Slicing.Plan plan = Slicing.plan(graph, backend, false);
		assertNotNull(plan, "the world is cut");
		Set<Set<Triple>> slices = new HashSet<>();
		for (Graph slice : plan.slices()) {
			slices.add(slice.find().toSet());
		}
		assertEquals(plan.slices().size(), slices.size(), "no two slices are the same");
		return slices;
	}

	@Test
	void theSliceOfAGroupDoesNotDependOnTheOtherGroups() {
		Reasoner backend = BaseReasoners.create(RDFSRuleReasonerFactory.URI, null, false);
		Graph before = world(120);
		// one group grows by a statement and one new group appears: the slices of the other groups are the same
		Graph after = world(120, t(ex("i7"), ex("note"), NodeFactory.createLiteralString("added")), t(ex("new"), uri(RDF + "type"), ex("Person")));
		Set<Set<Triple>> first = slicesOf(before, backend);
		Set<Set<Triple>> second = slicesOf(after, backend);
		Set<Set<Triple>> common = new HashSet<>(first);
		common.retainAll(second);
		assertTrue(first.size() >= 20, "many small slices: " + first.size());
		assertTrue(common.size() >= first.size() - 2, "all but the slices of the two groups that changed are the same: " + common.size() + " of " + first.size());
		// the same content in another order of insertion is the same slices
		assertEquals(first, slicesOf(world(120), backend));
	}

	@Test
	void withTheMemoOffThePackingIsAsItWas() {
		System.setProperty(SliceMemo.PROPERTY, "false");
		Reasoner backend = BaseReasoners.create(RDFSRuleReasonerFactory.URI, null, false);
		Slicing.Plan plan = Slicing.plan(world(120), backend, false);
		assertNotNull(plan);
		assertEquals(4, plan.slices().size(), "at most the slices that are asked, as before");
	}

	@Test
	void aGroupOverTheSizeIsASliceAlone() {
		Reasoner backend = BaseReasoners.create(RDFSRuleReasonerFactory.URI, null, false);
		Graph graph = world(120);
		for (int i = 0; i < 25; i++) {
			graph.add(t(ex("big"), ex("note"), NodeFactory.createLiteralString("big" + i)));
		}
		Slicing.Plan plan = Slicing.plan(graph, backend, false);
		assertNotNull(plan);
		long alone = plan.slices().stream().filter(slice -> slice.find().toList().stream().allMatch(x -> x.getSubject().equals(ex("big")))).count();
		assertEquals(1, alone, "the group of 25 statements is a slice by itself");
	}

	/** What the closure of a graph gave, with the counters of the runs on slices that it took. */
	private record Run(Graph deduced, long closed, long reused, long renamed) {
	}

	private static Run close(BackendClosure closure, Graph graph) {
		EvaluationStats stats = EvaluationStats.begin();
		try {
			Graph deduced = closure.deducedByBackend(graph);
			return new Run(deduced, stats.total(EvaluationStats.Counter.SLICES_CLOSED), stats.total(EvaluationStats.Counter.SLICES_REUSED), stats.total(EvaluationStats.Counter.SLICES_RENAMED));
		} finally {
			EvaluationStats.end();
		}
	}

	/** A closure that holds again the content of one that was made is not made again whole ({@code deducedBefore}), so the worlds here differ by a statement. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void twoWorldsThatDifferByTwoGroupsRunTheCommonSlicesOnce(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		BackendClosure closure = new BackendClosure(backend, new ClosureMemo().begin(), EvaluationStats.current(), true);
		Run first = close(closure, world(120, t(ex("i7"), ex("note"), NodeFactory.createLiteralString("a"))));
		assertNotNull(first.deduced());
		assertTrue(first.closed() > 0, "the first closure runs the slices");
		assertEquals(0, first.reused(), "and takes nothing: the memory is empty");
		Run second = close(closure, world(120, t(ex("i90"), ex("note"), NodeFactory.createLiteralString("b"))));
		assertNotNull(second.deduced());
		assertTrue(second.reused() > 0, "the second takes the runs of the slices they have in common");
		assertTrue(second.closed() < first.closed() / 3, "and runs only the others: " + second.closed() + " against " + first.closed());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void aWorldThatHoldsOneStatementMoreRunsTheSlicesThatChanged(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		BackendClosure closure = new BackendClosure(backend, new ClosureMemo().begin(), EvaluationStats.current(), true);
		Run first = close(closure, world(120));
		Run second = close(closure, world(120, t(ex("i7"), ex("note"), NodeFactory.createLiteralString("added"))));
		assertTrue(second.reused() > 0, "the slices that did not change are taken from the memory");
		assertTrue(second.closed() <= first.closed() / 4 + 4, "the others are few: " + second.closed() + " against " + first.closed());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void withTheMemoOffNothingIsKept(String profile) {
		System.setProperty(SliceMemo.PROPERTY, "false");
		Reasoner backend = BaseReasoners.create(profile, null, false);
		BackendClosure closure = new BackendClosure(backend, new ClosureMemo().begin(), EvaluationStats.current(), true);
		close(closure, world(120));
		Run second = close(closure, world(120));
		assertEquals(0, second.reused());
		assertEquals(0, second.closed(), "no counter when there is no memory");
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void theVerifyModeFindsTheRunsTheSame(String profile) {
		System.setProperty(SliceMemo.PROPERTY, "verify");
		Reasoner backend = BaseReasoners.create(profile, null, false);
		BackendClosure closure = new BackendClosure(backend, new ClosureMemo().begin(), EvaluationStats.current(), true);
		close(closure, world(120));
		Run second = close(closure, world(120, t(ex("i7"), ex("note"), NodeFactory.createLiteralString("added"))));
		assertTrue(second.reused() > 0);
	}

	/**
	 * The blank nodes that the backend invents are not shared by two worlds: on the random worlds of the slicing tests, with the schemas that make OWL Mini and Full invent nodes, a world and the
	 * same world with one statement more (the other slices are taken from the memory) have witnesses of their own, as many as the runs made (a validation of their union would otherwise read one
	 * witness where there are two). At least one world of the seeds must have been given a copy with blank nodes of its own.
	 */
	private static Graph graphOf(Triple... triples) {
		Graph graph = new SetGraph();
		for (Triple triple : triples) {
			graph.add(triple);
		}
		return graph;
	}

	private static Set<Node> blanks(Graph graph) {
		Set<Node> blanks = new HashSet<>();
		graph.find().forEachRemaining(x -> {
			if (x.getSubject().isBlank()) {
				blanks.add(x.getSubject());
			}
			if (x.getObject().isBlank()) {
				blanks.add(x.getObject());
			}
		});
		return blanks;
	}

	/**
	 * The renaming of the blank nodes that a backend invents, with a backend that is stubbed (a run that returns what it is made to): a closure that is given a run from the memory has blank
	 * nodes of its own, the same ones in every later run of the slice in that closure (a later run names the nodes of the earlier ones), and a run that was made after earlier runs were given from the
	 * memory is stored in the names of the others (a third closure that is given both has its own nodes in both).
	 */
	@Test
	void theBlankNodesOfARunAreRenamedForEveryClosureAndConsistentlyAcrossTheRunsOfASlice() {
		SliceMemo memo = new SliceMemo(SliceMemo.Mode.ON);
		Graph schema = graphOf(t(ex("S"), uri(RDFS + "subClassOf"), ex("T")));
		Graph slice = graphOf(t(ex("a"), uri(RDF + "type"), ex("S")));
		Graph input = graphOf(t(ex("S"), uri(RDFS + "subClassOf"), ex("T")), t(ex("a"), uri(RDF + "type"), ex("S")));
		Node w1 = NodeFactory.createBlankNode();
		Node w2 = NodeFactory.createBlankNode();
		Graph first = graphOf(t(ex("a"), ex("has"), w1), t(w1, uri(RDF + "type"), ex("T")));
		// the run 2 of the closure that makes it: about the node of run 1 and a new one
		Graph secondRun = graphOf(t(w1, ex("next"), w2), t(w2, uri(RDF + "type"), ex("U")));
		int[] made = { 0 };

		// closure A makes both runs
		SliceMemo.Session a = memo.open(schema, List.of(slice));
		Graph a1 = a.run(0, 1, input, () -> input, in -> {
			made[0]++;
			return first;
		}, null);
		Graph a2 = a.run(0, 2, input, () -> input, in -> {
			made[0]++;
			return secondRun;
		}, null);
		assertEquals(2, made[0]);
		assertEquals(first.find().toSet(), a1.find().toSet(), "the closure that makes a run has what it made");

		// closure B is given both
		SliceMemo.Session b = memo.open(graphOf(t(ex("S"), uri(RDFS + "subClassOf"), ex("T"))), List.of(graphOf(t(ex("a"), uri(RDF + "type"), ex("S")))));
		Graph b1 = b.run(0, 1, input, () -> input, in -> {
			throw new AssertionError("the run is in the memory");
		}, null);
		Graph b2 = b.run(0, 2, input, () -> input, in -> {
			throw new AssertionError("the run is in the memory");
		}, null);
		assertEquals(2, made[0]);
		assertEquals(1, blanks(b1).size());
		assertEquals(2, blanks(b2).size());
		Set<Node> common = new HashSet<>(blanks(a1));
		common.addAll(blanks(a2));
		common.retainAll(blanks(b1));
		common.retainAll(blanks(b2));
		assertTrue(common.isEmpty(), "no blank node in both closures");
		Node bw1 = blanks(b1).iterator().next();
		assertTrue(blanks(b2).contains(bw1), "the run 2 of the closure is about the node that its run 1 has");
		assertTrue(b2.contains(bw1, ex("next"), Node.ANY), "and says of it what the run 2 says of the node of the run 1");
		assertTrue(a1.isIsomorphicWith(b1), "the same run up to the names");
		assertTrue(a2.isIsomorphicWith(b2), "the same run 2 up to the names");

		// closure C is given the run 1, makes a run 3 about its node, and closure D is given runs 1 and 3: D's run 3 is about D's node of the run 1
		SliceMemo.Session c = memo.open(schema, List.of(slice));
		Graph c1 = c.run(0, 1, input, () -> input, in -> {
			throw new AssertionError("the run is in the memory");
		}, null);
		Node cw = blanks(c1).iterator().next();
		Node w3 = NodeFactory.createBlankNode();
		c.run(0, 3, input, () -> input, in -> graphOf(t(cw, ex("third"), w3)), null);
		SliceMemo.Session d = memo.open(schema, List.of(slice));
		Graph d1 = d.run(0, 1, input, () -> input, in -> {
			throw new AssertionError("the run is in the memory");
		}, null);
		Graph d3 = d.run(0, 3, input, () -> input, in -> {
			throw new AssertionError("the run is in the memory");
		}, null);
		Node dw = blanks(d1).iterator().next();
		assertTrue(d3.contains(dw, ex("third"), Node.ANY), "the run 3 stored by a closure that was given the run 1 is about the node of every closure");
		assertFalse(blanks(d1).contains(cw) || blanks(d3).contains(w3), "and the nodes are not the ones of the closure that made it");
		assertEquals(0, a.drain()[1]);
		assertTrue(d.drain()[1] >= 2);
	}
}
