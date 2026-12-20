/*
 * SPDX-License-Identifier: MIT
 * AcquisitionBatteryTest.java - cases A01-A11 of the acceptance battery: acquisition and representations.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.P;
import static org.w3id.conjectures.batteria.Data.Q;
import static org.w3id.conjectures.batteria.Data.T;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Profile.I0;
import static org.w3id.conjectures.batteria.Profile.IO;
import static org.w3id.conjectures.batteria.Profile.IR;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Piano_test_DEC.md, section 3. Data goes in and out through SPARQL only (see {@link Harness}). */
@Tag("gruppo-A")
@ExtendWith(ExpectedOutcome.class)
class AcquisitionBatteryTest {

	/**
	 * Insertion alone triggers no evaluation: the domain backend is not called before the first query, and
	 * then q and t (the RDFS closure of p) are available.
	 *
	 * <p>Fixture: p plus F2 (two-step subPropertyOf) loaded together into R.
	 * Oracle: Calls before and after the load must be equal; q and t visible in R after the query.
	 * Requirement: R01. Needs the count of backend calls, which the public interface does not give (a gap is
	 * reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO })
	void A01_deferredAcquisition(Profile profile) {
		Harness h = Harness.fresh(profile);
		long[] callsBefore = new long[1];
		h.soft(() -> callsBefore[0] = PlanObservations.backendCalls());
		h.load(t(P) + Data.f2());
		h.soft(() -> assertEquals(callsBefore[0], PlanObservations.backendCalls(), "no domain-backend call before any query"));
		h.expectRoot(Q, true).expectRoot(T, true);
		h.finish();
	}

	/**
	 * Two triple terms governed by Alice/:believes, with no explicit id, make one world that holds p and q and
	 * leaks nothing into R; the order of insertion does not matter.
	 *
	 * <p>Fixture: GOV, then {@code :Alice :believes << p >>} and {@code :Alice :believes << q >>}, in both orders.
	 * Oracle: COUNT_W grows by one; the world holds exactly p and q; p and q absent from R.
	 * Requirement: R02. Needs the count of worlds and the content of a contextual occurrence, which the public
	 * interface does not give (a gap is reported as not observable). Where it fails, the reason is listed in
	 * {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void A02_worldIdentityWithoutExplicitId(Profile profile) {
		for (boolean reversed : new boolean[] { false, true }) {
			Harness h = Harness.fresh(profile).load(GOV);
			int[] before = new int[1];
			h.soft(() -> before[0] = PlanObservations.countWorlds());
			String believesP = t(":Alice :believes << " + P + " >>");
			String believesQ = t(":Alice :believes << " + Q + " >>");
			h.load(reversed ? believesQ : believesP).load(reversed ? believesP : believesQ);
			h.expectRoot(P, false).expectRoot(Q, false);
			h.soft(() -> assertEquals(before[0] + 1, PlanObservations.countWorlds(), "COUNT_W grows by one (reversed=" + reversed + ")"));
			h.soft(() -> assertEquals(Set.of(P, Q), PlanObservations.contentOf("R", ":Alice", ":believes"), "the world holds p and q"));
			h.finish();
		}
	}

	/**
	 * Two actors with the same predicate get two distinct worlds with no contamination between their contents.
	 *
	 * <p>Fixture: {@code :Alice :believes << p >>} and {@code :Bruno :believes << q >>}.
	 * Oracle: Alice's world holds only p, Bruno's only q, the two worlds differ; p and q absent from R.
	 * Requirement: R02. Needs the content and identity of contextual occurrences, which the public interface
	 * does not give (a gap is reported as not observable). Where it fails, the reason is listed in {@code
	 * attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void A03_distinctActorsDistinctWorlds(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV);
		h.load(t(":Alice :believes << " + P + " >>") + t(":Bruno :believes << " + Q + " >>"));
		h.expectRoot(P, false).expectRoot(Q, false);
		h.soft(() -> assertEquals(Set.of(P), PlanObservations.contentOf("R", ":Alice", ":believes"), "Alice's world holds only p"));
		h.soft(() -> assertEquals(Set.of(Q), PlanObservations.contentOf("R", ":Bruno", ":believes"), "Bruno's world holds only q"));
		h.soft(() -> assertFalse(PlanObservations.worldOf("R", ":Alice", ":believes").equals(PlanObservations.worldOf("R", ":Bruno", ":believes")),
			"two distinct worlds"));
		h.finish();
	}

	/**
	 * The same actor with two predicates (believes, supposes) gets two worlds: the conjectural one receives
	 * its relative reality, the doxastic one does not.
	 *
	 * <p>Fixture: t in R, Alice believes {@code << p >>} and supposes {@code << q >>}.
	 * Oracle: The doxastic world holds p only; the conjectural one holds q and t; p and q absent from R.
	 * Requirement: R02. Needs the content of contextual occurrences, which the public interface does not give
	 * (a gap is reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void A04_sameActorDistinctPredicates(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV).load(t(T));
		h.load(t(":Alice :believes << " + P + " >>") + t(":Alice :supposes << " + Q + " >>"));
		h.expectRoot(P, false).expectRoot(Q, false).expectRoot(T, true);
		h.soft(() -> assertEquals(Set.of(P), PlanObservations.contentOf("R", ":Alice", ":believes"), "the doxastic world does not receive R"));
		h.soft(() -> assertEquals(Set.of(Q, T), PlanObservations.contentOf("R", ":Alice", ":supposes"), "the conjectural world holds q and its relative reality t"));
		h.finish();
	}

	/**
	 * Two explicit named graphs governed by the same pair (Alice, believes) stay two named occurrences, not
	 * one aggregated anonymous graph, and their source ids survive an export.
	 *
	 * <p>Fixture: {@code :Alice :believes :G1, :G2} with G1={p}, G2={q}.
	 * Oracle: Each graph holds only its own triple (public); COUNT_W is 2 and the export names both graphs.
	 * Requirement: R02. Needs the count of worlds and a DEC-aware export, which the public interface does not
	 * give (a gap is reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void A05_explicitNamedGraphsStayDistinct(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV);
		h.load(t(":Alice :believes :G1") + t(":Alice :believes :G2") + Data.world(":G1", t(P)) + Data.world(":G2", t(Q)));
		h.expectWorld(":G1", P, true).expectWorld(":G1", Q, false).expectWorld(":G2", Q, true).expectWorld(":G2", P, false);
		h.soft(() -> assertEquals(2, PlanObservations.countWorlds(), "two named occurrences, not one aggregated anonymous graph"));
		h.soft(() -> assertEquals(true, PlanObservations.export().contains(":G1") && PlanObservations.export().contains(":G2"), "source ids preserved in export"));
		h.finish();
	}

	/**
	 * A classic reification built in two steps: while incomplete it is observable as such and p is not
	 * invented; once complete it is one world with p, no duplicates.
	 *
	 * <p>Fixture: {@code :r a rdf:Statement} with subject and predicate, then object and {@code :Alice :believes :r}.
	 * Oracle: p never in R; reification state incomplete then complete; the world holds exactly p.
	 * Requirement: R01,R04. Needs the reification state and the content of a contextual occurrence, which the
	 * public interface does not give (a gap is reported as not observable). Where it fails, the reason is
	 * listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void A06_incompleteReificationIsNotInvented(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV);
		h.load(t(":r a rdf:Statement") + t(":r rdf:subject :item") + t(":r rdf:predicate :p"));
		h.expectRoot(P, false);
		h.soft(() -> assertEquals("incomplete", PlanObservations.reificationState(":r"), "incomplete structure is observable"));
		h.load(t(":r rdf:object :v") + t(":Alice :believes :r"));
		h.expectRoot(P, false);
		h.soft(() -> assertEquals("complete", PlanObservations.reificationState(":r"), "complete structure after the object arrived"));
		h.soft(() -> assertEquals(Set.of(P), PlanObservations.contentOf("R", ":Alice", ":believes"), "one complete world with p, no duplicates"));
		h.finish();
	}

	/**
	 * The three encodings of F1 of case A07.
	 *
	 * @param encoding the encoding name
	 * @return the resulting text
	 */
	private static String encodedF1(String encoding) {
		return switch (encoding) {
			case "named-graph" -> Fixtures.readFixture("F1.trig");
			case "reification" -> GOV + t(":Alice :believes :r1") + t(":r1 a rdf:Statement") + t(":r1 rdf:subject :Bruno")
				+ t(":r1 rdf:predicate :knows") + t(":r1 rdf:object :r2") + t(":r2 a rdf:Statement")
				+ t(":r2 rdf:subject :item") + t(":r2 rdf:predicate :p") + t(":r2 rdf:object :v");
			default -> GOV + t(":Alice :believes << :Bruno :knows << " + P + " >> >>");
		};
	}

