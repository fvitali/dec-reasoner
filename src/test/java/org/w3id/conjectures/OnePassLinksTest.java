/*
 * SPDX-License-Identifier: MIT
 * OnePassLinksTest.java - the ties of the rules, alone, for OWL Mini with one run of the backend, and the star of the prototypes of OWL Full.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.jena.graph.Graph;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * With one run of the backend the closure of OWL Mini is cut with the ties that the rules make and no others ({@link Slicing#plan}: the nodes that Mini makes from the schema alone are the prototypes
 * of the classes, which the slices make each its own and the assembly gives up). The same worlds are cut with the ties of the rules, with the ties of the rules and the ones written by hand, and with the
 * mutant that ties nothing (the statements of one subject are the only groups, {@code subject}): the first two give what Jena gives in one run, and the fixed point contains them, for every seed;
 * the mutant is noticed. The number of seeds is {@code dec.test.onePassLinksSeeds} (40 by default; the criterion of the design is 300 and more, for the night). For OWL Full the ties written by hand stay (decision
 * D2 of the PM) because with the ties of the rules alone the prototype of a class that is tied to instances of other slices ({@code owl:differentFrom}, a star) has no image in the cut world: the seed
 * 11000061 shows it, and the test says when it does not any more.
 */
class OnePassLinksTest {
	private static final String ORIGINAL = Slicing.linkMode;

	@BeforeEach
	void settings() {
		System.setProperty(Slicing.MIN_PROPERTY, "12");
		System.setProperty(Slicing.SLICES_PROPERTY, "4");
	}

	/** the refusal for the restrictions that make witnesses is not what the tests of this class are about. */
	private static final String WITNESSES = Slicing.witnesses;

	@AfterEach
	void restore() {
		Slicing.witnesses = WITNESSES;
		System.clearProperty(Slicing.PROPERTY);
		System.clearProperty(Slicing.MIN_PROPERTY);
		System.clearProperty(Slicing.SLICES_PROPERTY);
		Slicing.linkMode = ORIGINAL;
		Slicing.observer = null;
	}

	private static List<String> failures(Reasoner backend, String mode, int count, boolean full) {
		Slicing.linkMode = mode;
		List<String> failures = new ArrayList<>();
		AtomicInteger compared = new AtomicInteger();
		AtomicInteger skipped = new AtomicInteger();
		long[] families = { 11_000_000L, 12_000_000L, 13_000_000L };
		for (int i = 0; i < count; i++) {
			long seed = families[i % 3] + i / 3;
			List<String> problems = OnePassSlicingDifferentialTest.compare(backend, SlicingDifferentialTest.world(seed), full, compared, skipped);
			if (problems != null && !problems.isEmpty()) {
				failures.add("seed " + seed + ": " + problems);
			}
		}
		return failures;
	}

	@Test
	void theTiesOfTheRulesAloneAreEnoughForMiniWithOneRunAndTheMutantIsNoticed() {
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		int count = Integer.getInteger("dec.test.onePassLinksSeeds", 40);
		List<String> rules = failures(backend, "rules", count, false);
		assertTrue(rules.isEmpty(), "the ties of the rules: " + rules.size() + " worlds differ, the first " + rules.subList(0, Math.min(2, rules.size())));
		List<String> both = failures(backend, "both", count, false);
		assertTrue(both.isEmpty(), "the ties of the rules and the ones by hand: " + both.subList(0, Math.min(2, both.size())));
		List<String> mutant = failures(backend, "subject", count, false);
		assertTrue(!mutant.isEmpty(), "the mutant that ties nothing is not noticed in " + count + " worlds");
	}

	@Test
	void theDefaultTiesOfMiniAreTheOnesOfTheRulesAndOfFullTheOnesOfTheRulesAndOfTheHand() {
		System.setProperty(Slicing.PROPERTY, "true");
		Graph world = SlicingDifferentialTest.fixedWorlds().get(2);
		Slicing.linkMode = null;
		Graph mini = world;
		assertTrue(Slicing.plan(mini, BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false), true) != null);
		assertTrue(!SliceRules.makesWitnesses(BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false)));
		assertTrue(SliceRules.makesWitnesses(BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false)));
	}

	/** The star of the prototypes (section 3.5 of the design): with the ties of the rules alone OWL Full has a group of blank nodes in a run of Jena that the cut world has no image of. */
	@Test
	void withTheTiesOfTheRulesAloneTheSeed11000061OfFullHasAGroupOfPrototypesWithoutAnImage() {
		Slicing.witnesses = "fine";
		Reasoner backend = BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false);
		boolean shown = false;
		for (int attempt = 0; attempt < 4 && !shown; attempt++) {
			Slicing.linkMode = "rules";
			AtomicInteger compared = new AtomicInteger();
			AtomicInteger skipped = new AtomicInteger();
			List<String> problems = OnePassSlicingDifferentialTest.compare(backend, SlicingDifferentialTest.world(11_000_061L), true, compared, skipped);
			shown = problems != null && !problems.isEmpty();
		}
		assertTrue(shown, "the seed 11000061 has the star without an image with the ties of the rules in one of 4 runs: if it does not any more the star is solved, and Full can have the ties of the rules (decision D2)");
	}
}
