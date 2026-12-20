/*
 * SPDX-License-Identifier: MIT
 * SlicingDifferentialTest.java - the closure of a world cut in slices is the closure of the whole world, for the four base reasoners.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMicroReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.Rule;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The guarantee of the slicing of a world ({@link Slicing}, the switch {@value Slicing#PROPERTY}): what the backend deduces for a world cut in slices, run side by side, is what it
 * deduces for the whole world, blank nodes included (the two graphs are isomorphic: the number of blank nodes that the backend invents and where they are is the same). The reference
 * is the same closure with the switch off. The worlds are random with fixed seeds, made of clusters of individuals with few ties between them, and of the constructs that the cut
 * depends on: functional and inverse functional properties with conflicting values, an identity, disjoint classes with instances on both sides, enumerations with restrictions and
 * ranges on them, chains, inverses, sub-properties, domains and ranges, cardinalities; and the fixed worlds that put each of them across what would be two slices. A world that
 * the backend does not settle, or that the slicing does not serve (the switch is only a request), is not compared; most of them must be compared. The analysis of the rules
 * ({@link SliceRules}) is tested to serve the four reasoners and to refuse a rule of another shape.
 */
class SlicingDifferentialTest {
	private static final String EX = "urn:example:slicing:";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";
	private static final String OWL = "http://www.w3.org/2002/07/owl#";
	private static final Node TYPE = uri(RDF + "type");
	private static final List<String> PROPERTY_KINDS = List.of("FunctionalProperty", "InverseFunctionalProperty", "TransitiveProperty", "SymmetricProperty", "ObjectProperty");
	/**
	 * The seeds of the worlds that OWL Full of Jena alone, before any cut, cannot give a comparison for: one run does not end in a time or a memory that a test can have (11000045, 11000070, 11000082, 12000004, 12000007, 12000014: an
	 * existential restriction on an enumeration, with the members of the enumeration in a sub-class of the restriction; 13000011, 13000012, 13000018, 13000053: worlds with a restriction on a value, E08-T032a, where
	 * one run of Jena alone runs the memory of a test out), or the same closure run twice gives two answers (11000071, 11000079, 12000008, 12000025, 13000031: the
	 * rules fire in the order of the hash of the labels of the blank nodes, and the number of blank nodes that Jena invents depends on it: 1558 or 1594 statements for 13000031).
	 */
	private static final Set<Long> UNUSABLE_IN_FULL = Set.of(11_000_045L, 11_000_070L, 11_000_071L, 11_000_079L, 11_000_082L, 12_000_004L, 12_000_007L, 12_000_008L, 12_000_014L, 12_000_025L,
		13_000_011L, 13_000_012L, 13_000_018L, 13_000_053L, 13_000_031L);
	/** The seeds from which a minimum cardinality may have an enumeration for the range of its property (the worlds before them are as they were when they were checked). */
	private static final long MINIMUM_WITH_RANGE_FROM = 12_000_000L;
	/** The seeds from which the schema of a world also has restrictions on a value ({@code owl:hasValue}): the worlds before them are as they were when they were checked. */
	private static final long HAS_VALUE_FROM = 13_000_000L;
	/** A closure with more statements than this is not compared: OWL Full invents blank nodes at every run of some worlds, and a run does not return. */
	private static final int MAX_DEDUCED = 4000;

	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	static Stream<String> profiles() {
		return Stream.of(RDFSRuleReasonerFactory.URI, OWLMicroReasonerFactory.URI, OWLMiniReasonerFactory.URI, OWLFBRuleReasonerFactory.URI);
	}

	@BeforeEach
	void settings() {
		System.setProperty(Slicing.MIN_PROPERTY, "12");
		System.setProperty(Slicing.SLICES_PROPERTY, "4");
	}

	@AfterEach
	void restore() {
		System.clearProperty(Slicing.PROPERTY);
		System.clearProperty(Slicing.MIN_PROPERTY);
		System.clearProperty(Slicing.SLICES_PROPERTY);
		Slicing.observer = null;
		Slicing.declined = null;
	}

	private static Node uri(String iri) {
		return NodeFactory.createURI(iri);
	}

	private static Node ex(String name) {
		return uri(EX + name);
	}

