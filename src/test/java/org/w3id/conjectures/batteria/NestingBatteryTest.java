/*
 * SPDX-License-Identifier: MIT
 * NestingBatteryTest.java - cases N01-N11 of the acceptance battery: nesting and stabilization.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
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

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.Rule;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Piano_test_DEC.md, section 4. N01-N10 run with CP=on; the worlds are explicit named graphs, so a world is
 * observed by its name and, where the plan needs the occurrence (supports, ids), through the adapter.
 */
@Tag("gruppo-N")
@ExtendWith(ExpectedOutcome.class)
class NestingBatteryTest {

	/**
	 * A dataset with CP=on and the governing predicates in R, loaded with the TriG text.
	 *
	 * @param profile the profile of the dataset
	 * @param trig TriG text; the default prefixes are available
	 * @return this harness, for chaining
	 */
	private static Harness nested(Profile profile, String trig) {
		return Harness.fresh(profile).load(CP + GOV + trig);
	}

	/**
	 * The world text of the N07 structure: leaf p, F2 in the middle world, a conjectural world apart.
	 *
	 * @return the resulting text
	 */
	private static String n07Structure() {
		return t(":A1 :knows :Gmid") + t(":C1 :supposes :Gconj")
			+ world(":Gmid", GOV, t(":A2 :knows :Gleaf"), Data.f2())
			+ world(":Gleaf", GOV, t(P)) + world(":Gconj", GOV, t(":s0 :a :b"));
	}

