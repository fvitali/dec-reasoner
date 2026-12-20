/*
 * SPDX-License-Identifier: MIT
 * WrittenCircleTest.java - the circles with a negation that the worlds write are told circular and not evaluated.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Harness.worldRows;

import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Decision of the user of 2026-12-15 on the barber (the liar of two worlds): a circle of citations that the worlds write, and that holds a negation (a citation with a delusional
 * predicate between two worlds of the circle), is a paradox. Every world of it is {@code :w a dec:circularWorld} in the default graph, as the liar of one world is
 * ({@link SelfDelusionCircleTest}); a citation of the circle is not evaluated, so the world it cites gets no type, no counterpart, no disagreement and no inconsistency from it, and its
 * content does not rise through it; the statement stays in the graph where it is written. A circle without a negation (Harald and the Gazette), a negation outside the circle, and a
 * circle that is closed only by what the reality says or that a world receives from it (the Modigliani heads) are judged exactly as before. Plain tests through SPARQL, RDFS profile.
 */
class WrittenCircleTest {
	private static final String DECLARATIONS = GOV + t(":implies a dec:epistemicPredicate") + t(":excludes a dec:delusionalPredicate");
	/** The marks of the default graph. */
	private static final String CIRCULAR_ROOT = "SELECT ?w WHERE { ?w a dec:circularWorld }";
	/** Every type of the vocabulary that a graph says about a world inside it. */
	private static final String DEC_TYPES_IN = "SELECT ?s ?t WHERE { GRAPH %s { ?s a ?t FILTER (STRSTARTS(STR(?t), \"http://w3id.org/conjectures/\")) } }";
	/** What the controls compute about the worlds, in any graph. */
	private static final String DISAGREEMENTS = "SELECT ?a WHERE { { ?a dec:disagreesWith ?b } UNION { GRAPH ?g { ?a dec:disagreesWith ?b } } }";
	private static final String JUDGED = "SELECT ?w WHERE { { ?w a ?q } UNION { GRAPH ?g { ?w a ?q } } FILTER (?q IN (dec:delusionalWorld, dec:inconsistentWorld)) }";
	private static final String REPORT = "SELECT ?r WHERE { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent ?c } }";

	private static final String BARBER = DECLARATIONS + t(":Alice :believes :heShavesHimself")
		+ world(":heShavesHimself", t(":rule :implies :heDoesNotShaveHimself"))
		+ world(":heDoesNotShaveHimself", t(":rule :excludes :heShavesHimself"));
	/** Harald and the Gazette: a circle with no negation. */
	private static final String NEWSPAPERS = GOV + t(":Alice :believes :Harald") + t(":Bob :believes :Gazette")
		+ world(":Harald", t(":hs :a :b"), t(":Cat rdfs:subClassOf :Animal"), t(":tom a :Cat"), t(":Ed :knows :Gazette"))
		+ world(":Gazette", t(":gs :a :b"), t(":Dog rdfs:subClassOf :Pet"), t(":rex a :Dog"), t(":Fay :knows :Harald"));

	/** Nothing is computed about the worlds of a circle: no counterpart, no delusion, no disagreement, no report, no type inside the graphs. */
	private static void expectNothingComputed(Harness h, String... graphs) {
		assertEquals(Set.of(), h.rows(Circles.COUNTERPARTS), "no counterpart");
		assertEquals(Set.of(), h.rows(JUDGED), "no delusion and no inconsistency");
		assertEquals(Set.of(), h.rows(DISAGREEMENTS), "no disagreement");
		assertEquals(Set.of(), h.rows(REPORT), "nothing to report");
		for (String graph : graphs) {
			assertEquals(Set.of(), h.rows(String.format(DEC_TYPES_IN, graph)), "no type inside " + graph);
		}
	}