	private static Triple t(Node s, Node p, Node o) {
		return Triple.create(s, p, o);
	}

	private static <T> T pick(Random random, List<T> from) {
		return from.get(random.nextInt(from.size()));
	}

	// ---- what is compared ----

	/** What the backend deduces for a graph, as the evaluation asks it (the fixed point), with the switch as given; null if the backend does not settle or the closure is not served. */
	private static Graph deduced(Reasoner backend, Graph graph, boolean slicing) {
		System.setProperty(Slicing.PROPERTY, String.valueOf(slicing));
		EvaluationStats.begin();
		try {
			return new BackendClosure(backend, new ClosureMemo().begin(), EvaluationStats.current(), true).deducedByBackend(graph);
		} catch (IllegalStateException | StackOverflowError | org.apache.jena.reasoner.ReasonerException e) {
			// the backend does not settle, or Jena refuses a list of the world (it reads some as an intersection), or recurses without end on one
			return null;
		} finally {
			EvaluationStats.end();
		}
	}

	/**
	 * Whether two answers of the backend for a world are the same: isomorphic, as the switch must give them; for OWL Full the same up to blank nodes in both directions
	 * ({@link BlankHomomorphism}: the same ground part, each answer implied by the other), because Jena Full is not repeatable on the nodes it invents: the number of blank nodes of the
	 * whole world is 88, 91 or 94 for seed 13000052 on copies of one graph, and a cut that repeats a group of them once more than another run is the same answer.
	 */
	private static boolean same(Graph first, Graph second, Graph world, boolean full) {
		if (first.isIsomorphicWith(second)) {
			return true;
		}
		if (!full) {
			return false;
		}
		Set<Node> constants = new java.util.HashSet<>();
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

	/** The comparison of the answers with the switch on and off: a message with what differs, or null if they are the same; sets {@code sliced} when the world was cut. */
	private static String compare(Reasoner backend, Graph graph, AtomicInteger sliced, AtomicInteger skipped, boolean full) {
		Graph whole = deduced(backend, graph, false);
		if (whole == null || whole.size() > MAX_DEDUCED) {
			skipped.incrementAndGet();
			return null;
		}
		// OWL Full is not deterministic on some worlds: the same closure twice gives two answers (the order of the rules depends on the labels of the blank nodes), and a world
		// that does not give the same answer to itself has no answer to be compared with
		for (int repeat = 0; repeat < 3; repeat++) {
			Graph again = deduced(backend, graph, false);
			if (again == null || !same(whole, again, graph, full)) {
				skipped.incrementAndGet();
				return null;
			}
		}
		int[] cuts = { 0 };
		Slicing.observer = plan -> cuts[0]++;
		Graph cut = deduced(backend, graph, true);
		Slicing.observer = null;
		if (cuts[0] == 0) {
			skipped.incrementAndGet();
			return null;
		}
		sliced.incrementAndGet();
		if (cut == null) {
			return "the world cut in slices is not settled, and the whole is";
		}
		if (same(whole, cut, graph, full)) {
			return null;
		}
		Set<Triple> wholeSet = whole.find().toSet();
		Set<Triple> cutSet = cut.find().toSet();
		Set<String> missing = new TreeSet<>();
		Set<String> extra = new TreeSet<>();
		wholeSet.stream().filter(x -> !cutSet.contains(x) && !blank(x)).forEach(x -> missing.add(show(x)));
		cutSet.stream().filter(x -> !wholeSet.contains(x) && !blank(x)).forEach(x -> extra.add(show(x)));
		long blanksWhole = wholeSet.stream().filter(SlicingDifferentialTest::blank).count();
		long blanksCut = cutSet.stream().filter(SlicingDifferentialTest::blank).count();
		return "missing " + limited(missing) + ", extra " + limited(extra) + ", statements with blank nodes: " + blanksWhole + " whole, " + blanksCut + " cut";
	}

	private static boolean blank(Triple x) {
		return x.getSubject().isBlank() || x.getObject().isBlank();
	}

	private static String show(Triple x) {
		return x.toString().replace(EX, ":");
	}

	private static String limited(Set<String> rows) {
		return rows.size() > 6 ? rows.stream().limit(6).toList() + " and " + (rows.size() - 6) + " more" : rows.toString();
	}

	private static Graph graphOf(List<Triple> triples) {
		Graph graph = GraphFactory.createDefaultGraph();
		triples.forEach(graph::add);
		return graph;
	}

	// ---- random worlds ----

	/**
	 * A world of clusters of individuals: statements inside a cluster, a few between clusters and on a hub, with a random schema of the constructs the cut depends on. {@code kinds}
	 * limits what the schema may hold, as the profiles differ in what they do with it.
	 */
	static Graph world(long seed) {
		Random random = new Random(seed);
		List<Node> classes = new ArrayList<>();
		List<Node> properties = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			classes.add(ex("C" + i));
			properties.add(ex("p" + i));
		}
		int clusters = 5 + random.nextInt(8);
		int size = 3 + random.nextInt(3);
		List<Node> individuals = new ArrayList<>();
		for (int i = 0; i < clusters * size; i++) {
			individuals.add(ex("i" + i));
		}
		List<Triple> out = new ArrayList<>();
		schema(random, seed, out, classes, properties, individuals);
		if (seed >= HAS_VALUE_FROM) {
			valueRestrictions(random, out, classes, properties, individuals);
		}
		int statements = 25 + random.nextInt(45);
		for (int i = 0; i < statements; i++) {
			int cluster = random.nextInt(clusters);
			Node subject = individuals.get(cluster * size + random.nextInt(size));
			Node other = random.nextInt(8) == 0 ? pick(random, individuals) : individuals.get(cluster * size + random.nextInt(size));
			if (random.nextInt(25) == 0) {
				other = individuals.get(0);
			}
			switch (random.nextInt(12)) {
				case 0, 1, 2 -> out.add(t(subject, TYPE, pick(random, classes)));
				case 3, 4, 5, 6 -> out.add(t(subject, pick(random, properties), other));
				case 7 -> out.add(t(subject, pick(random, properties), NodeFactory.createLiteralByValue(random.nextInt(4), XSDDatatype.XSDinteger)));
				case 8 -> out.add(t(subject, ex("free" + random.nextInt(3)), other));
				case 9 -> out.add(t(subject, uri(RDFS + "label"), NodeFactory.createLiteralString("l" + random.nextInt(5))));
				case 10 -> out.add(t(subject, uri(OWL + (random.nextBoolean() ? "sameAs" : "differentFrom")), other));
				default -> out.add(t(subject, ex("free" + random.nextInt(3)), pick(random, classes)));
			}
		}
		return graphOf(out);
	}

