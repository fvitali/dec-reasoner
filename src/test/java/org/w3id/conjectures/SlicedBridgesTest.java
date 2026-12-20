/*
 * SPDX-License-Identifier: MIT
 * SlicedBridgesTest.java - the bridges that are copied into the pieces instead of tying the groups give the verdict of the whole union.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The replication of the bridges ({@link SliceBridges}, §14.5 of {@code docs/paper/progetto-slicing-completo.md}): a node that the instances of the rules tie to many groups (the only instance
 * of a class that is disjoint from the class of all the others) is copied into the pieces that have an instance of a rule of validation with it, and the groups that it would tie are
 * not tied. The reference is the validation of the whole union by Jena: the verdict and the nodes blamed. The unions are the ones of a reality of many instances of a class and a world that
 * adds one of the disjoint one, with the constructs that make it a violation, and are cut with the bridges copied whenever a node is in two instances of the rules ({@value
 * SliceBridges#INSTANCES_PROPERTY}) and the group is more than two statements; the mutants are a bridge that is not copied (the violation is lost, end to end) and the check taken out (on the sets of nodes: Jena's own rules tie what the check ties by other instances).
 */
class SlicedBridgesTest {
	private static final String EX = "urn:example:bridges:";
	private static final String OWL = "http://www.w3.org/2002/07/owl#";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";

	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	@BeforeEach
	void settings() {
		SlicingKit.init();
		System.setProperty(SliceBridges.TARGET_PROPERTY, "2");
		System.setProperty(SliceBridges.INSTANCES_PROPERTY, "2");
	}

	@AfterEach
	void restore() {
		SlicingKit.reset();
		System.clearProperty(SliceBridges.TARGET_PROPERTY);
		System.clearProperty(SliceBridges.INSTANCES_PROPERTY);
		System.clearProperty(SliceBridges.PROPERTY);
		SliceBridges.check = true;
		SliceBridges.copies = true;
		SliceBridges.observer = null;
		SlicedValidation.declined = null;
	}

	/** OWL Mini and Full: Micro has no rule that derives the difference of the instances of two disjoint classes, so there is no bridge (the checks of the verdict of Micro are in {@link SlicedValidationTest}). */
	static java.util.stream.Stream<Integer> profiles() {
		return java.util.stream.Stream.of(1, 2);
	}

	private static Node ex(String name) {
		return NodeFactory.createURI(EX + name);
	}

	private static Node owl(String name) {
		return NodeFactory.createURI(OWL + name);
	}

	private static Triple t(Node s, Node p, Node o) {
		return Triple.create(s, p, o);
	}

	private static final Node TYPE = NodeFactory.createURI(RDF + "type");

