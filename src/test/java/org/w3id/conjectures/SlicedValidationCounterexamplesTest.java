/*
 * SPDX-License-Identifier: MIT
 * SlicedValidationCounterexamplesTest.java - the counter-examples of an independent tester to the verdict "valid" of the cut validation.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.apache.jena.graph.Node;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The module of the schema of a piece reaches the statements of the schema through all the nodes of the statements but the constants of the rules, so a vocabulary property that the data
 * reach only through a sub-property, an inverse or an equivalent one ({@code rdfs:label} said to be functional, {@code p rdfs:subPropertyOf rdfs:label} in the other part) is in it. The cases C02,
 * C09, C10 and C14 of the tester ({@code resources/controesempi-slicing}) and variants with {@code owl:equivalentProperty}, for Micro, Mini and Full, parts raw and closed: the verdict and the nodes
 * blamed are Jena's. The mutant is the first rule of the module (every name under www.w3.org is a vocabulary and ties nothing): each case must be lost with it.
 */
class SlicedValidationCounterexamplesTest {
	/** The mode of the ties the run was asked for (the default: both). */
	private static final String MODE = Slicing.validationLinkMode;

	/** The cases: a name and the two parts in Turtle. */
	private static final Map<String, String[]> CASES = new java.util.LinkedHashMap<>();

	static {
		CASES.put("C02", new String[] { "ex:p rdfs:subPropertyOf rdfs:label . rdfs:label a owl:FunctionalProperty . ex:x ex:p \"a\" .", "ex:p rdfs:subPropertyOf rdfs:label . rdfs:label a owl:FunctionalProperty . ex:x ex:p \"b\" ." });
		CASES.put("C09", new String[] { "rdfs:label a owl:FunctionalProperty . ex:x ex:p ex:y1 , ex:y2 . ex:y1 owl:differentFrom ex:y2 .", "ex:p rdfs:subPropertyOf rdfs:label ." });
		CASES.put("C10", new String[] { "rdfs:label a owl:FunctionalProperty . ex:x ex:p \"a\" , \"b\" .", "ex:p rdfs:subPropertyOf rdfs:label ." });
		CASES.put("C14", new String[] { "rdfs:seeAlso a owl:FunctionalProperty . ex:y1 ex:p ex:x . ex:y2 ex:p ex:x . ex:y1 owl:differentFrom ex:y2 .", "ex:p owl:inverseOf rdfs:seeAlso ." });
		// identity between the terms used as a class or as a predicate (a rule of equality copies the statements that have them as object or as predicate)
		CASES.put("C20", new String[] { "ex:x a ex:A, ex:C . ex:B owl:disjointWith ex:C .", "ex:A owl:sameAs ex:B ." });
		CASES.put("C21", new String[] { "ex:x ex:p ex:A, ex:B . ex:y a ex:A, ex:C . ex:B owl:disjointWith ex:C .", "ex:p a owl:FunctionalProperty ." });
		CASES.put("C22", new String[] { "ex:x ex:p ex:a, ex:b . ex:a owl:differentFrom ex:b . ex:q a owl:FunctionalProperty .", "ex:p owl:sameAs ex:q ." });
		// builtins that read the graph (countLiteralValues counts the values of a property that no atom of the body names)
		String restriction = "ex:R a owl:Restriction ; owl:onProperty ex:p ; owl:maxCardinality \"1\"^^xsd:nonNegativeInteger . ex:C rdfs:subClassOf ex:R . ";
		CASES.put("C30", new String[] { restriction + "ex:q rdfs:range ex:C . ex:s ex:q ex:x .", "ex:x ex:p \"a\" , \"b\" ." });
		String restriction2 = "ex:R a owl:Restriction ; owl:onProperty ex:p ; owl:maxCardinality \"2\"^^xsd:nonNegativeInteger . ex:C rdfs:subClassOf ex:R . ex:p a owl:DatatypeProperty . ";
		CASES.put("C31", new String[] { restriction2 + "ex:q rdfs:range ex:C . ex:s ex:q ex:x .", "ex:x ex:p \"a\" , \"b\" , \"c\" ." });
		CASES.put("C32", new String[] { restriction + "ex:q2 owl:inverseOf ex:q . ex:q2 rdfs:domain ex:C . ex:s ex:q ex:x .", "ex:x ex:p \"a\" , \"b\" ." });
		// a chain of twelve allValuesFrom: the rules need as many passes as the chain is long (the cut gave up after four)
		StringBuilder chain = new StringBuilder();
		for (int i = 0; i < 12; i++) {
			chain.append("ex:R").append(i).append(" a owl:Restriction ; owl:onProperty ex:P ; owl:allValuesFrom ex:C").append(i + 1).append(" . ex:C").append(i).append(" rdfs:subClassOf ex:R").append(i).append(" . ");
		}
		chain.append("ex:C12 owl:disjointWith ex:E . ex:x0 a ex:C0 . ");
		StringBuilder first = new StringBuilder(chain);
		StringBuilder second = new StringBuilder();
		for (int i = 0; i < 12; i++) {
			(i < 6 ? first : second).append("ex:x").append(i).append(" ex:P ex:x").append(i + 1).append(" . ");
		}
		second.append("ex:x12 a ex:E .");
		CASES.put("C34", new String[] { first.toString(), second.toString() });
		// a functional property whose two values have two values each, seven steps down to two nodes of disjoint classes: the identity travels the whole chain
		StringBuilder fp = new StringBuilder("ex:f a owl:FunctionalProperty . ex:n7_1 a ex:A . ex:n7_2 a ex:B . ex:A owl:disjointWith ex:B . ex:a ex:f ex:n1_1 , ex:n1_2 . ");
		StringBuilder fp2 = new StringBuilder();
		for (int k = 1; k < 7; k++) {
			(k < 4 ? fp : fp2).append("ex:n").append(k).append("_1 ex:f ex:n").append(k + 1).append("_1 . ex:n").append(k).append("_2 ex:f ex:n").append(k + 1).append("_2 . ");
		}
		CASES.put("C33", new String[] { fp.toString(), fp2.toString() });
		CASES.put("C09 equivalent", new String[] { "rdfs:label a owl:FunctionalProperty . ex:x ex:p ex:y1 , ex:y2 . ex:y1 owl:differentFrom ex:y2 .", "ex:p owl:equivalentProperty rdfs:label ." });
		CASES.put("C10 comment", new String[] { "rdfs:comment a owl:FunctionalProperty . ex:x ex:p \"a\" , \"b\" .", "ex:p rdfs:subPropertyOf rdfs:comment ." });
	}

