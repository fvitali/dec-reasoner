/*
 * SPDX-License-Identifier: MIT
 * IdentityShapesInventoryTest.java - the forms of the rules that read owl:sameAs, which the reduction of the identities is proved for (T5, C7).
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.FBRuleReasoner;
import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.Rule;
import org.junit.jupiter.api.Test;

/**
 * {@link SliceLinks#identityShapes} reads the rules of the backend ({@link SliceRules#shapes}) and says whether every rule that has {@code owl:sameAs} in its body is of a form that the reduction was
 * proved for; {@link SliceLinks#identityForms} prints them. The forms of Jena 5.1.0 are pinned here: a version of Jena that changes them fails this test, and a backend with a rule of the user that reads
 * {@code owl:sameAs} in another form is not reduced. The closures of the backends are what {@link SliceLinks.Dropped} assumes for the pairs of a reduced component.
 */
class IdentityShapesInventoryTest {
	private static final String SAME = "owl:sameAs";

	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static Reasoner backend(int profile) {
		return BaseReasoners.create(IdentityReduceWorlds.PROFILES[profile], null, false);
	}

	private static final Set<String> MINI_AND_FULL = new TreeSet<>(Set.of(
		"v0 sameAs v1 => v1 sameAs v0",
		"v0 sameAs v1, v1 sameAs v2 => v0 sameAs v2",
		"v0 sameAs v1 => v0 type V",
		"v0 sameAs v1, notEqual(v0 v1), v1 v2 v3 => v0 v2 v3",
		"v0 sameAs v1, notEqual(v0 v1), v2 v3 v1 => v2 v3 v0",
		"v0 sameAs v1, v0 type V => v0 V v1",
		"v0 sameAs v1, v0 type V, v1 type V => v0 V v1"));

	@Test
	void theFormsOfTheRulesOfJena510ThatReadSameAsAreTheOnesTheReductionIsProvedFor() {
		assertEquals(Set.of(), SliceLinks.identityForms(backend(0)), "RDFS has no rule that reads owl:sameAs");
		assertEquals(Set.of("v0 sameAs v1, v0 type V, v1 type V => v0 V v1"), SliceLinks.identityForms(backend(1)), "Micro: the equivalences of classes and properties");
		assertEquals(MINI_AND_FULL, SliceLinks.identityForms(backend(2)), "Mini");
		assertEquals(MINI_AND_FULL, SliceLinks.identityForms(backend(3)), "Full");
		for (int profile = 0; profile < 4; profile++) {
			assertTrue(SliceLinks.identityShapes(backend(profile)).known(), IdentityReduceWorlds.NAMES[profile] + " is served");
		}
		assertFalse(SliceLinks.identityShapes(backend(0)).readsSameAs());
		assertTrue(SliceLinks.identityShapes(backend(1)).readsSameAs());
		assertFalse(SliceLinks.identityShapes(backend(1)).closesPairs(), "Micro: symmetric by an axiom, not transitive");
		assertTrue(SliceLinks.identityShapes(backend(2)).closesPairs());
		assertTrue(SliceLinks.identityShapes(backend(3)).closesPairs());
	}

	/** A rule of the user that reads owl:sameAs in another form: the backend is not served, whatever else it has. */
	@Test
	void aBackendWithARuleOfTheUserThatReadsSameAsInAnotherFormIsNotServed() {
		for (int profile = 1; profile < 4; profile++) {
			List<Rule> rules = new ArrayList<>(((FBRuleReasoner) backend(profile)).getRules());
			rules.addAll(Rule.parseRules("[mine: (?a <http://www.w3.org/2002/07/owl#sameAs> ?b) (?b <urn:ex:label> ?l) -> (?a <urn:ex:label> ?l)]"));
			GenericRuleReasoner user = new GenericRuleReasoner(rules);
			user.setMode(GenericRuleReasoner.HYBRID);
			assertTrue(SliceLinks.identityForms(user).contains("v0 sameAs v1, v1 urn:ex:label v2 => v0 urn:ex:label v2"), "the form of the user rule: " + SliceLinks.identityForms(user));
			assertFalse(SliceLinks.identityShapes(user).known(), IdentityReduceWorlds.NAMES[profile] + " with a rule of the user");
		}
		// a rule of the user that does not read owl:sameAs does not change it
		List<Rule> rules = new ArrayList<>(((FBRuleReasoner) backend(3)).getRules());
		rules.addAll(Rule.parseRules("[other: (?a <urn:ex:p> ?b) -> (?b <urn:ex:q> ?a)]"));
		assertTrue(SliceLinks.identityShapes(new GenericRuleReasoner(rules)).known());
	}

	/** What the pairs of a reduced component assume of the closure of each backend: the one of Jena 5.1.0 with a chain of three nodes. */
	@Test
	void theClosureOfTheBackendsHasTheIdentitiesThatTheRefusalReadsForAReducedComponent() {
		for (int profile = 0; profile < 4; profile++) {
			Reasoner backend = backend(profile);
			Graph closed = SlicingKit.closure(backend, SlicingKit.parse("ex:a " + SAME + " ex:b . ex:b " + SAME + " ex:c ."));
			boolean statement = closed.contains(NodeFactory.createURI("urn:ex:a"), NodeFactory.createURI("http://www.w3.org/2002/07/owl#sameAs"), NodeFactory.createURI("urn:ex:b"));
			boolean inverse = closed.contains(NodeFactory.createURI("urn:ex:b"), NodeFactory.createURI("http://www.w3.org/2002/07/owl#sameAs"), NodeFactory.createURI("urn:ex:a"));
			boolean transitive = closed.contains(NodeFactory.createURI("urn:ex:a"), NodeFactory.createURI("http://www.w3.org/2002/07/owl#sameAs"), NodeFactory.createURI("urn:ex:c"));
			assertTrue(statement, IdentityReduceWorlds.NAMES[profile] + ": the statement");
			SliceIdentities.IdentityShapes shapes = SliceLinks.identityShapes(backend);
			assertEquals(shapes.closesPairs() || profile == 1, inverse, IdentityReduceWorlds.NAMES[profile] + ": the inverse (Micro by an axiom)");
			assertEquals(shapes.closesPairs(), transitive, IdentityReduceWorlds.NAMES[profile] + ": the transitive pair");
		}
	}
}
