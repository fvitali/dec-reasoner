/*
 * SPDX-License-Identifier: MIT
 * DisagreementCriterionTest.java - the criterion of the disagreement between two worlds (B1-B4, D1, D2).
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
import static org.w3id.conjectures.batteria.Diagnoses.view;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Two worlds disagree when the world that is their union violates what each of them, by itself, does not: a clash of OWL or closedFor here (the shapes of
 * SHACL are in {@link ShaclFollowsPermeationTest}). Lois, Clark and the others see the same {@code :flipper} as a bird or as a fish. Plain tests
 * through SPARQL, with the OWL profile.
 */
class DisagreementCriterionTest {
	private static final Map<String, String> NO_LABELS = Map.of();
	private static final String INCONSISTENT = "SELECT ?w WHERE { ?w a dec:inconsistentWorld }";
	private static final Set<String> ONLY_THE_REALITY = Set.of("?w=http://w3id.org/conjectures/reality");
	private static final String BIRD_AND_FISH = DISJOINT + t(":flipper a :Bird") + t(":flipper a :Fish");

	private static Harness load(String data) {
		return Harness.fresh(Profile.IO).load(data);
	}

	// ---- B1: always between two worlds, and a world that is incoherent by itself is in disagreement with no one

	/** The world that is incoherent by itself is inconsistent and nothing more; two other worlds that are coherent and disagree still do. */
	@Test
	void b1_aWorldIncoherentByItselfIsInDisagreementWithNoOne() {
		Harness h = load(GOV + CHECK + t(":Lois :believes :LoisView") + t(":Clark :believes :ClarkView") + t(":Dora :believes :DoraView") + t(":Jimmy :believes :JimmyView")
			+ world(":LoisView", BIRD_AND_FISH) + view(":ClarkView", "Bird") + view(":DoraView", "Bird") + view(":JimmyView", "Fish"));
		assertEquals(Set.of("LoisView type inconsistentWorld", "ClarkView disagreesWith JimmyView", "JimmyView disagreesWith ClarkView", "DoraView disagreesWith JimmyView",
			"JimmyView disagreesWith DoraView"), qualifications(h, NO_LABELS));
	}

	/** A world is compared with another as the world that it is: what it receives is part of it, but a conjecture is not for that incoherent when the reality is. */
	@Test
	void b1_aConjectureThatContradictsTheRealityIsDelusionalAndNotInconsistent() {
		Harness h = load(GOV + CHECK + DISJOINT + t(":flipper a :Bird") + t(":Perry :supposes :guess") + world(":guess", t(":flipper a :Fish")));
		assertEquals(Set.of("guess disagreesWith reality", "guess type delusionalWorld"), qualifications(h, NO_LABELS));
		assertEquals(Set.of(), h.rows(INCONSISTENT));
	}

	/** A conjecture that receives a reality that is incoherent by itself is in disagreement with no one: the reality is the one that is inconsistent. */
	@Test
	void b1_aConjectureThatReceivesAnIncoherentRealityIsInDisagreementWithNoOne() {
		Harness h = load(GOV + CHECK + BIRD_AND_FISH + t(":Perry :supposes :guess") + world(":guess", t(":Metropolis a :City")) + t(":Lois :believes :LoisView") + view(":LoisView", "Fish"));
		assertEquals(Set.of("?w=http://w3id.org/conjectures/reality"), h.rows(INCONSISTENT));
		assertEquals(Set.of(), qualifications(h, NO_LABELS).stream().filter(row -> row.contains("disagrees") || row.contains("delusional")).collect(java.util.stream.Collectors.toSet()));
	}

	// ---- B2: with the reality

	/** A doxastic world that disagrees with the reality is delusional, and the reality is never. */
	@Test
	void b2_theWorldThatDisagreesWithTheRealityIsDelusional() {
		Harness h = load(GOV + CHECK + DISJOINT + t(":flipper a :Bird") + t(":Lois :believes :LoisView") + view(":LoisView", "Fish"));
		assertEquals(Set.of("LoisView disagreesWith reality", "LoisView type delusionalWorld"), qualifications(h, NO_LABELS));
	}

	// ---- B3: two epistemic worlds

	/** Two epistemic worlds that clash are not in disagreement: the dataset is inconsistent, and the report says it about the reality, with each of them. */
	@Test
	void b3_twoEpistemicWorldsThatClash_makeTheRealityInconsistent() {
		Harness h = load(GOV + CHECK + t(":Alice :knows :E1") + t(":Bruno :knows :E2") + world(":E1", DISJOINT, t(":flipper a :Bird")) + world(":E2", t(":flipper a :Fish")));
		assertEquals(ONLY_THE_REALITY, h.rows(INCONSISTENT));
		assertEquals(Set.of(), qualifications(h, NO_LABELS).stream().filter(row -> !row.equals("reality type inconsistentWorld")).collect(java.util.stream.Collectors.toSet()));
		Set<String> report = diagnoses(h, NO_LABELS);
		assertEquals(Set.of("reality -> E1 @ flipper on - (OwlInconsistency)", "reality -> E2 @ flipper on - (OwlInconsistency)", "reality -> - @ flipper on - (OwlInconsistency)"), report);
	}

	/** The same with closedFor: two epistemic worlds that give different wings to Superman are not in disagreement, the reality is inconsistent (F5). */
	@Test
	void b3_twoEpistemicWorldsThatClashOnAClosedPredicate_makeTheRealityInconsistent() {
		Harness h = load(GOV + CLOSED_WINGS + t(":Alice :knows :E1") + t(":Bruno :knows :E2") + world(":E1", t(":Superman :wings 2")) + world(":E2", t(":Superman :wings 0")));
		assertEquals(ONLY_THE_REALITY, h.rows(INCONSISTENT));
		assertEquals(Set.of("reality type inconsistentWorld"), qualifications(h, NO_LABELS));
		assertEquals(Set.of("reality -> E1 @ Superman on wings (ClosedForViolation)", "reality -> E2 @ Superman on wings (ClosedForViolation)"), diagnoses(h, NO_LABELS));
	}

