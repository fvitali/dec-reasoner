/*
 * SPDX-License-Identifier: MIT
 * BaseReasonerBatteryTest.java - the remaining inference-dependent cases: backends and RDFS (V), closedFor (C), updates (U), acquisition (A) and regressions (REG), run with each of the five base reasoners selected through dec:baseReasoner.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.P;
import static org.w3id.conjectures.batteria.Data.Q;
import static org.w3id.conjectures.batteria.Data.T;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Set;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.w3id.conjectures.batteria.BaseReasoner.EachReasoner;

/**
 * The remaining inference-dependent cases: backends and RDFS (V), closedFor (C), updates (U), acquisition (A) and regressions (REG). The cases of the other areas are in
 * {@link BaseReasonerNestingTest}, {@link BaseReasonerCounterpartsTest}, {@link BaseReasonerDeletionTest} and
 * {@link BaseReasonerSelectionTest}; why the cases are
 * rewritten and which of them run only their observable part is in {@code docs/materiale/test/ragionatori-2026-11-26.md}.
 * Failures are listed in {@code ragionatori-attesi.tsv} ({@link BaseReasonerOutcome}).
 */
@Tag("ragionatori")
@ExtendWith(BaseReasonerOutcome.class)
class BaseReasonerBatteryTest {
	/** Picasso painted Guernica. */
	private static final String PAINTED = ":Picasso :painted :Guernica";
	/** The statements of REG02 and REG04, both expected after the second insert. */
	private static final Set<String> BOTH = Set.of("?s=urn:example:a ?o=urn:example:b", "?s=urn:example:c ?o=urn:example:d");

