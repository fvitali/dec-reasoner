/*
 * SPDX-License-Identifier: MIT
 * OwlFixedPointTest.java - the closure of OWL Micro, Mini and Full is Jena repeated on its own result, with the pretyping of the top class on and off.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMicroReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * What the OWL reasoners of Jena give for a graph is not its closure: one run does not close the vocabulary and does not type the classes and the properties of the data
 * {@code owl:Thing} (nor, for Mini and Full, {@code owl:sameAs} themselves). The closure of a world is Jena run again on its own result, whole, until it adds nothing
 * ({@link BackendClosure}). The reference here is that repetition, computed with Jena alone; what the closure is compared with is the statements that say something of
 * the names the graph has: the ground statements and the ones about the blank nodes the graph declares (the blank nodes the backend invents are not comparable).
 *
 * <p>Each world is compared three ways: the static closure, the closure of an evaluation (what {@code BackendClosure#deducedByBackend} adds to the graph, with the schema
 * bound), each with the pretyping of the top class on and off ({@link BackendAxioms#PROPERTY}). The cases are random with fixed seeds (a failure says the seed and the
 * statements that differ) and fixed, for the constructs that the answer to the data depends on: sub-properties, inverses, equivalences, {@code owl:sameAs}, restrictions,
 * classes that the data define only by inference. A world on which Jena does not settle, or fails (an illegal list), is not compared; most of them must be.
 */
class OwlFixedPointTest {
	private static final String EX = "urn:example:owl-fixed-point:";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";
	private static final String OWL = "http://www.w3.org/2002/07/owl#";

	private static final Node TYPE = uri(RDF + "type");
	private static final Node SUB_CLASS = uri(RDFS + "subClassOf");
	private static final Node SUB_PROPERTY = uri(RDFS + "subPropertyOf");
	private static final Node DOMAIN = uri(RDFS + "domain");
	private static final Node RANGE = uri(RDFS + "range");
	private static final List<Node> CLASSES = List.of(uri(EX + "C0"), uri(EX + "C1"), uri(EX + "C2"), uri(EX + "C3"));
	private static final List<Node> PROPERTIES = List.of(uri(EX + "p0"), uri(EX + "p1"), uri(EX + "p2"), uri(EX + "p3"));
	private static final List<Node> INDIVIDUALS = List.of(uri(EX + "i0"), uri(EX + "i1"), uri(EX + "i2"), uri(EX + "i3"));
	/** A repetition of Jena whose result has more statements than this is not followed: the blank nodes that OWL Full invents at every run make the runs grow without end. */
	private static final int MAX_STATEMENTS = 2500;
	/**
	 * The seed of a world on which one run of OWL Full does not return (an existential restriction on a class that is its own sub-class through the data: Jena invents a blank
	 * node at every step, for ever). It is not caused by the closure: the closure of the code before E08-T005a does not return on it either (checked for 90 s), and no cap of runs
	 * can stop a single run. It is left out for Full, where Mini and Micro settle on it.
	 */
	private static final long NOT_SETTLING_IN_FULL = 12;
	private static final List<String> PROPERTY_KINDS = List.of("TransitiveProperty", "SymmetricProperty", "FunctionalProperty", "InverseFunctionalProperty", "ObjectProperty",
		"DatatypeProperty");

	/** The profiles of OWL, by the URI the registry knows them by. */
	static Stream<String> profiles() {
		return Stream.of(OWLMicroReasonerFactory.URI, OWLMiniReasonerFactory.URI, OWLFBRuleReasonerFactory.URI);
	}

	/** The switches of the optimizations of the cost; the one for the control is tested with {@code OptimizationSwitchesTest}, since it changes only what a control reads. */
	private static final List<String> SWITCHES = List.of(BackendAxioms.PRETYPE_PROPERTY, BackendClosure.SHARED_LAYER_PROPERTY, SchemaBinding.PRETYPING_AS_DATA_PROPERTY,
		OwlControl.THIN_UNION_PROPERTY);

	@AfterEach
	void restoreProperties() {
		SWITCHES.forEach(System::clearProperty);
		System.clearProperty(BackendAxioms.INEXACT_PROPERTY);
	}

