/*
 * SPDX-License-Identifier: MIT
 * BaseReasonerCounterpartsTest.java - counterparts cases (K group and U06, which depend on owl:sameAs), run with each of the five base reasoners selected through dec:baseReasoner.
 */
package org.w3id.conjectures.batteria;

import static org.w3id.conjectures.batteria.Data.CP;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.w3id.conjectures.batteria.BaseReasoner.EachReasoner;

/**
 * The counterparts cases (K group and U06, which depend on owl:sameAs). The cases of the other areas are in
 * {@link BaseReasonerBatteryTest}, {@link BaseReasonerNestingTest}, {@link BaseReasonerDeletionTest} and
 * {@link BaseReasonerSelectionTest}; why the cases are
 * rewritten and which of them run only their observable part is in {@code docs/materiale/test/ragionatori-2026-11-26.md}.
 * Failures are listed in {@code ragionatori-attesi.tsv} ({@link BaseReasonerOutcome}).
 */
@Tag("ragionatori")
@ExtendWith(BaseReasonerOutcome.class)
class BaseReasonerCounterpartsTest {
	/** Superman can fly. */
	private static final String FLY = ":Superman :can :fly";
	/** Clark Kent works at the Daily Planet. */
	private static final String WORKS = ":ClarkKent :worksAt :DailyPlanet";
	/** The cross substitution of {@code FLY}. */
	private static final String CLARK_FLIES = ":ClarkKent :can :fly";
	/** The cross substitution of {@code WORKS}. */
	private static final String SUPERMAN_WORKS = ":Superman :worksAt :DailyPlanet";
	/** The identity of the two names. */
	private static final String SAME_AS = ":Superman owl:sameAs :ClarkKent";

	/**
	 * An external identity does not leak into a belief: Lois's belief keeps exactly the two written triples, and the
	 * identity stays in R (K01, complete).
	 *
	 * <p>Requirement: R03.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void K01_externalIdentityDoesNotLeakIntoBelief(BaseReasoner reasoner) {
		assertK01(reasoner.fresh().load(f3()));
	}

	/**
	 * An identity declared inside the belief operates there (observable part of K02: the supports have no public
	 * form): both cross substitutions become valid in the belief.
	 *
	 * <p>Requirement: R03.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void K02_localIdentityOperatesLocally(BaseReasoner reasoner) {
		Harness h = reasoner.fresh().load(f3WithView(t(FLY), t(WORKS), t(SAME_AS)));
		h.expectWorld(":loisView", CLARK_FLIES, true).expectWorld(":loisView", SUPERMAN_WORKS, true);
	}

	/**
	 * A local identity in one belief does not affect an identical belief of another actor (observable part of K03:
	 * the identity of an occurrence has no public form).
	 *
	 * <p>Requirement: R03.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void K03_localIdentityOnlyInTheFirstBelief(BaseReasoner reasoner) {
		Harness h = reasoner.fresh().load(f3WithView(t(FLY), t(WORKS), t(SAME_AS)));
		h.load(t(":Perry :believes :perryView") + world(":perryView", t(FLY), t(WORKS)));
		h.expectWorld(":loisView", CLARK_FLIES, true).expectWorld(":loisView", SUPERMAN_WORKS, true);
		h.expectWorld(":perryView", CLARK_FLIES, false).expectWorld(":perryView", SUPERMAN_WORKS, false);
	}

	/**
	 * An identity derived in R, by a functional or an inverse functional property, does not leak into a belief
	 * either (K04, complete).
	 *
	 * <p>Requirement: R03.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void K04_derivedExternalIdentityDoesNotLeak(BaseReasoner reasoner) {
		String functional = t(":identity a owl:FunctionalProperty") + t(":Person1 :identity :Superman") + t(":Person1 :identity :ClarkKent");
		String inverse = t(":ssn a owl:InverseFunctionalProperty") + t(":Superman :ssn :n1") + t(":ClarkKent :ssn :n1");
		for (String derivation : new String[] { functional, inverse }) {
			assertK01(reasoner.fresh().load(f3().replace(t(SAME_AS), "") + derivation));
		}
	}

	/**
	 * With an epistemic link, R infers that Clark Kent flies through the external identity, while the belief itself
	 * does not (K06, complete).
	 *
	 * <p>Requirement: R03.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void K06_epistemicLinkLetsRealityInferButNotTheBelief(BaseReasoner reasoner) {
		Harness h = reasoner.fresh().load(f3().replace(":Lois :believes :loisView", ":Lois :knows :loisView") + GOV);
		h.expectRoot(CLARK_FLIES, true);
		h.expectWorld(":loisView", CLARK_FLIES, false);
	}

	/**
	 * Switching counterparts off and on again gives the same K01 outcomes at the start and at the end (observable part
	 * of U06: the profile recorded with an answer has no public form).
	 *
	 * <p>Requirement: R07,R10.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void U06_changingCounterpartsKeepsTheOutcomes(BaseReasoner reasoner) {
		Harness h = reasoner.fresh().loadFixture("F3.trig");
		assertK01(h);
		h.update("DELETE WHERE { ?x dec:useCounterparts ?v }");
		h.vocabularyRows();
		h.load(CP);
		assertK01(h);
	}

	/**
	 * The F3 fixture (Superman / Clark Kent).
	 *
	 * @return the TriG text
	 */
	private static String f3() {
		return Fixtures.readFixture("F3.trig");
	}

	/**
	 * F3 with the lines of the world {@code :loisView} replaced by the given ones.
	 *
	 * @param lines the lines of the world body
	 * @return the resulting text
	 */
	private static String f3WithView(String... lines) {
		return CP + GOV + t(SAME_AS) + t(":Lois :believes :loisView") + world(":loisView", lines);
	}

	/**
	 * The K01 outcomes: no cross substitution in the belief, identity kept in R.
	 *
	 * @param h the dataset under test
	 */
	private static void assertK01(Harness h) {
		h.expectWorld(":loisView", FLY, true).expectWorld(":loisView", WORKS, true);
		h.expectWorld(":loisView", CLARK_FLIES, false).expectWorld(":loisView", SUPERMAN_WORKS, false);
		h.expectRoot(SAME_AS, true);
	}
}
