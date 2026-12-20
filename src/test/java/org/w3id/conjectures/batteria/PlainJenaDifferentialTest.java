/*
 * SPDX-License-Identifier: MIT
 * PlainJenaDifferentialTest.java - without dec: statements the dataset answers exactly as Jena does with the same reasoner.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.apache.jena.graph.Node;
import org.apache.jena.query.Dataset;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.Query;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.QuerySolution;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.query.ResultSet;
import org.apache.jena.query.Syntax;
import org.apache.jena.rdf.model.InfModel;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.core.Quad;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3id.conjectures.DecDataset;

/**
 * Guarantee "nessuna differenza da Fuseki senza dec" (user, PM-68-26, realised on 2026-11-27): when no statement
 * has a term in the DEC namespace, the dataset is a Fuseki with the same reasoner as an inference model on the default
 * graph and the named graphs as they are. The reference here is Jena itself: a general dataset whose default model is
 * {@code ModelFactory.createInfModel(reasoner, default graph)} and whose named graphs are the stored ones. Zero
 * differences are allowed, in the answers of sixteen kinds of query, in the listing of the graphs and in the quads.
 *
 * <p>The datasets are chosen where the old differences were found (triple terms, reifications, the empty dataset, shapes
 * and axioms in graphs that no statement cites, names used as resources) and where plain data could be mistaken for DEC.
 * Two reasoners: RDFS and OWL Full. Blank node labels are masked: only their position in the answer counts.
 */
class PlainJenaDifferentialTest {
	private static final String PFX = "PREFIX : <urn:example:>\nPREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>\n"
		+ "PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\nPREFIX owl: <http://www.w3.org/2002/07/owl#>\n"
		+ "PREFIX xsd: <http://www.w3.org/2001/XMLSchema#>\nPREFIX dec: <http://w3id.org/conjectures/>\n";
	private static final String TURTLE_PREFIXES = "@prefix : <urn:example:> .\n@prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .\n"
		+ "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
		+ "@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .\n@prefix sh: <http://www.w3.org/ns/shacl#> .\n@prefix dec: <http://w3id.org/conjectures/> .\n";

	/** The queries of the comparison, by name. */
	private static final String[][] QUERIES = {
		{ "SELECT", "SELECT ?s ?p ?o WHERE { ?s ?p ?o }" },
		{ "SELECT-GRAPH", "SELECT ?g ?s ?p ?o WHERE { GRAPH ?g { ?s ?p ?o } }" },
		{ "SELECT-GRAPHS", "SELECT DISTINCT ?g WHERE { GRAPH ?g { } }" },
		{ "SELECT-GRAPHS-with-content", "SELECT DISTINCT ?g WHERE { GRAPH ?g { ?s ?p ?o } }" },
		{ "SELECT-count", "SELECT (COUNT(*) AS ?n) WHERE { ?s ?p ?o }" },
		{ "SELECT-type", "SELECT ?s ?t WHERE { ?s a ?t }" },
		{ "SELECT-star", "SELECT ?s ?p ?o ?s1 ?p1 ?o1 WHERE { { ?s ?p ?o } UNION { ?s ?p << ?s1 ?p1 ?o1 >> } }" },
		{ "SELECT-reification", "SELECT ?st ?s ?p ?o WHERE { ?st rdf:subject ?s ; rdf:predicate ?p ; rdf:object ?o }" },
		{ "ASK-any", "ASK { ?s ?p ?o }" },
		{ "ASK-graph", "ASK { GRAPH ?g { ?s ?p ?o } }" },
		{ "ASK-version", "ASK { ?s dec:buildVersion ?v }" },
		{ "ASK-cognitive", "ASK { ?s dec:cognitiveWorld ?v }" },
		{ "CONSTRUCT", "CONSTRUCT { ?s ?p ?o } WHERE { ?s ?p ?o }" },
		{ "CONSTRUCT-GRAPH", "CONSTRUCT { ?s ?p ?o } WHERE { GRAPH ?g { ?s ?p ?o } }" },
		{ "CONSTRUCT-WHERE", "CONSTRUCT WHERE { ?s ?p ?o }" },
		{ "DESCRIBE", "DESCRIBE :a" } };

