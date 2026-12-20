/*
 * SPDX-License-Identifier: MIT
 * SliceRuleConstantsTest.java - the constants of the rules of a backend include the ones of the backward rules in the head of a forward rule.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.Rule;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * {@link Slicing#vocabularyHole} refuses the cut of a schema that types a property with {@code owl:Property}, or has a restriction on {@code rdf:type}, when a rule of the backend reads the term
 * ({@link SliceRules#ruleConstants}). A rule set of the user (the profile {@code rules}, cut by default) writes its validation rules as a backward rule in the head of a forward one
 * ({@code [v: (?v rb:validation on()) -> [vb: (...) <- (...)]]}); the constants of the nested rule were not read, so the same rule written as a forward rule was refused and the nested one was cut. The
 * consequence that is shown here is the refusal that did not come; with the constants of the nested rules read the two forms are refused alike. The shape check ({@link SliceRules#check}) does not cover the
 * case: both forms are of a known shape, so the world is served.
 */
class SliceRuleConstantsTest {
	private static final String OWL = "http://www.w3.org/2002/07/owl#";
	private static final Node TYPE = NodeFactory.createURI("http://www.w3.org/1999/02/22-rdf-syntax-ns#type");
	private static final Node OWL_PROPERTY = NodeFactory.createURI(OWL + "Property");
	private static final Node P = NodeFactory.createURI("urn:ex:p");

	/** The rule that reads {@code owl:Property}, as a forward rule. */
	private static final String FORWARD = "[v: (?v rb:validation on()) (?X rdf:type owl:Property) (?X <urn:ex:flag> ?Y) -> (?X rb:violation error('flag', 'flagged property', ?Y))]\n";
	/** The same rule, as a backward rule in the head of the forward one, which is how the OWL rules of Jena and the rules of the users write validation. */
	private static final String NESTED = "[v: (?v rb:validation on()) -> [vb: (?X rb:violation error('flag', 'flagged property', ?Y)) <- (?X rdf:type owl:Property), (?X <urn:ex:flag> ?Y)]]\n";

	@AfterEach
	void restore() {
		SlicingKit.reset();
	}

	private static Reasoner backend(String rules) {
		return new GenericRuleReasoner(Rule.parseRules(rules));
	}

	private static List<Triple> schema() {
		return List.of(Triple.create(P, TYPE, OWL_PROPERTY));
	}

	@Test
	void theConstantsOfABackwardRuleInTheHeadOfAForwardRuleAreRead() {
		assertTrue(SliceRules.ruleConstants(backend(FORWARD)).contains(OWL_PROPERTY));
		assertTrue(SliceRules.ruleConstants(backend(NESTED)).contains(OWL_PROPERTY), "owl:Property is read by the nested rule");
	}

	@Test
	void aSchemaThatTypesAPropertyWithOwlPropertyIsRefusedWhenARuleReadsItNestedOrNot() {
		SliceSchema.owlPropertyServed = true;
		assertNotNull(Slicing.vocabularyHole(schema(), backend(FORWARD)));
		assertNotNull(Slicing.vocabularyHole(schema(), backend(NESTED)), "the nested rule reads owl:Property: the cut is refused as for the forward rule");
	}

	@Test
	void withoutReadingTheNestedRulesTheRefusalDoesNotComeAndTheSchemaIsCut() {
		// the consequence of what the constants did before E08-T082a: the forward form is refused, the nested form of the same rule is not, and the union with the typing is cut
		SlicingKit.init();
		SliceRules.readNested = false;
		try {
			SliceSchema.owlPropertyServed = true;
			assertNotNull(Slicing.vocabularyHole(schema(), backend(FORWARD)));
			assertNull(Slicing.vocabularyHole(schema(), backend(NESTED)), "the mutant does not see the nested read of owl:Property");
			Graph graph = SlicingKit.parse("ex:p a owl:Property . ex:x ex:flag ex:y . ex:z ex:q ex:w .");
			assertNull(Slicing.groups(graph, backend(NESTED)).why(), "the union is cut although a rule reads what its schema says");
		} finally {
			SliceRules.readNested = true;
		}
	}

	@Test
	void theValidationOfAUnionWithTheTypingIsNotCutWhenTheNestedRuleReadsIt() {
		SlicingKit.init();
		Graph graph = SlicingKit.parse("ex:p a owl:Property . ex:x ex:flag ex:y . ex:z ex:q ex:w .");
		for (String rules : List.of(FORWARD, NESTED)) {
			Slicing.Grouped grouped = Slicing.groups(graph, backend(rules));
			assertNotNull(grouped.why(), "refused: " + rules);
			assertTrue(grouped.why().contains("owl:Property") || grouped.why().contains(OWL + "Property"), grouped.why());
		}
	}

	@Test
	void theFourBackendsOfJenaKeepTheirConstantsAndTheirVerdictsOnTheSchemaOfTheRestrictions() {
		// the constants are only more: the refusals that depend on them are only more (a conservative change), and no rule of the four backends reads owl:Property
		for (String profile : List.of(SlicingKit.PROFILES)) {
			Reasoner backend = BaseReasoners.create(profile, null, false);
			Set<Node> constants = SliceRules.ruleConstants(backend);
			assertTrue(constants.contains(TYPE), profile);
			assertTrue(!constants.contains(OWL_PROPERTY), profile + ": no rule of the backends reads owl:Property");
			assertNull(Slicing.vocabularyHole(schema(), backend), profile);
			assertEquals(constants, SliceRules.ruleConstants(backend));
		}
	}
}
