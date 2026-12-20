/*
 * SPDX-License-Identifier: MIT
 * CircularWorldTest.java - the qualification dec:circularWorld of the counterparts that re-enter their own group of citations.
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
 * The rule of the user: the qualification
 * {@code <counterpart> a dec:circularWorld} (with {@code dec:counterpartOf}) is in the graph of the world that cites the counterpart
 * (decision of 2026-11-29, "circular in the graph of the container"), for the counterpart that a second citation inside a group of
 * worlds gives; the absolute worlds are never qualified; the first citation inside the group is a normal counterpart, and the
 * circular one shows the content as declared. A world that cites itself is the graph itself: no counterpart, no circle below.
 * Plain tests through SPARQL on
 * the public interface, with the RDFS profile.
 */
class CircularWorldTest {
	/** The name of the circular counterpart of a world. */
	private static final String CIRCULAR_OF_G = "SELECT DISTINCT ?c WHERE { " + Circles.CIRCULAR + " GRAPH dec:counterparts { ?c dec:counterpartOf :g } }";

	/**
	 * N7: a world that attributes itself keeps its content, and the attribution points to the graph itself: no counterpart exists, because the citation inside
	 * the graph holds what the graph holds (decision of 2026-11-29, "a counterpart exists only if it differs from the graph"), and nothing is circular below
	 * it (decision of 2026-11-30, "a self-citation is the graph itself"). Before the decisions the attribution pointed to a normal counterpart and the one
	 * inside it was circular.
	 */
	@Test
	void selfAttribution_isTheGraphItselfAndKeepsItsContent() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :cityChronicle")
			+ world(":cityChronicle", t(":Picasso :painted :Guernica"), t(":Bruno :believes :cityChronicle")));
		h.expectRoot(":cityChronicle a dec:circularWorld", false);
		assertEquals(Set.of(), Circles.standFor(h));
		assertEquals(0, Circles.count(h));
		assertEquals(Set.of(), h.rows(Circles.COUNTERPARTS), "no counterpart");
		Circles.expectNoAbsoluteCircular(h);
		h.expectWorld(":cityChronicle", ":Picasso :painted :Guernica", true);
		h.expectWorld(":cityChronicle", ":Bruno :believes :cityChronicle", true);
		assertEquals(Set.of("?g=urn:example:cityChronicle"), h.rows("SELECT DISTINCT ?g WHERE { GRAPH ?g { ?s ?p ?o } }"), "no counterpart is a listed graph");
	}

	/**
	 * A circular counterpart behaves as a verbatim world: it shows what the graph declares and nothing else, no inference and nothing received. The counterpart of
	 * the first step (normal) does infer and does receive the shared world; the circular one does not. The group is
	 * two worlds that cite each other: a world that cites itself is the graph itself and gives no circular counterpart.
	 */
	@Test
	void theCircularCounterpartBehavesAsAVerbatimWorld() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :g")
			+ world(":g", t(":x a :Cane"), t(":Cane rdfs:subClassOf :Animale"), t(":Bruno :believes :h"), t(":S a dec:sharedWorld"))
			+ world(":h", t(":y a :Gatto"), t(":Carl :believes :g")) + world(":S", t(":s :q :r")));
		String first = h.expectCounterpartCited(":g", ":Bruno :believes", ":h");
		assertFalse(Circles.isCircular(h, "<" + first + ">"), "the first step is a normal counterpart");
		h.expectWorld("<" + first + ">", ":y a :Gatto", true);
		h.expectWorld("<" + first + ">", ":s :q :r", true);
		String second = h.expectCounterpartCited("<" + first + ">", ":Carl :believes", ":g");
		assertTrue(Circles.isCircular(h, "<" + second + ">"), "the second step is circular");
		h.expectWorld("<" + second + ">", ":x a :Cane", true);
		h.expectWorld("<" + second + ">", ":Cane rdfs:subClassOf :Animale", true);
		h.expectWorld("<" + second + ">", ":x a :Animale", false);
		h.expectWorld("<" + second + ">", ":s :q :r", false);
	}

	/**
	 * A group of two (g1 cites g2, g2 cites g1, the reality only g1): the second step is circular for both worlds, with an
	 * epistemic and with a doxastic predicate; neither world is circular.
	 */
	@Test
	void circleOfTwo_theSecondStepIsCircularForBothWorlds() {
		for (String predicate : new String[] { "knows", "believes" }) {
			Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :" + predicate + " :g1")
				+ world(":g1", t(":a :p :b"), t(":Bruno :" + predicate + " :g2"))
				+ world(":g2", t(":c :p :d"), t(":Carl :" + predicate + " :g1")));
			assertEquals(worldRows("g", "g1", "g2"), Circles.standFor(h), predicate);
			Circles.expectNoAbsoluteCircular(h);
			Circles.expectOnlyCounterparts(h);
		}
	}

	/** A chain with no circle is not qualified. */
	@Test
	void chainWithoutCircle_isNotQualified() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :g1")
			+ world(":g1", t(":a :p :b"), t(":Bruno :believes :g2"))
			+ world(":g2", t(":c :p :d"), t(":Carl :believes :g3"))
			+ world(":g3", t(":e :p :f")));
		assertEquals(0, Circles.count(h));
		h.expectWorld(":g3", ":e :p :f", true);
	}

	/**
	 * A group inside a world (h cites g, g and k cite each other): only counterparts of the group are qualified, and the world that leads to the group is
	 * not, nor any counterpart of it. (The group is two worlds: a world that cites itself is the graph itself and gives no circular counterpart, decisions of
	 * 2026-11-29 and 2026-11-30.)
	 */
	@Test
	void circleInsideAWorld_onlyTheCounterpartsOfTheGroupAreQualified() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :h")
			+ world(":h", t(":Bruno :believes :g"))
			+ world(":g", t(":a :p :b"), t(":Carl :believes :k"))
			+ world(":k", t(":c :p :d"), t(":Dora :believes :g")));
		// entered from :h the group is g (first step), then k (normal), and g again is circular (reading I). Every graph of the group is also a world of the reality's context, and there the
		// chain is the other way (k cited by Dora in g, g cited again in k): the counterpart of g inside k has a circular k below it, so it is not the counterpart of g inside h, which has
		// k below it, ordinary. They used to be one counterpart whose view was the one of the first occurrence in the order of the tree, so the circular k was told or not by the
		// name of the world h; now both are told: the counterparts of the group that stand for circular ones are g and k
		assertEquals(worldRows("g", "g", "k"), Circles.standFor(h), "entered from :h the group is g (first step), then k (normal), and g again is circular; entered from :k, g and then k again is circular");
		Circles.expectNoAbsoluteCircular(h);
		h.expectRoot(":h a dec:circularWorld", false);
		assertEquals(Set.of(), h.rows("SELECT ?c WHERE { " + Circles.CIRCULAR + " GRAPH dec:counterparts { ?c dec:counterpartOf :h } }"));
	}

	/**
	 * The group passes through a world with no name, written in rdf-star. A world without a name is only recognised in the
	 * reality, so the chain g, h, g runs below one: the second step in the group is circular (counterparts of g and h), no
	 * absolute world is, and no internal identifier comes out.
	 */
	@Test
	void circleThroughAnUnnamedWorld_rdfStar() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes << :Bruno :knows :g >>")
			+ world(":g", t(":a :p :b"), t(":Carl :knows :h")) + world(":h", t(":c :p :d"), t(":Dora :knows :g")));
		assertEquals(worldRows("g", "g", "h"), Circles.standFor(h));
		Circles.expectNoAbsoluteCircular(h);
		h.assertNoInternalIdentifiers();
		Harness self = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes << :Bruno :knows :g >>") + world(":g", t(":a :p :b"), t(":Carl :knows :g")));
		assertEquals(Set.of(), Circles.standFor(self), "a world that cites itself is the graph itself: no circular counterpart");
		Circles.expectNoAbsoluteCircular(self);
		self.assertNoInternalIdentifiers();
	}

	/** The same groups with the unnamed world written as a reification. */
	@Test
	void circleThroughAnUnnamedWorld_reification() {
		String reified = t(":r a rdf:Statement") + t(":r rdf:subject :Bruno") + t(":r rdf:predicate :knows") + t(":r rdf:object :g") + t(":Alice :believes :r");
		Harness h = Harness.fresh(Profile.IR).load(GOV + reified + world(":g", t(":a :p :b"), t(":Carl :knows :h")) + world(":h", t(":c :p :d"), t(":Dora :knows :g")));
		assertEquals(worldRows("g", "g", "h"), Circles.standFor(h));
		Circles.expectNoAbsoluteCircular(h);
		h.assertNoInternalIdentifiers();
		Harness self = Harness.fresh(Profile.IR).load(GOV + reified + world(":g", t(":a :p :b"), t(":Carl :knows :g")));
		assertEquals(Set.of(), Circles.standFor(self), "a world that cites itself is the graph itself: no circular counterpart");
		Circles.expectNoAbsoluteCircular(self);
		self.assertNoInternalIdentifiers();
	}

	/** Deleting the circular attribution is as if it had never been loaded: the circular counterparts go, in both groups. */
	@Test
	void deletingTheCircularAttribution_removesTheCircularCounterparts() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :g1")
			+ world(":g1", t(":a :p :b"), t(":Bruno :knows :g2"))
			+ world(":g2", t(":c :p :d")));
		assertEquals(0, Circles.count(h), "no group yet");
		h.load(world(":g2", t(":Carl :knows :g1")));
		assertEquals(worldRows("g", "g1", "g2"), Circles.standFor(h));
		h.remove(world(":g2", t(":Carl :knows :g1")));
		assertEquals(0, Circles.count(h), "the circular counterparts are gone");

		Harness self = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :g") + world(":g", t(":a :p :b"), t(":Bruno :believes :g")));
		assertEquals(Set.of(), Circles.standFor(self), "a world that cites itself is the graph itself: no circular counterpart");
		self.remove(world(":g", t(":Bruno :believes :g")));
		assertEquals(0, Circles.count(self));
		self.expectWorld(":g", ":a :p :b", true);
	}

	/**
	 * The qualification is in the graph of the world that cites the circular counterpart, never in the default graph nor in the circular counterpart itself, and
	 * nothing is inferred from it. A ring of two worlds: a world that cites itself gives no circular counterpart.
	 */
	@Test
	void qualification_isInTheGraphOfTheContainerAndDoesNotInfer() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t("dec:circularWorld rdfs:subClassOf :Suspect") + t(":Alice :knows :g")
			+ world(":g", t(":a :p :b"), t(":Bruno :believes :k")) + world(":k", t(":c :p :d"), t(":Carl :believes :g")));
		Set<String> names = h.rows(CIRCULAR_OF_G);
		assertEquals(1, names.size(), "one circular counterpart of :g: " + names);
		String circular = "<" + names.iterator().next().replace("?c=", "") + ">";
		assertFalse(h.askRoot(circular + " a dec:circularWorld"), "not in the default graph");
		h.expectRoot(":g a dec:circularWorld", false);
		assertFalse(h.ask("ASK { GRAPH :g { ?s a dec:circularWorld } }"), "not inside GRAPH :g");
		assertFalse(h.ask("ASK { GRAPH " + circular + " { ?s a dec:circularWorld } }"), "not inside the circular counterpart");
		assertTrue(Circles.isCircular(h, circular), "in the graph of the counterpart that cites it");
		h.expectRoot(":g a :Suspect", false);
		h.expectRoot(circular + " a :Suspect", false);
		assertEquals(Set.of(), h.rows("SELECT ?s WHERE { ?s a :Suspect }"), "nothing is inferred from the qualification");
	}
}