	/** The datasets of the comparison, by name; TriG without a DEC term. The first is empty. */
	private static final Map<String, String> DATA = new LinkedHashMap<>();
	static {
		DATA.put("empty", "");
		DATA.put("default-only", ":a a :C . :C rdfs:subClassOf :D . :a :name \"A\" . :a :n 3 .");
		DATA.put("named-graph-never-cited", ":a a :C . :C rdfs:subClassOf :D . :g1 { :x a :C . :x :p :y . } :g2 { :z a :D }");
		DATA.put("only-a-named-graph", ":g1 { :x a :C . :C rdfs:subClassOf :D }");
		DATA.put("axioms-in-a-named-graph", ":a a :C . :g1 { :C rdfs:subClassOf :D . :x a :C . :p rdfs:domain :Dom . :x :p :y }");
		DATA.put("triple-term", ":a :says << :b :p :c >> . << :b :p :c >> :cert :high . :g1 { :x :says << :y :q :z >> }");
		DATA.put("annotation", ":b :p :c {| :since 2020 |} . :C rdfs:subClassOf :D . :b a :C .");
		DATA.put("reification", ":st a rdf:Statement ; rdf:subject :b ; rdf:predicate :p ; rdf:object :c . :a :says :st . "
			+ ":g1 { :st2 a rdf:Statement ; rdf:subject :y ; rdf:predicate :q ; rdf:object :z . :x :says :st2 }");
		DATA.put("reification-blank", ":a :says [ a rdf:Statement ; rdf:subject :b ; rdf:predicate :p ; rdf:object :c ] . :b :p :c .");
		DATA.put("rdfs-axioms", ":p rdfs:domain :Dom ; rdfs:range :Rng ; rdfs:subPropertyOf :q . :x :p :y . :Dom rdfs:subClassOf :Top . :g1 { :u :p :v }");
		DATA.put("owl-axioms", ":Person a owl:Class . :hasChild owl:inverseOf :hasParent . :anc a owl:TransitiveProperty . :a :anc :b . :b :anc :c . "
			+ ":a :hasChild :k . :f a owl:FunctionalProperty . :a :f :v1, :v2 . :a owl:sameAs :a2 . :a2 a :Person . :Person owl:disjointWith :Thing2 . "
			+ ":g1 { :a :anc :b . :b :anc :c }");
		DATA.put("owl-restriction", ":R a owl:Restriction ; owl:onProperty :p ; owl:someValuesFrom :C . :x :p :y . :y a :C . :Cl owl:equivalentClass :R . :g9 { :x a :Cl }");
		DATA.put("blank-nodes-and-lists", ":a :l ( :b :c :d ) . _:n :p _:m . _:m a :C . :C rdfs:subClassOf :D . :g1 { _:q :p ( 1 2 ) }");
		DATA.put("names-used-as-resources", ":a :knows :g1 . :g1 :label \"world\" . :g1 { :x a :C . :C rdfs:subClassOf :D } :C rdfs:subClassOf :D .");
		DATA.put("rdf-vocabulary", "rdf:type rdf:type rdf:Property . :a a rdfs:Class . :a rdfs:label \"x\"@it .");
		DATA.put("range-on-triple-term", ":says rdfs:range :Stmt ; rdfs:domain :Agent . :a :says << :b :p :c >> .");
		DATA.put("subproperty-on-triple-term", ":says rdfs:subPropertyOf :asserts . :a :says << :b :p :c >> . :C rdfs:subClassOf :D . :x a :C .");
		DATA.put("triple-term-as-subject", ":p rdfs:domain :Dom . << :x :p :y >> :cert :high . :cert rdfs:domain :Rated .");
		DATA.put("annotation-with-range", ":cert rdfs:range :Level . :b :p :c {| :cert :high |} .");
		DATA.put("triple-term-in-a-named-graph", ":says rdfs:range :Stmt . :g1 { :a :says << :b :p :c >> . :C rdfs:subClassOf :D . :x a :C }");
		DATA.put("owl-inconsistent", ":A owl:disjointWith :B . :x a :A, :B . :f a owl:FunctionalProperty . :y :f 1, 2 .");
		DATA.put("trivial-statements", ":a owl:sameAs :a . :a a owl:Thing . :a a rdfs:Resource . :C rdfs:subClassOf :C . :x a :C . owl:Thing a owl:Class .");
		DATA.put("shapes-in-the-default-graph", ":S a sh:NodeShape ; sh:targetClass :C ; sh:property [ sh:path :name ; sh:minCount 1 ] . :x a :C .");
		DATA.put("shapes-in-a-named-graph-never-cited", ":g1 { :S a sh:NodeShape ; sh:targetClass :C ; sh:property [ sh:path :name ; sh:minCount 1 ] . :x a :C }");
		DATA.put("ontology", ":O a owl:Ontology ; owl:imports :O2 . :C a owl:Class . :x a :C .");
		DATA.put("name-equal-to-a-resource", ":g1 a :Thing . :a :p :g1 . :g1 { :g1 :p :a . :a a :C } :C rdfs:subClassOf :D . :p rdfs:range :R .");
		DATA.put("same-as-across-graphs", ":a owl:sameAs :b . :a :p 1 . :g1 { :b :p 2 }");
		DATA.put("literals", ":a :n 3 ; :s \"x\"@en ; :d \"2020-01-01\"^^xsd:date . :n rdfs:range xsd:integer .");
	}

	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	/** The pairs of a dataset and a reasoner. */
	static Stream<Arguments> cases() {
		List<Arguments> cases = new ArrayList<>();
		for (String name : DATA.keySet()) {
			for (String reasoner : new String[] { "RDFS", "OWLFull" }) {
				cases.add(Arguments.of(name, reasoner));
			}
		}
		return cases.stream();
	}

