/*
 * SPDX-License-Identifier: MIT
 * DiagnosisSupportSelfTest.java - checks of the reading tools of the E06-T006b tests on a hand-written report of the shape the task describes.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.DiagnosisSupport.CLOSED_FOR;
import static org.w3id.conjectures.batteria.DiagnosisSupport.OWL;
import static org.w3id.conjectures.batteria.DiagnosisSupport.ex;
import static org.w3id.conjectures.batteria.DiagnosisSupport.pair;

import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * The tests of the diagnosis report read the answers with the questions of {@link DiagnosisSupport}. Here the questions are put to a plain
 * Jena dataset that holds a report written by hand, in the shape of the task: they must find what is there and refuse what is not, so
 * that a failure of the other tests is the reasoner's and not the questions'.
 */
class DiagnosisSupportSelfTest {
	private static final String PREFIXES = "@prefix : <urn:example:> . @prefix sh: <http://www.w3.org/ns/shacl#> . @prefix dec: <http://w3id.org/conjectures/> .\n";
	/** A report with one SHACL result, one OWL inconsistency of a world, one OWL disagreement and one closedFor violation. */
	private static final String REPORT = PREFIXES + """
		dec:validationReport {
		  _:report a sh:ValidationReport ; sh:conforms false ; sh:result _:shacl, _:alone, _:owl, _:closed .
		  _:shacl a sh:ValidationResult ; sh:resultSeverity sh:Violation ; sh:focusNode :Vasari ; dec:validatedWorld :brunoView ;
		    sh:sourceConstraintComponent sh:SPARQLConstraintComponent ; sh:resultMessage "An author cannot describe this painting before its creation" .
		  _:alone a sh:ValidationResult ; sh:resultSeverity sh:Violation ; dec:validatedWorld :perryBelief ; sh:sourceConstraintComponent dec:OwlInconsistency ;
		    sh:resultMessage "The world is inconsistent: its content contradicts its own schema"@en .
		  _:owl a sh:ValidationResult ; sh:resultSeverity sh:Violation ; dec:validatedWorld :loisNote ; dec:comparedWith :jimmyNote ;
		    sh:sourceConstraintComponent dec:OwlInconsistency ; sh:resultMessage "The two worlds together are inconsistent" .
		  _:closed a sh:ValidationResult ; sh:resultSeverity sh:Violation ; dec:validatedWorld :bergerView ; dec:comparedWith :kempView ;
		    sh:focusNode :SalvatorMundi ; sh:resultPath :attributedTo ; sh:sourceConstraintComponent dec:ClosedForViolation ;
		    sh:resultMessage "The values of a closed predicate do not correspond in the two worlds" .
		}
		""";

	private static Harness model(String trig) {
		Harness h = Harness.nativeReference();
		h.load(trig);
		return h;
	}

	@Test
	void questionsFindTheDiagnosesAndOnlyTheDiagnoses() {
		Harness h = model(REPORT);
		assertEquals(Set.of(ex("perryBelief") + "|-|" + OWL, ex("loisNote") + "|" + ex("jimmyNote") + "|" + OWL,
			ex("bergerView") + "|" + ex("kempView") + "|" + CLOSED_FOR), DiagnosisSupport.diagnoses(h));
		assertEquals(Set.of(ex("perryBelief")), DiagnosisSupport.alone(h, OWL));
		assertEquals(Set.of(pair(ex("jimmyNote"), ex("loisNote"))), DiagnosisSupport.pairs(h, OWL));
		assertEquals(Set.of(pair(ex("kempView"), ex("bergerView"))), DiagnosisSupport.pairs(h, CLOSED_FOR));
		assertEquals(pair(ex("a"), ex("b")), pair(ex("b"), ex("a")));
		assertTrue(DiagnosisSupport.hasReport(h));
		assertEquals(1, DiagnosisSupport.reports(h));
		assertTrue(DiagnosisSupport.listsReport(h));
	}

	@Test
	void coherentReportIsAcceptedAndAnIncoherentOneIsNot() {
		Harness h = model(REPORT);
		assertFalse(DiagnosisSupport.conforms(h));
		DiagnosisSupport.assertCoherentReport(h);
		DiagnosisSupport.assertViolationsWithEnglishMessages(h);
		Harness lying = model(REPORT.replace("sh:conforms false", "sh:conforms true"));
		assertThrows(AssertionError.class, () -> DiagnosisSupport.assertCoherentReport(lying));
		Harness orphan = model(REPORT.replace("sh:result _:shacl, _:alone, _:owl, _:closed", "sh:result _:shacl, _:alone, _:owl"));
		assertThrows(AssertionError.class, () -> DiagnosisSupport.assertCoherentReport(orphan));
		Harness twoReports = model(REPORT + PREFIXES + "dec:validationReport { _:second a sh:ValidationReport ; sh:conforms false . }");
		assertThrows(AssertionError.class, () -> DiagnosisSupport.assertCoherentReport(twoReports));
	}

	@Test
	void messagesInAnotherLanguageOrOfAnotherKindAreRefused() {
		assertThrows(AssertionError.class, () -> DiagnosisSupport.assertViolationsWithEnglishMessages(model(REPORT.replace("its own schema\"@en", "its own schema\"@it"))));
		assertThrows(AssertionError.class, () -> DiagnosisSupport.assertViolationsWithEnglishMessages(model(REPORT.replace("The two worlds together are inconsistent", "I due mondi insieme sono incoerenti à"))));
		assertThrows(AssertionError.class, () -> DiagnosisSupport.assertViolationsWithEnglishMessages(model(REPORT.replace("_:owl a sh:ValidationResult ; sh:resultSeverity sh:Violation", "_:owl a sh:ValidationResult ; sh:resultSeverity sh:Warning"))));
	}

	@Test
	void questionsAboutTheFocusAndThePathOfClosedFor() {
		Harness h = model(REPORT);
		assertEquals(Set.of("?f=urn:example:SalvatorMundi"),
			h.rows("SELECT ?f WHERE { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent dec:ClosedForViolation ; sh:focusNode ?f } }"));
		assertEquals(Set.of("?p=urn:example:attributedTo"),
			h.rows("SELECT ?p WHERE { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent dec:ClosedForViolation ; sh:resultPath ?p } }"));
	}

	@Test
	void qualificationsAreReadAsTextAndFiltered() {
		Harness h = model(PREFIXES + ":a dec:disagreesWith :b . :b dec:disagreesWith :a . :a a dec:delusionalWorld . :c a dec:inconsistentWorld .");
		Set<String> all = DiagnosisSupport.qualifications(h);
		assertEquals(Set.of("disagrees urn:example:a urn:example:b", "disagrees urn:example:b urn:example:a", "delusional urn:example:a", "inconsistent urn:example:c"), all);
		assertEquals(Set.of("disagrees urn:example:a urn:example:b", "disagrees urn:example:b urn:example:a", "delusional urn:example:a"), DiagnosisSupport.about(all, ex("a")));
		assertEquals(Set.of("http://w3id.org/conjectures/counterpart/0a1b", "http://w3id.org/conjectures/counterpart/ff"),
			DiagnosisSupport.counterpartsNamedIn(Set.of("x http://w3id.org/conjectures/counterpart/0a1b y", "http://w3id.org/conjectures/counterpart/ff|-|Owl")));
	}
}