	/** Sets every switch: the ones named are off, the others on. */
	private static void switchOff(String... off) {
		SWITCHES.forEach(System::clearProperty);
		for (String name : off) {
			System.setProperty(name, "false");
		}
	}

	private static Node uri(String iri) {
		return NodeFactory.createURI(iri);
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

	// ---- the reference and what is compared ----

	/** One run of Jena's reasoner on a graph. */
	private static Graph jenaRun(Reasoner backend, Graph graph) {
		Graph out = GraphFactory.createDefaultGraph();
		ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(graph)).getGraph().find().forEachRemaining(out::add);
		return out;
	}

	/** The comparable part of a closure: the statements whose blank nodes, if any, are the ones the graph declares. */
	private static Set<Triple> comparable(Graph closed, Set<Node> declared) {
		Set<Triple> out = new HashSet<>();
		closed.find().forEachRemaining(x -> {
			if ((!x.getSubject().isBlank() || declared.contains(x.getSubject())) && (!x.getObject().isBlank() || declared.contains(x.getObject()))) {
				out.add(x);
			}
		});
		return out;
	}

	private static Set<Node> blanksOf(Graph graph) {
		Set<Node> blanks = new HashSet<>();
		graph.find().forEachRemaining(x -> {
			for (Node node : new Node[] { x.getSubject(), x.getObject() }) {
				if (node.isBlank()) {
					blanks.add(node);
				}
			}
		});
		return blanks;
	}

	/**
	 * Jena run again on its own result until what is comparable does not grow; null if it fails or does not settle in twelve runs (the world is not compared).
	 */
	private static Set<Triple> repeated(Reasoner backend, Graph graph) {
		Set<Node> declared = blanksOf(graph);
		try {
			Graph current = graph;
			Set<Triple> before = comparable(current, declared);
			for (int run = 0; run < 12; run++) {
				Graph next = jenaRun(backend, current);
				if (next.size() > MAX_STATEMENTS) {
					return null;
				}
				Set<Triple> now = comparable(next, declared);
				if (now.equals(before)) {
					return now;
				}
				before = now;
				current = next;
			}
			return null;
		} catch (RuntimeException e) {
			return null;
		}
	}

	private static String show(Set<Triple> triples) {
		Set<String> out = new TreeSet<>();
		triples.forEach(x -> out.add(x.toString().replace(EX, ":")));
		return out.size() > 12 ? out.stream().limit(12).toList() + " and " + (out.size() - 12) + " more" : out.toString();
	}

	/** The differences of two sets, as a message, or null if they are equal. */
	private static String difference(Set<Triple> expected, Set<Triple> actual) {
		if (expected.equals(actual)) {
			return null;
		}
		Set<Triple> missing = new HashSet<>(expected);
		missing.removeAll(actual);
		Set<Triple> extra = new HashSet<>(actual);
		extra.removeAll(expected);
		return "missing " + show(missing) + ", extra " + show(extra);
	}

	/** The closure by the static function, as comparable statements, or null if the backend does not settle. */
	private static Set<Triple> staticClosure(Reasoner backend, Graph graph) {
		try {
			return comparable(BackendClosure.close(backend, graph), blanksOf(graph));
		} catch (IllegalStateException e) {
			return null;
		}
	}

	/** The closure of an evaluation: the graph and what {@code deducedByBackend} adds (the schema is bound where it can be), or null if the backend does not settle or the closure is not served. */
	private static Set<Triple> evaluationClosure(Reasoner backend, Graph graph) {
		EvaluationStats.begin();
		try {
			BackendClosure closures = new BackendClosure(backend, new ClosureMemo().begin(), EvaluationStats.current(), true);
			Graph deduced = closures.deducedByBackend(graph);
			if (deduced == null) {
				return null;
			}
			return comparable(UnionGraph.of(List.of(graph, deduced)), blanksOf(graph));
		} catch (IllegalStateException e) {
			return null;
		} finally {
			EvaluationStats.end();
		}
	}

