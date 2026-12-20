/*
 * SPDX-License-Identifier: MIT
 * DiagnosisReportAcceptanceTest.java - acceptance of the single diagnosis graph dec:validationReport: SHACL, OWL and closedFor in one report (part 1).
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.DiagnosisSupport.CHECK;
import static org.w3id.conjectures.batteria.DiagnosisSupport.CLOSED_FOR;
import static org.w3id.conjectures.batteria.DiagnosisSupport.EXCLUSION;
import static org.w3id.conjectures.batteria.DiagnosisSupport.OWL;
import static org.w3id.conjectures.batteria.DiagnosisSupport.alone;
import static org.w3id.conjectures.batteria.DiagnosisSupport.assertCoherentReport;
import static org.w3id.conjectures.batteria.DiagnosisSupport.assertViolationsWithEnglishMessages;
import static org.w3id.conjectures.batteria.DiagnosisSupport.diagnoses;
import static org.w3id.conjectures.batteria.DiagnosisSupport.ex;
import static org.w3id.conjectures.batteria.DiagnosisSupport.hasReport;
import static org.w3id.conjectures.batteria.DiagnosisSupport.listsReport;
import static org.w3id.conjectures.batteria.DiagnosisSupport.named;
import static org.w3id.conjectures.batteria.DiagnosisSupport.pair;
import static org.w3id.conjectures.batteria.DiagnosisSupport.pairs;
import static org.w3id.conjectures.batteria.DiagnosisSupport.qualifications;
import static org.w3id.conjectures.batteria.DiagnosisSupport.reports;
import static org.w3id.conjectures.batteria.DiagnosisSupport.shaclResults;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.w3id.conjectures.DecDataset;

/**
 * Part 1 of the task: every diagnosis of {@code dec:checkInconsistencies} (OWL inconsistency of a world, {@code dec:closedFor}
 * violation, disagreement between two worlds) goes into the same report as the SHACL results, as a {@code sh:ValidationResult};
 * the report exists when SHACL is on with shapes or a check was asked; {@code dec:validate false} switches SHACL off only; the
 * qualifications of the default graph do not change; the report is never stored.
 */
class DiagnosisReportAcceptanceTest {
	/** The Vasari case of the battery: a shape that Bruno's belief violates. */
	private static final String CHRONOLOGY = Fixtures.readFixture("F5-union.ttl");
	/** A shape that nothing in the examples can violate. */
	private static final String HARMLESS_SHAPE = "@prefix : <urn:example:> . @prefix sh: <http://www.w3.org/ns/shacl#> . "
		+ ":PaintingNeedsNoTitle a sh:NodeShape ; sh:targetNode :NoSuchPainting ; sh:property [ sh:path :title ; sh:minCount 0 ] .";
	/** Lois and Jimmy suppose incompatible things about Clark Kent, each consistent with the schema of the reality: a disagreement found by OWL. */
	private static final String CLARK_CLASH = GOV + EXCLUSION
		+ t(":Lois :supposes :loisNote") + world(":loisNote", t(":ClarkKent a :Reporter"))
		+ t(":Jimmy :supposes :jimmyNote") + world(":jimmyNote", t(":ClarkKent a :Superhero"));
	/** Two curators believe the Salvator Mundi to be by two painters, and the attribution is closed for the painter. */
	private static final String CONTESTED_ATTRIBUTION = GOV + t("rdf:subject dec:closedFor :attributedTo")
		+ t(":Kemp :believes :kempView") + world(":kempView", t(":SalvatorMundi :attributedTo :Leonardo"))
		+ t(":Berger :believes :bergerView") + world(":bergerView", t(":SalvatorMundi :attributedTo :Boltraffio"));
	/** The same disagreement of Lois and Jimmy as a verbatim world: a graph that nobody cites receives nothing and says Clark is a superhero. */
	private static final String RUMOUR_AGAINST_LOIS = GOV + EXCLUSION + t(":Lois :supposes :loisNote") + world(":loisNote", t(":ClarkKent a :Reporter"))
		+ world(":rumour", t(":ClarkKent a :Superhero"));
	/** A graph that nobody cites contests the attribution that a believed world makes. */
	private static final String VERBATIM_CONTESTS_ATTRIBUTION = GOV + t("rdf:subject dec:closedFor :attributedTo")
		+ t(":Kemp :believes :kempView") + world(":kempView", t(":SalvatorMundi :attributedTo :Leonardo"))
		+ world(":archiveCopy", t(":SalvatorMundi :attributedTo :Boltraffio"));
	/** A world that holds its own schema and contradicts it: inconsistent by itself. */
	private static final String CLARK_AGAINST_HIMSELF = GOV + t(":Perry :believes :perryBelief")
		+ world(":perryBelief", EXCLUSION, t(":ClarkKent a :Reporter"), t(":ClarkKent a :Superhero"));
	/** A world that says what the reality, which holds the schema and a fact, does not allow: delusional, in disagreement with the reality. */
	private static final String TABLOID_AGAINST_REALITY = GOV + EXCLUSION + t(":ClarkKent a :Reporter")
		+ t(":Perry :supposes :tabloid") + world(":tabloid", t(":ClarkKent a :Superhero"));

