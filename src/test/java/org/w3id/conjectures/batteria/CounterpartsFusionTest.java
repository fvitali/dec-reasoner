/*
 * SPDX-License-Identifier: MIT
 * CounterpartsFusionTest.java - a counterpart exists only if it is different, occurrences with the same key are one, and it has a readable label.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.time.Duration;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Decision of the user of 2026-11-29 (PM-7-294..296): a counterpart is defined by the graph, the type it has in the context and what it receives by permeation
 * (the content it starts from is always the declared one); two occurrences with the same key are one counterpart, evaluated once, with one name; and when the key
 * gives the same closed content as the graph by itself the counterpart does not exist and the statement that cites it keeps the name of the graph. When it exists
 * it has a readable label in the graph {@code dec:counterparts}, in English: {@code <graph> according to <agent>}. Plain tests through SPARQL on the public interface.
 *
 * <p>The scenario is a diamond: Alice believes {@code :top}, in which A believes {@code :a} and B believes {@code :b}; in {@code :a} Carol believes {@code :c}, in
 * {@code :b} Dave does. A shared world {@code :sh}, cited in both, gives its content to the world they cite there, so that {@code :c} in {@code :a} and in
 * {@code :b} is not the graph {@code :c} by itself, and is the same in both.
 */
class CounterpartsFusionTest {
	private static final String OF_C = "SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf :c } }";

	/** The diamond, with the shared world cited in {@code :a} and {@code :b} or without it. */
	private static String diamond(boolean withShared) {
		String shares = withShared ? t(":sh a dec:sharedWorld") : "";
		return GOV + t(":Alice :believes :top") + world(":top", t(":A :believes :a"), t(":B :believes :b"))
			+ world(":a", t(":Carol :believes :c"), shares) + world(":b", t(":Dave :believes :c"), shares)
			+ world(":c", t(":x :p :y")) + (withShared ? world(":sh", t(":rule :v :shared")) : "");
	}

	/** Two contexts that give the same to the world they cite are one counterpart: one name, whichever way it is reached, holding what both give. */
	@Test
	void theSameKeyInTwoContextsIsOneCounterpart() {
		Harness h = Harness.fresh(Profile.IR).load(diamond(true));
		Set<String> of = h.rows(OF_C);
		assertEquals(1, of.size(), "c in a and c in b receive the same shared world: " + of);
		String inA = h.expectCounterpart(h.citedIn(":a", ":Carol :believes"));
		String inB = h.expectCounterpart(h.citedIn(":b", ":Dave :believes"));
		assertEquals(inA, inB, "the attributions of the two contexts point to the same name");
		assertTrue(inA.startsWith(Harness.COUNTERPART_NAMESPACE), inA);
		h.expectWorld("<" + inA + ">", ":x :p :y", true).expectWorld("<" + inA + ">", ":rule :v :shared", true);
		h.expectWorld(":c", ":rule :v :shared", false);
		h.assertNoInternalIdentifiers();
	}

	/** The same diamond with nothing received: c in a and in b hold what c holds by itself, so there is no counterpart and both citations keep the name of the graph. */
	@Test
	void theSameKeyThatHoldsWhatTheGraphHoldsIsNoCounterpart() {
		Harness h = Harness.fresh(Profile.IR).load(diamond(false));
		assertEquals(Set.of(), h.rows("SELECT ?c ?g WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }"), "no counterpart at all");
		assertEquals("urn:example:c", h.expectNotCounterpart(h.citedIn(":a", ":Carol :believes")));
		assertEquals("urn:example:c", h.expectNotCounterpart(h.citedIn(":b", ":Dave :believes")));
		assertEquals("urn:example:a", h.expectNotCounterpart(h.citedIn(":top", ":A :believes")));
		assertTrue(h.askGraph(":a", ":c a dec:doxasticWorld"), "the type of c in a is in the graph of a, with the name of the graph");
		assertTrue(h.askGraph(":b", ":c a dec:doxasticWorld"));
		assertTrue(h.askRoot(":c a dec:doxasticWorld"), "and in the reality c is a doxastic world too, because a cognitive predicate cites it, there or in a world");
	}

