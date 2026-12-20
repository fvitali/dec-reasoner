/*
 * SPDX-License-Identifier: MIT
 * CircularWithConjectureTest.java - the circular counterpart does not lose its content because a conjectural world receives the reality.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * The circle of the cases CI02, CI03 and CI05 of the cases of the 2.0: worlds that cite each other, the reality citing the first, so that the first step into the group is an
 * ordinary counterpart and the next one is circular and shows what the graph declares. A conjectural world in the same dataset receives the reality, so it receives the
 * citations the reality has: the counterparts it builds below itself are the same ones (a counterpart is told apart by graph, type and what it receives), and the answer
 * for the circle must be the same with and without it (invariant: the outcome does not depend on worlds foreign to the case). The reality is not a world of its own: it is
 * the union of the epistemic worlds, and the default graph is one of them.
 */
class CircularWithConjectureTest {
	private static final String CONJECTURE = t(":X :supposes :CJ") + world(":CJ", t(":Picture :depicts :Bronze"));
	/** A conjecture cited inside an epistemic world: it comes up to the reality, which cites it, and it receives the reality. */
	private static final String CONJECTURE_BELOW_EPISTEMIC = t(":E :knows :EW") + world(":EW", t(":B :supposes :CJ")) + world(":CJ", t(":Picture :depicts :Bronze"));
	/** A conjecture that cites another conjecture, which receives the reality too. */
	private static final String CONJECTURE_CHAIN = t(":X :supposes :CJ") + world(":CJ", t(":Y :supposes :CK")) + world(":CK", t(":Picture :depicts :Bronze"));

	/** Two worlds that cite each other, the reality cites the first (CI02 with the predicate given, CI05 with an epistemic one). */
	private static String pair(String predicate) {
		return t(":A1 :" + predicate + " :g1") + world(":g1", t(":A2 :" + predicate + " :g2"), t(":g1x :attributedTo :P1")) + world(":g2", t(":A3 :" + predicate + " :g1"), t(":g1x :attributedTo :P2"));
	}

	/** Three worlds in a ring (CI03). */
	private static String ring(String predicate) {
		return t(":A1 :" + predicate + " :g1") + world(":g1", t(":A2 :" + predicate + " :g2"), t(":g1x :attributedTo :P1")) + world(":g2", t(":A3 :" + predicate + " :g3"), t(":g1x :attributedTo :P2"))
			+ world(":g3", t(":A4 :" + predicate + " :g1"), t(":g1x :attributedTo :P3"));
	}

	private static final String TO_G2 = ":A1 :%s ?w1 . GRAPH ?w1 { :A2 :%s ?w2 } ";

	private static String upTo(String predicate, String... steps) {
		return String.format(TO_G2, predicate, predicate) + String.join(" ", steps);
	}

	private static void expectClosing(Harness h, String predicate, String declared, String other) {
		assertTrue(h.ask("ASK { " + upTo(predicate, "GRAPH ?w2 { :A3 :" + predicate + " ?w3 . ?w3 a dec:circularWorld }") + " }"), "the closing citation is circular");
		assertTrue(h.ask("ASK { " + upTo(predicate, "GRAPH ?w2 { :A3 :" + predicate + " ?w3 } GRAPH ?w3 { :g1x :attributedTo " + declared + " }") + " }"), "its declared triples are visible");
		assertEquals(Set.of(), h.rows("SELECT ?x WHERE { " + upTo(predicate, "GRAPH ?w2 { :A3 :" + predicate + " ?w3 } GRAPH ?w3 { :g1x :attributedTo " + other + " } BIND(1 AS ?x)") + " }"), "and only those");
	}

	private static Harness load(String... blocks) {
		return Harness.fresh(Profile.IR).load(GOV + String.join("", blocks));
	}

	/** Control: the circle alone, with each predicate. */
	@Test
	void pairAlone() {
		for (String predicate : new String[] { "believes", "knows" }) {
			expectClosing(load(pair(predicate)), predicate, ":P1", ":P2");
		}
	}

	/** The same circle in a dataset where a conjectural world receives the reality: the circular counterpart keeps what g1 declares. */
	@Test
	void pairWithAConjecture() {
		for (String predicate : new String[] { "believes", "knows" }) {
			expectClosing(load(pair(predicate), CONJECTURE), predicate, ":P1", ":P2");
		}
	}

	/** The conjecture is cited inside an epistemic world, from which it comes up to the reality (the case AN21 with CI04 is the same shape). */
	@Test
	void pairWithAConjectureBelowAnEpistemicWorld() {
		for (String predicate : new String[] { "believes", "knows" }) {
			expectClosing(load(pair(predicate), CONJECTURE_BELOW_EPISTEMIC), predicate, ":P1", ":P2");
		}
	}

	/** Two conjectural worlds, one inside the other: both receive the reality. */
	@Test
	void pairWithAChainOfConjectures() {
		expectClosing(load(pair("believes"), CONJECTURE_CHAIN), "believes", ":P1", ":P2");
	}

	/** The ring of three: the closing citation is the third member of the chain (g1 as written, g2 and g3 below it), and a conjectural world does not take its content away. */
	@Test
	void ringWithAConjecture() {
		for (String conjecture : new String[] { "", CONJECTURE, CONJECTURE_BELOW_EPISTEMIC }) {
			Harness h = load(ring("believes"), conjecture);
			String closing = ":A1 :believes ?w1 . GRAPH ?w1 { :A2 :believes ?w2 } GRAPH ?w2 { :A3 :believes ?w3 . ?w3 a dec:circularWorld } GRAPH ?w3 { :g1x :attributedTo :P3 }";
			assertTrue(h.ask("ASK { " + closing + " }"), "ring with " + (conjecture.isEmpty() ? "nothing else" : conjecture));
		}
	}
}