	private static Harness owl(String data) {
		return Harness.fresh(Profile.IO).load(data);
	}

	// ---- the SHACL results do not change

	/** The results of SHACL are as before: world, focus node, severity, message and shape; the reality for what it lacks by itself. */
	@Test
	void shaclResultsAreAsToday() {
		Harness h = HarnessFactories.withShapes(Profile.SR, CHRONOLOGY).load(Fixtures.readFixture("guernica.trig"));
		assertEquals(Set.of("?focus=urn:example:Vasari ?world=urn:example:brunoView ?severity=http://www.w3.org/ns/shacl#Violation"), shaclResults(h));
		assertEquals(Set.of("?m=An author cannot describe this painting before its creation"),
			h.rows("SELECT ?m WHERE { GRAPH dec:validationReport { ?r sh:resultMessage ?m } }"));
		assertEquals(Set.of("?c=http://www.w3.org/ns/shacl#SPARQLConstraintComponent"),
			h.rows("SELECT ?c WHERE { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent ?c } }"));
		assertEquals(Set.of(), diagnoses(h), "SHACL alone writes no diagnosis");
		h.expectRoot(":brunoView a dec:delusionalWorld", true).expectRoot(":brunoView dec:disagreesWith dec:reality", true).expectRoot(":aliceView a dec:delusionalWorld", false);
		assertEquals(1, reports(h));
		assertCoherentReport(h);
		assertFalse(DiagnosisSupport.conforms(h));
	}

	/** Shapes that nothing violates still give a report, which conforms. */
	@Test
	void shapesThatNothingViolatesGiveAConformingReport() {
		Harness h = HarnessFactories.withShapes(Profile.SR, CHRONOLOGY).load(t(":Vasari :diedIn 1574"));
		assertTrue(hasReport(h));
		assertTrue(DiagnosisSupport.conforms(h));
		assertCoherentReport(h);
	}

	// ---- each kind of diagnosis enters the report

	/** The OWL inconsistency of a world by itself: a violation of component dec:OwlInconsistency, for that world, with nothing compared. */
	@Test
	void owlInconsistencyOfAWorldIsAViolationOfTheWorld() {
		Harness h = owl(CHECK + CLARK_AGAINST_HIMSELF);
		h.expectRoot(":perryBelief a dec:inconsistentWorld", true);
		assertEquals(Set.of(ex("perryBelief")), named(alone(h, OWL)));
		assertTrue(diagnoses(h).contains(ex("perryBelief") + "|-|" + OWL), diagnoses(h).toString());
		assertEquals(0, named(alone(h, CLOSED_FOR)).size());
		assertViolationsWithEnglishMessages(h);
		assertEquals(1, reports(h));
		assertCoherentReport(h);
		assertFalse(DiagnosisSupport.conforms(h), "a diagnosis is a violation: the data do not conform");
	}

