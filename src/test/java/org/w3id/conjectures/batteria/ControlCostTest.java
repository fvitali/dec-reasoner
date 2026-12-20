/*
 * SPDX-License-Identifier: MIT
 * ControlCostTest.java - the cost of the global control on worlds that cite each other.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import org.junit.jupiter.api.Test;

/**
 * {@code [] dec:checkInconsistencies true} compares the pairs of every level, and worlds that cite each other have many levels: with n of them there are about n + n^2 + n^3
 * occurrences. Twelve root worlds, hypotheses and beliefs, cite each other; with OWL Full the control took more than the cap of a request (60 s) before E06-T008a, and it takes
 * well under it now. The bounds are far above what the control takes, so that a slow machine does not fail them, and far below what it took.
 */
class ControlCostTest {
	/**
	 * Twelve worlds that cite each other, odd ones believed and even ones supposed.
	 *
	 * @param owl whether every world holds an axiom of OWL and an individual that it holds for
	 * @return the TriG
	 */
	private static String worldsThatCiteEachOther(int n, boolean owl) {
		StringBuilder data = new StringBuilder(GOV).append(t("[] dec:checkInconsistencies true"));
		for (int i = 1; i <= n; i++) {
			data.append(t(":Reporter" + i + (i % 2 == 0 ? " :supposes " : " :believes ") + ":Note" + i));
		}
		for (int i = 1; i <= n; i++) {
			StringBuilder note = new StringBuilder(t(":Thing" + i + " a :Clue"));
			if (owl) {
				note.append(t(":Reporter owl:disjointWith :Superhero")).append(t(":Person" + i + " a :Reporter"));
			}
			for (int j = 1; j <= n; j++) {
				if (j != i) {
					note.append(t(":Editor" + i + (j % 2 == 0 ? " :supposes " : " :believes ") + ":Note" + j));
				}
			}
			data.append(world(":Note" + i, note.toString()));
		}
		return data.toString();
	}

	private static long millisecondsToAnswer(String data) {
		Harness h = Harness.fresh(Profile.IO).load(data);
		long start = System.nanoTime();
		assertEquals(Set0.NONE, h.rows("SELECT ?a ?b WHERE { ?a dec:disagreesWith ?b }"), "the worlds agree");
		return (System.nanoTime() - start) / 1_000_000;
	}

	/** Without anything for the backend in the worlds the backend is not asked: twelve worlds, a fraction of a second. */
	@Test
	void twelveWorldsWithNoAxiomAreChecked_inAFewSeconds() {
		long took = millisecondsToAnswer(worldsThatCiteEachOther(12, false));
		assertTrue(took < 10_000, "took " + took + " ms");
	}

	/** With an axiom of OWL in every world each content is asked once, and the backend reads it without its own axioms: twelve worlds, a few seconds, and inside the cap. */
	@Test
	void twelveWorldsWithAnAxiomEachAreChecked_insideTheCapOfARequest() {
		long took = millisecondsToAnswer(worldsThatCiteEachOther(12, true));
		assertTrue(took < 40_000, "took " + took + " ms");
	}

	/** An empty set of rows, to compare with. */
	private static final class Set0 {
		static final java.util.Set<String> NONE = java.util.Set.of();
	}
}
