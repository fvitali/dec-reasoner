/*
 * SPDX-License-Identifier: MIT
 * ShaclPermeationAcceptanceTest.java - acceptance of the SHACL forms that follow the permeation (points C1-C3).
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.AcceptanceData.BOLTRAFFIO;
import static org.w3id.conjectures.batteria.AcceptanceData.LEONARDO;
import static org.w3id.conjectures.batteria.AcceptanceData.NO_LABELS;
import static org.w3id.conjectures.batteria.AcceptanceData.REALITY_INCONSISTENT;
import static org.w3id.conjectures.batteria.AcceptanceData.mentioning;
import static org.w3id.conjectures.batteria.AcceptanceData.SINGLE_AUTHOR;
import static org.w3id.conjectures.batteria.AcceptanceData.SINGLE_AUTHOR_FILE;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.CHECK;
import static org.w3id.conjectures.batteria.Diagnoses.answers;
import static org.w3id.conjectures.batteria.Diagnoses.qualifications;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A form is a triple like the others: written in a world it is valid there, from the shapes file it is valid for the reality,
 * in a shared world it is valid for every world, the doxastic ones included. A form is valid in a world when it is in the
 * content of the world after the permeation. A form violated makes the world inconsistent, and the reality if the world is
 * epistemic; it never makes a world delusional by itself. The form used says that a painting has at most one author: Lois,
 * Jimmy and the contested Salvator Mundi. Plain tests through SPARQL on the public interface.
 */
class ShaclPermeationAcceptanceTest {
	private static final String TWO_AUTHORS_IN_ONE_WORLD = LEONARDO + BOLTRAFFIO;
	private static final String INCONSISTENT = "SELECT ?w WHERE { ?w a dec:inconsistentWorld }";

	// ---- C1: where a form is valid