	/** A disagreement found by OWL between two worlds: the report names both, one as the world and the other as the world compared. */
	@Test
	void owlDisagreementOfTwoWorldsNamesBoth() {
		Harness h = owl(CHECK + CLARK_CLASH);
		h.expectRoot(":loisNote dec:disagreesWith :jimmyNote", true).expectRoot(":jimmyNote dec:disagreesWith :loisNote", true);
		assertEquals(Set.of(pair(ex("loisNote"), ex("jimmyNote"))), named(pairs(h, OWL)));
		assertEquals(Set.of(), named(alone(h, OWL)), "each world is consistent by itself");
		assertEquals(Set.of(), named(pairs(h, CLOSED_FOR)));
		assertViolationsWithEnglishMessages(h);
		assertCoherentReport(h);
	}

	/** A violation of closedFor: component dec:ClosedForViolation, both worlds, and the subject and the predicate that disagree. */
	@Test
	void closedForViolationNamesTheWorldsTheSubjectAndThePredicate() {
		Harness h = owl(CHECK + CONTESTED_ATTRIBUTION);
		h.expectRoot(":kempView dec:disagreesWith :bergerView", true).expectRoot(":bergerView dec:disagreesWith :kempView", true);
		assertEquals(Set.of(pair(ex("kempView"), ex("bergerView"))), named(pairs(h, CLOSED_FOR)));
		assertEquals(Set.of(), named(pairs(h, OWL)));
		assertViolationsWithEnglishMessages(h);
		assertEquals(Set.of("?f=urn:example:SalvatorMundi"),
			h.rows("SELECT ?f WHERE { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent dec:ClosedForViolation ; sh:focusNode ?f } }"),
			"the focus node is the subject whose values do not correspond");
		assertEquals(Set.of("?p=urn:example:attributedTo"),
			h.rows("SELECT ?p WHERE { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent dec:ClosedForViolation ; sh:resultPath ?p } }"),
			"the path is the predicate that is closed");
		assertCoherentReport(h);
	}

	/** A world against the reality: the reality is the world compared, under its name dec:reality. */
	@Test
	void disagreementWithTheRealityNamesTheReality() {
		Harness h = owl(CHECK + TABLOID_AGAINST_REALITY);
		h.expectRoot(":tabloid a dec:delusionalWorld", true).expectRoot(":tabloid dec:disagreesWith dec:reality", true);
		assertEquals(Set.of(pair(ex("tabloid"), ex("reality"))), named(pairs(h, OWL)));
		assertViolationsWithEnglishMessages(h);
		assertCoherentReport(h);
	}

	/** The reality itself inconsistent (two epistemic worlds that clash): the world of the result is dec:reality. */
	@Test
	void inconsistentRealityIsReportedUnderItsName() {
		Harness h = owl(CHECK + GOV + EXCLUSION + t(":Perry :knows :perryReport") + world(":perryReport", t(":ClarkKent a :Reporter"))
			+ t(":Jimmy :knows :jimmyReport") + world(":jimmyReport", t(":ClarkKent a :Superhero")));
		h.expectRoot("dec:reality a dec:inconsistentWorld", true);
		assertEquals(Set.of(ex("reality")), named(alone(h, OWL)));
		assertViolationsWithEnglishMessages(h);
		assertCoherentReport(h);
	}

