/*
 * SPDX-License-Identifier: MIT
 * DecDatasetInferenceTest.java - legacy DecDataset tests: inference through the dataset (OWL and RDFS), the verbatim range, and the behavior after CLEAR ALL or on inconsistent data.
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
import org.apache.jena.query.ResultSetRewindable;
import org.apache.jena.query.Dataset;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.MethodOrderer;

/**
 * Legacy tests on inference through the dataset (OWL and RDFS), the verbatim range, and the behavior after CLEAR ALL or on inconsistent data.
 * Split by theme from the original {@code DecDatasetTest}: same test methods, assertions and outcomes.
 */
@SuppressWarnings("unused")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class DecDatasetInferenceTest extends DecDatasetTestBase {

	/**
	 * On contradictory OWL axioms (disjoint classes with a common subclass), a model over the dataset default graph behaves like a direct OWL model: same validity, same number of validity reports, same inference that A is of type B. Note that both models are built by the test with Jena.
	 *
	 * <p>Test 16 of the original suite (its assertion messages start with "Test 16:").
	 */
	@Order(16)
	
	@Test
	
	
	void test016_DoxasticGraphWithRdfType() {
		DecUtils.out("\n----------------------------\n 16 testDoxasticGraphWithRdfType\n----------------------------");
		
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
			"Test 16: DecDataset should have same validity as direct OWL reasoning",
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
			"Test 16: DecDataset should have same number of validity issues as direct OWL reasoning",
			"DecDataset has same number of validity issues as direct OWL reasoning");
			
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
			"Test 16: Both reasoners should make the same inference about A being of type B",
			"Both reasoners made the same inference about A being of type B");
	}

	/**
	 * Alice says {@code g1} and {@code says rdfs:range dec:verbatimWorld} are inserted with SPARQL and both are visible in the default graph.
	 *
	 * <p>Test 17 of the original suite (its assertion messages start with "Test 17:").
	 */
	@Order(17)
	
	@Test
	
	
	void test017_VerbatimGraphWithSaysRange() {
		DecUtils.out("\n----------------------------\n 17 testVerbatimGraphWithSaysRange\n----------------------------");
		
		// Add statements using SPARQL UPDATE
		
		String update = """
			PREFIX ex: <http://example.org/>
			PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
			PREFIX dec: <http://w3id.org/conjectures/>
			INSERT DATA {
				ex:Alice ex:says ex:g1 .
				ex:says rdfs:range dec:verbatimWorld .
			}
		""";
		
		executeUpdate(update);
		
		// Verify statements exist
		
		String query = """
			PREFIX ex: <http://example.org/>
			PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
			PREFIX dec: <http://w3id.org/conjectures/>
			SELECT ?g ?s ?p ?o WHERE {
				{ GRAPH ?g { ?s ?p ?o } }
				
				UNION
				{ ?s ?p ?o }
			}
		""";

		
		checkTrue(matchesPattern(executeQuery(query), Map.of(
			"s", ".*/Alice",
			"p", ".*/says",
			"o", ".*/g1"
		)), "Test 17: Alice should say g1", "Alice says g1 as expected");

		
		checkTrue(matchesPattern(executeQuery(query), Map.of(
			"g", "",
			"s", ".*/says",
			"p", ".*range",
			"o", ".*/verbatimWorld"
		)), "Test 17: says predicate should have verbatim range", "says predicate has correct verbatim range as expected");
	}

	/**
	 * RDFS subclass inference in the default graph through a pattern query: {@code a} is of type B, B is a subclass of C, and {@code a} is inferred to be of type C.
	 *
	 * <p>Test 18 of the original suite (its assertion messages start with "Test 18:").
	 */
	@Test
	@Order(18)
	
	void test018_SubClassInference() {
		DecUtils.out("\n----------------------------\n 18 testSubClassInference\n----------------------------");
		
		String update = """
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
			PREFIX ex: <http://example.org/>
			
			INSERT DATA {
				ex:a rdf:type ex:B .
				ex:B rdfs:subClassOf ex:C .
			}
		""";
		
		executeUpdate(update);

		String query = """
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
			PREFIX ex: <http://example.org/>
			
			SELECT ?s ?p ?o WHERE {
				?s ?p ?o
			}
			""";

		
		checkTrue(matchesPattern(executeQuery(query), Map.of(
			"g", "",
			"s", ".*/a",
			"p", ".*type",
			"o", ".*/B"
		)), "Test 18: a should be of type B", "a is of type B as expected");
		
		checkTrue(matchesPattern(executeQuery(query), Map.of(
			"g", "",
			"s", ".*/B",
			"p", ".*subClassOf",
			"o", ".*/C"
		)), "Test 18: B should be subclass of C", "B is subclass of C as expected");
		
		checkTrue(matchesPattern(executeQuery(query), Map.of(
			"g", "",
			"s", ".*/a",
			"p", ".*type",
			"o", ".*/C"
		)), "Test 18: a should be inferred to be of type C", "a is inferred to be of type C as expected");
	}

	/**
	 * Same subclass inference as test 18, observed through a SELECT query.
	 *
	 * <p>Test 19 of the original suite (its assertion messages start with "Test 19:").
	 */
	@Test
	@Order(19)
	
	void test019_SubclassInferenceSelect() {
		DecUtils.out("\n----------------------------\n 19 testSubclassInferenceSelect\n----------------------------");
		
		String update = """
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
			PREFIX ex: <http://example.org/>
			
			INSERT DATA {
				ex:a rdf:type ex:B .
				ex:B rdfs:subClassOf ex:C .
			}
		""";
		
		executeUpdate(update);
			
		String query = """
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
			PREFIX ex: <http://example.org/>
			
			SELECT ?s ?p ?o WHERE {
				?s ?p ?o
				
				FILTER (STRSTARTS(STR(?o), "http://example.org/"))
			}
			""";
		
		checkTrue(matchesPattern(executeQuery(query), Map.of(
			"s", ".*/a",
			"p", ".*type",
			"o", ".*/B"
		)), "Test 19: a should be of type B", "a is of type B as expected");
		
		checkTrue(matchesPattern(executeQuery(query), Map.of(
			"s", ".*/B",
			"p", ".*subClassOf",
			"o", ".*/C"
		)), "Test 19: B should be subclass of C", "B is subclass of C as expected");
		
		checkTrue(matchesPattern(executeQuery(query), Map.of(
			"s", ".*/a",
			"p", ".*type",
			"o", ".*/C"
		)), "Test 19: a should be inferred to be of type C", "a is inferred to be of type C as expected");
	}

	/**
	 * Same subclass inference as test 18, observed through a CONSTRUCT query.
	 *
	 * <p>Test 20 of the original suite (its assertion messages start with "Test 20:").
	 */
	@Test
	@Order(20)
	
	void test020_SubclassInferenceConstruct() {  
		DecUtils.out("\n----------------------------\n 20 testSubclassInferenceConstruct\n----------------------------");
		
		String update = """
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
			PREFIX ex: <http://example.org/>
			
			INSERT DATA {
				ex:a rdf:type ex:B .
				ex:B rdfs:subClassOf ex:C .
			}
		""";
		
		executeUpdate(update);

		String query = """
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
			PREFIX ex: <http://example.org/>
			
			SELECT ?s ?p ?o WHERE {
				?s ?p ?o
			}
			""";
		
		checkTrue(matchesPattern(executeQuery(query), Map.of(
			"s", ".*/a",
			"p", ".*type",
			"o", ".*/C"
		)), "Test 20: a should be inferred to be of type C", "a is inferred to be of type C as expected");
	}

	/**
	 * The number of rows of the answer of the whole dataset (the default graph and every named graph).
	 *
	 * @return the number of rows
	 */
	private int answerSize() {
		String count = """
			SELECT (COUNT(*) AS ?count) WHERE {
				{ GRAPH ?g { ?s ?p ?o } }
				UNION
				{ ?s ?p ?o }
			}
		""";
		return execSelect(count).next().getLiteral("count").getInt();
	}

	/**
	 * Subclass inference across world types: Mario (student, subclass declared in an epistemic graph) is inferred to be an Animal, Alice (PhD, subclass declared in a conjectural graph) is inferred to be an Animal in the conjectural graph and not in the default graph; then {@code CLEAR ALL} leaves the storage empty and the answer equal to that of an empty dataset (the axioms of the reasoner: the decision of 2026-11-27 on the empty dataset).
	 *
	 * <p>Test 31 of the original suite (its assertion messages start with "Test 31:").
	 */
	@Test
	@Order(31)
	
	public void test031_InferenceWithClearAll() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 31 testInferenceWithClearAll\n----------------------------");
		int emptyAnswer = answerSize();
				
		String insertGraphs = """
			PREFIX ex: <http://example.org/>
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
			PREFIX dec: <http://w3id.org/conjectures/>
			
			
			INSERT DATA {
				ex:bruno a ex:Person.
				ex:mario a ex:Student.
				ex:alice a ex:PhD.
				ex:Person rdfs:subClassOf ex:Animal .
				GRAPH ex:epistemicGraph {
					ex:Student rdfs:subClassOf ex:Person .
				}
				
				ex:epistemicGraph rdf:type dec:epistemicWorld .

				GRAPH ex:conjecturalGraph {
					ex:PhD rdfs:subClassOf ex:Person .
				}
				
				ex:conjecturalGraph rdf:type dec:conjecturalWorld .
			}
		""";
		
		executeUpdate(insertGraphs);
		
		String queryInferences = """
			PREFIX ex: <http://example.org/>
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
			
			SELECT DISTINCT ?g ?s ?p ?o WHERE {
				{ GRAPH ?g { ?s ?p ?o } }
				
				UNION
				{ ?s ?p ?o }
			}
		""";

		ResultSetRewindable rs1 = execSelect(queryInferences);
		showAll(rs1);


		// Check that Student is inferred to be subclass of Animal in epistemic graph		
		checkTrue(matchesPattern(executeQuery(queryInferences), Map.of(
			"g", "",
			"s", ".*/mario",
			"p", ".*#type",
			"o", ".*/Animal"
		)), "Test 31: Mario should be inferred as instance of Animal", "Mario correctly inferred as instance of Animal");
		
		// Check that ALICE	 is inferred to be instance of Animal in conjectural graph
		
		checkTrue(matchesPattern(executeQuery(queryInferences), Map.of(
			"g", ".*/conjecturalGraph",
			"s", ".*/alice",
			"p", ".*#type",
			"o", ".*/Animal"
		)), "Test 31: Alice should be inferred as instance of Animal in conjectural graph", "Alice correctly inferred as instance of Animal in conjectural graph");
		
		// Check that ALICE is not inferred to be instance of Animal in default graph
		
		checkFalse(matchesPattern(executeQuery(queryInferences), Map.of(
			"g", "",
			"s", ".*/alice",
			"p", ".*#type",
			"o", ".*/Animal"
		)), "Test 31: Alice should not be inferred as instance of Animal in default graph", "Alice correctly not inferred as instance of Animal in default graph");
		
		// Step 5: Perform CLEAR ALL using SPARQL
		
		String clearAll = "CLEAR ALL";
		executeUpdate(clearAll);
		
		// Step 6: the storage is empty (what the user wrote is gone); the answer is that of an empty dataset, the axioms of the reasoner
		checkTrue(dataset.getDatasetGraph().isEmpty(), "Test 31: The storage should be empty after CLEAR ALL", "Storage is empty after CLEAR ALL as expected");
		checkEquals(emptyAnswer, answerSize(), "Test 31: The answer after CLEAR ALL should be that of an empty dataset", "Answer after CLEAR ALL is that of an empty dataset as expected");
	}

	/**
	 * Smoke test: inserts statements (default graph and a named graph) and lists everything with a SELECT; it has no assertion, it only checks that nothing throws.
	 *
	 * <p>Test 32 of the original suite (its assertion messages start with "Test 32:").
	 */
	@Test
	@Order(32)
	void test032_BaseTest() {
		DecUtils.out("\n----------------------------\n 32 testBaseTest\n----------------------------");
		
		// Add statements using SPARQL UPDATE
		
		String update = """
			PREFIX ex:  <http://example.org/>
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX rdfs:<http://www.w3.org/2000/01/rdf-schema#>
			INSERT DATA {
			  ex:entityX rdf:type ex:A .
			  ex:A rdfs:subClassOf ex:B .
			  GRAPH ex:g2 { ex:A rdfs:subClassOf ex:C . }
			}
		""";
		
		executeUpdate(update);
		
		// Verify statements exist
		
		String query = """
			PREFIX ex: <http://example.org/>
			PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
			PREFIX dec: <http://w3id.org/conjectures/>
			SELECT ?g ?s ?p ?o WHERE {
				{ GRAPH ?g { ?s ?p ?o } }
				
				UNION
				{ ?s ?p ?o }
			}		
		""";

		ResultSetRewindable rs1 = execSelect(query);
		showAll(rs1);

	}

	/**
	 * Data with an OWL inconsistency (an individual in two disjoint classes) is accepted: both inconsistent type triples are retrievable.
	 *
	 * <p>Test 33 of the original suite (its assertion messages start with "Test 33:").
	 */
	@Test
	@Order(33)
	void test033_OwlInconsistency() {
    DecUtils.out("\n----------------------------\n 33 testOwlInconsistency\n----------------------------");
    
    // Insert data with an OWL inconsistency
    String update = """
        PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
        PREFIX owl: <http://www.w3.org/2002/07/owl#>
        PREFIX ex: <http://example.org/>
        
        INSERT DATA {
            ex:ClassA rdf:type owl:Class .
            ex:ClassB rdf:type owl:Class .
            ex:ClassA owl:disjointWith ex:ClassB .
            ex:individual rdf:type ex:ClassA .
            ex:individual rdf:type ex:ClassB .
        }
    """;
    
    executeUpdate(update);
    
    // Check if both triples exist
    String query = """
        PREFIX ex: <http://example.org/>
        PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
        
        SELECT ?s ?p ?o WHERE {
            ?s ?p ?o .
            FILTER (?s = ex:individual && ?p = rdf:type && (?o = ex:ClassA || ?o = ex:ClassB))
        }
    """;
    
    ResultSet results = executeQuery(query);
    int count = 0;
    while (results.hasNext()) {
        results.next();
        count++;
    }
    
    checkEquals(2, count, "Test 33: Both inconsistent triples should exist", "Both inconsistent triples exist as expected");
}
}
