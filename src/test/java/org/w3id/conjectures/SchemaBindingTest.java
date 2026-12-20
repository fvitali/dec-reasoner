/*
 * SPDX-License-Identifier: MIT
 * SchemaBindingTest.java - the closure with the schema compiled once against the closure of the Jena reasoner without the binding.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.InfGraph;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.Rule;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.Test;

/**
 * {@link SchemaBinding#bind} must give, for the worlds it serves, a closure isomorphic to the one of the Jena reasoner that is not bound
 * (one run of the reasoner, see {@link #closed}: the fixed point of {@link BackendClosure} is made of such runs), for OWL Micro, Mini, Full and rules of the user made of statement patterns; where it answers null (no schema, a cycle
 * in the lattices, a constructor not proved, a built-in in the rules, the reasoner RDFS, the property {@code dec.schemaBinding=false}) the caller closes
 * the world as before. The cases are random with fixed seeds (a failure says reasoner, seed and the graphs). Per schema there are four worlds: two with
 * the same schema and different data (the compiled schema is shared), one with one more schema statement among the data, one with another data; all are
 * bound first and read after, to show that the shared schema is not changed by a world.
 */
class SchemaBindingTest {
	private static final String EX = "urn:example:schema-binding:";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";
	private static final String OWL = "http://www.w3.org/2002/07/owl#";

	private static final Node TYPE = uri(RDF + "type");
	private static final List<Node> CLASSES = List.of(uri(EX + "C0"), uri(EX + "C1"), uri(EX + "C2"), uri(EX + "C3"));
	private static final List<Node> PROPERTIES = List.of(uri(EX + "p0"), uri(EX + "p1"), uri(EX + "p2"), uri(EX + "p3"));
	private static final List<Node> INDIVIDUALS = List.of(uri(EX + "i0"), uri(EX + "i1"), uri(EX + "i2"), uri(EX + "i3"));
	private static final List<Node> PLAIN_RELATIONS = List.of(uri(RDFS + "subClassOf"), uri(RDFS + "subPropertyOf"), uri(RDFS + "domain"),
		uri(RDFS + "range"), uri(OWL + "inverseOf"), uri(OWL + "equivalentClass"), uri(OWL + "equivalentProperty"));
	private static final List<Node> PROPERTY_KINDS = List.of(uri(OWL + "ObjectProperty"), uri(OWL + "DatatypeProperty"), uri(OWL + "TransitiveProperty"),
		uri(OWL + "SymmetricProperty"), uri(OWL + "FunctionalProperty"), uri(OWL + "InverseFunctionalProperty"), uri(RDF + "Property"));
	private static final List<Node> CLASS_KINDS = List.of(uri(OWL + "Class"), uri(RDFS + "Class"));
	private static final Node BLANK = NodeFactory.createBlankNode("restriction");

	/** The rules of the user made only of statement patterns, with two premises that read the schema. */
	private static final String PATTERN_RULES = "@prefix rdf: <" + RDF + ">.\n@prefix owl: <" + OWL + ">.\n@prefix rdfs: <" + RDFS + ">.\n"
		+ "[inv: (?p owl:inverseOf ?q) (?x ?p ?y) -> (?y ?q ?x)]\n"
		+ "[sub: (?x rdf:type ?a) (?a rdfs:subClassOf ?b) -> (?x rdf:type ?b)]\n"
		+ "[dom: (?x ?p ?y) (?p rdfs:domain ?c) -> (?x rdf:type ?c)]\n";

	private static Node uri(String iri) {
		return NodeFactory.createURI(iri);
	}

	private static Triple t(Node s, Node p, Node o) {
		return Triple.create(s, p, o);
	}

	private static <T> T pick(Random random, List<T> list) {
		return list.get(random.nextInt(list.size()));
	}

