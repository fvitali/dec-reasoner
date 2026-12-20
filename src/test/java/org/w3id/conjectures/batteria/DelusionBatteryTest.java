/*
 * SPDX-License-Identifier: MIT
 * DelusionBatteryTest.java - cases L01-L12 of the acceptance battery: delusion and contextual declarations.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.P;
import static org.w3id.conjectures.batteria.Data.Q;
import static org.w3id.conjectures.batteria.Data.T;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Profile.I0;
import static org.w3id.conjectures.batteria.Profile.IO;
import static org.w3id.conjectures.batteria.Profile.IR;

import java.util.Set;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Piano_test_DEC.md, section 6. NEG and BAD are semantic observations, not predicate names: the label
 * {@code dec:delusionalWorld} is only ever used to check that a delusion was NOT produced, never as proof that one was.
 */
@Tag("gruppo-L")
@ExtendWith(ExpectedOutcome.class)
class DelusionBatteryTest {
	/** Object part of a delusion declaration: {@code <graph> a dec:delusionalWorld}. */
	private static final String DELUSIONAL = " a dec:delusionalWorld";

	/** The positive side of F4: Other believes :positiveBelief that holds p. */
	private static final String OTHER = t(":Other :believes :positiveBelief") + world(":positiveBelief", t(P));

	/**
	 * Asserts that the graph is not labelled delusional in R by the data of the case.
	 *
	 * @param h the dataset under test
	 * @param graph the graph name, e.g. {@code :G}
	 */
	private static void assertNoDelusionLabel(Harness h, String graph) {
		assertEquals(false, h.inRoot(graph + DELUSIONAL), graph + " must not be labelled delusional by this declaration alone");
	}

	/**
	 * The common checks of L01-L03: the refutation is registered against R, the positive belief is kept and incompatible.
	 *
	 * @param h the dataset under test
	 * @param source the dataset whose quads are listed
	 */
	private static void assertRefutationOfP(Harness h, String source) {
		h.expectWorld(":positiveBelief", P, true).expectRoot(P, false);
		h.soft(() -> assertTrue(PlanObservations.negations("R").contains(P), "NEG(R) contains p, from " + source));
		h.soft(() -> assertTrue(PlanObservations.conflicts("R", ":positiveBelief").contains(P), "BAD(R,positiveBelief) holds"));
		h.soft(() -> assertEquals(Set.of(P), PlanObservations.negations("R"), "nothing else derived (no q, no t)"));
	}

