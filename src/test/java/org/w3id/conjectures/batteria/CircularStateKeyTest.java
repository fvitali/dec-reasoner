/*
 * SPDX-License-Identifier: MIT
 * CircularStateKeyTest.java - what is circular below a counterpart does not depend on the order of the worlds in the file (case CI04 with AN21).
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The reciprocal of two worlds entered from a world outside the group (CI04): {@code a1 believes w0}, {@code w0 { a2 believes g1 }}, {@code g1 { a3 believes g2 }},
 * {@code g2 { a4 believes g1 }}. Reading I of {@code circular-worlds.md} section 5 point 1 (confirmed by the user on 2026-12-13): the entry from outside is not counted, so from {@code w0}
 * the counterparts are {@code g1} (the first step, ordinary), {@code g2} (ordinary) and {@code g1} again, which is the circular one. Every graph of a group is also a world of the reality's
 * context, and below it the chain is another one ({@code g2} cited by {@code g1} is the first step there, {@code g1} cited again is circular, one level earlier): two occurrences of the same
 * graph, type and received content in different chains are different counterparts when what is circular below them is different, so that the view of a counterpart does not say what the
 * first of them in the order of the tree says. A conjectural world that receives the reality builds the same worlds inside itself, in another order of names, and must not change the answer
 * (the case AN21 with CI04 at 1,250 graphs: {@code closing.circular} was true or false by the name of a world foreign to the case).
 */
class CircularStateKeyTest {
	private static String entered() {
		return t(":A1 :believes :w0") + world(":w0", t(":A2 :believes :g1")) + world(":g1", t(":A3 :believes :g2"), t(":g1x :attributedTo :P1"))
			+ world(":g2", t(":A4 :believes :g1"), t(":g1x :attributedTo :P2"));
	}

	/** A conjectural world, which receives the reality: the name decides where it is in the order of the tree. */
	private static String conjecture(String name) {
		return t(":X :supposes :" + name) + world(":" + name, t(":Picture :depicts :Bronze"));
	}

	private static final String TO_G1 = ":A1 :believes ?w1 . GRAPH ?w1 { :A2 :believes ?w2 } ";
	private static final String TO_G2 = TO_G1 + "GRAPH ?w2 { :A3 :believes ?w3 } ";

	@AfterEach
	void clear() {
		System.clearProperty("dec.opt.sharedCounterparts");
	}

	private static void expectReadingI(Harness h, String why) {
		assertTrue(h.ask("ASK { " + TO_G2 + "GRAPH ?w3 { :A4 :believes ?w4 . ?w4 a dec:circularWorld } }"), "the third counterpart is circular: " + why);
		assertFalse(h.ask("ASK { " + TO_G1 + "GRAPH ?w2 { :A3 :believes ?w3 . ?w3 a dec:circularWorld } }"), "the second is an ordinary counterpart: " + why);
		assertTrue(h.ask("ASK { " + TO_G2 + "GRAPH ?w3 { :A4 :believes ?w4 } GRAPH ?w4 { :g1x :attributedTo :P1 } }"), "the circular counterpart shows what g1 declares: " + why);
		assertEquals(Set.of(), h.rows("SELECT ?x WHERE { " + TO_G2 + "GRAPH ?w3 { :A4 :believes ?w4 } GRAPH ?w4 { :g1x :attributedTo :P2 } BIND(1 AS ?x) }"), "and only that: " + why);
	}

	/** Control: the circle entered from outside, alone. */
	@Test
	void enteredAlone() {
		expectReadingI(Harness.fresh(Profile.IR).load(GOV + entered()), "alone");
	}

	/** A conjectural world whose name comes before the worlds of the case, and one whose name comes after: the same answer, with the sharing of the controls on and off. */
	@ParameterizedTest
	@ValueSource(strings = { "Aaa", "zzz", "g0", "w1" })
	void theOrderOfAForeignWorldDoesNotChangeTheAnswer(String name) {
		for (String sharing : new String[] { "true", "false" }) {
			System.setProperty("dec.opt.sharedCounterparts", sharing);
			expectReadingI(Harness.fresh(Profile.IR).load(GOV + entered() + conjecture(name)), "a conjecture called " + name + ", sharing " + sharing);
		}
	}

	/** The same with the controls on, which is where the sharing applies. */
	@ParameterizedTest
	@ValueSource(strings = { "Aaa", "zzz" })
	void withTheControlsOn(String name) {
		for (String sharing : new String[] { "true", "false", "verify" }) {
			System.setProperty("dec.opt.sharedCounterparts", sharing);
			expectReadingI(Harness.fresh(Profile.IR).load(GOV + Diagnoses.CHECK + entered() + conjecture(name)), "controls on, a conjecture called " + name + ", sharing " + sharing);
		}
	}
}
