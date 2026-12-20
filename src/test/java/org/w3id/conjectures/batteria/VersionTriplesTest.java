/*
 * SPDX-License-Identifier: MIT
 * VersionTriplesTest.java - the automatic version triples of the answer.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3id.conjectures.DecDataset;

/**
 * An answer to data that call dec: (some statement has a term in the DEC namespace) carries in the default graph one
 * blank node with {@code dec:buildVersion "2.0.N"} and {@code dec:buildTime "..."}, plain literals; they are never
 * stored, never fed to the inference, never in the graphs of the worlds; an empty dataset, and data that do not call dec:,
 * have none. Plain tests through the public interface of {@link DecDataset}.
 */
class VersionTriplesTest {
	private static final String DEC = "http://w3id.org/conjectures/";
	private static final Node BUILD_VERSION = NodeFactory.createURI(DEC + "buildVersion");
	private static final Node BUILD_TIME = NodeFactory.createURI(DEC + "buildTime");

	private static final String DATA = """
		:knows a dec:epistemicPredicate . :supposes a dec:conjecturalPredicate .
		:Cane rdfs:subClassOf :Animale . :x a :Cane . :a :p :b .
		:Alice :knows :E . :Bob :supposes :C . :S a dec:sharedWorld .
		GRAPH :E { :e :p :v } GRAPH :C { :c :p :v } GRAPH :S { :s :p :v }
		""";

	private static DecDataset dataset(Profile profile, String data) {
		DecDataset d = new DecDataset(null, false, false, 60000, profile.newReasoner(), "0");
		if (data != null) {
			update(d, "INSERT DATA {\n" + data + "}");
		}
		return d;
	}

	private static void update(DecDataset d, String update) {
		UpdateExec.dataset(d).update(UpdateFactory.create(Harness.PREFIXES + update)).execute();
	}

	private static boolean ask(DecDataset d, String pattern) {
		try (QueryExecution qx = QueryExecutionFactory.create(QueryFactory.create(Harness.PREFIXES + "ASK { " + pattern + " }"), DatasetFactory.wrap(d))) {
			return qx.execAsk();
		}
	}

	private static List<Triple> inDefault(DecDataset d, Node predicate) {
		return d.getDefaultGraph().find(Node.ANY, predicate, Node.ANY).toList();
	}

	private static Set<Triple> defaultGraph(DecDataset d) {
		return new HashSet<>(d.getDefaultGraph().find().toList());
	}

	/** Asserts that the default graph of the answer is exactly the closure of the empty graph under the reasoner of the profile: its axioms. */
	private static void assertOnlyTheAxioms(DecDataset d, Profile profile, String message) {
		Graph answer = GraphFactory.createDefaultGraph();
		d.getDefaultGraph().find().forEachRemaining(answer::add);
		Graph axioms = GraphFactory.createDefaultGraph();
		profile.newReasoner().bind(GraphFactory.createDefaultGraph()).find().forEachRemaining(axioms::add);
		assertTrue(answer.isIsomorphicWith(axioms), message);
	}

	/** One buildVersion and one buildTime, on the same blank node, plain non-empty literals; the version starts with 2.0. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void aQueryOnDataCarriesOneVersionAndOneTimeOnTheSameBlankNode(Profile profile) {
		DecDataset d = dataset(profile, DATA);
		List<Triple> versions = inDefault(d, BUILD_VERSION);
		List<Triple> times = inDefault(d, BUILD_TIME);
		assertEquals(1, versions.size(), "exactly one dec:buildVersion");
		assertEquals(1, times.size(), "exactly one dec:buildTime");
		Triple version = versions.get(0);
		Triple time = times.get(0);
		assertTrue(version.getSubject().isBlank(), "the subject is a blank node");
		assertEquals(version.getSubject(), time.getSubject(), "both on the same subject");
		for (Triple t : List.of(version, time)) {
			Node o = t.getObject();
			assertTrue(o.isLiteral(), "the object is a literal");
			assertEquals("http://www.w3.org/2001/XMLSchema#string", o.getLiteralDatatypeURI(), "plain (xsd:string) literal");
			assertEquals("", o.getLiteralLanguage(), "no language tag");
			assertFalse(o.getLiteralLexicalForm().isBlank(), "not empty");
		}
		assertTrue(version.getObject().getLiteralLexicalForm().startsWith("2.0."), "version starts with 2.0.: " + version.getObject());
		assertTrue(version.getObject().getLiteralLexicalForm().matches("2\\.0\\..+"), "a build number follows 2.0.");
	}

	/** The same through SPARQL: one row, both values, simple literals. */
	@Test
	void sparqlSeesTheSameTriples() {
		DecDataset d = dataset(Profile.IR, DATA);
		try (QueryExecution qx = QueryExecutionFactory.create(QueryFactory.create(Harness.PREFIXES
				+ "SELECT ?b ?v ?t WHERE { ?b dec:buildVersion ?v ; dec:buildTime ?t . FILTER(isBlank(?b) && datatype(?v) = xsd:string && datatype(?t) = xsd:string && STRSTARTS(?v, '2.0.') && STRLEN(?t) > 0) }"),
				DatasetFactory.wrap(d))) {
			int rows = 0;
			for (var rs = qx.execSelect(); rs.hasNext(); rs.next()) {
				rows++;
			}
			assertEquals(1, rows);
		}
	}