	/** The diagnoses of the three kinds, and a SHACL result, are in one report: one sh:ValidationReport, one sh:conforms, every result hangs from it. */
	@Test
	void shaclOwlAndClosedForShareOneReport() {
		String data = Fixtures.readFixture("guernica.trig") + CHECK + CLARK_CLASH + CONTESTED_ATTRIBUTION.replace(GOV, "") + CLARK_AGAINST_HIMSELF.replace(GOV, "");
		Harness h = HarnessFactories.withShapes(Profile.SO, CHRONOLOGY).load(data);
		assertEquals(Set.of("?focus=urn:example:Vasari ?world=urn:example:brunoView ?severity=http://www.w3.org/ns/shacl#Violation"), shaclResults(h),
			"the SHACL result is there, as always");
		assertTrue(named(pairs(h, OWL)).contains(pair(ex("loisNote"), ex("jimmyNote"))), named(pairs(h, OWL)).toString());
		assertTrue(named(pairs(h, CLOSED_FOR)).contains(pair(ex("kempView"), ex("bergerView"))), named(pairs(h, CLOSED_FOR)).toString());
		assertTrue(named(alone(h, OWL)).contains(ex("perryBelief")), named(alone(h, OWL)).toString());
		assertEquals(1, reports(h), "one report for all of them");
		assertViolationsWithEnglishMessages(h);
		assertCoherentReport(h);
		// a pair named the same at two levels (a world and the occurrence of it inside another one) has a result for each, with its message: the diagnoses are counted by result
		assertEquals(h.rows("SELECT ?r WHERE { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent ?c FILTER (?c IN (dec:OwlInconsistency, dec:ClosedForViolation)) } }").size() + 1,
			h.rows("SELECT ?r WHERE { GRAPH dec:validationReport { ?r a sh:ValidationResult } }").size(), "the results are the diagnoses and the one result of SHACL");
	}

	/** The report follows the data: take the clash away and the diagnosis goes with it, and the report conforms. */
	@Test
	void reportFollowsTheData() {
		Harness h = owl(CHECK + CLARK_CLASH);
		assertEquals(1, named(pairs(h, OWL)).size());
		h.remove(world(":jimmyNote", t(":ClarkKent a :Superhero")));
		h.load(world(":jimmyNote", t(":ClarkKent a :Photographer")));
		assertEquals(Set.of(), diagnoses(h));
		assertTrue(DiagnosisSupport.conforms(h), "the check was asked and found nothing: the report is there and conforms");
		assertCoherentReport(h);
	}

	/** The same data give the same report, down to the names of the blank nodes, whatever the order in which they were loaded. */
	@Test
	void reportIsTheSameWhateverTheOrderOfLoading() {
		Harness first = owl(CHECK + CLARK_CLASH + CONTESTED_ATTRIBUTION.replace(GOV, ""));
		Harness second = owl(CONTESTED_ATTRIBUTION.replace(GOV, "") + CLARK_CLASH + CHECK);
		String query = "SELECT * WHERE { GRAPH dec:validationReport { ?s ?p ?o } }";
		assertFalse(first.rows(query).isEmpty());
		assertEquals(first.rows(query), second.rows(query));
	}

	// ---- when the report exists

	/** No shapes and no check: no report, with worlds and clashes in the data (the control was not asked). */
	@Test
	void noShapesAndNoControlMeansNoReport() {
		Harness h = owl(CLARK_CLASH + CLARK_AGAINST_HIMSELF.replace(GOV, ""));
		assertFalse(hasReport(h));
		assertFalse(listsReport(h));
		assertEquals(Set.of(), diagnoses(h));
	}

	/** SHACL on but with no shape anywhere (no file, none in the worlds): nothing to validate with, so no report. */
	@Test
	void shaclOnWithoutShapesIsNoReport() {
		Harness h = owl(t("[] dec:validate true") + CLARK_CLASH);
		assertFalse(hasReport(h));
	}

