/*
 * SPDX-License-Identifier: MIT
 * ShaclFollowsPermeationTest.java - the forms of SHACL are triples like the others and follow the permeation (C1-C3, F6-F8).
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.CHECK;
import static org.w3id.conjectures.batteria.Diagnoses.qualifications;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * A painting has one author: the shape {@code SINGLE_AUTHOR}, violated by a painting with two (Picasso and Dali for Guernica). Where the shape is written
 * decides where it holds: in a world, for that world; in the default graph or in the shapes file, for the reality and for the worlds that receive it; in a
 * shared world, for every world that receives the shared ones, doxastic worlds included. Plain tests through SPARQL, with the OWL profile.
 */
class ShaclFollowsPermeationTest {
	private static final Map<String, String> NO_LABELS = Map.of();
	private static final String SINGLE_AUTHOR = ":PaintingShape a sh:NodeShape ; sh:targetClass :Painting ; sh:property [ sh:path :author ; sh:maxCount 1 ] .\n";
	private static final String AT_LEAST_ONE_AUTHOR = ":PaintingShape a sh:NodeShape ; sh:targetClass :Painting ; sh:property [ sh:path :author ; sh:minCount 1 ] .\n";
	private static final String SHAPES_FILE = "@prefix : <urn:example:> .\n@prefix sh: <http://www.w3.org/ns/shacl#> .\n" + SINGLE_AUTHOR;
	private static final String GUERNICA = t(":Guernica a :Painting");
	private static final String TWO_AUTHORS = GUERNICA + t(":Guernica :author :Picasso") + t(":Guernica :author :Dali");
	private static final String INCONSISTENT = "SELECT ?w WHERE { ?w a dec:inconsistentWorld }";
	private static final String RESULTS_OF = "SELECT (REPLACE(STR(?c), \"^.*#\", \"\") AS ?component) ?w WHERE { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent ?c ; dec:validatedWorld ?w "
		+ "FILTER (!STRSTARTS(STR(?c), STR(dec:))) } }";

	private static Harness load(String data) {
		return Harness.fresh(Profile.IO).load(data);
	}

	// ---- C1: where the shape is written decides where it holds

	/** A shape written in a world holds for that world: the world that has it is inconsistent when asked, another with the same data is not. */
	@Test
	void c1_aShapeInAWorldHoldsForThatWorld() {
		Harness h = load(GOV + CHECK + t(":Lois :believes :LoisView") + t(":Perry :believes :PerryView") + world(":LoisView", SINGLE_AUTHOR, TWO_AUTHORS) + world(":PerryView", TWO_AUTHORS));
		assertEquals(Set.of("?w=urn:example:LoisView"), h.rows(INCONSISTENT));
		assertEquals(Set.of(), qualifications(h, NO_LABELS).stream().filter(row -> row.contains("delusional") || row.contains("disagrees")).collect(java.util.stream.Collectors.toSet()),
			"inconsistent by itself, in disagreement with no one");
	}

	/** A shape written in a shared world holds for every world that receives the shared ones, the doxastic worlds too. */
	@Test
	void c1_aShapeInASharedWorldHoldsForTheDoxasticWorlds() {
		Harness h = load(GOV + CHECK + t(":rules a dec:sharedWorld") + world(":rules", SINGLE_AUTHOR) + t(":Lois :believes :LoisView") + t(":Perry :believes :PerryView")
			+ t(":Clark :believes :ClarkView") + world(":LoisView", TWO_AUTHORS) + world(":PerryView", TWO_AUTHORS) + world(":ClarkView", GUERNICA + t(":Guernica :author :Picasso")));
		assertEquals(Set.of("?w=urn:example:LoisView", "?w=urn:example:PerryView"), h.rows(INCONSISTENT));
	}

	/** The shapes file holds for the reality: a doxastic world that gives Guernica a second author is delusional, and it is not inconsistent: the shape is not its own (F8). */
	@Test
	void c1_theShapesFileHoldsForTheReality() {
		Harness h = HarnessFactories.withShapes(Profile.IO, SHAPES_FILE).load(GOV + CHECK + GUERNICA + t(":Guernica :author :Picasso") + t(":Lois :believes :LoisView") + world(":LoisView", t(":Guernica :author :Dali")));
		assertEquals(Set.of("LoisView disagreesWith reality", "LoisView type delusionalWorld"), qualifications(h, NO_LABELS));
		assertEquals(Set.of(), h.rows(INCONSISTENT));
	}