	/** A statement of the schema of the kinds the OWL reasoners are served for, whatever the combination. */
	private static Triple plainSchema(Random random) {
		int kind = random.nextInt(10);
		if (kind < 5) {
			Node relation = pick(random, PLAIN_RELATIONS);
			boolean ofClasses = relation.getURI().endsWith("subClassOf") || relation.getURI().endsWith("equivalentClass");
			boolean domainOrRange = relation.getURI().endsWith("domain") || relation.getURI().endsWith("range");
			List<Node> subjects = ofClasses ? CLASSES : PROPERTIES;
			List<Node> objects = ofClasses || domainOrRange ? CLASSES : PROPERTIES;
			return t(pick(random, subjects), relation, pick(random, objects));
		}
		if (kind < 8) {
			return t(pick(random, PROPERTIES), TYPE, pick(random, PROPERTY_KINDS));
		}
		return t(pick(random, CLASSES), TYPE, pick(random, CLASS_KINDS));
	}

	/** A statement of the schema with a constructor that the OWL reasoners are not served for (restrictions, disjoint classes). */
	private static List<Triple> unprovenSchema(Random random) {
		return switch (random.nextInt(3)) {
			case 0 -> List.of(t(BLANK, TYPE, uri(OWL + "Restriction")), t(BLANK, uri(OWL + "onProperty"), pick(random, PROPERTIES)),
				t(BLANK, uri(OWL + "someValuesFrom"), pick(random, CLASSES)), t(pick(random, CLASSES), uri(RDFS + "subClassOf"), BLANK));
			case 1 -> List.of(t(pick(random, CLASSES), uri(OWL + "disjointWith"), pick(random, CLASSES)));
			default -> List.of(t(BLANK, uri(OWL + "hasValue"), pick(random, INDIVIDUALS)));
		};
	}

	private static Triple dataStatement(Random random) {
		return switch (random.nextInt(6)) {
			case 0, 1 -> t(pick(random, INDIVIDUALS), TYPE, pick(random, CLASSES));
			case 2 -> t(pick(random, INDIVIDUALS), pick(random, PROPERTIES), pick(random, INDIVIDUALS));
			case 3 -> t(pick(random, INDIVIDUALS), pick(random, PROPERTIES), random.nextBoolean() ? NodeFactory.createLiteralString("text")
				: NodeFactory.createLiteralDT("1", XSDDatatype.XSDinteger));
			case 4 -> t(pick(random, INDIVIDUALS), uri(random.nextBoolean() ? OWL + "sameAs" : OWL + "differentFrom"), pick(random, INDIVIDUALS));
			default -> t(NodeFactory.createBlankNode("data"), pick(random, PROPERTIES), pick(random, INDIVIDUALS));
		};
	}

	private static Graph graphOf(List<Triple> schema, List<Triple> data) {
		Graph graph = GraphFactory.createDefaultGraph();
		schema.forEach(graph::add);
		data.forEach(graph::add);
		return graph;
	}

	private static List<Triple> data(Random random) {
		List<Triple> data = new ArrayList<>();
		for (int i = random.nextInt(8); i > 0; i--) {
			data.add(dataStatement(random));
		}
		return data;
	}