	/** Counters of a run of comparisons, and the first differences. */
	private static final class Tally {
		final List<String> failures = new ArrayList<>();
		int compared;
		int skipped;

		void check(String where, Set<Triple> expected, Set<Triple> actual) {
			if (expected == null || actual == null) {
				skipped++;
				return;
			}
			compared++;
			String found = difference(expected, actual);
			if (found != null) {
				failures.add(where + ": " + found);
			}
		}

		void settle(int minimumPercent) {
			assertTrue(failures.isEmpty(), failures.size() + " differences from Jena repeated; the first:\n" + String.join("\n", failures.subList(0, Math.min(3, failures.size()))));
			assertTrue(compared * 100 >= minimumPercent * (compared + skipped), "too few worlds compared: " + compared + " of " + (compared + skipped));
		}
	}

	/** The settings of the switches a world is compared with: all on, then (when {@code every}) each off alone and all off; else only the pretyping off. */
	private static List<String[]> settings(boolean every) {
		List<String[]> all = new ArrayList<>(List.of(new String[0], new String[] { BackendAxioms.PRETYPE_PROPERTY }));
		if (every) {
			all.add(new String[] { BackendClosure.SHARED_LAYER_PROPERTY });
			all.add(new String[] { SchemaBinding.PRETYPING_AS_DATA_PROPERTY });
			all.add(new String[] { OwlControl.THIN_UNION_PROPERTY });
			all.add(SWITCHES.toArray(new String[0]));
		}
		return all;
	}

	/** Compares a world, with the optimizations on and off, in the two ways. */
	private static void compare(Tally tally, String where, Reasoner backend, Graph graph, Set<Triple> reference, boolean every) {
		if (reference == null) {
			tally.skipped++;
			return;
		}
		for (String[] off : settings(every)) {
			switchOff(off);
			String how = off.length == 0 ? "all on" : "off: " + String.join(",", off);
			tally.check(where + " static, " + how, reference, staticClosure(backend, graph));
			tally.check(where + " evaluation, " + how, reference, evaluationClosure(backend, graph));
		}
	}

	// ---- the generators ----

