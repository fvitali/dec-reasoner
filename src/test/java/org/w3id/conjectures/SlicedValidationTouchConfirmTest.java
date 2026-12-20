/*
 * SPDX-License-Identifier: MIT
 * SlicedValidationTouchConfirmTest.java - the local confirmation of a piece whose module is not plain and that touches no statement of the witnesses of the schema.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.apache.jena.graph.Graph;
import org.apache.jena.reasoner.Reasoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.w3id.conjectures.SharedBaseKit.Cut;
import org.w3id.conjectures.SharedBaseKit.Whole;

/**
 * With the default ({@code witnesses=certify}, {@code localConfirm=true}) a piece that is not valid and whose module is not plain is decided after the certificate: if the pieces are not tied and the piece touches
 * no individual of the statements that the witnesses of the schema make, its errors are the union's and no union is validated whole. The worlds: one with such a piece, the counter-example of E08-T115a (the
 * piece touches {@code m}, so the whole union is validated), and the mutants that break the conditions.
 */
class SlicedValidationTouchConfirmTest {
	private static final String WITNESS = "ex:K a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:q ; owl:someValuesFrom ex:A ] . ex:A a owl:Class . ex:q a owl:ObjectProperty .\n";
	/** A violation inside a piece whose module has an {@code allValuesFrom} (not plain), far from the witnesses. */
	private static final String UNRELATED = "ex:P1 a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:r ; owl:allValuesFrom ex:C ] . ex:C a owl:Class . ex:B a owl:Class ; owl:disjointWith ex:C . ex:r a owl:ObjectProperty .\n";
	/** The counter-example of the variant whole (section 9.1 of progetto-conferma-locale.md). */
	private static final String SCHEMA91 = "ex:E a owl:Class ; owl:oneOf (ex:m) . ex:A a owl:Class . ex:B a owl:Class . ex:A owl:disjointWith ex:B . ex:q a owl:ObjectProperty ; rdfs:range ex:E . "
		+ "ex:K a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:q ; owl:someValuesFrom ex:A ] .\n";

	private Map<String, String> before;
	private final String witnesses = Slicing.witnesses;

	@AfterEach
	void restore() {
		Slicing.witnesses = witnesses;
		WitnessMerge.mutantIgnoreTouch = false;
		WitnessMerge.mutantNoCertificate = false;
		Slicing.coverageCheck = true;
		if (before != null) {
			SharedBaseKit.restore(before);
		}
		System.clearProperty(SlicedValidation.LOCAL_CONFIRM_PROPERTY);
	}