	/**
	 * The same shape written in the default graph holds for the reality as the file does (F8), and for a conjecture, which receives the reality. Rule of 15/12/2026: a conjectural world is judged
	 * on what it says by itself, without what it receives from the context; the conflict with the shape comes from the reality that it receives, so PerryGuess is delusional and disagrees
	 * with the reality (as LoisView does), not inconsistent: dec:inconsistentWorld stays for who contradicts itself.
	 */
	@Test
	void c1_aShapeInTheDefaultGraphHoldsForTheRealityAndForTheWorldsThatReceiveIt() {
		String data = GOV + CHECK + SINGLE_AUTHOR + GUERNICA + t(":Guernica :author :Picasso") + t(":Lois :believes :LoisView") + world(":LoisView", t(":Guernica :author :Dali"))
			+ t(":Perry :supposes :PerryGuess") + world(":PerryGuess", t(":Guernica :author :Dali"));
		Harness h = load(data);
		assertEquals(Set.of("LoisView disagreesWith reality", "LoisView type delusionalWorld", "PerryGuess disagreesWith reality", "PerryGuess type delusionalWorld"), qualifications(h, NO_LABELS).stream()
			.filter(row -> !row.matches("^[0-9a-f]{16} .*")).collect(java.util.stream.Collectors.toSet()),
			"the doxastic world disagrees with the reality that has the shape; the conjecture receives the shape and the reality, and by itself it only conflicts with them: delusional, not inconsistent (its own counterparts left out)");
	}

	// ---- C2: a violated shape makes the world inconsistent, and the dataset if the world is epistemic

	/** An epistemic world that violates its own shape is inconsistent and so is the dataset; with no control asked for, neither is. */
	@Test
	void c2_aViolatedShapeInAnEpistemicWorldMakesTheRealityInconsistent() {
		String data = GOV + t(":Alice :knows :archive") + world(":archive", SINGLE_AUTHOR, TWO_AUTHORS);
		Harness h = load(data + CHECK);
		assertEquals(Set.of("?w=urn:example:archive", "?w=http://w3id.org/conjectures/reality"), h.rows(INCONSISTENT));
		assertEquals(Set.of(), load(data).rows(INCONSISTENT));
		assertEquals(Set.of("?w=urn:example:archive", "?w=http://w3id.org/conjectures/reality"), load(data + t(":archive dec:checkInconsistencies true")).rows(INCONSISTENT));
	}

	/** An epistemic world is never delusional for a shape, since what it holds is in the reality: the reality is the one that violates it, and it is inconsistent (C2). */
	@Test
	void c3_noEpistemicWorldIsDelusionalForShacl() {
		Harness h = load(GOV + CHECK + SINGLE_AUTHOR + t(":Alice :knows :archive") + world(":archive", TWO_AUTHORS));
		assertEquals(Set.of(), h.rows("SELECT ?w WHERE { ?w a dec:delusionalWorld }"));
		assertEquals(Set.of("?w=http://w3id.org/conjectures/reality"), h.rows(INCONSISTENT));
		assertTrue(h.ask("ASK { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent sh:MaxCountConstraintComponent ; dec:validatedWorld dec:reality } }"), "it is in the report, about the reality");
	}