	/**
	 * The reference: one run of the Jena reasoner on the graph, which is what {@link SchemaBinding#bind} replaces. The repetition to the fixed point (only where dec is
	 * called) is {@link BackendClosure}'s and runs on top of the bound run, so the reference of one bound run is one unbound run, not {@link BackendClosure#close}.
	 */
	private static Model closed(Reasoner backend, Graph input) {
		return ModelFactory.createModelForGraph(copyOf(ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(input)).getGraph()));
	}

	private static Graph copyOf(Graph source) {
		Graph copy = GraphFactory.createDefaultGraph();
		source.find().forEachRemaining(copy::add);
		return copy;
	}

	private static Model read(InfGraph bound) {
		return ModelFactory.createModelForGraph(copyOf(bound));
	}

	private static Reasoner owl(String uri) {
		return BaseReasoners.create(uri, null, false);
	}

	private static Reasoner patternRules() {
		return new GenericRuleReasoner(Rule.parseRules(PATTERN_RULES));
	}

	private static Reasoner fileRules() {
		return new GenericRuleReasoner(Rule.rulesFromURL("src/test/resources/batteria/fixture/rdfs-like.rules"));
	}

	/**
	 * The differential: random worlds, bound against not bound.
	 *
	 * @return how many worlds were served and compared
	 */
	private static int differential(String name, Reasoner backend, int schemas, boolean withUnproven, long seedBase) {
		SchemaBinding binding = SchemaBinding.of(backend);
		assertNotNull(binding, name + " must be served");
		int compared = 0;
		List<String> problems = new ArrayList<>();
		for (int s = 0; s < schemas; s++) {
			long seed = seedBase + s;
			Random random = new Random(seed);
			List<Triple> schema = new ArrayList<>();
			for (int i = 1 + random.nextInt(12); i > 0; i--) {
				schema.add(plainSchema(random));
			}
			if (withUnproven && random.nextInt(3) == 0) {
				schema.addAll(unprovenSchema(random));
			}
			List<Graph> worlds = new ArrayList<>();
			worlds.add(graphOf(schema, data(random)));
			worlds.add(graphOf(schema, data(random)));
			List<Triple> more = new ArrayList<>(schema);
			more.add(plainSchema(random));
			worlds.add(graphOf(more, data(random)));
			worlds.add(graphOf(schema, List.of()));
			List<InfGraph> bound = new ArrayList<>();
			for (Graph world : worlds) {
				bound.add(binding.bind(world));
			}
			for (int w = 0; w < worlds.size(); w++) {
				if (bound.get(w) == null) {
					continue;
				}
				compared++;
				Model ours = read(bound.get(w));
				Model theirs = closed(backend, worlds.get(w));
				if (!ours.isIsomorphicWith(theirs)) {
					problems.add(name + " seed " + seed + " world " + w + ": bound " + ours.size() + " statements, not bound " + theirs.size()
						+ "; graph " + worlds.get(w).find().toList());
				}
			}
		}
		assertTrue(problems.isEmpty(), problems.size() + " difference(s): " + problems.stream().limit(3).toList());
		return compared;
	}

	@Test
	void owlMicroBoundIsTheSameAsNotBound() {
		int compared = differential("OWL Micro", owl("http://jena.hpl.hp.com/2003/OWLMicroFBRuleReasoner"), 120, true, 1000);
		assertTrue(compared > 100, "the worlds served are too few: " + compared);
	}

	@Test
	void owlMiniBoundIsTheSameAsNotBound() {
		int compared = differential("OWL Mini", owl("http://jena.hpl.hp.com/2003/OWLMiniFBRuleReasoner"), 120, true, 2000);
		assertTrue(compared > 100, "the worlds served are too few: " + compared);
	}

	@Test
	void owlFullBoundIsTheSameAsNotBound() {
		int compared = differential("OWL Full", owl("http://jena.hpl.hp.com/2003/OWLFBRuleReasoner"), 30, true, 3000);
		assertTrue(compared > 25, "the worlds served are too few: " + compared);
	}

	@Test
	void rulesOfTheUserBoundAreTheSameAsNotBound() {
		int compared = differential("pattern rules", patternRules(), 150, true, 4000);
		assertTrue(compared > 100, "the worlds served are too few: " + compared);
		int fromFile = differential("rules file", fileRules(), 100, true, 5000);
		assertTrue(fromFile > 60, "the worlds served are too few: " + fromFile);
	}

	@Test
	void theSameSchemaServesTheWorldsInAnyOrderAndAfterAnotherSchema() {
		Reasoner backend = owl("http://jena.hpl.hp.com/2003/OWLMicroFBRuleReasoner");
		SchemaBinding binding = SchemaBinding.of(backend);
		List<Triple> schema = List.of(t(CLASSES.get(0), uri(RDFS + "subClassOf"), CLASSES.get(1)), t(PROPERTIES.get(0), uri(RDFS + "domain"), CLASSES.get(0)));
		List<Triple> other = List.of(t(CLASSES.get(1), uri(RDFS + "subClassOf"), CLASSES.get(2)));
		Graph a = graphOf(schema, List.of(t(INDIVIDUALS.get(0), PROPERTIES.get(0), INDIVIDUALS.get(1))));
		Graph b = graphOf(other, List.of(t(INDIVIDUALS.get(2), TYPE, CLASSES.get(1))));
		Graph c = graphOf(schema, List.of(t(INDIVIDUALS.get(3), TYPE, CLASSES.get(0))));
		InfGraph boundA = binding.bind(a);
		InfGraph boundB = binding.bind(b);
		InfGraph boundC = binding.bind(c);
		assertNotNull(boundA);
		assertNotNull(boundB);
		assertNotNull(boundC);
		assertTrue(read(boundC).isIsomorphicWith(closed(backend, c)));
		assertTrue(read(boundB).isIsomorphicWith(closed(backend, b)));
		assertTrue(read(boundA).isIsomorphicWith(closed(backend, a)));
		assertTrue(read(binding.bind(a)).isIsomorphicWith(closed(backend, a)), "the schema compiled is used again");
	}

	@Test
	void worldsThatAreNotServedAreLeftToTheReasoner() {
		SchemaBinding micro = SchemaBinding.of(owl("http://jena.hpl.hp.com/2003/OWLMicroFBRuleReasoner"));
		Triple sub = t(CLASSES.get(0), uri(RDFS + "subClassOf"), CLASSES.get(1));
		Triple data = t(INDIVIDUALS.get(0), TYPE, CLASSES.get(0));
		assertNotNull(micro.bind(graphOf(List.of(sub), List.of(data))), "control: a plain schema is served");
		assertNull(micro.bind(graphOf(List.of(), List.of(data))), "no schema");
		assertNull(micro.bind(graphOf(List.of(sub, t(CLASSES.get(1), uri(RDFS + "subClassOf"), CLASSES.get(0))), List.of(data))), "a cycle in the lattice");
		assertNull(micro.bind(graphOf(List.of(sub, t(CLASSES.get(1), uri(OWL + "equivalentClass"), CLASSES.get(0))), List.of(data))), "an equivalence is a cycle");
		assertNull(micro.bind(graphOf(List.of(sub, t(CLASSES.get(0), uri(OWL + "disjointWith"), CLASSES.get(2))), List.of(data))), "a constructor not proved");
		assertNull(micro.bind(graphOf(unprovenSchema(new Random(1)), List.of(data))), "a restriction or a value");
		SchemaBinding rules = SchemaBinding.of(patternRules());
		assertNotNull(rules.bind(graphOf(List.of(sub, t(CLASSES.get(0), uri(OWL + "disjointWith"), CLASSES.get(2))), List.of(data))),
			"the rules of the user are served whatever the constructor, if they are patterns only");
		assertNull(rules.bind(graphOf(List.of(sub, t(CLASSES.get(1), uri(RDFS + "subClassOf"), CLASSES.get(0))), List.of(data))), "a cycle, for the rules too");
	}

	@Test
	void reasonersThatCannotBeBoundGiveNoService() {
		assertNull(SchemaBinding.of(BaseReasoners.create(RDFSRuleReasonerFactory.URI, null, false)), "the RDFS reasoner is served by RdfsClosure");
		String builtIn = "@prefix rdfs: <" + RDFS + ">.\n[r: (?x rdfs:label ?l) noValue(?x rdfs:comment) -> (?x rdfs:comment ?l)]\n";
		assertNull(SchemaBinding.of(new GenericRuleReasoner(Rule.parseRules(builtIn))), "a built-in can be non-monotonic");
	}

	@Test
	void thePropertyTurnsTheServiceOff() {
		SchemaBinding micro = SchemaBinding.of(owl("http://jena.hpl.hp.com/2003/OWLMicroFBRuleReasoner"));
		Graph world = graphOf(List.of(t(CLASSES.get(0), uri(RDFS + "subClassOf"), CLASSES.get(1))), List.of(t(INDIVIDUALS.get(0), TYPE, CLASSES.get(0))));
		String before = System.getProperty(SchemaBinding.PROPERTY);
		try {
			System.setProperty(SchemaBinding.PROPERTY, "false");
			assertNull(micro.bind(world));
			System.setProperty(SchemaBinding.PROPERTY, "true");
			assertNotNull(micro.bind(world));
			System.clearProperty(SchemaBinding.PROPERTY);
			assertNotNull(micro.bind(world), "on by default");
		} finally {
			if (before == null) {
				System.clearProperty(SchemaBinding.PROPERTY);
			} else {
				System.setProperty(SchemaBinding.PROPERTY, before);
			}
		}
		assertEquals(before, System.getProperty(SchemaBinding.PROPERTY));
	}
}
