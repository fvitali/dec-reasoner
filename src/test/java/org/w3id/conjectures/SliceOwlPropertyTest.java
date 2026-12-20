/*
 * SPDX-License-Identifier: MIT
 * SliceOwlPropertyTest.java - the cores that the backends close type the properties of the restrictions as owl:Property, and the cut serves it (P0).
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.FBRuleReasoner;
import org.apache.jena.reasoner.rulesys.Rule;
import org.apache.jena.reasoner.rulesys.ClauseEntry;
import org.apache.jena.reasoner.rulesys.Functor;
import org.apache.jena.reasoner.TriplePattern;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The closure that Jena's OWL backends make of a world with a restriction types the property of the restriction as {@code owl:Property} (the axiom
 * {@code owl:onProperty rdfs:range owl:Property}), so the cores of the worlds, which are closed, have the typing; {@code owl:Property} was not among the types that the schema may have, and every
 * union of a profile of OWL with such a core was refused (§2). The differential asks, for fixed and random worlds with restrictions, closed as the cores are: with the type served and
 * without it ({@link SliceSchema#owlPropertyServed}), the verdict that the cut validation gives and the nodes it blames are Jena's on the whole union (that is checked by {@link SlicingKit#one}); the
 * union is refused without the type and cut with it; and the verdict is the same in both. And that no rule of the backends reads {@code owl:Property} (which is why serving it is the same as serving
 * {@code rdf:Property}: the argument is in {@code docs/paper/diagnosi-costo-slice.md}).
 */
class SliceOwlPropertyTest {
	private static final String OWL = "http://www.w3.org/2002/07/owl#";
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private static final Node TYPE = NodeFactory.createURI(RDF + "type");
	private static final Node OWL_PROPERTY = NodeFactory.createURI(OWL + "Property");

	/** The fixed worlds: two parts in Turtle, with a restriction in the first. */
	private static final List<String[]> FIXED = List.of(
		// a maximum cardinality that two values of a property break (they are said to be different): invalid
		new String[] { "ex:R a owl:Restriction ; owl:onProperty ex:p ; owl:maxCardinality \"1\"^^xsd:nonNegativeInteger . ex:C rdfs:subClassOf ex:R . ex:x a ex:C . ex:x ex:p ex:y1 , ex:y2 . ex:y1 owl:differentFrom ex:y2 .",
			"ex:z a ex:C . ex:z ex:p ex:w1 ." },
		// the same, valid
		new String[] { "ex:R a owl:Restriction ; owl:onProperty ex:p ; owl:maxCardinality \"1\"^^xsd:nonNegativeInteger . ex:C rdfs:subClassOf ex:R . ex:x a ex:C . ex:x ex:p ex:y1 .",
			"ex:z a ex:C . ex:z ex:p ex:w1 . ex:u ex:q ex:v ." },
		// an all values from a class that is disjoint with the class of a value that the other part gives: invalid
		new String[] { "ex:R a owl:Restriction ; owl:onProperty ex:p ; owl:allValuesFrom ex:D . ex:C rdfs:subClassOf ex:R . ex:D owl:disjointWith ex:E . ex:x a ex:C . ex:x ex:p ex:y .", "ex:y a ex:E ." },
		// two restrictions on two properties, a functional property among them
		new String[] { "ex:R a owl:Restriction ; owl:onProperty ex:p ; owl:allValuesFrom ex:D . ex:S a owl:Restriction ; owl:onProperty ex:q ; owl:maxCardinality \"1\"^^xsd:nonNegativeInteger . ex:C rdfs:subClassOf ex:R , ex:S . ex:q a owl:FunctionalProperty . ex:x a ex:C . ex:x ex:p ex:y . ex:x ex:q ex:a , ex:b . ex:a owl:differentFrom ex:b .",
			"ex:y a ex:D . ex:t a ex:C ." });

	@AfterEach
	void restore() {
		SliceSchema.owlPropertyServed = true;
		SlicingKit.reset();
		SlicedValidation.declined = null;
	}

	static Stream<Integer> profiles() {
		return Stream.of(0, 1, 2);
	}

