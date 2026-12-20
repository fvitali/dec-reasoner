/*
 * SPDX-License-Identifier: MIT
 * ValidationReportTest.java - dec:validationReport as the one diagnostic graph, for SHACL, OWL and closedFor.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.CHECK;
import static org.w3id.conjectures.batteria.Diagnoses.answers;
import static org.w3id.conjectures.batteria.Diagnoses.CLOSED_WINGS;
import static org.w3id.conjectures.batteria.Diagnoses.DISJOINT;
import static org.w3id.conjectures.batteria.Diagnoses.diagnoses;
import static org.w3id.conjectures.batteria.Diagnoses.qualifications;
import static org.w3id.conjectures.batteria.Diagnoses.view;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * The report {@code GRAPH dec:validationReport} is the diagnostic graph of an evaluation: the SHACL results as before, and a
 * {@code sh:ValidationResult} for each diagnosis of the controls {@code dec:checkInconsistencies} and {@code dec:closedFor}.
 * It exists when SHACL has shapes to apply or when a control {@code dec:checkInconsistencies} is asked for, and the
 * qualifications in the default graph stay what they were. Plain tests through SPARQL on the public interface.
 */
class ValidationReportTest {
	private static final Map<String, String> NO_LABELS = Map.of();
	private static final String REPORT_EXISTS = "ASK { GRAPH dec:validationReport { ?s ?p ?o } }";
	private static final String RESULTS = "SELECT ?r WHERE { GRAPH dec:validationReport { ?r a sh:ValidationResult } }";
	/** Lois and Clark disagree about the flipper (a bird or a fish) and about how many wings Superman has. */
	private static final String LOIS_AND_CLARK = GOV + t(":Lois :believes :LoisView") + t(":Clark :believes :ClarkView")
		+ world(":LoisView", DISJOINT, t(":flipper a :Bird"), t(":Superman :wings 2"))
		+ world(":ClarkView", DISJOINT, t(":flipper a :Fish"), t(":Superman :wings 0"));
	private static final String SHAPE = """
		:PaintingShape a sh:NodeShape ; sh:targetClass :Painting ; sh:property [ sh:path :author ; sh:minCount 1 ] .
		""";
	/** The same shape as a shapes file, which needs its prefixes. */
	private static final String SHAPES_FILE = "@prefix : <urn:example:> .\n@prefix sh: <http://www.w3.org/ns/shacl#> .\n" + SHAPE;

	/** Without a control that asks for it and without shapes there is no report, while the qualifications are there as ever. */
	@Test
	void noControlAsked_noShapes_noReport() {
		Harness h = Harness.fresh(Profile.IO).load(LOIS_AND_CLARK);
		assertFalse(h.ask(REPORT_EXISTS), "no shapes and no control: no report");
		Harness closed = Harness.fresh(Profile.IO).load(LOIS_AND_CLARK + CLOSED_WINGS);
		assertEquals(Set.of("ClarkView disagreesWith LoisView", "LoisView disagreesWith ClarkView"), qualifications(closed, NO_LABELS));
	}

	/** A closedFor declaration is a control of its own kind, global (D1, E06-T007a; corrected by the user on 2026-12-11): the report has its violations, not those of OWL, which dec:checkInconsistencies adds. */
	@Test
	void closedFor_isAControl_theReportHasItsViolations() {
		Harness h = Harness.fresh(Profile.IO).load(LOIS_AND_CLARK + CLOSED_WINGS);
		assertEquals(Set.of("LoisView -> ClarkView @ Superman on wings (ClosedForViolation)", "ClarkView -> LoisView @ Superman on wings (ClosedForViolation)"), diagnoses(h, NO_LABELS));
		Harness both = Harness.fresh(Profile.IO).load(LOIS_AND_CLARK + CLOSED_WINGS + CHECK);
		assertTrue(diagnoses(both, NO_LABELS).containsAll(diagnoses(h, NO_LABELS)));
		assertEquals(4, diagnoses(both, NO_LABELS).size(), "with the global control the OWL clash is in the report as well");
	}

