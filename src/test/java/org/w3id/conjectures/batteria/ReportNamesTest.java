/*
 * SPDX-License-Identifier: MIT
 * ReportNamesTest.java - every name of a counterpart that an answer uses is in the graph dec:counterparts.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Requirement: the names of counterparts in dec:validationReport (dec:validatedWorld, dec:comparedWith, the focus) are registered: each one is the subject of a
 * dec:counterpartOf in dec:counterparts, and has a graph. The example of the Modigliani heads, where a conjecture refutes the attribution it is built on, is the case.
 */
class ReportNamesTest {
	private static final String MODIGLIANI = GOV + t(":believes a dec:doxasticPredicate") + t(":supposes a dec:conjecturalPredicate") + t(":rejects a dec:delusionalPredicate")
		+ t(":establishes a dec:epistemicPredicate") + t(":Durbe :believes :attribution") + t(":Zeri :believes :zeriView") + t(":Durbe :supposes :durbeDoubts")
		+ t(":Giannini :supposes :gianniniView") + t(":investigation :establishes :findings")
		+ world(":attribution", t(":heads :carvedBy :Modigliani")) + world(":zeriView", t(":Zeri :rejects :attribution"))
		+ world(":durbeDoubts", t(":heads :carvedBy :Modigliani"), t(":zeriView :motivatedBy :ulteriorMotives"))
		+ world(":gianniniView", t(":heads :carvedBy :Modigliani ; :demonstrate :sculptingTechnique")) + world(":findings", t(":heads :carvedBy :pranksters"))
		+ t("rdf:subject dec:closedFor :carvedBy");

	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void everyCounterpartNameOfTheReportIsRegistered(Profile profile) {
		Harness h = Harness.fresh(profile).load(MODIGLIANI);
		Set<String> used = h.rows("SELECT DISTINCT ?c WHERE { GRAPH dec:validationReport { ?s ?p ?c FILTER (isIRI(?c) && STRSTARTS(STR(?c), \"http://w3id.org/conjectures/counterpart/\")) } }");
		Set<String> known = h.rows("SELECT DISTINCT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }");
		for (String row : used) {
			assertTrue(known.contains(row), "named in the report and not registered: " + row + " (registered: " + known + ")");
		}
		for (String row : used) {
			String c = row.substring("?c=".length());
			assertTrue(h.ask("ASK { GRAPH dec:counterparts { <" + c + "> dec:counterpartOf ?g . <" + c + "> rdfs:label ?l } }"), "no origin and label for " + c);
		}
	}
}
