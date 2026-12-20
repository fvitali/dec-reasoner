/*
 * SPDX-License-Identifier: MIT
 * ClosedForWithoutOwlTest.java - a dec:closedFor declaration compares the closed values and does not ask the backend for the OWL controls.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.TreeSet;

import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.Test;

/**
 * Decision of the user of 2026-12-11: {@code dec:closedFor} is a kind of control, not a switch that turns on the OWL one. With the declaration alone the worlds are still closed with the
 * backend, but the controls are only the comparison of the values of the closed predicates, every pair and every world; no union and no validation of the backend is made for them. The
 * counters of {@link EvaluationStats} say it: the pairs asked to unite, the unions run and the validations by kind stay at zero, while with {@code dec:checkInconsistencies} they do not.
 * What each control finds is checked by the acceptance tests ({@code DisagreementAcceptanceTest}, {@code ValidationReportTest}); here is what the backend is not asked.
 */
class ClosedForWithoutOwlTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String PREFIXES = "PREFIX : <urn:example:>\nPREFIX dec: <http://w3id.org/conjectures/>\nPREFIX owl: <http://www.w3.org/2002/07/owl#>\nPREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>\n";
	private static final String CLOSED = ":wings";
	/** Worlds 1 and 2 clash for OWL (Bird against Fish), 3 and 4 for the closed predicate, 5 is incoherent by itself. */
	private static final String WORLDS = """
		:sh a dec:sharedWorld .
		GRAPH :sh { :Bird owl:disjointWith :Fish . }
		:P1 :believes :W1 . GRAPH :W1 { :flipper a :Bird . }
		:P2 :believes :W2 . GRAPH :W2 { :flipper a :Fish . }
		:P3 :believes :W3 . GRAPH :W3 { :Superman :wings 2 . }
		:P4 :believes :W4 . GRAPH :W4 { :Superman :wings 0 . }
		:P5 :believes :W5 . GRAPH :W5 { :duck a :Bird , :Fish . }
		""";

	private record Outcome(int toUnite, int unionRuns, long validations, Set<String> disagreements, Set<String> inconsistent) {
	}

	private static Outcome run(String declarations) {
		String data = PREFIXES + "INSERT DATA {\n:believes a dec:doxasticPredicate .\n" + declarations + "\n" + WORLDS + "}";
		DecDataset dataset = new DecDataset(null, false, false, 60000, ReasonerRegistry.getOWLMiniReasoner(), "0");
		try {
			dataset.begin(ReadWrite.WRITE);
			UpdateExec.dataset(dataset).update(UpdateFactory.create(data)).execute();
			dataset.commit();
			dataset.end();
			dataset.begin(ReadWrite.READ);
			try {
				Set<String> disagreements = names("SELECT ?a ?b WHERE { ?a dec:disagreesWith ?b }", dataset);
				Set<String> inconsistent = names("SELECT ?a ?b WHERE { ?a a dec:inconsistentWorld . BIND(?a AS ?b) }", dataset);
				EvaluationStats stats = dataset.evaluation().stats();
				long validations = 0;
				for (EvaluationStats.Validation kind : EvaluationStats.Validation.values()) {
					validations += stats.validations(kind);
				}
				return new Outcome(stats.pairsToUnite(), stats.unionRuns(), validations, disagreements, inconsistent);
			} finally {
				dataset.end();
			}
		} finally {
			dataset.close();
		}
	}

	private static Set<String> names(String query, DecDataset dataset) {
		Set<String> found = new TreeSet<>();
		try (QueryExecution execution = QueryExecutionFactory.create(QueryFactory.create(PREFIXES + query), DatasetFactory.wrap(dataset))) {
			execution.execSelect().forEachRemaining(row -> {
				String a = row.get("a").toString().replaceAll(".*[:/#]", "");
				String b = row.get("b").toString().replaceAll(".*[:/#]", "");
				found.add(a.equals(b) ? a : a + ">" + b);
			});
		}
		return found;
	}

	/** With the declaration alone the backend is asked for no union and no validation, and only the closed values are compared. */
	@Test
	void closedForAloneAsksTheBackendForNoControl() {
		Outcome outcome = run("rdf:subject dec:closedFor " + CLOSED + " .");
		assertEquals(0, outcome.toUnite(), "no pair is asked to unite");
		assertEquals(0, outcome.unionRuns(), "no union is run");
		assertEquals(0, outcome.validations(), "no validation by the backend is counted");
		assertEquals(Set.of("W3>W4", "W4>W3"), outcome.disagreements(), "only the closed values are compared, every pair of the level");
		assertEquals(Set.of(), outcome.inconsistent(), "a world that is incoherent for OWL by itself is not looked for");
	}

	/** With the request too, the backend is asked, and the closed values are compared as well. */
	@Test
	void withTheGlobalRequestTheBackendIsAskedAndTheClosedValuesAreComparedToo() {
		Outcome outcome = run("rdf:subject dec:closedFor " + CLOSED + " . [] dec:checkInconsistencies true .");
		assertTrue(outcome.toUnite() > 0, outcome.toString());
		assertTrue(outcome.unionRuns() > 0, outcome.toString());
		assertEquals(Set.of("W1>W2", "W2>W1", "W3>W4", "W4>W3"), outcome.disagreements());
		assertEquals(Set.of("W5"), outcome.inconsistent());
	}

	/** The request for one world adds the OWL control of that world only; closedFor stays on every pair. */
	@Test
	void theRequestForOneWorldAddsTheOwlControlOfThatWorldOnly() {
		Outcome outcome = run("rdf:subject dec:closedFor " + CLOSED + " . :W1 dec:checkInconsistencies true .");
		assertTrue(outcome.unionRuns() > 0, "the unions of W1 are asked");
		assertEquals(Set.of("W1>W2", "W2>W1", "W3>W4", "W4>W3"), outcome.disagreements(), "the closed values of W3 and W4 are compared, though they are not W1");
		assertEquals(Set.of(), outcome.inconsistent(), "W5 is not asked for");
	}

	/** Without closedFor and without the request nothing is compared, as before: the declaration was never what the baseline needed. */
	@Test
	void noDeclarationNoControl() {
		Outcome outcome = run("");
		assertEquals(0, outcome.unionRuns());
		assertEquals(Set.of(), outcome.disagreements());
	}
}
