/*
 * SPDX-License-Identifier: MIT
 * SelfCitationBlockedTest.java - a citation of itself is always blocked: it is the graph itself, gives no inference and leaves no counterpart.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * "A citation of itself is blocked": the world that cites itself cites the graph itself, whatever the predicates that cite it, and what the citation would derive is not
 * derived (the decision of the user). The expectations come from the rules, not from the code. Plain tests through SPARQL on the public interface, with the RDFS
 * and the OWL profiles.
 */
class SelfCitationBlockedTest {
	private static final String COUNTERPARTS = "SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?x } }";

	/** The statements of the root view about the type of a form or of a counterpart: a quoted triple or the name of a counterpart as subject of a typing. */
	private static Set<String> typingsOfFormsInTheReality(Harness h) {
		Set<String> rows = new TreeSet<>();
		for (String row : h.snapshot().getOrDefault("R", Set.of())) {
			if ((row.startsWith("<<") || row.startsWith("dec:counterpart/")) && row.contains(" rdf:type ")) {
				rows.add(row);
			}
		}
		return rows;
	}

	/** Every name that belongs to a counterpart, in any graph and in any form. */
	private static Set<String> namesOfCounterparts(Harness h) {
		Set<String> rows = new TreeSet<>();
		h.snapshot().forEach((graph, statements) -> statements.stream().filter(row -> row.contains("counterpart/")).forEach(row -> rows.add(graph + " | " + row)));
		return rows;
	}

	/** The graph cites itself with two predicates of different kinds, one of knowledge in the graph and one of supposition in the reality: no counterpart, and the graph cites itself. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void aSelfCitationWithDifferentKindsLeavesNoCounterpart(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + world(":w1", t(":i2 :knows :w1")) + t(":i2 :supposes :w1"));
		assertEquals(Set.of(), h.rows(COUNTERPARTS), "no counterpart is visible");
		assertEquals(Set.of(), namesOfCounterparts(h), "and no name of a counterpart anywhere");
		assertTrue(h.askGraph(":w1", ":i2 :knows :w1"), ":w1 cites itself");
		assertTrue(h.askRoot(":i2 :supposes :w1"), "the reality keeps its own citation");
		assertEquals(Set.of(), typingsOfFormsInTheReality(h), "and the citation infers nothing about forms");
		h.assertNoInternalIdentifiers();
	}

	/**
	 * A world without a name cited inside a shared world: a shared world is not a cognitive world, it has no counterparts, so the world stays as written in it and no counterpart is
	 * made anywhere; and nothing of it reaches the reality as a typing.
	 */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void aNamelessWorldInASharedWorldHasNoCounterpart(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":Comune a dec:sharedWorld") + world(":Comune", t(":Anna :supposes << :Rex a :Cane >>")));
		assertEquals(Set.of(), h.rows(COUNTERPARTS), "no counterpart: " + h.rows(COUNTERPARTS));
		assertTrue(h.askGraph(":Comune", ":Anna :supposes << :Rex a :Cane >>"), "the shared world holds the citation as written");
		assertEquals(Set.of(), typingsOfFormsInTheReality(h), "no typing of a quoted triple or of a counterpart in the reality");
		h.assertNoInternalIdentifiers();
	}
}