	/**
	 * The same commitments (F1) written as named graphs, as nested classic reification and as nested triple
	 * terms give the same projection, and an export then reimport keeps the outcomes.
	 *
	 * <p>Fixture: F1 in the three encodings of {@code encodedF1}.
	 * Oracle: p absent from R in each; the content of Alice's world equal across encodings; export-reimport
	 * equal to the original.
	 * Requirement: R04. Needs the content of a contextual occurrence and a DEC-aware export, which the public
	 * interface does not give (a gap is reported as not observable). Where it fails, the reason is listed in
	 * {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO })
	void A07_sameCommitmentsInThreeEncodings(Profile profile) {
		List<Set<String>> projections = new ArrayList<>();
		List<Harness> harnesses = new ArrayList<>();
		for (String encoding : new String[] { "named-graph", "reification", "triple-terms" }) {
			Harness h = Harness.fresh(profile).load(encodedF1(encoding));
			h.expectRoot(P, false);
			h.soft(() -> projections.add(PlanObservations.contentOf("R", ":Alice", ":believes")));
			harnesses.add(h);
		}
		if (projections.size() == 3) {
			assertEquals(projections.get(0), projections.get(1), "named graph and reification give the same POS");
			assertEquals(projections.get(0), projections.get(2), "named graph and triple terms give the same POS");
		}
		for (Harness h : harnesses) {
			h.soft(() -> {
				Harness again = Harness.fresh(profile).load(PlanObservations.export());
				assertEquals(h.vocabularyRows(), again.vocabularyRows(), "round trip then reimport keeps the outcomes");
			});
			h.finish();
		}
	}

	/**
	 * RDF 1.2 syntax: {@code <<( s p o )>>} after a governing predicate and {@code rdf:reifies} with a reifier are really
	 * parsed, the quoted content is recovered and nothing is asserted in R.
	 *
	 * <p>Fixture: {@code :Alice :believes <<( p )>>}, and {@code :claim rdf:reifies <<( p )>>} attributed to Alice.
	 * Oracle: The load must parse (a string recognized as text is not enough); p absent from R; the content
	 * recovered.
	 * Requirement: R04,R10. Needs RDF 1.2 parsing by the Jena version in use. Where it fails, the reason is
	 * listed in {@code attesi.tsv}.
	 */
	@Test
	void A08_rdf12TripleTermsAndReifiers() {
		Harness h = Harness.fresh(IR);
		h.load(t(":Alice :believes <<( " + P + " )>>"));
		h.expectRoot(P, false);
		Harness reifier = Harness.fresh(IR).load(GOV);
		reifier.load(t(":claim rdf:reifies <<( " + P + " )>>") + t(":Alice :believes :claim"));
		reifier.expectRoot(P, false);
		reifier.soft(() -> assertEquals(Set.of(P), PlanObservations.contentOf("R", ":Alice", ":believes"), "the quoted content is recovered"));
		reifier.finish();
	}