	/** A world with the constructs of OWL that the closure depends on, and statements of the data about individuals, classes and properties. */
	static Graph owlWorld(long seed) {
		Random random = new Random(seed);
		List<Triple> out = new ArrayList<>();
		int n = 1 + random.nextInt(9);
		for (int i = 0; i < n; i++) {
			switch (random.nextInt(22)) {
				case 0 -> out.add(t(pick(random, CLASSES), SUB_CLASS, pick(random, CLASSES)));
				case 1 -> out.add(t(pick(random, PROPERTIES), SUB_PROPERTY, pick(random, PROPERTIES)));
				case 2 -> out.add(t(pick(random, PROPERTIES), DOMAIN, pick(random, CLASSES)));
				case 3 -> out.add(t(pick(random, PROPERTIES), RANGE, pick(random, CLASSES)));
				case 4 -> out.add(t(pick(random, PROPERTIES), uri(OWL + "inverseOf"), pick(random, PROPERTIES)));
				case 5 -> out.add(t(pick(random, CLASSES), uri(OWL + "equivalentClass"), pick(random, CLASSES)));
				case 6 -> out.add(t(pick(random, PROPERTIES), uri(OWL + "equivalentProperty"), pick(random, PROPERTIES)));
				case 7 -> out.add(t(pick(random, INDIVIDUALS), uri(OWL + "sameAs"), pick(random, INDIVIDUALS)));
				case 8 -> out.add(t(pick(random, PROPERTIES), TYPE, uri(OWL + pick(random, PROPERTY_KINDS))));
				case 9 -> out.add(t(pick(random, CLASSES), TYPE, uri(OWL + "Class")));
				case 10 -> out.add(t(pick(random, CLASSES), uri(OWL + "disjointWith"), pick(random, CLASSES)));
				case 11 -> {
					Node restriction = NodeFactory.createBlankNode();
					out.add(t(restriction, TYPE, uri(OWL + "Restriction")));
					out.add(t(restriction, uri(OWL + "onProperty"), pick(random, PROPERTIES)));
					out.add(t(restriction, uri(OWL + (random.nextBoolean() ? "someValuesFrom" : "allValuesFrom")), pick(random, CLASSES)));
					out.add(t(pick(random, CLASSES), SUB_CLASS, restriction));
				}
				case 12 -> {
					Node restriction = NodeFactory.createBlankNode();
					out.add(t(restriction, TYPE, uri(OWL + "Restriction")));
					out.add(t(restriction, uri(OWL + "onProperty"), pick(random, PROPERTIES)));
					out.add(t(restriction, uri(OWL + "hasValue"), pick(random, INDIVIDUALS)));
					out.add(t(pick(random, CLASSES), uri(OWL + "equivalentClass"), restriction));
				}
				case 13 -> {
					Node first = NodeFactory.createBlankNode();
					Node second = NodeFactory.createBlankNode();
					out.add(t(pick(random, CLASSES), uri(OWL + "intersectionOf"), first));
					out.add(t(first, uri(RDF + "first"), pick(random, CLASSES)));
					out.add(t(first, uri(RDF + "rest"), second));
					out.add(t(second, uri(RDF + "first"), pick(random, CLASSES)));
					out.add(t(second, uri(RDF + "rest"), uri(RDF + "nil")));
				}
				case 14, 21 -> out.add(t(pick(random, INDIVIDUALS), TYPE, pick(random, CLASSES)));
				case 15, 16, 17 -> out.add(t(pick(random, INDIVIDUALS), pick(random, PROPERTIES), pick(random, INDIVIDUALS)));
				case 18 -> out.add(t(pick(random, INDIVIDUALS), pick(random, PROPERTIES), NodeFactory.createLiteralByValue(random.nextInt(3), XSDDatatype.XSDinteger)));
				case 19 -> out.add(t(pick(random, INDIVIDUALS), uri(OWL + "differentFrom"), pick(random, INDIVIDUALS)));
				default -> out.add(t(pick(random, INDIVIDUALS), uri(RDFS + "label"), NodeFactory.createLiteralString("label")));
			}
		}
		return graphOf(out);
	}

	/** A world of the kind {@code RdfsClosureTest} makes: schema of RDFS and data with the vocabulary among the predicates and nodes whose text begins with "rdf". */
	private static Graph rdfsWorld(long seed) {
		Random random = new Random(seed);
		List<Triple> out = new ArrayList<>();
		int schema = random.nextInt(7);
		for (int i = 0; i < schema; i++) {
			switch (random.nextInt(8)) {
				case 0 -> out.add(t(pick(random, CLASSES), SUB_CLASS, pick(random, CLASSES)));
				case 1 -> out.add(t(pick(random, PROPERTIES), SUB_PROPERTY, pick(random, PROPERTIES)));
				case 2 -> out.add(t(pick(random, PROPERTIES), DOMAIN, pick(random, CLASSES)));
				case 3 -> out.add(t(pick(random, PROPERTIES), RANGE, pick(random, CLASSES)));
				case 4 -> out.add(t(pick(random, PROPERTIES), RANGE, uri(random.nextBoolean() ? RDFS + "Literal" : "http://www.w3.org/2001/XMLSchema#integer")));
				case 5 -> out.add(t(pick(random, CLASSES), TYPE, uri(RDFS + "Class")));
				case 6 -> out.add(t(pick(random, PROPERTIES), TYPE, uri(random.nextBoolean() ? RDF + "Property" : RDFS + "ContainerMembershipProperty")));
				default -> out.add(t(pick(random, PROPERTIES), SUB_PROPERTY, uri(RDFS + "member")));
			}
		}
		Node blank = NodeFactory.createBlankNode("b");
		int data = random.nextInt(9);
		for (int i = 0; i < data; i++) {
			Node subject = switch (random.nextInt(5)) {
				case 0 -> pick(random, CLASSES);
				case 1 -> pick(random, PROPERTIES);
				case 2 -> blank;
				case 3 -> pick(random, INDIVIDUALS);
				default -> uri("rdfNodo");
			};
			Node predicate = random.nextInt(3) == 0 ? pick(random, List.of(TYPE, uri(RDFS + "label"), uri(OWL + "sameAs"), uri(RDF + "_1"), uri(RDFS + "member"), uri(EX + "q")))
				: pick(random, PROPERTIES);
			Node object = predicate.equals(TYPE) ? (random.nextBoolean() ? pick(random, CLASSES) : uri(RDFS + "Resource"))
				: switch (random.nextInt(6)) {
					case 0 -> NodeFactory.createLiteralString("text");
					case 1 -> pick(random, CLASSES);
					case 2 -> pick(random, PROPERTIES);
					case 3 -> blank;
					case 4 -> subject;
					default -> pick(random, INDIVIDUALS);
				};
			out.add(t(subject, predicate, object));
		}
		return graphOf(out);
	}