	/**
	 * A doxastic parent of an epistemic child: p reaches the child and the parent but not R, and its origin
	 * names the epistemic child.
	 *
	 * <p>Fixture: B(Alice,Gouter)@R, E(Bruno,Ginner)@Gouter, Ginner={p}; CP on.
	 * Oracle: p in Ginner and Gouter, absent from R (public); ORIGIN(Gouter,p) includes Ginner.
	 * Requirement: R06. Needs the supports of a statement, which the public interface does not give (a gap is
	 * reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO })
	void N01_doxasticParentOfEpistemicChild(Profile profile) {
		Harness h = nested(profile, t(":Alice :believes :Gouter") + world(":Gouter", GOV, t(":Bruno :knows :Ginner"))
			+ world(":Ginner", t(P)));
		h.expectWorld(":Ginner", P, true).expectWorld(":Gouter", P, true).expectRoot(P, false);
		h.soft(() -> assertEquals(true, PlanObservations.origin(":Gouter", P).contains(":Ginner"), "ORIGIN(Gouter,p) includes the epistemic child"));
		h.finish();
	}

	/**
	 * An epistemic parent of an epistemic child: p reaches R through two epistemic links, and the chain is
	 * among its supports.
	 *
	 * <p>Fixture: E(Alice,Gouter)@R, E(Bruno,Ginner)@Gouter, Ginner={p}.
	 * Oracle: p in Ginner, Gouter and R (public); ORIGIN(R,p) includes Ginner.
	 * Requirement: R06. Needs the supports of a statement, which the public interface does not give (a gap is
	 * reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO })
	void N02_epistemicParentReachesReality(Profile profile) {
		Harness h = nested(profile, t(":Alice :knows :Gouter") + world(":Gouter", GOV, t(":Bruno :knows :Ginner"))
			+ world(":Ginner", t(P)));
		h.expectWorld(":Ginner", P, true).expectWorld(":Gouter", P, true).expectRoot(P, true);
		h.soft(() -> assertEquals(true, PlanObservations.origin("R", P).contains(":Ginner"), "the chain of two epistemic links is among the supports"));
		h.finish();
	}

	/**
	 * An epistemic parent of a doxastic child: R may hold the fact of the attribution, but p stays in the
	 * doxastic child and does not rise.
	 *
	 * <p>Fixture: E(Alice,Gouter)@R, B(Bruno,Ginner)@Gouter, Ginner={p}.
	 * Oracle: {@code :Bruno :believes :Ginner} in R; p only in Ginner (all public).
	 * Requirement: R06. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO })
	void N03_doxasticChildDoesNotRise(Profile profile) {
		Harness h = nested(profile, t(":Alice :knows :Gouter") + world(":Gouter", GOV, t(":Bruno :believes :Ginner"))
			+ world(":Ginner", t(P)));
		h.expectRoot(":Bruno :believes :Ginner", true);
		h.expectWorld(":Ginner", P, true).expectWorld(":Gouter", P, false).expectRoot(P, false);
	}

	/**
	 * Cutting one link of a four-world epistemic chain removes the consequences above the cut and leaves no
	 * residue.
	 *
	 * <p>Fixture: R knows W1 knows W2 knows W3 knows W4={p}; then the W2-W3 link turned into believes by an
	 * update.
	 * Oracle: Before: p in W1..W4 and R; after: p only in W3 and W4.
	 * Requirement: R06. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO })
	void N04_cuttingOneLinkRemovesTheConsequences(Profile profile) {
		Harness h = nested(profile, t(":A :knows :W1") + world(":W1", GOV, t(":B :knows :W2"))
			+ world(":W2", GOV, t(":C :knows :W3")) + world(":W3", GOV, t(":D :knows :W4")) + world(":W4", t(P)));
		for (String world : List.of(":W1", ":W2", ":W3", ":W4")) {
			h.expectWorld(world, P, true);
		}
		h.expectRoot(P, true);
		h.update("DELETE DATA { GRAPH :W2 { :C :knows :W3 } } ; INSERT DATA { GRAPH :W2 { :C :believes :W3 } }");
		h.expectWorld(":W4", P, true).expectWorld(":W3", P, true);
		h.expectWorld(":W2", P, false).expectWorld(":W1", P, false).expectRoot(P, false);
	}

	/**
	 * A chain of conjectural worlds accumulates the relative realities: the inner world sees p, q and t, the
	 * outer one p and q, R only p.
	 *
	 * <p>Fixture: R={p}; H(Alice,Gouter)@R, Gouter={q}; H(Bruno,Ginner)@Gouter, Ginner={t}.
	 * Oracle: Presence and absence of p, q, t per world and in R (all public). What Ginner holds as Gouter cites it
	 * is read in its counterpart, reached by the name bound inside Gouter.
	 * Requirement: R06. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO })
	void N05_conjecturalChainAccumulatesRealities(Profile profile) {
		Harness h = nested(profile, t(P) + t(":Alice :supposes :Gouter") + world(":Gouter", GOV, t(Q), t(":Bruno :supposes :Ginner"))
			+ world(":Ginner", GOV, t(T)));
		String ginner = "<" + h.citedIn(":Gouter", ":Bruno :supposes") + ">";
		h.expectWorld(ginner, P, true).expectWorld(ginner, Q, true).expectWorld(ginner, T, true);
		h.expectWorld(":Gouter", P, true).expectWorld(":Gouter", Q, true).expectWorld(":Gouter", T, false);
		h.expectRoot(P, true).expectRoot(Q, false).expectRoot(T, false);
	}

	/**
	 * A doxastic parent blocks the reality for its conjectural child: the child sees the parent's content, not
	 * R.
	 *
	 * <p>Fixture: R={p}; B(Alice,Gouter)@R, Gouter={q}; H(Bruno,Ginner)@Gouter, Ginner={t}.
	 * Oracle: Ginner holds q and t, not p; Gouter lacks p; ORIGIN(Ginner,q) names Gouter.
	 * Requirement: R06. Needs the supports of a statement, which the public interface does not give (a gap is
	 * reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO })
	void N06_doxasticParentBlocksReality(Profile profile) {
		Harness h = nested(profile, t(P) + t(":Alice :believes :Gouter") + world(":Gouter", GOV, t(Q), t(":Bruno :supposes :Ginner"))
			+ world(":Ginner", GOV, t(T)));
		String ginner = "<" + h.citedIn(":Gouter", ":Bruno :supposes") + ">";
		h.expectWorld(ginner, Q, true).expectWorld(ginner, T, true).expectWorld(ginner, P, false);
		h.expectWorld(":Gouter", P, false);
		h.soft(() -> assertEquals(true, PlanObservations.origin(":Ginner", Q).contains(":Gouter"), "the reference of Ginner is Gouter, not R"));
		h.finish();
	}

	/**
	 * Consequences travel up and down: an inference in a middle epistemic world rises to R and descends into a
	 * separate conjectural world, whatever the insertion order.
	 *
	 * <p>Fixture: Leaf p in Gleaf (epistemic in Gmid, epistemic in R); F2 in Gmid; a conjectural world Gconj
	 * under R.
	 * Oracle: t visible in Gconj, Gmid and R, for both insertion orders.
	 * Requirement: R06,R07. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO })
	void N07_consequencesTravelUpAndDown(Profile profile) {
		for (boolean reversed : new boolean[] { false, true }) {
			Harness h = Harness.fresh(profile).load(CP + GOV);
			List<String> blocks = new ArrayList<>(Fixtures.quadBlocks(n07Structure()));
			if (reversed) {
				Collections.reverse(blocks);
			}
			h.insertBlocks(blocks);
			h.expectWorld(":Gconj", T, true);
			h.expectWorld(":Gmid", T, true).expectRoot(T, true);
		}
	}

	/**
	 * A new attribution derived by a test rule is discovered and evaluated in the same version, before the
	 * answer.
	 *
	 * <p>Fixture: N07-like structure with the rule p gives {@code Zed knows Gnew} (forward rule), then p added to
	 * an empty branch.
	 * Oracle: The content of Gnew absent from R before and present after the single update.
	 * Requirement: R05,R07. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR })
	void N08_newWorldDiscoveredInTheSameVersion(Profile profile) {
		GenericRuleReasoner rule = new GenericRuleReasoner(Rule.parseRules(
			"[promote: (?x <urn:example:p> <urn:example:v>) -> (<urn:example:Zed> <urn:example:knows> <urn:example:Gnew>)]"));
		rule.setMode(GenericRuleReasoner.FORWARD_RETE);
		Harness h = Harness.withReasoner(profile, rule, "test rule: p promotes Zed knows Gnew (forward rule, no RDFS)").load(CP + GOV
			+ t(":A1 :knows :Gmid") + world(":Gmid", GOV, t(":A2 :knows :Gleaf"), t(":A3 :knows :Gempty"))
			+ world(":Gleaf", GOV, t(":s1 :a :b")) + world(":Gempty", GOV, t(":s0 :a :b"))
			+ world(":Gnew", t(":item :n :v")));
		h.expectRoot(":item :n :v", false);
		h.load(world(":Gempty", t(P)));
		h.expectRoot(":item :n :v", true);
	}

	/**
	 * Repeating a query 20 times on a stable dataset changes nothing: same statements, same worlds, no backend
	 * call in hot queries.
	 *
	 * <p>Fixture: The N07 structure.
	 * Oracle: The vocabulary rows equal at every repetition; COUNT_W and CALLS constant.
	 * Requirement: R02,R07. Needs the count of worlds and of backend calls, which the public interface does
	 * not give (a gap is reported as not observable). Where it fails, the reason is listed in {@code
	 * attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void N09_repeatedQueriesAreStable(Profile profile) {
		Harness h = Harness.fresh(profile).load(CP + GOV + n07Structure());
		Set<String> first = h.vocabularyRows();
		int[] worlds = new int[1];
		long[] calls = new long[1];
		h.soft(() -> worlds[0] = PlanObservations.countWorlds());
		h.soft(() -> calls[0] = PlanObservations.backendCalls());
		for (int i = 0; i < 20; i++) {
			assertEquals(first, h.vocabularyRows(), "query " + i + " sees the same statements, no triple born from new names");
		}
		h.soft(() -> assertEquals(worlds[0], PlanObservations.countWorlds(), "COUNT_W unchanged"));
		h.soft(() -> assertEquals(calls[0], PlanObservations.backendCalls(), "no backend call in hot queries"));
		h.finish();
	}

	/**
	 * Mutual and self citations between named worlds end with a finite answer (no stack overflow, no endless
	 * growth).
	 *
	 * <p>Fixture: G1 and G2 citing each other, then G1 citing itself.
	 * Oracle: Both queries complete within 30 s without error; the semantics itself is not decided (D02), so
	 * the case ends blocked.
	 * Requirement: R07. Blocked by (D02 (open decision): the case runs up to the step that depends on it.
	 * Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO })
	void N10_cyclesOfCitationsFinish(Profile profile) {
		Harness h = nested(profile, t(":A :believes :G1") + t(":B :believes :G2")
			+ world(":G1", GOV, t(":C :believes :G2")) + world(":G2", GOV, t(":D :believes :G1"), t(":s :a :b")));
		assertTimeoutPreemptively(Duration.ofSeconds(30), () -> assertDoesNotThrow(h::vocabularyRows),
			"mutual citation: finite outcome, no stack overflow");
		h.load(world(":G1", t(":E :believes :G1")));
		assertTimeoutPreemptively(Duration.ofSeconds(30), () -> assertDoesNotThrow(h::vocabularyRows),
			"self citation added: finite outcome, no stack overflow");
		throw new BlockedByDecision("D02", "finite occurrence model or explicit profile error for cyclic citations is not decided");
	}

	/**
	 * Visibility of a governing-predicate declaration: root only, versus also local, versus a local conflict.
	 *
	 * <p>Fixture: F1 without the local {@code :knows} declaration, and a variant with a conflicting local one.
	 * Oracle: The data load; the expected visibility policy is not decided (D07, D04), so the case ends
	 * blocked.
	 * Requirement: R05. Blocked by (D07, D04 (open decision): the case runs up to the step that depends on it.
	 * Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR })
	void N11_visibilityOfGoverningPredicateDeclarations(Profile profile) {
		String withoutLocal = t(":knows a dec:epistemicPredicate") + t(":believes a dec:doxasticPredicate")
			+ t(":Alice :believes :outer") + world(":outer", t(":Bruno :knows :inner")) + world(":inner", t(P));
		String withLocalDoxastic = withoutLocal.replace(world(":outer", t(":Bruno :knows :inner")),
			world(":outer", t(":Bruno :knows :inner"), t(":knows a dec:doxasticPredicate")));
		Harness.fresh(profile).load(withoutLocal);
		Harness.fresh(profile).load(withLocalDoxastic);
		throw new BlockedByDecision("D07", "whether a root typing is a shared interpretation vocabulary or must be local; D04 for the explicit local conflict");
	}
}