	/**
	 * The barber: each world is circular, and says only what it writes. The reality keeps what it says (Alice believes the first world: doxastic); the second one is cited by no
	 * evaluated citation, so it has only the mark. What the second says (it excludes the first) does not rise into the first.
	 */
	@Test
	void theBarber_bothWorldsAreCircularAndSayOnlyWhatTheyWrite() {
		Harness h = Harness.fresh(Profile.IR).load(BARBER);
		assertEquals(worldRows("w", "heShavesHimself", "heDoesNotShaveHimself"), h.rows(CIRCULAR_ROOT));
		h.expectRoot(":Alice :believes :heShavesHimself", true).expectRoot(":heShavesHimself a dec:doxasticWorld", true);
		h.expectRoot(":heDoesNotShaveHimself a dec:doxasticWorld", false).expectRoot(":heDoesNotShaveHimself a dec:epistemicWorld", false);
		h.expectRoot(":heShavesHimself a dec:delusionalWorld", false).expectRoot(":heDoesNotShaveHimself a dec:delusionalWorld", false);
		h.expectWorld(":heShavesHimself", ":rule :implies :heDoesNotShaveHimself", true).expectWorld(":heShavesHimself", ":rule :excludes :heShavesHimself", false);
		h.expectWorld(":heDoesNotShaveHimself", ":rule :excludes :heShavesHimself", true).expectWorld(":heDoesNotShaveHimself", ":rule :implies :heDoesNotShaveHimself", false);
		expectNothingComputed(h, ":heShavesHimself", ":heDoesNotShaveHimself");
		assertTrue(h.circles().stream().anyMatch(message -> message.contains("written in the worlds")), "the circles say it: " + h.circles());
	}

	/** The same circle with a quoted triple in the way: the first world quotes a belief that cites the second, which denies the first. */
	@Test
	void theBarberWithAQuotedTriple_isTheSame() {
		Harness h = Harness.fresh(Profile.IR).load(DECLARATIONS + t(":Alice :believes :first")
			+ world(":first", t(":Carl :knows << :Dan :believes :second >>"), t(":sFirst :a :b"))
			+ world(":second", t(":Eve :excludes :first"), t(":sSecond :a :b")));
		assertEquals(worldRows("w", "first", "second"), h.rows(CIRCULAR_ROOT));
		h.expectWorld(":first", ":Carl :knows << :Dan :believes :second >>", true).expectWorld(":first", ":sSecond :a :b", false);
		h.expectWorld(":second", ":Eve :excludes :first", true).expectWorld(":second", ":sFirst :a :b", false);
		expectNothingComputed(h, ":first", ":second");
	}

	/** Three worlds in a ring with a negation on the last arc: all three circular, no counterpart, and only the first, which the reality knows, gives to the reality. */
	@Test
	void aRingOfThree_allCircularAndNothingRises() {
		Harness h = Harness.fresh(Profile.IR).load(DECLARATIONS + t(":Alice :knows :g1")
			+ world(":g1", t(":x1 :knows :g2"), t(":s1 :a :b")) + world(":g2", t(":x2 :knows :g3"), t(":s2 :a :b")) + world(":g3", t(":x3 :excludes :g1"), t(":s3 :a :b")));
		assertEquals(worldRows("w", "g1", "g2", "g3"), h.rows(CIRCULAR_ROOT));
		h.expectRoot(":s1 :a :b", true).expectRoot(":s2 :a :b", false).expectRoot(":s3 :a :b", false);
		h.expectWorld(":g1", ":s2 :a :b", false).expectWorld(":g2", ":s3 :a :b", false).expectWorld(":g3", ":s1 :a :b", false);
		h.expectWorld(":g1", ":x1 :knows :g2", true);
		expectNothingComputed(h, ":g1", ":g2", ":g3");
	}

