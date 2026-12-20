/*
 * SPDX-License-Identifier: MIT
 * UpdatesBatteryTest.java - cases U01-U09 of the acceptance battery: updates, queries and snapshots.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.CP;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.P;
import static org.w3id.conjectures.batteria.Data.Q;
import static org.w3id.conjectures.batteria.Data.T;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Profile.I0;
import static org.w3id.conjectures.batteria.Profile.IO;
import static org.w3id.conjectures.batteria.Profile.IR;
import static org.w3id.conjectures.batteria.Profile.SO;
import static org.w3id.conjectures.batteria.Profile.SR;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.ArrayList;

import org.apache.jena.query.ReadWrite;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

/** Piano_test_DEC.md, section 9. */
@Tag("gruppo-U")
@ExtendWith(ExpectedOutcome.class)
class UpdatesBatteryTest {

	/**
	 * Deleting the support of an RDFS consequence deletes the consequences too, including the intermediate
	 * ones.
	 *
	 * <p>Fixture: p plus F2 in R; delete p.
	 * Oracle: t and q present before, absent after (public).
	 * Requirement: R07,R10. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO })
	void U01_deletingTheSupportDeletesTheConsequences(Profile profile) {
		Harness h = Harness.fresh(profile).load(t(P) + Data.f2());
		h.expectRoot(T, true).expectRoot(Q, true);
		h.remove(t(P));
		h.expectRoot(T, false).expectRoot(Q, false);
	}

	/**
	 * With two independent supports, deleting one keeps the consequence and its origin loses only that
	 * support; deleting the second removes it.
	 *
	 * <p>Fixture: Two epistemic worlds each holding p.
	 * Oracle: p in R after the first removal and absent after the second (public); ORIGIN lists only the
	 * remaining support.
	 * Requirement: R07,R10. Needs the supports of a statement, which the public interface does not give (a gap
	 * is reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO })
	void U02_oneOfTwoSupportsRemains(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":A :knows :G1") + t(":B :knows :G2") + world(":G1", t(P)) + world(":G2", t(P)));
		h.expectRoot(P, true);
		h.remove(world(":G1", t(P)));
		h.expectRoot(P, true);
		h.soft(() -> {
			Set<String> supports = PlanObservations.origin("R", P);
			assertTrue(supports.contains(":G2") && !supports.contains(":G1"), "ORIGIN loses only the deleted support");
		});
		h.remove(world(":G2", t(P)));
		h.expectRoot(P, false);
		h.finish();
	}

	/**
	 * Updating one branch leaves an independent branch untouched: same content, same id, no new backend call
	 * for it.
	 *
	 * <p>Fixture: Two doxastic worlds each with p and F2.
	 * Oracle: The second branch keeps p, q, t (public); its id and its backend calls unchanged.
	 * Requirement: R07,R10. Needs the identity and backend calls of an occurrence, which the public interface
	 * does not give (a gap is reported as not observable). Where it fails, the reason is listed in {@code
	 * attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO })
	void U03_independentBranchIsUntouched(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":A :believes :W1") + t(":B :believes :W2")
			+ world(":W1", t(P), Data.f2()) + world(":W2", t(P), Data.f2()));
		h.expectWorld(":W2", T, true);
		h.soft(() -> {
			String idBefore = PlanObservations.worldId("R", ":B", ":believes");
			long callsBefore = PlanObservations.backendCallsFor(":W2");
			h.update("INSERT DATA { GRAPH :W1 { :item :z :v } }");
			h.expectWorld(":W1", ":item :z :v", true);
			assertEquals(idBefore, PlanObservations.worldId("R", ":B", ":believes"), "the second branch keeps its id");
			assertEquals(callsBefore, PlanObservations.backendCallsFor(":W2"), "no new backend call for the branch proved independent");
		});
		h.update("INSERT DATA { GRAPH :W1 { :item :z :v } }");
		h.expectWorld(":W2", P, true).expectWorld(":W2", Q, true).expectWorld(":W2", T, true);
		h.finish();
	}

	/**
	 * Changing a schema triple used by a world invalidates the cache: the answers follow without any change to
	 * the domain triples.
	 *
	 * <p>Fixture: Doxastic world W with p and F2; delete {@code q subPropertyOf t}.
	 * Oracle: t present then absent, q still present (public).
	 * Requirement: R07,R10. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO })
	void U04_schemaChangeInvalidatesTheCache(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":A :believes :W") + world(":W", t(P), Data.f2()));
		h.expectWorld(":W", T, true);
		h.remove(world(":W", t(":q rdfs:subPropertyOf :t")));
		h.expectWorld(":W", T, false).expectWorld(":W", Q, true);
	}

	/**
	 * Removing or changing the chronological shape of V01 removes the conflict it produced, keeping any
	 * distinct explicit delusion.
	 *
	 * <p>Fixture: The Guernica data, with the flat chronology shape (F5-union.ttl) in the configuration.
	 * Oracle: With the shape brunoView is delusional (public). The shapes are read when the dataset opens
	 * ({@code dec:shapesFile}), so removing or changing them at run time has no public form: the case ends
	 * not observable at that step. A distinct explicit delusion is not an input yet (fifth epoch).
	 * Requirement: R07,R10. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ SR })
	void U05_removingTheShapeRemovesTheConflict(Profile profile) {
		Harness h = HarnessFactories.withShapes(profile, Fixtures.readFixture("F5-union.ttl")).load(Fixtures.readFixture("guernica.trig"));
		h.expectRoot(":Picasso :painted :Guernica", true).expectRoot(":brunoView a dec:delusionalWorld", true);
		throw new NotObservable("change of the shapes at run time", "the shapes are a parameter read when the dataset opens: no public way to remove or change them while it runs");
	}

	/**
	 * The K01 outcomes, reused by U06: no cross substitution in the belief, identity kept in R.
	 *
	 * @param h the dataset under test
	 */
	private static void assertK01(Harness h) {
		h.expectWorld(":loisView", ":Superman :can :fly", true).expectWorld(":loisView", ":ClarkKent :worksAt :DailyPlanet", true);
		h.expectWorld(":loisView", ":ClarkKent :can :fly", false).expectWorld(":loisView", ":Superman :worksAt :DailyPlanet", false);
		h.expectRoot(":Superman owl:sameAs :ClarkKent", true);
	}

