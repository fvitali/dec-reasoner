/*
 * SPDX-License-Identifier: MIT
 * DecDatasetSameAsTest.java - legacy DecDataset tests: the Superman / Clark Kent cases: owl:sameAs with doxastic, conjectural and epistemic predicates, in RDF-star and in classic reification.
 */
package org.w3id.conjectures;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Order;
import java.util.Map;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.MethodOrderer;

/**
 * Legacy tests on the Superman / Clark Kent cases: {@code owl:sameAs} with doxastic, conjectural and epistemic predicates, in RDF-star and in classic reification.
 * Split by theme from the original {@code DecDatasetTest}: same test methods, assertions and outcomes.
 */
@SuppressWarnings("unused")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class DecDatasetSameAsTest extends DecDatasetTestBase {

	/**
	 * Superman case, RDF-star, doxastic predicate: with {@code superman owl:sameAs ClarkKent}, it is not stated that ClarkKent can fly and LoisLane does not think so.
	 *
	 * <p>Test 24 of the original suite (its assertion messages start with "Test 24:").
	 */
	@Test
	@Order(24)
	
	void test024_RdfStarWithSameAsDoxastic() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 24 testRdfStarWithSameAsDoxastic\n----------------------------");
		
		String update = """
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX owl: <http://www.w3.org/2002/07/owl#>
			PREFIX dec: <http://w3id.org/conjectures/>
			PREFIX : <http://example.org/>
			
			INSERT DATA {
				:thinks a dec:doxasticPredicate .
				:superman owl:sameAs :ClarkKent .
				:LoisLane :thinks << :superman :can :fly >> .
			}
		""";
		
		executeUpdate(update);
		
		checkFalse(matchesPattern(executeQuery(globalRdfStarQuery), Map.of(
			"s", ".*/ClarkKent",
			"p", ".*/can",
			"o", ".*/fly"
		)), "Test 24: It should not be stated that ClarkKent can fly (doxastic case)", "It is not stated that ClarkKent can fly, as expected");
		
		
		checkFalse(matchesPattern(executeQuery(globalRdfStarQuery), Map.of(
			"s", ".*/LoisLane",
			"p", ".*/thinks",
			"s1", ".*/ClarkKent",
			"p1", ".*/can",
			"o1", ".*/fly"
		)), "Test 24: LoisLane should not think ClarkKent can fly", "LoisLane does not think ClarkKent can fly as expected");
	}

	/**
	 * Superman case, RDF-star, conjectural predicate: it is not stated that ClarkKent can fly, and MotherKent supposes it.
	 *
	 * <p>Test 25 of the original suite (its assertion messages start with "Test 25:").
	 */
	@Test
	@Order(25)
	
	public void test025_RdfStarWithSameAsConjectural() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 25 testRdfStarWithSameAsConjectural\n----------------------------");
		
		String update = """
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX owl: <http://www.w3.org/2002/07/owl#>
			PREFIX dec: <http://w3id.org/conjectures/>
			PREFIX : <http://example.org/>
			
			INSERT DATA {
				:supposes a dec:conjecturalPredicate .
				:superman owl:sameAs :ClarkKent .
				:MotherKent :supposes << :superman :can :fly >> .
			}
		""";
		
		executeUpdate(update);
		
		checkFalse(matchesPattern(executeQuery(globalRdfStarQuery), Map.of(
			"s", ".*/ClarkKent",
			"p", ".*/can",
			"o", ".*/fly"
		)), "Test 25: It should not be stated that ClarkKent can fly (conjectural case)", "It is not stated that ClarkKent can fly, as expected");
		
		
		checkTrue(matchesPattern(executeQuery(globalRdfStarQuery), Map.of(
			"s", ".*/MotherKent",
			"p", ".*/supposes",
			"s1", ".*/ClarkKent",
			"p1", ".*/can",
			"o1", ".*/fly"
		)), "Test 25: MotherKent should suppose ClarkKent can fly", "MotherKent supposes ClarkKent can fly as expected");
	}

	/**
	 * Superman case, RDF-star, epistemic predicate: it is stated that ClarkKent can fly, while the second check (message "Superman should not know ClarkKent can fly") looks for the absence of the corresponding Superman statement.
	 *
	 * <p>Test 26 of the original suite (its assertion messages start with "Test 26:").
	 */
	@Test
	@Order(26)
	
	public void test026_RdfStarWithSameAsEpistemic() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 26 testRdfStarWithSameAsEpistemic\n----------------------------");
		
		String update = """
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX owl: <http://www.w3.org/2002/07/owl#>
			PREFIX dec: <http://w3id.org/conjectures/>
			PREFIX : <http://example.org/>
			
			INSERT DATA {
				:knows a dec:epistemicPredicate .
				:superman owl:sameAs :ClarkKent .
				:superman :knows << :superman :can :fly >> .
			}
		""";
		
		executeUpdate(update);
		
		checkTrue(matchesPattern(executeQuery(globalRdfStarQuery), Map.of(
			"s", ".*/ClarkKent",
			"p", ".*/can",
			"o", ".*/fly"
		)), "Test 26: It should be stated that ClarkKent can fly (epistemic case)", "It is stated that ClarkKent can fly, as expected");
		
		
		checkFalse(matchesPattern(executeQuery(globalRdfStarQuery), Map.of(
			"s", ".*/superman",
			"p", ".*/knows",
			"s1", ".*/ClarkKent",
			"p1", ".*/can",
			"o1", ".*/fly"
		)), "Test 26: Superman should not know ClarkKent can fly", "Superman does not know ClarkKent can fly as expected");
	}

	/**
	 * Superman case, classic reification, doxastic predicate: it is not stated that ClarkKent can fly, and LoisLane does not think so.
	 *
	 * <p>Test 27 of the original suite (its assertion messages start with "Test 27:").
	 */
	@Test
	@Order(27)
	
	public void test027_ReifiedTriplesWithSameAsDoxastic() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 27 testReifiedTriplesWithSameAsDoxastic\n----------------------------");
		
		String update = """
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX owl: <http://www.w3.org/2002/07/owl#>
			PREFIX dec: <http://w3id.org/conjectures/>
			PREFIX : <http://example.org/>
			
			INSERT DATA {
				:Statement1 rdf:type rdf:Statement ;
					
					rdf:subject :superman ;
					rdf:predicate :can ;
					rdf:object :fly .
				:LoisLane :thinks :Statement1 .
				:thinks a dec:doxasticPredicate .
				:superman owl:sameAs :ClarkKent .
			}
		""";
		
		executeUpdate(update);
		
		checkFalse(matchesPattern(executeQuery(String.format(globalReificationQuery, "thinks")), Map.of(
			"s", ".*/ClarkKent",
			"p", ".*/can",
			"o", ".*/fly"
		)), "Test 27: It should not be stated that ClarkKent can fly (doxastic case)", "It is not stated that ClarkKent can fly, as expected");
		
		
		checkFalse(matchesPattern(executeQuery(String.format(globalReificationQuery, "thinks")), Map.of(
			"s", ".*/ClarkKent",
			"p", ".*/can",
			"o", ".*/fly"
		)), "Test 27: LoisLane should not think ClarkKent can fly", "LoisLane does not think ClarkKent can fly as expected");
	}

	/**
	 * Superman case, classic reification, conjectural predicate. Disabled in the original suite (not working and very slow); the battery case K09 records why it is not run.
	 *
	 * <p>Test 28 of the original suite (its assertion messages start with "Test 28:").
	 */
	@Test
	@Order(28)
	@Disabled     // Not working and VERY SLOW
	
	public void test028_ReifiedTriplesWithSameAsConjectural() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 28 testReifiedTriplesWithSameAsConjectural\n----------------------------");
		
		String update = """
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX owl: <http://www.w3.org/2002/07/owl#>
			PREFIX dec: <http://w3id.org/conjectures/>
			PREFIX : <http://example.org/>
			
			INSERT DATA {
				:Statement2 rdf:type rdf:Statement ;
					
					rdf:subject :superman ;
					rdf:predicate :can ;
					rdf:object :fly .
				:MotherKent :supposes :Statement2 .
				:supposes a dec:conjecturalPredicate .
				:superman owl:sameAs :ClarkKent .
			}
		""";
		
		executeUpdate(update);
		
		checkFalse(matchesPattern(executeQuery(String.format(globalReificationQuery, "supposes")), Map.of(
			"s", ".*/ClarkKent",
			"p", ".*/can",
			"o", ".*/fly"
		)), "Test 28: It should not be stated that ClarkKent can fly (conjectural case)", "It is not stated that ClarkKent can fly, as expected");
		
		
		checkTrue(matchesPattern(executeQuery(String.format(globalReificationQuery, "supposes")), Map.of(
			"s", ".*/ClarkKent",
			"p", ".*/can",
			"o", ".*/fly"
		)), "Test 28: MotherKent should suppose ClarkKent can fly", "MotherKent supposes ClarkKent can fly as expected");
	}

	/**
	 * Superman case, classic reification, epistemic predicate: it is stated that ClarkKent can fly.
	 *
	 * <p>Test 29 of the original suite (its assertion messages start with "Test 29:").
	 */
	@Test
	@Order(29)
	
	public void test029_ReifiedTriplesWithSameAsEpistemic() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 29 testReifiedTriplesWithSameAsEpistemic\n----------------------------");
		
		String update = """
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX owl: <http://www.w3.org/2002/07/owl#>
			PREFIX dec: <http://w3id.org/conjectures/>
			PREFIX : <http://example.org/>
			
			INSERT DATA {
				:Statement3 rdf:type rdf:Statement ;
					
					rdf:subject :superman ;
					rdf:predicate :can ;
					rdf:object :fly .
				:superman :knows :Statement3 .
				:knows a dec:epistemicPredicate .
				:superman owl:sameAs :ClarkKent .
			}
		""";
		
		executeUpdate(update);
		
		checkTrue(matchesPattern(executeQuery(String.format(globalReificationQuery, "knows")), Map.of(
			"s", ".*/ClarkKent",
			"p", ".*/can",
			"o", ".*/fly"
		)), "Test 29: It should be stated that ClarkKent can fly (epistemic case)", "It is stated that ClarkKent can fly, as expected");
		
	}

	/**
	 * Superman case, classic reification, with the same data as test 29: it is stated that ClarkKent can fly.
	 *
	 * <p>Test 30 of the original suite (its assertion messages start with "Test 30:").
	 */
	@Test
	@Order(30)
	
	public void test030_ReifiedTriplesWithSameAsNirvana() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 30 testReifiedTriplesWithSameAsNirvana\n----------------------------");
		
		String update = """
			PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
			PREFIX owl: <http://www.w3.org/2002/07/owl#>
			PREFIX dec: <http://w3id.org/conjectures/>
			PREFIX : <http://example.org/>
			
			INSERT DATA {
				:Statement4 rdf:type rdf:Statement ;
					
					rdf:subject :superman ;
					rdf:predicate :can ;
					rdf:object :fly .
				:superman :knows :Statement4 .
				:knows a dec:epistemicPredicate .
				:superman owl:sameAs :ClarkKent .
			}
		""";
		
		executeUpdate(update);
		
		checkTrue(matchesPattern(executeQuery(String.format(globalReificationQuery, "knows")), Map.of(
			"s", ".*/ClarkKent",
			"p", ".*/can",
			"o", ".*/fly"
		)), "Test 30: It should be stated that ClarkKent can fly (epistemic case)", "It is stated that ClarkKent can fly, as expected");
	}
}
