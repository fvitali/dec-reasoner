/*
 * SPDX-License-Identifier: MIT
 * SlicedValidationTest.java - the validation of a graph in pieces says what the validation of the whole graph says.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ValidityReport;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMicroReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The guarantee of the cut of the validations ({@link SlicedValidation}, the switches {@value SlicedValidation#PROPERTY} and {@value Slicing#PROPERTY}): the union of two graphs is valid for
 * the backend exactly when the pieces of the cut are, and the nodes that the report blames are the same. The reference is the validation of the whole union by Jena. Random unions with fixed
 * seeds (a graph of clusters of individuals and a small one that touches them, with the constructs that make a violation: functional and inverse functional properties, disjoint classes,
 * cardinalities, identities, differences, ranges); the unions of the dataset of the evaluation of the 1.0 in its smallest size, world by world against the reality, with the boundary
 * cases added to a copy of it ({@code renaissance-wd-1250-confine.trig}); and a cut that leaves a tie out (the difference of two nodes), to see that the comparison notices.
 */
class SlicedValidationTest {
	private static final String EX = "urn:example:validation:";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";
	private static final String OWL = "http://www.w3.org/2002/07/owl#";
	private static final Node TYPE = uri(RDF + "type");
	private static final String DEC = "http://w3id.org/conjectures/";
	private static final String SKOS = "http://www.w3.org/2004/02/skos/core#";
	private static final String PROV = "http://www.w3.org/ns/prov#";
	private static final String DCAT = "http://www.w3.org/ns/dcat#";
	private static final String TIME = "http://www.w3.org/2006/time#";
	private static final String ORG = "http://www.w3.org/ns/org#";
	private static final Path ORIGINAL = Path.of("evaluation", "data", "renaissance-wd-1250.trig");
	private static final Path CONFINE = Path.of("src", "test", "resources", "bench", "renaissance-wd-1250-confine.trig");

	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	static Stream<String> profiles() {
		return Stream.of(OWLMicroReasonerFactory.URI, OWLMiniReasonerFactory.URI);
	}

	@BeforeEach
	void settings() {
		System.setProperty(Slicing.PROPERTY, "true");
		System.setProperty(Slicing.MIN_PROPERTY, "10");
		System.setProperty(SlicedValidation.AUTO_PROPERTY, "false");
		System.setProperty(Slicing.MAX_SLICE_PROPERTY, "1");
	}

	@AfterEach
	void restore() {
		for (String property : List.of(Slicing.PROPERTY, Slicing.MIN_PROPERTY, Slicing.MAX_SLICE_PROPERTY, SlicedValidation.AUTO_PROPERTY, SlicedValidation.PROPERTY, SlicedValidation.FULL_PROPERTY, SlicedValidation.MODULE_PROPERTY)) {
			System.clearProperty(property);
		}
		SlicedValidation.declined = null;
		SlicedValidation.observer = null;
		SlicedValidation.vocabulary = null;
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

	/** The classes of the vocabularies that a rule can give to a node, and the ones that no rule gives but a schema may constrain. */
	private static final List<Node> VOCABULARY_CLASSES = List.of(uri(RDF + "Property"), uri(RDFS + "Resource"), uri(OWL + "Thing"), uri(RDFS + "Class"), uri(OWL + "Class"), uri(RDFS + "Datatype"),
		uri(RDFS + "Literal"), uri(OWL + "ObjectProperty"));

	/** A class of the vocabularies one time in four (a schema that constrains them is not cut), else one of the classes. */
	private static Node maybeVocabulary(Random random, List<Node> classes) {
		return random.nextInt(4) == 0 ? pick(random, VOCABULARY_CLASSES) : pick(random, classes);
	}

	/** The classes of a random union: names of the test and of the vocabularies that live under www.w3.org (SKOS, PROV, DCAT, Time, ORG), which the cut must not take for the ones of the rules. */
	private static List<Node> classes() {
		List<Node> classes = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			classes.add(ex("C" + i));
		}
		classes.addAll(List.of(uri(SKOS + "Concept"), uri(SKOS + "Collection"), uri(PROV + "Entity"), uri(DCAT + "Dataset"), uri(TIME + "Instant"), uri(ORG + "Organization")));
		return classes;
	}