	/**
	 * The key is the graph, the type and the permeation received, not the graph alone: the same graph cited with a different type in two contexts gives two counterparts,
	 * with two names and two contents (the doxastic one receives only the shared world, the conjectural one also the content of the world that cites it), even though both
	 * differ from the graph. A key made of the graph only would fuse them.
	 */
	@Test
	void theSameGraphWithADifferentTypeInTwoContextsIsTwoCounterparts() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes :top") + world(":top", t(":A :believes :a"), t(":B :believes :b"))
			+ world(":a", t(":Carol :believes :c"), t(":sh a dec:sharedWorld"), t(":fa :p :qa")) + world(":b", t(":Dave :supposes :c"), t(":sh a dec:sharedWorld"), t(":fb :p :qb"))
			+ world(":c", t(":x :p :y")) + world(":sh", t(":rule :v :shared")));
		// (the conjectural one receives the attribution of :b, which cites :c again: a third counterpart, inside the second, is not what this case is about)
		assertTrue(h.rows(OF_C).size() >= 2, "a counterpart for each type of the graph in its context: " + h.rows(OF_C));
		String doxastic = h.expectCounterpart(h.citedIn(":a", ":Carol :believes"));
		String conjectural = h.expectCounterpart(h.citedIn(":b", ":Dave :supposes"));
		assertFalse(doxastic.equals(conjectural), "two names");
		h.expectWorld("<" + doxastic + ">", ":x :p :y", true).expectWorld("<" + doxastic + ">", ":rule :v :shared", true);
		h.expectWorld("<" + conjectural + ">", ":x :p :y", true).expectWorld("<" + conjectural + ">", ":rule :v :shared", true);
		h.expectWorld("<" + doxastic + ">", ":fb :p :qb", false).expectWorld("<" + doxastic + ">", ":fa :p :qa", false);
		h.expectWorld("<" + conjectural + ">", ":fb :p :qb", true);
		assertTrue(h.askGraph(":a", "<" + doxastic + "> a dec:doxasticWorld"), "its type in the context where it is doxastic");
		assertTrue(h.askGraph(":b", "<" + conjectural + "> a dec:conjecturalWorld"), "and in the one where it is conjectural");
	}

	/** The same type and a different permeation received (two different shared worlds) give two counterparts with two contents, two names: the permeation is in the key. */
	@Test
	void theSameGraphWithADifferentPermeationInTwoContextsIsTwoCounterparts() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes :top") + world(":top", t(":A :believes :a"), t(":B :believes :b"))
			+ world(":a", t(":Carol :believes :c"), t(":sh1 a dec:sharedWorld")) + world(":b", t(":Dave :believes :c"), t(":sh2 a dec:sharedWorld"))
			+ world(":c", t(":x :p :y")) + world(":sh1", t(":rule :v :one")) + world(":sh2", t(":rule :v :two")));
		assertEquals(2, h.rows(OF_C).size(), "one counterpart for each permeation received: " + h.rows(OF_C));
		String inA = h.expectCounterpart(h.citedIn(":a", ":Carol :believes"));
		String inB = h.expectCounterpart(h.citedIn(":b", ":Dave :believes"));
		assertFalse(inA.equals(inB), "two names");
		h.expectWorld("<" + inA + ">", ":rule :v :one", true).expectWorld("<" + inA + ">", ":rule :v :two", false);
		h.expectWorld("<" + inB + ">", ":rule :v :two", true).expectWorld("<" + inB + ">", ":rule :v :one", false);
		h.expectWorld("<" + inA + ">", ":x :p :y", true).expectWorld("<" + inB + ">", ":x :p :y", true);
	}

	/** The readable label lists the agents that lead to the counterpart, each with the chain of agents above it. */
	@Test
	void theLabelListsTheAgentsThatLeadToTheCounterpart() {
		Harness h = Harness.fresh(Profile.IR).load(diamond(true));
		String labels = String.join("|", h.rows("SELECT (STR(?l) AS ?label) WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf :c . ?c rdfs:label ?l } }"));
		assertTrue(labels.contains("urn:example:c according to urn:example:Carol according to urn:example:A according to urn:example:Alice, "
			+ "urn:example:Dave according to urn:example:B according to urn:example:Alice"), labels);
		assertEquals(1, h.rows("SELECT ?l WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf :c . ?c rdfs:label ?l FILTER (LANG(?l) = 'en') } }").size(), "one label, in English");
		assertFalse(h.askRoot("?c rdfs:label ?l . FILTER (STRSTARTS(STR(?c), '" + Harness.COUNTERPART_NAMESPACE + "'))"), "the label is in the graph of the counterparts only");
	}

	/** When the same agent cites the same graph from more worlds, the label tells them apart by the world, in parentheses. */
	@Test
	void theSameAgentInTwoWorldsIsToldApartByTheWorld() {
		String data = GOV + t(":Alice :believes :top") + world(":top", t(":A :believes :a"), t(":B :believes :b"))
			+ world(":a", t(":Carol :believes :c"), t(":sh a dec:sharedWorld")) + world(":b", t(":Carol :believes :c"), t(":sh a dec:sharedWorld"))
			+ world(":c", t(":x :p :y")) + world(":sh", t(":rule :v :shared"));
		Harness h = Harness.fresh(Profile.IR).load(data);
		assertEquals(1, h.rows(OF_C).size());
		String labels = String.join("|", h.rows("SELECT (STR(?l) AS ?label) WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf :c . ?c rdfs:label ?l } }"));
		assertTrue(labels.contains("urn:example:Carol (in urn:example:a) according to urn:example:A according to urn:example:Alice"), labels);
		assertTrue(labels.contains("urn:example:Carol (in urn:example:b) according to urn:example:B according to urn:example:Alice"), labels);
	}

	/** The label composes along a chain of worlds: the agent of the world, the agent that cites that world, and so on up to the reality. */
	@Test
	void theLabelComposesAlongTheChain() {
		String data = GOV + t(":Alice :believes :g1") + world(":g1", t(":Harald :believes :g2"), t(":sh1 a dec:sharedWorld"))
			+ world(":g2", t(":Ines :believes :g3"), t(":sh2 a dec:sharedWorld"), t(":b2 :p :q")) + world(":g3", t(":b3 :p :q"))
			+ world(":sh1", t(":rule1 :v :one")) + world(":sh2", t(":rule2 :v :two"));
		Harness h = Harness.fresh(Profile.IR).load(data);
		String two = String.join("|", h.rows("SELECT (STR(?l) AS ?label) WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf :g2 . ?c rdfs:label ?l } }"));
		assertTrue(two.contains("urn:example:g2 according to urn:example:Harald according to urn:example:Alice"), two);
		String three = String.join("|", h.rows("SELECT (STR(?l) AS ?label) WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf :g3 . ?c rdfs:label ?l } }"));
		assertTrue(three.contains("urn:example:g3 according to urn:example:Ines according to urn:example:Harald according to urn:example:Alice"), three);
	}

	/** N3 of the viewer: the type relative to the container is in the graph of the container, with the name the container uses; in the default graph only the type relative to the reality. */
	@Test
	void theTypesAreInTheGraphOfTheContextTheyAreRelativeTo() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Bruno :believes :brunoBelief") + world(":brunoBelief", t(":Carla :knows :carlaKnowledge"))
			+ world(":carlaKnowledge", t(":Rex a :Dog")));
		h.expectRoot(":brunoBelief a dec:doxasticWorld", true).expectRoot(":carlaKnowledge a dec:doxasticWorld", true).expectRoot(":carlaKnowledge a dec:epistemicWorld", false);
		assertTrue(h.askGraph(":brunoBelief", ":carlaKnowledge a dec:epistemicWorld"), "Carla knows it: epistemic in the graph of the belief that says so");
		assertFalse(h.askGraph(":brunoBelief", ":carlaKnowledge a dec:doxasticWorld"));
		assertFalse(h.ask("ASK { { ?w a dec:cognitiveWorld } UNION { GRAPH ?g { ?w a dec:cognitiveWorld } } }"), "no class above the most specific type");
		h.assertNoInternalIdentifiers();
	}

	/**
	 * A chain of ten diamonds of width four: more than a million paths lead to the last desk (a counterpart for each, a minute and more before the cap of a request, in
	 * the measurement of E07-T002a). Every world cited in another one holds there what it holds by itself, so no counterpart exists, and the evaluation is the cost of
	 * the worlds, not of the paths.
	 */
	@Test
	void aChainOfDiamondsCostsTheWorldsAndNotThePaths() {
		String data = CounterpartsDiamondMeasure.chainOfDiamonds(10, 4, "true");
		long start = System.nanoTime();
		Harness h = Harness.fresh(Profile.IO).load(data);
		Set<String> counterparts = h.rows("SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?w } }");
		Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
		assertEquals(Set.of(), counterparts, "every occurrence holds what the graph holds by itself");
		assertTrue(elapsed.compareTo(Duration.ofSeconds(20)) < 0, "ten diamonds of width four took " + elapsed.toMillis() + " ms");
		assertEquals("urn:example:Desk1", h.citedIn(":Account1OfDesk0", ":Editor1OfDesk0 :believes"));
	}
}