	/**
	 * Changing the counterparts setting invalidates the mappings and closures, records the profile of each
	 * answer, and returns to the first results when switched back.
	 *
	 * <p>Fixture: F3; CP switched off by deleting {@code dec:useCounterparts}, then on again.
	 * Oracle: The K01 outcomes hold at start and at the end (public); each answer carries its profile.
	 * Requirement: R07,R10. Needs the profile recorded with an answer, which the public interface does not
	 * give (a gap is reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IO })
	void U06_changingCounterpartsInvalidatesMappings(Profile profile) {
		Harness h = Harness.fresh(profile).loadFixture("F3.trig");
		assertK01(h);
		h.update("DELETE WHERE { ?x dec:useCounterparts ?v }");
		h.vocabularyRows();
		h.soft(() -> assertTrue(PlanObservations.answerProfile().contains("CP=off"), "the profile of the answer is recorded"));
		h.load(CP);
		assertK01(h);
		h.soft(() -> assertTrue(PlanObservations.answerProfile().contains("CP=on"), "no hybrid results between the two settings"));
		h.finish();
	}

	/**
	 * A query concurrent with a two-triple update sees a consistent version, never half of it; a rollback
	 * keeps the previous version.
	 *
	 * <p>Fixture: {@code :s :v :old; :s :w :old} replaced by {@code new/new} in one write transaction, with a reader
	 * thread.
	 * Oracle: Every row seen is old/old or new/new; after abort the answer is new/new; no reader failure or
	 * blocked thread.
	 * Requirement: R01,R10. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO })
	void U07_queryNeverSeesHalfAnUpdate(Profile profile) {
		Harness h = Harness.fresh(profile).load(t(":s :v :old") + t(":s :w :old"));
		String read = "SELECT ?v ?w WHERE { :s :v ?v ; :w ?w }";
		AtomicBoolean stop = new AtomicBoolean();
		AtomicReference<Throwable> readerFailure = new AtomicReference<>();
		List<String> seen = Collections.synchronizedList(new ArrayList<>());
		Thread reader = new Thread(() -> {
			while (!stop.get()) {
				try {
					seen.addAll(h.rows(read));
				} catch (Throwable e) {
					readerFailure.set(e);
					return;
				}
			}
		});
		reader.setDaemon(true);
		reader.start();
		h.dataset().begin(ReadWrite.WRITE);
		h.update("DELETE DATA { :s :v :old . :s :w :old } ; INSERT DATA { :s :v :new . :s :w :new }");
		sleep(100);
		h.dataset().commit();
		h.dataset().end();
		sleep(100);
		stop.set(true);
		join(reader);
		assertNull(readerFailure.get(), "the concurrent query never failed");
		for (String row : seen) {
			assertTrue(row.equals("?v=urn:example:old ?w=urn:example:old") || row.equals("?v=urn:example:new ?w=urn:example:new"),
				"a query saw half an update: " + row);
		}
		h.dataset().begin(ReadWrite.WRITE);
		h.update("DELETE DATA { :s :v :new . :s :w :new } ; INSERT DATA { :s :v :newer . :s :w :newer }");
		h.dataset().abort();
		h.dataset().end();
		assertEquals(Set.of("?v=urn:example:new ?w=urn:example:new"), h.rows(read), "rollback keeps the previous version and answers");
	}

	/**
	 * Sleeps, turning an interruption into an error.
	 *
	 * @param millis the time to sleep
	 */
	private static void sleep(long millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
	}