	/** A world of the circle that also cites a world outside it: that citation is evaluated as before (its content rises), the ones of the circle are not. */
	@Test
	void aCircleWithABranch_theBranchIsEvaluatedAsBefore() {
		Harness h = Harness.fresh(Profile.IR).load(DECLARATIONS + t(":Alice :knows :a")
			+ world(":a", t(":x :knows :b"), t(":y :knows :d"), t(":sA :p :q")) + world(":b", t(":z :excludes :a"), t(":sB :p :q")) + world(":d", t(":sD :p :q")));
		assertEquals(worldRows("w", "a", "b"), h.rows(CIRCULAR_ROOT));
		h.expectRoot(":d a dec:circularWorld", false).expectRoot(":sD :p :q", true).expectWorld(":a", ":sD :p :q", true);
		h.expectRoot(":sB :p :q", false).expectWorld(":a", ":sB :p :q", false);
		assertEquals(Set.of(), h.rows("SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g FILTER (?g IN (:a, :b)) } }"), "no counterpart of the worlds of the circle");
	}

	/**
	 * Two cycles that share a world are one strongly connected group: the negation of one suspends the whole group, the plain cycle too. A world that only cites the group from outside
	 * (nothing of the group cites it back) is not in it.
	 */
	@Test
	void twoCyclesThatShareAWorld_theWholeGroupIsSuspended() {
		Harness h = Harness.fresh(Profile.IR).load(DECLARATIONS + t(":Alice :knows :a") + t(":Bob :knows :e")
			+ world(":a", t(":x :knows :b"), t(":sA :p :q")) + world(":b", t(":y :excludes :a"), t(":z :knows :c"), t(":sB :p :q")) + world(":c", t(":w :knows :b"), t(":sC :p :q"))
			+ world(":e", t(":v :knows :a"), t(":sE :p :q")));
		assertEquals(worldRows("w", "a", "b", "c"), h.rows(CIRCULAR_ROOT), "e cites the group and nothing cites e back: it is not circular");
		h.expectWorld(":b", ":sC :p :q", false).expectWorld(":c", ":sB :p :q", false);
		h.expectWorld(":b", ":z :knows :c", true).expectWorld(":c", ":w :knows :b", true);
	}

	/** A circle without a negation (Harald and the Gazette) stays exactly as before: the first step is a counterpart whose content rises, the second step is circular and verbatim. */
	@Test
	void aCircleWithoutNegation_isUnchanged() {
		Harness h = Harness.fresh(Profile.IR).load(NEWSPAPERS);
		assertEquals(Set.of(), h.rows(CIRCULAR_ROOT), "no mark in the default graph");
		assertEquals(worldRows("g", "Harald", "Gazette"), Circles.standFor(h));
		h.expectWorld(":Harald", ":tom a :Animal", true).expectWorld(":Gazette", ":rex a :Pet", true);
		h.expectWorld(":Harald", ":gs :a :b", true).expectWorld(":Harald", ":rex a :Pet", true);
		h.expectWorld(":Gazette", ":hs :a :b", true).expectWorld(":Gazette", ":tom a :Animal", true);
		assertFalse(h.circles().stream().anyMatch(message -> message.contains("written in the worlds")), "no circle is suspended: " + h.circles());
	}

	/** A negation outside the circle suspends nothing: the newspapers cite a world they deny, and the circle between them is judged as before. */
	@Test
	void aNegationOutsideTheCircle_suspendsNothing() {
		Harness h = Harness.fresh(Profile.IR).load(NEWSPAPERS + t(":rejects a dec:delusionalPredicate") + world(":Harald", t(":Ed :rejects :Rumour")) + world(":Rumour", t(":r :a :b")));
		assertEquals(Set.of(), h.rows(CIRCULAR_ROOT), "no mark in the default graph");
		assertEquals(worldRows("g", "Harald", "Gazette"), Circles.standFor(h));
		h.expectWorld(":Harald", ":gs :a :b", true).expectWorld(":Gazette", ":hs :a :b", true);
	}