	/**
	 * RDFS is local unless the schema is shared (observable part of V05, complete): local F2 gives p, q, t in the
	 * belief and none in R; F2 in R does not reach the belief; F2 in a shared world does.
	 *
	 * <p>Requirement: R09.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void V05_rdfsLocalVersusGlobal(BaseReasoner reasoner) {
		Harness local = reasoner.fresh().load(GOV + t(":Alice :believes :G") + world(":G", t(P), Data.f2()));
		for (String triple : new String[] { P, Q, T }) {
			local.expectWorld(":G", triple, true).expectRoot(triple, false);
		}
		Harness external = reasoner.fresh().load(GOV + Data.f2() + t(":Alice :believes :G") + world(":G", t(P)));
		external.expectWorld(":G", P, true).expectWorld(":G", Q, false).expectWorld(":G", T, false);
		Harness shared = reasoner.fresh().load(GOV + t(":schema a dec:sharedWorld") + world(":schema", Data.f2())
			+ t(":Alice :believes :G") + world(":G", t(P)));
		shared.expectWorld(":G", Q, true).expectWorld(":G", T, true);
	}

	/**
	 * OWL disjointness (observable part of V06: the consistency state has no public form): the triples stay visible
	 * in the world with every reasoner, including those that detect the inconsistency.
	 *
	 * <p>Requirement: R09.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void V06_inconsistentWorldKeepsItsTriples(BaseReasoner reasoner) {
		Harness h = reasoner.fresh().load(GOV + t(":Alice :believes :G") + world(":G", t(":A owl:disjointWith :B"), t(":x a :A"), t(":x a :B")));
		h.expectWorld(":G", ":x a :A", true).expectWorld(":G", ":x a :B", true);
	}

	/**
	 * The Guernica scenario (observable part of V02: the origin of a statement has no public form): Picasso painted
	 * Guernica in R through Alice, Vasari's attribution is not in R, Bruno's belief is intact and not delusional.
	 *
	 * <p>Requirement: R06,R08,R09.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void V02_guernicaNestingIsCorrect(BaseReasoner reasoner) {
		Harness h = reasoner.fresh().load(Fixtures.readFixture("guernica.trig"));
		h.expectRoot(PAINTED, true).expectRoot(":Zervos :wrote :p", true).expectRoot(":Vasari :wrote :p", false);
		String bruno = h.citedIn(":brunoView", ":Vasari :wrote");
		String alice = h.citedIn(":aliceView", ":Zervos :wrote");
		assertEquals(alice, bruno, "the content cited in two different worlds with the same type and nothing received is one world (decision of 2026-11-29)");
		assertEquals("urn:example:p", bruno, "and it holds what the graph holds by itself, so no counterpart exists");
		h.expectWorld("<" + bruno + ">", PAINTED, true).expectWorld(":brunoView", PAINTED, true);
		h.expectRoot(":brunoView a dec:delusionalWorld", false);
	}

	/**
	 * closedFor does not report a disagreement between two worlds holding identical values (C01, complete).
	 *
	 * <p>Requirement: R09.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void C01_identicalValuesDoNotDisagree(BaseReasoner reasoner) {
		assertAgreement(twoWorlds(reasoner, "rdf:subject dec:closedFor :value", t(":item :value :a"), t(":item :value :a")));
	}

	/**
	 * closedFor reports a disagreement between two worlds holding distinct values (C02, complete).
	 *
	 * <p>Requirement: R09.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void C02_distinctValuesDisagree(BaseReasoner reasoner) {
		assertDisagreement(twoWorlds(reasoner, "rdf:subject dec:closedFor :value", t(":item :value :a"), t(":item :value :b")));
	}

	/**
	 * Identity in the reality makes two values agree (legacy part of C03; the part with counterparts depends on the open
	 * decision D01 and is not run).
	 *
	 * <p>Requirement: R09.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void C03_identityInRealityMakesValuesAgree(BaseReasoner reasoner) {
		assertAgreement(twoWorlds(reasoner, "rdf:subject dec:closedFor :value", t(":item :value :a"), t(":item :value :b")).load(t(":a owl:sameAs :b")));
	}

	/**
	 * closedFor compares sets of values: equal sets agree; after one value is removed from one world they disagree
	 * (C04, complete).
	 *
	 * <p>Requirement: R09.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void C04_setDifferenceIsDetected(BaseReasoner reasoner) {
		Harness h = twoWorlds(reasoner, "rdf:subject dec:closedFor :value", t(":item :value :a") + t(":item :value :b"),
			t(":item :value :a") + t(":item :value :b"));
		assertAgreement(h);
		h.update("DELETE DATA { GRAPH :G2 { :item :value :b } }");
		assertDisagreement(h);
	}

	/**
	 * closedFor is symmetric in direction (C05, complete).
	 *
	 * <p>Requirement: R09.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void C05_objectDirectionIsSymmetric(BaseReasoner reasoner) {
		assertAgreement(twoWorlds(reasoner, "rdf:object dec:closedFor :value", t(":a :value :item"), t(":a :value :item")));
		assertDisagreement(twoWorlds(reasoner, "rdf:object dec:closedFor :value", t(":a :value :item"), t(":b :value :item")));
	}

	/**
	 * Deleting the support of an RDFS consequence deletes the consequences too (U01, complete).
	 *
	 * <p>Requirement: R07,R10.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void U01_deletingTheSupportDeletesTheConsequences(BaseReasoner reasoner) {
		Harness h = reasoner.fresh().load(t(P) + Data.f2());
		h.expectRoot(T, true).expectRoot(Q, true);
		h.remove(t(P));
		h.expectRoot(T, false).expectRoot(Q, false);
	}

	/**
	 * Updating one branch leaves an independent branch with the same content (observable part of U03: the identity
	 * and the backend calls of an occurrence have no public form).
	 *
	 * <p>Requirement: R07,R10.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void U03_independentBranchIsUntouched(BaseReasoner reasoner) {
		Harness h = reasoner.fresh().load(GOV + t(":A :believes :W1") + t(":B :believes :W2")
			+ world(":W1", t(P), Data.f2()) + world(":W2", t(P), Data.f2()));
		h.expectWorld(":W2", T, true);
		h.update("INSERT DATA { GRAPH :W1 { :item :z :v } }");
		h.expectWorld(":W2", P, true).expectWorld(":W2", Q, true).expectWorld(":W2", T, true);
	}

	/**
	 * With no DEC term in the data the answers are those of a plain Jena dataset (A10, complete).
	 *
	 * <p>Requirement: R10.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void A10_noDecTermsMeansNativeAnswers(BaseReasoner reasoner) {
		String data = t(":a :p :b") + t(":a :q \"x\"") + world(":G1", t(":a :p :c")) + world(":G2", t(":d :p :e"))
			+ t(":r a rdf:Statement") + t(":r rdf:subject :a") + t(":r rdf:predicate :p") + t(":r rdf:object :b")
			+ t(":a :said << :a :p :b >>");
		Harness dec = reasoner.fresh().load(data);
		Harness reference = Harness.nativeReference().load(data);
		assertEquals(reference.vocabularyRows(), dec.vocabularyRows(), "SELECT over the default graph and every named graph");
		for (String ask : new String[] { "ASK { :a :p :b }", "ASK { GRAPH :G1 { :a :p :c } }", "ASK { :a :p :c }" }) {
			assertEquals(reference.ask(ask), dec.ask(ask), ask);
		}
	}

	/**
	 * Insert, query, insert into the default graph: both triples are visible after the second insert (REG02).
	 *
	 * <p>Requirement: R01,R10.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void REG02_insertQueryInsertKeepsBothTriples(BaseReasoner reasoner) {
		Harness h = reasoner.fresh().load(t(":a :p :b"));
		assertEquals(Set.of("?s=urn:example:a ?o=urn:example:b"), h.rows("SELECT ?s ?o WHERE { ?s :p ?o }"), "the first triple after its own insert");
		h.load(t(":c :p :d"));
		assertEquals(BOTH, h.rows("SELECT ?s ?o WHERE { ?s :p ?o }"), "both triples after the second insert");
	}

	/**
	 * Insert, query, insert into the same named world: both triples are visible (REG04).
	 *
	 * <p>Requirement: R01,R10.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void REG04_namedWorldInsertQueryInsertKeepsBothTriples(BaseReasoner reasoner) {
		Harness h = reasoner.fresh().load(world(":g", t(":a :p :b")));
		assertEquals(Set.of("?s=urn:example:a ?o=urn:example:b"), h.rows("SELECT ?s ?o WHERE { GRAPH :g { ?s :p ?o } }"));
		h.load(world(":g", t(":c :p :d")));
		assertEquals(BOTH, h.rows("SELECT ?s ?o WHERE { GRAPH :g { ?s :p ?o } }"));
	}

	/**
	 * With two independent supports, deleting one keeps p in R and deleting the second removes it (observable part of
	 * U02: the origin of a statement has no public form).
	 *
	 * <p>Requirement: R07,R10.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void U02_oneOfTwoSupportsRemains(BaseReasoner reasoner) {
		Harness h = reasoner.fresh().load(GOV + t(":A :knows :G1") + t(":B :knows :G2") + world(":G1", t(P)) + world(":G2", t(P)));
		h.expectRoot(P, true);
		h.remove(world(":G1", t(P)));
		h.expectRoot(P, true);
		h.remove(world(":G2", t(P)));
		h.expectRoot(P, false);
	}

	/**
	 * Changing a schema triple used by a world invalidates the cache: t disappears with {@code q subPropertyOf t},
	 * q stays (U04, complete).
	 *
	 * <p>Requirement: R07,R10.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void U04_schemaChangeInvalidatesTheCache(BaseReasoner reasoner) {
		Harness h = reasoner.fresh().load(GOV + t(":A :believes :W") + world(":W", t(P), Data.f2()));
		h.expectWorld(":W", T, true);
		h.remove(world(":W", t(":q rdfs:subPropertyOf :t")));
		h.expectWorld(":W", T, false).expectWorld(":W", Q, true);
	}

	/**
	 * CLEAR ALL after an evaluated dataset leaves nothing behind, and F1 is rebuilt as in a fresh dataset (observable
	 * part of U08: negative commitments have no public form).
	 *
	 * <p>Requirement: R10.
	 *
	 * @param reasoner the reasoner under test
	 */
	@EachReasoner
	void U08_clearAllLeavesNothingBehind(BaseReasoner reasoner) {
		Set<String> reference = reasoner.fresh().loadFixture("F1.trig").vocabularyRows();
		Harness h = reasoner.fresh().loadFixture("F4.trig").loadFixture("F3.trig");
		h.vocabularyRows();
		h.clearAll();
		assertEquals(Set.of(), h.vocabularyRows(), "no statement left after CLEAR ALL");
		h.loadFixture("F1.trig");
		assertEquals(reference, h.vocabularyRows(), "F1 is rebuilt exactly as in a fresh dataset");
		h.expectRoot(":denied a dec:delusionalWorld", false).expectWorld(":denied", P, false);
	}

	/**
	 * R with the closedFor declaration and two independent doxastic worlds holding the given statements.
	 *
	 * @param reasoner the reasoner of the dataset
	 * @param closedFor the closedFor declaration
	 * @param g1 the statements of the first world
	 * @param g2 the statements of the second world
	 * @return this harness, for chaining
	 */
	private static Harness twoWorlds(BaseReasoner reasoner, String closedFor, String g1, String g2) {
		return reasoner.fresh().load(GOV + t(closedFor) + t(":X :believes :G1") + t(":Y :believes :G2") + world(":G1", g1) + world(":G2", g2));
	}

	/**
	 * Asserts that G1 and G2 do not disagree, in either direction.
	 *
	 * @param h the dataset under test
	 */
	private static void assertAgreement(Harness h) {
		h.expectRoot(":G1 dec:disagreesWith :G2", false).expectRoot(":G2 dec:disagreesWith :G1", false);
	}

	/**
	 * Asserts that G1 and G2 disagree, in both directions.
	 *
	 * @param h the dataset under test
	 */
	private static void assertDisagreement(Harness h) {
		h.expectRoot(":G1 dec:disagreesWith :G2", true).expectRoot(":G2 dec:disagreesWith :G1", true);
	}
}
