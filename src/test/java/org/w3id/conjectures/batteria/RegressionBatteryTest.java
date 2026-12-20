/*
 * SPDX-License-Identifier: MIT
 * RegressionBatteryTest.java - regression cases found after the plan was written (outside the 76 cases of the plan).
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Profile.I0;
import static org.w3id.conjectures.batteria.Profile.IO;
import static org.w3id.conjectures.batteria.Profile.IR;

import java.util.Set;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Codes {@code REGnn}, listed in {@code regressioni.tsv}. REG01-REG04 come from probe P10 of
 * reasoner/MAPPA-PAPER.md: after two successive inserts into the default graph the first triple is gone.
 * The loss shows only when a query evaluates the dataset between the two inserts (REG02); without that query
 * (REG01) or in a named world (REG03, REG04) it does not, and those cases are passing controls.
 */
@Tag("gruppo-REG")
@ExtendWith(ExpectedOutcome.class)
class RegressionBatteryTest {
	/** The two statements both expected after the second insert. */
	private static final Set<String> BOTH = Set.of("?s=urn:example:a ?o=urn:example:b", "?s=urn:example:c ?o=urn:example:d");
	/** Lists the subject and object of every {@code :p} statement. */
	private static final String QUERY = "SELECT ?s ?o WHERE { ?s :p ?o }";

	/**
	 * Two INSERT DATA into the default graph with no query between them: both triples must be visible.
	 *
	 * Requirement: R01, R10. Control: passes, because evaluation happens only once.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void REG01_twoSuccessiveInsertsKeepBothTriples(Profile profile) {
		Harness h = Harness.fresh(profile).load(t(":a :p :b")).load(t(":c :p :d"));
		assertEquals(BOTH, h.rows(QUERY), "both triples are visible after two separate INSERT DATA");
	}

	/**
	 * Insert, query, insert into the default graph: both triples must be visible after the second insert. This is the reproducer of probe P10 of MAPPA-PAPER.md: the query between the inserts is what exposes the defect.
	 *
	 * Requirement: R01, R10. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void REG02_insertQueryInsertKeepsBothTriples(Profile profile) {
		Harness h = Harness.fresh(profile).load(t(":a :p :b"));
		assertEquals(Set.of("?s=urn:example:a ?o=urn:example:b"), h.rows(QUERY), "the first triple is visible after its own insert");
		h.load(t(":c :p :d"));
		assertEquals(BOTH, h.rows(QUERY), "both triples are visible after the second insert");
	}

	/**
	 * Two INSERT DATA into the same named world with no query between them: both triples must be visible. Control.
	 *
	 * Requirement: R01, R10.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void REG03_twoSuccessiveInsertsIntoANamedWorld(Profile profile) {
		Harness h = Harness.fresh(profile).load(world(":g", t(":a :p :b"))).load(world(":g", t(":c :p :d")));
		assertEquals(BOTH, h.rows("SELECT ?s ?o WHERE { GRAPH :g { ?s :p ?o } }"), "both triples are visible in the named world");
	}

	/**
	 * Insert, query, insert into the same named world: both triples must be visible. Control, to show that the loss concerns the default graph.
	 *
	 * Requirement: R01, R10.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void REG04_namedWorldInsertQueryInsertKeepsBothTriples(Profile profile) {
		Harness h = Harness.fresh(profile).load(world(":g", t(":a :p :b")));
		assertEquals(Set.of("?s=urn:example:a ?o=urn:example:b"), h.rows("SELECT ?s ?o WHERE { GRAPH :g { ?s :p ?o } }"), "the first triple is visible after its own insert");
		h.load(world(":g", t(":c :p :d")));
		assertEquals(BOTH, h.rows("SELECT ?s ?o WHERE { GRAPH :g { ?s :p ?o } }"), "both triples are visible in the named world after the second insert");
	}
}
