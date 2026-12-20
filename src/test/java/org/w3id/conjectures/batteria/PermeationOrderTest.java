/*
 * SPDX-License-Identifier: MIT
 * PermeationOrderTest.java - the answer of the permeation to the fixed point does not depend on the order of the instructions.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * "Permeation, then reasoning" must reach the same answer whatever the order in which the same instructions are given: written in one text in different orders, or loaded
 * one block after the other in different orders. The data has worlds nested in worlds (an epistemic world that holds a doxastic one that holds a conjectural one), a shared
 * world, a world cited by two contexts, a circle, and a verbatim world. The answer (every graph, the counterparts with their names, and the messages) is compared with the one
 * of the reference order, with the reasoners RDFS and OWL Mini. Plain tests through SPARQL and the public interface.
 */
class PermeationOrderTest {
	/** The blocks of instructions; none is useful alone, and every block can come first. */
	private static List<String> blocks() {
		return List.of(
			GOV + t(":Ada :knows :adasKnowledge") + t(":Ada :believes :adasBeliefs") + t(":Ada :supposes :adasGuess") + t(":Ada :quotes :adasQuotation") + t(":commonRules a dec:sharedWorld"),
			world(":commonRules", t(":Canary rdfs:subClassOf :Bird"), t(":Bird rdfs:subClassOf :Animal")),
			world(":adasKnowledge", t(":Tweety a :Canary"), t(":Bruce :believes :brucesBeliefs")),
			world(":brucesBeliefs", t(":Pip a :Canary"), t(":Carol :supposes :carolsGuess")),
			world(":carolsGuess", t(":Rex a :Canary"), t(":Fay :believes :brucesBeliefs")),
			world(":adasBeliefs", t(":Fido a :Canary"), t(":Dan :knows :dansKnowledge")),
			world(":dansKnowledge", t(":Zoe a :Canary")),
			world(":adasGuess", t(":Luna a :Canary"), t(":Eve :believes :brucesBeliefs")),
			world(":adasQuotation", t(":Mia a :Canary")));
	}

	/** Several orders of the blocks: the reverse, two rotations and two shuffles with a fixed seed. */
	private static List<List<String>> orders() {
		List<String> reference = blocks();
		List<List<String>> orders = new ArrayList<>();
		List<String> reverse = new ArrayList<>(reference);
		Collections.reverse(reverse);
		orders.add(reverse);
		for (int shift : new int[] { 3, 6 }) {
			List<String> rotated = new ArrayList<>(reference);
			Collections.rotate(rotated, shift);
			orders.add(rotated);
		}
		for (long seed : new long[] { 7, 11 }) {
			List<String> shuffled = new ArrayList<>(reference);
			Collections.shuffle(shuffled, new Random(seed));
			orders.add(shuffled);
		}
		return orders;
	}

	private static Harness fresh(BaseReasoner reasoner) {
		return Harness.withReasoner(Profile.IO, reasoner.direct(), reasoner.name());
	}

	private static void expectSame(Harness reference, Harness other, String where) {
		Map<String, Set<String>> expected = reference.snapshot();
		assertEquals(expected.keySet(), other.snapshot().keySet(), where + ": same graphs");
		assertEquals(Set.of(), RoundTripTest.differences(expected, other.snapshot()), where + ": same answer");
		assertEquals(reference.rows(Circles.COUNTERPARTS), other.rows(Circles.COUNTERPARTS), where + ": same counterparts, with the same names");
		assertEquals(reference.rows(Circles.COUNTERPART_CONTENTS), other.rows(Circles.COUNTERPART_CONTENTS), where + ": same content in every counterpart");
		assertEquals(reference.circles(), other.circles(), where + ": same messages");
	}

	/** The reference is not empty and shows what the data must give, so that the comparison is not between two empty answers. */
	private static void expectTheReferenceSaysSomething(Harness h) {
		h.expectWorld(":adasBeliefs", ":Fido a :Animal", true).expectWorld(":adasKnowledge", ":Tweety a :Bird", true).expectWorld(":adasQuotation", ":Mia a :Bird", false);
		h.expectRoot(":Tweety a :Canary", true);
		assertTrue(Circles.count(h) > 0, "the circle of :brucesBeliefs and :carolsGuess gives a circular counterpart");
		assertTrue(!h.rows(Circles.COUNTERPARTS).isEmpty(), "there are counterparts");
	}

	/** The same instructions in one text, written in different orders, give the same answer. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MINI" })
	void oneTextInDifferentOrdersGivesTheSameAnswer(BaseReasoner reasoner) {
		Harness reference = fresh(reasoner).load(String.join("", blocks()));
		expectTheReferenceSaysSomething(reference);
		int n = 0;
		for (List<String> order : orders()) {
			expectSame(reference, fresh(reasoner).load(String.join("", order)), reasoner + " one text, order " + (++n));
		}
	}

	/** The same instructions loaded one block after the other, in different orders, give the same answer. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MINI" })
	void blocksLoadedOneAfterTheOtherInDifferentOrdersGiveTheSameAnswer(BaseReasoner reasoner) {
		Harness reference = fresh(reasoner).load(String.join("", blocks()));
		int n = 0;
		for (List<String> order : orders()) {
			Harness h = fresh(reasoner);
			order.forEach(h::load);
			expectSame(reference, h, reasoner + " block by block, order " + (++n));
		}
	}
}