	// ---- random worlds ----

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void randomWorldsOfOwlAreJenaRepeated(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		Tally tally = new Tally();
		for (long seed = 0; seed < 24; seed++) {
			if (seed == NOT_SETTLING_IN_FULL && profile.equals(OWLFBRuleReasonerFactory.URI)) {
				continue;
			}
			Graph graph = owlWorld(8_000_000L + seed);
			compare(tally, "seed " + (8_000_000L + seed) + " " + show(graph.find().toSet()), backend, graph, repeated(backend, graph), false);
		}
		tally.settle(80);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void randomWorldsOfRdfsAreJenaRepeated(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		Tally tally = new Tally();
		for (long seed = 0; seed < 16; seed++) {
			Graph graph = rdfsWorld(9_000_000L + seed);
			compare(tally, "seed " + (9_000_000L + seed) + " " + show(graph.find().toSet()), backend, graph, repeated(backend, graph), false);
		}
		tally.settle(80);
	}

	// ---- fixed cases ----

	private static Node ex(String name) {
		return uri(EX + name);
	}

	/** Worlds that each stress a construct, with the statements that the closure must hold (so that the comparison is not between two empty answers). */
	static Map<String, Graph> fixedWorlds() {
		Map<String, Graph> worlds = new java.util.LinkedHashMap<>();
		worlds.put("sub-classes", graphOf(List.of(t(ex("Dog"), SUB_CLASS, ex("Animal")), t(ex("x"), TYPE, ex("Dog")))));
		worlds.put("sub-properties", graphOf(List.of(t(ex("p"), SUB_PROPERTY, ex("q")), t(ex("q"), SUB_PROPERTY, ex("r")), t(ex("a"), ex("p"), ex("b")))));
		worlds.put("inverse properties", graphOf(List.of(t(ex("hasParent"), uri(OWL + "inverseOf"), ex("hasChild")), t(ex("hasParent"), DOMAIN, ex("Person")),
			t(ex("a"), ex("hasParent"), ex("b")))));
		worlds.put("equivalences", graphOf(List.of(t(ex("Hound"), uri(OWL + "equivalentClass"), ex("Dog")), t(ex("owns"), uri(OWL + "equivalentProperty"), ex("has")),
			t(ex("rex"), TYPE, ex("Hound")), t(ex("ann"), ex("owns"), ex("rex")))));
		worlds.put("same individuals", graphOf(List.of(t(ex("a"), uri(OWL + "sameAs"), ex("b")), t(ex("a"), ex("p"), ex("c")), t(ex("b"), TYPE, ex("C")))));
		Node restriction = NodeFactory.createBlankNode("r");
		worlds.put("restrictions", graphOf(List.of(t(restriction, TYPE, uri(OWL + "Restriction")), t(restriction, uri(OWL + "onProperty"), ex("hasPet")),
			t(restriction, uri(OWL + "someValuesFrom"), ex("Dog")), t(ex("DogOwner"), uri(OWL + "equivalentClass"), restriction), t(ex("ann"), ex("hasPet"), ex("rex")),
			t(ex("rex"), TYPE, ex("Dog")))));
		Node list = NodeFactory.createBlankNode("l1");
		Node rest = NodeFactory.createBlankNode("l2");
		worlds.put("class defined by inference only", graphOf(List.of(t(ex("PetDog"), uri(OWL + "intersectionOf"), list), t(list, uri(RDF + "first"), ex("Pet")),
			t(list, uri(RDF + "rest"), rest), t(rest, uri(RDF + "first"), ex("Dog")), t(rest, uri(RDF + "rest"), uri(RDF + "nil")), t(ex("rex"), TYPE, ex("Pet")),
			t(ex("rex"), TYPE, ex("Dog")))));
		worlds.put("transitive and symmetric", graphOf(List.of(t(ex("near"), TYPE, uri(OWL + "TransitiveProperty")), t(ex("near"), TYPE, uri(OWL + "SymmetricProperty")),
			t(ex("a"), ex("near"), ex("b")), t(ex("b"), ex("near"), ex("c")))));
		worlds.put("domain and range with a sub-property", graphOf(List.of(t(ex("p"), SUB_PROPERTY, ex("q")), t(ex("q"), DOMAIN, ex("D")), t(ex("q"), RANGE, ex("R")),
			t(ex("a"), ex("p"), ex("b")))));
		worlds.put("only data", graphOf(List.of(t(ex("a"), ex("p"), ex("b")))));
		worlds.put("empty", GraphFactory.createDefaultGraph());
		return worlds;
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void fixedWorldsAreJenaRepeated(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		Tally tally = new Tally();
		fixedWorlds().forEach((name, graph) -> {
			Set<Triple> reference = repeated(backend, graph);
			assertTrue(reference != null, "Jena settles on the world " + name);
			compare(tally, name, backend, graph, reference, true);
		});
		tally.settle(100);
	}

	/** The statements that a run of Jena on the data does not give: a class and a property of the data are things, and for Mini and Full the same as themselves. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void aClassAndAPropertyOfTheDataAreTypedThingByTheClosure(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		Graph graph = fixedWorlds().get("sub-classes");
		for (String[] off : settings(true)) {
			switchOff(off);
			Set<Triple> closed = BackendClosure.close(backend, graph).find().toSet();
			assertTrue(closed.contains(t(ex("Dog"), TYPE, uri(OWL + "Thing"))), "Dog is a Thing, off " + List.of(off));
			assertTrue(closed.contains(t(ex("Animal"), TYPE, uri(OWL + "Thing"))), "Animal is a Thing, off " + List.of(off));
			assertEquals(!profile.equals(OWLMicroReasonerFactory.URI), closed.contains(t(ex("Dog"), uri(OWL + "sameAs"), ex("Dog"))), "Dog is the same as Dog for Mini and Full only");
		}
	}

	/** The switch that exists for the bench gives back the closure before the exactness, which lacks what Jena repeated has: it is wrong, and no other test may set it. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void theInexactSwitchLacksTheThingTypes(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		Graph graph = fixedWorlds().get("sub-classes");
		System.setProperty(BackendAxioms.INEXACT_PROPERTY, "true");
		Set<Triple> closed = BackendClosure.close(backend, graph).find().toSet();
		assertTrue(!closed.contains(t(ex("Dog"), TYPE, uri(OWL + "Thing"))), "the inexact closure lacks Dog a owl:Thing");
		assertTrue(closed.contains(t(ex("Dog"), SUB_CLASS, ex("Animal"))), "but it has what one run gives");
	}

	/** The pretyping is a small part of the closed axioms, and nothing for the RDFS reasoner (whose closure is not changed). */
	@Test
	void thePretypingIsSmallForOwlAndEmptyForRdfs() {
		Reasoner mini = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		Reasoner rdfs = BaseReasoners.create(org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory.URI, null, false);
		int closed = BackendAxioms.closed(mini).size();
		int typing = BackendAxioms.typing(mini).size();
		assertTrue(typing > 0 && typing * 10 < closed, "the pretyping " + typing + " is a tenth of the closed axioms " + closed + " at most");
		assertEquals(0, BackendAxioms.typing(rdfs).size(), "RDFS has nothing to pretype");
		System.setProperty(BackendAxioms.PRETYPE_PROPERTY, "false");
		assertEquals(closed, BackendAxioms.typing(mini).size(), "off: all the closed axioms");
	}
}
