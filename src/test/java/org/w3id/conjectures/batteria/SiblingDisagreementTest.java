/*
 * SPDX-License-Identifier: MIT
 * SiblingDisagreementTest.java - the disagreement of two worlds is in their union, whatever the reality says of either.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.DiagnosisSupport.CHECK;
import static org.w3id.conjectures.batteria.DiagnosisSupport.EXCLUSION;
import static org.w3id.conjectures.batteria.DiagnosisSupport.named;
import static org.w3id.conjectures.batteria.DiagnosisSupport.qualifications;

import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Two conjectures that clash by OWL (a reporter cannot be a superhero) disagree with each other, and the reality that agrees with one of them
 * only adds that the other is delusional (decision of 2026-11-28, "a disagreement is always between two worlds: the union world violates what the two alone
 * non violano"). A conjecture receives the reality, but by itself it does not answer for it.
 */
class SiblingDisagreementTest {
	private static final String NOTES = GOV + EXCLUSION
		+ t(":Lois :supposes :loisNote") + world(":loisNote", t(":ClarkKent a :Reporter"))
		+ t(":Jimmy :supposes :jimmyNote") + world(":jimmyNote", t(":ClarkKent a :Superhero"));
	private static final Set<String> THE_PAIR = Set.of("disagrees urn:example:loisNote urn:example:jimmyNote", "disagrees urn:example:jimmyNote urn:example:loisNote");

	private static Set<String> answers(String data) {
		return named(qualifications(Harness.fresh(Profile.IO).load(data + CHECK)));
	}

	@Test
	void theTwoNotesDisagreeByThemselves() {
		assertEquals(THE_PAIR, answers(NOTES));
	}

	@Test
	void aRealityThatAgreesWithOneOfThemLeavesTheirDisagreementAndMakesTheOtherDelusional() {
		Set<String> expected = new java.util.TreeSet<>(THE_PAIR);
		expected.add("disagrees urn:example:jimmyNote http://w3id.org/conjectures/reality");
		expected.add("delusional urn:example:jimmyNote");
		assertEquals(expected, answers(NOTES + t(":ClarkKent a :Reporter")));
	}

	@Test
	void aRealityThatIsInconsistentByItselfIsNotTheirDisagreement() {
		String broken = t(":ClarkKent a :Reporter") + t(":ClarkKent a :Superhero");
		Set<String> found = answers(NOTES + broken);
		assertEquals(Set.of(), found.stream().filter(q -> q.startsWith("disagrees urn:example:loisNote urn:example:jimmyNote") || q.startsWith("disagrees urn:example:jimmyNote urn:example:loisNote")).collect(java.util.stream.Collectors.toSet()),
			found.toString());
		assertEquals(true, found.contains("inconsistent http://w3id.org/conjectures/reality"), found.toString());
	}
}