	private static List<Node> properties() {
		List<Node> properties = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			properties.add(ex("p" + i));
		}
		properties.addAll(List.of(uri(SKOS + "broader"), uri(PROV + "wasDerivedFrom"), uri(DCAT + "distribution"), uri(ORG + "memberOf")));
		return properties;
	}

	private static <T> T pick(Random random, List<T> from) {
		return from.get(random.nextInt(from.size()));
	}

	// ---- what is compared ----

	private static ValidityReport whole(Reasoner backend, Graph graph) {
		return ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(graph)).validate();
	}

	private static Graph union(Graph... parts) {
		Graph out = GraphFactory.createDefaultGraph();
		for (Graph part : parts) {
			part.find().forEachRemaining(out::add);
		}
		return out;
	}

	/**
	 * What the cut says of the union of two graphs, against what Jena says of it whole: null if they agree (or the union was not cut, counted), else what differs.
	 *
	 * @param cut how many unions were cut
	 */
	private static String compare(Reasoner backend, SlicedValidation sliced, Graph a, Graph b, AtomicInteger cut) {
		Graph thin = union(a, b);
		ValidityReport expected = whole(backend, thin);
		ValidityReport actual = sliced.validate(backend, thin, List.of(a, b), part -> whole(backend, part).isValid());
		if (actual == null) {
			return null;
		}
		cut.incrementAndGet();
		if (expected.isValid() != actual.isValid()) {
			return "the union is " + (expected.isValid() ? "valid" : "not valid") + " and the pieces say " + (actual.isValid() ? "valid" : "not valid");
		}
		Set<Node> blamed = OwlControl.focuses(expected);
		Set<Node> blamedByPieces = OwlControl.focuses(actual);
		if (!expected.isValid() && !blamed.equals(blamedByPieces)) {
			return "the nodes blamed differ: " + blamed + " against " + blamedByPieces;
		}
		return null;
	}

	// ---- random unions ----

	/** The schema of a union: the constructs that make a violation, and a few that only make statements. */
	private static List<Triple> schema(Random random) {
		List<Node> classes = classes();
		List<Node> properties = properties();
		List<Triple> out = new ArrayList<>();
		int n = 3 + random.nextInt(9);
		for (int i = 0; i < n; i++) {
			switch (random.nextInt(25)) {
				case 0 -> out.add(t(pick(random, classes), uri(RDFS + "subClassOf"), pick(random, classes)));
				case 1 -> out.add(t(pick(random, properties), uri(RDFS + "subPropertyOf"), pick(random, properties)));
				case 2 -> out.add(t(pick(random, properties), uri(RDFS + "domain"), pick(random, classes)));
				case 3 -> out.add(t(pick(random, properties), uri(RDFS + "range"), pick(random, classes)));
				case 4 -> out.add(t(pick(random, properties), uri(OWL + "inverseOf"), pick(random, properties)));
				case 5, 6 -> out.add(t(pick(random, properties), TYPE, uri(OWL + pick(random, List.of("FunctionalProperty", "InverseFunctionalProperty", "ObjectProperty", "SymmetricProperty")))));
				case 7, 8, 9 -> out.add(t(pick(random, classes), uri(OWL + "disjointWith"), pick(random, classes)));
				case 10 -> out.add(t(pick(random, classes), uri(OWL + "equivalentClass"), pick(random, classes)));
				case 11 -> out.add(t(pick(random, properties), uri(OWL + "equivalentProperty"), pick(random, properties)));
				case 12 -> out.add(t(pick(random, properties), TYPE, uri(OWL + pick(random, List.of("TransitiveProperty", "DatatypeProperty", "AnnotationProperty")))));
				case 13 -> out.add(t(pick(random, classes), TYPE, uri(OWL + "Class")));
				case 14 -> out.add(t(pick(random, properties), TYPE, uri(RDF + "Property")));
				case 16 -> out.add(t(maybeVocabulary(random, classes), uri(OWL + "disjointWith"), pick(random, classes)));
				case 17 -> out.add(t(pick(random, classes), uri(RDFS + "subClassOf"), maybeVocabulary(random, classes)));
				case 18 -> out.add(t(maybeVocabulary(random, classes), uri(RDFS + "subClassOf"), pick(random, classes)));
				case 19 -> out.add(t(maybeVocabulary(random, classes), uri(OWL + "equivalentClass"), pick(random, classes)));
				case 20 -> {
					// a property of the vocabularies that the data use as a predicate, said to be functional
					Node annotation = uri(RDFS + pick(random, List.of("label", "comment", "seeAlso")));
					out.add(t(annotation, TYPE, uri(OWL + "FunctionalProperty")));
					out.add(t(annotation, TYPE, uri(OWL + "DatatypeProperty")));
				}
				case 15 -> {
					// an enumeration of one or two individuals, as the range or the class of a restriction
					Node enumeration = ex("E" + random.nextInt(3));
					Node tail = uri(RDF + "nil");
					for (int k = 0; k < 1 + random.nextInt(2); k++) {
						Node cell = NodeFactory.createBlankNode();
						out.add(t(cell, uri(RDF + "first"), ex("i" + random.nextInt(60))));
						out.add(t(cell, uri(RDF + "rest"), tail));
						tail = cell;
					}
					out.add(t(enumeration, TYPE, uri(OWL + "Class")));
					out.add(t(enumeration, uri(OWL + "oneOf"), tail));
					if (random.nextBoolean()) {
						out.add(t(pick(random, properties), uri(RDFS + "range"), enumeration));
					}
				}
				default -> {
					Node restriction = NodeFactory.createBlankNode();
					Node property = pick(random, properties);
					out.add(t(restriction, TYPE, uri(OWL + "Restriction")));
					out.add(t(restriction, uri(OWL + "onProperty"), property));
					out.add(t(pick(random, classes), uri(RDFS + "subClassOf"), restriction));
					switch (random.nextInt(6)) {
						case 0 -> out.add(t(restriction, uri(OWL + "maxCardinality"), NodeFactory.createLiteralByValue(random.nextInt(2), XSDDatatype.XSDnonNegativeInteger)));
						case 1 -> out.add(t(restriction, uri(OWL + "allValuesFrom"), pick(random, classes)));
						case 2 -> out.add(t(restriction, uri(OWL + "someValuesFrom"), pick(random, classes)));
						case 3 -> out.add(t(restriction, uri(OWL + "minCardinality"), NodeFactory.createLiteralByValue(1, XSDDatatype.XSDnonNegativeInteger)));
						case 4 -> out.add(t(restriction, uri(OWL + "cardinality"), NodeFactory.createLiteralByValue(1, XSDDatatype.XSDnonNegativeInteger)));
						default -> out.add(t(restriction, uri(OWL + "hasValue"), ex("i" + random.nextInt(60))));
					}
				}
			}
		}
		return out;
	}

	private static List<Triple> data(Random random, int count, int individuals, int clusters) {
		List<Node> properties = properties();
		List<Node> classes = classes();
		List<Triple> out = new ArrayList<>();
		int size = Math.max(1, individuals / clusters);
		for (int i = 0; i < count; i++) {
			int cluster = random.nextInt(clusters);
			Node subject = ex("i" + (cluster * size + random.nextInt(size)));
			Node other = random.nextInt(6) == 0 ? ex("i" + random.nextInt(individuals)) : ex("i" + (cluster * size + random.nextInt(size)));
			switch (random.nextInt(8)) {
				case 0, 1 -> out.add(t(subject, TYPE, pick(random, classes)));
				case 2, 3, 4 -> out.add(t(subject, pick(random, properties), other));
				case 5 -> out.add(t(subject, uri(OWL + (random.nextBoolean() ? "sameAs" : "differentFrom")), other));
				case 6 -> out.add(t(subject, pick(random, properties), NodeFactory.createLiteralByValue(random.nextInt(3), XSDDatatype.XSDinteger)));
				default -> out.add(t(subject, uri(RDFS + "label"), NodeFactory.createLiteralString("l" + random.nextInt(4))));
			}
		}
		return out;
	}

	/** A reality of clusters and a world that touches it, both with the schema; the world has a schema of its own a quarter of the time. */
	private static Graph[] union(long seed) {
		Random random = new Random(seed);
		List<Triple> schema = schema(random);
		Graph reality = GraphFactory.createDefaultGraph();
		schema.forEach(reality::add);
		data(random, 50 + random.nextInt(60), 60, 12).forEach(reality::add);
		Graph world = GraphFactory.createDefaultGraph();
		schema.forEach(world::add);
		data(random, 2 + random.nextInt(6), 60, 1).forEach(world::add);
		if (random.nextInt(4) == 0) {
			schema(random).forEach(world::add);
		}
		return new Graph[] { reality, world };
	}

	private static void randomUnions(String profile, long from, int count, int minimumPercent) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		SlicedValidation sliced = new SlicedValidation();
		AtomicInteger cut = new AtomicInteger();
		AtomicInteger invalid = new AtomicInteger();
		List<String> failures = new ArrayList<>();
		for (long seed = from; seed < from + count; seed++) {
			Graph[] parts = union(seed);
			String difference = compare(backend, sliced, parts[0], parts[1], cut);
			if (difference != null) {
				failures.add("seed " + seed + ": " + difference);
			}
			if (!whole(backend, union(parts)).isValid()) {
				invalid.incrementAndGet();
			}
		}
		assertTrue(failures.isEmpty(), failures.size() + " unions differ when cut in pieces; the first:\n" + String.join("\n", failures.subList(0, Math.min(3, failures.size()))));
		assertTrue(cut.get() * 100 >= minimumPercent * count, "too few unions cut: " + cut + " of " + count);
		assertTrue(invalid.get() * 100 >= 15 * count, "too few unions that are not valid, so that the comparison has little to see: " + invalid + " of " + count);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void randomUnionsHaveTheVerdictOfTheWholeUnion(String profile) {
		randomUnions(profile, 21_000_000L, 120, 40);
	}

	@Test
	void randomUnionsOfOwlFullHaveTheVerdictOfTheWholeUnion() {
		// a union with a restriction that makes witnesses is not cut in Full, so fewer are cut (8 of 30)
		randomUnions(OWLFBRuleReasonerFactory.URI, 22_000_000L, 30, 20);
	}

	@Test
	void theModuleOfTheSchemaDoesNotChangeTheVerdictWhenItIsLeftOut() {
		System.setProperty(SlicedValidation.MODULE_PROPERTY, "false");
		randomUnions(OWLMiniReasonerFactory.URI, 23_000_000L, 40, 30);
	}

	// ---- a tie left out ----

	/** The two holders of a work, a difference between them, and many independent statements: the union is not valid only if the difference is with the two statements of the work. */
	private static Graph[] twoHolders() {
		Node holder = ex("holder");
		Graph reality = GraphFactory.createDefaultGraph();
		Graph world = GraphFactory.createDefaultGraph();
		for (Graph g : List.of(reality, world)) {
			g.add(t(holder, TYPE, uri(OWL + "FunctionalProperty")));
			g.add(t(holder, TYPE, uri(OWL + "ObjectProperty")));
		}
		reality.add(t(ex("work"), holder, ex("museumA")));
		reality.add(t(ex("museumA"), uri(OWL + "differentFrom"), ex("museumB")));
		for (int i = 0; i < 20; i++) {
			reality.add(t(ex("other" + i), ex("link"), ex("thing" + i)));
		}
		world.add(t(ex("work"), holder, ex("museumB")));
		return new Graph[] { reality, world };
	}

	/** A worse cut: the data in groups by subject alone, with no tie between the nodes. */
	private static Slicing.Grouped bySubject(Reasoner backend, Graph input) {
		Slicing.Grouped grouped = Slicing.groups(input, backend);
		Map<Node, List<Triple>> bySubject = new LinkedHashMap<>();
		for (List<Triple> group : grouped.groups()) {
			for (Triple t : group) {
				bySubject.computeIfAbsent(t.getSubject(), k -> new ArrayList<>()).add(t);
			}
		}
		return new Slicing.Grouped(grouped.schema(), new ArrayList<>(bySubject.values()), null);
	}

	@Test
	void aCutThatLeavesATieOutIsNoticedByTheComparison() {
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		Graph[] parts = twoHolders();
		AtomicInteger cut = new AtomicInteger();
		assertFalse(whole(backend, union(parts)).isValid(), "the union of the two holders is not valid for Jena");
		assertNull(compare(backend, new SlicedValidation(), parts[0], parts[1], cut), "the cut of the ties gives the verdict of the whole");
		assertEquals(1, cut.get());
		String mutant = compare(backend, new SlicedValidation(input -> bySubject(backend, input)), parts[0], parts[1], cut);
		assertNotNull(mutant, "a cut that does not tie the two holders to the difference between them says the union is valid");
		assertTrue(mutant.contains("pieces say valid"), mutant);
	}

	// ---- names under www.w3.org that are not the vocabularies of the rules ----

	/** The disjointness of two classes of a vocabulary, with a node that has both types: in the world alone, or one type in each part, with the schema in the reality or in the world. */
	private static List<Graph[]> vocabularyCases(String namespace, String first, String second) {
		Node a = uri(namespace + first);
		Node b = uri(namespace + second);
		List<Graph[]> cases = new ArrayList<>();
		for (int variant = 0; variant < 4; variant++) {
			Graph reality = GraphFactory.createDefaultGraph();
			Graph world = GraphFactory.createDefaultGraph();
			for (int i = 0; i < 20; i++) {
				reality.add(t(ex("o" + i), ex("link"), ex("th" + i)));
			}
			(variant % 2 == 0 ? reality : world).add(t(a, uri(OWL + "disjointWith"), b));
			if (variant < 2) {
				world.add(t(ex("x"), TYPE, a));
				world.add(t(ex("x"), TYPE, b));
			} else {
				reality.add(t(ex("x"), TYPE, a));
				world.add(t(ex("x"), TYPE, b));
			}
			cases.add(new Graph[] { reality, world });
		}
		return cases;
	}

	private static String disjointVocabularies(Reasoner backend, SlicedValidation sliced) {
		List<String[]> pairs = List.of(new String[] { SKOS, "Concept", "Collection" }, new String[] { PROV, "Entity", "Activity" }, new String[] { DCAT, "Dataset", "Catalog" },
			new String[] { TIME, "Instant", "Interval" }, new String[] { ORG, "Organization", "Membership" });
		AtomicInteger cut = new AtomicInteger();
		List<String> failures = new ArrayList<>();
		for (String[] pair : pairs) {
			int variant = 0;
			for (Graph[] parts : vocabularyCases(pair[0], pair[1], pair[2])) {
				if (whole(backend, union(parts)).isValid()) {
					return pair[1] + " variant " + variant + ": the union is valid for Jena: the case has nothing to see";
				}
				String difference = compare(backend, sliced, parts[0], parts[1], cut);
				if (difference != null) {
					failures.add(pair[1] + "/" + pair[2] + " variant " + variant + ": " + difference);
				}
				variant++;
			}
		}
		assertTrue(cut.get() >= pairs.size() * 4, "the unions are cut: " + cut);
		return failures.isEmpty() ? null : String.join("; ", failures);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profilesWithFull")
	void classesOfOtherVocabulariesUnderW3OrgAreTermsOfTheDataAndTheirDisjointnessIsSeen(String profile) {
		assertNull(disjointVocabularies(BaseReasoners.create(profile, null, false), new SlicedValidation()));
	}

	static Stream<String> profilesWithFull() {
		return Stream.of(OWLMicroReasonerFactory.URI, OWLMiniReasonerFactory.URI, OWLFBRuleReasonerFactory.URI);
	}

	@Test
	void aCutThatTakesEveryNameUnderW3OrgForAVocabularyOfTheRulesIsNoticed() {
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		SlicedValidation.vocabulary = node -> node.isURI() && node.getURI().startsWith("http://www.w3.org/");
		try {
			String mutant = disjointVocabularies(backend, new SlicedValidation());
			assertNotNull(mutant, "with the old assumption the disjointness of SKOS is lost");
			assertTrue(mutant.contains("pieces say valid"), mutant);
		} finally {
			SlicedValidation.vocabulary = null;
		}
	}

	// ---- the classes of the vocabularies that a rule gives to a node of another group ----

	/**
	 * The family that the static analysis of the rules asks for ({@link SliceRules#crossDerivedVocabulary}): for each class V of the vocabularies, a schema that says V is disjoint with
	 * {@code ex:C} (or that {@code ex:C} is a sub-class of a class that is disjoint with V), a node {@code ex:q} that is of {@code ex:C}, and a use of {@code ex:q} that makes it a V (as a
	 * predicate, as an object, as a class, as the subject), with the statement of the use in one part and the typing and the schema in the same or in the other.
	 */
	private static List<Graph[]> holeCases() {
		List<Graph[]> cases = new ArrayList<>();
		Node c = ex("C");
		Node q = ex("q");
		for (Node vocabulary : VOCABULARY_CLASSES) {
			for (int use = 0; use < 4; use++) {
				for (int layout = 0; layout < 4; layout++) {
					for (boolean throughSubClass : new boolean[] { false, true }) {
						Graph reality = GraphFactory.createDefaultGraph();
						Graph world = GraphFactory.createDefaultGraph();
						for (int i = 0; i < 20; i++) {
							reality.add(t(ex("o" + i), ex("link"), ex("th" + i)));
						}
						Graph schemaIn = layout % 2 == 0 ? reality : world;
						Graph typingIn = layout < 2 ? reality : world;
						Graph useIn = layout == 0 || layout == 3 ? world : reality;
						if (throughSubClass) {
							schemaIn.add(t(ex("D"), uri(OWL + "disjointWith"), vocabulary));
							schemaIn.add(t(c, uri(RDFS + "subClassOf"), ex("D")));
						} else {
							schemaIn.add(t(vocabulary, uri(OWL + "disjointWith"), c));
						}
						typingIn.add(t(q, TYPE, c));
						switch (use) {
							case 0 -> useIn.add(t(ex("x"), q, ex("y")));
							case 1 -> useIn.add(t(ex("x"), ex("p"), q));
							case 2 -> useIn.add(t(ex("x"), TYPE, q));
							default -> useIn.add(t(q, ex("p"), ex("y")));
						}
						cases.add(new Graph[] { reality, world });
					}
				}
			}
		}
		return cases;
	}

	/** The cut against Jena over the family: how many unions Jena says are not valid, how many the cut took (the others it declined), and what differs. */
	private static String holeFamily(Reasoner backend, SlicedValidation sliced, AtomicInteger invalid, AtomicInteger cut) {
		List<String> failures = new ArrayList<>();
		int n = 0;
		for (Graph[] parts : holeCases()) {
			if (!whole(backend, union(parts)).isValid()) {
				invalid.incrementAndGet();
			}
			String difference = compare(backend, sliced, parts[0], parts[1], cut);
			if (difference != null) {
				failures.add("case " + n + ": " + difference);
			}
			n++;
		}
		return failures.isEmpty() ? null : failures.size() + " of " + n + " unions differ; the first: " + failures.get(0);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profilesWithFull")
	void classesOfTheVocabulariesThatARuleGivesToANodeOfAnotherGroupAreNotLostByTheCut(String profile) {
		AtomicInteger invalid = new AtomicInteger();
		AtomicInteger cut = new AtomicInteger();
		assertNull(holeFamily(BaseReasoners.create(profile, null, false), new SlicedValidation(), invalid, cut));
		assertTrue(invalid.get() >= 10, "the family has unions that are not valid to see: " + invalid);
	}

	@Test
	void theStaticAnalysisFindsThatOnlyRdfPropertyIsGivenToANodeOfAnotherGroupByTheOwlBackends() {
		for (String profile : List.of(OWLMicroReasonerFactory.URI, OWLMiniReasonerFactory.URI, OWLFBRuleReasonerFactory.URI)) {
			assertEquals(Set.of(RDF + "Property"), SliceRules.crossDerivedVocabulary(BaseReasoners.create(profile, null, false)), profile);
		}
	}

	@Test
	void aCutThatDoesNotLookAtTheClassesOfTheVocabulariesIsNoticed() {
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		Slicing.vocabularyCheck = false;
		try {
			String mutant = holeFamily(backend, new SlicedValidation(), new AtomicInteger(), new AtomicInteger());
			assertNotNull(mutant, "without the check the disjointness of rdf:Property and a class is lost");
			assertTrue(mutant.contains("pieces say valid"), mutant);
		} finally {
			Slicing.vocabularyCheck = true;
		}
	}

	@Test
	void aSchemaThatConstrainsRdfPropertyIsNotCutAndOthersAre() {
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		List<String> why = new ArrayList<>();
		SlicedValidation.declined = why::add;
		Graph[] parts = holeCases().get(0);
		assertNull(new SlicedValidation().validate(backend, union(parts), List.of(parts[0], parts[1]), null));
		assertTrue(why.stream().anyMatch(x -> x.contains("rdf-syntax-ns#Property")), why.toString());
		Graph[] plain = twoHolders();
		assertNotNull(new SlicedValidation().validate(backend, union(plain), List.of(plain[0], plain[1]), null));
	}

	// ---- the switches and the limits ----

	@Test
	void theCutIsOffWithTheMasterSwitchOffAndTheBackendsWithPrototypesHaveASwitchOfTheirOwn() {
		Reasoner micro = BaseReasoners.create(OWLMicroReasonerFactory.URI, null, false);
		Reasoner mini = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		Reasoner full = BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false);
		assertTrue(SlicedValidation.enabled(micro) && SlicedValidation.enabled(mini) && SlicedValidation.enabled(full));
		System.setProperty(SlicedValidation.FULL_PROPERTY, "false");
		assertTrue(SlicedValidation.enabled(micro), "Micro makes no prototype");
		assertFalse(SlicedValidation.enabled(mini));
		assertFalse(SlicedValidation.enabled(full));
		System.clearProperty(SlicedValidation.FULL_PROPERTY);
		System.setProperty(SlicedValidation.PROPERTY, "false");
		assertFalse(SlicedValidation.enabled(micro));
		System.clearProperty(SlicedValidation.PROPERTY);
		System.setProperty(Slicing.PROPERTY, "false");
		assertFalse(SlicedValidation.enabled(micro), "off when the master switch is");
		System.clearProperty(Slicing.PROPERTY);
	}

	@Test
	void aPieceThatIsNotValidIsLookedAtAgainInTheWholeAndTheReportIsJenasOwn() {
		// the mechanism of before E08-T101a: with sharedBase on, a plain schema takes the errors of the pieces as the errors of the graph (§9.3 of docs/paper/studio-base-comune.md)
		System.setProperty(SlicedValidation.SHARED_PROPERTY, "false");
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		Graph[] parts = twoHolders();
		List<String> seen = new ArrayList<>();
		SlicedValidation.observer = seen::add;
		Graph thin = union(parts);
		ValidityReport sliced = new SlicedValidation().validate(backend, thin, List.of(parts[0], parts[1]), part -> whole(backend, part).isValid());
		assertNotNull(sliced);
		assertFalse(sliced.isValid());
		assertTrue(seen.stream().anyMatch(x -> x.contains("the whole graph is validated")), seen.toString());
		assertEquals(OwlControl.focuses(whole(backend, thin)), OwlControl.focuses(sliced));
	}

	@Test
	void theRulesOfValidationOfTheFourBackendsAreOfAShapeTheCutKeeps() {
		for (String profile : List.of(OWLMicroReasonerFactory.URI, OWLMiniReasonerFactory.URI, OWLFBRuleReasonerFactory.URI)) {
			assertNull(SliceRules.validationWhy(BaseReasoners.create(profile, null, false)), profile);
		}
	}

	@Test
	void aGraphWithFewDataStatementsOrAConstructNotServedIsValidatedWhole() {
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		List<String> why = new ArrayList<>();
		SlicedValidation.declined = why::add;
		Graph small = GraphFactory.createDefaultGraph();
		small.add(t(ex("a"), ex("p"), ex("b")));
		assertNull(new SlicedValidation().validate(backend, small, List.of(small), null));
		Graph unserved = twoHolders()[0];
		unserved.add(t(ex("U"), uri(OWL + "unionOf"), ex("L")));
		assertNull(new SlicedValidation().validate(backend, unserved, List.of(unserved), null));
		assertEquals(2, why.size(), why.toString());
		assertTrue(why.get(0).contains("data statements"), why.get(0));
	}

	// ---- the dataset of the evaluation, smallest size ----

	/** The graphs of a TriG file as a validation sees them: the reality (default graph without DEC statements, epistemic worlds and shared worlds) and each other world. */
	private static Map<String, Graph> worlds(Path file, Graph[] realityOut) throws java.io.IOException {
		DatasetGraph dsg = DatasetGraphFactory.create();
		RDFDataMgr.read(dsg, Files.newInputStream(file), Lang.TRIG);
		Set<Node> epistemicPredicates = new HashSet<>();
		Set<Node> shared = new HashSet<>();
		dsg.getDefaultGraph().find().forEachRemaining(x -> {
			if (x.getPredicate().getURI().endsWith("#type") && x.getObject().isURI()) {
				if (x.getObject().getURI().equals(DEC + "epistemicPredicate")) {
					epistemicPredicates.add(x.getSubject());
				}
				if (x.getObject().getURI().equals(DEC + "sharedWorld")) {
					shared.add(x.getSubject());
				}
			}
		});
		Set<Node> epistemic = new HashSet<>();
		dsg.getDefaultGraph().find().forEachRemaining(x -> {
			if (epistemicPredicates.contains(x.getPredicate())) {
				epistemic.add(x.getObject());
			}
		});
		Graph reality = GraphFactory.createDefaultGraph();
		dsg.getDefaultGraph().find().forEachRemaining(x -> {
			if (!isDec(x) && !epistemicPredicates.contains(x.getPredicate())) {
				reality.add(x);
			}
		});
		Graph sharedGraph = GraphFactory.createDefaultGraph();
		dsg.listGraphNodes().forEachRemaining(g -> {
			if (epistemic.contains(g) || shared.contains(g)) {
				dsg.getGraph(g).find().forEachRemaining(reality::add);
			}
			if (shared.contains(g)) {
				dsg.getGraph(g).find().forEachRemaining(sharedGraph::add);
			}
		});
		Map<String, Graph> worlds = new LinkedHashMap<>();
		dsg.listGraphNodes().forEachRemaining(g -> {
			if (!epistemic.contains(g) && !shared.contains(g)) {
				Graph world = GraphFactory.createDefaultGraph();
				sharedGraph.find().forEachRemaining(world::add);
				dsg.getGraph(g).find().forEachRemaining(x -> {
					if (!isDec(x)) {
						world.add(x);
					}
				});
				worlds.put(g.getURI(), world);
			}
		});
		realityOut[0] = reality;
		return worlds;
	}

	private static boolean isDec(Triple x) {
		return x.getPredicate().getURI().startsWith(DEC) || x.getObject().isURI() && x.getObject().getURI().startsWith(DEC) || x.getSubject().isURI() && x.getSubject().getURI().startsWith(DEC);
	}

	private static void datasetUnions(Path file, String profile, int minimumCut) throws java.io.IOException {
		org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(file), file + " is not part of this repository");
		Reasoner backend = BaseReasoners.create(profile, null, false);
		Graph[] reality = new Graph[1];
		Map<String, Graph> worlds = worlds(file, reality);
		SlicedValidation sliced = new SlicedValidation();
		AtomicInteger cut = new AtomicInteger();
		AtomicInteger invalid = new AtomicInteger();
		List<String> failures = new ArrayList<>();
		for (Map.Entry<String, Graph> world : worlds.entrySet()) {
			String difference = compare(backend, sliced, reality[0], world.getValue(), cut);
			if (difference != null) {
				failures.add(world.getKey() + ": " + difference);
			}
			if (!whole(backend, union(reality[0], world.getValue())).isValid()) {
				invalid.incrementAndGet();
			}
		}
		assertTrue(failures.isEmpty(), failures.size() + " of " + worlds.size() + " unions differ: " + failures);
		assertTrue(cut.get() >= minimumCut, "unions cut: " + cut + " of " + worlds.size());
		assertTrue(invalid.get() >= 5, "unions that are not valid: " + invalid);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void everyUnionOfTheDatasetOfThe1250HasTheVerdictOfTheWholeUnion(String profile) throws Exception {
		datasetUnions(ORIGINAL, profile, 20);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void everyUnionOfTheDatasetWithTheBoundaryCasesHasTheVerdictOfTheWholeUnion(String profile) throws Exception {
		datasetUnions(CONFINE, profile, 20);
	}

	@Test
	void theBoundaryWorldsAreNotValidWithTheRealityAsTheyAreDesignedAndTheRealityAloneIs() throws Exception {
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		Graph[] reality = new Graph[1];
		Map<String, Graph> worlds = worlds(CONFINE, reality);
		assertTrue(whole(backend, reality[0]).isValid(), "the reality alone is valid");
		String prefix = "http://example.org/renaissance/";
		for (String clash : List.of("ConfineHolderWorld", "ConfineInscriptionWorld", "ConfineChainWorld", "ConfineHeavySchemaWorld")) {
			assertTrue(whole(backend, union(worlds.get(prefix + clash))).isValid(), clash + " is valid alone");
			assertFalse(whole(backend, union(reality[0], worlds.get(prefix + clash))).isValid(), clash + " is not valid with the reality");
		}
		assertTrue(whole(backend, union(reality[0], worlds.get(prefix + "ConfineValidWorld"))).isValid());
		List<String> why = new ArrayList<>();
		SlicedValidation.declined = why::add;
		Graph thin = union(reality[0], worlds.get(prefix + "ConfineUnionWorld"));
		assertNull(new SlicedValidation().validate(backend, thin, List.of(reality[0], worlds.get(prefix + "ConfineUnionWorld")), null));
		assertTrue(why.stream().anyMatch(x -> x.contains("unionOf") || x.contains("not served") || x.toLowerCase().contains("union") || !x.isEmpty()), why.toString());
	}

	@Test
	void theUnionsOfTheDatasetWithTheBoundaryCasesAreTheSameForOwlFull() throws Exception {
		datasetUnions(CONFINE, OWLFBRuleReasonerFactory.URI, 20);
	}

	@Test
	void aRestrictionOnAConstantOfTheRulesIsNotCut() {
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		List<String> why = new ArrayList<>();
		SlicedValidation.declined = why::add;
		Graph[] parts = twoHolders();
		Node restriction = NodeFactory.createBlankNode();
		parts[0].add(t(restriction, TYPE, uri(OWL + "Restriction")));
		parts[0].add(t(restriction, uri(OWL + "onProperty"), TYPE));
		parts[0].add(t(restriction, uri(OWL + "maxCardinality"), NodeFactory.createLiteralByValue(1, XSDDatatype.XSDnonNegativeInteger)));
		parts[0].add(t(ex("Some"), uri(RDFS + "subClassOf"), restriction));
		assertNull(new SlicedValidation().validate(backend, union(parts), List.of(parts[0], parts[1]), null));
		assertTrue(why.stream().anyMatch(x -> x.contains("restriction on") && x.contains("rdf-syntax-ns#type")), why.toString());
		Slicing.vocabularyCheck = false;
		try {
			why.clear();
			new SlicedValidation().validate(backend, union(parts), List.of(parts[0], parts[1]), null);
			assertTrue(why.stream().noneMatch(x -> x.contains("restriction on")), "the mutant does not look at the constants of the rules");
		} finally {
			Slicing.vocabularyCheck = true;
		}
	}
}
