/*
 * SPDX-License-Identifier: MIT
 * DecDatasetQuadsTest.java - legacy DecDataset tests: adding, clearing and deleting quads through the API and through SPARQL.
 */
package org.w3id.conjectures;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.core.Quad;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.apache.jena.query.ResultSet;
import org.junit.jupiter.api.Order;
import java.util.Map;
import org.apache.jena.query.Dataset;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.MethodOrderer;

/**
 * Legacy tests on adding, clearing and deleting quads through the API and through SPARQL.
 * Split by theme from the original {@code DecDatasetTest}: same test methods, assertions and outcomes.
 */
@SuppressWarnings("unused")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class DecDatasetQuadsTest extends DecDatasetTestBase {

	/**
	 * A quad added with {@code add(g, s, p, o)} is found by {@code contains(g, s, p, o)}.
	 *
	 * <p>Test 6 of the original suite (its assertion messages start with "Test 6:").
	 */
	@Order(6)
	
	@Test
	
	
	void test006_AddQuad() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 6 testAddQuad\n----------------------------");
		Node g = NodeFactory.createURI("http://example.org/graph");
		Node s = NodeFactory.createURI("http://example.org/subject");
		Node p = NodeFactory.createURI("http://example.org/predicate");
		Node o = NodeFactory.createURI("http://example.org/object");
		
		dataset.add(g, s, p, o);
		boolean containsQuad = dataset.contains(g, s, p, o);
		checkTrue(containsQuad, "Test 6: Dataset should contain the added quad", "Quad added successfully to dataset as expected");
	}

	/**
	 * A quad whose subject is an RDF-star triple term, added in a named graph, is found by {@code contains}.
	 *
	 * <p>Test 7 of the original suite (its assertion messages start with "Test 7:").
	 */
	@Order(7)
	
	@Test
	
	
	void test007_AddRdfStarTriple() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 7 testAddRdfStarTriple\n----------------------------");
		// Create a triple node
		
		Node subject = NodeFactory.createURI("http://example.org/s");
		Node predicate = NodeFactory.createURI("http://example.org/p");
		Node object = NodeFactory.createURI("http://example.org/o");
		Triple triple = Triple.create(subject, predicate, object);
		Node tripleNode = NodeFactory.createTripleNode(triple);
		
		// Add the triple node as a subject
		
		Node graph = NodeFactory.createURI("http://example.org/g");
		Node p = NodeFactory.createURI("http://example.org/p2");
		Node o = NodeFactory.createURI("http://example.org/o2");
		dataset.add(graph, tripleNode, p, o);
		
		// Verify the triple is in the dataset
		checkTrue(dataset.contains(graph, tripleNode, p, o), "Test 7: Dataset should contain the RDF* triple", "RDF* triple added successfully to dataset as expected");
	}

	/**
	 * Several quads added through the API are all present, and {@code clear()} leaves the dataset empty.
	 *
	 * <p>Test 10 of the original suite (its assertion messages start with "Test 10:").
	 */
	@Order(10)
	
	@Test
	
	
	void test010_Clear() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 10 testClear\n----------------------------");
		Node s1 = NodeFactory.createURI("http://example.org/s1");
		Node p1 = NodeFactory.createURI("http://example.org/p1");
		Node o1 = NodeFactory.createURI("http://example.org/o1");
		Node s2 = NodeFactory.createURI("http://example.org/s2");
		Node p2 = NodeFactory.createURI("http://example.org/p2");
		Node o2 = NodeFactory.createURI("http://example.org/o2");
		Node g1 = NodeFactory.createURI("http://example.org/g1");
		Node s3 = NodeFactory.createURI("http://example.org/s3");
		Node p3 = NodeFactory.createURI("http://example.org/p3");
		Node o3 = NodeFactory.createURI("http://example.org/o3");

		dataset.add(Quad.create(Quad.defaultGraphNodeGenerated, s1, p1, o1));
		dataset.add(Quad.create(Quad.defaultGraphNodeGenerated, s2, p2, o2));
		dataset.add(Quad.create(g1, s3, p3, o3));

		checkTrue(dataset.contains(Quad.defaultGraphNodeGenerated, s1, p1, o1) &&
				 dataset.contains(Quad.defaultGraphNodeGenerated, s2, p2, o2) &&
				 dataset.contains(g1, s3, p3, o3),
				 "Test 10: Dataset should contain all added quads",
				 "Dataset contains all quads as expected");

		
		dataset.clear();

		checkTrue(!dataset.contains(Quad.defaultGraphNodeGenerated, s1, p1, o1) &&
				 !dataset.contains(Quad.defaultGraphNodeGenerated, s2, p2, o2) &&
				 !dataset.contains(g1, s3, p3, o3),
				 "Test 10: Dataset should be empty after clear",
				 "Dataset is empty after clear as expected");
	}

	/**
	 * After a SPARQL INSERT DATA the dataset holds at least one quad, and {@code CLEAR ALL} leaves the storage empty (the answer holds the axioms of the reasoner).
	 *
	 * <p>Test 11 of the original suite (its assertion messages start with "Test 11:").
	 */
	@Order(11)
	
	@Test
	
	
	void test011_ClearAllSparql() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 11 testClearAllSparql\n----------------------------");
		
		// Add 3 triples via SPARQL
		
		String update1 = "INSERT DATA { " +
			"<http://example.org/s1> <http://example.org/p1> <http://example.org/o1> . " +
			"<http://example.org/s2> <http://example.org/p2> <http://example.org/o2> . " +
			"GRAPH <http://example.org/g1> { " +
			"<http://example.org/s3> <http://example.org/p3> <http://example.org/o3> } }";
		
		
		executeUpdate(update1);
		
		checkTrue(dataset.contains(Node.ANY, Node.ANY, Node.ANY, Node.ANY), 
			"Test 11: Dataset should contain at least one quad after SPARQL insert",
			"Dataset contains quads after SPARQL insert as expected");
		
		// Clear all via SPARQL
		
		String update2 = "CLEAR ALL";
		executeUpdate(update2);
		checkTrue(dataset.getDatasetGraph().isEmpty(),
			"Test 11: The storage should be empty after CLEAR ALL",
			"Storage is empty after CLEAR ALL as expected");
		// the answer of an empty dataset holds only the axioms of the reasoner, not what was written
		checkFalse(dataset.contains(Quad.defaultGraphNodeGenerated, NodeFactory.createURI("http://example.org/s1"), Node.ANY, Node.ANY),
			"Test 11: What was written should be gone after CLEAR ALL",
			"What was written is gone after CLEAR ALL as expected");
	}

	/**
	 * A single quad inserted with SPARQL INSERT DATA in graph {@code g1} is visible to a pattern query.
	 *
	 * <p>Test 12 of the original suite (its assertion messages start with "Test 12:").
	 */
	@Order(12)
	
	@Test
	
	
	void test012_SingleQuadSparql() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 12 testSingleQuadSparql\n----------------------------");
		// Add a single quad
		
		String update = "INSERT DATA { GRAPH <http://example.org/g1> { <http://example.org/s> <http://example.org/p> <http://example.org/o> } }";
		executeUpdate(update);
		// Query for the quad
		
		String query = "SELECT ?g ?s ?p ?o WHERE { GRAPH ?g { ?s ?p ?o } }";
		ResultSet results = executeQuery(query);
		checkTrue(matchesPattern(results, Map.of(
			"g", ".*.example.org/g1",
			"s", ".*.example.org/s", 
			"p", ".*.example.org/p",
			"o", ".*.example.org/o"
		)), "Test 12: Dataset should contain the single quad (g1, s, p, o)", "Single quad added successfully via SPARQL as expected");
	}

	/**
	 * Several quads inserted with one SPARQL INSERT DATA are all visible to pattern queries.
	 *
	 * <p>Test 13 of the original suite (its assertion messages start with "Test 13:").
	 */
	@Order(13)
	
	@Test
	
	
	void test013_MultipleQuadsSparql() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 13 testMultipleQuadsSparql\n----------------------------");
		// Add quads to different graphs
		
		String update = """
			INSERT DATA {
				GRAPH <http://example.org/g1> { <http://example.org/s1> <http://example.org/p1> <http://example.org/o1> }
				GRAPH <http://example.org/g2> { <http://example.org/s2> <http://example.org/p2> <http://example.org/o2> }
				GRAPH <http://example.org/g3> { <http://example.org/s3> <http://example.org/p3> <http://example.org/o3> }
			}
		""";
		
		executeUpdate(update);
		// Query for a specific quad
		
		String query = "SELECT ?g ?s ?p ?o WHERE { GRAPH ?g { ?s ?p ?o } }";
		checkTrue(matchesPattern(executeQuery(query), Map.of(
			"g", ".*.example.org/g1",
			"s", ".*.example.org/s1", 
			"p", ".*.example.org/p1",
			"o", ".*.example.org/o1"
		)), "Test 13: Dataset should contain the first quad (g1, s1, p1, o1)", "Multiple quads added successfully via SPARQL as expected");
	}

	/**
	 * SPARQL DELETE DATA removes the quads of graph {@code g1} and leaves the quad in {@code g2} untouched.
	 *
	 * <p>Test 14 of the original suite (its assertion messages start with "Test 14:").
	 */
	@Order(14)
	
	@Test
	
	
	void test014_DeleteQuadsSparql() {
		DecUtils.out("\n----------------------------\n 14 testDeleteQuadsSparql\n----------------------------");
		// Add quads

		String update = """
			PREFIX ex: <http://example.org/>
			INSERT DATA {
				GRAPH ex:g1 { ex:t1 ex:p1 ex:o1 . }
				GRAPH ex:g2 { ex:t2 ex:p2 ex:o2 . }
			}
		""";
		
		executeUpdate(update);

		// Delete some quads
		
		String delete = """
			PREFIX ex: <http://example.org/>
			DELETE WHERE { GRAPH ex:g1 { ?s ?p ?o } }
		""";
		
		executeUpdate(delete);
		
		// Verify remaining content
		
		String query2 = """
			PREFIX ex: <http://example.org/>
			SELECT ?g ?s ?p ?o WHERE { GRAPH ?g { ?s ?p ?o } }
		""";
		
		checkTrue(matchesPattern(executeQuery(query2), Map.of(
			"g", ".*.example.org/g2",
			"s", ".*.example.org/t2",
			"p", ".*.example.org/p2",
			"o", ".*.example.org/o2"
		)), "Test 14: Quad (g2, t2, p2, o2) should still exist after deletion", "Quad in g2 preserved successfully after deletion as expected");
		
		// Verify deleted content is gone
		
		String query = """
			PREFIX ex: <http://example.org/>
			SELECT ?g ?s ?p ?o WHERE { GRAPH ?g { ?s ?p ?o } }
		""";
		
		checkFalse(matchesPattern(executeQuery(query), Map.of(
			"g", ".*.example.org/g1"
		)), "Test 14: Graph g1 should be empty after deletion", "Quad in g1 deleted successfully as expected");
	}

}
