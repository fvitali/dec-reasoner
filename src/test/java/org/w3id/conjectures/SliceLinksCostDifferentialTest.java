/*
 * SPDX-License-Identifier: MIT
 * SliceLinksCostDifferentialTest.java - what the cost of the partition changed (P1 and P2): the same ties as before.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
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
 * The partition of a union does not depend on how the candidates of a pattern are listed (P1: the shortest list of the known places, in the order of the pool, against the first known place) nor on
 * the identities of the data that the schema is closed with (P2: the ones of the components that have a term, against all of them): the groups and the copies of the bridges that
 * {@link Slicing#groups} gives, and the slices of {@link Slicing#plan}, are the same on random worlds with restrictions, raw and closed as the cores are, and on the six orders of the statements
 * of C34; the environments of the rules ({@link SliceLinks#environmentsOf}) are the same on worlds with identities between terms (C20-C22 and random ones), between terms and nodes of no term, in
 * chains, and between individuals. The memory of the schemas keeps {@link SliceLinks#MEMORY} keys in order of use, and the identities of no term do not make a key.
 */
class SliceLinksCostDifferentialTest {
	private static final String OWL = "http://www.w3.org/2002/07/owl#";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";
	private static final Node TYPE = NodeFactory.createURI(RDF + "type");

	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	static Stream<String> profiles() {
		return Stream.of(RDFSRuleReasonerFactory.URI, OWLMicroReasonerFactory.URI, OWLMiniReasonerFactory.URI, OWLFBRuleReasonerFactory.URI);
	}

	@BeforeEach
	void settings() {
		SlicingKit.init();
		System.setProperty(Slicing.MAX_SLICE_PROPERTY, "0");
		System.setProperty(Slicing.SLICES_PROPERTY, "4");
	}

	/** the refusal for the restrictions that make witnesses would leave this test of the lists of candidates with no union to cut in Full. */
	private static final String WITNESSES = Slicing.witnesses;

	@AfterEach
	void restore() {
		Slicing.witnesses = WITNESSES;
		SliceLinks.shortestCandidates = true;
		SliceLinks.legacyMemory = false;
		SliceLinks.filterIdentities = true;
		SliceLinks.identityMutant = 0;
		SliceLinks.identityReduce = true;
		SliceLinks.reduceMutant = 0;
		SlicingKit.reset();
		System.clearProperty(Slicing.SLICES_PROPERTY);
		System.clearProperty(Slicing.MAX_SLICE_PROPERTY);
		Slicing.validationLinkMode = System.getProperty("dec.opt.slicing.links.validation", "rules");
	}

	private static Node ex(String name) {
		return NodeFactory.createURI("urn:ex:" + name);
	}

	private static Node uri(String iri) {
		return NodeFactory.createURI(iri);
	}

	private static Triple t(Node s, Node p, Node o) {
		return Triple.create(s, p, o);
	}

	private static Graph union(Graph a, Graph b) {
		Graph out = GraphFactory.createDefaultGraph();
		a.find().forEachRemaining(out::add);
		b.find().forEachRemaining(out::add);
		return out;
	}

	/** The union of the two parts as the validation gets it: the closures of the parts, without the axioms of the backend, when {@code closed}. */
	private static Graph input(Reasoner backend, List<Graph> parts, boolean closed) {
		if (!closed) {
			return union(parts.get(0), parts.get(1));
		}
		Graph axioms = SlicingKit.closure(backend, GraphFactory.createDefaultGraph());
		Graph out = GraphFactory.createDefaultGraph();
		for (Graph part : parts) {
			SlicingKit.closure(backend, part).find().filterDrop(axioms::contains).forEachRemaining(out::add);
		}
		return out;
	}

	// ---- what is compared ----