	private static Reasoner reasoner(String name) {
		return name.equals("RDFS") ? ReasonerRegistry.getRDFSReasoner() : ReasonerRegistry.getOWLReasoner();
	}

	/** Loads the quads of a TriG text, in a write transaction when the dataset has them. */
	private static void load(DatasetGraph target, String trig) {
		DatasetGraph parsed = DatasetGraphFactory.create();
		RDFParser.fromString(TURTLE_PREFIXES + trig).lang(Lang.TRIG).parse(parsed);
		List<Quad> quads = new ArrayList<>();
		parsed.find().forEachRemaining(quads::add);
		target.begin(ReadWrite.WRITE);
		try {
			quads.forEach(target::add);
			target.commit();
		} finally {
			target.end();
		}
	}

	/** Masks the labels of the blank nodes and the name of the default graph, which differ by implementation. */
	private static String normal(String text) {
		return text.replace("urn:x-arq:DefaultGraphNode", "urn:x-arq:DefaultGraph").replaceAll("_:[A-Za-z0-9\\-]+", "_:b");
	}

	private static Set<String> nodes(Iterator<Node> it) {
		Set<String> names = new TreeSet<>();
		it.forEachRemaining(n -> names.add(n.toString()));
		return names;
	}

	private static Set<String> quads(Iterator<Quad> it) {
		List<String> rows = new ArrayList<>();
		it.forEachRemaining(q -> rows.add(normal(q.toString())));
		Collections.sort(rows);
		return new LinkedHashSet<>(rows);
	}

