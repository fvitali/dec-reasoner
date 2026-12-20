/*
 * SPDX-License-Identifier: MIT
 * RelativeRealityTest.java - the reality of a nested world is the content of its container (decisions PM-131-1 to PM-131-8).
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Decisions of the user of 2026-11-27: the permeation stops at the level that defines the world. For a world cited
 * in the reality the reality is the reality; for a nested world it is the effective content of its container. A nested
 * conjecture receives its container, with what the container receives, not the reality; a nested belief receives only the
 * shared worlds of its level and gives nothing; a nested piece of knowledge gives to its container, and what rises goes on only
 * as long as the chain is epistemic; a nested verbatim world exchanges nothing; a shared world is epistemic, rises to the level
 * that holds it and is shared by the worlds of that level. The work goes from the inside to the outside: a conjecture inside a
 * piece of knowledge receives from it, reasons, and gives nothing back.
 *
 * <p>The data of the first tests is the guide example F6 of {@code viewer/esempi-futuri.html}: whales are mammals in the
 * reality, Alice believes they are fish, Bruno conjectures about Moby Dick inside Alice's belief, and Carla makes the same
 * conjecture in the reality. Plain tests through SPARQL, with RDFS (the example reasons on {@code rdfs:subClassOf}).
 */
class RelativeRealityTest {
	/** F6: the same conjecture graph, cited by Bruno inside Alice's belief and by Carla in the reality. */
	private static final String F6 = GOV
		+ t(":Whale rdfs:subClassOf :Mammal")
		+ t(":Alice :believes :aliceView")
		+ world(":aliceView", t(":Whale rdfs:subClassOf :Fish"), t(":Bruno :supposes :mobyConjecture"))
		+ world(":mobyConjecture", t(":MobyDick a :Whale"))
		+ t(":Carla :supposes :mobyConjecture");

	/** What the conjecture of Carla, from the reality, says Moby Dick is. */
	private static final String CARLA_SAYS = "SELECT ?kind WHERE { :Carla :supposes ?w . GRAPH ?w { :MobyDick a ?kind } FILTER (?kind IN (:Fish, :Mammal)) }";
	/** What the conjecture of Bruno, nested in Alice's belief, says Moby Dick is. */
	private static final String BRUNO_SAYS = "SELECT ?kind WHERE { :Alice :believes ?a . GRAPH ?a { :Bruno :supposes ?w } GRAPH ?w { :MobyDick a ?kind } FILTER (?kind IN (:Fish, :Mammal)) }";

	/** F6: the conjecture inside the belief receives the belief (a fish), the one in the reality receives the reality (a mammal). */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void aConjectureInsideABeliefReceivesTheBeliefAndNotTheReality(Profile profile) {
		Harness h = Harness.fresh(profile).load(F6);
		assertEquals(Set.of("?kind=urn:example:Mammal"), h.rows(CARLA_SAYS), "Carla's conjecture receives the reality");
		assertEquals(Set.of("?kind=urn:example:Fish"), h.rows(BRUNO_SAYS), "Bruno's conjecture receives Alice's belief");
		// nothing of the conjecture reaches the reality, and the belief does not reach it either
		h.expectRoot(":MobyDick a :Fish", false);
		h.expectRoot(":MobyDick a :Mammal", false);
		h.expectRoot(":Whale rdfs:subClassOf :Fish", false);
	}

	/** The conjecture of Bruno holds what the belief holds, and the belief itself stays as it was declared plus its own inferences. */
	@Test
	void theBeliefDoesNotReceiveWhatItsConjectureConcludes() {
		Harness h = Harness.fresh(Profile.IR).load(F6);
		h.expectWorld(":aliceView", ":Whale rdfs:subClassOf :Fish", true);
		h.expectWorld(":aliceView", ":MobyDick a :Fish", false);
		h.expectWorld(":aliceView", ":MobyDick a :Whale", false);
	}