	/** A control asked and nothing found, with no shapes: the report exists and conforms. */
	@Test
	void aControlAskedAndNothingFoundGivesAConformingReport() {
		Harness h = owl(CHECK + GOV + EXCLUSION + t(":Lois :supposes :loisNote") + world(":loisNote", t(":ClarkKent a :Reporter")));
		assertTrue(hasReport(h));
		assertTrue(listsReport(h), "the report graph is among the graphs of the dataset");
		assertTrue(DiagnosisSupport.conforms(h));
		assertCoherentReport(h);
		assertEquals(Set.of(), diagnoses(h));
	}

	/** The declaration of closedFor is a control asked too: the report exists and holds the violation, without {@code dec:checkInconsistencies}. */
	@Test
	void closedForAloneAsksForTheReport() {
		Harness h = owl(CONTESTED_ATTRIBUTION);
		h.expectRoot(":kempView dec:disagreesWith :bergerView", true);
		assertEquals(Set.of(pair(ex("kempView"), ex("bergerView"))), named(pairs(h, CLOSED_FOR)));
		assertCoherentReport(h);
	}

	/** Shapes written only in the data, with no file: the report exists. */
	@Test
	void shapesWrittenOnlyInTheWorldsGiveTheReport() {
		Harness h = owl(Fixtures.readFixture("guernica.trig") + t(":Curator :knows :chronologyRules") + world(":chronologyRules", WorldFragmentsTest.CHRONOLOGY_SHAPE));
		assertTrue(hasReport(h));
		assertEquals(Set.of("?focus=urn:example:Vasari ?world=urn:example:brunoView ?severity=http://www.w3.org/ns/shacl#Violation"), shaclResults(h));
		assertCoherentReport(h);
	}

	// ---- decisions D1 and D2, D1 corrected by the user on 2026-12-11: closedFor is a kind of control, global, and not a switch of the OWL one

	/** D1: a declaration of closedFor alone compares the closed values and does not ask for the OWL checks: the OWL clash of the data is not diagnosed; with dec:checkInconsistencies, it is. */
	@Test
	void closedForDoesNotAskForTheOwlChecks() {
		Harness h = owl(CLARK_CLASH + CONTESTED_ATTRIBUTION.replace(GOV, ""));
		assertEquals(Set.of(), named(pairs(h, OWL)), "no OWL control: the declaration of closedFor is not [] dec:checkInconsistencies true");
		assertEquals(Set.of(pair(ex("kempView"), ex("bergerView"))), named(pairs(h, CLOSED_FOR)));
		h.expectRoot(":loisNote dec:disagreesWith :jimmyNote", false);
		h.expectRoot(":kempView dec:disagreesWith :bergerView", true);
		assertCoherentReport(h);
		Harness both = owl(CHECK + CLARK_CLASH + CONTESTED_ATTRIBUTION.replace(GOV, ""));
		assertEquals(Set.of(pair(ex("loisNote"), ex("jimmyNote"))), named(pairs(both, OWL)), "with the request, the OWL clash is found as well");
		assertEquals(Set.of(pair(ex("kempView"), ex("bergerView"))), named(pairs(both, CLOSED_FOR)));
	}

	/** D1: and a world inconsistent by itself for OWL is not found with closedFor alone: its own control is the OWL one, asked by dec:checkInconsistencies. */
	@Test
	void closedForDoesNotFindTheWorldsInconsistentByThemselvesForOwl() {
		String closed = t("rdf:subject dec:closedFor :attributedTo");
		Harness h = owl(CLARK_AGAINST_HIMSELF + closed);
		h.expectRoot(":perryBelief a dec:inconsistentWorld", false);
		assertEquals(Set.of(), named(alone(h, OWL)));
		Harness both = owl(CLARK_AGAINST_HIMSELF + closed + CHECK);
		both.expectRoot(":perryBelief a dec:inconsistentWorld", true);
		assertEquals(Set.of(ex("perryBelief")), named(alone(both, OWL)));
	}