	/** An epistemic world and a doxastic one that clash are in disagreement, and the doxastic one is delusional about the reality that holds the other. */
	@Test
	void b3_anEpistemicAndADoxasticWorldThatClash_areInDisagreement() {
		Harness h = load(GOV + CHECK + t(":Alice :knows :E") + world(":E", DISJOINT, t(":flipper a :Bird")) + t(":Lois :believes :LoisView") + world(":LoisView", DISJOINT, t(":flipper a :Fish")));
		assertEquals(Set.of("LoisView disagreesWith reality", "LoisView type delusionalWorld", "LoisView disagreesWith E", "E disagreesWith LoisView"), qualifications(h, NO_LABELS));
		assertEquals(Set.of(), h.rows(INCONSISTENT));
	}

	// ---- B4: the shared worlds, D2: the verbatim ones

	/** A shared world is not compared, not even for closedFor; and the verbatim world that nobody cites is not either (D2): nothing disagrees with the archive. */
	@Test
	void b4_aSharedWorldIsNotComparedAndAVerbatimOneNeitherWithoutAnAsk() {
		Harness h = load(GOV + CLOSED_WINGS + t(":archive a dec:sharedWorld") + world(":archive", t(":Superman :wings 2")) + world(":rumor", t(":Superman :wings 0")));
		assertEquals(Set.of(), qualifications(h, NO_LABELS));
		assertEquals(Set.of(), diagnoses(h, NO_LABELS));
		assertFalse(h.askRoot("?a dec:disagreesWith ?b"));
	}

	/** A verbatim world cited by a verbatim predicate is not considered either, by itself or with another, with the global control; its own control asked for, it is. */
	@Test
	void d2_aVerbatimWorldIsConsideredOnlyWhenItsOwnControlIsAsked() {
		String data = GOV + DISJOINT + t(":flipper a :Bird") + t(":Lois :quotes :rumor") + t(":Perry :believes :guess") + world(":rumor", t(":flipper a :Fish"))
			+ view(":guess", "Bird");
		Harness global = load(data + CHECK);
		assertEquals(Set.of(), qualifications(global, NO_LABELS), "the rumor is not in it, though it clashes with the reality and with the guess");
		Harness asked = load(data + t(":rumor dec:checkInconsistencies true"));
		assertEquals(Set.of("rumor disagreesWith reality", "rumor disagreesWith guess", "guess disagreesWith rumor"), qualifications(asked, NO_LABELS),
			"a verbatim world is never delusional, and the siblings of the asked world are compared with it");
	}

	/** A verbatim world incoherent by itself is inconsistent only if its own control was asked for. */
	@Test
	void d2_aVerbatimWorldIsCheckedByItselfOnlyWhenAsked() {
		String data = GOV + t(":Lois :quotes :rumor") + world(":rumor", BIRD_AND_FISH);
		assertEquals(Set.of(), load(data + CHECK).rows(INCONSISTENT));
		assertEquals(Set.of("?w=urn:example:rumor"), load(data + t(":rumor dec:checkInconsistencies true")).rows(INCONSISTENT));
	}

	// ---- D1: closedFor is a global control of the closed values, not the OWL one

	/** A closedFor declaration alone does not ask for the OWL control: two worlds that clash only through OWL are not in disagreement; with dec:checkInconsistencies they are. */
	@Test
	void d1_aClosedForDeclarationDoesNotAskForTheOwlControl() {
		String data = GOV + CLOSED_WINGS + t(":Lois :believes :LoisView") + t(":Clark :believes :ClarkView") + view(":LoisView", "Bird") + view(":ClarkView", "Fish");
		Harness closed = load(data);
		assertEquals(Set.of(), qualifications(closed, NO_LABELS), "the OWL clash is not looked for");
		assertEquals(Set.of(), diagnoses(closed, NO_LABELS));
		Harness global = load(data + CHECK);
		assertEquals(Set.of("LoisView disagreesWith ClarkView", "ClarkView disagreesWith LoisView"), qualifications(global, NO_LABELS));
		assertEquals(Set.of("LoisView -> ClarkView @ flipper on - (OwlInconsistency)", "ClarkView -> LoisView @ flipper on - (OwlInconsistency)"), diagnoses(global, NO_LABELS));
	}

	/** With both asked, the OWL clash and the closed values are both diagnosed; with closedFor alone, only the closed values. */
	@Test
	void d1_closedForAloneDiagnosesOnlyTheClosedValues() {
		String data = GOV + CLOSED_WINGS + t(":Lois :believes :LoisView") + t(":Clark :believes :ClarkView")
			+ world(":LoisView", DISJOINT, t(":flipper a :Bird"), t(":Superman :wings 2")) + world(":ClarkView", DISJOINT, t(":flipper a :Fish"), t(":Superman :wings 0"));
		assertEquals(Set.of("LoisView -> ClarkView @ Superman on wings (ClosedForViolation)", "ClarkView -> LoisView @ Superman on wings (ClosedForViolation)"), diagnoses(load(data), NO_LABELS));
		assertEquals(Set.of("LoisView -> ClarkView @ Superman on wings (ClosedForViolation)", "ClarkView -> LoisView @ Superman on wings (ClosedForViolation)",
			"LoisView -> ClarkView @ flipper on - (OwlInconsistency)", "ClarkView -> LoisView @ flipper on - (OwlInconsistency)"), diagnoses(load(data + CHECK), NO_LABELS));
	}
}