	/** A form written in a world is valid there and in no other: Jimmy has the same two attributions and no form. */
	@Test
	void c1_aFormWrittenInAWorldIsValidInThatWorld() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :believes :LoisView") + t(":Jimmy :believes :JimmyView") + world(":LoisView", SINGLE_AUTHOR, LEONARDO, BOLTRAFFIO)
			+ world(":JimmyView", LEONARDO, BOLTRAFFIO) + CHECK);
		assertEquals(Set.of("LoisView type inconsistentWorld"), qualifications(h, NO_LABELS), "inconsistent, and delusional for nobody");
		assertFalse(h.askRoot(REALITY_INCONSISTENT));
	}

	/**
	 * A form of the shapes file is valid for the reality: the reality with two authors is inconsistent. The doxastic world with the two
	 * attributions does not receive the form, so it is not inconsistent; but it violates the form with the reality, which does not by itself.
	 */
	@Test
	void c1_aFormOfTheShapesFileIsValidForTheReality() {
		String data = GOV + t(":Jimmy :believes :JimmyView") + world(":JimmyView", TWO_AUTHORS_IN_ONE_WORLD) + CHECK;
		Harness belief = HarnessFactories.withShapes(Profile.IO, SINGLE_AUTHOR_FILE).load(data);
		assertEquals(Set.of("JimmyView disagreesWith reality", "JimmyView type delusionalWorld"), qualifications(belief, NO_LABELS), "not inconsistent: the form is not in its content");
		Harness h = HarnessFactories.withShapes(Profile.IO, SINGLE_AUTHOR_FILE).load(data + TWO_AUTHORS_IN_ONE_WORLD);
		assertEquals(Set.of("reality type inconsistentWorld"), qualifications(h, NO_LABELS), "the reality with two authors violates its form; the world violates it with the reality, as the reality does by itself");
	}

	/** A form in a shared world is valid for every world, the doxastic and the conjectural ones included. */
	@ParameterizedTest
	@CsvSource({ "believes", "supposes" })
	void c1_aFormInASharedWorldIsValidForEveryWorld(String predicate) {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":ArtRules a dec:sharedWorld") + world(":ArtRules", SINGLE_AUTHOR) + t(":Jimmy :" + predicate + " :JimmyView")
			+ world(":JimmyView", TWO_AUTHORS_IN_ONE_WORLD) + CHECK);
		assertEquals(Set.of("JimmyView type inconsistentWorld"), mentioning(qualifications(h, NO_LABELS), "JimmyView"), predicate + ": inconsistent, in no disagreement, not delusional");
		assertFalse(h.askRoot(REALITY_INCONSISTENT), predicate);
	}

	/** A form that sits in an epistemic world reaches the reality, and the conjecture receives it with the reality; the doxastic world does not. */
	@Test
	void c1_aFormIsValidInAWorldThatReceivesItByPermeation() {
		String rules = GOV + t(":Perry :knows :ArtRules") + world(":ArtRules", SINGLE_AUTHOR);
		Harness conjecture = Harness.fresh(Profile.IO).load(rules + t(":Jimmy :supposes :JimmyView") + world(":JimmyView", TWO_AUTHORS_IN_ONE_WORLD) + CHECK);
		assertEquals(Set.of("JimmyView type inconsistentWorld"), mentioning(qualifications(conjecture, NO_LABELS), "JimmyView"), "a conjecture receives the reality, and its forms");
		Harness belief = Harness.fresh(Profile.IO).load(rules + t(":Jimmy :believes :JimmyView") + world(":JimmyView", TWO_AUTHORS_IN_ONE_WORLD) + CHECK);
		assertFalse(belief.askRoot(":JimmyView a dec:inconsistentWorld"), "a doxastic world does not receive the reality, and the form is not in its content");
	}

	/** The forms that SHACL does not apply are the same as before when SHACL is off, and the form that goes stops applying. */
	@Test
	void c1_withValidationOffOrTheFormDeletedTheWorldIsConsistent() {
		String world = GOV + t(":Lois :believes :LoisView") + CHECK;
		String shape = world(":LoisView", SINGLE_AUTHOR);
		String content = world(":LoisView", TWO_AUTHORS_IN_ONE_WORLD);
		assertFalse(Harness.fresh(Profile.IO).load(world + shape + content + t("[] dec:validate false")).askRoot(":LoisView a dec:inconsistentWorld"));
		Harness h = Harness.fresh(Profile.IO).load(world + shape + content);
		assertTrue(h.askRoot(":LoisView a dec:inconsistentWorld"));
		h.remove(shape);
		assertEquals(answers(Harness.fresh(Profile.IO).load(world + content)), answers(h), "deleting equals never having loaded");
	}

	// ---- C2: a violated form

	/** A violated form makes the world inconsistent; if the world is epistemic, the reality too. */
	@ParameterizedTest
	@CsvSource({ "believes,false", "supposes,false", "knows,true" })
	void c2_aViolatedFormMakesTheWorldInconsistentAndTheRealityIfItIsEpistemic(String predicate, boolean reality) {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :" + predicate + " :LoisView") + world(":LoisView", SINGLE_AUTHOR, TWO_AUTHORS_IN_ONE_WORLD) + CHECK);
		assertEquals(reality, h.askRoot(REALITY_INCONSISTENT), predicate);
		assertTrue(h.askRoot(":LoisView a dec:inconsistentWorld") || reality, predicate + ": the world itself, unless only the reality is qualified");
		assertFalse(h.askRoot("?w a dec:delusionalWorld"), "no delusion comes from a form violated by a world alone");
		assertFalse(h.askRoot("?a dec:disagreesWith ?b"));
	}

	/** The disagreement that a form gives is with another world, never from the violation of a world alone: Lois and Jimmy contend, nobody is delusional. */
	@Test
	void c2_theDelusionDoesNotComeFromAFormViolatedByAWorldAlone() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":ArtRules a dec:sharedWorld") + world(":ArtRules", SINGLE_AUTHOR) + t(":Lois :believes :LoisView") + world(":LoisView", TWO_AUTHORS_IN_ONE_WORLD)
			+ t(":Curator :knows :Catalogue") + world(":Catalogue", t(":Guernica :attributedTo :Picasso")) + CHECK);
		assertEquals(Set.of("LoisView type inconsistentWorld"), qualifications(h, NO_LABELS));
	}

	// ---- C3: what no longer holds

	/** An epistemic world is not immune to SHACL: the form violated inside it makes the reality inconsistent. */
	@Test
	void c3_anEpistemicWorldIsValidatedLikeTheOthers() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Perry :knows :PerryView") + world(":PerryView", SINGLE_AUTHOR, TWO_AUTHORS_IN_ONE_WORLD) + CHECK);
		assertTrue(h.askRoot(REALITY_INCONSISTENT));
		assertFalse(h.askRoot("?w a dec:delusionalWorld"));
	}

	/** The nested worlds are validated: the form inside the counterpart is violated inside it, and so inside the graph, a doxastic world of the root level. */
	@Test
	void c3_theNestedWorldsAreValidated() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :believes :Outer") + world(":Outer", t(":Clark :believes :Inner")) + world(":Inner", SINGLE_AUTHOR, TWO_AUTHORS_IN_ONE_WORLD) + CHECK);
		// the occurrence of Inner in Outer holds what the graph holds: it has the name of the graph, inconsistent in the graph of Outer as the graph is in the default graph
		assertEquals(Set.of("Inner type inconsistentWorld"), qualifications(h, Map.of()));
		assertEquals(Set.of("Inner type inconsistentWorld"), Diagnoses.qualificationsIn(h, Map.of(), ":Outer"));
		assertTrue(h.askRoot(":Inner a dec:inconsistentWorld"), "the graph with a name is a doxastic world of the root level too, because Outer cites it (decision of 2026-11-29)");
	}

	/** An epistemic chain: the nested world that violates its form makes its container inconsistent and, as the chain is epistemic, the reality. */
	@ParameterizedTest
	@CsvSource({ "knows,knows,true,true", "believes,knows,true,false", "knows,believes,false,false" })
	void c3_theViolationOfANestedFormRisesAlongTheEpistemicChain(String outer, String inner, boolean outerInconsistent, boolean reality) {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :" + outer + " :Outer") + world(":Outer", t(":Clark :" + inner + " :Inner")) + world(":Inner", SINGLE_AUTHOR, TWO_AUTHORS_IN_ONE_WORLD) + CHECK);
		String how = outer + " then " + inner;
		assertEquals(outerInconsistent, h.askRoot(":Outer a dec:inconsistentWorld"), how);
		assertEquals(reality, h.askRoot(REALITY_INCONSISTENT), how);
	}

	/** Only the worlds that the data cite are validated: the forms of an uncited graph do nothing, as before. */
	@Test
	void c3_aFormInAnUncitedGraphDoesNothing() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :believes :LoisView") + world(":LoisView", LEONARDO) + world(":Nobody", SINGLE_AUTHOR, TWO_AUTHORS_IN_ONE_WORLD) + CHECK);
		assertEquals(Set.of(), h.rows(INCONSISTENT));
	}

	// ---- F6-F8: incompleteness, the union and the default graph

	private static final String PAINTING_NEEDS_AN_AUTHOR = "@prefix : <urn:example:> .\n@prefix sh: <http://www.w3.org/ns/shacl#> .\n"
		+ ":AuthorShape a sh:NodeShape ; sh:targetClass :Painting ; sh:property :AuthorPath .\n:AuthorPath a sh:PropertyShape ; sh:path :attributedTo ; sh:minCount 1 .\n";
	private static final String NEEDS_AN_AUTHOR_IN_A_WORLD = ":AuthorShape a sh:NodeShape ; sh:targetClass :Painting ; sh:property :AuthorPath .\n"
		+ ":AuthorPath a sh:PropertyShape ; sh:path :attributedTo ; sh:minCount 1 .\n";

	/** An incompleteness of the open world (minCount) does not make the reality inconsistent: it stays a result of the report. */
	@Test
	void f6_anIncompletenessOfTheRealityIsReportedAndDoesNotMakeItInconsistent() {
		Harness h = HarnessFactories.withShapes(Profile.IO, PAINTING_NEEDS_AN_AUTHOR).load(GOV + t(":Guernica a :Painting") + CHECK);
		assertFalse(h.askRoot(REALITY_INCONSISTENT));
		assertEquals(Set.of(), h.rows(INCONSISTENT));
		assertTrue(h.ask("ASK { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent sh:MinCountConstraintComponent ; dec:validatedWorld dec:reality } }"));
	}

	/** The same inside a world: reported for the world, which is not inconsistent (and the reality neither, even if the world is epistemic). */
	@ParameterizedTest
	@CsvSource({ "believes", "knows" })
	void f6_anIncompletenessInAWorldIsReportedAndDoesNotMakeItInconsistent(String predicate) {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :" + predicate + " :LoisView") + world(":LoisView", NEEDS_AN_AUTHOR_IN_A_WORLD, t(":Guernica a :Painting")) + CHECK);
		assertEquals(Set.of(), h.rows(INCONSISTENT), predicate);
		assertTrue(h.ask("ASK { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent sh:MinCountConstraintComponent } }"), predicate);
	}

	/** A form written in one world is part of the union of the two: Lois has the form and Leonardo, Jimmy has Boltraffio, and they disagree both ways. */
	@Test
	void f7_aFormWrittenInOneWorldIsValidInTheUnion() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :believes :LoisView") + t(":Jimmy :believes :JimmyView") + world(":LoisView", SINGLE_AUTHOR, LEONARDO) + world(":JimmyView", BOLTRAFFIO) + CHECK);
		assertEquals(Set.of("LoisView disagreesWith JimmyView", "JimmyView disagreesWith LoisView"), qualifications(h, NO_LABELS));
	}

	/** The forms in the default graph are valid for the reality, like the shapes file, when the data have dec: triples. */
	@Test
	void f8_aFormInTheDefaultGraphIsValidForTheReality() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + SINGLE_AUTHOR + TWO_AUTHORS_IN_ONE_WORLD + CHECK);
		assertTrue(h.askRoot(REALITY_INCONSISTENT));
		Harness one = Harness.fresh(Profile.IO).load(GOV + SINGLE_AUTHOR + LEONARDO + CHECK);
		assertFalse(one.askRoot(REALITY_INCONSISTENT));
	}

	/** And it is the same without dec:-triples in the data? No: with none, dec is not asked and the reality is not qualified. */
	@Test
	void f8_withoutDecTriplesNothingIsQualified() {
		Harness h = Harness.fresh(Profile.IO).load(SINGLE_AUTHOR + TWO_AUTHORS_IN_ONE_WORLD);
		assertFalse(h.askRoot(REALITY_INCONSISTENT));
	}
}