	/** D2: a verbatim world that clashes with a believed world is not in any diagnosis and in no qualification, with the global check. */
	@Test
	void aVerbatimWorldIsNotComparedByOwl() {
		Harness h = owl(CHECK + RUMOUR_AGAINST_LOIS);
		assertTrue(named(diagnoses(h)).stream().noneMatch(text -> text.contains("rumour")), named(diagnoses(h)).toString());
		assertTrue(named(qualifications(h)).stream().noneMatch(text -> text.contains("rumour")), named(qualifications(h)).toString());
		h.expectRoot(":rumour a dec:delusionalWorld", false).expectRoot(":rumour dec:disagreesWith dec:reality", false);
	}

	/** D2: a verbatim world that contests a closed predicate is not compared either: closedFor included. */
	@Test
	void aVerbatimWorldIsNotComparedOnClosedPredicates() {
		Harness h = owl(VERBATIM_CONTESTS_ATTRIBUTION);
		assertEquals(Set.of(), named(pairs(h, CLOSED_FOR)));
		assertTrue(named(diagnoses(h)).stream().noneMatch(text -> text.contains("archiveCopy")), named(diagnoses(h)).toString());
		h.expectRoot(":archiveCopy dec:disagreesWith ?x", false);
	}

	/** D2: the verbatim world is checked as the subject of an individual request, against the other worlds. */
	@Test
	void aVerbatimWorldIsCheckedAsTheSubjectOfAnIndividualRequest() {
		Harness h = owl(RUMOUR_AGAINST_LOIS + t(":rumour dec:checkInconsistencies true"));
		assertEquals(Set.of(pair(ex("loisNote"), ex("rumour"))), named(pairs(h, OWL)), named(diagnoses(h)).toString());
		h.expectRoot(":rumour dec:disagreesWith :loisNote", true);
		assertCoherentReport(h);
	}

	// ---- dec:validate false switches off SHACL only

	/** With the option in the data: the SHACL result goes, the diagnoses stay, and the report is still one and coherent. */
	@Test
	void validateFalseInTheDataKeepsTheDiagnoses() {
		String data = Fixtures.readFixture("guernica.trig") + CHECK + CLARK_CLASH + CONTESTED_ATTRIBUTION.replace(GOV, "");
		Harness on = HarnessFactories.withShapes(Profile.SO, CHRONOLOGY).load(data);
		Harness off = HarnessFactories.withShapes(Profile.SO, CHRONOLOGY).load(data + t("[] dec:validate false"));
		assertEquals(1, shaclResults(on).size());
		assertEquals(Set.of(), shaclResults(off), "SHACL is off: no result of the shapes");
		assertFalse(off.askRoot(":brunoView a dec:delusionalWorld"), "and no delusion that comes from the shapes");
		assertEquals(diagnoses(on), diagnoses(off), "the diagnoses are the same");
		assertTrue(named(pairs(off, OWL)).contains(pair(ex("loisNote"), ex("jimmyNote"))));
		assertTrue(named(pairs(off, CLOSED_FOR)).contains(pair(ex("kempView"), ex("bergerView"))));
		assertEquals(1, reports(off));
		assertCoherentReport(off);
	}

	/** With the option in the configuration: same thing for a dataset opened as Fuseki opens it. */
	@Test
	void validateFalseInTheConfigurationKeepsTheDiagnoses() {
		Harness h = HarnessFactories.configured(null, false).load(CHECK + CONTESTED_ATTRIBUTION);
		assertEquals(Set.of(pair(ex("kempView"), ex("bergerView"))), named(pairs(h, CLOSED_FOR)));
		assertEquals(1, reports(h));
		assertCoherentReport(h);
	}

	/** Validation off and no control asked: there is no report. */
	@Test
	void validateFalseWithoutAControlHasNoReport() {
		Harness h = HarnessFactories.withShapes(Profile.SO, CHRONOLOGY).load(Fixtures.readFixture("guernica.trig") + t("[] dec:validate false"));
		assertFalse(hasReport(h));
		assertFalse(h.askRoot("?w a dec:delusionalWorld"));
	}

