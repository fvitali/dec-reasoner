/*
 * SPDX-License-Identifier: MIT
 * SliceMemoDifferentialTest.java - the memory of the slices already closed gives the closure that the slicing gives without it, on the worlds of the differential tests of the slicing.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The guarantee of {@link SliceMemo}: the closure of a world, made in an evaluation that has closed other worlds with the same slices, is the closure that the slicing gives without the memory
 * ({@code dec.opt.sliceMemo=false}), up to the blank nodes that the backend invents (isomorphic; for OWL Full the same up to blank nodes in both directions, {@link BlankHomomorphism}, because Jena Full is not
 * repeatable on the nodes it invents). The worlds are those of {@link SlicingDifferentialTest} (the random worlds of the three families of seeds and the fixed ones, for the four reasoners), the size of
 * the slices is lowered ({@value SliceMemo#SIZE_PROPERTY}) so that the packing is the stable one, and in one evaluation (one {@link BackendClosure}) each world is closed after the worlds that came before
 * it: the same world with one statement more on an existing subject, the same with a statement that is a new group, and the world itself. The memory must have acted (runs taken from it) on many of them.
 * The reference of each world is closed alone with the memory off, and a world that the backend does not settle, or that Jena Full does not give twice the same, is not compared, as in the other tests.
 */
class SliceMemoDifferentialTest {
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";
	/** The seeds that OWL Full of Jena alone cannot give a comparison for, as in {@link SlicingDifferentialTest}. */
	private static final Set<Long> UNUSABLE_IN_FULL = Set.of(11_000_045L, 11_000_070L, 11_000_071L, 11_000_079L, 11_000_082L, 12_000_004L, 12_000_007L, 12_000_008L, 12_000_014L, 12_000_025L,
		13_000_011L, 13_000_012L, 13_000_018L, 13_000_053L, 13_000_031L);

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
		System.setProperty(SliceMemo.SIZE_PROPERTY, "3");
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

	/** The closure as the evaluation asks it, with the closure object given (so that the memory is the one of the evaluation); null if it does not settle. */
	private static Graph deduced(BackendClosure closure, Graph graph, long[] reused) {
		EvaluationStats stats = EvaluationStats.begin();
		try {
			Graph answer = closure.deducedByBackend(graph);
			reused[0] += stats.total(EvaluationStats.Counter.SLICES_REUSED);
			reused[1] += stats.total(EvaluationStats.Counter.SLICES_RENAMED);
			return answer;
		} catch (IllegalStateException | StackOverflowError | org.apache.jena.reasoner.ReasonerException e) {
			return null;
		} finally {
			EvaluationStats.end();
		}
	}

	private static BackendClosure closure(Reasoner backend, boolean toFixedPoint) {
		return new BackendClosure(backend, new ClosureMemo().begin(), EvaluationStats.current(), toFixedPoint);
	}

	private static boolean same(Graph first, Graph second, Graph world, boolean full) {
		if (first.isIsomorphicWith(second)) {
			return true;
		}
		if (!full) {
			return false;
		}
		Set<Node> constants = new HashSet<>();
		world.find().forEachRemaining(t -> {
			if (t.getSubject().isBlank()) {
				constants.add(t.getSubject());
			}
			if (t.getObject().isBlank()) {
				constants.add(t.getObject());
			}
		});
		return BlankHomomorphism.compare(first.find().toList(), second.find().toList(), constants).equivalent();
	}

	/** The world with one statement more: on an existing subject (a label, which no rule reads) or a new group. */
	private static List<Graph> variants(Graph world) {
		Triple any = world.find().next();
		Graph onSubject = GraphFactory.createDefaultGraph();
		world.find().forEachRemaining(onSubject::add);
		onSubject.add(Triple.create(any.getSubject(), NodeFactory.createURI(RDFS + "label"), NodeFactory.createLiteralString("one statement more")));
		Graph newGroup = GraphFactory.createDefaultGraph();
		world.find().forEachRemaining(newGroup::add);
		newGroup.add(Triple.create(NodeFactory.createURI("urn:example:memo:new"), NodeFactory.createURI(RDFS + "label"), NodeFactory.createLiteralString("a new group")));
		return List.of(onSubject, newGroup, world);
	}

