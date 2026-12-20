/*
 * SPDX-License-Identifier: MIT
 * DecDatasetTestBase.java - shared fixture and helpers of the legacy DecDataset tests.
 */
package org.w3id.conjectures;

import org.apache.jena.reasoner.ReasonerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import static org.junit.jupiter.api.Assertions.*;
import org.apache.jena.update.UpdateRequest;
import org.apache.jena.update.UpdateProcessor;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QuerySolution;
import org.apache.jena.query.ResultSet;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.update.UpdateFactory;
import org.apache.jena.query.QueryFactory;
import java.util.Map;
import java.io.FileOutputStream;
import java.io.FileNotFoundException;
import java.io.PrintStream;
import org.apache.jena.query.ResultSetRewindable;
import org.apache.jena.query.ResultSetFactory;
import org.apache.jena.query.Dataset;
import org.apache.jena.query.DatasetFactory;

/**
 * Fixture and helpers shared by the legacy {@link DecDataset} tests, which were split by theme from the original
 * single class. Every test gets a fresh in-memory dataset with an OWL reasoner; errors are redirected to
 * {@code test_error.log}. The {@code check*} helpers print a message at debug level 1 and then assert.
 */
@SuppressWarnings("unused")
public abstract class DecDatasetTestBase {
	/** Debug level of the test class (position 10 of the logging levels); at 1 or more the checks print their outcome. */
	protected static int debug;
	/** The dataset under test, new for every test. */
	protected DecDataset dataset;
	/** The original standard error, restored after each test. */
	protected PrintStream originalErr;
	/** ANSI escape that resets the terminal style. */
	protected static final String ANSI_RESET = "\u001B[0m";
	/** ANSI escape for red text, used for failures. */
	protected static final String ANSI_RED = "\u001B[31m";
	/** ANSI escape for bold text, used for failures. */
	protected static final String ANSI_BOLD = "\u001B[1m";

	/** Selects plain triples and triples whose object is a quoted triple, over the whole dataset. */
	protected static final String globalRdfStarQuery = """
		PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
		PREFIX owl: <http://www.w3.org/2002/07/owl#>
		PREFIX dec: <http://w3id.org/conjectures/>
		PREFIX : <http://example.org/>
		
		SELECT ?s ?p ?o ?s1 ?p1 ?o1 WHERE {
			{ ?s ?p ?o }
			
		  UNION
			{ ?s ?p << ?s1 ?p1 ?o1 >> }
		}
	""";

	
	/** Selects plain triples and classic reifications, over the whole dataset. */
	protected static final String globalReificationQuery = """
		PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
		PREFIX owl: <http://www.w3.org/2002/07/owl#>
		PREFIX dec: <http://w3id.org/conjectures/>
		PREFIX : <http://example.org/>
		
		SELECT ?s ?p ?o ?subj ?pred ?obj WHERE {
		  { ?s ?p ?o }
			
			UNION
			{ 
				?s ?p ?stmt . 
			 	?stmt rdf:subject ?subj . 
				?stmt rdf:predicate ?pred . 
				?stmt rdf:object ?obj 
			}
		}
	""";

	/** Creates the dataset (in memory, OWL reasoner) and redirects standard error to {@code test_error.log}. */
	@BeforeEach
	
	void setUp() {

		if (debug >= 4) DecUtils.out("\nNew test");
		dataset = new DecDataset(null, false, false, 60000, ReasonerRegistry.getOWLReasoner(),"1");
		debug = DecUtils.getDebugLevel(10); // Position 10 for DecDatasetTest
		try {
			originalErr = System.err;
			System.setErr(new PrintStream(new FileOutputStream("test_error.log")));
		} catch (FileNotFoundException e) {
			
			e.printStackTrace();
		}
	}

	/** Restores the standard error. */
	@AfterEach
	
	void tearDown() {
		if (originalErr != null) {
			System.setErr(originalErr);
		}
	}

	
	/**
	 * Prints the outcome at debug level 1, then asserts the condition.
	 *
	 * @param condition the condition that must hold
	 * @param message the failure message
	 * @param otherwise the line printed when it holds
	 */
	protected void checkTrue(boolean condition, String message, String otherwise) {
		if (debug >= 1) {
			if (!condition) {
				DecUtils.out(ANSI_BOLD + ANSI_RED + "   ERROR: " + message + ANSI_RESET);
			} else {
				
				DecUtils.out("   " + otherwise);
			}
		}	
		
		assertTrue(condition, message);
	}

	
	/**
	 * Prints the outcome at debug level 1, then asserts the condition is false.
	 *
	 * @param condition the condition that must not hold
	 * @param message the failure message
	 * @param otherwise the line printed when it does not hold
	 */
	protected void checkFalse(boolean condition, String message, String otherwise) {
		if (debug >= 1) {
			if (condition) {
				DecUtils.out(ANSI_BOLD + ANSI_RED + "   ERROR: " + message + ANSI_RESET);
		} else {
				
				DecUtils.out("   " + otherwise);
			}
		}
		
		assertFalse(condition, message);
	}

	
	/**
	 * Prints the outcome at debug level 1, then asserts equality.
	 *
	 * @param expected the expected value
	 * @param actual the actual value
	 * @param message the failure message
	 * @param otherwise the line printed when they are equal
	 */
	protected void checkEquals(Object expected, Object actual, String message, String otherwise) {
		if (debug >= 1) {
			if (!expected.equals(actual)) {
				DecUtils.out(ANSI_BOLD + ANSI_RED + "   ERROR: " + message + ANSI_RESET);
			} else {
				
				DecUtils.out("   " + otherwise);
			}
		}
		
		assertEquals(expected, actual, message);
	}

	
	/**
	 * Prints the outcome at debug level 1, then asserts the object is not null.
	 *
	 * @param object the object to check
	 * @param message the failure message
	 * @param otherwise the line printed when it is not null
	 */
	protected void checkNotNull(Object object, String message, String otherwise) {
		if (debug >= 1) {
			if (object == null) {
				DecUtils.out(ANSI_BOLD + ANSI_RED + "   ERROR: " + message + ANSI_RESET);
			} else {
				
				DecUtils.out("   " + otherwise);
			}
		}
		
		assertNotNull(object, message);
	}