	private static void schema(Random random, long seed, List<Triple> out, List<Node> classes, List<Node> properties, List<Node> individuals) {
		int n = random.nextInt(11);
		for (int i = 0; i < n; i++) {
			switch (random.nextInt(14)) {
				case 0 -> out.add(t(pick(random, classes), uri(RDFS + "subClassOf"), pick(random, classes)));
				case 1 -> out.add(t(pick(random, properties), uri(RDFS + "subPropertyOf"), pick(random, properties)));
				case 2 -> out.add(t(pick(random, properties), uri(RDFS + "domain"), pick(random, classes)));
				case 3 -> out.add(t(pick(random, properties), uri(RDFS + "range"), pick(random, classes)));
				case 4 -> out.add(t(pick(random, properties), uri(OWL + "inverseOf"), pick(random, properties)));
				case 5 -> out.add(t(pick(random, classes), uri(OWL + "equivalentClass"), pick(random, classes)));
				case 6 -> out.add(t(pick(random, properties), uri(OWL + "equivalentProperty"), pick(random, properties)));
				case 7, 8 -> out.add(t(pick(random, properties), TYPE, uri(OWL + pick(random, PROPERTY_KINDS))));
				case 9 -> out.add(t(pick(random, classes), uri(OWL + "disjointWith"), pick(random, classes)));
				case 10, 11 -> restriction(random, seed, out, classes, properties, individuals);
				case 12 -> out.add(t(pick(random, classes), TYPE, uri(OWL + "Class")));
				default -> out.add(t(pick(random, properties), TYPE, uri(RDF + "Property")));
			}
		}
	}

