/*
 * SPDX-License-Identifier: MIT
 * DerivedCitationsPerContextTest.java - a citation derived in a context holds in the counterpart of that context only.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.Rule;
import org.junit.jupiter.api.Test;

/**
 * Decision PM-79-1 (2026-11-27): a citation that the inference derives in a context holds in the counterpart of that context only,
 * not in the graph of the world, which every context that cites the world shares (invariant "Controparte indipendente per
 * contesto"). The world {@code :G} is cited twice: by the reality, as a conjectural world, which receives the reality
 * and so the premise of the rule, and by the world {@code :W}, a doxastic one, which does not have the premise. The rule
 * derives {@code :Zed :knows :Gnew} where the premise is, so only there.
 */
class DerivedCitationsPerContextTest {
	private static final String RULE = "[promote: (?x <urn:example:p> <urn:example:v>) (?x <urn:example:q> <urn:example:w>) -> (<urn:example:Zed> <urn:example:knows> <urn:example:Gnew>)]";
	private static final String DATA = GOV + t(":item :p :v") + t(":Ann :supposes :G") + t(":Bob :believes :W")
		+ world(":W", t(":Cy :supposes :G")) + world(":G", t(":g1 :a :b"), t(":item :q :w")) + world(":Gnew", t(":g2 :a :b"));

	private static Harness harness(String data) {
		GenericRuleReasoner reasoner = new GenericRuleReasoner(Rule.parseRules(RULE));
		reasoner.setMode(GenericRuleReasoner.FORWARD_RETE);
		return Harness.withReasoner(Profile.IR, reasoner, "rule").load(data);
	}

	@Test
	void theCitationHoldsWhereThePremiseIsAndNowhereElse() {
		Harness h = harness(DATA);
		String inReality = h.citedIn(":G", ":Zed :knows");
		assertEquals("urn:example:Gnew", inReality, "G, as the reality cites it, derives the citation; the epistemic Gnew it cites holds what Gnew holds by itself: it is Gnew");
		assertFalse(h.askRoot(":Zed :knows ?c"), "and the reality, which has not the second premise, does not");
		String gInW = h.citedIn(":W", ":Cy :supposes");
		assertTrue(h.askRoot("GRAPH dec:counterparts { <" + gInW + "> dec:counterpartOf :G }"));
		assertFalse(h.askGraph("<" + gInW + ">", ":Zed :knows ?c"), "the counterpart of G in W does not have the premise: it does not cite Gnew");
		assertFalse(h.askGraph(":W", ":Zed :knows ?c"), "and the graph of W does not either");
	}

	/** The answers do not depend on the order of loading, and the evaluation ends and shows no internal identifier. */
	@Test
	void theOrderDoesNotMatter() {
		Harness a = harness(DATA);
		Harness b = harness(GOV + world(":Gnew", t(":g2 :a :b")) + world(":G", t(":item :q :w"), t(":g1 :a :b")) + world(":W", t(":Cy :supposes :G")) + t(":Bob :believes :W")
			+ t(":Ann :supposes :G") + t(":item :p :v"));
		assertEquals(a.snapshot(), b.snapshot());
		a.assertNoInternalIdentifiers();
		assertNotEquals(0, a.snapshot().size());
	}
}