	/**
	 * The reality that violates by itself a form that is valid for it (the shapes file, or a form written in the default graph) is inconsistent when its control
	 * is asked for, as any world is (C2, F6, F8): a true violation does, a missing value does not, and without the control nothing is qualified.
	 */
	@Test
	void c2_aTrueViolationByTheRealityAloneMakesItInconsistent() {
		String twoAuthors = GOV + GUERNICA + t(":Guernica :author :Picasso") + t(":Guernica :author :Dali");
		Set<String> reality = Set.of("?w=http://w3id.org/conjectures/reality");
		assertEquals(reality, load(twoAuthors + SINGLE_AUTHOR + CHECK).rows(INCONSISTENT), "a form in the default graph");
		assertEquals(reality, HarnessFactories.withShapes(Profile.IO, SHAPES_FILE).load(twoAuthors + CHECK).rows(INCONSISTENT), "a form of the shapes file");
		assertEquals(Set.of(), load(twoAuthors + SINGLE_AUTHOR).rows(INCONSISTENT), "no control asked for");
		assertEquals(Set.of(), load(GOV + GUERNICA + t(":Guernica :author :Picasso") + SINGLE_AUTHOR + CHECK).rows(INCONSISTENT), "one author is what the form says");
		assertEquals(Set.of(), load(GOV + GUERNICA + AT_LEAST_ONE_AUTHOR + CHECK).rows(INCONSISTENT), "a missing value is incompleteness, in the report only");
		assertTrue(load(GOV + GUERNICA + AT_LEAST_ONE_AUTHOR + CHECK).ask("ASK { GRAPH dec:validationReport { ?r dec:validatedWorld dec:reality } }"));
	}

	/** Two epistemic worlds that violate a shape together are not in disagreement: the reality is inconsistent (B3). */
	@Test
	void c3_twoEpistemicWorldsThatViolateAShapeTogetherMakeTheRealityInconsistent() {
		Harness h = load(GOV + CHECK + t(":Alice :knows :first") + t(":Bruno :knows :second") + world(":first", SINGLE_AUTHOR, GUERNICA, t(":Guernica :author :Picasso"))
			+ world(":second", t(":Guernica :author :Dali")));
		assertEquals(Set.of("?w=http://w3id.org/conjectures/reality"), h.rows(INCONSISTENT));
		assertEquals(Set.of("reality type inconsistentWorld"), qualifications(h, NO_LABELS));
	}

	/** A world inside another one is validated: it disagrees with its container when it violates a shape that the container has, and is delusional in the graph of its container. */
	@Test
	void c3_theWorldsInsideOthersAreValidated() {
		Harness h = load(GOV + CHECK + t(":Lois :believes :Outer") + world(":Outer", SINGLE_AUTHOR, t(":Clark :believes :Inner")) + world(":Inner", TWO_AUTHORS));
		// the occurrence of Inner in Outer holds what the graph holds: it has the name of the graph, and the qualification is in the graph of Outer
		assertEquals("urn:example:Inner", h.expectNotCounterpart(h.citedIn(":Outer", ":Clark :believes")));
		assertEquals(Set.of("Inner disagreesWith Outer", "Inner type delusionalWorld"), Diagnoses.qualificationsIn(h, Map.of(), ":Outer"));
		assertEquals(Set.of(), h.rows(INCONSISTENT), "neither is inconsistent by itself");
	}

	// ---- F6: incompleteness is not inconsistency

	/** A missing value, which the open world may supply, is a result of the report and does not make the world inconsistent. */
	@Test
	void f6_aMissingValueIsIncompletenessNotInconsistency() {
		Harness h = load(GOV + CHECK + t(":Lois :believes :LoisView") + world(":LoisView", AT_LEAST_ONE_AUTHOR, GUERNICA));
		assertEquals(Set.of(), h.rows(INCONSISTENT));
		assertEquals(Set.of("?w=urn:example:LoisView ?component=MinCountConstraintComponent"), h.rows(RESULTS_OF));
	}

	// ---- F7: a shape holds in the union of the worlds that have it

	/** A shape written in one world holds in the union of two: the one that has it and the one that does not disagree, each by itself consistent. */
	@Test
	void f7_aShapeInOneWorldHoldsInTheUnion() {
		Harness h = load(GOV + CHECK + t(":Lois :believes :LoisView") + t(":Clark :believes :ClarkView") + world(":LoisView", SINGLE_AUTHOR, GUERNICA, t(":Guernica :author :Picasso"))
			+ world(":ClarkView", t(":Guernica :author :Dali")));
		assertEquals(Set.of("LoisView disagreesWith ClarkView", "ClarkView disagreesWith LoisView"), qualifications(h, NO_LABELS));
		assertEquals(Set.of(), h.rows(INCONSISTENT));
		assertFalse(h.askRoot("?w dec:disagreesWith dec:reality"));
	}
}
