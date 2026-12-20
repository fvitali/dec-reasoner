/*
 * SPDX-License-Identifier: MIT
 * DisagreementAcceptanceTest.java - acceptance of the disagreement between two worlds and of the controls (points B1-B4, D1, D2, E2).
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.AcceptanceData.BOLTRAFFIO;
import static org.w3id.conjectures.batteria.AcceptanceData.LEONARDO;
import static org.w3id.conjectures.batteria.AcceptanceData.NO_LABELS;
import static org.w3id.conjectures.batteria.AcceptanceData.REALITY_INCONSISTENT;
import static org.w3id.conjectures.batteria.AcceptanceData.SINGLE_AUTHOR;
import static org.w3id.conjectures.batteria.AcceptanceData.SINGLE_AUTHOR_FILE;
import static org.w3id.conjectures.batteria.AcceptanceData.mentioning;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.CHECK;
import static org.w3id.conjectures.batteria.Diagnoses.CLOSED_WINGS;
import static org.w3id.conjectures.batteria.Diagnoses.DISJOINT;
import static org.w3id.conjectures.batteria.Diagnoses.answers;
import static org.w3id.conjectures.batteria.Diagnoses.diagnoses;
import static org.w3id.conjectures.batteria.Diagnoses.qualifications;
import static org.w3id.conjectures.batteria.Diagnoses.qualificationsIn;
import static org.w3id.conjectures.batteria.Diagnoses.shortName;
import static org.w3id.conjectures.batteria.Diagnoses.view;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Two worlds disagree when their union violates what each of them alone does not (an SHACL form, an OWL clash, a closedFor
 * declaration). The reality is a party like the others, and the other party is delusional. Two epistemic worlds that clash make
 * the reality inconsistent; the shared worlds and the verbatim ones are not compared. Lois Lane, Clark Kent, Jimmy Olsen and the
 * contested Salvator Mundi. Plain tests through SPARQL on the public interface.
 */
class DisagreementAcceptanceTest {
	private static final String BIRD_AND_FISH = t(":flipper a :Bird") + t(":flipper a :Fish");
	private static final Set<String> BOTH_WAYS = Set.of("LoisView disagreesWith JimmyView", "JimmyView disagreesWith LoisView");
	private static final Set<String> JIMMY_AGAINST_THE_REALITY = Set.of("JimmyView disagreesWith reality", "JimmyView type delusionalWorld");
	private static final String ANY_DISAGREEMENT = "?a dec:disagreesWith ?b";
	private static final Set<String> ONLY_THE_REALITY = Set.of("reality type inconsistentWorld");

	/** Lois and Jimmy as doxastic observers of the two worlds named after them. */
	private static String beliefs() {
		return GOV + t(":Lois :believes :LoisView") + t(":Jimmy :believes :JimmyView");
	}

	// ---- B1: the disagreement is between two worlds

	/** Two doxastic worlds whose union clashes: each disagrees with the other, and neither with the reality, which does not take part. */
	@Test
	void b1_anOwlClashBetweenTwoWorldsIsADisagreementBothWays() {
		Harness h = Harness.fresh(Profile.IO).load(beliefs() + view(":LoisView", "Bird") + view(":JimmyView", "Fish") + CHECK);
		assertEquals(BOTH_WAYS, qualifications(h, NO_LABELS));
		assertEquals(Set.of("LoisView -> JimmyView @ flipper on - (OwlInconsistency)", "JimmyView -> LoisView @ flipper on - (OwlInconsistency)"), diagnoses(h, NO_LABELS));
	}

	/** A form in a shared world is valid in both worlds; the two attributions of Salvator Mundi violate it only together. */
	@Test
	void b1_aShaclFormViolatedOnlyByTheUnionIsADisagreement() {
		String data = beliefs() + t(":ArtRules a dec:sharedWorld") + world(":ArtRules", SINGLE_AUTHOR) + world(":LoisView", LEONARDO) + world(":JimmyView", BOLTRAFFIO) + CHECK;
		Harness h = Harness.fresh(Profile.IO).load(data);
		assertEquals(BOTH_WAYS, qualifications(h, NO_LABELS));
		assertTrue(h.ask("ASK { GRAPH dec:validationReport { ?r dec:validatedWorld :LoisView ; sh:sourceConstraintComponent sh:MaxCountConstraintComponent } }"),
			"the report tells which form the union violates, for each of the two worlds");
	}