	/**
	 * Blank nodes of two imported documents are not merged, and re-importing the same snapshot adds no graph
	 * and no world.
	 *
	 * <p>Fixture: Two documents each with {@code _:x :p :v} in its own world, then the first again.
	 * Oracle: Two distinct blank nodes (public); the set of graphs unchanged after the reimport; COUNT_W
	 * unchanged; a non-empty export.
	 * Requirement: R02,R04. Needs the count of worlds and a DEC-aware export, which the public interface does
	 * not give (a gap is reported as not observable). Where it fails, the reason is listed in {@code
	 * attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0 })
	void A09_blankNodesPerDocument(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV);
		String documentA = t(":Alice :believes :GA") + Data.world(":GA", t("_:x :p :v"));
		String documentB = t(":Bruno :believes :GB") + Data.world(":GB", t("_:x :p :v"));
		h.load(documentA).load(documentB);
		assertEquals(2, h.rows("SELECT DISTINCT ?x WHERE { GRAPH ?g { ?x :p :v } }").size(),
			"blank nodes of distinct documents are not merged");
		Set<String> graphsBefore = h.rows("SELECT DISTINCT ?g WHERE { GRAPH ?g { ?s ?p ?o } }");
		int[] worlds = new int[1];
		h.soft(() -> worlds[0] = PlanObservations.countWorlds());
		h.load(documentA);
		assertEquals(graphsBefore, h.rows("SELECT DISTINCT ?g WHERE { GRAPH ?g { ?s ?p ?o } }"),
			"re-importing the same snapshot adds no graph");
		h.soft(() -> assertEquals(worlds[0], PlanObservations.countWorlds(), "re-importing the same snapshot adds no world"));
		h.soft(() -> assertFalse(PlanObservations.export().isEmpty(), "export isomorphic to the data, with source attributions"));
		h.finish();
	}

	/**
	 * A dataset with no DEC terms (default graph, two named graphs, a complete reification, a triple term)
	 * answers SELECT, ASK and CONSTRUCT as plain Jena does.
	 *
	 * <p>Fixture: The data of the method, loaded in the DEC dataset and in {@code Harness.nativeReference()}.
	 * Oracle: Differential: identical binding sets for the vocabulary rows, the ASK queries and the CONSTRUCT.
	 * Requirement: R10. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void A10_noDecTermsMeansNativeAnswers(Profile profile) {
		String data = t(":a :p :b") + t(":a :q \"x\"") + Data.world(":G1", t(":a :p :c")) + Data.world(":G2", t(":d :p :e"))
			+ t(":r a rdf:Statement") + t(":r rdf:subject :a") + t(":r rdf:predicate :p") + t(":r rdf:object :b")
			+ t(":a :said << :a :p :b >>");
		Harness dec = Harness.fresh(profile).load(data);
		Harness reference = Harness.nativeReference().load(data);
		assertEquals(reference.vocabularyRows(), dec.vocabularyRows(), "SELECT over the default graph and every named graph");
		for (String ask : new String[] { "ASK { :a :p :b }", "ASK { GRAPH :G1 { :a :p :c } }", "ASK { :a :p :c }" }) {
			assertEquals(reference.ask(ask), dec.ask(ask), ask);
		}
		String construct = "CONSTRUCT { ?s ?p ?o } WHERE { ?s ?p ?o FILTER (STRSTARTS(STR(?p), \"urn:example:\")) }";
		assertEquals(reference.construct(construct), dec.construct(construct), "CONSTRUCT over the root view");
	}

	/**
	 * Loads the blocks, each one {@code times} times, one INSERT per block, in the given order.
	 *
	 * @param profile the profile of the dataset
	 * @param blocks SPARQL data blocks as produced by {@code quadBlocks}
	 * @param times how many times each block is inserted
	 * @return this harness, for chaining
	 */
	private static Harness loadedOneByOne(Profile profile, List<String> blocks, int times) {
		Harness h = Harness.fresh(profile);
		for (int round = 0; round < times; round++) {
			blocks.forEach(block -> h.insertBlocks(List.of(block)));
		}
		return h;
	}

