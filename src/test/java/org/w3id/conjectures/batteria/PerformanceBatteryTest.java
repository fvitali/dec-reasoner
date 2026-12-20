/*
 * SPDX-License-Identifier: MIT
 * PerformanceBatteryTest.java - cases P01-P10 of the acceptance battery: slicing, performance and differential comparison.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.w3id.conjectures.batteria.Data.CP;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.P;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Profile.IO;
import static org.w3id.conjectures.batteria.Profile.IR;
import static org.w3id.conjectures.batteria.Profile.SO;
import static org.w3id.conjectures.batteria.Profile.SR;

import java.util.Set;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Piano_test_DEC.md, section 10. These cases are excluded from the ordinary build (tag {@code prestazioni});
 * they run on demand with {@code mvn -B -o -f reasoner/pom.xml test -Pprestazioni}. Each one runs the complete
 * reference first and records its answer and time; the incremental and sliced variants then need the slicing
 * switch and the VISITED/CALLS instrumentation, which the reasoner under test does not have.
 * The benchmark protocol of the plan (warm-up, repetitions, memory) belongs to the later benchmark task.
 */
@Tag("gruppo-P")
@Tag("prestazioni")
@ExtendWith(ExpectedOutcome.class)
class PerformanceBatteryTest {
	/** The query that lists the object of {@code :item :p} in every world. */
	private static final String ALL_RAILS = "SELECT ?g ?o WHERE { GRAPH ?g { :item :p ?o } }";

	/**
	 * {@code count} independent doxastic worlds {@code :G<i>} each holding {@code :item :p :v<i>}.
	 *
	 * @param count the number of worlds
	 * @return the resulting text
	 */
	private static String independentWorlds(int count) {
		StringBuilder trig = new StringBuilder(CP + GOV);
		for (int i = 0; i < count; i++) {
			trig.append(t(":Actor" + i + " :believes :G" + i)).append(world(":G" + i, t(":item :p :v" + i)));
		}
		return trig.toString();
	}

	/**
	 * Reference first, then the sliced variant; the slice must give identical answers and visit fewer worlds.
	 *
	 * @param h the dataset under test
	 * @param query the SPARQL query text; the default prefixes are available
	 * @param reference the expected answers
	 * @param expectedVisitedBound the largest acceptable number of visited worlds
	 */
	private static void compareWithSlice(Harness h, String query, Set<String> reference, int expectedVisitedBound) {
		PlanObservations.useSlicing(true);
		assertEquals(reference, h.rows(query), "the sliced answer equals the complete reference");
		assertEquals(true, PlanObservations.visitedWorlds() <= expectedVisitedBound, "visited worlds depend on the effective slice");
	}