	/** Every diagnosis of the global control enters the report with its world, the world it was compared with, the component, the focus node and the path. */
	@Test
	void globalCheck_everyDiagnosisIsAResultOfTheReport() {
		Harness h = Harness.fresh(Profile.IO).load(LOIS_AND_CLARK + CLOSED_WINGS + CHECK);
		assertEquals(Set.of(
			"LoisView -> ClarkView @ flipper on - (OwlInconsistency)", "ClarkView -> LoisView @ flipper on - (OwlInconsistency)",
			"LoisView -> ClarkView @ Superman on wings (ClosedForViolation)", "ClarkView -> LoisView @ Superman on wings (ClosedForViolation)"), diagnoses(h, NO_LABELS));
		assertEquals(Set.of("ClarkView disagreesWith LoisView", "LoisView disagreesWith ClarkView"), qualifications(h, NO_LABELS), "the qualifications are as they were");
		assertTrue(h.ask("ASK { GRAPH dec:validationReport { ?r sh:resultMessage ?m FILTER (STRSTARTS(?m, \"The \")) } }"), "the messages are in English");
		assertFalse(h.ask("ASK { GRAPH dec:validationReport { ?r sh:resultSeverity ?s FILTER (?s != sh:Violation) } }"), "all of them are violations");
		assertEquals(Set.of("?conforms=false"), h.rows("SELECT (STR(?c) AS ?conforms) WHERE { GRAPH dec:validationReport { ?report a sh:ValidationReport ; sh:conforms ?c } }"));
	}