	/**
	 * Order and repetition of the insertions do not matter: F1 plus two triple terms, in 20 deterministic
	 * permutations and each triple inserted three times, give the same answers and the same worlds.
	 *
	 * <p>Fixture: F1 and Carol's two triple terms, split in single-quad INSERTs.
	 * Oracle: Vocabulary rows equal to the reference run for every permutation; COUNT_W equal.
	 * Requirement: R10. Needs the count of worlds, which the public interface does not give (a gap is reported
	 * as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void A11_orderAndRepetitionDoNotMatter(Profile profile) {
		List<String> blocks = Fixtures.quadBlocks(Fixtures.readFixture("F1.trig")
			+ t(":Carol :believes << " + P + " >>") + t(":Carol :believes << " + Q + " >>"));
		Harness reference = loadedOneByOne(profile, blocks, 1);
		Set<String> expected = reference.vocabularyRows();
		int[] worlds = new int[1];
		reference.soft(() -> worlds[0] = PlanObservations.countWorlds());
		for (int i = 0; i < 20; i++) {
			final int permutation = i;
			List<String> shuffled = new ArrayList<>(blocks);
			Collections.shuffle(shuffled, new Random(20261125L + permutation));
			Harness h = loadedOneByOne(profile, shuffled, 3);
			assertEquals(expected, h.vocabularyRows(), "permutation " + permutation + " loaded three times");
			h.soft(() -> assertEquals(worlds[0], PlanObservations.countWorlds(), "same number of worlds, permutation " + permutation));
			reference.soft(h::finish);
		}
		reference.finish();
	}
}
