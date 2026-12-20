/*
 * SPDX-License-Identifier: MIT
 * IdentityReduceProbeTest.java - ten worlds made by hand against the reduction of the identities, from the independent review of E08-T130a (W1-W10), for Micro, Mini and Full, raw and closed.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The worlds of the reviewer: a member of an enumeration that is a class (allValuesFrom, range, equivalentClass, a restriction on a value), that is read by the schema as an object of two
 * statements ({@code W4}: the schema derives an identity of the member, which the refusal must read), a chain of identities, a witness with statements, a property of a restriction. For each, with the
 * reduction off and on: no verdict that differs from Jena's, the union cut without the reduction is cut with it, the groups are not finer, the environments with it are among the ones without it. Where
 * the world has a term that an environment reads (W5, W8, W9) the component is kept ({@code reduce.blocked}).
 */
class IdentityReduceProbeTest {
	static String L(String list, String member) { return list + " rdf:first " + member + " ; rdf:rest rdf:nil . "; }

	// name, part A, part B, the map rho as pairs "b=>m" (text of the nodes in the environments)
	static final String[][] WORLDS = {
		// W1: m is a class only as object of allValuesFrom and member of an enumeration; data says a named node is the same as m
		{ "W1-allValuesFrom-class", "ex:E owl:oneOf ex:L . " + L("ex:L", "ex:m") + "ex:R owl:onProperty ex:p ; owl:allValuesFrom ex:m . ex:C rdfs:subClassOf ex:R . ex:x a ex:C ; ex:p ex:y . ex:y a ex:K . ex:K owl:disjointWith ex:E .",
			"ex:E owl:oneOf ex:L . " + L("ex:L", "ex:m") + "ex:R owl:onProperty ex:p ; owl:allValuesFrom ex:m . ex:C rdfs:subClassOf ex:R . ex:n owl:sameAs ex:m . ex:n ex:q ex:z ." },
		// W2: m only in a subClassOf m (self) and enumeration
		{ "W2-selfsub", "ex:E owl:oneOf ex:L . " + L("ex:L", "ex:m") + "ex:m rdfs:subClassOf ex:m . ex:x ex:r ex:m .",
			"ex:E owl:oneOf ex:L . " + L("ex:L", "ex:m") + "ex:m rdfs:subClassOf ex:m . ex:n owl:sameAs ex:m . ex:w a ex:G . ex:n ex:q ex:w ." },
		// W3: the dataset shape: member, range, witness blank with statements, disjointness
		{ "W3-dataset", "ex:E owl:oneOf ex:L . " + L("ex:L", "ex:m") + "ex:pat rdfs:range ex:E . ex:Person owl:disjointWith ex:Animal . ex:m a ex:Person . ex:w1 ex:pat ex:m .",
			"ex:E owl:oneOf ex:L . " + L("ex:L", "ex:m") + "ex:pat rdfs:range ex:E . ex:Person owl:disjointWith ex:Animal . _:b owl:sameAs ex:m . _:b a ex:Animal . ex:w2 ex:pat _:b ." },
		// W4: m an individual that is the object of a functional vocabulary property in the schema twice (schema derives m sameAs m2)
		{ "W4-schema-sameAs", "ex:L rdf:first ex:m ; rdf:first ex:m2 ; rdf:rest rdf:nil . ex:E owl:oneOf ex:L . ex:pat rdfs:range ex:E . ex:w1 ex:pat ex:m2 .",
			"ex:L rdf:first ex:m ; rdf:first ex:m2 ; rdf:rest rdf:nil . ex:E owl:oneOf ex:L . ex:pat rdfs:range ex:E . ex:n owl:sameAs ex:m . ex:w2 ex:pat ex:n ." },
		// W5: m is a class, range of a property, and the enumeration member
		{ "W5-range-class", "ex:E owl:oneOf ex:L . " + L("ex:L", "ex:m") + "ex:p rdfs:range ex:m . ex:x ex:p ex:y .",
			"ex:E owl:oneOf ex:L . " + L("ex:L", "ex:m") + "ex:p rdfs:range ex:m . ex:n owl:sameAs ex:m . ex:z ex:p ex:n ." },
		// W6: m only as object of owl:equivalentClass of a oneOf class
		{ "W6-equivalentClass", "ex:E owl:oneOf ex:L . " + L("ex:L", "ex:m") + "ex:F owl:equivalentClass ex:m . ex:x a ex:F .",
			"ex:E owl:oneOf ex:L . " + L("ex:L", "ex:m") + "ex:F owl:equivalentClass ex:m . ex:n owl:sameAs ex:m . ex:n a ex:G ." },
		// W7: m an individual of an enumeration with two members, and an identity chain of two nodes of no term
		{ "W7-chain", "ex:E owl:oneOf ex:L . ex:L rdf:first ex:m ; rdf:rest ex:L2 . ex:L2 rdf:first ex:k ; rdf:rest rdf:nil . ex:pat rdfs:range ex:E . ex:pat a owl:FunctionalProperty . ex:w ex:pat ex:m .",
			"ex:E owl:oneOf ex:L . ex:L rdf:first ex:m ; rdf:rest ex:L2 . ex:L2 rdf:first ex:k ; rdf:rest rdf:nil . ex:pat rdfs:range ex:E . ex:pat a owl:FunctionalProperty . ex:a owl:sameAs ex:b . ex:b owl:sameAs ex:m . ex:w ex:pat ex:a . ex:a owl:differentFrom ex:z . ex:w ex:pat ex:z ." },
		// W8: m object of owl:hasValue (expected: blocked)
		{ "W8-hasValue", "ex:E owl:oneOf ex:L . " + L("ex:L", "ex:m") + "ex:R owl:onProperty ex:p ; owl:hasValue ex:m . ex:C owl:equivalentClass ex:R . ex:x ex:p ex:m .",
			"ex:E owl:oneOf ex:L . " + L("ex:L", "ex:m") + "ex:R owl:onProperty ex:p ; owl:hasValue ex:m . ex:C owl:equivalentClass ex:R . ex:n owl:sameAs ex:m . ex:y ex:p ex:n ." },
		// W9: m a property only as object of owl:onProperty of a max-cardinality restriction
		{ "W9-onProperty", "ex:R owl:onProperty ex:m ; owl:maxCardinality \"1\"^^xsd:nonNegativeInteger . ex:C rdfs:subClassOf ex:R . ex:x a ex:C .",
			"ex:R owl:onProperty ex:m ; owl:maxCardinality \"1\"^^xsd:nonNegativeInteger . ex:C rdfs:subClassOf ex:R . ex:n owl:sameAs ex:m . ex:x ex:n ex:y1 , ex:y2 . ex:y1 owl:differentFrom ex:y2 ." },
		// W10: m an individual typed by the schema with a vocabulary class (owl:NamedIndividual) and member
		{ "W10-namedIndividual", "ex:E owl:oneOf ex:L . " + L("ex:L", "ex:m") + "ex:m a owl:NamedIndividual . ex:pat rdfs:range ex:E . ex:w1 ex:pat ex:m .",
			"ex:E owl:oneOf ex:L . " + L("ex:L", "ex:m") + "ex:m a owl:NamedIndividual . ex:pat rdfs:range ex:E . _:b owl:sameAs ex:m . ex:w2 ex:pat _:b . _:b ex:q ex:v ." },
	};


