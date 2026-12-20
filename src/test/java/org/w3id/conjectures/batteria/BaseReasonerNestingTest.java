/*
 * SPDX-License-Identifier: MIT
 * BaseReasonerNestingTest.java - nesting and permeation cases (N group), run with each of the five base reasoners selected through dec:baseReasoner.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.w3id.conjectures.batteria.Data.CP;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.P;
import static org.w3id.conjectures.batteria.Data.Q;
import static org.w3id.conjectures.batteria.Data.T;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.w3id.conjectures.batteria.BaseReasoner.EachReasoner;

/**
 * The nesting and permeation cases (N group). The cases of the other areas are in
 * {@link BaseReasonerBatteryTest}, {@link BaseReasonerCounterpartsTest}, {@link BaseReasonerDeletionTest} and
 * {@link BaseReasonerSelectionTest}; why the cases are
 * rewritten and which of them run only their observable part is in {@code docs/materiale/test/ragionatori-2026-11-26.md}.
 * Failures are listed in {@code ragionatori-attesi.tsv} ({@link BaseReasonerOutcome}).
 */
@Tag("ragionatori")
@ExtendWith(BaseReasonerOutcome.class)
class BaseReasonerNestingTest {

	/**
	 * A doxastic child of an epistemic parent does not rise (N03, complete).
	 *
	 * <p>Requirement: R06.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void N03_doxasticChildDoesNotRise(BaseReasoner reasoner) {
		Harness h = nested(reasoner, t(":Alice :knows :Gouter") + world(":Gouter", GOV, t(":Bruno :believes :Ginner")) + world(":Ginner", t(P)));
		h.expectRoot(":Bruno :believes :Ginner", true);
		h.expectWorld(":Ginner", P, true).expectWorld(":Gouter", P, false).expectRoot(P, false);
	}

	/**
	 * Cutting one link of a four-world epistemic chain removes the consequences above the cut (N04, complete).
	 *
	 * <p>Requirement: R06.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void N04_cuttingOneLinkRemovesTheConsequences(BaseReasoner reasoner) {
		Harness h = nested(reasoner, t(":A :knows :W1") + world(":W1", GOV, t(":B :knows :W2"))
			+ world(":W2", GOV, t(":C :knows :W3")) + world(":W3", GOV, t(":D :knows :W4")) + world(":W4", t(P)));
		for (String world : List.of(":W1", ":W2", ":W3", ":W4")) {
			h.expectWorld(world, P, true);
		}
		h.expectRoot(P, true);
		h.update("DELETE DATA { GRAPH :W2 { :C :knows :W3 } } ; INSERT DATA { GRAPH :W2 { :C :believes :W3 } }");
		h.expectWorld(":W4", P, true).expectWorld(":W3", P, true);
		h.expectWorld(":W2", P, false).expectWorld(":W1", P, false).expectRoot(P, false);
	}

	/**
	 * A chain of conjectural worlds accumulates the relative realities (N05, complete).
	 *
	 * <p>Requirement: R06.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void N05_conjecturalChainAccumulatesRealities(BaseReasoner reasoner) {
		Harness h = nested(reasoner, t(P) + t(":Alice :supposes :Gouter") + world(":Gouter", GOV, t(Q), t(":Bruno :supposes :Ginner"))
			+ world(":Ginner", GOV, t(T)));
		h.expectWorld(":Ginner", P, true).expectWorld(":Ginner", Q, true).expectWorld(":Ginner", T, true);
		h.expectWorld(":Gouter", P, true).expectWorld(":Gouter", Q, true).expectWorld(":Gouter", T, false);
		h.expectRoot(P, true).expectRoot(Q, false).expectRoot(T, false);
	}

	/**
	 * A doxastic parent blocks the reality for its conjectural child (observable part of N06: the origin of a
	 * statement has no public form).
	 *
	 * <p>Requirement: R06.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void N06_doxasticParentBlocksReality(BaseReasoner reasoner) {
		Harness h = nested(reasoner, t(P) + t(":Alice :believes :Gouter") + world(":Gouter", GOV, t(Q), t(":Bruno :supposes :Ginner"))
			+ world(":Ginner", GOV, t(T)));
		h.expectWorld(":Ginner", Q, true).expectWorld(":Ginner", T, true).expectWorld(":Ginner", P, false);
		h.expectWorld(":Gouter", P, false);
	}

	/**
	 * Consequences travel up and down: an inference in a middle epistemic world rises to R and descends into a
	 * separate conjectural world, whatever the insertion order (N07, complete).
	 *
	 * <p>Requirement: R06,R07.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void N07_consequencesTravelUpAndDown(BaseReasoner reasoner) {
		String structure = t(":A1 :knows :Gmid") + t(":C1 :supposes :Gconj")
			+ world(":Gmid", GOV, t(":A2 :knows :Gleaf"), Data.f2()) + world(":Gleaf", GOV, t(P)) + world(":Gconj", GOV, t(":s0 :a :b"));
		for (boolean reversed : new boolean[] { false, true }) {
			Harness h = reasoner.fresh().load(CP + GOV);
			List<String> blocks = new ArrayList<>(Fixtures.quadBlocks(structure));
			if (reversed) {
				Collections.reverse(blocks);
			}
			h.insertBlocks(blocks);
			h.expectWorld(":Gconj", T, true);
			h.expectWorld(":Gmid", T, true).expectRoot(T, true);
		}
	}

	/**
	 * A doxastic parent of an epistemic child: p reaches the child and the parent but not R (observable part of N01:
	 * the origin of a statement has no public form).
	 *
	 * <p>Requirement: R06.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void N01_doxasticParentOfEpistemicChild(BaseReasoner reasoner) {
		Harness h = nested(reasoner, t(":Alice :believes :Gouter") + world(":Gouter", GOV, t(":Bruno :knows :Ginner")) + world(":Ginner", t(P)));
		h.expectWorld(":Ginner", P, true).expectWorld(":Gouter", P, true).expectRoot(P, false);
	}

	/**
	 * An epistemic parent of an epistemic child: p reaches R through two epistemic links (observable part of N02: the
	 * origin of a statement has no public form).
	 *
	 * <p>Requirement: R06.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void N02_epistemicParentReachesReality(BaseReasoner reasoner) {
		Harness h = nested(reasoner, t(":Alice :knows :Gouter") + world(":Gouter", GOV, t(":Bruno :knows :Ginner")) + world(":Ginner", t(P)));
		h.expectWorld(":Ginner", P, true).expectWorld(":Gouter", P, true).expectRoot(P, true);
	}

	/**
	 * Repeating a query 20 times on a stable dataset gives the same statements (observable part of N09: the count of
	 * worlds and of backend calls have no public form).
	 *
	 * <p>Requirement: R02,R07.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void N09_repeatedQueriesAreStable(BaseReasoner reasoner) {
		Harness h = reasoner.fresh().load(CP + GOV + t(":A1 :knows :Gmid") + t(":C1 :supposes :Gconj")
			+ world(":Gmid", GOV, t(":A2 :knows :Gleaf"), Data.f2()) + world(":Gleaf", GOV, t(P)) + world(":Gconj", GOV, t(":s0 :a :b")));
		Set<String> first = h.vocabularyRows();
		for (int i = 0; i < 20; i++) {
			assertEquals(first, h.vocabularyRows(), "query " + i + " sees the same statements");
		}
	}

	/**
	 * Mutual and self citations between named worlds end with a finite answer (the termination part of N10: what the
	 * semantics should be is blocked by the open decision D02 and is not checked).
	 *
	 * <p>Requirement: R07.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void N10_cyclesOfCitationsFinish(BaseReasoner reasoner) {
		Harness h = nested(reasoner, t(":A :believes :G1") + t(":B :believes :G2")
			+ world(":G1", GOV, t(":C :believes :G2")) + world(":G2", GOV, t(":D :believes :G1"), t(":s :a :b")));
		assertTimeoutPreemptively(Duration.ofSeconds(30), () -> assertDoesNotThrow(h::vocabularyRows), "mutual citation: finite outcome");
		h.load(world(":G1", t(":E :believes :G1")));
		assertTimeoutPreemptively(Duration.ofSeconds(30), () -> assertDoesNotThrow(h::vocabularyRows), "self citation added: finite outcome");
	}

	/**
	 * A dataset with CP=on and the governing predicates in R, loaded with the TriG text.
	 *
	 * @param reasoner the reasoner of the dataset
	 * @param trig TriG text; the default prefixes are available
	 * @return this harness, for chaining
	 */
	private static Harness nested(BaseReasoner reasoner, String trig) {
		return reasoner.fresh().load(CP + GOV + trig);
	}
}
