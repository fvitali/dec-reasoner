/*
 * SPDX-License-Identifier: MIT
 * SharedWorldDeclarationTest.java - a world is shared only by the type declaration, never by a predicate.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Decision of the user: a shared world is not what an agent says but what the dataset says, "everybody knows this", so there is
 * no shared predicate. A world is shared only by {@code :S a dec:sharedWorld}, written or derived and true epistemically. The declarations
 * {@code :p a dec:sharedPredicate}, {@code :p a dec:sharedReversePredicate} and {@code :p rdfs:range dec:sharedWorld} are not recognised: like
 * the other classes that do not exist ({@code dec:realityPredicate}) they are content like any other, and the statements that use the
 * predicate cite nothing. Plain tests through SPARQL.
 */
class SharedWorldDeclarationTest {
	private static final String RDF_TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";
	/** The content of the world that would be shared and the rule of the world that would receive it. */
	private static final String WORLDS = world(":S", t(":Mammal rdfs:subClassOf :Animal")) + world(":W", t(":Whale rdfs:subClassOf :Mammal"), t(":Moby a :Whale"));

	/** No declaration of a shared predicate, in any form, makes a predicate cognitive or a world shared; the declaration stays content. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void noPredicateIsSharedWhateverTheDeclaration(Profile profile) {
		String declarations = t(":shares a dec:sharedPredicate") + t(":isSharedBy a dec:sharedReversePredicate") + t(":sharesByRange rdfs:range dec:sharedWorld");
		Harness h = Harness.fresh(profile).load(GOV + declarations + t(":Alice :believes :W") + t(":Dora :shares :S") + t(":S :isSharedBy :Dora")
			+ t(":Dora :sharesByRange :T") + WORLDS);
		h.expectRoot(":shares a dec:cognitivePredicate", false).expectRoot(":isSharedBy a dec:cognitivePredicate", false).expectRoot(":sharesByRange a dec:cognitivePredicate", false);
		h.expectRoot(":S a dec:sharedWorld", false).expectRoot(":S a dec:cognitiveWorld", false);
		h.expectRoot(":shares a dec:sharedPredicate", true);
		h.expectWorld(":W", ":Mammal rdfs:subClassOf :Animal", false);
	}

	/** The type declaration does it: the world is shared, the reality and the beliefs of its level receive it. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void theTypeDeclarationMakesTheWorldShared(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":S a dec:sharedWorld") + t(":Alice :believes :W") + WORLDS);
		h.expectRoot(":S a dec:sharedWorld", true).expectRoot(":Mammal rdfs:subClassOf :Animal", true);
		h.expectWorld(":W", ":Mammal rdfs:subClassOf :Animal", true).expectWorld(":W", ":Moby a :Animal", true);
	}

	/** A type derived by the reasoner does not count: the nature of a world is read only from the explicit declaration, and the world is not shared. */
	@Test
	void aTypeDerivedByTheReasonerDoesNotMakeTheWorldShared() {
		org.apache.jena.reasoner.rulesys.GenericRuleReasoner reasoner = new org.apache.jena.reasoner.rulesys.GenericRuleReasoner(
			org.apache.jena.reasoner.rulesys.Rule.parseRules("[common: (?x <urn:example:isCommon> <urn:example:yes>) -> (?x <" + RDF_TYPE + "> <http://w3id.org/conjectures/sharedWorld>)]"));
		reasoner.setMode(org.apache.jena.reasoner.rulesys.GenericRuleReasoner.FORWARD_RETE);
		Harness h = Harness.withReasoner(Profile.IR, reasoner, "derived type").load(GOV + t(":S :isCommon :yes") + t(":Alice :believes :W") + WORLDS);
		// the derived statement is in the answer, as every consequence is, but it makes nothing shared: the content of S reaches no world
		assertFalse(h.inRoot(":Mammal rdfs:subClassOf :Animal"), "derived in the reality: no effect");
		h.expectWorld(":W", ":Mammal rdfs:subClassOf :Animal", false);
	}

	/** A shared world is epistemic: it enters the reality, which a belief does not. */
	@Test
	void aSharedWorldIsEpistemicAndABeliefIsNot() {
		Harness shared = Harness.fresh(Profile.IR).load(GOV + t(":S a dec:sharedWorld") + WORLDS);
		assertTrue(shared.inRoot(":Mammal rdfs:subClassOf :Animal"));
		Harness belief = Harness.fresh(Profile.IR).load(GOV + t(":Dora :believes :S") + WORLDS);
		assertFalse(belief.inRoot(":Mammal rdfs:subClassOf :Animal"));
	}

	/** A class that the schema makes a subclass of {@code dec:sharedWorld} gives nothing to its members (E03-T020a before): the axiom is ignored and the world is not shared. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void aSharedWorldDeclaredByAnAxiomOfTheSchemaWithADecTermIsNotShared(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":Newspaper rdfs:subClassOf dec:sharedWorld") + t(":S a :Newspaper") + t(":Alice :believes :W") + WORLDS);
		h.expectRoot(":S a dec:sharedWorld", false).expectRoot(":Mammal rdfs:subClassOf :Animal", false);
		h.expectWorld(":W", ":Mammal rdfs:subClassOf :Animal", false).expectWorld(":W", ":Moby a :Animal", false);
	}

	/** The other types of world do not follow from the schema either. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IO" })
	void anEpistemicWorldDeclaredByAnEquivalenceOfTheSchemaIsNotEpistemic(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":Gazette owl:equivalentClass dec:epistemicWorld") + t(":S a :Gazette") + WORLDS);
		h.expectRoot(":S a dec:epistemicWorld", false).expectRoot(":Mammal rdfs:subClassOf :Animal", false);
	}

	/** Without the axiom the member of the class is a plain world: nothing is shared. */
	@Test
	void withoutTheAxiomTheMemberOfTheClassIsNotShared() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":S a :Newspaper") + WORLDS);
		h.expectRoot(":S a dec:sharedWorld", false);
		assertFalse(h.inRoot(":Mammal rdfs:subClassOf :Animal"));
	}

	/** {@code:S a dec:sharedWorld} written inside a doxastic world holds for that context only: not in the reality, not in the other worlds. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void aSharedWorldDeclaredInsideADoxasticWorldIsLocalToThatContext(Profile profile) {
		String inside = world(":W", t(":S a dec:sharedWorld"), t(":Moby a :Whale"), t(":Whale rdfs:subClassOf :Mammal"))
			+ world(":V", t(":Moby a :Whale"), t(":Whale rdfs:subClassOf :Mammal"));
		Harness h = Harness.fresh(profile).load(GOV + t(":Alice :believes :W") + t(":Bruno :believes :V") + world(":S", t(":Mammal rdfs:subClassOf :Animal")) + inside);
		h.expectRoot(":S a dec:sharedWorld", false);
		assertFalse(h.inRoot(":Mammal rdfs:subClassOf :Animal"), "the reality does not receive it");
		h.expectWorld(":W", ":Moby a :Animal", true);
		h.expectWorld(":V", ":Moby a :Animal", false);
	}
}
