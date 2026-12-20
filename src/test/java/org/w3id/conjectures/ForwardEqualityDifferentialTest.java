/*
 * SPDX-License-Identifier: MIT
 * ForwardEqualityDifferentialTest.java - the fixed point with the forward substitution of owl:sameAs is the fixed point of standard Jena.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.reasoner.rulesys.FBRuleInfGraph;
import org.apache.jena.reasoner.rulesys.FBRuleReasoner;
import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMicroReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasoner;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.Rule;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The twin of OWL Mini and Full ({@link ForwardEquality}: {@code equality1} replaced by the forward rules {@code eqS} and {@code eqO}) has the same closed sets as the standard
 * reasoner, so the same fixed point, which is what {@link BackendClosure} computes. The reference is the fixed point of the standard reasoner ({@link BackendClosure#close}); what is
 * compared is the part that says something of the names the graph has (the ground statements and the ones about the blank nodes the graph declares: the blank nodes that the backend invents
 * are not comparable). Random worlds with fixed seeds, from the generator of {@link OwlFixedPointTest} and from its extension here (cardinalities, single enumerations as ranges,
 * functional properties, {@code owl:sameAs}), and fixed worlds for the cases where substitution matters. A world on which Jena does not settle is not compared (the seeds listed below, found
 * by running every world in its own process under a time cap; the same worlds do not settle with the standard reasoner either); most worlds must be. A mutant of the twin (without
 * {@code eqO}, without {@code eqS}) must be found by the same comparison, or the test would be blind to a mistake in the rules.
 */
class ForwardEqualityDifferentialTest {
	private static final String EX = "urn:example:forward-equality:";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";
	private static final String OWL = "http://www.w3.org/2002/07/owl#";
	private static final Node TYPE = uri(RDF + "type");
	private static final Node SAME_AS = uri(OWL + "sameAs");
	private static final Node SUB_CLASS = uri(RDFS + "subClassOf");
	private static final Node RANGE = uri(RDFS + "range");
	private static final List<Node> CLASSES = List.of(uri(EX + "C0"), uri(EX + "C1"), uri(EX + "C2"), uri(EX + "C3"));
	private static final List<Node> PROPERTIES = List.of(uri(EX + "p0"), uri(EX + "p1"), uri(EX + "p2"), uri(EX + "p3"));
	private static final List<Node> INDIVIDUALS = List.of(uri(EX + "i0"), uri(EX + "i1"), uri(EX + "i2"), uri(EX + "i3"));
	/** The worlds on which a run of Jena does not return (memory is exhausted, with the standard reasoner too), by seed of the extension, for Full; found by the probe of E08-T042a. */
	private static final Set<Long> NOT_SETTLING_FULL_BASIC = Set.of(8_000_012L, 8_000_031L, 8_000_040L);
	private static final Set<Long> NOT_SETTLING_FULL_EXTENDED = Set.of(8_500_000L, 8_500_003L, 8_500_019L, 8_500_027L, 8_500_038L);
	/**
	 * The world where Jena is not repeatable (found in E08-T047a, explained in E08-T049a and E08-T080a: rule {@code oneOf2} and the built-in {@code listEqual}, which reads one
	 * {@code rdf:first} per list cell, the first one the graph lists, and after the equality {@code i0 = i1} a cell has two; with the standard reasoner too the outcome depends on the order of the
	 * statements, with the twin also on the labels of the blank nodes, which are random). Not compared in the restricted test; in the plain test it is compared except for {@link #UNSTABLE_STATEMENTS}.
	 */
	private static final Set<Long> UNSTABLE_FULL_EXTENDED = Set.of(8_500_030L);
	/** What the two enumerations {C3 oneOf (i0)} and {C2 oneOf (i1)} of that world give or not by chance: the equivalence of the two classes ({@code oneOf2}) and the two subclass statements ({@code equivalentClass1}). */
	private static final Set<Triple> UNSTABLE_STATEMENTS = Set.of(
		t(ex("C2"), uri(OWL + "equivalentClass"), ex("C3")), t(ex("C3"), uri(OWL + "equivalentClass"), ex("C2")),
		t(ex("C2"), SUB_CLASS, ex("C3")), t(ex("C3"), SUB_CLASS, ex("C2")));
	private static final int SEEDS = Integer.getInteger("forward.seeds", 40);