	/** For a predicate closed on its objects the focus node is the object, and the path is the inverse path of the predicate. */
	@Test
	void closedForOnObjects_theFocusIsTheObjectAndThePathIsInverse() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t("rdf:object dec:closedFor :wore") + CHECK + t(":Lois :believes :LoisView") + t(":Clark :believes :ClarkView")
			+ world(":LoisView", t(":Superman :wore :Cape")) + world(":ClarkView", t(":Jimmy :wore :Cape")));
		assertEquals(Set.of("LoisView -> ClarkView @ Cape on ^wore (ClosedForViolation)", "ClarkView -> LoisView @ Cape on ^wore (ClosedForViolation)"), diagnoses(h, NO_LABELS));
		assertTrue(h.ask("ASK { GRAPH dec:validationReport { ?r sh:resultPath [ sh:inversePath :wore ] } }"));
	}

	/** A dataset that asks for the control and has nothing to report has a report that conforms. */
	@Test
	void globalCheck_whenTheWorldsAgree_theReportConforms() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + CHECK + t(":Lois :believes :LoisView") + t(":Clark :believes :ClarkView")
			+ view(":LoisView", "Bird") + view(":ClarkView", "Bird"));
		assertEquals(Set.of("?conforms=true"), h.rows("SELECT (STR(?c) AS ?conforms) WHERE { GRAPH dec:validationReport { ?report a sh:ValidationReport ; sh:conforms ?c } }"));
		assertEquals(Set.of(), h.rows(RESULTS));
	}

	/** A world that is incoherent by itself is a result about that world alone, and not about it and the reality: it is not in disagreement with anyone for that (B1). */
	@Test
	void aWorldInconsistentByItself_isAResultWithNoComparedWorld() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + CHECK + t(":Lois :believes :LoisView")
			+ world(":LoisView", DISJOINT, t(":flipper a :Bird"), t(":flipper a :Fish")));
		assertEquals(Set.of("LoisView -> - @ flipper on - (OwlInconsistency)"), diagnoses(h, NO_LABELS));
		assertEquals(Set.of("LoisView type inconsistentWorld"), qualifications(h, NO_LABELS));
	}

	/** A world is delusional about the reality: the result is about the world, compared with dec:reality, in one direction only. */
	@Test
	void aWorldAgainstTheReality_isOneResultAboutTheWorld() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + CHECK + DISJOINT + t(":flipper a :Bird") + t(":Lois :believes :LoisView")
			+ world(":LoisView", DISJOINT, t(":flipper a :Fish")));
		assertEquals(Set.of("LoisView -> reality @ flipper on - (OwlInconsistency)"), diagnoses(h, NO_LABELS));
		assertTrue(h.askRoot(":LoisView a dec:delusionalWorld"));
	}

	/** SHACL results and the diagnoses of the controls are in one report, with a single sh:ValidationReport and sh:conforms false. */
	@Test
	void shaclAndTheControls_shareOneReport() {
		Harness h = HarnessFactories.withShapes(Profile.IO, SHAPES_FILE).load(LOIS_AND_CLARK + CHECK + t(":Guernica a :Painting"));
		assertEquals(Set.of("?n=\"1\"^^xsd:integer"), h.rows("SELECT (COUNT(?report) AS ?n) WHERE { GRAPH dec:validationReport { ?report a sh:ValidationReport } }"));
		assertEquals(Set.of("?c=http://www.w3.org/ns/shacl#MinCountConstraintComponent"), h.rows("SELECT ?c WHERE { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent ?c "
			+ "FILTER (!STRSTARTS(STR(?c), STR(dec:))) } }"), "the SHACL result is there, as it was");
		assertEquals(Set.of("LoisView -> ClarkView @ flipper on - (OwlInconsistency)", "ClarkView -> LoisView @ flipper on - (OwlInconsistency)"), diagnoses(h, NO_LABELS)
			.stream().filter(row -> row.contains("Owl")).collect(java.util.stream.Collectors.toSet()));
		assertEquals(Set.of("?conforms=false"), h.rows("SELECT (STR(?c) AS ?conforms) WHERE { GRAPH dec:validationReport { ?report a sh:ValidationReport ; sh:conforms ?c } }"));
		assertEquals(Set.of("?focus=urn:example:Guernica"), h.rows("SELECT ?focus WHERE { GRAPH dec:validationReport { ?r sh:focusNode ?focus ; dec:validatedWorld dec:reality } }"));
	}

	/** With shapes and a closedFor declaration and no dec:checkInconsistencies the report has the SHACL results and the closedFor ones, not the OWL ones. */
	@Test
	void shapesWithoutAControl_theReportHasOnlyTheShaclResults() {
		Harness h = HarnessFactories.withShapes(Profile.IO, SHAPES_FILE).load(LOIS_AND_CLARK + CLOSED_WINGS + t(":Guernica a :Painting"));
		assertEquals(Set.of("LoisView -> ClarkView @ Superman on wings (ClosedForViolation)", "ClarkView -> LoisView @ Superman on wings (ClosedForViolation)"), diagnoses(h, NO_LABELS));
		assertEquals(Set.of("?n=\"3\"^^xsd:integer"), h.rows("SELECT (COUNT(?r) AS ?n) WHERE { GRAPH dec:validationReport { ?r a sh:ValidationResult } }"));
	}

	/** dec:validate false turns off SHACL only: the diagnoses of the controls are the same as with SHACL on, and the report has no SHACL result. */
	@Test
	void validateFalse_keepsTheDiagnosesOfTheControls() {
		String shapes = world(":ArtShapes", SHAPE) + t(":Carl :knows :ArtShapes");
		String data = LOIS_AND_CLARK + CLOSED_WINGS + CHECK + t(":Guernica a :Painting") + shapes;
		Harness on = Harness.fresh(Profile.IO).load(data);
		Harness off = Harness.fresh(Profile.IO).load(data + t("[] dec:validate false"));
		assertFalse(diagnoses(on, NO_LABELS).isEmpty());
		assertEquals(diagnoses(on, NO_LABELS), diagnoses(off, NO_LABELS), "the diagnoses of the controls do not depend on SHACL");
		assertTrue(on.ask("ASK { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent sh:MinCountConstraintComponent } }"), "with SHACL on the shape in the world applies");
		assertFalse(off.ask("ASK { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent ?c FILTER (!STRSTARTS(STR(?c), STR(dec:))) } }"), "with SHACL off it does not");
		Harness plain = Harness.fresh(Profile.IO).load(LOIS_AND_CLARK + CLOSED_WINGS + CHECK + t(":Guernica a :Painting"));
		assertEquals(plain.construct("CONSTRUCT { ?s ?p ?o } WHERE { GRAPH dec:validationReport { ?s ?p ?o } }"),
			off.construct("CONSTRUCT { ?s ?p ?o } WHERE { GRAPH dec:validationReport { ?s ?p ?o } }"), "the report is the one of a dataset without shapes");
	}

	/** Deleting equals never having loaded, also for the report: the world that is deleted leaves no result behind. */
	@Test
	void deleting_equalsNotHavingLoaded() {
		String rest = GOV + CHECK + CLOSED_WINGS + t(":Lois :believes :LoisView") + view(":LoisView", "Bird");
		String extra = t(":Clark :believes :ClarkView") + world(":ClarkView", DISJOINT, t(":flipper a :Fish"), t(":Superman :wings 0"));
		Harness deleted = Harness.fresh(Profile.IO).load(rest).load(extra);
		assertFalse(diagnoses(deleted, NO_LABELS).isEmpty(), "with the extra world there are diagnoses");
		deleted.remove(extra);
		Harness fresh = Harness.fresh(Profile.IO).load(rest);
		assertEquals(answers(fresh), answers(deleted));
		assertEquals(Set.of(), diagnoses(deleted, NO_LABELS));
	}

	/** An incremental sequence of updates gives the answer of a dataset loaded in one go, report included. */
	@Test
	void incremental_equalsLoadedAtOnce() {
		Harness steps = Harness.fresh(Profile.IO).load(GOV + CHECK + CLOSED_WINGS);
		steps.load(t(":Lois :believes :LoisView")).load(world(":LoisView", DISJOINT, t(":flipper a :Bird"), t(":Superman :wings 2")));
		steps.load(t(":Clark :believes :ClarkView")).load(world(":ClarkView", DISJOINT, t(":flipper a :Fish")));
		steps.load(world(":ClarkView", t(":Superman :wings 0")));
		Harness once = Harness.fresh(Profile.IO).load(LOIS_AND_CLARK + CLOSED_WINGS + CHECK);
		assertEquals(answers(once), answers(steps));
	}
}