	/**
	 * Many instances of {@code C} (each with a statement of its own), one of {@code D} (disjoint from {@code C}) that a world adds, and a holder of a functional property that has one of the
	 * instances of {@code C} and the instance of {@code D} as values: the instance of {@code D} is the bridge, and the violation (the two values are the same and different) is in the
	 * statements of the holder, of the instance of {@code C} and of the instance of {@code D}.
	 */
	private static Graph[] holderOfTwo(boolean violation) {
		Graph reality = GraphFactory.createDefaultGraph();
		Graph world = GraphFactory.createDefaultGraph();
		for (Graph g : List.of(reality, world)) {
			g.add(t(ex("C"), owl("disjointWith"), ex("D")));
			g.add(t(ex("p"), TYPE, owl("FunctionalProperty")));
			g.add(t(ex("p"), TYPE, owl("ObjectProperty")));
		}
		for (int i = 0; i < 12; i++) {
			reality.add(t(ex("c" + i), TYPE, ex("C")));
			reality.add(t(ex("c" + i), ex("label"), ex("l" + i)));
		}
		reality.add(t(ex("holder"), ex("p"), ex("c3")));
		world.add(t(ex("d"), TYPE, ex("D")));
		if (violation) {
			world.add(t(ex("holder"), ex("p"), ex("d")));
		}
		return new Graph[] { reality, world };
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void aBridgeIsCopiedIntoThePiecesThatNeedItAndTheVerdictIsJenas(int profile) {
		List<String> seen = new ArrayList<>();
		SliceBridges.observer = seen::add;
		for (boolean violation : new boolean[] { true, false }) {
			Graph[] parts = holderOfTwo(violation);
			assertEquals("agree " + (violation ? "INVALID" : "valid") + " (cut)", SlicingKit.one(SlicingKit.PROFILES[profile], parts[0], parts[1], false), SlicingKit.NAMES[profile] + " " + violation);
		}
		assertTrue(seen.stream().anyMatch(line -> !line.startsWith("0 bridges")), "the instance of D is copied: " + seen);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void theGroupsAreNotTiedByTheBridgeAndThePiecesThatNeedItHaveACopy(int profile) {
		Reasoner backend = BaseReasoners.create(SlicingKit.PROFILES[profile], null, false);
		Graph[] parts = holderOfTwo(true);
		Graph thin = GraphFactory.createDefaultGraph();
		parts[0].find().forEachRemaining(thin::add);
		parts[1].find().forEachRemaining(thin::add);
		Slicing.Grouped grouped = Slicing.groups(thin, backend);
		assertNull(grouped.why());
		int biggest = grouped.groups().stream().mapToInt(List::size).max().orElse(0);
		assertTrue(biggest <= 4, "the instances of C are not tied to one another through D: " + biggest);
		int copying = 0;
		for (int i = 0; i < grouped.groups().size(); i++) {
			copying += grouped.copiesOf(i).isEmpty() ? 0 : 1;
		}
		assertEquals(1, copying, "only the group of the holder and the instance of C that it has needs the copy");
		System.setProperty(SliceBridges.PROPERTY, "false");
		Slicing.Grouped tied = Slicing.groups(thin, backend);
		assertTrue(tied.groups().stream().mapToInt(List::size).max().orElse(0) > 12, "without the copies the instances of C and of D are one group");
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void aBridgeThatIsNotCopiedLosesTheViolation(int profile) {
		SliceBridges.copies = false;
		Graph[] parts = holderOfTwo(true);
		String result = SlicingKit.one(SlicingKit.PROFILES[profile], parts[0], parts[1], false);
		assertEquals("DIFF verdict: Jena=INVALID cut=valid", result, SlicingKit.NAMES[profile]);
	}

	/**
	 * The check, by itself: an instance of a rule that has a bridge and two nodes that are not (a violation that reads the two holders and the difference of the bridge) ties the two, and
	 * without the check it ties nothing and the two are apart. Jena's rules tie the holders by other instances before this one (the equality that the same value gives), so the effect of
	 * the check is seen here on the sets of nodes, which is what the grouping is made of.
	 */
	@Test
	void theCheckTiesWhatIsLeftOfAnInstanceThatHasABridge() {
		System.setProperty(SliceBridges.TARGET_PROPERTY, "8");
		int vertices = 8;
		List<SliceLinks.Edge> edges = new ArrayList<>();
		// the bridge, 7, is in an instance with each of the nodes 0 to 5 (six instances of a rule that is not a violation), and one instance of a violation has 6, 0 and 7
		for (int v = 0; v < 6; v++) {
			edges.add(new SliceLinks.Edge(new int[] { v, 7 }, "pair", false));
		}
		edges.add(new SliceLinks.Edge(new int[] { 0, 6, 7 }, "violation", true));
		int[] statements = new int[vertices];
		java.util.Arrays.fill(statements, 4);
		SliceLinks.Result links = new SliceLinks.Result(new int[0], vertices, edges);
		SliceBridges.Partition partition = SliceBridges.partition(links, statements, true, false);
		assertTrue(partition.replicated()[7], "the node in six instances is the bridge");
		assertEquals(partition.group()[0], partition.group()[6], "what is left of the instance with the bridge is tied: 0 and 6 are one group");
		assertTrue(partition.group()[1] != partition.group()[0], "the other nodes are apart");
		assertEquals(java.util.Set.of(partition.group()[7]), partition.copies().get(partition.group()[0]), "the group of 0 and 6 has the copy of the bridge");
		SliceBridges.check = false;
		SliceBridges.Partition mutant = SliceBridges.partition(links, statements, true, false);
		assertTrue(mutant.group()[0] != mutant.group()[6], "without the check the instance with the bridge ties nothing");
	}

	// ---- random unions with a bridge ----

	/** A reality of individuals of {@code C0} (and a sub-class), statements among them, and a world with an instance of the disjoint classes and statements that touch the reality. */
	private static Graph[] hubUnion(long seed) {
		Random random = new Random(seed);
		List<Triple> schema = new ArrayList<>();
		schema.add(t(ex("C0"), owl("disjointWith"), ex("C1")));
		if (random.nextInt(3) == 0) {
			schema.add(t(ex("C2"), owl("disjointWith"), ex("C0")));
		}
		if (random.nextInt(3) == 0) {
			schema.add(t(ex("C3"), NodeFactory.createURI("http://www.w3.org/2000/01/rdf-schema#subClassOf"), ex("C0")));
		}
		for (int p = 0; p < 3; p++) {
			Node property = ex("p" + p);
			schema.add(t(property, TYPE, owl("ObjectProperty")));
			switch (random.nextInt(5)) {
				case 0, 1 -> schema.add(t(property, TYPE, owl("FunctionalProperty")));
				case 2 -> schema.add(t(property, TYPE, owl("InverseFunctionalProperty")));
				case 3 -> schema.add(t(property, TYPE, owl("SymmetricProperty")));
				default -> {
					// nothing more
				}
			}
		}
		int individuals = 14 + random.nextInt(16);
		Graph reality = GraphFactory.createDefaultGraph();
		Graph world = GraphFactory.createDefaultGraph();
		schema.forEach(reality::add);
		schema.forEach(world::add);
		for (int i = 0; i < individuals; i++) {
			reality.add(t(ex("i" + i), TYPE, ex(random.nextInt(8) == 0 ? "C3" : "C0")));
			reality.add(t(ex("i" + i), ex("label"), ex("l" + i)));
		}
		for (int k = 0, n = 6 + random.nextInt(14); k < n; k++) {
			Node subject = ex("i" + random.nextInt(individuals));
			Node object = ex("i" + random.nextInt(individuals));
			switch (random.nextInt(6)) {
				case 0 -> reality.add(t(subject, owl("sameAs"), object));
				case 1 -> reality.add(t(subject, owl("differentFrom"), object));
				default -> reality.add(t(subject, ex("p" + random.nextInt(3)), object));
			}
		}
		world.add(t(ex("hub"), TYPE, ex(random.nextInt(4) == 0 ? "C2" : "C1")));
		for (int k = 0, n = 1 + random.nextInt(4); k < n; k++) {
			Node subject = ex(random.nextBoolean() ? "i" + random.nextInt(individuals) : "w" + random.nextInt(2));
			Node object = random.nextInt(3) == 0 ? ex("hub") : ex("i" + random.nextInt(individuals));
			switch (random.nextInt(5)) {
				case 0 -> world.add(t(subject, owl("sameAs"), object));
				case 1 -> world.add(t(subject, owl("differentFrom"), object));
				default -> world.add(t(subject, ex("p" + random.nextInt(3)), object));
			}
		}
		return new Graph[] { reality, world };
	}

	/** Runs the unions of seeds {@code from} to {@code from + count} for a profile; returns how many differ, with how many had a bridge copied and how many are not valid. */
	private static int[] run(int profile, long from, int count) {
		AtomicInteger bridged = new AtomicInteger();
		SliceBridges.observer = line -> bridged.addAndGet(line.startsWith("0 bridges") ? 0 : 1);
		int different = 0;
		int cut = 0;
		int invalid = 0;
		List<String> first = new ArrayList<>();
		for (long seed = from; seed < from + count; seed++) {
			Graph[] parts = hubUnion(seed);
			String result = SlicingKit.one(SlicingKit.PROFILES[profile], parts[0], parts[1], seed % 2 == 0);
			if (result.startsWith("DIFF")) {
				different++;
				first.add("seed " + seed + ": " + result);
			}
			cut += result.startsWith("agree") ? 1 : 0;
			invalid += result.contains("INVALID") ? 1 : 0;
		}
		if (!first.isEmpty()) {
			System.out.println(SlicingKit.NAMES[profile] + " differs: " + first.subList(0, Math.min(3, first.size())));
		}
		return new int[] { different, bridged.get(), cut, invalid };
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void randomUnionsWithABridgeHaveTheVerdictOfTheWholeUnion(int profile) {
		int count = profile == 2 ? 25 : 70;
		int[] result = run(profile, 31_000_000L, count);
		assertEquals(0, result[0], "unions cut with the bridges copied differ from the whole union");
		assertTrue(result[1] >= count / 4, "too few unions had a bridge copied: " + result[1] + " of " + count);
		assertTrue(result[2] >= count / 2, "too few unions were cut: " + result[2] + " of " + count);
		assertTrue(result[3] >= count / 10, "too few unions are not valid, so that there is little to see: " + result[3] + " of " + count);
	}

	@Test
	void theSwitchTurnsTheCopiesOffAndTheCutIsTheOneOfBefore() {
		System.setProperty(SliceBridges.PROPERTY, "false");
		List<String> seen = new ArrayList<>();
		SliceBridges.observer = seen::add;
		Graph[] parts = holderOfTwo(true);
		assertEquals("agree INVALID (cut)", SlicingKit.one(OWLMiniReasonerFactory.URI, parts[0], parts[1], false));
		assertTrue(seen.isEmpty(), "no bridge is looked for: " + seen);
	}
}
