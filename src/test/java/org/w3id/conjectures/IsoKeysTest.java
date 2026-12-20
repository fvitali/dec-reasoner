/*
 * SPDX-License-Identifier: MIT
 * IsoKeysTest.java - the keys of content up to the names of the blank nodes (C2 of E09-T141): what they share, what they never share, and the same answers with the switch on and off.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * {@code dec.opt.isoKeys} ({@link ContentKey#ISO_PROPERTY}): two graphs that are the same up to a one-to-one renaming of their blank nodes have the same key from {@link ContentKey.Keys#ofIso}, two that are not do not,
 * and a pair of graphs that hold a blank node in common (or a world whose blank node the signature of the level names) keeps the exact key, so that no verdict is ever shared by mistake. Every test asks the same of the
 * switch on and off: the answers of the controls (the validity of a graph, of a union, the cut of a pair, the clashes of a pair) are the same in both, only the number of computations changes. The keys are read from
 * {@code docs/paper/diagnosi-full-annidati-10k.md} section 11.2 (the interface), not from the code of the renaming.
 */
class IsoKeysTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String NS = "urn:example:iso:";
	private static final String OWL = "http://www.w3.org/2002/07/owl#";
	private static final Node F = uri("f");
	private static final Node P = uri("p");
	private static final Node Q = uri("q");
	private static final Node R = uri("r");
	private static final Node X = uri("x");
	private static final Node TYPE = NodeFactory.createURI("http://www.w3.org/1999/02/22-rdf-syntax-ns#type");
	private static final Node FUNCTIONAL = NodeFactory.createURI(OWL + "FunctionalProperty");
	private static final Node DISJOINT_WITH = NodeFactory.createURI(OWL + "disjointWith");
	private static final Node ON_PROPERTY = NodeFactory.createURI(OWL + "onProperty");
	private static final Node CLOSED_FOR = NodeFactory.createURI(DecUtils.decPrefix + "closedFor");
	private static final Node RDF_SUBJECT = NodeFactory.createURI("http://www.w3.org/1999/02/22-rdf-syntax-ns#subject");
	private static final Node WINGS = uri("wings");

	@AfterEach
	void restore() {
		System.clearProperty(ContentKey.ISO_PROPERTY);
		System.clearProperty(Slicing.PROPERTY);
	}

	private static Node uri(String name) {
		return NodeFactory.createURI(NS + name);
	}

	private static Node blank(String label) {
		return NodeFactory.createBlankNode(label);
	}

	private static Node number(int n) {
		return NodeFactory.createLiteralDT(Integer.toString(n), org.apache.jena.datatypes.xsd.XSDDatatype.XSDinteger);
	}

	private static Triple t(Node s, Node p, Node o) {
		return Triple.create(s, p, o);
	}

	private static Graph graph(Triple... triples) {
		Graph g = GraphFactory.createDefaultGraph();
		for (Triple triple : triples) {
			g.add(triple);
		}
		return g;
	}

	private static Graph graph(List<Triple> triples) {
		return graph(triples.toArray(Triple[]::new));
	}

	/** The switch on or off for the keys made after the call (a {@link ContentKey.Keys} reads it when it is made). */
	private static ContentKey.Keys keys(boolean on) {
		System.setProperty(ContentKey.ISO_PROPERTY, Boolean.toString(on));
		return new ContentKey.Keys();
	}

	/** A small graph of blank nodes: a chain with a literal, written with the labels given. */
	private static Graph chain(String first, String second) {
		return graph(t(blank(first), P, X), t(blank(first), Q, blank(second)), t(blank(second), R, number(1)));
	}

	// the keys of one graph

	/** Two graphs equal up to the names of the blank nodes have the same key with the switch on; off, or with the exact key, they have not. */
	@Test
	void graphsEqualUpToTheNamesOfTheBlankNodesShareTheKey() {
		Graph a = chain("a1", "a2");
		Graph b = chain("b1", "b2");
		ContentKey.Keys on = keys(true);
		assertEquals(on.ofIso(a), on.ofIso(b));
		assertEquals(on.ofIso(a).hashCode(), on.ofIso(b).hashCode());
		assertNotEquals(on.of(a), on.of(b), "the exact key is never up to the names: the memories that give back graphs with their nodes use it");
		ContentKey.Keys off = keys(false);
		assertNotEquals(off.ofIso(a), off.ofIso(b), "off, every key is exact");
		assertEquals(off.of(a), off.ofIso(a));
	}

	/** Graphs that differ are never the same key: a node with a name, a predicate, the shape of the blank nodes, a statement more. */
	@Test
	void graphsThatDifferHaveDifferentKeys() {
		ContentKey.Keys keys = keys(true);
		Graph base = chain("a1", "a2");
		Graph otherName = graph(t(blank("b1"), P, uri("y")), t(blank("b1"), Q, blank("b2")), t(blank("b2"), R, number(1)));
		Graph otherPredicate = graph(t(blank("b1"), P, X), t(blank("b1"), F, blank("b2")), t(blank("b2"), R, number(1)));
		Graph otherLiteral = graph(t(blank("b1"), P, X), t(blank("b1"), Q, blank("b2")), t(blank("b2"), R, number(2)));
		Graph otherDirection = graph(t(blank("b1"), P, X), t(blank("b2"), Q, blank("b1")), t(blank("b2"), R, number(1)));
		Graph oneMore = graph(t(blank("b1"), P, X), t(blank("b1"), Q, blank("b2")), t(blank("b2"), R, number(1)), t(blank("b2"), P, X));
		Graph noBlank = graph(t(uri("n1"), P, X), t(uri("n1"), Q, uri("n2")), t(uri("n2"), R, number(1)));
		for (Graph other : List.of(otherName, otherPredicate, otherLiteral, otherDirection, oneMore, noBlank)) {
			assertNotEquals(keys.ofIso(base), keys.ofIso(other));
		}
	}

	/** A graph without blank nodes has the same key in both ways, and the one that the switch off gives. */
	@Test
	void aGraphWithoutBlankNodesHasTheSameKeyInBothWays() {
		Graph g = graph(t(X, P, number(1)), t(X, Q, uri("y")));
		for (boolean on : new boolean[] { true, false }) {
			ContentKey.Keys keys = keys(on);
			assertEquals(keys.of(g), keys.ofIso(g));
		}
		assertEquals(keys(true).ofIso(g), keys(false).ofIso(graph(t(X, P, number(1)), t(X, Q, uri("y")))));
	}

	/** Nodes that nothing tells apart (twins) are renamed one to one: two twins are not one, and a graph with one is not the graph with two. */
	@Test
	void twinsAreCountedAndNotMerged() {
		ContentKey.Keys keys = keys(true);
		Graph two = graph(t(blank("t1"), P, X), t(blank("t2"), P, X));
		Graph twoOthers = graph(t(blank("u1"), P, X), t(blank("u2"), P, X));
		Graph one = graph(t(blank("v1"), P, X));
		Graph three = graph(t(blank("w1"), P, X), t(blank("w2"), P, X), t(blank("w3"), P, X));
		assertEquals(keys.ofIso(two), keys.ofIso(twoOthers));
		assertNotEquals(keys.ofIso(two), keys.ofIso(one));
		assertNotEquals(keys.ofIso(two), keys.ofIso(three));
	}

	/**
	 * A form that cannot tell two graphs apart must still not call them the same: a cycle of six blank nodes and two triangles have the same colours everywhere, and are not the same graph, so
	 * their keys are different whatever the labels are (the renaming is one to one, so the key is a graph that is the graph up to the names).
	 */
	@Test
	void graphsThatTheColouringCannotTellApartAreNotTakenForEqual() {
		ContentKey.Keys keys = keys(true);
		for (int seed = 0; seed < 20; seed++) {
			Random random = new Random(seed);
			List<String> labels = new ArrayList<>(List.of("n0", "n1", "n2", "n3", "n4", "n5"));
			Collections.shuffle(labels, random);
			List<Triple> cycle = new ArrayList<>();
			List<Triple> triangles = new ArrayList<>();
			for (int i = 0; i < 6; i++) {
				cycle.add(t(blank(labels.get(i)), P, blank(labels.get((i + 1) % 6))));
				int from = i / 3 * 3;
				triangles.add(t(blank(labels.get(i)), P, blank(labels.get(from + (i + 1) % 3))));
			}
			assertNotEquals(keys.ofIso(graph(cycle)), keys.ofIso(graph(triangles)), "seed " + seed);
		}
	}

	/** Random graphs, renamed at random (every blank node carries an id, so the colours tell them apart): the key is the same; one statement changed, the key is another. */
	@Test
	void randomGraphsKeepTheKeyUnderRenamingAndLoseItWhenOneStatementChanges() {
		ContentKey.Keys keys = keys(true);
		for (int seed = 0; seed < 40; seed++) {
			Random random = new Random(1000 + seed);
			int n = 3 + random.nextInt(6);
			List<Triple> triples = new ArrayList<>();
			for (int i = 0; i < n; i++) {
				triples.add(t(blank("g" + i), uri("id"), number(i)));
			}
			for (int k = 0; k < 2 * n; k++) {
				Node s = blank("g" + random.nextInt(n));
				Node o = random.nextBoolean() ? blank("g" + random.nextInt(n)) : uri("c" + random.nextInt(3));
				triples.add(t(s, uri("p" + random.nextInt(3)), o));
			}
			Graph original = graph(triples);
			List<Integer> order = new ArrayList<>();
			for (int i = 0; i < n; i++) {
				order.add(i);
			}
			Collections.shuffle(order, random);
			Map<Node, Node> names = new HashMap<>();
			for (int i = 0; i < n; i++) {
				names.put(blank("g" + i), blank("renamed-" + seed + "-" + order.get(i)));
			}
			List<Triple> renamed = new ArrayList<>();
			for (Triple triple : triples) {
				renamed.add(t(names.getOrDefault(triple.getSubject(), triple.getSubject()), triple.getPredicate(), names.getOrDefault(triple.getObject(), triple.getObject())));
			}
			assertEquals(keys.ofIso(original), keys.ofIso(graph(renamed)), "seed " + seed);
			List<Triple> changed = new ArrayList<>(renamed);
			changed.add(t(names.get(blank("g0")), uri("extra"), uri("c9")));
			assertNotEquals(keys.ofIso(original), keys.ofIso(graph(changed)), "seed " + seed);
		}
	}

	// the keys of two graphs

	/** The blank nodes that two graphs have in common: {@code disjoint} says so, and the same graph twice is not a node in common. */
	@Test
	void graphsShareNoBlankNodeOnlyIfTheyHaveNone() {
		ContentKey.Keys keys = keys(true);
		Graph a = graph(t(blank("s"), P, number(1)));
		Graph b = graph(t(blank("s"), Q, number(2)));
		Graph c = graph(t(blank("u"), Q, number(2)));
		Graph named = graph(t(X, Q, number(2)));
		assertFalse(keys.disjoint(a, b));
		assertTrue(keys.disjoint(a, c));
		assertTrue(keys.disjoint(a, named));
		assertTrue(keys.disjoint(a, a), "one graph twice");
		assertFalse(keys.disjoint(a, c, b), "the third has the node of the first");
	}

	/**
	 * The union of two graphs that hold a blank node in common is not the union of two others that hold none, even when each graph is the same as the other up to the names: the pair with the node in common
	 * keeps the exact key, the pair without any has the key up to the names.
	 */
	@Test
	void aPairWithABlankNodeInCommonKeepsTheExactKey() {
		ContentKey.Keys keys = keys(true);
		Graph sharedA = graph(t(blank("s"), P, number(1)));
		Graph sharedB = graph(t(blank("s"), Q, number(2)));
		Graph apartA = graph(t(blank("a1"), P, number(1)));
		Graph apartB = graph(t(blank("b1"), Q, number(2)));
		Graph apartA2 = graph(t(blank("a2"), P, number(1)));
		Graph apartB2 = graph(t(blank("b2"), Q, number(2)));
		assertNotEquals(keys.pairOf(sharedA, sharedB), keys.pairOf(apartA, apartB), "one blank node of the two is not two blank nodes");
		assertEquals(keys.pairOf(apartA, apartB), keys.pairOf(apartA2, apartB2));
		assertEquals(keys.pairOf(apartB, apartA), keys.pairOf(apartA2, apartB2), "a union has no order");
		assertEquals(keys.pairOf(sharedA, sharedB), keys.pairOf(sharedA, sharedB));
		Graph sharedA2 = graph(t(blank("s2"), P, number(1)));
		Graph sharedB2 = graph(t(blank("s2"), Q, number(2)));
		assertNotEquals(keys.pairOf(sharedA, sharedB), keys.pairOf(sharedA2, sharedB2), "the exact key: the node has another name");
		ContentKey.Keys off = keys(false);
		assertNotEquals(off.pairOf(apartA, apartB), off.pairOf(apartA2, apartB2), "off, every key is exact");
	}

	/** {@code unionOf} gives the three keys of a union of three in the order asked: up to the names if none of the three shares a node with another, else all exact. */
	@Test
	void theKeysOfAUnionOfThreeAreAllUpToTheNamesOrAllExact() {
		ContentKey.Keys keys = keys(true);
		Graph a1 = graph(t(blank("a1"), P, number(1)));
		Graph b1 = graph(t(blank("b1"), Q, number(2)));
		Graph c1 = graph(t(blank("c1"), R, number(3)));
		Graph a2 = graph(t(blank("a2"), P, number(1)));
		Graph b2 = graph(t(blank("b2"), Q, number(2)));
		Graph c2 = graph(t(blank("c2"), R, number(3)));
		assertEquals(keys.unionOf(a1, b1, c1), keys.unionOf(a2, b2, c2));
		Graph c3 = graph(t(blank("a1"), R, number(3)));
		Graph c4 = graph(t(blank("a2"), R, number(3)));
		assertNotEquals(keys.unionOf(a1, b1, c3), keys.unionOf(a2, b2, c4), "the third shares a node with the first: exact for all three");
	}

	// the answers of the controls

	private static DecWorld world(String name, Triple... triples) {
		Graph core = graph(triples);
		DecWorld world = new DecWorld(name, DecWorld.Kind.NAMED, null, null, core);
		world.setGraphs(core, GraphFactory.createDefaultGraph());
		return world;
	}

	private static DecWorld reality() {
		Graph core = GraphFactory.createDefaultGraph();
		DecWorld world = new DecWorld("reality", DecWorld.Kind.REALITY, null, null, core);
		world.setGraphs(core, GraphFactory.createDefaultGraph());
		return world;
	}

	private static OwlControl owl() {
		return new OwlControl(ReasonerRegistry.getOWLMiniReasoner(), reality(), Declarations.read(GraphFactory.createDefaultGraph()));
	}

	/** The disjointness of two classes in a world apart, and an individual with a blank name that has both (not valid) or one (valid). */
	private static Triple[] withClasses(String individual, boolean both) {
		List<Triple> triples = new ArrayList<>(List.of(t(uri("C"), DISJOINT_WITH, uri("D")), t(blank(individual), TYPE, uri("C"))));
		if (both) {
			triples.add(t(blank(individual), TYPE, uri("D")));
		}
		return triples.toArray(Triple[]::new);
	}

	/**
	 * The validity of a world by itself, asked for two worlds that are the same up to the names of a blank node: the same verdict in both, valid and not valid, with the switch on and off, and with the switch on the
	 * second is not validated again. A world that is another content (valid) is validated.
	 */
	@Test
	void theValidityOfAWorldBySelfIsTheSameAndIsMadeOnceForTheSameUpToTheNames() {
		long[] runsOn = new long[2];
		// the graphs are validated whole, so that each validation is one of the counter (the cut would count its pieces)
		System.setProperty(Slicing.PROPERTY, "false");
		for (boolean on : new boolean[] { true, false }) {
			keys(on);
			OwlControl control = owl();
			DecWorld invalid1 = world("invalid1", withClasses("i1", true));
			DecWorld invalid2 = world("invalid2", withClasses("i2", true));
			DecWorld valid = world("valid", withClasses("v1", false));
			EvaluationStats stats = EvaluationStats.begin();
			try {
				assertFalse(control.ofSelf(invalid1).isValid());
				assertFalse(control.ofSelf(invalid2).isValid());
				assertTrue(control.ofSelf(valid).isValid());
			} finally {
				EvaluationStats.end();
			}
			runsOn[on ? 0 : 1] = stats.validations(EvaluationStats.Validation.ALONE);
		}
		assertEquals(2, runsOn[0], "on: the second invalid world has the answer of the first");
		assertEquals(3, runsOn[1], "off: each world is validated");
	}

	/**
	 * The validity of a union: two worlds that hold a blank node in common are not valid together (it is both classes, each world has the disjointness), two that are the same up to the names but hold two blank
	 * nodes are valid. Whichever pair is asked first, with the switch on and off, the verdict is the one of the backend on the union itself, and the pair with the node in common is never answered with the
	 * verdict of the pair without.
	 */
	@Test
	void theVerdictOfAUnionIsTheOneOfTheBackendOnTheUnionItself() {
		for (boolean on : new boolean[] { true, false }) {
			for (boolean sharedFirst : new boolean[] { true, false }) {
				keys(on);
				OwlControl control = owl();
				Triple disjoint = t(uri("C"), DISJOINT_WITH, uri("D"));
				DecWorld sharedA = world("sharedA", disjoint, t(blank("s"), TYPE, uri("C")));
				DecWorld sharedB = world("sharedB", disjoint, t(blank("s"), TYPE, uri("D")));
				DecWorld apartA = world("apartA", disjoint, t(blank("a"), TYPE, uri("C")));
				DecWorld apartB = world("apartB", disjoint, t(blank("b"), TYPE, uri("D")));
				boolean shared;
				boolean apart;
				if (sharedFirst) {
					shared = control.ofUnion(sharedA, sharedB).isValid();
					apart = control.ofUnion(apartA, apartB).isValid();
				} else {
					apart = control.ofUnion(apartA, apartB).isValid();
					shared = control.ofUnion(sharedA, sharedB).isValid();
				}
				assertFalse(shared, "on=" + on + " sharedFirst=" + sharedFirst + ": the node is C and D");
				assertTrue(apart, "on=" + on + " sharedFirst=" + sharedFirst + ": two nodes");
			}
		}
	}

	/** The unions of two pairs that are the same up to the names and hold no node in common are validated once with the switch on and twice with it off, with the same verdict. */
	@Test
	void theUnionsOfPairsTheSameUpToTheNamesAreValidatedOnceWhenTheyShareNothing() {
		long[] runs = new long[2];
		for (boolean on : new boolean[] { true, false }) {
			keys(on);
			OwlControl control = owl();
			Triple disjoint = t(uri("C"), DISJOINT_WITH, uri("D"));
			DecWorld a1 = world("a1", disjoint, t(blank("a1"), TYPE, uri("C")));
			DecWorld b1 = world("b1", disjoint, t(blank("b1"), TYPE, uri("D")));
			DecWorld a2 = world("a2", disjoint, t(blank("a2"), TYPE, uri("C")));
			DecWorld b2 = world("b2", disjoint, t(blank("b2"), TYPE, uri("D")));
			EvaluationStats stats = EvaluationStats.begin();
			try {
				assertTrue(control.ofUnion(a1, b1).isValid());
				assertTrue(control.ofUnion(a2, b2).isValid());
			} finally {
				EvaluationStats.end();
			}
			runs[on ? 0 : 1] = stats.unionRuns();
		}
		assertEquals(1, runs[0]);
		assertEquals(2, runs[1]);
	}

	/** The verdict of the cut of a pair: for a pair that holds a node in common (the functional property joins the two values of it) it is not the one of the pair that holds two. */
	@Test
	void theCutOfAPairWithABlankNodeInCommonIsNotTheOneOfAPairWithout() {
		long[] computed = new long[2];
		for (boolean on : new boolean[] { true, false }) {
			keys(on);
			EvaluationStats stats = EvaluationStats.begin();
			try {
				DecWorld schema = world("schema", t(F, TYPE, FUNCTIONAL));
				DecWorld sharedA = world("sharedA", t(blank("s"), F, number(1)));
				DecWorld sharedB = world("sharedB", t(blank("s"), F, number(2)));
				DecWorld apartA = world("apartA", t(blank("t"), F, number(1)));
				DecWorld apartB = world("apartB", t(blank("u"), F, number(2)));
				DecWorld apartA2 = world("apartA2", t(blank("t2"), F, number(1)));
				DecWorld apartB2 = world("apartB2", t(blank("u2"), F, number(2)));
				PairCut level = new PairCut(List.of(sharedA, sharedB, apartA, apartB, apartA2, apartB2, schema));
				PairMemo memo = new PairMemo(true);
				for (int round = 0; round < 2; round++) {
					assertFalse(memo.cuts(level, sharedA, sharedB, 1), "on=" + on + ": the same node with two values");
					assertEquals(level.cuts(sharedA, sharedB), memo.cuts(level, sharedA, sharedB, 1));
					assertTrue(memo.cuts(level, apartA, apartB, 1), "on=" + on + ": two nodes");
					assertTrue(memo.cuts(level, apartB2, apartA2, 1));
					assertEquals(level.cuts(apartA, apartB), memo.cuts(level, apartA, apartB, 1));
				}
			} finally {
				EvaluationStats.end();
			}
			computed[on ? 0 : 1] = stats.total(EvaluationStats.Counter.CUTS_COMPUTED);
		}
		assertEquals(2, computed[0], "on: the shared pair and the pair that is the same up to the names of its two copies");
		assertEquals(3, computed[1], "off: the shared pair and each of the two other pairs");
	}

	/**
	 * A blank node that the signature of the level names (it is a restriction of the schema of the level, and a world has it as a class) is read by its name in the cut: a pair of worlds that has it keeps the
	 * exact key, so it is not taken for the same as a pair that has another blank node in its place (the same up to the names, but the node is not the one that the level constrains). The verdicts are the ones of
	 * the cut without the memory, with the switch on and off. The level constrains every blank class that a world has (the statements {@code x type _:b} are statements of schema), so the three pairs with a blank
	 * class are three computations with the switch on too (the signature of the level names them); the two pairs of the same level whose blank nodes are subjects of plain statements, and are the same up to the
	 * names, are one with it on and two with it off.
	 */
	@Test
	void aBlankNodeOfTheSignatureOfTheLevelIsReadByItsName() {
		long[] computed = new long[2];
		for (boolean on : new boolean[] { true, false }) {
			keys(on);
			EvaluationStats stats = EvaluationStats.begin();
			try {
				Node restriction = blank("restriction");
				DecWorld schema = world("schema", t(restriction, ON_PROPERTY, F));
				DecWorld named = world("named", t(X, TYPE, restriction));
				DecWorld other = world("other", t(X, F, number(2)));
				DecWorld renamedA = world("renamedA", t(X, TYPE, blank("unnamed")));
				DecWorld renamedB = world("renamedB", t(X, F, number(2)));
				DecWorld renamedA2 = world("renamedA2", t(X, TYPE, blank("unnamed2")));
				DecWorld renamedB2 = world("renamedB2", t(X, F, number(2)));
				DecWorld plainA = world("plainA", t(blank("t1"), F, number(1)));
				DecWorld plainB = world("plainB", t(blank("u1"), F, number(2)));
				DecWorld plainA2 = world("plainA2", t(blank("t2"), F, number(1)));
				DecWorld plainB2 = world("plainB2", t(blank("u2"), F, number(2)));
				PairCut level = new PairCut(List.of(named, other, renamedA, renamedB, renamedA2, renamedB2, plainA, plainB, plainA2, plainB2, schema));
				PairMemo memo = new PairMemo(true);
				for (int round = 0; round < 2; round++) {
					assertEquals(level.cuts(named, other), memo.cuts(level, named, other, 1), "on=" + on);
					assertEquals(level.cuts(renamedA, renamedB), memo.cuts(level, renamedA, renamedB, 1), "on=" + on);
					assertEquals(level.cuts(renamedA2, renamedB2), memo.cuts(level, renamedB2, renamedA2, 1), "on=" + on);
					assertEquals(level.cuts(plainA, plainB), memo.cuts(level, plainA, plainB, 1), "on=" + on);
					assertEquals(level.cuts(plainA2, plainB2), memo.cuts(level, plainB2, plainA2, 1), "on=" + on);
				}
			} finally {
				EvaluationStats.end();
			}
			computed[on ? 0 : 1] = stats.total(EvaluationStats.Counter.CUTS_COMPUTED);
		}
		assertEquals(4, computed[0], "on: the three pairs with a blank class of the signature, and the two plain pairs as one");
		assertEquals(5, computed[1], "off: every pair");
	}

	private static ClosedForControl closedFor() {
		Graph reality = graph(t(RDF_SUBJECT, CLOSED_FOR, WINGS));
		DecWorld world = new DecWorld("R", DecWorld.Kind.REALITY, null, null, reality);
		world.setGraphs(reality, GraphFactory.createDefaultGraph());
		return new ClosedForControl(Declarations.read(reality), world);
	}

	/**
	 * The clashes of a pair: two pairs the same up to the names of their blank nodes give the same list (the same object with the switch on, computed once), and a pair that holds one blank node in common (two
	 * values of it for {@code wings}) is not the pair that holds two: it has the clash. With the switch off every pair is computed, with the same lists.
	 */
	@Test
	void theClashesOfAPairAreTheSameUpToTheNamesAndNeverMixedWithThoseOfAPairThatSharesANode() {
		long[] computed = new long[2];
		for (boolean on : new boolean[] { true, false }) {
			keys(on);
			ClosedForControl control = closedFor();
			DecWorld a1 = world("a1", t(X, WINGS, number(2)), t(blank("p1"), WINGS, number(1)));
			DecWorld b1 = world("b1", t(X, WINGS, number(0)), t(blank("q1"), WINGS, number(2)));
			DecWorld a2 = world("a2", t(X, WINGS, number(2)), t(blank("p2"), WINGS, number(1)));
			DecWorld b2 = world("b2", t(X, WINGS, number(0)), t(blank("q2"), WINGS, number(2)));
			DecWorld sharedA = world("sharedA", t(blank("s"), WINGS, number(1)));
			DecWorld sharedB = world("sharedB", t(blank("s"), WINGS, number(2)));
			DecWorld apartA = world("apartA", t(blank("s1"), WINGS, number(1)));
			DecWorld apartB = world("apartB", t(blank("s2"), WINGS, number(2)));
			EvaluationStats stats = EvaluationStats.begin();
			PairMemo memo = new PairMemo(true);
			List<ClosedForControl.Clash> first;
			List<ClosedForControl.Clash> second;
			List<ClosedForControl.Clash> shared;
			List<ClosedForControl.Clash> apart;
			try {
				first = memo.clashes(control, a1, b1, 1);
				second = memo.clashes(control, a2, b2, 1);
				shared = memo.clashes(control, sharedA, sharedB, 1);
				apart = memo.clashes(control, apartA, apartB, 1);
			} finally {
				EvaluationStats.end();
			}
			assertEquals(control.clashes(a1, b1), first);
			assertEquals(control.clashes(a2, b2), second);
			assertEquals(control.clashes(sharedA, sharedB), shared);
			assertEquals(control.clashes(apartA, apartB), apart);
			assertEquals(1, first.size(), "on=" + on + ": the clash of x");
			assertEquals(1, shared.size(), "on=" + on + ": one node, two values");
			assertTrue(apart.isEmpty(), "on=" + on + ": two nodes, one value each");
			if (on) {
				assertSame(first, second, "the same up to the names, computed once");
			}
			computed[on ? 0 : 1] = stats.total(EvaluationStats.Counter.CLOSEDFOR_COMPUTED);
		}
		assertEquals(3, computed[0], "on: the first two pairs are one computation, the shared pair and the other are two");
		assertEquals(4, computed[1], "off: every pair");
	}
}