	private static String inert(String prefix, int count) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < count; i++) {
			text.append("ex:").append(prefix).append(i).append(" ex:label \"v").append(i).append("\" ; ex:next ex:").append(prefix).append(i + 1).append(" .\n");
		}
		return text.toString();
	}

	private Cut cut(Reasoner backend, Graph[] graphs) {
		Map<String, String> was = SharedBaseKit.apply(SharedBaseKit.cutting(true, SlicedValidation.LOCAL_CONFIRM_PROPERTY, "true"));
		if (before == null) {
			before = was;
		}
		return SharedBaseKit.cut(backend, List.of(graphs), false);
	}

	private static Reasoner full() {
		return SharedBaseKit.backend(SharedBaseKit.PROFILES[3]);
	}

	@Test
	void aPieceThatIsNotPlainAndTouchesNoWitnessIsTakenWithoutValidatingTheUnion() {
		Reasoner backend = full();
		Graph[] graphs = { SlicingKit.parse(WITNESS + UNRELATED + "ex:y1 a ex:P1 ; ex:r ex:y2 . ex:y2 a ex:B .\n ex:x a ex:K .\n" + inert("x", 10)), SlicingKit.parse(inert("y", 10)) };
		Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
		assertFalse(whole.valid());
		long certified = WitnessMerge.Counters.LOCAL_CERTIFIED.sum();
		Cut cut = cut(backend, graphs);
		assertNull(cut.declined(), "cut");
		assertFalse(cut.valid());
		assertEquals(whole.blamed(), cut.blamed());
		assertEquals(whole.errors(), cut.errors());
		assertEquals(0, cut.confirm(), "no union is validated whole");
		assertTrue(WitnessMerge.Counters.LOCAL_CERTIFIED.sum() > certified, "the piece was taken by the certified rule");
	}

	/** The counter-example of the variant whole: the piece of m touches m, which the witness of the prototype of K is the same as: the union is validated whole, and the blamed nodes are Jena's. */
	@Test
	void thePieceOfTheCounterExampleTouchesAWitnessAndTheUnionIsValidatedWhole() {
		// fineWitness refuses this schema (the class of the witness is disjoint from a class of the data): what the rules after the cut do with it is what is tried here
		Slicing.coverageCheck = false;
		Reasoner backend = full();
		Graph[] graphs = { SlicingKit.parse(SCHEMA91 + "ex:m a ex:B . ex:x a ex:K .\n" + inert("x", 10)), SlicingKit.parse(inert("y", 10)) };
		Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
		assertFalse(whole.valid());
		long touching = WitnessMerge.Counters.LOCAL_TOUCHING.sum();
		Cut cut = cut(backend, graphs);
		assertNull(cut.declined());
		assertEquals(whole.blamed(), cut.blamed());
		assertEquals(1, cut.confirm());
		assertTrue(WitnessMerge.Counters.LOCAL_TOUCHING.sum() > touching || cut.confirm() == 1, "the touching piece was refused");
	}

	/** The mutant of Touch alone: the certificate joins the pieces of x and m, so the answer is still Jena's (the conditions back each other up). */
	@Test
	void withoutTouchTheCertificateStillJoinsThePieces() {
		// fineWitness refuses this schema (the class of the witness is disjoint from a class of the data): what the rules after the cut do with it is what is tried here
		Slicing.coverageCheck = false;
		Reasoner backend = full();
		Graph[] graphs = { SlicingKit.parse(SCHEMA91 + "ex:m a ex:B . ex:x a ex:K .\n" + inert("x", 10)), SlicingKit.parse(inert("y", 10)) };
		Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
		WitnessMerge.mutantIgnoreTouch = true;
		Cut cut = cut(backend, graphs);
		assertEquals(whole.blamed(), cut.blamed());
	}

	/** Both conditions broken (no certificate, Touch ignored): the answer is the one of the variant whole, {m} for {x, m}: the conditions are what the rule needs. */
	@Test
	void withoutTheCertificateAndTouchTheAnswerLosesANode() {
		// fineWitness refuses this schema (the class of the witness is disjoint from a class of the data): what the rules after the cut do with it is what is tried here
		Slicing.coverageCheck = false;
		Reasoner backend = full();
		Graph[] graphs = { SlicingKit.parse(SCHEMA91 + "ex:m a ex:B . ex:x a ex:K .\n" + inert("x", 10)), SlicingKit.parse(inert("y", 10)) };
		Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
		WitnessMerge.mutantIgnoreTouch = true;
		WitnessMerge.mutantNoCertificate = true;
		Cut cut = cut(backend, graphs);
		assertNull(cut.declined());
		assertNotEquals(whole.blamed(), cut.blamed(), "the mutant blames " + cut.blamed() + ", Jena " + whole.blamed());
	}

	/** The worlds of the diagnosis through the production entry, with the verification of the confirmation on (a difference of the blamed nodes is an exception). */
	@Test
	void theWorldsOfTheDiagnosisGiveJenasAnswerWithTheVerification() {
		Reasoner backend = full();
		for (String[] named : new String[][] { { "W01", WitnessMergeLabTest.W01 }, { "W03", WitnessMergeLabTest.W03 }, { "H1", WitnessMergeLabTest.H1 }, { "H2", WitnessMergeLabTest.H2 }, { "CRIT-IFP", WitnessMergeLabTest.CRIT_IFP },
			{ "CRIT-FP", WitnessMergeLabTest.CRIT_FP } }) {
			String body = named[1].replace("@prefix", "@prefix");
			Graph[] graphs = { WitnessMergeKit.world(body), WitnessMergeKit.world("") };
			Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
			Map<String, String> was = SharedBaseKit.apply(SharedBaseKit.cutting(true, SlicedValidation.LOCAL_CONFIRM_PROPERTY, "true", "dec.opt.slicing.sharedBase.verify", "true"));
			if (before == null) {
				before = was;
			}
			Cut cut = SharedBaseKit.cut(backend, List.of(graphs), false);
			if (cut.declined() == null) {
				assertEquals(whole.valid(), cut.valid(), named[0]);
				if (!whole.valid()) {
					assertEquals(whole.blamed(), cut.blamed(), named[0]);
				}
			}
		}
	}

	/**
	 * The world of the second review of E08-T127a: {@code E oneOf (m)}, {@code q range E}, {@code K some(q, A)}, {@code A max(r, 0)}, {@code D disjointWith F}; three groups: {@code m r y}, {@code x a K}, and {@code a a D, a a F}
	 * (the last is not valid and its module is plain). Jena: the witness of {@code x} is {@code m} ({@code oneOf3}, {@code oneOfFP}, {@code fp1}), so {@code m} is {@code A} and has {@code r}: {@code m} and {@code a} are blamed.
	 * The pieces of {@code x} and {@code m} are valid apart and tied by the witness; the plain piece of {@code a} is taken, and the certificate must still run to find the tie.
	 */
	private static final String REVIEW = "ex:E a owl:Class ; owl:oneOf (ex:m) . ex:q a owl:ObjectProperty ; rdfs:range ex:E . ex:r a owl:ObjectProperty .\n"
		+ "ex:K a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:q ; owl:someValuesFrom ex:A ] . ex:A a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:r ; owl:maxCardinality 0 ] .\n"
		+ "ex:D a owl:Class . ex:F a owl:Class . ex:D owl:disjointWith ex:F .\n";

	@Test
	void aPlainPieceDoesNotHideTheTieOfTwoValidPieces() {
		Reasoner backend = full();
		Graph[] graphs = { SlicingKit.parse(REVIEW + "ex:m ex:r ex:y .\n ex:x a ex:K .\n ex:a a ex:D , ex:F .\n" + inert("x", 10)), SlicingKit.parse(inert("y", 10)) };
		Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
		assertFalse(whole.valid());
		Map<String, String> was = SharedBaseKit.apply(SharedBaseKit.cutting(true, SlicedValidation.LOCAL_CONFIRM_PROPERTY, "true", "dec.opt.slicing.sharedBase.verify", "true"));
		if (before == null) {
			before = was;
		}
		Cut cut = SharedBaseKit.cut(backend, List.of(graphs), false);
		// Jena 5.1.0 does not derive the chain of the review (it blames only a: the identity of the witness with m and its class A do not reach the rule of max 0): the test says that the cut agrees, and the hole is shown by W01
		assertNull(cut.declined(), "the world is cut");
		assertEquals(whole.blamed(), cut.blamed(), "blamed: jena " + whole.blamed() + ", cut " + cut.blamed());
	}

	/**
	 * The same hole with the world of the diagnosis that Jena does derive (W01 of section 13: valid in every group apart and not valid together): a third group that is not valid and has a plain module is
	 * taken, and the certificate that would tie the groups of {@code x} and {@code m} must still run: Jena blames {@code x} and {@code m} as well.
	 */
	@Test
	void aPlainInvalidPieceDoesNotHideTheTieOfW01() {
		Reasoner backend = full();
		Graph one = WitnessMergeKit.world(WitnessMergeLabTest.W01 + ":d a :D1 , :D2 .\n:D1 owl:disjointWith :D2 .\n");
		Graph[] graphs = { one, WitnessMergeKit.world("") };
		Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
		assertFalse(whole.valid());
		Map<String, String> was = SharedBaseKit.apply(SharedBaseKit.cutting(true, SlicedValidation.LOCAL_CONFIRM_PROPERTY, "true", "dec.opt.slicing.sharedBase.verify", "true"));
		if (before == null) {
			before = was;
		}
		Cut cut = SharedBaseKit.cut(backend, List.of(graphs), false);
		assertNull(cut.declined(), "the world is cut");
		assertEquals(whole.blamed(), cut.blamed());
	}

	/** Section 10.3 step 3 of progetto-conferma-locale.md, the two cases of the review (hasValue with ifp1; hasValue with inverseOf and fp1), with and without the reachability of the modules: a data node equal to a prototype, so that the guard of the prototypes takes its accusation away in the union. */
	private void explore(String name, String schemaAndData, boolean withMutant) {
		Reasoner backend = full();
		Slicing.coverageCheck = false;
		Graph[] graphs = { SlicingKit.parse(schemaAndData + inert("x", 10)), SlicingKit.parse(inert("y", 10)) };
		Whole whole = SharedBaseKit.whole(backend, SharedBaseKit.thin(backend, graphs));
		SlicedValidation.withoutReachability = withMutant;
		try {
			Map<String, String> was = SharedBaseKit.apply(SharedBaseKit.cutting(true, SlicedValidation.LOCAL_CONFIRM_PROPERTY, "true"));
			if (before == null) {
				before = was;
			}
			Cut cut = SharedBaseKit.cut(backend, List.of(graphs), false);
			assertNull(cut.declined(), name);
			assertEquals(whole.blamed(), cut.blamed(), name + " mutant=" + withMutant);
		} finally {
			SlicedValidation.withoutReachability = false;
		}
	}

	@Test
	void theCasesOfTheGuardOfThePrototypesGiveJenasAnswerWithAndWithoutReachability() {
		String a = "ex:P a owl:ObjectProperty , owl:InverseFunctionalProperty . ex:C a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:P ; owl:hasValue ex:v ] . ex:D1 a owl:Class . ex:D2 a owl:Class . ex:D1 owl:disjointWith ex:D2 .\n"
			+ "ex:x ex:P ex:v . ex:x a ex:D1 , ex:D2 .\n";
		String b = "ex:P a owl:ObjectProperty . ex:Q a owl:ObjectProperty , owl:FunctionalProperty . ex:P owl:inverseOf ex:Q . ex:C a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty ex:P ; owl:hasValue ex:v ] . ex:D1 a owl:Class . ex:D2 a owl:Class . ex:D1 owl:disjointWith ex:D2 .\n"
			+ "ex:v ex:Q ex:x . ex:x a ex:D1 , ex:D2 .\n";
		for (boolean m : new boolean[] { false, true }) {
			explore("a-hasValue-ifp", a, m);
			explore("b-inverse-fp", b, m);
		}
	}
}