	/** Closes the worlds in one evaluation with the memory on, and each of them alone with it off; returns what differs. */
	private static String compare(Reasoner backend, List<Graph> worlds, boolean full, long[] reused, AtomicLong compared) {
		return compare(backend, worlds, full, reused, compared, true);
	}

	/** The same, with the closures made to the fixed point or in one run of the backend (the mode in which the slicing proves the merge of the groups by invented witnesses). */
	private static String compare(Reasoner backend, List<Graph> worlds, boolean full, long[] reused, AtomicLong compared, boolean toFixedPoint) {
		BackendClosure shared = closure(backend, toFixedPoint);
		for (Graph world : worlds) {
			System.setProperty(SliceMemo.PROPERTY, "false");
			Graph reference = deduced(closure(backend, toFixedPoint), world, new long[2]);
			if (reference == null) {
				continue;
			}
			if (full) {
				// Jena Full is not repeatable on some worlds: a world that does not give the same answer to itself has no answer to be compared with
				Graph again = deduced(closure(backend, toFixedPoint), world, new long[2]);
				if (again == null || !same(reference, again, world, true)) {
					continue;
				}
			}
			System.setProperty(SliceMemo.PROPERTY, "true");
			Graph memo = deduced(shared, world, reused);
			if (memo == null) {
				return "the closure with the memory is not settled, and the one without it is";
			}
			compared.incrementAndGet();
			if (!same(reference, memo, world, full)) {
				return "the closure with the memory differs from the one without it: " + reference.size() + " against " + memo.size() + " statements";
			}
		}
		return null;
	}