	/**
	 * Waits for a thread and asserts that it ended.
	 *
	 * @param thread the thread to wait for
	 */
	private static void join(Thread thread) {
		try {
			thread.join(10_000);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
		assertFalse(thread.isAlive(), "the reader thread is not left blocked");
	}

	/**
	 * CLEAR ALL after an evaluated dataset leaves nothing behind, and reinserting F1 rebuilds exactly what a
	 * fresh dataset gives.
	 *
	 * <p>Fixture: F4 and F3 loaded and evaluated, CLEAR ALL, then F1.
	 * Oracle: Empty after the clear; vocabulary rows equal to a fresh F1; no old delusion or negation.
	 * Requirement: R10. Needs negative commitments, which the public interface does not give (a gap is
	 * reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO, SR, SO })
	void U08_clearAllLeavesNothingBehind(Profile profile) {
		Set<String> reference = Harness.fresh(profile).loadFixture("F1.trig").vocabularyRows();
		Harness h = Harness.fresh(profile).loadFixture("F4.trig").loadFixture("F3.trig");
		h.vocabularyRows();
		h.clearAll();
		assertEquals(Set.of(), h.vocabularyRows(), "no statement left after CLEAR ALL");
		h.loadFixture("F1.trig");
		assertEquals(reference, h.vocabularyRows(), "F1 is rebuilt exactly as in a fresh dataset");
		h.expectRoot(":denied a dec:delusionalWorld", false).expectWorld(":denied", P, false);
		h.soft(() -> assertEquals(Set.of(), PlanObservations.negations("R"), "no old negative commitment"));
		h.finish();
	}

	/**
	 * Removing the local delusion declaration and then changing the container nature keeps negations only
	 * where still supported.
	 *
	 * <p>Fixture: The L09 data, declaration removed.
	 * Oracle: No delusion label for either world (public); NEG(aliceView) empty; the nature change follows
	 * D04, so the case ends blocked.
	 * Requirement: R10. Blocked by (D04 (open decision): the case runs up to the step that depends on it.
	 * Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR })
	void U09_natureChangeFollowsTheDecision(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":Alice :believes :aliceView")
			+ world(":aliceView", t(":denied a dec:delusionalWorld")) + world(":denied", t(P))
			+ t(":Other :believes :positiveBelief") + world(":positiveBelief", t(P)));
		h.remove(world(":aliceView", t(":denied a dec:delusionalWorld")));
		h.expectRoot(":positiveBelief a dec:delusionalWorld", false).expectRoot(":denied a dec:delusionalWorld", false);
		h.soft(() -> assertEquals(Set.of(), PlanObservations.negations(":aliceView"), "the negation disappears with its only support"));
		h.finish();
		throw new BlockedByDecision("D04", "turning the container from epistemic to doxastic follows the nature-change policy of D04, which is not decided");
	}
}
