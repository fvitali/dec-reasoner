/*
 * SPDX-License-Identifier: MIT
 * SharedWorldControlsTest.java - a shared world is compared with no one, and a clash with it is inside the world that receives it.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.CHECK;
import static org.w3id.conjectures.batteria.Diagnoses.CLOSED_WINGS;
import static org.w3id.conjectures.batteria.Diagnoses.DISJOINT;
import static org.w3id.conjectures.batteria.Diagnoses.diagnoses;
import static org.w3id.conjectures.batteria.Diagnoses.qualifications;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * "The shared worlds are permeated by all the others, the epistemic ones too. They are not cognitive worlds, but fragments of the cognitive worlds that all the
 * true worlds share: there is no sense in using them in a comparison. If shared holds s p o, the epistemic world already holds s p o." So a clash (closedFor, OWL)
 * between a shared world and an epistemic one is inside the epistemic one, and the reality, which holds it, is inconsistent; a doxastic or conjectural world that
 * receives a shared world that clashes with it is inconsistent by itself, and the reality is not. In no case there is a disagreement, or a diagnosis that
 * compares with the shared world.
 */
class SharedWorldControlsTest {
	private static final Map<String, String> NO_LABELS = Map.of();
	private static final String INCONSISTENT = "SELECT ?w WHERE { ?w a dec:inconsistentWorld }";
	private static final String SHARED_WINGS = t(":archive a dec:sharedWorld") + world(":archive", t(":Superman :wings 2"));

	private static Harness load(String data) {
		return Harness.fresh(Profile.IO).load(data);
	}

	/** The texts that name no counterpart (the name of a counterpart is a hash of sixteen digits). */
	private static Set<String> withoutCounterparts(Set<String> texts) {
		return texts.stream().filter(text -> !text.matches(".*\\b[0-9a-f]{16}\\b.*")).collect(java.util.stream.Collectors.toSet());
	}

	private static void assertNothingCompared(Harness h) {
		assertFalse(h.rows("SELECT ?x WHERE { ?x dec:comparedWith ?y }").stream().anyMatch(row -> row.contains("archive")));
		assertEquals(Set.of(), withoutCounterparts(qualifications(h, NO_LABELS)).stream().filter(row -> row.contains("disagrees") || row.contains("delusional")).collect(java.util.stream.Collectors.toSet()));
	}

	/** An epistemic world that gives other wings than the shared world is inconsistent, and so is the reality; nobody disagrees. */
	@Test
	void anEpistemicWorldThatClashesWithAShareWorldIsInconsistentAndSoIsTheReality() {
		Harness h = load(GOV + CHECK + CLOSED_WINGS + SHARED_WINGS + t(":Alice :knows :E1") + world(":E1", t(":Superman :wings 0")));
		assertEquals(Set.of("E1 type inconsistentWorld", "reality type inconsistentWorld"), qualifications(h, NO_LABELS));
		assertNothingCompared(h);
		assertEquals(Set.of("E1 -> - @ Superman on wings (ClosedForViolation)"), diagnoses(h, NO_LABELS).stream().filter(row -> row.startsWith("E1")).collect(java.util.stream.Collectors.toSet()));
	}

	/** The same, asked for the world alone and not globally (closedFor asks for every world). */
	@Test
	void aWorldThatAgreesWithTheSharedWorldIsNotInconsistent() {
		Harness h = load(GOV + CHECK + CLOSED_WINGS + SHARED_WINGS + t(":Alice :knows :E1") + world(":E1", t(":Superman :wings 2")) + t(":Lois :believes :V") + world(":V", t(":Clark :wings 2")));
		assertEquals(Set.of(), h.rows(INCONSISTENT));
	}

	/** A doxastic or conjectural world that clashes with the shared world it receives is inconsistent by itself; the reality is coherent and nobody disagrees. */
	@Test
	void aDoxasticWorldThatClashesWithAShareWorldIsInconsistentAloneAndTheRealityIsNot() {
		Harness h = load(GOV + CHECK + CLOSED_WINGS + SHARED_WINGS + t(":Lois :believes :V") + world(":V", t(":Superman :wings 0")) + t(":Perry :supposes :C") + world(":C", t(":Superman :wings 3")));
		// the worlds cite each other, and a circular copy of one inside the other receives nothing, so only the worlds with their own name are read here
		assertEquals(Set.of("V type inconsistentWorld", "C type inconsistentWorld"), withoutCounterparts(qualifications(h, NO_LABELS)));
		assertNothingCompared(h);
	}

	/** A shared world that clashes with the reality's own content makes the reality inconsistent, and is compared with nothing. */
	@Test
	void theRealityThatClashesWithAShareWorldIsInconsistent() {
		Harness h = load(GOV + CHECK + CLOSED_WINGS + SHARED_WINGS + t(":Superman :wings 0"));
		assertEquals(Set.of("reality type inconsistentWorld"), qualifications(h, NO_LABELS));
		assertNothingCompared(h);
	}

	/** The same through OWL: a shared world with a class, an epistemic world that puts the same individual in a disjoint one. */
	@Test
	void anEpistemicWorldThatClashesWithAShareWorldThroughOwlIsInconsistentToo() {
		Harness h = load(GOV + CHECK + t(":schema a dec:sharedWorld") + world(":schema", DISJOINT, t(":flipper a :Bird")) + t(":Alice :knows :E1") + world(":E1", t(":flipper a :Fish")));
		assertEquals(Set.of("E1 type inconsistentWorld", "reality type inconsistentWorld"), qualifications(h, NO_LABELS));
		assertNothingCompared(h);
	}
}
