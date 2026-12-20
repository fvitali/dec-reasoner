/*
 * SPDX-License-Identifier: MIT
 * GraphVariableBoundToTermsTest.java - GRAPH ?w with ?w bound to a triple term or a literal gives no rows and no error.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The chain of queries of the contract binds {@code ?w} through a cognitive predicate and then asks {@code GRAPH ?w}. In the reality a world
 * without a name stays a triple term, so some bindings of {@code ?w} are triple terms (and a literal, if the object of a cognitive predicate
 * is one). The engine of Jena raises {@code ARQInternalErrorException} for such a binding; the reasoner must answer zero rows for it and keep
 * the rows of the other bindings. Plain tests through SPARQL.
 */
class GraphVariableBoundToTermsTest {
	/** Alice and Dora cite a triple term and a literal, Bruno cites a graph; inside the graph Carla cites a triple term too. */
	private static final String DATA = GOV
		+ t(":Alice :believes << :x :p :y >>") + t(":Dora :knows \"a rumour\"") + t(":Bruno :believes :G")
		+ world(":G", t(":Carla :knows << :a :b :c >>"), t(":g :h :i"));

	/** The chain of the contract, one step. */
	private static final String ONE_STEP = "SELECT ?w ?s ?p ?o WHERE { ?k a dec:cognitivePredicate . ?a ?k ?w . GRAPH ?w { ?s ?p ?o } }";
	/** The chain of the contract, two steps. */
	private static final String TWO_STEPS = "SELECT ?w2 ?s ?p ?o WHERE { ?k a dec:cognitivePredicate . ?a1 ?k ?w1 . GRAPH ?w1 { ?a2 ?k2 ?w2 } ?k2 a dec:cognitivePredicate . GRAPH ?w2 { ?s ?p ?o } }";

	/** A row of the contract chain whose binding cannot name a graph is dropped, and no error is raised. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void aTripleTermOrALiteralBoundToTheGraphVariableGivesNoRowsAndNoError(Profile profile) {
		Harness h = Harness.fresh(profile).load(DATA);
		Set<String> worlds = h.rows(ONE_STEP).stream().filter(row -> row.contains("urn:example:")).map(row -> row.substring(0, row.indexOf(" ?s=")))
			.collect(Collectors.toSet());
		assertEquals(Set.of("?w=urn:example:G"), worlds, "only the graph is a world to read, the triple term and the literal give nothing: " + worlds);
		assertTrue(h.ask("ASK { :Bruno :believes ?w . GRAPH ?w { :g :h :i } }"), "the rows of the other bindings are there");
	}

	/** Inside a world the citation of a world without a name is a counterpart, a name, so the second step of the chain still reads it. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void theSecondStepOfTheChainStillReadsTheCounterpartsOfTheWorldsWithoutAName(Profile profile) {
		Harness h = Harness.fresh(profile).load(DATA);
		Set<String> rows = h.rows(TWO_STEPS);
		assertTrue(rows.stream().anyMatch(row -> row.contains("urn:example:a") && row.contains("urn:example:c")), "the triple term cited inside G is read: " + rows);
	}

	/** A graph variable that is not bound before keeps listing the graphs, and a variable bound to a name keeps working. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR" })
	void theOtherUsesOfTheGraphVariableAreAsBefore(Profile profile) {
		Harness h = Harness.fresh(profile).load(DATA);
		assertTrue(h.ask("ASK { GRAPH ?g { :g :h :i } }"));
		assertTrue(h.ask("ASK { VALUES ?g { :G } GRAPH ?g { :g :h :i } }"));
		assertEquals(Set.of(), h.rows("SELECT ?x WHERE { VALUES ?g { << :x :p :y >> \"lit\" } GRAPH ?g { ?x ?p ?o } }"), "values that cannot name a graph match nothing");
	}

	/** Without a dec: statement in the data the dataset is a plain Fuseki: the engine raises its error for such a binding, as Jena does. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IR", "IO" })
	void withoutDecStatementsTheBehaviourIsThatOfJenaErrorIncluded(Profile profile) {
		String query = "SELECT ?s WHERE { VALUES ?g { << :x :p :y >> } GRAPH ?g { ?s ?p ?o } }";
		org.apache.jena.query.Dataset plain = org.apache.jena.query.DatasetFactory.create();
		plain.getDefaultModel().add(plain.getDefaultModel().createResource("urn:example:a"), plain.getDefaultModel().createProperty("urn:example:p"), "x");
		String prefix = "PREFIX : <urn:example:>\n";
		assertThrows(RuntimeException.class, () -> {
			try (org.apache.jena.query.QueryExecution qx = org.apache.jena.query.QueryExecutionFactory.create(prefix + query, plain)) {
				org.apache.jena.query.ResultSetFormatter.consume(qx.execSelect());
			}
		}, "the reference: Jena raises an error");
		Harness h = Harness.fresh(profile).load(":a :p \"x\" .");
		assertThrows(RuntimeException.class, () -> h.rows(query), "the reasoner raises the same error when the data do not call dec");
	}
}