	/** What the kit says of a union with the type served or not, parts closed. */
	private static String run(int profile, Graph a, Graph b, boolean served) {
		SliceSchema.owlPropertyServed = served;
		SlicingKit.init();
		return SlicingKit.one(SlicingKit.PROFILES[profile], a, b, true);
	}

	/** The verdict of the whole union that a result says: {@code valid} or {@code INVALID}. */
	private static String verdict(String result) {
		if (result.startsWith("declined")) {
			return result.substring(result.indexOf("whole=") + 6);
		}
		return result.split(" ")[1];
	}

	private static Triple t(Node s, Node p, Node o) {
		return Triple.create(s, p, o);
	}

	private static Node ex(String name) {
		return NodeFactory.createURI("urn:ex:" + name);
	}

	private static Node uri(String iri) {
		return NodeFactory.createURI(iri);
	}

	/**
	 * A random pair of parts with restrictions on a property (an all values from, a maximum cardinality) and what the cut depends on: disjoint classes, a functional property, a range, identities,
	 * clusters of individuals with a few statements between them. The first part has the schema, the second some of it and its own data. No existential restriction: Jena's Mini and Full do not settle on them.
	 */
	static List<Graph> world(long seed) {
		Random random = new Random(seed);
		List<Triple> schema = new ArrayList<>();
		int classes = 4;
		int properties = 3;
		int restrictions = 1 + random.nextInt(2);
		for (int i = 0; i < restrictions; i++) {
			Node restriction = ex("R" + i);
			Node property = ex("p" + random.nextInt(properties));
			schema.add(t(restriction, TYPE, uri(OWL + "Restriction")));
			schema.add(t(restriction, uri(OWL + "onProperty"), property));
			if (random.nextBoolean()) {
				schema.add(t(restriction, uri(OWL + "allValuesFrom"), ex("C" + random.nextInt(classes))));
			} else {
				schema.add(t(restriction, uri(OWL + "maxCardinality"), NodeFactory.createLiteralByValue(1, XSDDatatype.XSDnonNegativeInteger)));
			}
			schema.add(t(ex("C" + random.nextInt(classes)), uri(RDFS + "subClassOf"), restriction));
		}
		for (int i = 0; i < 2 + random.nextInt(3); i++) {
			switch (random.nextInt(5)) {
				case 0 -> schema.add(t(ex("C" + random.nextInt(classes)), uri(OWL + "disjointWith"), ex("C" + random.nextInt(classes))));
				case 1 -> schema.add(t(ex("p" + random.nextInt(properties)), TYPE, uri(OWL + "FunctionalProperty")));
				case 2 -> schema.add(t(ex("p" + random.nextInt(properties)), uri(RDFS + "range"), ex("C" + random.nextInt(classes))));
				case 3 -> schema.add(t(ex("p" + random.nextInt(properties)), uri(RDFS + "domain"), ex("C" + random.nextInt(classes))));
				default -> schema.add(t(ex("C" + random.nextInt(classes)), uri(RDFS + "subClassOf"), ex("C" + random.nextInt(classes))));
			}
		}
		List<Triple> first = new ArrayList<>(schema);
		List<Triple> second = new ArrayList<>();
		for (Triple s : schema) {
			if (random.nextBoolean()) {
				second.add(s);
			}
		}
		int individuals = 8;
		for (int part = 0; part < 2; part++) {
			List<Triple> into = part == 0 ? first : second;
			int count = part == 0 ? 6 + random.nextInt(8) : 2 + random.nextInt(5);
			for (int i = 0; i < count; i++) {
				Node s = ex("i" + random.nextInt(individuals));
				Node o = ex("i" + random.nextInt(individuals));
				switch (random.nextInt(6)) {
					case 0, 1 -> into.add(t(s, TYPE, ex("C" + random.nextInt(classes))));
					case 2, 3, 4 -> into.add(t(s, ex("p" + random.nextInt(properties)), o));
					default -> into.add(t(s, uri(OWL + (random.nextBoolean() ? "differentFrom" : "sameAs")), o));
				}
			}
		}
		Graph a = GraphFactory.createDefaultGraph();
		first.forEach(a::add);
		Graph b = GraphFactory.createDefaultGraph();
		second.forEach(b::add);
		return List.of(a, b);
	}