	/** A closedFor declaration: Lois says Superman has two wings, Jimmy none. */
	@Test
	void b1_aClosedForClashBetweenTwoWorldsIsADisagreement() {
		Harness h = Harness.fresh(Profile.IO).load(beliefs() + CLOSED_WINGS + world(":LoisView", t(":Superman :wings 2")) + world(":JimmyView", t(":Superman :wings 0")));
		assertEquals(BOTH_WAYS, qualifications(h, NO_LABELS));
		assertEquals(Set.of("LoisView -> JimmyView @ Superman on wings (ClosedForViolation)", "JimmyView -> LoisView @ Superman on wings (ClosedForViolation)"), diagnoses(h, NO_LABELS));
	}

	/** A world that is incoherent by itself is inconsistent, and is not for this in disagreement with the others. */
	@Test
	void b1_aWorldInconsistentByItselfIsNotInDisagreementWithTheOthers() {
		Harness h = Harness.fresh(Profile.IO).load(beliefs() + t(":flipper a :Bird") + world(":LoisView", DISJOINT, BIRD_AND_FISH) + view(":JimmyView", "Bird") + CHECK);
		assertEquals(Set.of("LoisView type inconsistentWorld"), qualifications(h, NO_LABELS));
	}

	/** The same with a form: Lois alone gives Salvator Mundi to two authors and violates the form by herself. */
	@Test
	void b1_aFormViolatedByAWorldAloneIsNotADisagreement() {
		String data = beliefs() + t(":ArtRules a dec:sharedWorld") + world(":ArtRules", SINGLE_AUTHOR) + world(":LoisView", LEONARDO, BOLTRAFFIO) + world(":JimmyView", LEONARDO) + CHECK;
		assertEquals(Set.of("LoisView type inconsistentWorld"), qualifications(Harness.fresh(Profile.IO).load(data), NO_LABELS));
	}

	// ---- B2: the reality is a party

	/** The world that clashes with the reality is delusional, the reality is not, and nothing is inconsistent. */
	@Test
	void b2_theWorldThatClashesWithTheRealityIsDelusional() {
		Harness h = Harness.fresh(Profile.IO).load(beliefs() + DISJOINT + t(":flipper a :Bird") + view(":JimmyView", "Fish") + CHECK);
		assertEquals(JIMMY_AGAINST_THE_REALITY, qualifications(h, NO_LABELS));
		assertFalse(h.askRoot("dec:reality a dec:delusionalWorld"));
	}

	/** A form of the shapes file is valid for the reality; the world that contends with the reality about Salvator Mundi is delusional. */
	@Test
	void b2_aFormOfTheShapesFileAppliesToTheRealityAgainstAWorld() {
		Harness h = HarnessFactories.withShapes(Profile.IO, SINGLE_AUTHOR_FILE).load(beliefs() + LEONARDO + world(":JimmyView", BOLTRAFFIO) + CHECK);
		assertEquals(JIMMY_AGAINST_THE_REALITY, qualifications(h, NO_LABELS));
	}

	/** closedFor against the reality, with no other control. */
	@Test
	void b2_closedForAgainstTheRealityMakesTheWorldDelusional() {
		Harness h = Harness.fresh(Profile.IO).load(beliefs() + CLOSED_WINGS + t(":Superman :wings 2") + world(":JimmyView", t(":Superman :wings 0")));
		assertEquals(JIMMY_AGAINST_THE_REALITY, qualifications(h, NO_LABELS));
	}

	// ---- B3: two epistemic worlds

	private static String knowers() {
		return GOV + t(":Lois :knows :LoisView") + t(":Perry :knows :PerryView");
	}