	@AfterEach
	void restore() {
		System.clearProperty(ForwardEquality.PROPERTY);
		System.clearProperty(ForwardEquality.ONE_OF_PROPERTY);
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

	private static Graph graphOf(List<Triple> triples) {
		Graph graph = GraphFactory.createDefaultGraph();
		triples.forEach(graph::add);
		return graph;
	}

	private static Reasoner standard(boolean full) {
		return full ? ReasonerRegistry.getOWLReasoner() : ReasonerRegistry.getOWLMiniReasoner();
	}

	// ---- what is compared ----

	private static Set<Node> blanksOf(Graph graph) {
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

	private static Set<Triple> comparable(Graph closed, Set<Node> declared) {
		Set<Triple> out = new HashSet<>();
		closed.find().forEachRemaining(x -> {
			if ((!x.getSubject().isBlank() || declared.contains(x.getSubject())) && (!x.getObject().isBlank() || declared.contains(x.getObject()))) {
				out.add(x);
			}
		});
		return out;
	}

	/** The fixed point of a reasoner on a graph, comparable part; null if it does not settle in the runs the cap allows. */
	private static Set<Triple> fixedPoint(Reasoner backend, Graph graph) {
		try {
			return comparable(BackendClosure.close(backend, graph), blanksOf(graph));
		} catch (IllegalStateException e) {
			return null;
		}
	}

	private static String show(Set<Triple> triples) {
		Set<String> out = new TreeSet<>();
		triples.forEach(x -> out.add(x.toString().replace(EX, ":")));
		return out.size() > 10 ? out.stream().limit(10).toList() + " and " + (out.size() - 10) + " more" : out.toString();
	}

	private static String difference(Set<Triple> expected, Set<Triple> actual) {
		if (expected.equals(actual)) {
			return null;
		}
		Set<Triple> missing = new HashSet<>(expected);
		missing.removeAll(actual);
		Set<Triple> extra = new HashSet<>(actual);
		extra.removeAll(expected);
		return "twin lacks " + show(missing) + ", twin has more " + show(extra);
	}

	/** Counters and the first differences of a run of comparisons. */
	private static final class Tally {
		final List<String> failures = new ArrayList<>();
		int compared;
		int skipped;

		void compare(String where, Reasoner reference, Reasoner other, Graph graph) {
			compare(where, reference, other, graph, Set.of());
		}

		/**
		 * As {@link #compare(String, Reasoner, Reasoner, Graph)}, but the statements in {@code tolerated} are left out of both sides: they are the ones that Jena itself gives or does not give
		 * by the order in which its graph lists the statements ({@link #UNSTABLE_FULL_EXTENDED}), so no reasoner can be required to agree with another on them.
		 */
		void compare(String where, Reasoner reference, Reasoner other, Graph graph, Set<Triple> tolerated) {
			Set<Triple> expected = fixedPoint(reference, graph);
			Set<Triple> actual = expected == null ? null : fixedPoint(other, graph);
			if (expected == null || actual == null) {
				skipped++;
				return;
			}
			expected.removeAll(tolerated);
			actual.removeAll(tolerated);
			compared++;
			String found = difference(expected, actual);
			if (found != null) {
				failures.add(where + ": " + found);
			}
		}

		void settle(int minimumPercent) {
			assertTrue(failures.isEmpty(), failures.size() + " differences from the standard fixed point; the first:\n" + String.join("\n", failures.subList(0, Math.min(3, failures.size()))));
			assertTrue(compared * 100 >= minimumPercent * (compared + skipped), "too few worlds compared: " + compared + " of " + (compared + skipped));
		}
	}

	// ---- the generator extended ----

	/**
	 * The worlds of {@link OwlFixedPointTest#owlWorld} with what the reality of the measures has: cardinalities, a class defined by a single member ({@code owl:oneOf}) as the range of a
	 * property, functional and inverse functional properties, {@code owl:sameAs} between names, {@code owl:hasValue}.
	 */
	static Graph extendedWorld(long seed) {
		Random random = new Random(seed);
		List<Triple> out = new ArrayList<>(OwlFixedPointTest.owlWorld(seed).find().toList());
		int n = 1 + random.nextInt(6);
		for (int i = 0; i < n; i++) {
			switch (random.nextInt(8)) {
				case 0, 1 -> {
					Node restriction = NodeFactory.createBlankNode();
					out.add(t(restriction, TYPE, uri(OWL + "Restriction")));
					out.add(t(restriction, uri(OWL + "onProperty"), pick(random, PROPERTIES)));
					out.add(t(restriction, uri(OWL + (random.nextBoolean() ? "minCardinality" : "maxCardinality")),
						NodeFactory.createLiteralByValue(random.nextInt(2) + (random.nextBoolean() ? 0 : 1), XSDDatatype.XSDnonNegativeInteger)));
					out.add(t(pick(random, CLASSES), SUB_CLASS, restriction));
				}
				case 2, 3 -> {
					Node list = NodeFactory.createBlankNode();
					Node target = pick(random, CLASSES);
					out.add(t(target, uri(OWL + "oneOf"), list));
					out.add(t(list, uri(RDF + "first"), pick(random, INDIVIDUALS)));
					out.add(t(list, uri(RDF + "rest"), uri(RDF + "nil")));
					out.add(t(pick(random, PROPERTIES), RANGE, target));
				}
				case 4 -> out.add(t(pick(random, PROPERTIES), TYPE, uri(OWL + (random.nextBoolean() ? "FunctionalProperty" : "InverseFunctionalProperty"))));
				case 5, 6 -> out.add(t(pick(random, INDIVIDUALS), SAME_AS, pick(random, INDIVIDUALS)));
				default -> out.add(t(pick(random, INDIVIDUALS), pick(random, PROPERTIES), pick(random, INDIVIDUALS)));
			}
		}
		return graphOf(out);
	}

	@ParameterizedTest(name = "full={0}")
	@ValueSource(booleans = { false, true })
	void randomWorldsHaveTheSameFixedPoint(boolean full) {
		Reasoner reference = standard(full);
		Reasoner twin = ForwardEquality.twin(reference);
		assertNotSame(reference, twin, "the standard reasoner has a twin");
		Tally tally = new Tally();
		for (long seed = 0; seed < SEEDS; seed++) {
			long basic = 8_000_000L + seed;
			long extended = 8_500_000L + seed;
			if (!(full && NOT_SETTLING_FULL_BASIC.contains(basic))) {
				tally.compare("basic seed " + basic, reference, twin, OwlFixedPointTest.owlWorld(basic));
			}
			if (!(full && NOT_SETTLING_FULL_EXTENDED.contains(extended))) {
				tally.compare("extended seed " + extended, reference, twin, extendedWorld(extended), full && UNSTABLE_FULL_EXTENDED.contains(extended) ? UNSTABLE_STATEMENTS : Set.of());
			}
		}
		tally.settle(75);
	}

	/**
	 * The world of seed 8500030 in Full, run 20 times one after the other with new blank node labels: the twin and the standard reasoner may differ only on the four statements of
	 * {@link #UNSTABLE_STATEMENTS}, and only in one direction (the twin lacks them or has them, never has others). Before, the plain comparison failed in about two runs out of three.
	 */
	@Test
	void unstableWorldDiffersOnlyOnTheStatementsJenaGivesByChance() {
		Reasoner reference = standard(true);
		Reasoner twin = ForwardEquality.twin(reference);
		for (int run = 0; run < 20; run++) {
			Graph graph = extendedWorld(8_500_030L);
			Set<Triple> expected = fixedPoint(reference, graph);
			Set<Triple> actual = fixedPoint(twin, graph);
			assertTrue(expected != null && actual != null, "the world settles");
			Set<Triple> onlyStandard = new HashSet<>(expected);
			onlyStandard.removeAll(actual);
			Set<Triple> onlyTwin = new HashSet<>(actual);
			onlyTwin.removeAll(expected);
			assertTrue(UNSTABLE_STATEMENTS.containsAll(onlyStandard), "run " + run + ": the twin lacks " + show(onlyStandard));
			assertTrue(UNSTABLE_STATEMENTS.containsAll(onlyTwin), "run " + run + ": the twin has more " + show(onlyTwin));
			// the four statements come together or not at all: the same rule gives them
			assertTrue(actual.containsAll(UNSTABLE_STATEMENTS) || actual.stream().noneMatch(UNSTABLE_STATEMENTS::contains), "run " + run + ": half of the four statements");
		}
	}

	// ---- fixed worlds where substitution matters ----

	private static Node blank(String label) {
		return NodeFactory.createBlankNode(label);
	}

	private static List<Triple> single(Node enumeration, Node member, String label) {
		Node list = blank(label);
		return List.of(t(enumeration, uri(OWL + "oneOf"), list), t(list, uri(RDF + "first"), member), t(list, uri(RDF + "rest"), uri(RDF + "nil")));
	}

	/** The worlds on which the substitution of a name by an equal one decides what is derived. */
	static Map<String, Graph> fixedWorlds() {
		Map<String, Graph> worlds = new LinkedHashMap<>();
		worlds.put("subject and object", graphOf(List.of(t(ex("a"), SAME_AS, ex("b")), t(ex("a"), ex("p"), ex("c")), t(ex("d"), ex("q"), ex("a")), t(ex("b"), TYPE, ex("K")))));
		worlds.put("chain and cycle", graphOf(List.of(t(ex("a"), SAME_AS, ex("b")), t(ex("b"), SAME_AS, ex("c")), t(ex("c"), SAME_AS, ex("a")), t(ex("a"), ex("p"), ex("x")),
			t(ex("z"), ex("p"), ex("c")), t(ex("K"), SUB_CLASS, ex("L")), t(ex("b"), TYPE, ex("K")))));
		worlds.put("functional with equal values", graphOf(List.of(t(ex("f"), TYPE, uri(OWL + "FunctionalProperty")), t(ex("a"), ex("f"), ex("b")), t(ex("a2"), SAME_AS, ex("a")),
			t(ex("a2"), ex("f"), ex("c")), t(ex("c"), ex("q"), ex("v")))));
		worlds.put("inverse functional", graphOf(List.of(t(ex("g"), TYPE, uri(OWL + "InverseFunctionalProperty")), t(ex("a"), ex("g"), ex("k")), t(ex("b"), ex("g"), ex("k")),
			t(ex("a"), ex("p"), ex("one")), t(ex("w"), ex("p"), ex("b")))));
		Node restriction = blank("hv");
		worlds.put("hasValue", graphOf(List.of(t(restriction, TYPE, uri(OWL + "Restriction")), t(restriction, uri(OWL + "onProperty"), ex("p")), t(restriction, uri(OWL + "hasValue"), ex("v")),
			t(ex("K"), uri(OWL + "equivalentClass"), restriction), t(ex("v"), SAME_AS, ex("v2")), t(ex("x"), ex("p"), ex("v2")))));
		worlds.put("different from against same as", graphOf(List.of(t(ex("a"), SAME_AS, ex("b")), t(ex("b"), uri(OWL + "differentFrom"), ex("c")), t(ex("a"), uri(OWL + "differentFrom"), ex("c")),
			t(ex("c"), SAME_AS, ex("a")))));
		worlds.put("disjoint classes across names", graphOf(List.of(t(ex("x"), TYPE, ex("C")), t(ex("C"), SUB_CLASS, ex("C2")), t(ex("x"), SAME_AS, ex("y")), t(ex("y"), TYPE, ex("D")),
			t(ex("C2"), uri(OWL + "disjointWith"), ex("D")))));
		worlds.put("class and property named equal to an individual", graphOf(List.of(t(ex("C"), SAME_AS, ex("i")), t(ex("p"), SAME_AS, ex("j")), t(ex("C"), SUB_CLASS, ex("D")),
			t(ex("x"), ex("p"), ex("y")), t(ex("x"), TYPE, ex("C")))));
		worlds.put("equivalent class by same as", graphOf(List.of(t(ex("K"), TYPE, uri(OWL + "Class")), t(ex("L"), TYPE, uri(OWL + "Class")), t(ex("K"), SAME_AS, ex("L")), t(ex("a"), TYPE, ex("K")))));
		Node min = blank("min");
		List<Triple> reality = new ArrayList<>(single(ex("OnlyCharlesV"), ex("CharlesV"), "e1"));
		reality.addAll(List.of(t(ex("patronisedBy"), RANGE, ex("OnlyCharlesV")), t(min, TYPE, uri(OWL + "Restriction")), t(min, uri(OWL + "onProperty"), ex("patronisedBy")),
			t(min, uri(OWL + "minCardinality"), NodeFactory.createLiteralByValue(1, XSDDatatype.XSDnonNegativeInteger)), t(ex("PatronisedWork"), SUB_CLASS, min),
			t(ex("w0"), TYPE, ex("PatronisedWork")), t(ex("w0"), ex("patronisedBy"), ex("CharlesV")), t(ex("w1"), TYPE, ex("PatronisedWork")), t(ex("w1"), SAME_AS, ex("w0")),
			t(ex("CharlesV"), SAME_AS, ex("Charles5"))));
		worlds.put("the reality in small", graphOf(reality));
		List<Triple> enumerated = new ArrayList<>(single(ex("OnlyM"), ex("m"), "e2"));
		enumerated.addAll(List.of(t(ex("i"), TYPE, ex("OnlyM")), t(ex("i"), ex("p"), ex("v")), t(ex("u"), ex("q"), ex("i")), t(ex("m"), ex("r"), ex("s"))));
		worlds.put("single enumeration with an instance other than the member", graphOf(enumerated));
		worlds.put("empty", GraphFactory.createDefaultGraph());
		return worlds;
	}

	@ParameterizedTest(name = "full={0}")
	@ValueSource(booleans = { false, true })
	void fixedWorldsHaveTheSameFixedPoint(boolean full) {
		Reasoner reference = standard(full);
		Reasoner twin = ForwardEquality.twin(reference);
		Tally tally = new Tally();
		fixedWorlds().forEach((name, graph) -> tally.compare(name, reference, twin, graph));
		tally.settle(100);
	}

	/** The fixed worlds are not silent: the twin derives the copies through the names. */
	@Test
	void theTwinSubstitutesTheNames() {
		for (boolean full : new boolean[] { false, true }) {
			Set<Triple> closed = BackendClosure.close(ForwardEquality.twin(standard(full)), fixedWorlds().get("subject and object")).find().toSet();
			assertTrue(closed.contains(t(ex("b"), ex("p"), ex("c"))), "subject, full=" + full);
			assertTrue(closed.contains(t(ex("d"), ex("q"), ex("b"))), "object, full=" + full);
			assertTrue(closed.contains(t(ex("a"), TYPE, ex("K"))), "type, full=" + full);
		}
	}

	// ---- the switch, the coupling with the evaluation, and the twins ----

	/** The fixed point of an evaluation (what {@code deducedByBackend} adds to the graph), comparable; null if the closure is not served or does not settle. */
	private static Set<Triple> evaluation(Reasoner backend, Graph graph) {
		EvaluationStats.begin();
		try {
			BackendClosure closures = new BackendClosure(backend, new ClosureMemo().begin(), EvaluationStats.current(), true);
			Graph deduced = closures.deducedByBackend(graph);
			return deduced == null ? null : comparable(UnionGraph.of(List.of(graph, deduced)), blanksOf(graph));
		} catch (IllegalStateException e) {
			return null;
		} finally {
			EvaluationStats.end();
		}
	}

	@ParameterizedTest(name = "full={0}")
	@ValueSource(booleans = { false, true })
	void theSwitchChangesTheReasonerOfTheEvaluationAndNotTheAnswers(boolean full) {
		Reasoner backend = standard(full);
		assertSame(backend, ForwardEquality.forFixedPoint(backend), "off by default");
		int compared = 0;
		for (Map.Entry<String, Graph> world : fixedWorlds().entrySet()) {
			System.clearProperty(ForwardEquality.PROPERTY);
			Set<Triple> off = evaluation(backend, world.getValue());
			System.setProperty(ForwardEquality.PROPERTY, "true");
			assertNotSame(backend, ForwardEquality.forFixedPoint(backend), "on: the twin");
			Set<Triple> on = evaluation(backend, world.getValue());
			if (off != null && on != null) {
				compared++;
				assertEquals(null, difference(off, on), world.getKey() + ", full=" + full);
			}
		}
		assertTrue(compared >= 8, "the evaluation serves most of the fixed worlds: " + compared);
	}

	@Test
	void otherReasonersAreTheirOwnTwin() {
		System.setProperty(ForwardEquality.PROPERTY, "true");
		for (String uri : List.of(RDFSRuleReasonerFactory.URI, OWLMicroReasonerFactory.URI)) {
			Reasoner backend = BaseReasoners.create(uri, null, false);
			assertSame(backend, ForwardEquality.forFixedPoint(backend), uri);
		}
		Reasoner own = new GenericRuleReasoner(Rule.parseRules("[r: (?a <urn:x:p> ?b) -> (?b <urn:x:p> ?a)]"));
		assertSame(own, ForwardEquality.forFixedPoint(own), "rules of the user");
	}

	private static List<Rule> rulesOf(Reasoner reasoner) {
		return reasoner instanceof FBRuleReasoner rules ? rules.getRules() : ((GenericRuleReasoner) reasoner).getRules();
	}

	private static List<String> names(Reasoner reasoner) {
		return rulesOf(reasoner).stream().map(Rule::getName).toList();
	}

	/** The rules that the preload of the reasoner really holds (the graphs it binds take them from there), and not those of the reasoner; binding is done too, to build it. */
	private static List<String> boundNames(Reasoner reasoner) {
		FBRuleInfGraph preload = (FBRuleInfGraph) ((OWLFBRuleReasoner) reasoner).getPreload();
		reasoner.bind(GraphFactory.createDefaultGraph());
		return preload.getRules().stream().map(Rule::getName).toList();
	}

	@ParameterizedTest(name = "full={0}")
	@ValueSource(booleans = { false, true })
	void theTwinHasTheFileOfJenaWithTheEqualityRulesChanged(boolean full) {
		Reasoner reference = standard(full);
		Reasoner twin = ForwardEquality.twin(reference);
		List<String> standardNames = names(reference);
		List<String> twinNames = names(twin);
		assertTrue(standardNames.contains("equality1") && !standardNames.contains("eqS"));
		assertTrue(!twinNames.contains("equality1") && twinNames.contains("eqS") && twinNames.contains("eqO"));
		List<String> rest = new ArrayList<>(twinNames);
		rest.removeIf(name -> "eqS".equals(name) || "eqO".equals(name));
		List<String> others = new ArrayList<>(standardNames);
		others.remove("equality1");
		assertEquals(others, rest, "nothing else changed");
		assertSame(twin, ForwardEquality.twin(reference), "one twin for a reasoner");
		assertSame(twin, ForwardEquality.twin(reference));
		assertTrue(twin instanceof OWLFBRuleReasoner == full && twin instanceof OWLMiniReasoner == !full, "the same kind as the standard reasoner (SchemaBinding and OwlControl ask for it)");
		assertEquals(SliceRules.why(reference), SliceRules.why(twin), "slicing serves the twin as the standard reasoner");
		assertEquals(SliceRules.inventsFromSchema(reference), SliceRules.inventsFromSchema(twin));
		assertEquals(BackendAxioms.axioms(reference), BackendAxioms.axioms(twin));
		assertEquals(BackendAxioms.closed(reference), BackendAxioms.closed(twin));
	}

	/** Jena keeps the preload of OWL Full in a static field: the twin and the standard reasoners, created in either order, each bind their own rules. */
	@Test
	void twinAndStandardReasonersOfFullDoNotPoisonEachOther() {
		List<Rule> twinRules = rulesOf(ForwardEquality.twin(ReasonerRegistry.getOWLReasoner()));
		for (boolean twinFirst : new boolean[] { true, false }) {
			Reasoner twin = ForwardEquality.build(true, twinRules);
			Reasoner plain = new OWLFBRuleReasoner(OWLFBRuleReasonerFactory.theInstance());
			List<String> twinBound;
			List<String> plainBound;
			if (twinFirst) {
				twinBound = boundNames(twin);
				plainBound = boundNames(plain);
			} else {
				plainBound = boundNames(plain);
				twinBound = boundNames(twin);
			}
			assertTrue(twinBound.contains("eqS") && twinBound.contains("eqO") && !twinBound.contains("equality1"), "twin, twin bound first=" + twinFirst);
			assertTrue(plainBound.contains("equality1") && !plainBound.contains("eqS"), "standard, twin bound first=" + twinFirst);
			assertTrue(boundNames(ReasonerRegistry.getOWLReasoner()).contains("equality1"), "a new standard one, twin bound first=" + twinFirst);
		}
	}

	/** The Full twin with the rules of the standard reasoner unchanged gives one run of Jena as the standard reasoner does: the coupling with the Jena of the project (5.1.0) of its preload. */
	@ParameterizedTest(name = "full={0}")
	@ValueSource(booleans = { false, true })
	void aTwinWithTheStandardRulesRunsAsTheStandardReasoner(boolean full) {
		Reasoner reference = standard(full);
		Reasoner same = ForwardEquality.build(full, rulesOf(reference));
		for (Map.Entry<String, Graph> world : fixedWorlds().entrySet()) {
			Graph graph = world.getValue();
			Set<Triple> expected = comparable(ModelFactory.createInfModel(reference, ModelFactory.createModelForGraph(graph)).getGraph(), blanksOf(graph));
			Set<Triple> actual = comparable(ModelFactory.createInfModel(same, ModelFactory.createModelForGraph(graph)).getGraph(), blanksOf(graph));
			assertEquals(null, difference(expected, actual), world.getKey() + ", full=" + full);
		}
	}

	// ---- the mutants ----

	/** The twin without one of its two forward rules. */
	private static Reasoner mutant(boolean full, String dropped) {
		List<Rule> rules = new ArrayList<>(rulesOf(ForwardEquality.twin(standard(full))));
		rules.removeIf(rule -> dropped.equals(rule.getName()));
		return ForwardEquality.build(full, rules);
	}

	/** The comparison finds the mutants: a mistake in the rules of the twin does not go by. */
	@ParameterizedTest(name = "full={0}")
	@ValueSource(booleans = { false, true })
	void theComparisonFindsATwinWithoutOneOfItsRules(boolean full) {
		Reasoner reference = standard(full);
		for (String dropped : List.of("eqO", "eqS")) {
			Reasoner mutant = mutant(full, dropped);
			Tally tally = new Tally();
			fixedWorlds().forEach((name, graph) -> tally.compare(name, reference, mutant, graph));
			// the random worlds only for Mini: the Full twin missing a rule may not settle on a random world (memory), and the fixed worlds are enough to find it
			for (long seed = 0; seed < (full ? 0 : 12); seed++) {
				tally.compare("seed " + seed, reference, mutant, OwlFixedPointTest.owlWorld(8_000_000L + seed));
			}
			assertTrue(!tally.failures.isEmpty(), "the twin without " + dropped + " differs from the standard fixed point somewhere, full=" + full);
		}
	}

	// ---- oneOf3 restricted to owl:sameAs (-Ddec.opt.oneOfSameAs) ----

	/** The twin with {@code oneOf3s}, whatever the property says afterwards. */
	private static Reasoner restrictedTwin(boolean full) {
		System.setProperty(ForwardEquality.ONE_OF_PROPERTY, "true");
		try {
			return ForwardEquality.twin(standard(full));
		} finally {
			System.clearProperty(ForwardEquality.ONE_OF_PROPERTY);
		}
	}

	@ParameterizedTest(name = "full={0}")
	@ValueSource(booleans = { false, true })
	void theRestrictedTwinChangesOnlyOneOf3(boolean full) {
		Reasoner reference = standard(full);
		Reasoner plain = ForwardEquality.twin(reference);
		assertSame(plain, ForwardEquality.twin(reference), "the property off: the twin of the first intervention, unchanged");
		System.setProperty(ForwardEquality.ONE_OF_PROPERTY, "true");
		Reasoner restricted;
		try {
			restricted = ForwardEquality.twin(reference);
			assertSame(restricted, ForwardEquality.twin(reference), "one restricted twin for a reasoner");
		} finally {
			System.clearProperty(ForwardEquality.ONE_OF_PROPERTY);
		}
		assertNotSame(plain, restricted);
		assertSame(plain, ForwardEquality.twin(reference), "off again: the first twin");
		List<String> plainNames = names(plain);
		List<String> restrictedNames = names(restricted);
		assertTrue(plainNames.contains("oneOf3") && !plainNames.contains("oneOf3s"));
		assertTrue(!restrictedNames.contains("oneOf3") && restrictedNames.contains("oneOf3s") && restrictedNames.contains("eqS") && restrictedNames.contains("eqO"));
		List<String> renamed = new ArrayList<>(plainNames);
		renamed.set(renamed.indexOf("oneOf3"), "oneOf3s");
		assertEquals(renamed, restrictedNames, "the same rules in the same order, oneOf3 changed in place");
		assertTrue(restricted instanceof OWLFBRuleReasoner == full && restricted instanceof OWLMiniReasoner == !full);
		assertEquals(SliceRules.why(reference), SliceRules.why(restricted), "slicing serves the restricted twin as the standard reasoner");
		assertEquals(SliceRules.inventsFromSchema(reference), SliceRules.inventsFromSchema(restricted));
		assertEquals(BackendAxioms.axioms(reference), BackendAxioms.axioms(restricted));
		assertEquals(BackendAxioms.closed(reference), BackendAxioms.closed(restricted));
	}

	@ParameterizedTest(name = "full={0}")
	@ValueSource(booleans = { false, true })
	void theRestrictionNeedsTheTwin(boolean full) {
		Reasoner backend = standard(full);
		System.setProperty(ForwardEquality.ONE_OF_PROPERTY, "true");
		assertSame(backend, ForwardEquality.forFixedPoint(backend), "the twin off: the restriction alone changes nothing");
		System.setProperty(ForwardEquality.PROPERTY, "true");
		Reasoner twin = ForwardEquality.forFixedPoint(backend);
		assertNotSame(backend, twin);
		assertTrue(names(twin).contains("oneOf3s"));
	}

	@ParameterizedTest(name = "full={0}")
	@ValueSource(booleans = { false, true })
	void restrictedTwinHasTheSameFixedPointOnFixedWorlds(boolean full) {
		Reasoner reference = standard(full);
		Reasoner restricted = restrictedTwin(full);
		Tally tally = new Tally();
		fixedWorlds().forEach((name, graph) -> tally.compare(name, reference, restricted, graph));
		tally.settle(100);
	}

	@ParameterizedTest(name = "full={0}")
	@ValueSource(booleans = { false, true })
	void restrictedTwinHasTheSameFixedPointOnRandomWorlds(boolean full) {
		Reasoner reference = standard(full);
		Reasoner restricted = restrictedTwin(full);
		Tally tally = new Tally();
		for (long seed = 0; seed < SEEDS; seed++) {
			long basic = 8_000_000L + seed;
			long extended = 8_500_000L + seed;
			if (!(full && NOT_SETTLING_FULL_BASIC.contains(basic))) {
				tally.compare("basic seed " + basic, reference, restricted, OwlFixedPointTest.owlWorld(basic));
			}
			if (!(full && (NOT_SETTLING_FULL_EXTENDED.contains(extended) || UNSTABLE_FULL_EXTENDED.contains(extended)))) {
				tally.compare("extended seed " + extended, reference, restricted, extendedWorld(extended));
			}
		}
		tally.settle(75);
	}

	/** The witnesses the backend invents for "at least one" of the reality in small: blank nodes typed with the single enumeration. */
	private static List<Node> witnesses(Reasoner backend) {
		Graph closed = BackendClosure.close(backend, fixedWorlds().get("the reality in small"));
		List<Node> out = new ArrayList<>();
		closed.find(Node.ANY, TYPE, ex("OnlyCharlesV")).forEachRemaining(x -> {
			if (x.getSubject().isBlank()) {
				out.add(x.getSubject());
			}
		});
		return out.stream().filter(x -> closed.contains(x, SAME_AS, ex("CharlesV"))).toList();
	}

	/** The part with blank nodes: the restricted twin, as the standard reasoner, has witnesses typed with the enumeration and equal to the member, and says nothing nominal more. */
	@ParameterizedTest(name = "full={0}")
	@ValueSource(booleans = { false, true })
	void restrictedTwinHasTheWitnessesEqualToTheMember(boolean full) {
		if (full) {
			// OWL Mini has no rule that invents witnesses for "at least one"
			for (Reasoner backend : List.of(standard(true), restrictedTwin(true))) {
				assertTrue(!witnesses(backend).isEmpty(), "witnesses typed with the enumeration and equal to the member");
			}
		}
		Graph world = fixedWorlds().get("the reality in small");
		Set<Triple> standardClosed = comparable(BackendClosure.close(standard(full), world), blanksOf(world));
		Set<Triple> restrictedClosed = comparable(BackendClosure.close(restrictedTwin(full), world), blanksOf(world));
		assertEquals(null, difference(standardClosed, restrictedClosed), "no nominal statement differs, full=" + full);
	}

	/** The comparison finds the restricted twin without {@code oneOf3s} (the enumeration says nothing: the member is lost). */
	@ParameterizedTest(name = "full={0}")
	@ValueSource(booleans = { false, true })
	void theComparisonFindsARestrictedTwinWithoutItsRule(boolean full) {
		Reasoner reference = standard(full);
		List<Rule> rules = new ArrayList<>(rulesOf(restrictedTwin(full)));
		rules.removeIf(rule -> "oneOf3s".equals(rule.getName()));
		Reasoner mutant = ForwardEquality.build(full, rules);
		Tally tally = new Tally();
		fixedWorlds().forEach((name, graph) -> tally.compare(name, reference, mutant, graph));
		assertTrue(!tally.failures.isEmpty(), "without oneOf3s the fixed point differs somewhere, full=" + full);
	}
}
