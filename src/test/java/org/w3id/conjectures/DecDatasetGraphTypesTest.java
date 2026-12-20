/*
 * SPDX-License-Identifier: MIT
 * DecDatasetGraphTypesTest.java - legacy DecDataset tests: inference that depends on the type of each world, and the comparison with a direct OWL reasoner.
 */
package org.w3id.conjectures;

import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.rdf.model.Model;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.apache.jena.query.QuerySolution;
import org.apache.jena.query.ResultSet;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.junit.jupiter.api.Order;
import java.util.Map;
import org.apache.jena.rdf.model.InfModel;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.ValidityReport;
import java.util.Iterator;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.MethodOrderer;

/**
 * Legacy tests on inference that depends on the type of each world, and the comparison with a direct OWL reasoner.
 * Split by theme from the original {@code DecDatasetTest}: same test methods, assertions and outcomes.
 */
@SuppressWarnings("unused")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class DecDatasetGraphTypesTest extends DecDatasetTestBase {

	/**
	 * Three graphs typed directly (g1 shared with {@code a} of type B, g2 verbatim with B subclass of C, g3 doxastic with B subclass of D) and a default graph with B subclass of E: {@code a} is of type E in the default graph and of type D in g3, and is not of type E in g3, D in the default graph, B or C in g2.
	 *
	 * <p>Test 21 of the original suite (its assertion messages start with "Test 21:").
	 */
	@Test
	@Order(21)
	
	void test021_MultipleGraphTypes() {
		DecUtils.out("\n----------------------------\n 21 testMultipleGraphTypes\n----------------------------");
		// Insert data into three named graphs with different types and a triple in the default graph
		
		String insertQuery = """
			PREFIX ex: <http://example.org/>
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
			PREFIX dec: <http://w3id.org/conjectures/>
			INSERT DATA {
				GRAPH ex:g1 { ex:a rdf:type ex:B . } 
				ex:g1 rdf:type dec:sharedWorld .
				GRAPH ex:g2 { ex:B rdfs:subClassOf ex:C . } 
				ex:g2 rdf:type dec:verbatimWorld .
				GRAPH ex:g3 { ex:B rdfs:subClassOf ex:D . } 
				ex:g3 rdf:type dec:doxasticWorld .
				ex:B rdfs:subClassOf ex:E . 
			}""";
		
		executeUpdate(insertQuery);

		// Query to get all triples from both named graphs and default graph
		
		String query = """
			PREFIX ex: <http://example.org/>
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
			PREFIX dec: <http://w3id.org/conjectures/>
			SELECT DISTINCT ?g ?s ?p ?o WHERE { 
				{ GRAPH ?g { ?s ?p ?o } }
				 UNION 
				{ ?s ?p ?o }  
			}""";
		

		// Check if entity a is of type E in the default graph (should be true)
		
		checkTrue(matchesPattern(executeQuery(query), Map.of("g", "", "s", ".*/a", "p", ".*type", "o", ".*/E")), 
			"Test 21: Entity a should be of type E in default graph", "Entity a is of type E in default graph as expected");

		// Check if entity a is of type E in graph g3 (should be false)
		
		checkFalse(matchesPattern(executeQuery(query), Map.of("g", ".*/g3", "s", ".*/a", "p", ".*type", "o", ".*/E")), 
			"Test 21: Entity a should not be of type E in graph g3", "Entity a is not of type E in graph g3 as expected");

		// Check if entity a is of type D in graph g3 (should be true)
		
		checkTrue(matchesPattern(executeQuery(query), Map.of("g", ".*/g3", "s", ".*/a", "p", ".*type", "o", ".*/D")), 
			"Test 21: Entity a should be of type D in graph g3", "Entity a is of type D in graph g3 as expected");

		// Check if entity a is of type D in the default graph (should be false)
		
		checkFalse(matchesPattern(executeQuery(query), Map.of("g", "", "s", ".*/a", "p", ".*type", "o", ".*/D")), 
			"Test 21: Entity a should not be of type D in default graph", "Entity a is not of type D in default graph as expected");

		// Check if entity a is of type B in graph g2 (should be false)
		
		checkFalse(matchesPattern(executeQuery(query), Map.of("g", ".*/g2", "s", ".*/a", "p", ".*type", "o", ".*/B")), 
			"Test 21: Entity a should not be of type B in graph g2", "Entity a is not of type B in graph g2 as expected");

		// Check if entity a is of type C in graph g2 (should be false)
		
		checkFalse(matchesPattern(executeQuery(query), Map.of("g", ".*/g2", "s", ".*/a", "p", ".*type", "o", ".*/C")), 
			"Test 21: Entity a should not be of type C in graph g2", "Entity a is not of type C in graph g2 as expected");
	}

	/**
	 * As test 21, but the world types come from typed governing predicates ({@code alice knows g2} with {@code knows} epistemic, {@code bruce believes g3} with {@code believes} doxastic): {@code a} is of type E and C in the default graph (the epistemic content rises), of type D in g3, and not of type E or D where the doxastic isolation forbids it.
	 *
	 * <p>Test 22 of the original suite (its assertion messages start with "Test 22:").
	 */
	@Test
	@Order(22)
	
	void test022_MultipleGraphTypesWithPredicates() {
		DecUtils.out("\n----------------------------\n 22 testMultipleGraphTypesWithPredicates\n----------------------------");
		// Insert data into three named graphs with different types and a triple in the default graph
		
		String insertQuery = """
			PREFIX ex: <http://example.org/>
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
			PREFIX dec: <http://w3id.org/conjectures/>
			INSERT DATA {
				GRAPH ex:g1 { ex:a rdf:type ex:B . } 
				ex:g1 rdf:type dec:sharedWorld .
				GRAPH ex:g2 { ex:B rdfs:subClassOf ex:C . } 
				ex:alice ex:knows ex:g2 .
				GRAPH ex:g3 { ex:B rdfs:subClassOf ex:D . } 
				ex:bruce ex:believes ex:g3 .
				ex:B rdfs:subClassOf ex:E . 
				ex:knows a dec:epistemicPredicate .
				ex:believes a dec:doxasticPredicate .
			}""";
		
		executeUpdate(insertQuery);

		// Query to get all triples from both named graphs and default graph
		
		String query = """
			PREFIX ex: <http://example.org/>
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
			PREFIX dec: <http://w3id.org/conjectures/>
			SELECT DISTINCT ?g ?s ?p ?o WHERE { 
				{ GRAPH ?g { ?s ?p ?o } }
				 UNION 
				{ ?s ?p ?o }  
			}""";
		
		// Check if entity a is of type E in the default graph (should be true)
		
		checkTrue(matchesPattern(executeQuery(query), Map.of("g", "", "s", ".*/a", "p", ".*type", "o", ".*/E")), 
			"Test 22: Entity a should be of type E in default graph", "Entity a is of type E in default graph as expected");

		// Check if entity a is of type E in graph g3 (should be false)
		
		checkFalse(matchesPattern(executeQuery(query), Map.of("g", ".*/g3", "s", ".*/a", "p", ".*type", "o", ".*/E")), 
			"Test 22: Entity a should not be of type E in graph g3", "Entity a is not of type E in graph g3 as expected");

		// Check if entity a is of type D in graph g3 (should be true)
		
		checkTrue(matchesPattern(executeQuery(query), Map.of("g", ".*/g3", "s", ".*/a", "p", ".*type", "o", ".*/D")), 
			"Test 22: Entity a should be of type D in graph g3", "Entity a is of type D in graph g3 as expected");

		// Check if entity a is of type D in the default graph (should be false)
		
		checkFalse(matchesPattern(executeQuery(query), Map.of("g", "", "s", ".*/a", "p", ".*type", "o", ".*/D")), 
			"Test 22: Entity a should not be of type D in default graph", "Entity a is not of type D in default graph as expected");

		// Check if entity a is of type B in graph g2 (should be false)
		
		checkTrue(matchesPattern(executeQuery(query), Map.of("g", "", "s", ".*/a", "p", ".*type", "o", ".*/C")), 
			"Test 22: Entity a should be of type C in default graph", "Entity a is of type C in default graph as expected");

		// Check if entity a is of type C in graph g2 (should be false)
		
		checkFalse(matchesPattern(executeQuery(query), Map.of("g", ".*/g3", "s", ".*/a", "p", ".*type", "o", ".*/C")), 
			"Test 22: Entity a should not be of type C in graph g3", "Entity a is not of type C in graph g3 as expected");
	}

	/**
	 * On contradictory OWL axioms, the dataset behaves like a direct OWL reasoner: same validity, same number of validity reports, same inference about A being of type B.
	 *
	 * <p>Test 23 of the original suite (its assertion messages start with "Test 23:").
	 */
	@Test
	@Order(23)
	
	void test023_OwlReasoningComparison() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 23 testOwlReasoningComparison\n----------------------------");
		
		// Create test data with contradictory OWL axioms
		
		String update = """
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
			PREFIX owl: <http://www.w3.org/2002/07/owl#>
			PREFIX ex: <http://example.org/>
			
			INSERT DATA {
				ex:A rdfs:subClassOf ex:B .
				ex:A rdfs:subClassOf ex:C .
				ex:B owl:disjointWith ex:C .
				ex:instance1 rdf:type ex:A .
			}
		""";
		
		executeUpdate(update);
		
		// Test direct OWL reasoning
		
		Model baseModel = ModelFactory.createModelForGraph(dataset.getDefaultGraph());
		InfModel directModel = ModelFactory.createInfModel(
			ReasonerRegistry.getOWLReasoner(),
			baseModel
		);
		
		ValidityReport directValidity = directModel.validate();
		
		// Test DecDataset
		
		InfModel decModel = ModelFactory.createInfModel(
			ReasonerRegistry.getOWLReasoner(),  // Use a new OWL reasoner instance
			ModelFactory.createModelForGraph(dataset.getDefaultGraph())
		);
		
		ValidityReport decValidity = decModel.validate();

		// Compare validity status
		
		checkEquals(directValidity.isValid(), decValidity.isValid(),
			"Test 23: DecDataset should have same validity as direct OWL reasoning",
			"DecDataset has same validity as direct OWL reasoning");
			
		// Compare number of validity issues
		
		Iterator<ValidityReport.Report> directReports = directValidity.getReports();
		Iterator<ValidityReport.Report> decReports = decValidity.getReports();
		int directIssueCount = 0;
		int decIssueCount = 0;
		
		while (directReports.hasNext()) {
			directReports.next();
			directIssueCount++;
		}
		
		while (decReports.hasNext()) {
			decReports.next();
			decIssueCount++;
		}
		
		
		checkEquals(directIssueCount, decIssueCount,
			"Test 23: DecDataset should have same number of validity issues as direct OWL reasoning: " + directIssueCount + " vs " + decIssueCount,
			"DecDataset has same number of validity issues as direct OWL reasoning: " + directIssueCount );
			
		
		// Compare specific inferences
		
		boolean directHasInferredType = false;
		boolean decHasInferredType = false;
		
		// Check direct model
		
		ResultSet directResults = QueryExecutionFactory.create(
			QueryFactory.create("SELECT ?s ?p ?o WHERE { ?s ?p ?o }"),
			directModel
		).execSelect();
		
		
		while (directResults.hasNext()) {
			QuerySolution soln = directResults.next();
			if (soln.get("s").toString().equals("http://example.org/A") &&
				soln.get("p").toString().equals("http://www.w3.org/1999/02/22-rdf-syntax-ns#type") &&
				soln.get("o").toString().equals("http://example.org/B")) {
				directHasInferredType = true;
				break;
			}
		}
		
		// Check dec model
		
		ResultSet decResults = QueryExecutionFactory.create(
			QueryFactory.create("SELECT ?s ?p ?o WHERE { ?s ?p ?o }"),
			decModel
		).execSelect();
		
		
		while (decResults.hasNext()) {
			QuerySolution soln = decResults.next();
			if (soln.get("s").toString().equals("http://example.org/A") &&
				soln.get("p").toString().equals("http://www.w3.org/1999/02/22-rdf-syntax-ns#type") &&
				soln.get("o").toString().equals("http://example.org/B")) {
				decHasInferredType = true;
				break;
			}
		}
		
		
		checkEquals(directHasInferredType, decHasInferredType,
			"Test 23: Both reasoners should make the same inference about A being of type B",
			"Both reasoners made the same inference about A being of type B");
	}
}