	/** A restriction on a property, with a class that is a sub-class of it; with an enumeration for filler, or the range of the property, half of the time. */
	private static void restriction(Random random, long seed, List<Triple> out, List<Node> classes, List<Node> properties, List<Node> individuals) {
		Node restriction = random.nextBoolean() ? NodeFactory.createBlankNode() : ex("R" + random.nextInt(1000));
		Node property = pick(random, properties);
		out.add(t(restriction, TYPE, uri(OWL + "Restriction")));
		out.add(t(restriction, uri(OWL + "onProperty"), property));
		out.add(t(pick(random, classes), uri(RDFS + "subClassOf"), restriction));
		switch (random.nextInt(5)) {
			case 0, 1 -> {
				Node filler = pick(random, classes);
				if (random.nextBoolean()) {
					filler = enumeration(random, out, individuals);
					if (random.nextBoolean()) {
						out.add(t(property, uri(RDFS + "range"), filler));
					}
				}
				out.add(t(restriction, uri(OWL + (random.nextBoolean() ? "someValuesFrom" : "allValuesFrom")), filler));
			}
			case 2 -> {
				out.add(t(restriction, uri(OWL + "minCardinality"), NodeFactory.createLiteralByValue(1, XSDDatatype.XSDnonNegativeInteger)));
				if (seed >= MINIMUM_WITH_RANGE_FROM && random.nextBoolean()) {
					// the minimum makes a value, which the range makes a member of the enumeration
					out.add(t(property, uri(RDFS + "range"), enumeration(random, out, individuals)));
				}
			}
			case 3 -> out.add(t(restriction, uri(OWL + "maxCardinality"), NodeFactory.createLiteralByValue(1, XSDDatatype.XSDnonNegativeInteger)));
			default -> out.add(t(restriction, uri(OWL + "cardinality"), NodeFactory.createLiteralByValue(1, XSDDatatype.XSDnonNegativeInteger)));
		}
	}

	/**
	 * One or two restrictions on a value, with a class that is a sub-class of each, and the constructs that the value meets: a functional property (a second value of the property is the
	 * same node), a domain and a range for the property (what has the value has a type), a disjointness, and sometimes the same value for a second property (a rule makes them equivalent).
	 */
	private static void valueRestrictions(Random random, List<Triple> out, List<Node> classes, List<Node> properties, List<Node> individuals) {
		int count = 1 + random.nextInt(2);
		Node value = individuals.get(random.nextInt(4));
		for (int i = 0; i < count; i++) {
			Node restriction = random.nextBoolean() ? NodeFactory.createBlankNode() : ex("V" + random.nextInt(1000));
			Node property = pick(random, properties);
			out.add(t(restriction, TYPE, uri(OWL + "Restriction")));
			out.add(t(restriction, uri(OWL + "onProperty"), property));
			out.add(t(restriction, uri(OWL + "hasValue"), i == 0 || random.nextBoolean() ? value : pick(random, individuals)));
			out.add(t(pick(random, classes), uri(RDFS + "subClassOf"), restriction));
			if (random.nextInt(3) == 0) {
				out.add(t(property, TYPE, uri(OWL + (random.nextBoolean() ? "FunctionalProperty" : "InverseFunctionalProperty"))));
			}
			if (random.nextInt(3) == 0) {
				out.add(t(property, uri(RDFS + (random.nextBoolean() ? "domain" : "range")), pick(random, classes)));
			}
			if (random.nextInt(4) == 0) {
				out.add(t(pick(random, classes), uri(OWL + "disjointWith"), pick(random, classes)));
			}
		}
	}

	/** An enumeration of one to three individuals (mostly one: the case where the backend makes what is of the class equal to the member). */
	private static Node enumeration(Random random, List<Triple> out, List<Node> individuals) {
		Node enumeration = ex("E" + random.nextInt(1000));
		int members = random.nextInt(4) == 0 ? 2 + random.nextInt(2) : 1;
		out.add(t(enumeration, TYPE, uri(OWL + "Class")));
		Node tail = uri(RDF + "nil");
		for (int i = 0; i < members; i++) {
			Node cell = NodeFactory.createBlankNode();
			out.add(t(cell, uri(RDF + "first"), pick(random, individuals)));
			out.add(t(cell, uri(RDF + "rest"), tail));
			tail = cell;
		}
		out.add(t(enumeration, uri(OWL + "oneOf"), tail));
		return enumeration;
	}