	@AfterEach
	void restore() {
		SlicingKit.reset();
		SlicedValidation.declined = null;
		Slicing.validationLinkMode = MODE;
	}

	private static int differences(String name) {
		String[] parts = CASES.get(name);
		return SlicingKit.run(name, parts[0], parts[1]);
	}

	@Test
	void theCountersExamplesHaveJenasVerdictAndBlamedNodes() {
		for (String name : CASES.keySet()) {
			assertEquals(0, differences(name), name + " differs from Jena on the whole union");
		}
	}

	@Test
	void theCutThatTakesEveryNameUnderW3OrgForAVocabularyLosesEachCase() {
		SlicedValidation.vocabulary = (Node node) -> node.isURI() && node.getURI().startsWith("http://www.w3.org/");
		for (String name : List.of("C02", "C09", "C10", "C14")) {
			assertTrue(differences(name) > 0, name + ": the mutant is not noticed");
		}
	}

	@Test
	void theTiesWrittenByHandBeforeTheRulesWereReadLoseTheIdentityOfClassesAndPredicates() {
		Slicing.validationLinkMode = "hand";
		for (String name : List.of("C20", "C21", "C22")) {
			assertTrue(differences(name) > 0, name + ": the mutant is not noticed");
		}
	}

	@Test
	void theCutThatDoesNotReadTheBuiltinsThatCountValuesLosesTheCardinalityCases() {
		SliceLinks.readCounts = false;
		try {
			for (String name : List.of("C30", "C31", "C32")) {
				assertTrue(differences(name) > 0, name + ": the mutant is not noticed");
			}
		} finally {
			SliceLinks.readCounts = true;
		}
	}

	@Test
	void theCutOfTheChainOfRestrictionsDoesNotDependOnTheOrderOfTheStatements() {
		for (String name : List.of("C33", "C34")) {
			assertEquals(0, differences(name), name);
		}
		// the same content in any order gives the same groups
		String[] parts = CASES.get("C34");
		for (String profile : List.of(SlicingKit.PROFILES[1], SlicingKit.PROFILES[2])) {
			org.apache.jena.reasoner.Reasoner backend = BaseReasoners.create(profile, null, false);
			java.util.Set<java.util.Set<org.apache.jena.graph.Triple>> expected = null;
			for (long seed = 0; seed < 6; seed++) {
				List<org.apache.jena.graph.Triple> all = new java.util.ArrayList<>(SlicingKit.parse(parts[0] + parts[1]).find().toList());
				java.util.Collections.shuffle(all, new java.util.Random(seed));
				org.apache.jena.graph.Graph g = org.apache.jena.sparql.graph.GraphFactory.createDefaultGraph();
				all.forEach(g::add);
				Slicing.Grouped grouped = Slicing.groups(g, backend);
				java.util.Set<java.util.Set<org.apache.jena.graph.Triple>> groups = new java.util.HashSet<>();
				grouped.groups().forEach(group -> groups.add(new java.util.HashSet<>(group)));
				if (expected == null) {
					expected = groups;
				}
				assertEquals(expected, groups, "seed " + seed + " gives other groups");
			}
		}
	}
}