	private static void compareSeeds(String profile, long from, int count) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		boolean full = profile.equals(OWLFBRuleReasonerFactory.URI);
		List<String> failures = new ArrayList<>();
		long[] reused = new long[2];
		AtomicLong compared = new AtomicLong();
		for (long seed = from; seed < from + count; seed++) {
			if (full && UNUSABLE_IN_FULL.contains(seed)) {
				continue;
			}
			String difference = compare(backend, variants(SlicingDifferentialTest.world(seed)), full, reused, compared);
			if (difference != null) {
				failures.add("seed " + seed + ": " + difference);
			}
		}
		assertTrue(failures.isEmpty(), failures.size() + " worlds differ with the memory; the first:\n" + String.join("\n", failures.subList(0, Math.min(3, failures.size()))));
		assertTrue(compared.get() > count, "worlds compared: " + compared);
		assertTrue(reused[0] > 0, "the memory acted: runs taken " + reused[0] + " (with invented blank nodes: " + reused[1] + ")");
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void randomWorldsGiveTheSameClosureWithTheMemory(String profile) {
		compareSeeds(profile, 11_000_000L, profile.equals(OWLFBRuleReasonerFactory.URI) ? 60 : 120);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void worldsWithAMinimumOnAnEnumerationGiveTheSameClosureWithTheMemory(String profile) {
		compareSeeds(profile, 12_000_000L, profile.equals(OWLFBRuleReasonerFactory.URI) ? 40 : 100);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void worldsWithARestrictionOnAValueGiveTheSameClosureWithTheMemory(String profile) {
		compareSeeds(profile, 13_000_000L, profile.equals(OWLFBRuleReasonerFactory.URI) ? 40 : 100);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void theFixedWorldsGiveTheSameClosureWithTheMemory(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		boolean full = profile.equals(OWLFBRuleReasonerFactory.URI);
		List<String> failures = new ArrayList<>();
		long[] reused = new long[2];
		AtomicLong compared = new AtomicLong();
		int index = 0;
		for (Graph world : SlicingDifferentialTest.fixedWorlds()) {
			String difference = compare(backend, variants(world), full, reused, compared);
			if (difference != null) {
				failures.add("fixed world " + index + ": " + difference);
			}
			index++;
		}
		assertTrue(failures.isEmpty(), failures.size() + " fixed worlds differ with the memory; the first:\n" + String.join("\n", failures.subList(0, Math.min(3, failures.size()))));
		assertTrue(compared.get() > 0, "worlds compared");
	}

	/**
	 * A world whose schema makes the backend invent witnesses (an existential and a minimum), with many independent individuals: the real backend gives the runs that the memory renames. The slicing proves the merge of the groups by witnesses for one run of the backend, so the closures are made in one run ({@code toFixedPoint} false), as the evaluation makes them by default. The closure with the
	 * memory is the one without it, and for Full runs were taken from the memory with blank nodes of the consumer's own.
	 */
	private static Graph witnessWorld(int individuals) {
		String owl = "http://www.w3.org/2002/07/owl#";
		String ns = "urn:example:witness:";
		Node type = NodeFactory.createURI("http://www.w3.org/1999/02/22-rdf-syntax-ns#type");
		Node restriction = NodeFactory.createURI(owl + "Restriction");
		Node subClassOf = NodeFactory.createURI(RDFS + "subClassOf");
		Graph world = GraphFactory.createDefaultGraph();
		// every individual has classes and restrictions of its own, and no statement joins a work to a thing: with both kinds of witness and a statement between them the certificate of the slicing ties the groups
		// (it puts the slices together and no slice is taken from the memory); here the witnesses are the only thing that the backend invents
		for (int i = 0; i < individuals; i++) {
			Node some = NodeFactory.createBlankNode();
			Node min = NodeFactory.createBlankNode();
			world.add(Triple.create(some, type, restriction));
			world.add(Triple.create(some, NodeFactory.createURI(owl + "onProperty"), NodeFactory.createURI(ns + "madeIn" + i)));
			world.add(Triple.create(some, NodeFactory.createURI(owl + "someValuesFrom"), NodeFactory.createURI(ns + "Place" + i)));
			world.add(Triple.create(NodeFactory.createURI(ns + "Work" + i), subClassOf, some));
			world.add(Triple.create(min, type, restriction));
			world.add(Triple.create(min, NodeFactory.createURI(owl + "onProperty"), NodeFactory.createURI(ns + "hasPart" + i)));
			world.add(Triple.create(min, NodeFactory.createURI(owl + "minCardinality"), NodeFactory.createLiteralByValue(1, org.apache.jena.datatypes.xsd.XSDDatatype.XSDnonNegativeInteger)));
			world.add(Triple.create(NodeFactory.createURI(ns + "Thing" + i), subClassOf, min));
			world.add(Triple.create(NodeFactory.createURI(ns + "w" + i), type, NodeFactory.createURI(ns + "Work" + i)));
			world.add(Triple.create(NodeFactory.createURI(ns + "t" + i), type, NodeFactory.createURI(ns + "Thing" + i)));
			world.add(Triple.create(NodeFactory.createURI(ns + "w" + i), NodeFactory.createURI(RDFS + "label"), NodeFactory.createLiteralString("work " + i)));
		}
		return world;
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void aWorldThatInventsWitnessesGivesTheSameClosureWithTheMemoryAndItsRunsAreRenamed(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		boolean full = profile.equals(OWLFBRuleReasonerFactory.URI);
		long[] reused = new long[2];
		AtomicLong compared = new AtomicLong();
		String difference = compare(backend, variants(witnessWorld(10)), full, reused, compared, false);
		assertTrue(difference == null, difference);
		assertTrue(compared.get() > 0, "the world is compared");
		assertTrue(reused[0] > 0, "the memory acted: runs taken " + reused[0]);
		if (full) {
			assertTrue(reused[1] > 0, "runs taken from the memory had blank nodes renamed for the consumer: " + reused[1]);
		}
	}
}
