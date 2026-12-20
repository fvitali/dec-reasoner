/*
 * SPDX-License-Identifier: MIT
 * SharedTripleTermCitationTest.java - a triple term cited in a shared world is a world of the reality, as if written there.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import org.junit.jupiter.api.Test;

/**
 * A shared world that holds {@code Bruno knows << Rex a Dog >>} gives the statement to the reality as written, and the reality reads it as it would if it had written it:
 * the triple term is a world, the knowledge of Bruno, and Rex is a dog in the reality. The triple term is finite, so it never makes a circle with itself through the
 * shared world that every world receives, nor do two of them: what the reality drops as a circular counterpart is a statement that a world writes, not the statement of a shared
 * world that the worlds receive (the circles of the shared worlds are the ones of {@code CircleFromSharedTest}).
 */
class SharedTripleTermCitationTest {
	private static final String CITATION = ":Bruno :knows << :Rex a :Dog >>";

	@Test
	void theRealityGetsTheWorldOfATripleTermCitedInASharedWorld() {
		Harness shared = Harness.fresh(Profile.IR).load(GOV + t(":g a dec:sharedWorld") + world(":g", t(CITATION)));
		Harness written = Harness.fresh(Profile.IR).load(GOV + t(CITATION));
		assertTrue(written.inRoot(":Rex a :Dog"), "written in the reality: what Bruno knows is in the reality");
		assertEquals(written.inRoot(":Rex a :Dog"), shared.inRoot(":Rex a :Dog"), "received as native");
	}

	@Test
	void theCitationIsNotDroppedAsACircularCounterpart() {
		Harness shared = Harness.fresh(Profile.IR).load(GOV + t(":g a dec:sharedWorld") + world(":g", t(CITATION)));
		assertFalse(shared.circles().stream().anyMatch(line -> line.contains("is a circular counterpart")), shared.circles().toString());
	}

	@Test
	void twoTripleTermsInASharedWorldAreBothWorldsOfTheReality() {
		Harness shared = Harness.fresh(Profile.IR).load(GOV + t(":g a dec:sharedWorld") + world(":g", t(CITATION), t(":Bruno :knows << :Dog rdfs:subClassOf :Animal >>")));
		assertTrue(shared.inRoot(":Rex a :Dog"), "the first world gives its content to the reality");
		assertTrue(shared.inRoot(":Dog rdfs:subClassOf :Animal"), "the second world gives its content to the reality");
		assertTrue(shared.inRoot(":Rex a :Animal"), "and the reality infers from both");
		assertFalse(shared.circles().stream().anyMatch(line -> line.contains("is a circular counterpart")), shared.circles().toString());
	}
}