	/** A world that cites itself with believes is not a circle of the worlds with a negation: it stays as it was. */
	@Test
	void aSelfCitationWithBelieves_staysAsItWas() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + world(":w", t(":a :believes :w")));
		h.expectRoot(":w a dec:circularWorld", false);
	}

	/**
	 * The Modigliani heads: two conjectures contain each other only because each receives the whole reality, which writes the citation of both. No circle of the worlds, no mark in the
	 * default graph; the judgments of the example stand.
	 */
	@Test
	void theModiglianiHeads_areNotACircleOfTheWorlds() {
		Harness h = Harness.fresh(Profile.IR).load(":believes a dec:doxasticPredicate .\n:supposes a dec:conjecturalPredicate .\n:rejects a dec:delusionalPredicate .\n"
			+ ":establishes a dec:epistemicPredicate .\n:Durbe :believes :attribution .\n:Zeri :believes :zeriView .\n:Durbe :supposes :durbeDoubts .\n:Giannini :supposes :gianniniView .\n"
			+ ":investigation :establishes :findings .\nrdf:subject dec:closedFor :carvedBy .\n"
			+ world(":attribution", t(":heads :carvedBy :Modigliani")) + world(":zeriView", t(":Zeri :rejects :attribution"))
			+ world(":durbeDoubts", t(":heads :carvedBy :Modigliani"), t(":zeriView :motivatedBy :ulteriorMotives"))
			+ world(":gianniniView", t(":heads :carvedBy :Modigliani"), t(":heads :demonstrate :sculptingTechnique")) + world(":findings", t(":heads :carvedBy :pranksters")));
		assertEquals(Set.of(), h.rows(CIRCULAR_ROOT), "no mark in the default graph");
		h.expectRoot(":durbeDoubts a dec:delusionalWorld", true).expectRoot(":gianniniView a dec:delusionalWorld", true);
		h.expectRoot(":zeriView a dec:doxasticWorld", true);
	}

	/** The liar of one world stays as it was: circular in the default graph, not delusional, the statement in its graph. */
	@Test
	void theLiarOfOneWorld_staysTheSame() {
		Harness h = Harness.fresh(Profile.IO).load(world(":liar", t(":liar a dec:delusionalWorld")));
		h.expectRoot(":liar a dec:circularWorld", true).expectRoot(":liar a dec:delusionalWorld", false).expectWorld(":liar", ":liar a dec:delusionalWorld", true);
		assertEquals(worldRows("w", "liar"), h.rows(CIRCULAR_ROOT));
	}

	/**
	 * A circle with a negation that opens and closes with INSERT and DELETE: the evaluation after each update is the one of the data as they are (no memory of the circle). Closed, the
	 * second world is circular and its content does not rise; open, it is an epistemic world of the first and its content rises.
	 */
	@Test
	void aCircleThatOpensAndClosesWithUpdates() {
		String back = world(":heDoesNotShaveHimself", t(":rule :excludes :heShavesHimself"));
		Harness h = Harness.fresh(Profile.IR).load(DECLARATIONS + t(":Alice :believes :heShavesHimself")
			+ world(":heShavesHimself", t(":rule :implies :heDoesNotShaveHimself")) + world(":heDoesNotShaveHimself", t(":sSecond :a :b")));
		assertEquals(Set.of(), h.rows(CIRCULAR_ROOT), "open: no circle");
		h.expectWorld(":heShavesHimself", ":sSecond :a :b", true);
		h.load(back);
		assertEquals(worldRows("w", "heShavesHimself", "heDoesNotShaveHimself"), h.rows(CIRCULAR_ROOT), "closed: both circular");
		h.expectWorld(":heShavesHimself", ":sSecond :a :b", false).expectWorld(":heShavesHimself", ":rule :excludes :heShavesHimself", false);
		expectNothingComputed(h, ":heShavesHimself");
		h.remove(back);
		assertEquals(Set.of(), h.rows(CIRCULAR_ROOT), "open again: no circle");
		h.expectWorld(":heShavesHimself", ":sSecond :a :b", true);
		h.load(back);
		assertEquals(worldRows("w", "heShavesHimself", "heDoesNotShaveHimself"), h.rows(CIRCULAR_ROOT), "closed again");
		h.expectWorld(":heShavesHimself", ":sSecond :a :b", false);
	}
}