	@ParameterizedTest(name = "profile {0}")
	@MethodSource("profiles")
	void fixedWorldsWithRestrictionsAreCutWithTheTypeServedAndRefusedWithoutIt(int profile) {
		int cut = 0;
		for (String[] parts : FIXED) {
			String without = run(profile, SlicingKit.parse(parts[0]), SlicingKit.parse(parts[1]), false);
			String with = run(profile, SlicingKit.parse(parts[0]), SlicingKit.parse(parts[1]), true);
			assertFalse(without.startsWith("DIFF") || without.startsWith("FLAKY"), "without the type: " + without);
			assertFalse(with.startsWith("DIFF") || with.startsWith("FLAKY"), "with the type: " + with);
			assertEquals(verdict(without), verdict(with), "the verdict differs: " + without + " / " + with);
			assertTrue(without.startsWith("declined") && without.contains("owl#Property"), "the core with a restriction is refused for its type owl:Property: " + without);
			if (with.startsWith("agree")) {
				cut++;
			}
		}
		assertTrue(cut > 0, "no fixed world is cut with the type served");
	}

	@ParameterizedTest(name = "profile {0}")
	@MethodSource("profiles")
	void randomWorldsWithRestrictionsGiveJenasVerdictWithAndWithoutTheTypeServed(int profile) {
		int worlds = 0;
		int cutWith = 0;
		int cutWithout = 0;
		int refusedForTheType = 0;
		java.util.Map<String, Integer> reasons = new java.util.TreeMap<>();
		for (long seed = 0; seed < 60; seed++) {
			List<Graph> parts = world(7_600_000L + seed);
			String without;
			String with;
			try {
				without = run(profile, copy(parts.get(0)), copy(parts.get(1)), false);
				with = run(profile, copy(parts.get(0)), copy(parts.get(1)), true);
			} catch (RuntimeException | StackOverflowError e) {
				// what escapes the kit is Jena's own (the closure of a part does not settle)
				continue;
			}
			if (without.startsWith("FLAKY") || with.startsWith("FLAKY") || without.startsWith("jena-exception") || with.startsWith("jena-exception")) {
				continue;
			}
			worlds++;
			assertFalse(without.startsWith("DIFF"), "seed " + seed + " without the type: " + without);
			assertFalse(with.startsWith("DIFF"), "seed " + seed + " with the type: " + with);
			assertEquals(verdict(without), verdict(with), "seed " + seed + ": the verdict differs: " + without + " / " + with);
			reasons.merge(with.length() > 90 ? with.substring(0, 90) : with, 1, Integer::sum);
			cutWith += with.startsWith("agree") ? 1 : 0;
			cutWithout += without.startsWith("agree") ? 1 : 0;
			refusedForTheType += without.contains("owl#Property") ? 1 : 0;
		}
		assertTrue(worlds >= 30, "too few worlds compared: " + worlds);
		assertTrue(cutWith > cutWithout, "serving the type does not cut more unions: " + cutWith + " with, " + cutWithout + " without; with: " + reasons);
		assertTrue(refusedForTheType > 0, "no union was refused for the type without it");
	}

	private static Graph copy(Graph graph) {
		Graph out = GraphFactory.createDefaultGraph();
		graph.find().forEachRemaining(out::add);
		return out;
	}