	/**
	 * Prints every row of a result set (debug level 4).
	 *
	 * @param rs the rewindable result set
	 */
	protected static void showAll(ResultSetRewindable rs) {
		DecUtils.out(4,
			"====================== content of result set ==========================", 
			rs, 
			"=======================================================================", false
		);
	}


	/**
	 * Runs a SPARQL update on the dataset.
	 *
	 * @param updateQuery the update text
	 */
	protected void executeUpdate(String updateQuery) {
		try {
			UpdateRequest update = UpdateFactory.create(updateQuery);
			UpdateProcessor processor = UpdateExec.dataset(dataset).update(update).build();
			processor.execute();
		} catch (Throwable t) {
			
			throw new RuntimeException("Update failed: " + t.getMessage());
		}
	}

	/**
	 * Runs a SELECT and returns a copy of its results.
	 *
	 * @param queryString the SELECT text
	 * @return the rewindable results
	 */
	protected ResultSetRewindable execSelect(String queryString){
		Dataset ds = DatasetFactory.wrap(dataset);
		try (QueryExecution qx = QueryExecutionFactory.create(QueryFactory.create(queryString), ds)) {
			return ResultSetFactory.copyResults(qx.execSelect());
		}
	}

	
	/**
	 * Runs a SELECT and returns its live results.
	 *
	 * @param queryString the SELECT text
	 * @return the results
	 */
	protected ResultSet executeQuery(String queryString) {
		QueryExecution qexec = QueryExecutionFactory.create(QueryFactory.create(queryString), dataset);
		ResultSet results = qexec.execSelect();
		return results;
	}

	
	/**
	 * Whether some row matches every entry of the pattern: variable name to regular expression ({@code *} matches anything; for {@code g}, an empty value means the default graph).
	 *
	 * @param results the results to scan
	 * @param pattern variable name to regular expression
	 * @return true if a row matches
	 */
	protected boolean matchesPattern(ResultSet results, Map<String, String> pattern) {
		if (debug >= 3) DecUtils.out(pattern );
		while (results.hasNext()) {
			String[] triple = new String[4];
			boolean matches = true;
			boolean special = false;
			QuerySolution soln = results.next();

			String s = DecUtils.replacePrefixes(soln.get("s") != null ? soln.get("s").toString() : "");
			String p = DecUtils.replacePrefixes(soln.get("p") != null ? soln.get("p").toString() : "");
			String o = DecUtils.replacePrefixes(soln.get("o") != null ? soln.get("o").toString() : "");
			String g = DecUtils.replacePrefixes(soln.get("g") != null ? soln.get("g").toString() : "");
			
			for (Map.Entry<String, String> entry : pattern.entrySet()) {
				String key = entry.getKey();
				String value = entry.getValue();
				String nodeStr = soln.get(key) != null ? soln.get(key).toString() : "";
				if (value.equals("*")) continue;
				if (key.equals("g") && value.isEmpty() && nodeStr.isEmpty() ) {
					if (debug >= 3) DecUtils.out("graph is default: " + s + " " + p + " " + o + " (" + g+")");
					continue; 
				} else if (!nodeStr.matches(value)) {
					
					if (debug >= 3 && key.equals("g") && !DecUtils.isTrivial(s)) {
						DecUtils.out("does not match: " + s + " " + p + " " + o + " (" + g+") because " + nodeStr + "	is not " + value);
					}
					
					matches = false;
					break;
				} else {
					
					if (debug >= 3 && key.equals("g") && !DecUtils.isTrivial(s)) 
						DecUtils.out("matches: " + s + " " + p + " " + o + " (" + g+")");
				}
			}
			
			if (matches) {
				if (debug >= 3) DecUtils.out("matches: " + s + " " + p + " " + o + " (" + g+")");
				return true;
			}
		}
		
		return false;
	}
}
