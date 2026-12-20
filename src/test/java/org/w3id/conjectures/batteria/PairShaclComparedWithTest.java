/*
 * SPDX-License-Identifier: MIT
 * PairShaclComparedWithTest.java - a SHACL result born of the union of two worlds says which is the other one.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.w3id.conjectures.batteria.AcceptanceData.BOLTRAFFIO;
import static org.w3id.conjectures.batteria.AcceptanceData.LEONARDO;
import static org.w3id.conjectures.batteria.AcceptanceData.SINGLE_AUTHOR;
import static org.w3id.conjectures.batteria.AcceptanceData.SINGLE_AUTHOR_FILE;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.DiagnosisSupport.CHECK;

import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Every result of a comparison between two worlds carries {@code dec:comparedWith}: the OWL and closedFor diagnoses did, and so do the SHACL results that
 * the union of two worlds has and neither has by itself (a shape written in one world, a violation made by the other). A result of a world by itself
 * has none. With the reality or the container, the other world is that one. Plain tests through SPARQL on the public interface.
 */
class PairShaclComparedWithTest {
	private static final String RESULTS = "SELECT ?w ?other WHERE { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent sh:MaxCountConstraintComponent ; dec:validatedWorld ?w . "
		+ "OPTIONAL { ?r dec:comparedWith ?other } } }";

	/** The shape is in Bruno's world only, the second author in Carla's: the violation is theirs together, reported both ways, each with the other. */
	@Test
	void aShapeInOneWorldViolatedByTheUnionNamesTheOtherWorld() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Bruno :believes :brunoView") + t(":Carla :believes :carlaView")
			+ world(":brunoView", SINGLE_AUTHOR, LEONARDO) + world(":carlaView", BOLTRAFFIO) + CHECK);
		assertEquals(Set.of("?w=urn:example:brunoView ?other=urn:example:carlaView", "?w=urn:example:carlaView ?other=urn:example:brunoView"), h.rows(RESULTS));
	}

	/** A world that violates its own shape: a result of the world by itself, with nobody to compare with. */
	@Test
	void aResultOfAWorldByItselfHasNoComparedWith() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Bruno :believes :brunoView") + world(":brunoView", SINGLE_AUTHOR, LEONARDO, BOLTRAFFIO) + CHECK);
		assertEquals(Set.of("?w=urn:example:brunoView"), h.rows(RESULTS));
	}

	/** The shape is in the shapes file, so it is the reality's: the world that violates it together with the reality names the reality. */
	@Test
	void aViolationWithTheRealityNamesTheReality() {
		Harness h = HarnessFactories.withShapes(Profile.IO, SINGLE_AUTHOR_FILE)
			.load(GOV + t(":Jimmy :believes :JimmyView") + world(":JimmyView", LEONARDO) + t(":SalvatorMundi :attributedTo :Raphael") + CHECK);
		assertEquals(Set.of("?w=urn:example:JimmyView ?other=http://w3id.org/conjectures/reality"), h.rows(RESULTS));
	}
}