	/** A conjecture inside a piece of knowledge receives from it, reasons, and neither the knowledge nor the reality receive the conclusions. */
	@Test
	void aConjectureInsideAPieceOfKnowledgeReceivesItAndGivesNothingBack() {
		Harness h = Harness.fresh(Profile.IR).load(GOV
			+ t(":Animal rdfs:subClassOf :Living")
			+ t(":Alice :knows :K")
			+ world(":K", t(":Whale rdfs:subClassOf :Mammal"), t(":Mammal rdfs:subClassOf :Animal"), t(":Bruno :supposes :C"))
			+ world(":C", t(":MobyDick a :Whale")));
		Set<String> kinds = h.rows("SELECT ?o WHERE { :Alice :knows ?k . GRAPH ?k { :Bruno :supposes ?c } GRAPH ?c { :MobyDick a ?o } FILTER (?o IN (:Mammal, :Animal, :Living)) }");
		assertEquals(Set.of("?o=urn:example:Mammal", "?o=urn:example:Animal"), kinds, "the conjecture received the knowledge and not the reality (which would add Living): " + kinds);
		h.expectWorld(":K", ":MobyDick a :Animal", false);
		h.expectRoot(":Mammal rdfs:subClassOf :Animal", true);
		h.expectRoot(":MobyDick a :Animal", false);
		h.expectRoot(":MobyDick a :Whale", false);
	}

	/** A nested conjecture receives its container with what the container receives (here a shared world of the container's level), not the reality. */
	@Test
	void aNestedConjectureReceivesWhatItsContainerReceives() {
		Harness h = Harness.fresh(Profile.IR).load(GOV
			+ t(":Mammal rdfs:subClassOf :Warm")
			+ t(":Alice :believes :V")
			+ world(":V", t(":Whale rdfs:subClassOf :Mammal"), t(":Bruno :supposes :C"), t(":S a dec:sharedWorld"))
			+ world(":S", t(":Mammal rdfs:subClassOf :Animal"))
			+ world(":C", t(":MobyDick a :Whale")));
		Set<String> kinds = h.rows("SELECT ?o WHERE { :Alice :believes ?v . GRAPH ?v { :Bruno :supposes ?c } GRAPH ?c { :MobyDick a ?o } FILTER (?o IN (:Mammal, :Animal, :Warm)) }");
		assertEquals(Set.of("?o=urn:example:Mammal", "?o=urn:example:Animal"), kinds, "the belief and its shared world are received, the reality is not: " + kinds);
	}

	/** The reality of a conjecture inside a conjecture is the container, which holds what it received from its own container: the chain goes back to the reality only through conjectures. */
	@Test
	void aConjectureInsideAConjectureReceivesTheContainerWithWhatTheContainerReceives() {
		Harness h = Harness.fresh(Profile.IR).load(GOV
			+ t(":Mammal rdfs:subClassOf :Animal")
			+ t(":Alice :supposes :C1")
			+ world(":C1", t(":Whale rdfs:subClassOf :Mammal"), t(":Bruno :supposes :C2"))
			+ world(":C2", t(":MobyDick a :Whale")));
		Set<String> kinds = h.rows("SELECT ?o WHERE { :Alice :supposes ?c1 . GRAPH ?c1 { :Bruno :supposes ?c2 } GRAPH ?c2 { :MobyDick a ?o } FILTER (?o IN (:Mammal, :Animal)) }");
		assertEquals(Set.of("?o=urn:example:Mammal", "?o=urn:example:Animal"), kinds, "C2 receives C1, which received the reality: " + kinds);
		h.expectRoot(":Whale rdfs:subClassOf :Mammal", false);
	}