	/** The closure of a world that says a property is an {@code owl:Property}, cut in slices or not (variant A: the backend is run to its fixed point). */
	@Test
	void aWorldThatTypesAPropertyAsOwlPropertyIsClosedInSlicesAsTheWholeWorldIs() {
		org.apache.jena.sys.JenaSystem.init();
		for (String profile : new String[] { SlicingKit.PROFILES[0], SlicingKit.PROFILES[1], SlicingKit.PROFILES[2] }) {
			Reasoner backend = BaseReasoners.create(profile, null, false);
			int sliced = 0;
			for (long seed = 0; seed < 12; seed++) {
				List<Graph> parts = world(7_700_000L + seed);
				Graph world = copy(parts.get(0));
				parts.get(1).find().forEachRemaining(world::add);
				List<Triple> typings = new ArrayList<>();
				world.find(Node.ANY, uri(OWL + "onProperty"), Node.ANY).forEachRemaining(x -> typings.add(t(x.getObject(), TYPE, OWL_PROPERTY)));
				typings.forEach(world::add);
				for (int i = 0; i < 6; i++) {
					world.add(t(ex("cluster" + seed + "_" + i), ex("p0"), ex("i" + i)));
					world.add(t(ex("cluster" + seed + "_" + i), TYPE, ex("C" + (i % 4))));
				}
				System.setProperty(Slicing.MIN_PROPERTY, "12");
				System.setProperty(Slicing.SLICES_PROPERTY, "4");
				Graph whole = closure(backend, copy(world), false);
				int[] cuts = { 0 };
				Slicing.observer = plan -> cuts[0]++;
				Graph cutClosure = closure(backend, copy(world), true);
				Slicing.observer = null;
				if (whole == null || cutClosure == null) {
					continue;
				}
				if (cuts[0] > 0) {
					sliced++;
					boolean full = profile.equals(SlicingKit.PROFILES[2]);
					boolean same = whole.isIsomorphicWith(cutClosure) || full && BlankHomomorphism.compare(whole.find().toList(), cutClosure.find().toList(), blanksOf(world)).equivalent();
					assertTrue(same, "seed " + seed + " " + profile + ": the closure cut in slices differs from the whole");
				}
			}
			System.clearProperty(Slicing.PROPERTY);
			System.clearProperty(Slicing.MIN_PROPERTY);
			System.clearProperty(Slicing.SLICES_PROPERTY);
			assertTrue(sliced > 0, profile + ": no world with the typing was cut");
		}
	}

	private static Set<Node> blanksOf(Graph world) {
		Set<Node> constants = new java.util.HashSet<>();
		world.find().forEachRemaining(x -> {
			if (x.getSubject().isBlank()) {
				constants.add(x.getSubject());
			}
			if (x.getObject().isBlank()) {
				constants.add(x.getObject());
			}
		});
		return constants;
	}

	private static Graph closure(Reasoner backend, Graph graph, boolean slicing) {
		System.setProperty(Slicing.PROPERTY, String.valueOf(slicing));
		EvaluationStats.begin();
		try {
			return new BackendClosure(backend, new ClosureMemo().begin(), EvaluationStats.current(), true).deducedByBackend(graph);
		} catch (IllegalStateException | StackOverflowError | org.apache.jena.reasoner.ReasonerException e) {
			return null;
		} finally {
			EvaluationStats.end();
		}
	}

	/** No rule of the four backends has {@code owl:Property} in a body or a head: it is read by no rule, it is only the type that the axiom of {@code owl:onProperty} gives to a property. */
	@Test
	void noRuleOfTheBackendsReadsOwlProperty() {
		for (String profile : new String[] { org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory.URI, SlicingKit.PROFILES[0], SlicingKit.PROFILES[1], SlicingKit.PROFILES[2] }) {
			Reasoner backend = BaseReasoners.create(profile, null, false);
			assertFalse(SliceRules.ruleConstants(backend).contains(OWL_PROPERTY), profile + ": a rule has owl:Property");
			if (backend instanceof FBRuleReasoner rules) {
				for (Rule rule : rules.getRules()) {
					if (rule.bodyLength() == 0) {
						continue;
					}
					for (ClauseEntry[] clauses : new ClauseEntry[][] { rule.getBody(), rule.getHead() }) {
						for (ClauseEntry clause : clauses) {
							if (clause instanceof TriplePattern p) {
								assertFalse(p.getSubject().equals(OWL_PROPERTY) || p.getPredicate().equals(OWL_PROPERTY) || p.getObject().equals(OWL_PROPERTY), profile + ": the rule " + rule.getName() + " has owl:Property");
							} else if (clause instanceof Functor f) {
								for (Node arg : f.getArgs()) {
									assertFalse(arg.equals(OWL_PROPERTY), profile + ": the rule " + rule.getName() + " has owl:Property");
								}
							}
						}
					}
				}
			}
		}
	}
}