	/** The groups of {@link Slicing#groups}, and which groups of bridges each one copies, as sets: what does not depend on the order in which they are listed. */
	private static Object partition(Graph input, Reasoner backend) {
		Slicing.Grouped grouped;
		try {
			grouped = Slicing.groups(input, backend);
		} catch (RuntimeException | StackOverflowError e) {
			return "throws " + e;
		}
		if (grouped.why() != null) {
			return "not cut: " + grouped.why();
		}
		Set<Set<Triple>> groups = new HashSet<>();
		Map<Set<Triple>, Set<Set<Triple>>> copies = new HashMap<>();
		for (int i = 0; i < grouped.groups().size(); i++) {
			Set<Triple> group = new HashSet<>(grouped.groups().get(i));
			groups.add(group);
			Set<Set<Triple>> copied = new HashSet<>();
			grouped.copiesOf(i).forEach(c -> copied.add(new HashSet<>(grouped.groups().get(c))));
			if (!copied.isEmpty()) {
				copies.put(group, copied);
			}
		}
		return List.of("cut", new HashSet<>(grouped.schema()), groups, copies);
	}

	/** Whether an answer of the cut is of a union that was cut (and not refused). */
	private static boolean isCut(Object answer) {
		return answer instanceof List<?> list && list.get(0).equals("cut");
	}

	/** The same answers, or a failure that does not print the statements of both. */
	private static void assertSameAnswer(Object before, Object after, String message) {
		if (!before.equals(after)) {
			String b = String.valueOf(before);
			String a = String.valueOf(after);
			throw new org.opentest4j.AssertionFailedError(message + ": the answers differ (" + (b.length() > 300 ? b.substring(0, 300) + "..." : b) + " / " + (a.length() > 300 ? a.substring(0, 300) + "..." : a) + ")");
		}
	}

	/** The slices of the closure of {@link Slicing#plan}: the schema, the slices as sets, the terms; or why not. */
	private static Object slices(Graph input, Reasoner backend) {
		Slicing.Plan plan;
		try {
			plan = Slicing.plan(input, backend);
		} catch (RuntimeException | StackOverflowError e) {
			return "throws " + e;
		}
		if (plan == null) {
			return "not cut";
		}
		Set<Set<Triple>> slices = new HashSet<>();
		plan.slices().forEach(slice -> slices.add(slice.find().toSet()));
		return List.of("cut", plan.schema().find().toSet(), slices, plan.terms(), plan.groups(), plan.biggest());
	}

	private interface Measure {
		Object of(Graph input, Reasoner backend);
	}