	/** The comparison of many seeds for a profile, with the counts of the worlds cut and left alone. */
	private static void compareSeeds(String profile, long from, int count, int minimumPercent) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		List<String> failures = new ArrayList<>();
		AtomicInteger sliced = new AtomicInteger();
		AtomicInteger skipped = new AtomicInteger();
		for (long seed = from; seed < from + count; seed++) {
			if (profile.equals(OWLFBRuleReasonerFactory.URI) && UNUSABLE_IN_FULL.contains(seed)) {
				continue;
			}
			Graph graph = world(seed);
			String difference = compare(backend, graph, sliced, skipped, profile.equals(OWLFBRuleReasonerFactory.URI));
			if (difference != null) {
				failures.add("seed " + seed + ": " + difference);
			}
		}
		assertTrue(failures.isEmpty(), failures.size() + " worlds differ when cut in slices; the first:\n" + String.join("\n", failures.subList(0, Math.min(3, failures.size()))));
		assertTrue(sliced.get() * 100 >= minimumPercent * (sliced.get() + skipped.get()), "too few worlds cut: " + sliced + " of " + (sliced.get() + skipped.get()));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void randomWorldsCutInSlicesGiveTheSameClosure(String profile) {
		compareSeeds(profile, 11_000_000L, profile.equals(OWLFBRuleReasonerFactory.URI) ? 90 : 120, 30);
	}

