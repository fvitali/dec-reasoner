/*
 * SPDX-License-Identifier: MIT
 * ClosedForBatteryTest.java - cases C01-C05 of the acceptance battery: existing controls and the closedFor regression.
 */
package org.w3id.conjectures.batteria;

import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Profile.I0;
import static org.w3id.conjectures.batteria.Profile.IO;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Piano_test_DEC.md, section 7. The closedFor control is switched on by the declaration
 * {@code rdf:subject dec:closedFor :value} in R, and G1, G2 are independent doxastic worlds that do not
 * permeate each other. The observed pair is exactly G1/G2: other pairs in the dataset may legitimately disagree.
 * The expected outcomes are the plan's; a case that fails because of the closedFor control is listed in
 * attesi.tsv as a known defect.
 */
@Tag("gruppo-C")
@ExtendWith(ExpectedOutcome.class)
class ClosedForBatteryTest {
	/** The statement that G1 disagrees with G2. */
	private static final String G1_DISAGREES = ":G1 dec:disagreesWith :G2";
	/** The statement that G2 disagrees with G1. */
	private static final String G2_DISAGREES = ":G2 dec:disagreesWith :G1";

	/**
	 * R with the closedFor declaration and two independent doxastic worlds holding the given statements.
	 *
	 * @param profile the profile of the dataset
	 * @param closedFor the closedFor declaration
	 * @param g1 the statements of the first world
	 * @param g2 the statements of the second world
	 * @return this harness, for chaining
	 */
	private static Harness twoWorlds(Profile profile, String closedFor, String g1, String g2) {
		return Harness.fresh(profile).load(GOV + t(closedFor) + t(":X :believes :G1") + t(":Y :believes :G2")
			+ world(":G1", g1) + world(":G2", g2));
	}

	/**
	 * Asserts that G1 and G2 do not disagree, in either direction.
	 *
	 * @param h the dataset under test
	 */
	private static void assertAgreement(Harness h) {
		h.expectRoot(G1_DISAGREES, false).expectRoot(G2_DISAGREES, false);
	}

	/**
	 * Asserts that G1 and G2 disagree, in both directions.
	 *
	 * @param h the dataset under test
	 */
	private static void assertDisagreement(Harness h) {
		h.expectRoot(G1_DISAGREES, true).expectRoot(G2_DISAGREES, true);
	}

	/**
	 * The closedFor control does not report a disagreement between two worlds holding identical values.
	 *
	 * <p>Fixture: closedFor declared in R; G1={item value a}, G2={item value a}, independent doxastic worlds.
	 * Oracle: No {@code dec:disagreesWith} between G1 and G2, in both directions.
	 * Requirement: R09. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0 })
	void C01_identicalValuesDoNotDisagree(Profile profile) {
		assertAgreement(twoWorlds(profile, "rdf:subject dec:closedFor :value", t(":item :value :a"), t(":item :value :a")));
	}

	/**
	 * The closedFor control reports a disagreement between two worlds holding distinct values.
	 *
	 * <p>Fixture: As C01 with a and b.
	 * Oracle: {@code dec:disagreesWith} between G1 and G2, in both directions.
	 * Requirement: R09. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0 })
	void C02_distinctValuesDisagree(Profile profile) {
		assertDisagreement(twoWorlds(profile, "rdf:subject dec:closedFor :value", t(":item :value :a"), t(":item :value :b")));
	}

	/**
	 * Identity in the reality makes two values agree in the legacy profile; with counterparts the outcome
	 * depends on the identity projection.
	 *
	 * <p>Fixture: As C02 with {@code a sameAs b} in R, profile IO.
	 * Oracle: Legacy part: no disagreement (public). The CP=on part is not decided (D01), so the case ends
	 * blocked.
	 * Requirement: R09. Blocked by (D01 (open decision): the case runs up to the step that depends on it.
	 * Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IO })
	void C03_identityInRealityMakesValuesAgree(Profile profile) {
		Harness h = twoWorlds(profile, "rdf:subject dec:closedFor :value", t(":item :value :a"), t(":item :value :b"))
			.load(t(":a owl:sameAs :b"));
		assertAgreement(h);
		throw new BlockedByDecision("D01", "with CP=on the outcome depends on the projection of identities that D01 leaves open (separate test once decided)");
	}

	/**
	 * closedFor compares the sets of values: equal sets agree; after one value is removed from one world they
	 * disagree.
	 *
	 * <p>Fixture: G1 and G2 both {a,b}; then {@code item value b} deleted from G2 with DELETE DATA.
	 * Oracle: No disagreement before the deletion, disagreement after it.
	 * Requirement: R09. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0 })
	void C04_setDifferenceIsDetected(Profile profile) {
		Harness h = twoWorlds(profile, "rdf:subject dec:closedFor :value", t(":item :value :a") + t(":item :value :b"),
			t(":item :value :a") + t(":item :value :b"));
		assertAgreement(h);
		h.update("DELETE DATA { GRAPH :G2 { :item :value :b } }");
		assertDisagreement(h);
	}

	/**
	 * closedFor is symmetric in direction: the same agreement and disagreement properties hold when the closed
	 * side is the object.
	 *
	 * <p>Fixture: {@code rdf:object dec:closedFor :value}; identical then distinct subjects.
	 * Oracle: No disagreement for identical, disagreement for distinct.
	 * Requirement: R09. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0 })
	void C05_objectDirectionIsSymmetric(Profile profile) {
		assertAgreement(twoWorlds(profile, "rdf:object dec:closedFor :value", t(":a :value :item"), t(":a :value :item")));
		assertDisagreement(twoWorlds(profile, "rdf:object dec:closedFor :value", t(":a :value :item"), t(":b :value :item")));
	}
}