	/**
	 * Slicing on independent worlds: the work depends on the effective slice, not on all the worlds.
	 *
	 * <p>Fixture: 1, 10, 100, 1000 independent worlds; query on one named graph.
	 * Oracle: Reference answer complete first (public); then identical answer with slicing and a bounded
	 * VISITED.
	 * Requirement: R11. Needs a slicing switch and the count of visited worlds, which the public interface
	 * does not give (a gap is reported as not observable). Where it fails, the reason is listed in {@code
	 * attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO, SR, SO })
	void P01_independentWorlds(Profile profile) {
		for (int worlds : new int[] { 1, 10, 100, 1000 }) {
			Harness h = Harness.fresh(profile).load(independentWorlds(worlds));
			String query = "SELECT ?o WHERE { GRAPH :G0 { :item :p ?o } }";
			Set<String> reference = h.rows(query);
			assertEquals(Set.of("?o=urn:example:v0"), reference, "complete reference, " + worlds + " worlds");
			compareWithSlice(h, query, reference, 1);
		}
	}

	/**
	 * Nesting depth with a doxastic cut: no consequence is lost along the chain.
	 *
	 * <p>Fixture: Chains of depth 1, 2, 5, 10, 25.
	 * Oracle: Reference answer first (public); then identical with slicing.
	 * Requirement: R11. Needs a slicing switch, which the public interface does not give (a gap is reported as
	 * not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO, SR, SO })
	void P02_nestingDepth(Profile profile) {
		for (int depth : new int[] { 1, 2, 5, 10, 25 }) {
			StringBuilder trig = new StringBuilder(CP + GOV + t(":A0 :knows :W1"));
			for (int level = 1; level < depth; level++) {
				trig.append(world(":W" + level, GOV, t(":A" + level + " :" + (level == depth / 2 ? "believes" : "knows") + " :W" + (level + 1))));
			}
			trig.append(world(":W" + depth, t(P)));
			Harness h = Harness.fresh(profile).load(trig.toString());
			Set<String> reference = h.rows("SELECT ?g WHERE { GRAPH ?g { :item :p :v } }");
			assertEquals(Set.of("?g=urn:example:W" + depth), reference, "the innermost world holds p, depth " + depth);
			PlanObservations.useSlicing(true);
			assertEquals(reference, h.rows("SELECT ?g WHERE { GRAPH ?g { :item :p :v } }"), "no consequence lost along the chain");
		}
	}

	/**
	 * A diamond (one definition cited in two branches): no fusion of occurrences, no fact counted once per
	 * path.
	 *
	 * <p>Fixture: D cited by C1 and C2, both epistemic.
	 * Oracle: COUNT of the fact equals one; then the sliced answer equal.
	 * Requirement: R11. Needs a slicing switch, which the public interface does not give (a gap is reported as
	 * not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO, SR, SO })
	void P03_diamond(Profile profile) {
		Harness h = Harness.fresh(profile).load(CP + GOV + t(":A :knows :C1") + t(":B :knows :C2")
			+ world(":C1", GOV, t(":X :knows :D")) + world(":C2", GOV, t(":Y :knows :D")) + world(":D", t(P)));
		Set<String> reference = h.rows("SELECT (COUNT(*) AS ?n) WHERE { :item :p :v }");
		assertEquals(Set.of("?n=1^^http://www.w3.org/2001/XMLSchema#integer"), reference, "the fact is counted once, not once per path");
		compareWithSlice(h, "SELECT (COUNT(*) AS ?n) WHERE { :item :p :v }", reference, 4);
	}

	/**
	 * A {@code GRAPH ?g} query over every world gives the same bindings as the reference, with no promised speed-up.
	 *
	 * <p>Fixture: 50 independent worlds.
	 * Oracle: 50 bindings, the single-graph query consistent; then the sliced answer equal.
	 * Requirement: R11. Needs a slicing switch, which the public interface does not give (a gap is reported as
	 * not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO, SR, SO })
	void P04_graphVariableQuery(Profile profile) {
		Harness h = Harness.fresh(profile).load(independentWorlds(50));
		Set<String> all = h.rows(ALL_RAILS);
		assertEquals(50, all.size(), "one binding per world");
		assertEquals(Set.of("?o=urn:example:v7"), h.rows("SELECT ?o WHERE { GRAPH :G7 { :item :p ?o } }"), "single-graph query");
		PlanObservations.useSlicing(true);
		assertEquals(all, h.rows(ALL_RAILS), "same bindings as the complete reference");
	}

	/**
	 * Queries with NOT EXISTS, COUNT and MINUS over several branches: a slice that ignores a relevant branch
	 * must widen or fall back.
	 *
	 * <p>Fixture: 20 worlds, three queries.
	 * Oracle: Reference first; then equal with slicing on and off.
	 * Requirement: R11. Needs a slicing switch, which the public interface does not give (a gap is reported as
	 * not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO, SR, SO })
	void P05_negationAndAggregation(Profile profile) {
		Harness h = Harness.fresh(profile).load(independentWorlds(20) + t(":Actor0 :believes :G0"));
		String[] queries = {
			"SELECT ?g WHERE { GRAPH ?g { :item :p ?o } FILTER NOT EXISTS { GRAPH ?g { :item :q ?x } } }",
			"SELECT (COUNT(DISTINCT ?g) AS ?n) WHERE { GRAPH ?g { :item :p ?o } }",
			"SELECT ?g WHERE { { GRAPH ?g { :item :p ?o } } MINUS { GRAPH ?g { :item :p :v3 } } }" };
		for (String query : queries) {
			Set<String> reference = h.rows(query);
			PlanObservations.useSlicing(true);
			assertEquals(reference, h.rows(query), "equal bindings and counts; fallback to the full evaluation recorded");
			PlanObservations.useSlicing(false);
		}
	}

	/**
	 * Branches linked by a shared schema: the slice must include the hidden link.
	 *
	 * <p>Fixture: A shared schema {@code a subPropertyOf b}; a consequence queried in W1.
	 * Oracle: The consequence found (public); then equal with slicing.
	 * Requirement: R11. Needs a slicing switch, which the public interface does not give (a gap is reported as
	 * not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO, SR, SO })
	void P06_hiddenLinks(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":schema a dec:sharedWorld") + world(":schema", t(":a rdfs:subPropertyOf :b"))
			+ t(":A :believes :W1") + t(":B :believes :W2") + world(":W1", t(":x :a :y")) + world(":W2", t(":z :c :w")));
		Set<String> reference = h.rows("SELECT ?s WHERE { GRAPH :W1 { ?s :b :y } }");
		assertEquals(Set.of("?s=urn:example:x"), reference, "the consequence of the link through the shared schema");
		compareWithSlice(h, "SELECT ?s WHERE { GRAPH :W1 { ?s :b :y } }", reference, 2);
	}

	/**
	 * An explicit refutation in a branch not named by the query must be included in the slice of the control.
	 *
	 * <p>Fixture: The Guernica data plus an explicit refutation.
	 * Oracle: BAD equal to the complete reference.
	 * Requirement: R11. Needs contextual conflicts and a slicing switch, which the public interface does not
	 * give (a gap is reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO, SR, SO })
	void P07_refutationInAnUnnamedBranch(Profile profile) {
		Harness h = Harness.fresh(profile).load(Fixtures.readFixture("guernica.trig") + GOV
			+ t(":Curator :refutes :refuted") + t(":refutes a dec:delusionalPredicate") + world(":refuted", t(":Picasso :painted :Guernica")));
		Set<String> reference = PlanObservations.conflicts("R", ":brunoView");
		PlanObservations.useSlicing(true);
		assertEquals(reference, PlanObservations.conflicts("R", ":brunoView"), "same BAD as the complete reference");
	}

	/**
	 * After a partial query the export is complete or declares its incompleteness: a partial cache is never
	 * the complete dataset.
	 *
	 * <p>Fixture: 30 independent worlds, one queried with slicing.
	 * Oracle: The export names the last world; the completeness state is complete.
	 * Requirement: R04,R11. Needs a slicing switch, an export and a completeness state, which the public
	 * interface does not give (a gap is reported as not observable). Where it fails, the reason is listed in
	 * {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO, SR, SO })
	void P08_partialQueryThenExport(Profile profile) {
		Harness h = Harness.fresh(profile).load(independentWorlds(30));
		PlanObservations.useSlicing(true);
		h.rows("SELECT ?o WHERE { GRAPH :G0 { :item :p ?o } }");
		String export = PlanObservations.export();
		assertEquals(true, export.contains(":G29"), "the export is complete after a partial query");
		assertEquals("complete", PlanObservations.completeness(), "a partial cache is never presented as the complete dataset");
	}

	/**
	 * A shared-schema change after a hot query on 100 worlds updates all and only the dependent results.
	 *
	 * <p>Fixture: 100 worlds under a shared {@code p subPropertyOf t}; the link deleted.
	 * Oracle: 100 results before, none after (public); also with slicing.
	 * Requirement: R11. Needs a slicing switch, which the public interface does not give (a gap is reported as
	 * not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO, SR, SO })
	void P09_sharedSchemaChange(Profile profile) {
		StringBuilder trig = new StringBuilder(GOV + t(":schema a dec:sharedWorld") + world(":schema", t(":p rdfs:subPropertyOf :t")));
		for (int i = 0; i < 100; i++) {
			trig.append(t(":Actor" + i + " :believes :G" + i)).append(world(":G" + i, t(P)));
		}
		Harness h = Harness.fresh(profile).load(trig.toString());
		assertEquals(100, h.rows("SELECT ?g WHERE { GRAPH ?g { :item :t :v } }").size(), "warm query: t in every world");
		h.update("DELETE DATA { GRAPH :schema { :p rdfs:subPropertyOf :t } }");
		assertEquals(0, h.rows("SELECT ?g WHERE { GRAPH ?g { :item :t :v } }").size(), "all and only the dependent results are updated");
		PlanObservations.useSlicing(true);
		assertEquals(0, h.rows("SELECT ?g WHERE { GRAPH ?g { :item :t :v } }").size(), "slicing keeps no fact from the previous schema version");
	}

	/**
	 * An unanalyzable dependency falls back to the complete evaluation, with the reason visible.
	 *
	 * <p>Fixture: Ten independent worlds, slicing requested.
	 * Oracle: Completeness state names the fallback.
	 * Requirement: R11. Needs a slicing switch and a completeness state, which the public interface does not
	 * give (a gap is reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO, SR, SO })
	void P10_fallbackToTheCompleteEvaluation(Profile profile) {
		Harness h = Harness.fresh(profile).load(independentWorlds(10));
		PlanObservations.useSlicing(true);
		assertEquals("complete-evaluation", PlanObservations.completeness(), "an unanalyzable dependency falls back to the complete evaluation, with the reason visible");
	}
}