	/** The worlds where the minimum of a restriction makes a value that the range makes a member of an enumeration: what has the restriction is tied to the member. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void worldsWhereAMinimumMakesAMemberOfAnEnumerationGiveTheSameClosure(String profile) {
		compareSeeds(profile, MINIMUM_WITH_RANGE_FROM, profile.equals(OWLFBRuleReasonerFactory.URI) ? 40 : 100, 30);
	}

	/** The worlds with restrictions on a value: what has the value is tied to it, so that what the backend says of the value and of its holders is said in one slice. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void worldsWithARestrictionOnAValueGiveTheSameClosure(String profile) {
		compareSeeds(profile, HAS_VALUE_FROM, profile.equals(OWLFBRuleReasonerFactory.URI) ? 60 : 120, 30);
	}

	/**
	 * Seed 13000052 with OWL Full: the whole world on copies of one graph gives 88, 91 or 94 statements with blank nodes (Jena Full is not repeatable), and the world cut in
	 * slices gave from 88 to 109 because the slices gave up as many copies of the groups of the schema as the run of the schema alone has. Each cut is the same answer as a whole run up to blank nodes in both directions.
	 */
	@Test
	void theWorldOfSeed13000052CutInSlicesIsTheWholeWorldUpToBlankNodes() {
		Reasoner backend = BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false);
		Graph world = world(13_000_052L);
		for (int run = 0; run < 6; run++) {
			Graph whole = deduced(backend, graphOf(world.find().toList()), false);
			Graph cut = deduced(backend, graphOf(world.find().toList()), true);
			assertTrue(whole != null && cut != null);
			assertTrue(same(whole, cut, world, true), "run " + run + ": the cut world is not the whole world up to blank nodes");
		}
	}

	// ---- fixed worlds: each construct across two slices ----

	/** Many statements about independent individuals, so that the world is cut in slices, and the construct to test with individuals that would be in different ones. */
	private static List<Triple> clusters(List<Triple> construct) {
		List<Triple> out = new ArrayList<>(construct);
		for (int i = 0; i < 40; i++) {
			out.add(t(ex("w" + i), ex("link"), ex("v" + i)));
			out.add(t(ex("w" + i), uri(RDFS + "label"), NodeFactory.createLiteralString("w" + i)));
		}
		return out;
	}

	private static Graph fixed(List<Triple> construct) {
		return graphOf(clusters(construct));
	}

	static List<Graph> fixedWorlds() {
		Node a = ex("a");
		Node b = ex("b");
		Node c = ex("c");
		Node d = ex("d");
		List<Graph> worlds = new ArrayList<>();
		// functional: two values of one subject are the same, and what is said of one is said of the other
		worlds.add(fixed(List.of(t(ex("author"), TYPE, uri(OWL + "FunctionalProperty")), t(a, ex("author"), b), t(a, ex("author"), c), t(b, ex("born"), ex("y1")),
			t(d, ex("cites"), c))));
		// inverse functional with a shared literal and a shared node
		worlds.add(fixed(List.of(t(ex("code"), TYPE, uri(OWL + "InverseFunctionalProperty")), t(a, ex("code"), NodeFactory.createLiteralByValue(7, XSDDatatype.XSDinteger)),
			t(b, ex("code"), NodeFactory.createLiteralByValue(7, XSDDatatype.XSDinteger)), t(a, ex("label2"), ex("x")), t(c, ex("sees"), a), t(d, ex("sees"), b))));
		// disjoint classes with an instance each, in no way tied: the backend says they are different
		worlds.add(fixed(List.of(t(ex("Painting"), uri(OWL + "disjointWith"), ex("Sculpture")), t(a, TYPE, ex("Painting")), t(b, TYPE, ex("Sculpture")), t(c, TYPE, ex("Painting")))));
		// an enumeration of one member, a restriction on it and what has the restriction
		Node cell = NodeFactory.createBlankNode();
		worlds.add(fixed(List.of(t(ex("Only"), TYPE, uri(OWL + "Class")), t(ex("Only"), uri(OWL + "oneOf"), cell), t(cell, uri(RDF + "first"), ex("m")),
			t(cell, uri(RDF + "rest"), uri(RDF + "nil")), t(ex("R"), TYPE, uri(OWL + "Restriction")), t(ex("R"), uri(OWL + "onProperty"), ex("madeIn")),
			t(ex("R"), uri(OWL + "someValuesFrom"), ex("Only")), t(ex("Work"), uri(RDFS + "subClassOf"), ex("R")), t(a, TYPE, ex("Work")), t(a, ex("madeIn"), ex("m")),
			t(ex("m"), uri(RDFS + "label"), NodeFactory.createLiteralString("m")), t(b, ex("bornIn"), ex("m")), t(c, ex("visited"), ex("m")))));
		// a transitive chain through a node that other statements have
		worlds.add(fixed(List.of(t(ex("partOf"), TYPE, uri(OWL + "TransitiveProperty")), t(a, ex("partOf"), b), t(b, ex("partOf"), c), t(c, ex("partOf"), d))));
		// an inverse and a range: what the object of a statement is said to be, with statements of its own
		worlds.add(fixed(List.of(t(ex("owns"), uri(OWL + "inverseOf"), ex("ownedBy")), t(ex("owns"), uri(RDFS + "range"), ex("Thing1")), t(a, ex("owns"), b),
			t(b, ex("ownedBy"), c), t(ex("Thing1"), uri(RDFS + "subClassOf"), ex("Stuff")), t(b, ex("made"), d))));
		// a cardinality of one: two values of the property are the same
		worlds.add(fixed(List.of(t(ex("R1"), TYPE, uri(OWL + "Restriction")), t(ex("R1"), uri(OWL + "onProperty"), ex("spouse")),
			t(ex("R1"), uri(OWL + "maxCardinality"), NodeFactory.createLiteralByValue(1, XSDDatatype.XSDnonNegativeInteger)), t(ex("Person"), uri(RDFS + "subClassOf"), ex("R1")),
			t(a, TYPE, ex("Person")), t(a, ex("spouse"), b), t(a, ex("spouse"), c), t(c, ex("knows"), d))));
		// a restriction on a value: two works of a class that has it, the value with statements of its own, and a second value of a functional property
		Node held = ex("heldBy");
		List<Triple> hasValue = List.of(t(ex("RV"), TYPE, uri(OWL + "Restriction")), t(ex("RV"), uri(OWL + "onProperty"), held), t(ex("RV"), uri(OWL + "hasValue"), ex("owner")),
			t(ex("Work2"), uri(RDFS + "subClassOf"), ex("RV")), t(a, TYPE, ex("Work2")), t(b, TYPE, ex("Work2")), t(ex("owner"), ex("born"), ex("y2")), t(c, ex("sees"), ex("owner")),
			t(d, ex("sees"), b));
		worlds.add(fixed(hasValue));
		List<Triple> functionalValue = new ArrayList<>(hasValue);
		functionalValue.addAll(List.of(t(held, TYPE, uri(OWL + "FunctionalProperty")), t(a, held, c), t(c, ex("born"), ex("y3")), t(d, ex("cites"), c)));
		worlds.add(fixed(functionalValue));
		// the holders of the value have a domain that is disjoint from the class of another individual, which no statement ties to them
		List<Triple> disjoint = new ArrayList<>(hasValue);
		disjoint.addAll(List.of(t(held, uri(RDFS + "domain"), ex("Owned")), t(ex("Owned"), uri(OWL + "disjointWith"), ex("Free")), t(ex("far"), TYPE, ex("Free"))));
		worlds.add(fixed(disjoint));
		// an identity written in the data, and statements about the two names
		worlds.add(fixed(List.of(t(a, uri(OWL + "sameAs"), b), t(b, ex("likes"), c), t(d, ex("sees"), a), t(d, ex("sees"), b))));
		return worlds;
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void fixedWorldsCutInSlicesGiveTheSameClosure(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		List<String> failures = new ArrayList<>();
		AtomicInteger sliced = new AtomicInteger();
		AtomicInteger skipped = new AtomicInteger();
		List<Graph> worlds = fixedWorlds();
		for (int i = 0; i < worlds.size(); i++) {
			String difference = compare(backend, worlds.get(i), sliced, skipped, profile.equals(OWLFBRuleReasonerFactory.URI));
			if (difference != null) {
				failures.add("world " + i + ": " + difference);
			}
		}
		assertTrue(failures.isEmpty(), String.join("\n", failures));
		assertTrue(sliced.get() >= worlds.size() - 2, "the fixed worlds are cut: " + sliced + " of " + worlds.size());
	}

	/** A functional property whose two values have two values each, seven steps down to two nodes of disjoint classes (the second tester, C33): the rules need seven passes over what they derive. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void aChainOfIdentitiesOfSevenStepsIsCutLikeTheWholeWorld(String profile) {
		StringBuilder ttl = new StringBuilder("ex:f a owl:FunctionalProperty . ex:n7_1 a ex:A . ex:n7_2 a ex:B . ex:A owl:disjointWith ex:B . ex:a ex:f ex:n1_1 , ex:n1_2 . ");
		for (int k = 1; k < 7; k++) {
			ttl.append("ex:n").append(k).append("_1 ex:f ex:n").append(k + 1).append("_1 . ex:n").append(k).append("_2 ex:f ex:n").append(k + 1).append("_2 . ");
		}
		List<Triple> construct = new ArrayList<>();
		SlicingKit.parse(ttl.toString().replace("ex:", "ex:")).find().forEachRemaining(construct::add);
		Reasoner backend = BaseReasoners.create(profile, null, false);
		AtomicInteger sliced = new AtomicInteger();
		AtomicInteger skipped = new AtomicInteger();
		assertNull(compare(backend, fixed(construct), sliced, skipped, profile.equals(OWLFBRuleReasonerFactory.URI)));
		assertTrue(sliced.get() + skipped.get() == 1);
	}

	// ---- the switch, the analysis of the rules, the limits ----

	@Test
	void theSwitchIsOnByDefaultAndTheWorldIsNotCutWhenItIsFalse() {
		System.clearProperty(Slicing.PROPERTY);
		assertTrue(Slicing.enabled(), "on by default");
		System.setProperty(Slicing.PROPERTY, "FALSE");
		assertFalse(Slicing.enabled());
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		assertNull(Slicing.plan(fixedWorlds().get(0), backend));
	}

	@Test
	void aWorldWithAConstructThatIsNotServedIsNotCut() {
		System.setProperty(Slicing.PROPERTY, "true");
		List<String> reasons = new ArrayList<>();
		Slicing.declined = reasons::add;
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		List<Triple> construct = List.of(t(ex("A"), uri(OWL + "unionOf"), ex("l")));
		assertNull(Slicing.plan(fixed(construct), backend));
		assertEquals(1, reasons.size());
		assertTrue(reasons.get(0).contains("unionOf"), reasons.get(0));
		reasons.clear();
		assertNull(Slicing.plan(graphOf(List.of(t(ex("a"), ex("p"), ex("b")))), backend));
		assertTrue(reasons.get(0).contains("data statements"), reasons.get(0));
	}

	@Test
	void aRestrictionOnAValueIsServedOnlyWithANodeWithANameForValue() {
		System.setProperty(Slicing.PROPERTY, "true");
		List<String> reasons = new ArrayList<>();
		Slicing.declined = reasons::add;
		Reasoner backend = BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false);
		Node hasValue = uri(OWL + "hasValue");
		for (Node value : List.of(NodeFactory.createLiteralString("x"), NodeFactory.createBlankNode())) {
			reasons.clear();
			assertNull(Slicing.plan(fixed(List.of(t(ex("R"), TYPE, uri(OWL + "Restriction")), t(ex("R"), uri(OWL + "onProperty"), ex("p")), t(ex("R"), hasValue, value))), backend));
			assertEquals(1, reasons.size());
			assertTrue(reasons.get(0).contains("hasValue") || reasons.get(0).contains("name"), reasons.get(0));
		}
		// two values for one restriction are not one value
		reasons.clear();
		assertNull(Slicing.plan(fixed(List.of(t(ex("R"), hasValue, ex("a")), t(ex("R"), hasValue, ex("b")))), backend));
		assertEquals(1, reasons.size());
		// a node with a name is served: the world is cut
		Slicing.declined = null;
		assertTrue(Slicing.plan(fixed(List.of(t(ex("R"), hasValue, ex("a")), t(ex("R"), uri(OWL + "onProperty"), ex("p")))), backend) != null);
	}

	@Test
	void theRulesOfTheFourReasonersAreServedAndTheRuleOfAnotherShapeIsNot() {
		profiles().forEach(profile -> assertNull(SliceRules.why(BaseReasoners.create(profile, null, false)), profile));
		// two statements that share only a predicate are joined by no node: no cut can keep them together
		assertTrue(SliceRules.check(Rule.parseRules("[r: (?a ?p ?b) (?c ?p ?d) -> (?a <urn:x:near> ?c)]")).contains("share no node"));
		// a join at the object of a predicate that the schema does not bind
		assertTrue(SliceRules.check(Rule.parseRules("[r: (?a ?p ?b) (?c ?q ?b) -> (?a <urn:x:near> ?c)]")).contains("does not bind"));
		// a builtin that is not known
		assertTrue(SliceRules.check(Rule.parseRules("[r: (?a ?p ?b) strConcat(?a ?b ?c) -> (?a <urn:x:near> ?c)]")).contains("strConcat"));
		// the rules that join at the subject, or at the object of a predicate that the schema binds, are served
		assertNull(SliceRules.check(Rule.parseRules("[r: (?a ?p ?b) (?a ?q ?c) -> (?b <urn:x:near> ?c)]")));
		assertNull(SliceRules.check(Rule.parseRules("[r: (?p rdf:type owl:TransitiveProperty) (?a ?p ?b) (?b ?p ?c) -> (?a ?p ?c)]")));
	}

	@Test
	void worldsAreCutIntoMoreThanOneSliceWhereTheDataAreIndependent() {
		System.setProperty(Slicing.PROPERTY, "true");
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		Slicing.Plan plan = Slicing.plan(fixedWorlds().get(2), backend);
		assertTrue(plan != null && plan.slices().size() == 4 && plan.groups() > 10, "the independent statements are many groups: " + (plan == null ? "none" : plan.groups()));
		Set<Triple> all = new HashSet<>();
		plan.slices().forEach(slice -> slice.find().forEachRemaining(all::add));
		assertEquals(plan.slices().stream().mapToInt(Graph::size).sum(), all.size(), "no statement is in two slices");
		// the two instances of the disjoint classes are in one slice
		assertTrue(plan.slices().stream().anyMatch(slice -> slice.contains(ex("a"), TYPE, ex("Painting")) && slice.contains(ex("b"), TYPE, ex("Sculpture"))),
			"the instances of two disjoint classes are in one slice");
	}
}