	/** A nested belief receives neither the container nor the reality: only the shared worlds of its level. */
	@Test
	void aNestedBeliefReceivesNothingFromItsContainer() {
		Harness h = Harness.fresh(Profile.IR).load(GOV
			+ t(":Alice :knows :K")
			+ world(":K", t(":Whale rdfs:subClassOf :Mammal"), t(":Bruno :believes :B"), t(":S a dec:sharedWorld"))
			+ world(":S", t(":Mammal rdfs:subClassOf :Animal"))
			+ world(":B", t(":MobyDick a :Whale")));
		Set<String> inB = h.rows("SELECT ?o WHERE { :Alice :knows ?k . GRAPH ?k { :Bruno :believes ?b } GRAPH ?b { :MobyDick a ?o } FILTER (?o IN (:Animal, :Mammal)) }");
		assertEquals(Set.of(), inB, "the rule of the container is not given to the belief: " + inB);
		Set<String> ruleInB = h.rows("SELECT ?c WHERE { :Alice :knows ?k . GRAPH ?k { :Bruno :believes ?b } GRAPH ?b { ?c rdfs:subClassOf :Animal } FILTER (?c = :Mammal) }");
		assertEquals(Set.of("?c=urn:example:Mammal"), ruleInB, "the shared world of the level is given to it");
	}

	/** If Alice believes that Bruno knows K, Alice believes K, but K does not become true: the content stops at the belief. */
	@Test
	void whatAKnowledgeInsideABeliefGivesStopsAtTheBelief() {
		Harness h = Harness.fresh(Profile.IR).load(GOV
			+ t(":Alice :believes :A")
			+ world(":A", t(":Bruno :knows :K"))
			+ world(":K", t(":Whale rdfs:subClassOf :Fish")));
		h.expectWorld(":A", ":Whale rdfs:subClassOf :Fish", true);
		h.expectRoot(":Whale rdfs:subClassOf :Fish", false);
	}

	/** While the chain is epistemic the content goes up to the reality. */
	@Test
	void whatAKnowledgeInsideAKnowledgeGivesGoesUpToTheReality() {
		Harness h = Harness.fresh(Profile.IR).load(GOV
			+ t(":Alice :knows :A")
			+ world(":A", t(":Bruno :knows :K"))
			+ world(":K", t(":Whale rdfs:subClassOf :Mammal")));
		h.expectWorld(":A", ":Whale rdfs:subClassOf :Mammal", true);
		h.expectRoot(":Whale rdfs:subClassOf :Mammal", true);
	}

	/** A nested verbatim world exchanges nothing: it gives nothing to its container and receives nothing from it. */
	@Test
	void aNestedVerbatimWorldExchangesNothing() {
		Harness h = Harness.fresh(Profile.IR).load(GOV
			+ t(":Alice :knows :K")
			+ world(":K", t(":Whale rdfs:subClassOf :Mammal"), t(":Bruno :quotes :Q"))
			+ world(":Q", t(":MobyDick a :Whale")));
		assertEquals(Set.of(), h.rows("SELECT ?o WHERE { :Alice :knows ?k . GRAPH ?k { :Bruno :quotes ?q } GRAPH ?q { :MobyDick a ?o } FILTER (?o = :Mammal) }"));
		h.expectWorld(":K", ":MobyDick a :Whale", false);
		h.expectRoot(":MobyDick a :Whale", false);
	}

	/** A shared world is epistemic: it rises as far as its level and, through an epistemic chain, to the reality; it is shared by the worlds of the level. */
	@Test
	void aSharedWorldRisesAsFarAsTheChainIsEpistemicAndIsSharedByItsLevel() {
		Harness h = Harness.fresh(Profile.IR).load(GOV
			+ t(":Alice :knows :K") + t(":Dora :believes :D")
			+ world(":K", t(":S a dec:sharedWorld"), t(":Bruno :believes :B"))
			+ world(":S", t(":Mammal rdfs:subClassOf :Animal"))
			+ world(":B", t(":Whale rdfs:subClassOf :Mammal"), t(":MobyDick a :Whale"))
			+ world(":D", t(":Whale rdfs:subClassOf :Fish")));
		h.expectWorld(":K", ":Mammal rdfs:subClassOf :Animal", true);
		h.expectRoot(":Mammal rdfs:subClassOf :Animal", true);
		// the belief of the level of K receives it; the belief of the level of the reality does not (no shared world is cited there)
		assertTrue(h.rows("SELECT ?o WHERE { :Alice :knows ?k . GRAPH ?k { :Bruno :believes ?b } GRAPH ?b { :MobyDick a ?o } FILTER (?o = :Animal) }").contains("?o=urn:example:Animal"));
	}
}