	/** Two epistemic worlds that clash are not in disagreement: the reality is inconsistent, and nothing else is qualified. */
	@Test
	void b3_twoEpistemicWorldsThatClashMakeTheRealityInconsistent() {
		Harness h = Harness.fresh(Profile.IO).load(knowers() + view(":LoisView", "Bird") + view(":PerryView", "Fish") + CHECK);
		assertEquals(ONLY_THE_REALITY, qualifications(h, NO_LABELS));
	}

	/** The same with closedFor, which is enough to ask for the control. */
	@Test
	void b3_twoEpistemicWorldsThatClashOnClosedForMakeTheRealityInconsistent() {
		Harness h = Harness.fresh(Profile.IO).load(knowers() + CLOSED_WINGS + world(":LoisView", t(":Superman :wings 2")) + world(":PerryView", t(":Superman :wings 0")));
		assertEquals(ONLY_THE_REALITY, qualifications(h, NO_LABELS));
	}

	/** A doxastic world against an epistemic one: it clashes with the reality, which holds the epistemic world, and is delusional; the epistemic world is not, and the reality is consistent. */
	@Test
	void b3_aDoxasticWorldAgainstAnEpistemicOneIsDelusionalAgainstTheReality() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :knows :LoisView") + t(":Jimmy :believes :JimmyView") + view(":LoisView", "Bird") + view(":JimmyView", "Fish") + CHECK);
		Set<String> rows = qualifications(h, NO_LABELS);
		assertTrue(rows.containsAll(JIMMY_AGAINST_THE_REALITY), rows.toString());
		assertFalse(rows.contains("LoisView type delusionalWorld") || rows.contains("LoisView type inconsistentWorld") || rows.contains("reality type inconsistentWorld"), rows.toString());
	}

	// ---- B4: the shared worlds are not compared

	private static String registry(String... lines) {
		return t(":Registry a dec:sharedWorld") + world(":Registry", lines);
	}

	/**
	 * A shared world is in the reality and in every world that receives it, the doxastic ones included: the doxastic world that clashes with it
	 * is inconsistent by itself, and the shared world is in no row of the comparisons.
	 */
	@Test
	void b4_aSharedWorldIsNotComparedButItIsInTheWorldsThatReceiveIt() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Jimmy :believes :JimmyView") + registry(DISJOINT, t(":flipper a :Bird")) + view(":JimmyView", "Fish") + CHECK);
		Set<String> rows = qualifications(h, NO_LABELS);
		assertTrue(rows.contains("JimmyView type inconsistentWorld"), rows.toString());
		assertEquals(Set.of(), mentioning(rows, "Registry"));
		assertFalse(h.askRoot(REALITY_INCONSISTENT));
	}

	/** The same in closedFor: the doxastic world that clashes with the shared content is inconsistent by itself (not delusional, not in a disagreement), and the shared world is in no row (user rule on shared worlds, E06). */
	@Test
	void b4_aSharedWorldIsNotComparedInClosedForEither() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Jimmy :believes :JimmyView") + CLOSED_WINGS + registry(t(":Superman :wings 2")) + world(":JimmyView", t(":Superman :wings 0")));
		Set<String> rows = qualifications(h, NO_LABELS);
		assertEquals(Set.of("JimmyView type inconsistentWorld"), rows);
		assertEquals(Set.of(), mentioning(rows, "Registry"));
		assertFalse(h.askRoot(REALITY_INCONSISTENT));
	}

	/**
	 * A shared world is never compared by itself, but its content is in every world that receives it and in the reality. A shared world and an epistemic one
	 * that clash (OWL, closedFor, SHACL) make the epistemic world inconsistent by itself and the reality inconsistent, with no disagreement and no row that names
	 * the shared world (clarification of the user).
	 */
	@Test
	void b4_aSharedWorldThatClashesWithAnEpistemicOneMakesItAndTheRealityInconsistent() {
		Map<String, Harness> cases = Map.of(
			"owl", Harness.fresh(Profile.IO).load(GOV + t(":Perry :knows :PerryView") + registry(DISJOINT, t(":flipper a :Bird")) + view(":PerryView", "Fish") + CHECK),
			"closedFor", Harness.fresh(Profile.IO).load(GOV + t(":Perry :knows :PerryView") + CLOSED_WINGS + registry(t(":Superman :wings 2")) + world(":PerryView", t(":Superman :wings 0"))),
			"shacl", Harness.fresh(Profile.IO).load(GOV + t(":Perry :knows :PerryView") + registry(SINGLE_AUTHOR, LEONARDO) + world(":PerryView", BOLTRAFFIO) + CHECK));
		for (Map.Entry<String, Harness> one : cases.entrySet()) {
			Set<String> rows = qualifications(one.getValue(), NO_LABELS);
			assertEquals(Set.of("PerryView type inconsistentWorld", "reality type inconsistentWorld"), rows, one.getKey());
			assertFalse(one.getValue().askRoot(ANY_DISAGREEMENT), one.getKey() + ": no disagreement");
			assertFalse(one.getValue().ask("ASK { GRAPH dec:validationReport { ?r dec:comparedWith :Registry } }"), one.getKey() + ": the shared world is never the compared one");
		}
	}

	/**
	 * A doxastic or conjectural world receives the shared content too: when it conflicts with its own content (closedFor or OWL) the world is inconsistent by
	 * itself, with no disagreement; the reality stays consistent, the conflict being only in that world; the shared world is in no row and never the compared world.
	 */
	@ParameterizedTest
	@CsvSource({ "believes", "supposes" })
	void b4_aSharedWorldIsNeverTheComparedWorldOfADoxasticOne(String predicate) {
		Map<String, Harness> cases = Map.of(
			"closedFor", Harness.fresh(Profile.IO).load(GOV + t(":Jimmy :" + predicate + " :JimmyView") + CLOSED_WINGS + registry(t(":Superman :wings 2")) + world(":JimmyView", t(":Superman :wings 0"))),
			"owl", Harness.fresh(Profile.IO).load(GOV + t(":Jimmy :" + predicate + " :JimmyView") + registry(DISJOINT, t(":flipper a :Bird")) + view(":JimmyView", "Fish") + CHECK));
		for (Map.Entry<String, Harness> one : cases.entrySet()) {
			String how = predicate + " " + one.getKey();
			Harness h = one.getValue();
			Set<String> rows = qualifications(h, NO_LABELS);
			assertEquals(Set.of("JimmyView type inconsistentWorld"), mentioning(rows, "JimmyView"), how + ": inconsistent by itself, in no disagreement");
			assertEquals(Set.of(), mentioning(rows, "Registry"), how);
			assertFalse(h.askRoot(ANY_DISAGREEMENT), how);
			assertFalse(h.ask("ASK { GRAPH dec:validationReport { ?r dec:comparedWith :Registry } }"), how);
			assertFalse(h.askRoot(REALITY_INCONSISTENT), how + ": the conflict is only in the world");
		}
	}

	/** Two shared worlds that clash are in the reality, which is inconsistent; neither is in a row of the comparisons. */
	@Test
	void b4_twoSharedWorldsThatClashMakeTheRealityInconsistent() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + CLOSED_WINGS + registry(t(":Superman :wings 2")) + t(":Archive a dec:sharedWorld") + world(":Archive", t(":Superman :wings 0")));
		assertEquals(Set.of("reality type inconsistentWorld"), qualifications(h, NO_LABELS));
	}

	// ---- D1: closedFor asks for the control

	private static final String SIX_VIEWS = beliefs() + t(":Dora :believes :Outer") + view(":LoisView", "Bird") + view(":JimmyView", "Fish")
		+ world(":Outer", t(":Frank :believes :Inner1"), t(":Gus :believes :Inner2"))
		+ world(":Inner1", DISJOINT, t(":flipper a :Bird"), t(":Superman :wings 2"), t(":Superman :worn :Cape")) + world(":Inner2", DISJOINT, t(":flipper a :Fish"), t(":Superman :wings 0"), t(":Jimmy :worn :Cape"));

	/**
	 * A closedFor declaration is a global control of the closed values, at every level, and not the OWL one: its diagnoses are those of the same
	 * declaration with [] dec:checkInconsistencies true that are about closed values, the nested worlds included; the OWL clashes are found only with the request.
	 */
	@ParameterizedTest
	@CsvSource({ "rdf:subject,wings", "rdf:object,worn" })
	void d1_aClosedForDeclarationIsTheGlobalControlOfClosedValues(String position, String predicate) {
		String closed = t(position + " dec:closedFor :" + predicate);
		Harness alone = Harness.fresh(Profile.IO).load(SIX_VIEWS + closed);
		Harness global = Harness.fresh(Profile.IO).load(SIX_VIEWS + closed + CHECK);
		Set<String> closedOnly = diagnoses(alone, NO_LABELS);
		assertFalse(closedOnly.isEmpty());
		assertTrue(closedOnly.stream().noneMatch(row -> row.contains("OwlInconsistency")), "the OWL clash is not looked for: " + closedOnly);
		assertTrue(diagnoses(global, NO_LABELS).contains("LoisView -> JimmyView @ flipper on - (OwlInconsistency)"), "with the request it is");
		assertEquals(diagnoses(global, NO_LABELS).stream().filter(row -> row.contains("ClosedForViolation")).collect(java.util.stream.Collectors.toSet()), closedOnly,
			"the closed values are compared the same, with or without the OWL control");
		assertTrue(qualifications(alone, NO_LABELS).stream().anyMatch(row -> row.contains("Inner")), "the worlds inside the other are compared");
		assertTrue(qualifications(global, NO_LABELS).size() > qualifications(alone, NO_LABELS).size());
	}

	// ---- D2: the verbatim worlds are left out

	/** Verbatim worlds that would clash, be incoherent or contend with the reality are in no row, with the global control. */
	@Test
	void d2_aVerbatimWorldIsNeverConsidered() {
		String data = GOV + DISJOINT + t(":flipper a :Bird") + t(":Lois :believes :LoisView") + t(":Perry :quotes :Rumour") + t(":Perry :quotes :Gossip")
			+ view(":LoisView", "Bird") + view(":Rumour", "Fish") + world(":Gossip", DISJOINT, BIRD_AND_FISH) + CHECK;
		Harness h = Harness.fresh(Profile.IO).load(data);
		assertEquals(Set.of(), qualifications(h, NO_LABELS), "neither against the reality, nor against Lois, nor by itself");
		assertEquals(Set.of(), diagnoses(h, NO_LABELS));
	}

	/** And in closedFor. */
	@Test
	void d2_aVerbatimWorldIsLeftOutOfClosedForToo() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + CLOSED_WINGS + t(":Lois :believes :LoisView") + t(":Perry :quotes :Rumour") + world(":LoisView", t(":Superman :wings 2")) + world(":Rumour", t(":Superman :wings 0")));
		assertEquals(Set.of(), qualifications(h, NO_LABELS));
	}

	/** A verbatim world inside another one is not compared with its siblings or its container. */
	@Test
	void d2_aNestedVerbatimWorldIsNotCompared() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :believes :Outer") + world(":Outer", DISJOINT, t(":flipper a :Bird"), t(":Clark :believes :Inner1"), t(":Frank :quotes :Inner2"))
			+ view(":Inner1", "Bird") + view(":Inner2", "Fish") + CHECK);
		assertEquals(Set.of(), qualifications(h, NO_LABELS), "Fish would clash with the container and with the sibling, were the verbatim world considered");
	}

	/** The one exception: a verbatim world with its own control is checked by itself and against its siblings and the reality; the others are not. */
	@Test
	void d2_aVerbatimWorldWithItsOwnControlIsChecked() {
		String data = GOV + t(":Lois :believes :LoisView") + t(":Perry :quotes :Rumour") + t(":Perry :quotes :Gossip") + t(":Perry :quotes :Hearsay")
			+ view(":LoisView", "Bird") + world(":Rumour", DISJOINT, BIRD_AND_FISH) + world(":Gossip", DISJOINT, BIRD_AND_FISH) + view(":Hearsay", "Fish");
		Harness none = Harness.fresh(Profile.IO).load(data);
		assertEquals(Set.of(), qualifications(none, NO_LABELS));
		Harness h = Harness.fresh(Profile.IO).load(data + t(":Rumour dec:checkInconsistencies true") + t(":Hearsay dec:checkInconsistencies true"));
		Set<String> rows = qualifications(h, NO_LABELS);
		assertTrue(rows.contains("Rumour type inconsistentWorld"), "checked by itself: " + rows);
		assertFalse(rows.contains("Gossip type inconsistentWorld"), "the other verbatim world is not: " + rows);
		assertTrue(rows.containsAll(Set.of("Hearsay disagreesWith LoisView", "LoisView disagreesWith Hearsay")), "checked against its sibling: " + rows);
	}

	// ---- E2: the nested worlds are checked by themselves

	/**
	 * With the global control a nested world incoherent by itself is inconsistent in the graph of its container, with no disagreement; the graph with a name, a world of the root level, is too
	 * in the default graph. The occurrence holds what the graph holds, so it has the name of the graph.
	 */
	@Test
	void e2_aNestedWorldIsCheckedByItself() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :believes :Outer") + world(":Outer", t(":Clark :believes :Inner1"), t(":Dora :believes :Inner2")) + world(":Inner1", DISJOINT, BIRD_AND_FISH)
			+ view(":Inner2", "Bird") + CHECK);
		// the graph Inner1 is cited by Outer, so it is a doxastic world of the root level too, and the global control checks it as it checks its occurrence
		assertEquals(Set.of("Inner1 type inconsistentWorld"), qualifications(h, NO_LABELS), "in the default graph: the graph as a world of the reality");
		assertEquals(Set.of("Inner1 type inconsistentWorld"), qualificationsIn(h, NO_LABELS, ":Outer"), "in the graph of the container: the occurrence, which has the name of the graph");
		assertEquals(Set.of("Inner1 -> - @ flipper on - (OwlInconsistency)"), diagnoses(h, NO_LABELS), "the report has one result for both: they have the same name, and ValidationReport.build drops the duplicates by their full identity (message, focus, path)");
		assertTrue(h.askRoot(":Inner1 a dec:inconsistentWorld"), "the graph is a world of the root level, inconsistent by itself as its counterpart is");
	}

	/** The incoherence of a nested world goes up only as far as the worlds that give. */
	@ParameterizedTest
	@CsvSource({ "knows,knows,true,true", "believes,knows,true,false", "knows,believes,false,false" })
	void e2_theIncoherenceOfANestedWorldRisesAsFarAsTheWorldsThatGive(String outer, String inner, boolean outerInconsistent, boolean realityInconsistent) {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :" + outer + " :Outer") + world(":Outer", t(":Clark :" + inner + " :Inner1")) + world(":Inner1", DISJOINT, BIRD_AND_FISH) + CHECK);
		String how = outer + " then " + inner;
		assertTrue(h.askGraph(":Outer", "<" + h.citedIn(":Outer", ":Clark :" + inner) + "> a dec:inconsistentWorld"), how);
		assertEquals(outerInconsistent, h.askRoot(":Outer a dec:inconsistentWorld"), how);
		assertEquals(realityInconsistent, h.askRoot(REALITY_INCONSISTENT), how);
	}

	/** A verbatim world with its own control that clashes with the reality disagrees with it, and is not delusional (the verbatim world is never). */
	@Test
	void f9_aVerbatimWorldWithItsOwnControlAgainstTheRealityIsNotDelusional() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + DISJOINT + t(":flipper a :Bird") + t(":Perry :quotes :Hearsay") + view(":Hearsay", "Fish") + t(":Hearsay dec:checkInconsistencies true"));
		Set<String> rows = qualifications(h, NO_LABELS);
		assertTrue(rows.contains("Hearsay disagreesWith reality"), rows.toString());
		assertFalse(rows.contains("Hearsay type delusionalWorld"), rows.toString());
	}
}