	/** Runs a query of any form and returns its rows, sorted. */
	private static Set<String> run(String text, DatasetGraph dataset) {
		Dataset wrapped = DatasetFactory.wrap(dataset);
		Query query = QueryFactory.create(PFX + text, Syntax.syntaxARQ);
		List<String> rows = new ArrayList<>();
		try (QueryExecution execution = QueryExecutionFactory.create(query, wrapped)) {
			if (query.isSelectType()) {
				ResultSet results = execution.execSelect();
				while (results.hasNext()) {
					QuerySolution solution = results.next();
					StringBuilder row = new StringBuilder();
					for (Iterator<String> names = solution.varNames(); names.hasNext();) {
						String name = names.next();
						row.append(name).append('=').append(normal(String.valueOf(solution.get(name)))).append(' ');
					}
					rows.add(row.toString().trim());
				}
			} else if (query.isAskType()) {
				rows.add("ask=" + execution.execAsk());
			} else {
				Model model = query.isConstructType() ? execution.execConstruct() : execution.execDescribe();
				model.listStatements().forEach(statement -> rows.add(normal(statement.asTriple().toString())));
			}
		}
		Collections.sort(rows);
		return new LinkedHashSet<>(rows);
	}

	/** The reference: Jena with the reasoner as an inference model on the default graph, and the named graphs as they are. */
	private static DatasetGraph reference(Reasoner reasoner, DatasetGraph stored) {
		InfModel inference = ModelFactory.createInfModel(reasoner, ModelFactory.createModelForGraph(stored.getDefaultGraph()));
		Dataset dataset = DatasetFactory.createGeneral();
		dataset.setDefaultModel(inference);
		DatasetGraph reference = dataset.asDatasetGraph();
		for (Iterator<Node> graphs = stored.listGraphNodes(); graphs.hasNext();) {
			Node name = graphs.next();
			reference.addGraph(name, stored.getGraph(name));
		}
		return reference;
	}

	private static void compare(List<String> differences, String what, Supplier<Set<String>> dec, Supplier<Set<String>> jena) {
		Set<String> decRows;
		Set<String> jenaRows;
		try {
			decRows = dec.get();
			jenaRows = jena.get();
		} catch (RuntimeException e) {
			differences.add(what + ": error " + e);
			return;
		}
		Set<String> onlyDec = new TreeSet<>(decRows);
		onlyDec.removeAll(jenaRows);
		Set<String> onlyJena = new TreeSet<>(jenaRows);
		onlyJena.removeAll(decRows);
		if (!onlyDec.isEmpty() || !onlyJena.isEmpty()) {
			differences.add(what + ": only in dec " + onlyDec + ", only in Jena " + onlyJena);
		}
	}

	/** The differences between the answers of the dataset on some data and those of Jena with the same reasoner, empty if there are none. */
	private static List<String> differences(String data, String reasonerName) {
		return differences(data, reasonerName, new DecDataset(null, false, false, 60000, reasoner(reasonerName), "0"));
	}

	/**
	 * The same, for a dataset the caller opened (with another value of {@code dec:useCounterparts}, for example).
	 *
	 * @param data the TriG text, without a term of dec
	 * @param reasonerName {@code RDFS} or {@code OWLFull}, the reasoner of the reference, which must be the dataset's
	 * @param dec the empty dataset under test
	 * @return the differences, empty if there are none
	 */
	static List<String> differences(String data, String reasonerName, DecDataset dec) {
		DatasetGraph stored = DatasetGraphFactory.create();
		load(dec, data);
		load(stored, data);
		DatasetGraph jena = reference(reasoner(reasonerName), stored);
		List<String> differences = new ArrayList<>();
		compare(differences, "listGraphNodes", () -> nodes(dec.listGraphNodes()), () -> nodes(jena.listGraphNodes()));
		compare(differences, "find(default graph)", () -> quads(dec.find(Quad.defaultGraphIRI, Node.ANY, Node.ANY, Node.ANY)),
			() -> quads(jena.find(Quad.defaultGraphIRI, Node.ANY, Node.ANY, Node.ANY)));
		compare(differences, "findNG", () -> quads(dec.findNG(Node.ANY, Node.ANY, Node.ANY, Node.ANY)), () -> quads(jena.findNG(Node.ANY, Node.ANY, Node.ANY, Node.ANY)));
		for (String[] query : QUERIES) {
			compare(differences, query[0], () -> run(query[1], dec), () -> run(query[1], jena));
		}
		return differences;
	}

