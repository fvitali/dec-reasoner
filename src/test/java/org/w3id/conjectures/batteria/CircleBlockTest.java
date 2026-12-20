/*
 * SPDX-License-Identifier: MIT
 * CircleBlockTest.java - the circles of citations go one step down and then stop.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Harness.worldRows;

import java.time.Duration;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The rule of the user (reasoner/ARCHITETTURA.md, "Circoli di citazione"): worlds that cite each other
 * (or one that cites itself) are a group, found before any copy is built. The absolute worlds (the named graphs in the
 * context of the reality) are never circular. Along a chain of contexts a citation of a world of the group is expanded
 * once, as a normal counterpart; the next citation of a world of the group is a circular counterpart,
 * {@code dec:circularWorld} with {@code dec:counterpartOf}, shown as declared. The counterparts are found through
 * {@code dec:counterpartOf}, never by their names. Plain tests through SPARQL, with the RDFS profile.
 */
class CircleBlockTest {
	/** Tight ceiling: the cost of a circle does not depend on the number of paths. The evaluation takes about 30 ms: a tenfold slowdown must fail. */
	private static final Duration CEILING = Duration.ofMillis(250);

	/** Loads a small circle once, so that the first loading of Jena and of the reasoner is not counted in the timed evaluation. */
	@BeforeAll
	static void warmUp() {
		Circles.count(Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :w1") + world(":w1", t(":Bob :knows :w2")) + world(":w2", t(":Carl :knows :w1"))));
	}

	/**
	 * Eight worlds that all cite each other: no absolute world is circular, the first step is a normal counterpart (so each
	 * world holds what the others declare), the second is circular (8 worlds, 7 others cited by each: 56, one circular counterpart for each ordered pair of
	 * different worlds; it was 448 before the decision of 2026-11-29, which has a counterpart only where it differs from the graph and makes equal occurrences one), and
	 * the evaluation is fast.
	 */
	@Test
	void eightWorldsCitingEachOther_firstStepIsNormalSecondIsCircularAndFast() {
		StringBuilder data = new StringBuilder(GOV + t(":Alice :knows :g1"));
		String[] names = new String[8];
		for (int i = 1; i <= 8; i++) {
			names[i - 1] = "g" + i;
			String[] lines = new String[8];
			int n = 0;
			lines[n++] = t(":s" + i + " :a :b");
			for (int j = 1; j <= 8; j++) {
				if (j != i) {
					lines[n++] = t(":X" + i + "x" + j + " :knows :g" + j);
				}
			}
			data.append(world(":g" + i, lines));
		}
		long start = System.nanoTime();
		Harness h = Harness.fresh(Profile.IR).load(data.toString());
		Set<String> stands = Circles.standFor(h);
		int circular = Circles.count(h);
		long elapsed = System.nanoTime() - start;
		assertEquals(worldRows("g", names), stands, "every world is the target of a circular counterpart");
		assertEquals(8 * 7, circular, "eight worlds, seven others cited by each, one circular counterpart for each ordered pair: occurrences with the same graph, type and permeation are one counterpart");
		assertTrue(Duration.ofNanos(elapsed).compareTo(CEILING) < 0, "evaluation took " + Duration.ofNanos(elapsed).toMillis() + " ms");
		Circles.expectNoAbsoluteCircular(h);
		Circles.expectOnlyCounterparts(h);
		h.expectRoot(":s1 :a :b", true).expectWorld(":g1", ":s1 :a :b", true);
		h.expectWorld(":g1", ":s2 :a :b", true).expectWorld(":g8", ":s1 :a :b", true);
	}

	/**
	 * The lawful case (user): "Alice believes that Bruno believes that Alice believes" with distinct graphs.:ga
	 * cites :gb, :gb cites :ga2, nobody cites back: no circle, and the innermost counterpart is evaluated (its content
	 * rises one level per epistemic link up to the reality).
	 */
	@Test
	void distinctGraphsChain_isNotCircularAndInnerCounterpartIsEvaluated() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :ga")
			+ world(":ga", t(":ga1 :a :b"), t(":Bruno :knows :gb"))
			+ world(":gb", t(":gb1 :a :b"), t(":Alice :knows :ga2"))
			+ world(":ga2", t(":deep :a :b")));
		assertEquals(0, Circles.count(h));
		h.expectWorld(":gb", ":deep :a :b", true).expectWorld(":ga", ":deep :a :b", true).expectRoot(":deep :a :b", true);
		h.expectWorld(":ga", ":gb1 :a :b", true).expectRoot(":gb1 :a :b", true);
	}

	/**
	 * A world of a group that cites also a world outside it: the outside citation is a normal occurrence that is
	 * evaluated (here it is the world itself), the first step into the group is normal and its content rises, the second is circular.
	 */
	@Test
	void circleWorldCitingOutside_evaluatesTheOutsideCitationAndOnlyTheSecondStepIsCircular() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :g1")
			+ world(":g1", t(":s1 :a :b"), t(":Bruno :knows :g2"), t(":Carl :knows :out"))
			+ world(":g2", t(":s2 :a :b"), t(":Dora :knows :g1"))
			+ world(":out", t(":o :a :b")));
		assertEquals(worldRows("g", "g1", "g2"), Circles.standFor(h), ":out is not in the group");
		Circles.expectNoAbsoluteCircular(h);
		h.expectWorld(":g1", ":s1 :a :b", true).expectWorld(":g2", ":s2 :a :b", true);
		h.expectWorld(":g1", ":o :a :b", true).expectRoot(":o :a :b", true);
		h.expectWorld(":g1", ":s2 :a :b", true).expectWorld(":g2", ":s1 :a :b", true);
		h.expectWorld(":g2", ":o :a :b", true);
		assertEquals(Set.of(), h.rows("SELECT ?c WHERE { " + Circles.CIRCULAR + " GRAPH dec:counterparts { ?c dec:counterpartOf :out } }"), "the counterparts of :out are normal");
		assertEquals(Set.of("?c=urn:example:out"), h.rows("SELECT ?c WHERE { GRAPH :g1 { :Carl :knows ?c } }"), "the outside citation is :out itself: its occurrence holds what :out holds by itself, so it is no counterpart (decision of 2026-11-29)");
	}

	/**
	 * A world outside the group that cites a world of the group is not circular, and receives the cited world's own
	 * content. The entry into the group (a counterpart of :g1 in :h) is not a step inside it: :g2 below it is normal and
	 * its content rises, and the circular counterpart is the next one (see {@code CircleStepsTest}).
	 */
	@Test
	void outsideWorldCitingTheGroup_isNotCircular() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :h")
			+ world(":h", t(":h1 :a :b"), t(":Dora :knows :g1"))
			+ world(":g1", t(":s1 :a :b"), t(":Bruno :knows :g2"))
			+ world(":g2", t(":s2 :a :b"), t(":Carl :knows :g1")));
		assertEquals(worldRows("g", "g1", "g2"), Circles.standFor(h));
		assertEquals(Set.of(), h.rows("SELECT ?c WHERE { " + Circles.CIRCULAR + " GRAPH dec:counterparts { ?c dec:counterpartOf :h } }"), "no counterpart of :h is circular");
		Circles.expectNoAbsoluteCircular(h);
		h.expectRoot(":h a dec:circularWorld", false);
		h.expectWorld(":h", ":h1 :a :b", true).expectWorld(":h", ":s1 :a :b", true);
		h.expectWorld(":h", ":s2 :a :b", true);
	}

	/**
	 * A world that cites itself is the graph itself citing itself (decision of 2026-11-29, "a counterpart exists only if it differs from the graph", and of
	 * 2026-11-30, "a self-citation is the graph itself, with no circle below"): the citation inside the graph names the graph, there is no counterpart, nothing
	 * is circular, and the content is the declared one. With a doxastic and with an epistemic predicate. Before the decision the citation was a counterpart
	 * and the one inside it was circular.
	 */
	@Test
	void selfCitation_isTheGraphItselfWithNoCounterpartAndNoCircle() {
		for (String predicate : new String[] { "knows", "believes" }) {
			Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :" + predicate + " :g")
				+ world(":g", t(":s :a :b"), t(":Bruno :" + predicate + " :g")));
			assertEquals(Set.of(), Circles.standFor(h), predicate);
			assertEquals(0, Circles.count(h), predicate);
			assertEquals(Set.of(), h.rows(Circles.COUNTERPARTS), predicate + ": no counterpart");
			Circles.expectNoAbsoluteCircular(h);
			h.expectWorld(":g", ":s :a :b", true);
			h.expectWorld(":g", ":Bruno :" + predicate + " :g", true);
		}
	}

	/**
	 * Deleting the citation that closes the group leaves a dataset without circular counterparts, and the worlds still
	 * hold what the first step gave them.
	 */
	@Test
	void deletingTheClosingCitation_removesTheCircularCounterparts() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :g1")
			+ world(":g1", t(":s1 :a :b"), t(":Bruno :knows :g2"))
			+ world(":g2", t(":s2 :a :b"), t(":Carl :knows :g1")));
		assertEquals(worldRows("g", "g1", "g2"), Circles.standFor(h));
		h.expectWorld(":g1", ":s2 :a :b", true);
		h.remove(world(":g2", t(":Carl :knows :g1")));
		assertEquals(0, Circles.count(h), "no group, no circular counterpart");
		assertTrue(h.circles().isEmpty(), "nothing to report");
		h.expectWorld(":g1", ":s2 :a :b", true).expectRoot(":s2 :a :b", true);
	}
}