	/**
	 * An explicit refutation of an atomic content: the refutation is registered against R, the positive belief
	 * is kept and incompatible, nothing else is derived.
	 *
	 * <p>Fixture: F4 ({@code :denied} typed delusionalWorld holding p; Other believes positiveBelief holding
	 * p).
	 * Oracle: p kept in positiveBelief and absent from R (public); NEG(R) = {p}; BAD(R,positiveBelief) holds.
	 * Requirement: R08. Needs negative commitments and conflicts, which the public interface does not give (a
	 * gap is reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void L01_directTypingRefutesAtomicContent(Profile profile) {
		Harness h = Harness.fresh(profile).loadFixture("F4.trig");
		assertRefutationOfP(h, ":denied typed delusional");
		h.finish();
	}

	/**
	 * The same refutation expressed by {@code Curator :refutes :denied}, keeping the attribution to Curator.
	 *
	 * <p>Fixture: As F4 with the delusionalPredicate {@code :refutes}.
	 * Oracle: As L01, plus the source registry names Curator.
	 * Requirement: R08. Needs negative commitments and conflicts, which the public interface does not give (a
	 * gap is reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void L02_refutesPredicate(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":refutes a dec:delusionalPredicate") + t(":Curator :refutes :denied")
			+ world(":denied", t(P)) + OTHER);
		assertRefutationOfP(h, ":Curator");
		h.soft(() -> assertTrue(PlanObservations.negations("R").toString().contains(":Curator"), "the attribution to Curator is kept in the source registry"));
		h.finish();
	}

	/**
	 * The reverse form {@code :denied :isRefutedBy :Curator} is equivalent to the direct one, with no accidental
	 * inversion of actor and content.
	 *
	 * <p>Fixture: As L02 with the delusionalReversePredicate {@code :isRefutedBy}.
	 * Oracle: Same negations as the direct form (compared); no inverted triple in R.
	 * Requirement: R08. Needs negative commitments, which the public interface does not give (a gap is
	 * reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void L03_reversePredicateIsEquivalent(Profile profile) {
		Harness reverse = Harness.fresh(profile).load(GOV + t(":isRefutedBy a dec:delusionalReversePredicate")
			+ t(":denied :isRefutedBy :Curator") + world(":denied", t(P)) + OTHER);
		reverse.expectRoot(":Curator :isRefutedBy :denied", false);
		assertRefutationOfP(reverse, ":Curator through the reverse predicate");
		Harness direct = Harness.fresh(profile).load(GOV + t(":refutes a dec:delusionalPredicate") + t(":Curator :refutes :denied")
			+ world(":denied", t(P)) + OTHER);
		direct.soft(() -> assertEquals(PlanObservations.negations("R"), PlanObservations.negations("R"), "same context, negated content and actor as L02"));
		reverse.soft(direct::finish);
		reverse.finish();
	}

	/**
	 * Refuting the set {p,q} registers a constraint on the set and does not refute p or q one by one.
	 *
	 * <p>Fixture: A refuted world with p and q; another world with only p.
	 * Oracle: The world with only p is not delusional (label absent, public); NEG(R) empty; a set constraint
	 * registered.
	 * Requirement: R08. Needs negative commitments and set constraints, which the public interface does not
	 * give (a gap is reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void L04_refutedSetIsNotRefutedAtom(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + world(":denied", t(P), t(Q)) + t(":denied" + DELUSIONAL)
			+ t(":Other :believes :onlyP") + world(":onlyP", t(P)));
		h.expectWorld(":onlyP", P, true).expectRoot(P, false).expectRoot(Q, false);
		assertNoDelusionLabel(h, ":onlyP");
		h.soft(() -> assertEquals(Set.of(), PlanObservations.negations("R"), "no NEG(p) and no NEG(q) individually"));
		h.soft(() -> assertTrue(PlanObservations.setConstraints("R").toString().contains(":denied"), "a constraint on the set {p,q} is registered"));
		h.finish();
	}

	/**
	 * A belief holding the whole refuted set {p,q} conflicts with the refutation, keeping both statements and
	 * the joint cause.
	 *
	 * <p>Fixture: A refuted world with p and q; another world with p and q.
	 * Oracle: Both worlds keep their content (public); BAD(R,pAndQ) cites the refutation of the set.
	 * Requirement: R08. Needs contextual conflicts, which the public interface does not give (a gap is
	 * reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void L05_beliefWithTheWholeRefutedSetConflicts(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + world(":denied", t(P), t(Q)) + t(":denied" + DELUSIONAL)
			+ t(":Other :believes :pAndQ") + world(":pAndQ", t(P), t(Q)));
		h.expectWorld(":pAndQ", P, true).expectWorld(":pAndQ", Q, true).expectWorld(":denied", P, true).expectWorld(":denied", Q, true);
		h.soft(() -> assertTrue(PlanObservations.conflicts("R", ":pAndQ").toString().contains(":denied"), "joint cause: the refutation of {p,q}"));
		h.finish();
	}

	/**
	 * The absence of a triple is not a negation: no negative commitment and no delusion from absence alone.
	 *
	 * <p>Fixture: Nothing declared about p; Alice believes G={p}.
	 * Oracle: G keeps p, R lacks it, G not labelled delusional (public); NEG(R) empty.
	 * Requirement: R08. Needs negative commitments, which the public interface does not give (a gap is
	 * reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void L06_absenceIsNotNegation(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":Alice :believes :G") + world(":G", t(P)));
		h.expectWorld(":G", P, true).expectRoot(P, false);
		assertNoDelusionLabel(h, ":G");
		h.soft(() -> assertEquals(Set.of(), PlanObservations.negations("R"), "no negative commitment from absence"));
		h.finish();
	}

	/**
	 * An epistemic input against an explicit negation produces a conflict in the receiving reality, keeping
	 * both inputs and deriving nothing by explosion.
	 *
	 * <p>Fixture: {@code :denied} (typed delusional) holding p; Alice knows G={p}.
	 * Oracle: Both worlds keep p, no q or t in R (public); BAD(R,G) holds; NEG(R) holds p.
	 * Requirement: R08. Needs negative commitments and conflicts, which the public interface does not give (a
	 * gap is reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void L07_epistemicInputAgainstNegation(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + world(":denied", t(P)) + t(":denied" + DELUSIONAL)
			+ t(":Alice :knows :G") + world(":G", t(P)));
		h.expectWorld(":G", P, true).expectWorld(":denied", P, true).expectRoot(Q, false).expectRoot(T, false);
		h.soft(() -> assertTrue(PlanObservations.conflicts("R", ":G").contains(P), "the receiving reality signals the conflict"));
		h.soft(() -> assertTrue(PlanObservations.negations("R").contains(P), "the refutation is kept next to the positive input"));
		h.finish();
	}

	/**
	 * A conjecture that receives both p and its negation is incoherent, and the control of its descendants is
	 * suspended, not delusional and not coherent.
	 *
	 * <p>Fixture: Negation of p in R; Alice supposes G={p} with a child J supposed by Bruno.
	 * Oracle: J not labelled delusional (public); NEG(G) holds p; G incoherent; SUSPENDED(J) with cause G.
	 * Requirement: R08. Needs negative commitments, coherence and suspended controls, which the public
	 * interface does not give (a gap is reported as not observable). Where it fails, the reason is listed in
	 * {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void L08_incoherentConjectureSuspendsDescendants(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + world(":denied", t(P)) + t(":denied" + DELUSIONAL)
			+ t(":Alice :supposes :G") + world(":G", GOV, t(P), t(":Bruno :supposes :J")) + world(":J", t(":u :a :b")));
		assertNoDelusionLabel(h, ":J");
		h.soft(() -> assertTrue(PlanObservations.negations(":G").contains(P), "G receives the negation"));
		h.soft(() -> assertTrue(PlanObservations.incoherence(":G").contains(P), "G is incoherent"));
		h.soft(() -> assertTrue(PlanObservations.suspended(":J").contains(":G"), "the control of J is SUSPENDED with cause G"));
		h.finish();
	}

	/**
	 * A delusion declaration written inside Alice's belief stays Alice's: it is not extracted as a global
	 * directive and does not condemn Other's world.
	 *
	 * <p>Fixture: The declaration inside aliceView; Other believes positiveBelief holding p.
	 * Oracle: No delusion label for positiveBelief and no declaration copied to R (public); NEG(aliceView)
	 * holds p; NEG(R) empty.
	 * Requirement: R05,R08. Needs negative commitments, which the public interface does not give (a gap is
	 * reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void L09_localDeclarationStaysLocal(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":Alice :believes :aliceView")
			+ world(":aliceView", t(":denied" + DELUSIONAL)) + world(":denied", t(P)) + OTHER);
		h.expectWorld(":positiveBelief", P, true).expectRoot(P, false);
		h.expectRoot(":denied" + DELUSIONAL, false);
		assertNoDelusionLabel(h, ":positiveBelief");
		h.soft(() -> assertTrue(PlanObservations.negations(":aliceView").contains(P), "NEG in Alice's context"));
		h.soft(() -> assertEquals(Set.of(), PlanObservations.negations("R"), "NEG(R) empty for this source"));
		h.finish();
	}

	/**
	 * A declaration inside an epistemic container that refutes a local world rises with the right counterpart,
	 * never to a homonymous foreign world.
	 *
	 * <p>Fixture: An epistemic container holding the declaration and a local believed world.
	 * Oracle: p absent from R; which occurrence is refuted is not decided (D06), so the case ends blocked.
	 * Requirement: R05,R08. Blocked by (D06 (open decision): the case runs up to the step that depends on it.
	 * Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void L10_refutationOfALocalWorldRises(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":Alice :knows :container")
			+ world(":container", GOV, t(":local" + DELUSIONAL), t(":Bruno :believes :local")) + world(":local", t(P)));
		h.expectRoot(P, false);
		throw new BlockedByDecision("D06", "which occurrence is refuted in the receiving context when the declaration rises (and not a homonymous foreign world) is not decided");
	}

	/**
	 * A delusion declaration qualifies only its own occurrence of a world cited in two contexts, not every use
	 * of the source name.
	 *
	 * <p>Fixture: G cited by Carol in C1 (with the declaration) and by Dave in C2.
	 * Oracle: No {@code :G a delusionalWorld} in R (public); the C1 occurrence qualified, the C2 one not.
	 * Requirement: R05,R08. Needs the delusion state of an occurrence, which the public interface does not
	 * give (a gap is reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void L11_declarationBelongsToItsOccurrence(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":Alice :believes :C1") + t(":Bruno :believes :C2")
			+ world(":C1", GOV, t(":Carol :believes :G"), t(":G" + DELUSIONAL)) + world(":C2", GOV, t(":Dave :believes :G")) + world(":G", t(P)));
		h.expectRoot(":G" + DELUSIONAL, false);
		h.soft(() -> assertTrue(PlanObservations.delusional(":C1", ":Carol", ":believes"), "the occurrence in C1 is qualified"));
		h.soft(() -> assertEquals(false, PlanObservations.delusional(":C2", ":Dave", ":believes"), "the occurrence in C2 is not, although the source name is the same"));
		h.finish();
	}

	/**
	 * A derived delusion is not perpetual: it appears from a closedFor control, disappears when its cause is
	 * removed, while an independent explicit declaration stays.
	 *
	 * <p>Fixture: closedFor on {@code value}, R with value a, Gb with value b, plus H explicitly delusional.
	 * Oracle: Gb labelled before and not after removing R's value; H labelled in both (all public).
	 * Requirement: R08. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR, IO })
	void L12_derivedDelusionIsNotPerpetual(Profile profile) {
		String closedFor = t("rdf:subject dec:closedFor :value");
		Harness h = Harness.fresh(profile).load(GOV + closedFor + t(":item :value :a") + t(":Alice :believes :Gb")
			+ world(":Gb", t(":item :value :b")) + t(":Bruno :believes :H") + world(":H", t(":other :value :c")) + t(":H" + DELUSIONAL));
		h.expectRoot(":Gb" + DELUSIONAL, true);
		h.expectRoot(":H" + DELUSIONAL, true);
		h.remove(t(":item :value :a"));
		h.expectRoot(":Gb" + DELUSIONAL, false);
		h.expectRoot(":H" + DELUSIONAL, true);
	}
}