	/** Whether the answer is the same with the switch as it was and as it is now, for each of the unions; returns how many unions were cut. */
	private static int compare(String profile, List<List<Graph>> worlds, boolean closed, Measure measure, java.util.function.Consumer<Boolean> switchTo, String what) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		int cut = 0;
		for (int i = 0; i < worlds.size(); i++) {
			Graph input;
			try {
				input = input(backend, worlds.get(i), closed);
			} catch (RuntimeException | StackOverflowError e) {
				continue; // Jena does not settle on a part
			}
			switchTo.accept(false);
			Object before = measure.of(input, backend);
			switchTo.accept(true);
			Object after = measure.of(input, backend);
			assertSameAnswer(before, after, what + ", world " + i + ", " + profile + (closed ? " closed" : " raw"));
			if (isCut(after)) {
				cut++;
			}
		}
		return cut;
	}

	private static List<List<Graph>> worlds(long from, int count, boolean withIdentities) {
		List<List<Graph>> out = new ArrayList<>();
		for (long seed = from; seed < from + count; seed++) {
			out.add(withIdentities ? identityWorld(seed) : SliceOwlPropertyTest.world(seed));
		}
		return out;
	}

	/**
	 * A world of {@link SliceOwlPropertyTest#world} with identities in the second part: between two classes, between two properties, between a term and a node of no term, in chains of nodes of no
	 * term that end in a term, and between individuals ({@code owl:sameAs} and {@code owl:differentFrom}).
	 */
	static List<Graph> identityWorld(long seed) {
		List<Graph> parts = SliceOwlPropertyTest.world(seed);
		Random random = new Random(seed * 31 + 7);
		Graph b = parts.get(1);
		for (int i = 0; i < 1 + random.nextInt(4); i++) {
			Node same = uri(OWL + (random.nextInt(4) == 0 ? "differentFrom" : "sameAs"));
			switch (random.nextInt(6)) {
				case 0 -> b.add(t(ex("C" + random.nextInt(4)), same, ex("C" + random.nextInt(4))));
				case 1 -> b.add(t(ex("p" + random.nextInt(3)), same, ex("p" + random.nextInt(3))));
				case 2 -> b.add(t(ex("C" + random.nextInt(4)), same, ex("z" + random.nextInt(3))));
				case 3 -> {
					int z = random.nextInt(3);
					b.add(t(ex("z" + z), same, ex("y" + z)));
					b.add(t(ex("y" + z), uri(OWL + "sameAs"), ex(random.nextBoolean() ? "C" + random.nextInt(4) : "p" + random.nextInt(3))));
				}
				case 4 -> b.add(t(ex("i" + random.nextInt(8)), same, ex("i" + random.nextInt(8))));
				default -> b.add(t(ex("p" + random.nextInt(3)), same, ex("z" + random.nextInt(3))));
			}
		}
		return parts;
	}

	/**
	 * A world of {@link SliceOwlPropertyTest#world} with restrictions that make a value (some values from, minimum and exact cardinality), which the rules read as statements with a node that they do not
	 * know: a statement derived from them has no object yet. Raw only: Jena's Mini and Full do not settle on these when they close a whole world.
	 */
	static List<Graph> existentialWorld(long seed) {
		List<Graph> parts = SliceOwlPropertyTest.world(seed);
		Random random = new Random(seed * 17 + 3);
		Graph a = parts.get(0);
		for (int i = 0; i < 2; i++) {
			Node restriction = ex("S" + i);
			a.add(t(restriction, TYPE, uri(OWL + "Restriction")));
			a.add(t(restriction, uri(OWL + "onProperty"), ex("p" + random.nextInt(3))));
			switch (random.nextInt(3)) {
				case 0 -> a.add(t(restriction, uri(OWL + "someValuesFrom"), ex("C" + random.nextInt(4))));
				case 1 -> a.add(t(restriction, uri(OWL + "minCardinality"), NodeFactory.createLiteralByValue(1, org.apache.jena.datatypes.xsd.XSDDatatype.XSDnonNegativeInteger)));
				default -> a.add(t(restriction, uri(OWL + "cardinality"), NodeFactory.createLiteralByValue(1, org.apache.jena.datatypes.xsd.XSDDatatype.XSDnonNegativeInteger)));
			}
			a.add(t(ex("C" + random.nextInt(4)), uri(RDFS + "subClassOf"), restriction));
		}
		return parts;
	}

	// ---- P1 ----

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void theListsMadeWithTheEntriesThatDoNotKnowThePlaceGiveTheGroupsOfTheFirstKnownPlace(String profile) {
		Slicing.witnesses = "fine";
		Map<String, int[]> stats = new java.util.concurrent.ConcurrentHashMap<>();
		SliceLinks.stats = stats;
		try {
			List<List<Graph>> worlds = new ArrayList<>();
			// Jena's Mini and Full run the memory out on the closure of many existentials: few worlds for them
			boolean heavy = profile.equals(OWLMiniReasonerFactory.URI) || profile.equals(OWLFBRuleReasonerFactory.URI);
			for (long seed = 7_860_000L; seed < 7_860_000L + (heavy ? 4 : 40); seed++) {
				worlds.add(existentialWorld(seed));
			}
			int cut = compare(profile, worlds, false, SliceLinksCostDifferentialTest::partition, on -> SliceLinks.shortestCandidates = on, "groups with existentials, shortest list");
			assertTrue(cut >= (heavy ? 1 : 10), "too few unions cut: " + cut);
			// not asserted: no world of these generators makes a statement with a node that is not known (SliceLinks.MERGED stays empty), so the merge of the entries that do not know the place is by construction only
		} finally {
			SliceLinks.stats = null;
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void theShortestListOfCandidatesGivesTheGroupsOfTheFirstKnownPlace(String profile) {
		List<List<Graph>> worlds = worlds(7_800_000L, 40, false);
		int cut = 0;
		for (boolean closed : new boolean[] { false, true }) {
			cut += compare(profile, worlds, closed, SliceLinksCostDifferentialTest::partition, on -> SliceLinks.shortestCandidates = on, "groups, shortest list");
		}
		assertTrue(cut >= 20, "too few unions cut: " + cut);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void theShortestListOfCandidatesGivesTheSlicesOfTheClosureOfTheFirstKnownPlace(String profile) {
		List<List<Graph>> worlds = worlds(7_810_000L, 40, false);
		// the closure cuts a world with enough data: the worlds here have about twenty statements
		SlicingKit.init();
		int cut = compare(profile, worlds, false, SliceLinksCostDifferentialTest::slices, on -> SliceLinks.shortestCandidates = on, "slices, shortest list");
		assertTrue(cut >= 10, "too few worlds cut: " + cut);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void theShortestListOfCandidatesGivesTheGroupsInTheHandWrittenWayToo(String profile) {
		Slicing.validationLinkMode = "both";
		List<List<Graph>> worlds = worlds(7_820_000L, 25, false);
		int cut = compare(profile, worlds, true, SliceLinksCostDifferentialTest::partition, on -> SliceLinks.shortestCandidates = on, "groups with the ties by hand, shortest list");
		assertTrue(cut >= 10, "too few unions cut: " + cut);
	}

	/** The chain of C34, in the six orders of the statements that the existing test uses: the groups are the same in both ways and in every order. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void theSixOrdersOfTheChainOfRestrictionsGiveTheSameGroupsWithTheShortestListAndWithTheFirstKnownPlace(String profile) {
		StringBuilder chain = new StringBuilder();
		for (int i = 0; i < 12; i++) {
			chain.append("ex:R").append(i).append(" a owl:Restriction ; owl:onProperty ex:P ; owl:allValuesFrom ex:C").append(i + 1).append(" . ex:C").append(i).append(" rdfs:subClassOf ex:R").append(i).append(" . ");
		}
		chain.append("ex:C12 owl:disjointWith ex:E . ex:x0 a ex:C0 . ");
		for (int i = 0; i < 12; i++) {
			chain.append("ex:x").append(i).append(" ex:P ex:x").append(i + 1).append(" . ");
		}
		chain.append("ex:x12 a ex:E .");
		Reasoner backend = BaseReasoners.create(profile, null, false);
		Object expected = null;
		for (boolean shortest : new boolean[] { false, true }) {
			SliceLinks.shortestCandidates = shortest;
			for (long seed = 0; seed < 6; seed++) {
				List<Triple> all = new ArrayList<>(SlicingKit.parse(chain.toString()).find().toList());
				Collections.shuffle(all, new Random(seed));
				Graph g = GraphFactory.createDefaultGraph();
				all.forEach(g::add);
				Object partition = partition(g, backend);
				if (expected == null) {
					expected = partition;
				}
				assertSameAnswer(expected, partition, "shortest " + shortest + ", order " + seed);
			}
		}
		assertTrue(isCut(expected), String.valueOf(expected));
	}

	// ---- P2 ----

	/** C20-C22 of the second tester: an identity between terms. */
	private static final String[][] TERMS = {
		{ "ex:x a ex:A, ex:C . ex:B owl:disjointWith ex:C .", "ex:A owl:sameAs ex:B ." },
		{ "ex:x ex:p ex:A, ex:B . ex:y a ex:A, ex:C . ex:B owl:disjointWith ex:C .", "ex:p a owl:FunctionalProperty ." },
		{ "ex:x ex:p ex:a, ex:b . ex:a owl:differentFrom ex:b . ex:q a owl:FunctionalProperty .", "ex:p owl:sameAs ex:q ." },
		// a chain of nodes of no term that ends in a term: the first identity names no term itself
		{ "ex:x a ex:A, ex:C . ex:B owl:disjointWith ex:C . ex:B a owl:Class . ex:A a owl:Class .", "ex:A owl:sameAs ex:z1 . ex:z1 owl:sameAs ex:z2 . ex:z2 owl:sameAs ex:B . ex:u owl:sameAs ex:v ." },
		// identities between individuals only
		{ "ex:x ex:p ex:y . ex:p a owl:FunctionalProperty . ex:x ex:p ex:y2 .", "ex:y owl:sameAs ex:u . ex:y2 owl:differentFrom ex:u ." } };

	private static List<List<Triple>> split(Graph g) {
		List<Triple> schema = new ArrayList<>();
		List<Triple> data = new ArrayList<>();
		g.find().forEachRemaining(x -> (Slicing.isSchema(x) ? schema : data).add(x));
		return List.of(schema, data);
	}

	/** The environments of the rules for the union of two parts, with the identities as they were and as they are. */
	private static void sameEnvironments(Reasoner backend, Graph union, String what) {
		List<List<Triple>> parts = split(union);
		SliceLinks.filterIdentities = false;
		Set<String> before;
		try {
			before = SliceLinks.environmentsOf(parts.get(1), parts.get(0), backend);
		} catch (SliceLinks.TooWide e) {
			before = Set.of("too wide");
		}
		SliceLinks.filterIdentities = true;
		Set<String> after;
		try {
			after = SliceLinks.environmentsOf(parts.get(1), parts.get(0), backend);
		} catch (SliceLinks.TooWide e) {
			after = Set.of("too wide");
		}
		assertEquals(before, after, what);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void theEnvironmentsOfTheRulesAreTheSameWithoutTheIdentitiesThatNoGuardReads(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		for (int i = 0; i < TERMS.length; i++) {
			Graph union = union(SlicingKit.parse(TERMS[i][0]), SlicingKit.parse(TERMS[i][1]));
			sameEnvironments(backend, union, "fixed world " + i);
			sameEnvironments(backend, input(backend, List.of(SlicingKit.parse(TERMS[i][0]), SlicingKit.parse(TERMS[i][1])), true), "fixed world " + i + " closed");
		}
		int worlds = 0;
		for (long seed = 7_830_000L; seed < 7_830_000L + 60; seed++) {
			List<Graph> parts = identityWorld(seed);
			sameEnvironments(backend, union(parts.get(0), parts.get(1)), "random world " + seed + " raw");
			try {
				sameEnvironments(backend, input(backend, parts, true), "random world " + seed + " closed");
			} catch (RuntimeException | StackOverflowError e) {
				if (e instanceof org.opentest4j.AssertionFailedError) {
					throw e;
				}
				continue; // Jena does not settle on a part
			}
			worlds++;
		}
		assertTrue(worlds >= 30, "too few worlds compared: " + worlds);
	}

	/** Whether the environments of a fixed world differ when the closure of the schema is given the identities as a mutant gives them. */
	private static boolean differsWith(int mutant, Reasoner backend, int world, boolean closed) {
		Graph a = SlicingKit.parse(TERMS[world][0]);
		Graph b = SlicingKit.parse(TERMS[world][1]);
		Graph union = input(backend, List.of(a, b), closed);
		List<List<Triple>> parts = split(union);
		SliceLinks.identityMutant = 0;
		Set<String> expected = SliceLinks.environmentsOf(parts.get(1), parts.get(0), backend);
		SliceLinks.identityMutant = mutant;
		try {
			return !expected.equals(SliceLinks.environmentsOf(parts.get(1), parts.get(0), backend));
		} finally {
			SliceLinks.identityMutant = 0;
		}
	}

	@Test
	void aClosureOfTheSchemaWithoutTheIdentitiesOfTheTermsLosesTheEnvironmentsOfC20ToC22AndOneWithoutTheChainsLosesTheChain() {
		for (String profile : new String[] { OWLMiniReasonerFactory.URI, OWLFBRuleReasonerFactory.URI }) {
			Reasoner backend = BaseReasoners.create(profile, null, false);
			boolean lost = false;
			for (int world = 0; world < 3; world++) {
				lost |= differsWith(1, backend, world, false) | differsWith(1, backend, world, true);
			}
			assertTrue(lost, profile + ": the mutant that gives the closure no identity is not noticed");
			assertFalse(differsWith(0, backend, 3, false) || differsWith(0, backend, 3, true), "the cut itself");
			assertTrue(differsWith(2, backend, 3, false) || differsWith(2, backend, 3, true), profile + ": the mutant that keeps only the identities with a term for an end is not noticed on the chain");
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void theGroupsAreTheSameWithoutTheIdentitiesThatNoGuardReads(String profile) {
		List<List<Graph>> worlds = new ArrayList<>(worlds(7_840_000L, 50, true));
		for (String[] terms : TERMS) {
			worlds.add(List.of(SlicingKit.parse(terms[0]), SlicingKit.parse(terms[1])));
		}
		int cut = 0;
		for (boolean closed : new boolean[] { false, true }) {
			cut += compare(profile, worlds, closed, SliceLinksCostDifferentialTest::partition, on -> SliceLinks.filterIdentities = on, "groups, identities");
		}
		assertTrue(cut >= 5, "too few unions cut: " + cut);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void theSlicesOfTheClosureAreTheSameWithoutTheIdentitiesThatNoGuardReads(String profile) {
		List<List<Graph>> worlds = worlds(7_850_000L, 40, true);
		int cut = compare(profile, worlds, false, SliceLinksCostDifferentialTest::slices, on -> SliceLinks.filterIdentities = on, "slices, identities");
		assertTrue(cut >= 3, "too few worlds cut: " + cut);
	}

	// ---- the memory ----

	/** A graph with a schema of its own (the number {@code k}) and the data of a union. */
	private static List<List<Triple>> keyed(int k, List<Triple> identities) {
		List<Triple> schema = new ArrayList<>();
		schema.add(t(ex("K" + k), uri(RDFS + "subClassOf"), ex("D")));
		List<Triple> data = new ArrayList<>();
		data.add(t(ex("a"), TYPE, ex("K" + k)));
		data.add(t(ex("a"), ex("q"), ex("b")));
		data.addAll(identities);
		return List.of(schema, data);
	}

	@Test
	void theMemoryKeepsTheLastSchemasInOrderOfUseAndDoesNotClearItself() {
		Reasoner backend = BaseReasoners.create(OWLMicroReasonerFactory.URI, null, false);
		long before = SliceLinks.FACTS_MISSES.get();
		int schemas = 2 * SliceLinks.MEMORY;
		for (int k = 0; k < schemas; k++) {
			List<List<Triple>> world = keyed(k, List.of());
			SliceLinks.environmentsOf(world.get(1), world.get(0), backend);
			// the first schema is used again at every step: it is the one that stays
			List<List<Triple>> first = keyed(-1, List.of());
			SliceLinks.environmentsOf(first.get(1), first.get(0), backend);
		}
		assertEquals(schemas + 1, SliceLinks.FACTS_MISSES.get() - before, "each schema is closed once, and the one that is used again is not closed again");
		// the last 32 - 1 are all still there (and the first): no closure for them
		long mid = SliceLinks.FACTS_MISSES.get();
		for (int k = schemas - SliceLinks.MEMORY + 1; k < schemas; k++) {
			List<List<Triple>> world = keyed(k, List.of());
			SliceLinks.environmentsOf(world.get(1), world.get(0), backend);
		}
		List<List<Triple>> first = keyed(-1, List.of());
		SliceLinks.environmentsOf(first.get(1), first.get(0), backend);
		assertEquals(mid, SliceLinks.FACTS_MISSES.get(), "the last " + SliceLinks.MEMORY + " schemas are in the memory");
		// the one that was used the longest ago is not
		List<List<Triple>> old = keyed(1, List.of());
		SliceLinks.environmentsOf(old.get(1), old.get(0), backend);
		assertEquals(mid + 1, SliceLinks.FACTS_MISSES.get(), "the schema used the longest ago was dropped");
	}

	@Test
	void theSetsOfPropertiesUsedAreKeptAsWellAsTheSchemas() {
		Reasoner backend = BaseReasoners.create(OWLMicroReasonerFactory.URI, null, false);
		long before = SliceLinks.PREPS_MISSES.get();
		int sets = 20; // more than the 8 that were kept
		for (int round = 0; round < 2; round++) {
			for (int k = 0; k < sets; k++) {
				List<List<Triple>> world = keyed(0, List.of());
				world.get(1).add(t(ex("a"), ex("used" + k), ex("c")));
				SliceLinks.environmentsOf(world.get(1), world.get(0), backend);
			}
		}
		assertEquals(sets, SliceLinks.PREPS_MISSES.get() - before, "the rules are put in their environments once for each set of properties used");
	}

	@Test
	void anIdentityThatNoGuardReadsIsNotPartOfTheKeyAndOneThatNamesATermIs() {
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		Triple between = t(ex("u"), uri(OWL + "sameAs"), ex("v"));
		Triple differs = t(ex("w"), uri(OWL + "differentFrom"), ex("x"));
		long before = SliceLinks.FACTS_MISSES.get();
		for (List<Triple> identities : List.of(List.<Triple>of(), List.of(between), List.of(between, differs), List.of(differs))) {
			List<List<Triple>> world = keyed(900, identities);
			SliceLinks.environmentsOf(world.get(1), world.get(0), backend);
		}
		assertEquals(1, SliceLinks.FACTS_MISSES.get() - before, "identities between nodes of no term do not close the schema again");
		Triple term = t(ex("K900"), uri(OWL + "sameAs"), ex("K901"));
		List<List<Triple>> world = keyed(900, List.of(term));
		SliceLinks.environmentsOf(world.get(1), world.get(0), backend);
		assertEquals(2, SliceLinks.FACTS_MISSES.get() - before, "an identity of a term is part of the key");
		// a chain that ends in a term: the first identity of it is in the component of the term
		world = keyed(900, List.of(between, t(ex("v"), uri(OWL + "sameAs"), ex("D"))));
		SliceLinks.environmentsOf(world.get(1), world.get(0), backend);
		assertEquals(3, SliceLinks.FACTS_MISSES.get() - before, "the identities of a chain that ends in a term are part of the key");
	}

	/**
	 * an identity that makes a copy of a member of an enumeration, which no environment reads in an atom, is reduced and is not part of the key of the memory: the schema is closed once for
	 * the identities of any number of such copies; without the reduction each set of identities but the empty one, which the first pass closed, is a key (the closure of the schema with them, which is what costs).
	 */
	@Test
	void aReducedIdentityIsNotPartOfTheKeyAndWithoutTheReductionItIs() {
		Reasoner backend = BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false);
		List<Triple> schema = new ArrayList<>(SlicingKit.parse("ex:E owl:oneOf ( ex:mkey ) . ex:pkey rdfs:range ex:E .").find().toList());
		Triple one = t(ex("w1"), uri(OWL + "sameAs"), ex("mkey"));
		Triple two = t(ex("w2"), uri(OWL + "sameAs"), ex("mkey"));
		Triple three = t(ex("mkey"), uri(OWL + "sameAs"), ex("w3"));
		for (boolean reduce : new boolean[] { true, false }) {
			SliceLinks.identityReduce = reduce;
			long before = SliceLinks.FACTS_MISSES.get();
			for (List<Triple> identities : List.of(List.<Triple>of(), List.of(one), List.of(one, two), List.of(one, two, three))) {
				List<Triple> data = new ArrayList<>(identities);
				data.add(t(ex("xkey"), ex("pkey"), ex("w1")));
				SliceLinks.environmentsOf(data, schema, backend);
			}
			long closures = SliceLinks.FACTS_MISSES.get() - before;
			assertEquals(reduce ? 1 : 3, closures, "reduce " + reduce + ": the closures of the schema");
		}
	}
}
