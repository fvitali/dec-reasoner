/*
 * SPDX-License-Identifier: MIT
 * WitnessMergeLabTest.java - the worlds of docs/paper/diagnosi-gruppo-full.md section 13 and the ones that try the merge of E08-T125a, cut with the witnesses of OWL Full.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.jena.graph.Graph;
import org.apache.jena.reasoner.Reasoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Hand-made worlds: for each, the cut by groups says what Jena says of the whole or not (the hole of section 13), and the units that {@link WitnessMerge} makes say it. The first six are the ones of the
 * diagnosis (W01, W03, H1, H2) and the critical case of {@code docs/paper/progetto-unione-testimoni.md} (an identity that two groups make together: a value of {@code hasValue} of the witness that an inverse
 * functional property gives the same as a node of another group).
 */
class WitnessMergeLabTest {
	private static final String SOME = ":K a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :q ; owl:someValuesFrom :A ] .\n:A a owl:Class .\n:q a owl:ObjectProperty .\n";
	private static final String MIN = ":K a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :q ; owl:minCardinality \"1\"^^<http://www.w3.org/2001/XMLSchema#nonNegativeInteger> ] .\n:q a owl:ObjectProperty .\n";
	private static final String ALL_C = ":K1 a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :q ; owl:allValuesFrom :C ] .\n:C a owl:Class .\n";
	private static final String BC = ":B a owl:Class ; owl:disjointWith :C .\n";
	private static final String ENUMERATION = ":E a owl:Class ; owl:oneOf ( :m ) .\n:q rdfs:range :E .\n";
	private static final String ALL_E2 = ":K2 a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :q ; owl:allValuesFrom :E2 ] .\n:E2 a owl:Class ; owl:oneOf ( :m2 ) .\n";

	static final String W01 = SOME + ALL_C + BC + ENUMERATION + ":m a :B .\n:x a :K , :K1 .\n";
	static final String W03 = MIN + ALL_C + BC + ENUMERATION + ":m a :B .\n:x a :K , :K1 .\n";
	static final String H1 = SOME + ALL_C + ALL_E2 + BC + ":m2 a :B .\n:x a :K , :K1 , :K2 .\n";
	static final String H2 = SOME + ALL_C + BC + ":y a :B .\n:x a :K , :K1 .\n";
	/** The witness has {@code p v} by {@code hasValue} (its class {@code A}), {@code p} is inverse functional, {@code y} has {@code p v} in another group: the witness is {@code y}, and has {@code C} by the data of {@code x}. */
	static final String CRIT_HASVALUE = SOME + ALL_C + BC + ":p a owl:ObjectProperty , owl:InverseFunctionalProperty .\n:A rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :p ; owl:hasValue :v ] .\n"
		+ ":y :p :v ; a :B .\n:x a :K , :K1 .\n";

	/**
	 * The critical case: an identity that nobody sees in a piece alone. The witness of {@code x} gives {@code x q m} ({@code oneOf3}), {@code q} is inverse functional, {@code y q m} is in the group of {@code m}: only the two
	 * together make {@code x sameAs y}, and then {@code y} is {@code K1} and {@code y q m} gives {@code m} the class {@code C}, which the data of {@code m} deny. No piece has a {@code sameAs} to find; the node {@code m} is the
	 * one that the witness-dependent statement {@code x q m} and the data of the other group share.
	 */
	static final String CRIT_IFP = SOME + ALL_C + BC + ENUMERATION + ":q a owl:InverseFunctionalProperty .\n:m a :B .\n:y :q :m .\n:x a :K , :K1 .\n";
	/** The same with a functional property: {@code z q m} and {@code z q w} make {@code w} the same as {@code m}; the second neighbour {@code z} is in the group of {@code x}. */
	static final String CRIT_FP = SOME + ALL_C + BC + ENUMERATION + ":m a :B .\n:x a :K , :K1 .\n:x :r :z .\n";

	/** A statement derived through the witness that names a node of another group with no identity at all: {@code q} is transitive, the witness has {@code q v} by {@code hasValue}, {@code x q v} follows, and {@code K1} gives {@code v} the class {@code C}. */
	static final String CRIT_TRANS = SOME + ALL_C + BC + ":q a owl:TransitiveProperty .\n:A rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :q ; owl:hasValue :v ] .\n:v a :B .\n:x a :K , :K1 .\n";

	@AfterEach
	void restore() {
		System.clearProperty(Slicing.PROPERTY);
	}

	private static void show(String name, String turtle) {
		Graph world = WitnessMergeKit.world(turtle);
		Reasoner backend = WitnessMergeKit.full();
		WitnessMergeKit.Report report = WitnessMergeKit.checkStable(world, backend, 3);
		System.out.println("LAB " + name + " " + WitnessMergeKit.describe(report));
		assertTrue(report.declined() == null, name + " declined: " + report.declined());
	}

	@Test
	void theWorldsOfTheDiagnosis() {
		show("W01", W01);
		show("W03", W03);
		show("H1", H1);
		show("H2", H2);
		show("CRIT-hasValue", CRIT_HASVALUE);
		show("CRIT-IFP", CRIT_IFP);
		show("CRIT-FP", CRIT_FP);
		show("CRIT-TRANS", CRIT_TRANS);
	}
}
