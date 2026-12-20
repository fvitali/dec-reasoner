/*
 * SPDX-License-Identifier: MIT
 * ShapesInCitedWorldsTest.java - the forms written in the data apply only in the worlds that some statement cites.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.withoutCopiesOf;
import static org.w3id.conjectures.batteria.Harness.worldRows;
import static org.w3id.conjectures.batteria.WorldFragmentsTest.CHRONOLOGY_SHAPE;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Decision of the user of 2026-11-27 (point B, realised in E03-T015b): the SHACL shapes and the OWL fragments written in
 * the data are fragments of worlds, so they apply only in the worlds that a statement cites (with a cognitive predicate or
 * a direct type), and also when the data contain dec: statements. A named graph that nobody cites is plain data: it is
 * neither a source of shapes nor a reason for a report, and what it holds does not touch the default graph. The same data
 * with the graph cited behave as the shape says. Plain tests through SPARQL, with the OWL profile unless said.
 */
class ShapesInCitedWorldsTest {
	private static final String DELUSIONAL = "SELECT ?w WHERE { ?w a dec:delusionalWorld }";
	private static final String REPORT = "SELECT ?g WHERE { GRAPH ?g { ?s ?p ?o } FILTER (?g = dec:validationReport) }";
	private static final String CITE = t(":Curator :knows :chronologyRules");
	private static final String SHAPE_WORLD = world(":chronologyRules", CHRONOLOGY_SHAPE);

	/** The Guernica data, with dec: statements, and the shape in a named graph, cited or not. */
	private static String guernica(boolean cited) {
		return Fixtures.readFixture("guernica.trig") + SHAPE_WORLD + (cited ? CITE : "");
	}

	/** A shape in a graph that nobody cites does nothing, although the data call dec: and although the world that would violate it is there. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void aShapeInAGraphThatNobodyCitesDoesNothing(Profile profile) {
		Harness h = Harness.fresh(profile).load(guernica(false));
		assertEquals(Set.of(), h.rows(DELUSIONAL), "no world is delusional");
		assertEquals(Set.of(), h.rows(REPORT), "no report graph");
		assertEquals(Set.of(), h.validationReport());
		assertFalse(h.askRoot("?w dec:disagreesWith ?x"));
		// the same shape, cited: the belief of Bruno is delusional and reported
		Harness cited = Harness.fresh(profile).load(guernica(true));
		assertEquals(worldRows("w", "brunoView"), cited.rows(DELUSIONAL));
		assertEquals(1, cited.validationReport().size());
	}

	/** The shape follows the citation: written after, or deleted, it applies or stops applying, as in a dataset loaded in that state. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void theShapeAppliesWhenTheGraphIsCitedAndStopsWhenTheCitationGoes(Profile profile) {
		Harness h = Harness.fresh(profile).load(guernica(false));
		assertEquals(Set.of(), h.rows(DELUSIONAL));
		h.load(CITE);
		assertEquals(worldRows("w", "brunoView"), h.rows(DELUSIONAL), "cited, the shape applies");
		assertEquals(Harness.fresh(profile).load(guernica(true)).snapshot(), h.snapshot());
		h.remove(CITE);
		assertEquals(Set.of(), h.rows(DELUSIONAL), "the citation deleted, the shape does not apply");
		assertEquals(Set.of(), h.rows(REPORT));
		assertEquals(Harness.fresh(profile).load(guernica(false)).snapshot(), h.snapshot(), "as if the citation had never been loaded");
	}

	/** A graph with a type written by the data cites too: a direct type is a citation, so the shape in it applies. */
	@Test
	void aDirectTypeIsACitationToo() {
		Harness h = Harness.fresh(Profile.IO).load(Fixtures.readFixture("guernica.trig") + SHAPE_WORLD + t(":chronologyRules a dec:epistemicWorld"));
		assertEquals(worldRows("w", "brunoView"), h.rows(DELUSIONAL));
	}

	/** What an uncited graph holds is plain data: the default graph answers as if the graph were not there, apart from the graph itself. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void anUncitedGraphDoesNotTouchTheDefaultGraph(Profile profile) {
		String withoutIt = Fixtures.readFixture("guernica.trig") + t(":x a :C") + t(":C rdfs:subClassOf :D");
		Harness with = Harness.fresh(profile).load(withoutIt + SHAPE_WORLD);
		Harness without = Harness.fresh(profile).load(withoutIt);
		assertEquals(without.snapshot().get("R"), with.snapshot().get("R"), "the default graph is the same with and without the uncited graph");
		with.expectRoot(":x a :D", true);
		assertEquals(Set.of(), with.rows(REPORT), "and no report");
	}

	/** In the data without a single dec: statement the same holds: no report, nothing qualified. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void withoutDecStatementsAnUncitedShapeDoesNothingToo(Profile profile) {
		Harness h = Harness.fresh(profile).load(SHAPE_WORLD + t(":Vasari :wrote :p") + t(":Vasari :diedIn 1574") + t(":Picasso :painted :Guernica")
			+ t(":Guernica :createdIn 1937"));
		assertEquals(Set.of(), h.rows(REPORT));
		assertEquals(Set.of(), h.rows(DELUSIONAL));
	}

	/** A shape in a world that a conjecture cites applies in that conjecture only; another uncited graph with a shape does not. */
	@Test
	void onlyTheCitedOfTwoShapesApplies() {
		String data = GOV + t(":Picasso :painted :Guernica") + t(":Guernica :createdIn 1937") + t("[] dec:checkInconsistencies true") + t(":Bruno :supposes :cj")
			+ world(":cj", CHRONOLOGY_SHAPE, t(":Vasari :wrote :treatise"), t(":Vasari :diedIn 1574"))
			+ world(":nobodyCites", CHRONOLOGY_SHAPE.replace(":ChronologyShape", ":OtherShape").replace(":ChronologyConstraint", ":OtherConstraint"),
				t(":Vasari :wrote :treatise"), t(":Vasari :diedIn 1574"));
		Harness h = Harness.fresh(Profile.IO).load(data);
		// Rule of the user of 2026-12-15: the violation arises from what cj
		// receives from the reality, so cj does not contradict itself: it is not inconsistent but delusional and in disagreement with the reality.
		assertEquals(Set.of(), h.rows("SELECT ?w WHERE { ?w a dec:inconsistentWorld }"), "nothing is inconsistent: the violation comes from what cj receives from the reality");
		assertEquals(worldRows("w", "cj"), withoutCopiesOf(h, h.rows(DELUSIONAL), ":cj"), "only the cited world is delusional (and its copies); the graph that nobody cites is not");
		h.expectRoot(":cj dec:disagreesWith dec:reality", true);
		h.expectRoot(":cj a dec:delusionalWorld", true);
		assertTrue(h.validationReport().stream().allMatch(row -> row.contains("urn:example:cj") || row.contains(Harness.COUNTERPART_NAMESPACE)), "the report speaks only of the cited world: " + h.validationReport());
	}
}