	/** The triples are not in the storage (the declared data), only in the answer. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void theTriplesAreNotInTheStorage(Profile profile) {
		DecDataset d = dataset(profile, DATA);
		assertEquals(1, inDefault(d, BUILD_VERSION).size(), "in the answer");
		Iterator<Quad> stored = d.getDatasetGraph().find();
		while (stored.hasNext()) {
			Quad q = stored.next();
			assertNotEquals(BUILD_VERSION, q.getPredicate(), "dec:buildVersion in the storage: " + q);
			assertNotEquals(BUILD_TIME, q.getPredicate(), "dec:buildTime in the storage: " + q);
		}
		assertFalse(d.getDatasetGraph().contains(Node.ANY, Node.ANY, BUILD_VERSION, Node.ANY));
		assertFalse(d.getDatasetGraph().contains(Node.ANY, Node.ANY, BUILD_TIME, Node.ANY));
	}

	/** They do not feed the inference: a domain, a range and a super-property declared on them derive nothing. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void theTriplesDoNotFeedTheInference(Profile profile) {
		DecDataset d = dataset(profile, """
			dec:buildVersion rdfs:domain :Versioned ; rdfs:subPropertyOf :tag .
			dec:buildTime rdfs:domain :Timed ; rdfs:range :TimeValue ; rdfs:subPropertyOf :tag .
			""");
		assertEquals(1, inDefault(d, BUILD_VERSION).size(), "the triples are in the answer");
		assertFalse(ask(d, "?s a :Versioned"), "no domain consequence for buildVersion");
		assertFalse(ask(d, "?s a :Timed"), "no domain consequence for buildTime");
		assertFalse(ask(d, "?s a :TimeValue"), "no range consequence");
		assertFalse(ask(d, "?s :tag ?o"), "no super-property consequence");
	}

	/** They are only in the default graph: no graph of a world has them, and dec:validationReport neither. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void theNamedGraphsOfTheWorldsDoNotHaveThem(Profile profile) {
		DecDataset d = dataset(profile, DATA);
		assertEquals(1, inDefault(d, BUILD_VERSION).size());
		int graphs = 0;
		for (Iterator<Node> it = d.listGraphNodes(); it.hasNext();) {
			Node name = it.next();
			graphs++;
			assertTrue(d.getGraph(name).find(Node.ANY, BUILD_VERSION, Node.ANY).toList().isEmpty(), "buildVersion in " + name);
			assertTrue(d.getGraph(name).find(Node.ANY, BUILD_TIME, Node.ANY).toList().isEmpty(), "buildTime in " + name);
		}
		assertTrue(graphs >= 3, "the worlds are there: " + graphs);
		Iterator<Quad> all = d.find(Node.ANY, Node.ANY, BUILD_VERSION, Node.ANY);
		while (all.hasNext()) {
			Quad q = all.next();
			assertTrue(Quad.isDefaultGraph(q.getGraph()) || q.getGraph() == null, "buildVersion outside the default graph: " + q);
		}
		assertFalse(ask(d, "GRAPH ?g { ?s dec:buildVersion ?v }"), "SPARQL: not in a named graph");
		assertFalse(ask(d, "GRAPH ?g { ?s dec:buildTime ?t }"), "SPARQL: not in a named graph");
		assertTrue(ask(d, "?s dec:buildVersion ?v"), "SPARQL: in the default graph");
	}

	/** An empty dataset has no version triples, for any backend; its answer is the axioms of the reasoner and nothing else. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void anEmptyDatasetHasNoVersionTriples(Profile profile) {
		DecDataset d = dataset(profile, null);
		assertTrue(inDefault(d, BUILD_VERSION).isEmpty());
		assertTrue(inDefault(d, BUILD_TIME).isEmpty());
		assertFalse(ask(d, "?s dec:buildVersion ?v"));
		assertFalse(ask(d, "?s dec:buildTime ?t"));
		assertOnlyTheAxioms(d, profile, "the answer of an empty dataset is the axioms of the reasoner");
	}

	/** A deletion that leaves data keeps the triples; CLEAR ALL removes them, empties the storage and leaves the axioms of the reasoner. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void afterDeletionsAndClear(Profile profile) {
		DecDataset d = dataset(profile, DATA);
		update(d, "DELETE DATA { :a :p :b }");
		assertTrue(ask(d, ":x a :Cane"), "data are left");
		assertEquals(1, inDefault(d, BUILD_VERSION).size(), "version after a deletion that leaves data");
		assertEquals(1, inDefault(d, BUILD_TIME).size(), "time after a deletion that leaves data");
		update(d, "CLEAR ALL");
		assertTrue(inDefault(d, BUILD_VERSION).isEmpty(), "no version after CLEAR ALL");
		assertTrue(inDefault(d, BUILD_TIME).isEmpty(), "no time after CLEAR ALL");
		assertOnlyTheAxioms(d, profile, "after CLEAR ALL the answer is the axioms of the reasoner");
		assertTrue(d.getDatasetGraph().isEmpty(), "the storage is empty");
		update(d, "INSERT DATA { :n :p :m . :knows a dec:epistemicPredicate }");
		assertEquals(1, inDefault(d, BUILD_VERSION).size(), "back after new data that call dec:");
	}

	/** Deleting the last triples empties the storage; the answer is then that of an empty dataset: the axioms, no version triples. */
	@Test
	void deletingTheLastTriplesEmptiesTheAnswer() {
		DecDataset d = dataset(Profile.IR, ":a :p :b . :a dec:note :c .");
		assertEquals(1, inDefault(d, BUILD_VERSION).size());
		update(d, "DELETE DATA { :a :p :b . :a dec:note :c }");
		assertTrue(d.getDatasetGraph().isEmpty(), "the storage is empty");
		assertTrue(inDefault(d, BUILD_VERSION).isEmpty());
		assertOnlyTheAxioms(d, Profile.IR, "the answer is the axioms of the reasoner");
	}