	/** Validation off, a check asked and nothing found: the report exists and conforms, with no SHACL result. */
	@Test
	void validateFalseWithACheckThatFindsNothingGivesAConformingReport() {
		Harness h = HarnessFactories.withShapes(Profile.SO, CHRONOLOGY).load(Fixtures.readFixture("guernica.trig") + CHECK + t("[] dec:validate false"));
		assertTrue(DiagnosisSupport.conforms(h));
		assertEquals(Set.of(), shaclResults(h));
	}

	// ---- the qualifications of the default graph do not change

	/** What the default graph says about the worlds, with the plain dataset, with SHACL shapes in it and with SHACL switched off: always the same. */
	private static void assertQualificationsUnchanged(String data, Set<String> expected) {
		assertEquals(expected, named(qualifications(owl(data))));
		assertEquals(expected, named(qualifications(HarnessFactories.withShapes(Profile.IO, HARMLESS_SHAPE).load(data))), "a report that also holds SHACL changes nothing in the default graph");
		assertEquals(expected, named(qualifications(HarnessFactories.withShapes(Profile.IO, HARMLESS_SHAPE).load(data + t("[] dec:validate false")))), "and neither does switching SHACL off");
	}

	/** A disagreement found by OWL and one found by closedFor: the two worlds of each pair disagree with each other, in both directions, and nothing else is said. */
	@Test
	void qualificationsOfThePairsAreUnchanged() {
		assertQualificationsUnchanged(CHECK + CLARK_CLASH + CONTESTED_ATTRIBUTION.replace(GOV, ""), Set.of(
			"disagrees urn:example:jimmyNote urn:example:loisNote", "disagrees urn:example:loisNote urn:example:jimmyNote",
			"disagrees urn:example:kempView urn:example:bergerView", "disagrees urn:example:bergerView urn:example:kempView"));
	}

	/** A world that the reality does not allow: delusional and in disagreement with dec:reality. */
	@Test
	void qualificationsOfTheDelusionAreUnchanged() {
		assertQualificationsUnchanged(CHECK + TABLOID_AGAINST_REALITY, Set.of("delusional urn:example:tabloid", "disagrees urn:example:tabloid " + ex("reality")));
	}

	/** A world inconsistent by itself: dec:inconsistentWorld and nothing else, because it disagrees with nobody (rule B1). */
	@Test
	void qualificationsOfAnInconsistentWorldAreUnchanged() {
		assertQualificationsUnchanged(CHECK + CLARK_AGAINST_HIMSELF, Set.of("inconsistent urn:example:perryBelief"));
	}

	// ---- the report is never stored

	/** In memory: after diagnoses of every kind, the storage holds the declared data only, and the report cannot be written. */
	@Test
	void reportIsNeverInTheStorageInMemory() {
		Harness h = HarnessFactories.withShapes(Profile.SO, CHRONOLOGY).load(Fixtures.readFixture("guernica.trig") + CHECK + CLARK_CLASH + CONTESTED_ATTRIBUTION.replace(GOV, ""));
		assertTrue(reports(h) == 1 && !diagnoses(h).isEmpty());
		assertEquals(Set.of(), DiagnosisSupport.answerQuadsInStorage((DecDataset) h.dataset()));
	}

	/** On TDB2, the storage of Fuseki: the same. */
	@Test
	void reportIsNeverInTheStorageOnTdb2() {
		Harness h = HarnessFactories.onTdb2(Profile.IO).load(CHECK + CLARK_CLASH + CONTESTED_ATTRIBUTION.replace(GOV, ""));
		assertFalse(named(pairs(h, OWL)).isEmpty());
		assertEquals(Set.of(), DiagnosisSupport.answerQuadsInStorage((DecDataset) h.dataset()));
	}
}
