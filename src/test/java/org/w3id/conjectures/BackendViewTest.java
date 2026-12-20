/*
 * SPDX-License-Identifier: MIT
 * BackendViewTest.java - the content that the backend reads for the validity of a union: which statements are left out, and that the unions that differ only in them are one.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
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
import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * {@link BackendView}: the predicates that are inert (cognitive, and named by no statement that reaches the backend), what the view leaves out of a graph and what it keeps (a literal object,
 * a statement of another predicate), the data that forbid the projection, and the unions asked of the backend in an evaluation with the projection, without it and with its check ({@code verify}):
 * the same answers, fewer unions. The answers are compared on many more datasets, for the five reasoners, by {@code SharedCounterpartsDifferentialTest}, and on the files of the cases 2.0 by
 * {@code SharedCounterpartsCasi20Test}.
 */
class BackendViewTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String PREFIXES = """
		@prefix : <http://example.org/> .
		@prefix dec: <http://w3id.org/conjectures/> .
		@prefix owl: <http://www.w3.org/2002/07/owl#> .
		@prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
		@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
		""";
	private static final Node BELIEVES = NodeFactory.createURI("http://example.org/believes");
	private static final Node KNOWS = NodeFactory.createURI("http://example.org/knows");

	@AfterEach
	void clear() {
		System.clearProperty(BackendView.PROPERTY);
	}

	private static DatasetGraph parse(String trig) {
		DatasetGraph dataset = DatasetGraphFactory.create();
		RDFParser.create().source(new StringReader(PREFIXES + trig)).lang(Lang.TRIG).parse(dataset);
		return dataset;
	}

	/** The view of the data: the reality is the default graph, the worlds are the named graphs. */
	private static BackendView viewOf(String trig, BackendView.Mode mode) {
		DatasetGraph dataset = parse(":believes a dec:doxasticPredicate . :knows a dec:epistemicPredicate .\n" + trig);
		Graph reality = dataset.getDefaultGraph();
		List<Graph> named = new java.util.ArrayList<>();
		dataset.listGraphNodes().forEachRemaining(g -> named.add(dataset.getGraph(g)));
		return BackendView.of(mode, Declarations.read(reality), reality, named);
	}

	@Test
	void aCognitivePredicateThatNoStatementNamesIsInert() {
		BackendView view = viewOf(":a :believes :W . :W { :x :p :y }", BackendView.Mode.ON);
		assertTrue(view.active());
		assertEquals(Set.of(BELIEVES, KNOWS), view.inertPredicates());
	}

	@Test
	void aPredicateThatAnAxiomOfAWorldNamesIsNotInert() {
		// the axiom is in a world: it reaches the backend of that world and of every world that receives it
		BackendView view = viewOf(":a :believes :W . :W { :x :p :y } :S { :believes rdfs:domain :Agent }", BackendView.Mode.ON);
		assertEquals(Set.of(KNOWS), view.inertPredicates());
		BackendView asObject = viewOf(":S { :likes rdfs:subPropertyOf :believes }", BackendView.Mode.ON);
		assertEquals(Set.of(KNOWS), asObject.inertPredicates());
		BackendView asSubject = viewOf(":S { :knows a owl:FunctionalProperty }", BackendView.Mode.ON);
		assertEquals(Set.of(BELIEVES), asSubject.inertPredicates());
	}

	@Test
	void whatTheRealityKeepsApartDoesNotReachTheBackend() {
		// a DEC statement of the reality (an axiom with a DEC class) is never given to the backend: it says nothing of the predicate to it
		BackendView view = viewOf(":rejects a dec:delusionalPredicate . :rejects rdfs:range dec:delusionalWorld . :a :believes :W . :W { :x :p :y }", BackendView.Mode.ON);
		assertTrue(view.inertPredicates().contains(NodeFactory.createURI("http://example.org/rejects")), view.inertPredicates().toString());
		// the same axiom inside a world is kept apart as well, since it has no effect: it says nothing of the predicate to the backend
		BackendView inAWorld = viewOf(":rejects a dec:delusionalPredicate . :a :believes :W . :W { :x :p :y . :rejects rdfs:range dec:delusionalWorld }", BackendView.Mode.ON);
		assertTrue(inAWorld.inertPredicates().contains(NodeFactory.createURI("http://example.org/rejects")), inAWorld.inertPredicates().toString());
		// a range that is not a DEC class stays content like the rest
		BackendView other = viewOf(":rejects a dec:delusionalPredicate . :a :believes :W . :W { :x :p :y . :rejects rdfs:range :Thing }", BackendView.Mode.ON);
		assertFalse(other.inertPredicates().contains(NodeFactory.createURI("http://example.org/rejects")));
	}

	@Test
	void theTermsThatARuleAppliesToEveryStatementForbidTheProjection() {
		for (String term : List.of("rdfs:Resource", "rdf:Property", "owl:Thing", "owl:Nothing")) {
			BackendView view = viewOf(":a :believes :W . :W { :x :p :y } :S { :C rdfs:subClassOf " + term + " }", BackendView.Mode.ON);
			assertFalse(view.active(), term);
		}
	}

	@Test
	void theVocabularyThatTheRulesApplyToTheDerivedTypesForbidsTheProjection() {
		// a statement whose subject or object is a term of RDF, RDFS or OWL, with the rest of the data inert
		for (String axiom : List.of("rdf:type rdfs:domain :C", "rdf:type rdfs:range :C", ":q rdfs:subPropertyOf rdf:type", "[ owl:onProperty rdf:type ; owl:maxCardinality 1 ]", "rdfs:Class rdfs:subClassOf :C",
			"owl:Class rdfs:subClassOf :C", ":C rdfs:subClassOf owl:ObjectProperty", ":C rdfs:subClassOf rdfs:Class", ":C owl:equivalentClass owl:DatatypeProperty", ":C owl:disjointWith owl:AnnotationProperty",
			":x a rdfs:Resource", ":x a owl:Thing", ":x a rdf:Property", ":p rdfs:range rdfs:Literal")) {
			BackendView view = viewOf(":a :believes :W . :W { :x :p :y } :S { " + axiom + " }", BackendView.Mode.ON);
			assertFalse(view.active(), axiom);
		}
	}

	@Test
	void theUsesThatSayNothingAboutTheVocabularyKeepTheProjection() {
		// a declaration of a term of the data, a restriction, the end of a list, a structural predicate: the predicates stay inert
		BackendView view = viewOf(":a :believes :W . :W { :x :p :y } :S { :C a owl:Class . :q a owl:FunctionalProperty . _:r a owl:Restriction ; owl:onProperty :q ; owl:maxCardinality 1 . "
			+ ":C rdfs:subClassOf _:r . :l rdf:first :x ; rdf:rest rdf:nil . :C owl:disjointWith :D . :q rdfs:range :C }", BackendView.Mode.ON);
		assertEquals(Set.of(BELIEVES, KNOWS), view.inertPredicates());
		// a term of the vocabulary as the value of a property of the data (the claims of the cases 2.0 about owl:differentFrom)
		BackendView value = viewOf(":a :believes :W . :W { :x :p :y . :claim :aboutProperty owl:differentFrom . :claim2 :aboutProperty rdfs:Class }", BackendView.Mode.ON);
		assertEquals(Set.of(BELIEVES, KNOWS), value.inertPredicates());
	}

	@Test
	void aCognitivePredicateOfTheStandardVocabularyIsNeverInert() {
		// rdfs:isDefinedBy is a subproperty of rdfs:seeAlso in the axioms of the backend: the data do not show it
		BackendView view = viewOf("rdfs:isDefinedBy a dec:doxasticPredicate . :a rdfs:isDefinedBy :W . :W { :x :p :y }", BackendView.Mode.ON);
		assertEquals(Set.of(BELIEVES, KNOWS), view.inertPredicates());
		for (String predicate : List.of("rdf:value", "owl:sameAs", "owl:versionInfo", "<http://www.w3.org/2001/XMLSchema#foo>")) {
			BackendView other = viewOf(predicate + " a dec:epistemicPredicate . :a " + predicate + " :W . :W { :x :p :y }", BackendView.Mode.ON);
			assertEquals(Set.of(BELIEVES, KNOWS), other.inertPredicates(), predicate);
		}
	}

	@Test
	void theSwitchIsRead() {
		assertEquals(BackendView.Mode.ON, BackendView.modeFromProperty());
		System.setProperty(BackendView.PROPERTY, "false");
		assertEquals(BackendView.Mode.OFF, BackendView.modeFromProperty());
		System.setProperty(BackendView.PROPERTY, "verify");
		assertEquals(BackendView.Mode.VERIFY, BackendView.modeFromProperty());
		assertFalse(viewOf(":a :believes :W . :W { :x :p :y }", BackendView.Mode.OFF).active(), "off leaves nothing out");
	}

	private static Graph graph(Triple... triples) {
		Graph graph = org.apache.jena.sparql.graph.GraphFactory.createDefaultGraph();
		for (Triple t : triples) {
			graph.add(t);
		}
		return graph;
	}

	private static Triple t(String s, Node p, String o) {
		return Triple.create(NodeFactory.createURI("http://example.org/" + s), p, NodeFactory.createURI("http://example.org/" + o));
	}

	@Test
	void theViewLeavesOutTheStatementsOfAnInertPredicateAndKeepsTheOthers() {
		BackendView view = viewOf(":a :believes :W . :W { :x :p :y }", BackendView.Mode.ON);
		Node p = NodeFactory.createURI("http://example.org/p");
		Triple cites = t("a", BELIEVES, "W");
		Triple literal = Triple.create(NodeFactory.createURI("http://example.org/a"), BELIEVES, NodeFactory.createLiteralString("not a world"));
		Triple data = t("x", p, "y");
		Graph core = graph(cites, literal, data, t("a", KNOWS, "V"));
		Graph seen = view.of(core);
		assertEquals(2, seen.size(), "the citations of worlds are left out, the literal and the data stay");
		assertFalse(seen.contains(cites));
		assertTrue(seen.contains(literal));
		assertTrue(seen.contains(data));
		assertEquals(2, seen.find().toList().size());
		assertEquals(1, seen.find(Node.ANY, BELIEVES, Node.ANY).toList().size(), "a pattern finds only what stays");
		assertSame(seen, view.of(core), "made once for a graph");
		assertSame(seen, view.of(seen), "a view is its own view");
		Graph plain = graph(data);
		assertSame(plain, view.of(plain), "a graph with nothing to leave out is the graph");
	}

	@Test
	void twoGraphsThatDifferOnlyInWhatIsLeftOutAreTheSameContent() {
		BackendView view = viewOf(":a :believes :W . :W { :x :p :y }", BackendView.Mode.ON);
		Node p = NodeFactory.createURI("http://example.org/p");
		Graph one = graph(t("x", p, "y"), t("a", BELIEVES, "W1"));
		Graph other = graph(t("x", p, "y"), t("a", BELIEVES, "W2"), t("b", KNOWS, "W3"));
		ContentKey.Keys keys = new ContentKey.Keys();
		assertEquals(keys.of(view.of(one)), keys.of(view.of(other)));
		assertFalse(keys.of(one).equals(keys.of(other)));
	}

	// ---- an evaluation

	private record Outcome(boolean disagree, boolean inconsistent, int unionRuns, long projectedGraphs) {
	}

	private static Outcome run(String data, String mode) {
		System.setProperty(BackendView.PROPERTY, mode);
		DecDataset dataset = new DecDataset(null, false, false, 120000, ReasonerRegistry.getOWLMiniReasoner(), "0");
		try {
			dataset.begin(ReadWrite.WRITE);
			UpdateExec.dataset(dataset).update(UpdateFactory.create("PREFIX : <http://example.org/>\nPREFIX dec: <http://w3id.org/conjectures/>\nPREFIX owl: <http://www.w3.org/2002/07/owl#>\n"
				+ "PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>\nINSERT DATA { " + data + " }")).execute();
			dataset.commit();
			dataset.end();
			dataset.begin(ReadWrite.READ);
			try {
				boolean disagree = ask(dataset, "ASK { ?a dec:disagreesWith ?b }");
				boolean inconsistent = ask(dataset, "ASK { ?a a dec:inconsistentWorld }");
				EvaluationStats stats = dataset.evaluation().stats();
				return new Outcome(disagree, inconsistent, stats.unionRuns(), stats.total(EvaluationStats.Counter.PROJECTED_GRAPHS));
			} finally {
				dataset.end();
			}
		} finally {
			dataset.close();
			System.clearProperty(BackendView.PROPERTY);
		}
	}

	private static boolean ask(DecDataset dataset, String query) {
		try (QueryExecution ask = QueryExecutionFactory.create(QueryFactory.create("PREFIX dec: <http://w3id.org/conjectures/>\n" + query), DatasetFactory.wrap(dataset))) {
			return ask.execAsk();
		}
	}

	/** Worlds that clash by pairs (a bird and a fish), each cited by a different agent: the unions of the pairs differ in the citations, and in nothing the backend reads. */
	private static String clashingWorlds(int worlds) {
		StringBuilder data = new StringBuilder(":believes a dec:doxasticPredicate . [] dec:checkInconsistencies true .\n");
		for (int i = 1; i <= worlds; i++) {
			data.append(":agent").append(i).append(" :believes :W").append(i).append(" . GRAPH :W").append(i).append(" { :Bird owl:disjointWith :Fish . :f a ").append(i % 2 == 0 ? ":Bird" : ":Fish")
				.append(" . :friend").append(i).append(" :believes :Z").append(i).append(" }\n");
		}
		return data.toString();
	}

	@Test
	void theUnionsThatDifferOnlyInTheCitationsAreOneAndTheAnswersAreTheSame() {
		String data = clashingWorlds(6);
		Outcome as = run(data, "false");
		Outcome projected = run(data, "true");
		Outcome checked = run(data, "verify");
		assertEquals(as.disagree(), projected.disagree());
		assertEquals(as.inconsistent(), projected.inconsistent());
		assertEquals(as.disagree(), checked.disagree());
		assertTrue(as.disagree(), "the birds and the fishes disagree");
		assertEquals(0, as.projectedGraphs());
		assertTrue(projected.projectedGraphs() > 0, "the closures have citations that the backend does not read");
		assertTrue(projected.unionRuns() < as.unionRuns(), "fewer unions to the backend: " + projected + " against " + as);
	}
}