	/** Every answer of the dataset equals that of Jena with the same reasoner: zero differences. */
	@ParameterizedTest(name = "{0} with {1}")
	@MethodSource("cases")
	void theAnswersAreThoseOfJena(String name, String reasonerName) {
		List<String> differences = differences(DATA.get(name), reasonerName);
		assertTrue(differences.isEmpty(), name + " with " + reasonerName + ": " + differences.size() + " difference(s): " + String.join("; ", differences));
	}

	/** The comparison is sensitive: data that call dec: do differ from Jena (the version triples, the vocabulary), so zero above means something. */
	@ParameterizedTest
	@MethodSource("reasoners")
	void dataThatCallDecDoDifferFromJena(String reasonerName) {
		List<String> differences = differences(":knows a dec:epistemicPredicate . :Alice :knows :g . :g { :x a :C }", reasonerName);
		assertTrue(differences.stream().anyMatch(d -> d.startsWith("ASK-version")), "the version triples are a difference: " + differences);
		assertTrue(differences.size() >= 3, differences.toString());
	}

	/** The empty dataset answers with the axioms of the reasoner, as an inference model over an empty graph does; the storage stays empty. */
	@ParameterizedTest
	@MethodSource("reasoners")
	void theEmptyDatasetAnswersWithTheAxiomsOfTheReasoner(String reasonerName) {
		DecDataset dec = new DecDataset(null, false, false, 60000, reasoner(reasonerName), "0");
		DatasetGraph jena = reference(reasoner(reasonerName), DatasetGraphFactory.create());
		Set<String> axioms = quads(jena.find(Quad.defaultGraphIRI, Node.ANY, Node.ANY, Node.ANY));
		assertTrue(axioms.size() > 10, "the reasoner has axioms: " + axioms.size());
		assertEquals(axioms, quads(dec.find(Quad.defaultGraphIRI, Node.ANY, Node.ANY, Node.ANY)));
		assertTrue(dec.getDatasetGraph().isEmpty(), "nothing is stored");
		assertEquals(Set.of(), nodes(dec.listGraphNodes()), "no graph");
	}

	static Stream<String> reasoners() {
		return Stream.of("RDFS", "OWLFull");
	}

	/** A triple term that is data, not a citation, is given to the reasoner: the subproperty derives a statement about the term, with or without dec: elsewhere. */
	@ParameterizedTest
	@MethodSource("reasoners")
	void aTripleTermThatIsDataIsGivenToTheReasoner(String reasonerName) {
		DecDataset dec = new DecDataset(null, false, false, 60000, reasoner(reasonerName), "0");
		load(dec, ":says rdfs:subPropertyOf :asserts . :a :says << :b :p :c >> .");
		assertTrue(run("ASK { :a :asserts << :b :p :c >> }", dec).contains("ask=true"), "derived for the triple term");
		// the same with a dec: statement in the data: the triple term is still data, so the derivation holds
		DecDataset withDec = new DecDataset(null, false, false, 60000, reasoner(reasonerName), "0");
		load(withDec, ":says rdfs:subPropertyOf :asserts . :a :says << :b :p :c >> . :knows a dec:epistemicPredicate .");
		assertTrue(run("ASK { :a :asserts << :b :p :c >> }", withDec).contains("ask=true"), "derived for the triple term, with dec: in the data");
	}

	/** Forms in a named graph that no statement cites are plain data: no report, no report graph, nothing in the default graph. */
	@ParameterizedTest
	@MethodSource("reasoners")
	void aShapeInAGraphThatIsNeverCitedGivesNoReport(String reasonerName) {
		DecDataset dec = new DecDataset(null, false, false, 60000, reasoner(reasonerName), "0");
		load(dec, DATA.get("shapes-in-a-named-graph-never-cited"));
		assertEquals(Set.of(), run("SELECT ?g WHERE { GRAPH ?g { ?s ?p ?o } FILTER (?g = dec:validationReport) }", dec), "no report graph");
		assertEquals(Set.of("ask=false"), run("ASK { ?s <http://www.w3.org/ns/shacl#conforms> ?c }", dec));
	}
}