	/** Data without any term in the DEC namespace get no version triples: the answer is that of a plain reasoner, for any backend. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void dataThatDoNotCallDecHaveNoVersionTriples(Profile profile) {
		DecDataset d = dataset(profile, ":Cane rdfs:subClassOf :Animale . :x a :Cane . GRAPH :E { :e :p :v } GRAPH :F { :Alice :knows :E }");
		assertTrue(inDefault(d, BUILD_VERSION).isEmpty(), "no dec:buildVersion");
		assertTrue(inDefault(d, BUILD_TIME).isEmpty(), "no dec:buildTime");
		assertFalse(ask(d, "?s dec:buildVersion ?v"));
		assertFalse(ask(d, "?s dec:buildTime ?t"));
		assertTrue(ask(d, ":x a :Cane"), "the data are there");
	}

	/** One term in the DEC namespace, in the subject, the predicate or the object, of the default graph or of a named graph, brings the version triples. */
	@ParameterizedTest
	@ValueSource(strings = {
		"dec:thing :p :v .",
		":s dec:p :v .",
		":s :p dec:thing .",
		"GRAPH :G { dec:thing :p :v }",
		"GRAPH :G { :s dec:p :v }",
		"GRAPH :G { :s :p dec:thing }",
		":x a :Cane . :Alice :knows :E . :knows a dec:epistemicPredicate ." })
	void aTermInTheDecNamespaceBringsTheVersionTriples(String data) {
		DecDataset d = dataset(Profile.IR, data);
		assertEquals(1, inDefault(d, BUILD_VERSION).size(), "one dec:buildVersion for: " + data);
		assertEquals(1, inDefault(d, BUILD_TIME).size(), "one dec:buildTime for: " + data);
	}

	/** The version triples follow the data: data that stop calling dec: lose them, data that start calling it get them. */
	@Test
	void theVersionTriplesFollowTheDecTermsOfTheData() {
		DecDataset d = dataset(Profile.IR, ":x a :Cane .");
		assertTrue(inDefault(d, BUILD_VERSION).isEmpty(), "plain data");
		update(d, "INSERT DATA { :knows a dec:epistemicPredicate }");
		assertEquals(1, inDefault(d, BUILD_VERSION).size(), "after the first dec: triple");
		update(d, "DELETE DATA { :knows a dec:epistemicPredicate }");
		assertTrue(inDefault(d, BUILD_VERSION).isEmpty(), "after the last dec: triple is deleted");
		assertTrue(ask(d, ":x a :Cane"), "the data stay");
	}

	/** The answer is a function of the declared data alone: two evaluations, on the same or on equal datasets, are identical. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void theAnswerIsAFunctionOfTheDeclaredDataOnly(Profile profile) {
		DecDataset first = dataset(profile, DATA);
		DecDataset second = dataset(profile, DATA);
		Set<Triple> a = defaultGraph(first);
		assertEquals(a, defaultGraph(first), "re-reading the same dataset");
		assertEquals(a, defaultGraph(second), "a second dataset with the same data, same blank node label");
		update(first, "INSERT DATA { :zz :p :yy }");
		update(first, "DELETE DATA { :zz :p :yy }");
		assertEquals(a, defaultGraph(first), "after a change and its undoing");
		for (Node name : List.copyOf(iterate(first.listGraphNodes()))) {
			assertEquals(new HashSet<>(first.getGraph(name).find().toList()), new HashSet<>(second.getGraph(name).find().toList()), "world " + name);
		}
	}

	private static List<Node> iterate(Iterator<Node> it) {
		java.util.ArrayList<Node> list = new java.util.ArrayList<>();
		it.forEachRemaining(list::add);
		return list;
	}
}