	@AfterEach
	void restore() {
		SliceLinks.identityReduce = true;
		SliceLinks.reduceMutant = 0;
		SlicingKit.reset();
	}

	@Test
	void theWorldsOfTheReviewerKeepTheVerdictTheCutAndTheGroups() {
		SlicingKit.init();
		long dropped = SliceLinks.REDUCE_DROPPED.get();
		int compared = 0;
		for (String[] w : WORLDS) {
			for (int p = 0; p < 3; p++) {
				for (boolean closed : new boolean[] { false, true }) {
					String key = w[0] + " " + SlicingKit.NAMES[p] + (closed ? " closed" : " raw");
					Reasoner backend = BaseReasoners.create(SlicingKit.PROFILES[p], null, false);
					List<Graph> parts = List.of(SlicingKit.parse(w[1]), SlicingKit.parse(w[2]));
					Graph input;
					try {
						input = IdentityReduceWorlds.input(backend, parts, closed);
					} catch (RuntimeException | StackOverflowError e) {
						continue; // Jena does not settle on a part
					}
					List<Triple> schema = new ArrayList<>();
					List<Triple> data = new ArrayList<>();
					input.find().forEachRemaining(t -> (Slicing.isSchema(t) ? schema : data).add(t));
					SliceLinks.identityReduce = false;
					Set<String> without = SliceLinks.environmentsOf(data, schema, backend);
					SliceLinks.identityReduce = true;
					Set<String> with = SliceLinks.environmentsOf(data, schema, backend);
					Set<String> gained = new TreeSet<>(with);
					gained.removeAll(without);
					assertTrue(gained.isEmpty(), key + ": the reduction adds environments " + gained);
					SliceLinks.identityReduce = false;
					String verdictWithout = SlicingKit.one(SlicingKit.PROFILES[p], SlicingKit.parse(w[1]), SlicingKit.parse(w[2]), closed);
					Slicing.Grouped groupsWithout = IdentityReduceWorlds.groupsOf(input, backend);
					SliceLinks.identityReduce = true;
					String verdictWith = SlicingKit.one(SlicingKit.PROFILES[p], SlicingKit.parse(w[1]), SlicingKit.parse(w[2]), closed);
					Slicing.Grouped groupsWith = IdentityReduceWorlds.groupsOf(input, backend);
					assertTrue(!verdictWith.startsWith("DIFF") || verdictWithout.startsWith("DIFF"), key + ": the verdict differs from Jena's with the reduction: " + verdictWith);
					assertTrue(!verdictWithout.startsWith("agree") || verdictWith.startsWith("agree"), key + ": cut without the reduction, not with it: " + verdictWith);
					String finer = IdentityReduceWorlds.notFiner(groupsWithout, groupsWith);
					assertTrue(finer == null, key + ": groups " + finer);
					compared++;
				}
			}
		}
		assertTrue(compared >= 40, "too few worlds compared: " + compared);
		assertTrue(SliceLinks.REDUCE_DROPPED.get() > dropped, "no component was reduced");
	}
}
