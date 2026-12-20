/*
 * SPDX-License-Identifier: MIT
 * CounterpartsBatteryTest.java - cases K01-K09 of the acceptance battery: counterparts and identity.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.w3id.conjectures.batteria.Data.CP;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.P;
import static org.w3id.conjectures.batteria.Data.Q;
import static org.w3id.conjectures.batteria.Data.T;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Profile.I0;
import static org.w3id.conjectures.batteria.Profile.IO;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

/** Piano_test_DEC.md, section 5. {@code F3} is the Superman / Clark Kent fixture. */
@Tag("gruppo-K")
@ExtendWith(ExpectedOutcome.class)
class CounterpartsBatteryTest {
	/** Superman can fly. */
	private static final String FLY = ":Superman :can :fly";
	/** Clark Kent works at the Daily Planet. */
	private static final String WORKS = ":ClarkKent :worksAt :DailyPlanet";
	/** The cross substitution of {@code FLY}. */
	private static final String CLARK_FLIES = ":ClarkKent :can :fly";
	/** The cross substitution of {@code WORKS}. */
	private static final String SUPERMAN_WORKS = ":Superman :worksAt :DailyPlanet";
	/** The identity of the two names. */
	private static final String SAME_AS = ":Superman owl:sameAs :ClarkKent";
	/** The line of F3 that switches counterparts on, removed for the legacy profile. */
	private static final String F3_LINE = "[] dec:useCounterparts true .\n";

	/**
	 * The F3 fixture text.
	 *
	 * @return the TriG text
	 */
	private static String f3() {
		return Fixtures.readFixture("F3.trig");
	}

	/**
	 * F3 with the lines of the world :loisView replaced by the given ones.
	 *
	 * @param lines the lines of the world body
	 * @return the resulting text
	 */
	private static String f3WithView(String... lines) {
		return CP + GOV + t(SAME_AS) + t(":Lois :believes :loisView") + world(":loisView", lines);
	}

	/**
	 * An external identity does not leak into a belief: Lois's belief keeps exactly the two written triples,
	 * and the identity stays in R.
	 *
	 * <p>Fixture: F3 (Superman sameAs Clark Kent in R, Lois believes loisView).
	 * Oracle: No cross substitution in loisView; the sameAs present in R (all public).
	 * Requirement: R03. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IO })
	void K01_externalIdentityDoesNotLeakIntoBelief(Profile profile) {
		Harness h = Harness.fresh(profile).load(f3());
		h.expectWorld(":loisView", FLY, true).expectWorld(":loisView", WORKS, true);
		h.expectWorld(":loisView", CLARK_FLIES, false).expectWorld(":loisView", SUPERMAN_WORKS, false);
		h.expectRoot(SAME_AS, true);
	}

	/**
	 * An identity declared inside the belief operates there: both cross substitutions become valid locally,
	 * with the local identity among the supports.
	 *
	 * <p>Fixture: F3 plus {@code Superman sameAs ClarkKent} inside loisView.
	 * Oracle: Both cross substitutions hold in loisView (public); the supports include the local identity.
	 * Requirement: R03. Needs the supports of a statement, which the public interface does not give (a gap is
	 * reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IO })
	void K02_localIdentityOperatesLocally(Profile profile) {
		Harness h = Harness.fresh(profile).load(f3WithView(t(FLY), t(WORKS), t(SAME_AS)));
		h.expectWorld(":loisView", CLARK_FLIES, true).expectWorld(":loisView", SUPERMAN_WORKS, true);
		h.soft(() -> assertEquals(true, PlanObservations.origin(":loisView", CLARK_FLIES).contains(SAME_AS), "the supports include the local identity, not R's"));
		h.finish();
	}

	/**
	 * A local identity in one belief does not affect an identical belief of another actor.
	 *
	 * <p>Fixture: loisView with a local sameAs, perryView without; R keeps the identity.
	 * Oracle: Substitutions only in loisView (public); the two local representations are distinguishable.
	 * Requirement: R03. Needs the identity of a contextual occurrence, which the public interface does not
	 * give (a gap is reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IO })
	void K03_localIdentityOnlyInTheFirstBelief(Profile profile) {
		Harness h = Harness.fresh(profile).load(f3WithView(t(FLY), t(WORKS), t(SAME_AS)));
		h.load(t(":Perry :believes :perryView") + world(":perryView", t(FLY), t(WORKS)));
		h.expectWorld(":loisView", CLARK_FLIES, true).expectWorld(":loisView", SUPERMAN_WORKS, true);
		h.expectWorld(":perryView", CLARK_FLIES, false).expectWorld(":perryView", SUPERMAN_WORKS, false);
		h.soft(() -> assertFalse(PlanObservations.worldId("R", ":Lois", ":believes").equals(PlanObservations.worldId("R", ":Perry", ":believes")),
			"two distinguishable local representations"));
		h.finish();
	}

	/**
	 * An identity derived in R (functional or inverse functional property) does not leak into a belief either.
	 *
	 * <p>Fixture: F3 without the explicit sameAs, with an owl:FunctionalProperty case and an
	 * owl:InverseFunctionalProperty case.
	 * Oracle: The derived sameAs exists in R (control); no cross substitution in loisView (all public).
	 * Requirement: R03. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IO })
	void K04_derivedExternalIdentityDoesNotLeak(Profile profile) {
		Map<String, String> derivations = Map.of(
			"functional property", t(":identity a owl:FunctionalProperty") + t(":Person1 :identity :Superman") + t(":Person1 :identity :ClarkKent"),
			"inverse functional property", t(":ssn a owl:InverseFunctionalProperty") + t(":Superman :ssn :n1") + t(":ClarkKent :ssn :n1"));
		derivations.forEach((name, derivation) -> {
			Harness h = Harness.fresh(profile).load(f3().replace(t(SAME_AS), "") + derivation);
			h.expectRoot(SAME_AS, true);
			h.expectWorld(":loisView", FLY, true).expectWorld(":loisView", WORKS, true);
			h.expectWorld(":loisView", CLARK_FLIES, false).expectWorld(":loisView", SUPERMAN_WORKS, false);
		});
	}

	/**
	 * A conjectural belief with the external identity: what is projected is not decided.
	 *
	 * <p>Fixture: F3 with supposes instead of believes.
	 * Oracle: The load only; the expected projection depends on D01, so the case ends blocked.
	 * Requirement: R03. Blocked by (D01 (open decision): the case runs up to the step that depends on it.
	 * Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IO })
	void K05_conjecturalBeliefWithExternalIdentity(Profile profile) {
		Harness.fresh(profile).load(f3().replace(":Lois :believes :loisView", ":Lois :supposes :loisView").replace(
			":believes a dec:doxasticPredicate", ":supposes a dec:conjecturalPredicate"));
		throw new BlockedByDecision("D01", "projection of sameAs and inferred identities received by a conjecture is not decided; the legacy result of test 25 must not be assumed");
	}

	/**
	 * With an epistemic link, R may infer that Clark Kent flies through the external identity, while the
	 * belief itself still may not.
	 *
	 * <p>Fixture: F3 with {@code :Lois :knows :loisView}.
	 * Oracle: {@code ClarkKent can fly} in R and not in loisView (public).
	 * Requirement: R03. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IO })
	void K06_epistemicLinkLetsRealityInferButNotTheBelief(Profile profile) {
		Harness h = Harness.fresh(profile).load(f3().replace(":Lois :believes :loisView", ":Lois :knows :loisView") + GOV);
		h.expectRoot(CLARK_FLIES, true);
		h.expectWorld(":loisView", CLARK_FLIES, false);
	}

	/**
	 * The same definition cited in two contexts gives two occurrences, each with its own relative reality, and
	 * stable ids after an update of the other branch.
	 *
	 * <p>Fixture: G={p} supposed in C1 (which holds q) and in C2 (which holds t).
	 * Oracle: Each context keeps its own content (public); the occurrences hold p+q and p+t; ids stable.
	 * Requirement: R02,R03. Needs the content and identity of contextual occurrences, which the public
	 * interface does not give (a gap is reported as not observable). Where it fails, the reason is listed in
	 * {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IO })
	void K07_sameDefinitionTwoOccurrences(Profile profile) {
		Harness h = Harness.fresh(profile).load(CP + GOV + t(":Alice :believes :C1") + t(":Bruno :believes :C2")
			+ world(":C1", GOV, t(Q), t(":A :supposes :G")) + world(":C2", GOV, t(T), t(":B :supposes :G")) + world(":G", t(P)));
		h.expectWorld(":C1", Q, true).expectWorld(":C1", T, false).expectWorld(":C2", T, true).expectWorld(":C2", Q, false);
		h.soft(() -> assertEquals(Set.of(P, Q), PlanObservations.contentOf(":C1", ":A", ":supposes"), "first occurrence: p and q, not t"));
		h.soft(() -> assertEquals(Set.of(P, T), PlanObservations.contentOf(":C2", ":B", ":supposes"), "second occurrence: p and t, not q"));
		h.soft(() -> {
			String idBefore = PlanObservations.worldId(":C1", ":A", ":supposes");
			h.load(world(":C2", t(":item :u :v"))).rows("SELECT * WHERE { ?s ?p ?o }");
			assertEquals(idBefore, PlanObservations.worldId(":C1", ":A", ":supposes"), "ids stable after an update of the opposite branch");
		});
		h.finish();
	}

	/**
	 * An ambiguous local term ('Bronzino') mapped to two different external individuals must not turn them
	 * into one individual.
	 *
	 * <p>Fixture: Agnolo and Alessandro declared different; Alice's belief uses :Bronzino.
	 * Oracle: No sameAs between the two in R (public); the mapping vocabulary is not decided (D03), so the
	 * case ends blocked.
	 * Requirement: R03. Blocked by (D03 (open decision): the case runs up to the step that depends on it.
	 * Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IO })
	void K08_ambiguousLocalTerm(Profile profile) {
		Harness h = Harness.fresh(profile).load(CP + GOV + t(":Agnolo owl:differentFrom :Alessandro")
			+ t(":Alice :believes :aliceView") + world(":aliceView", t(":Bronzino :painted :Portrait")));
		h.expectRoot(":Agnolo owl:sameAs :Alessandro", false);
		throw new BlockedByDecision("D03", "vocabulary of the one-to-many counterpart mapping and its public query/export are not decided");
	}

	/** The legacy scenarios 24-29 (case 28 included), as data only: results are recorded, never judged (plan K09). */
	private static final Map<String, String> LEGACY = Map.of(
		"24 star doxastic", t(":thinks a dec:doxasticPredicate") + t(":superman owl:sameAs :ClarkKent") + t(":LoisLane :thinks << :superman :can :fly >>"),
		"25 star conjectural", t(":supposes a dec:conjecturalPredicate") + t(":superman owl:sameAs :ClarkKent") + t(":MotherKent :supposes << :superman :can :fly >>"),
		"26 star epistemic", t(":knows a dec:epistemicPredicate") + t(":superman owl:sameAs :ClarkKent") + t(":superman :knows << :superman :can :fly >>"),
		"27 reified doxastic", reified("Statement1", ":LoisLane :thinks :Statement1", ":thinks a dec:doxasticPredicate"),
		"28 reified conjectural", reified("Statement2", ":MotherKent :supposes :Statement2", ":supposes a dec:conjecturalPredicate"),
		"29 reified epistemic", reified("Statement3", ":superman :knows :Statement3", ":knows a dec:epistemicPredicate"));

	/**
	 * A classic reification of {@code superman can fly} with a governing triple and a declaration.
	 *
	 * @param node the reification node name
	 * @param governing the governing triple
	 * @param declaration the predicate declaration
	 * @return the TriG text
	 */
	private static String reified(String node, String governing, String declaration) {
		return t(":" + node + " a rdf:Statement") + t(":" + node + " rdf:subject :superman") + t(":" + node + " rdf:predicate :can")
			+ t(":" + node + " rdf:object :fly") + t(governing) + t(declaration) + t(":superman owl:sameAs :ClarkKent");
	}

	/**
	 * The legacy scenarios without the parameter, and with every value of it: the nested worlds behave the same way, only the identity changes.
	 * The first version of this case expected no counterpart without {@code dec:useCounterparts}; the user decided otherwise (E04): with
	 * and without the parameter dec treats nested worlds in the same way, and the counterparts of the worlds stay visible with every value.
	 *
	 * <p>Fixture: F3 without useCounterparts and the legacy Superman scenarios as data (case 28 included, which ends in a fraction of a second
	 * since E04-T003b), each without the parameter ({@code auto}), with {@code true} and with {@code false}.
	 * Oracle: the counterparts of the worlds ({@code dec:counterpartOf}) and what they hold are the same with the three values; none is a counterpart of an
	 * individual ({@code :superman}, {@code :ClarkKent}); the other results are only logged.
	 * Requirement: R03,R10. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IO })
	void K09_legacyScenariosWithEveryValueOfUseCounterparts(Profile profile) {
		// the worlds that the counterparts stand for, and how many each has: the name of a counterpart follows what it receives, which the identity of
		// the context changes (the components of a reification are opaque with true and with false)
		String counterparts = "SELECT ?w (COUNT(DISTINCT ?c) AS ?n) WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?w } } GROUP BY ?w";
		String ofAnIndividual = "ASK { GRAPH dec:counterparts { ?c dec:counterpartOf ?w } FILTER (?w IN (:superman, :ClarkKent, :Superman)) }";
		Map<String, String> scenarios = new TreeMap<>(LEGACY);
		scenarios.put("F3", f3().replace(F3_LINE, ""));
		// a scenario without identity whose counterpart exists (the shared world gives :W2 what it does not declare): the content is the same with every value
		scenarios.put("nested with a shared world", GOV + t(":Alice :believes :W1") + world(":W1", t(":Bruno :believes :W2"), t(":S a dec:sharedWorld"))
			+ world(":W2", t(":b :p :c")) + world(":S", t(":s :q :r")));
		scenarios.forEach((name, data) -> {
			Harness without = Harness.fresh(profile).load(data);
			Set<String> expected = without.rows(counterparts);
			Set<String> expectedContent = contentOfTheCounterparts(without);
			if (name.equals("nested with a shared world")) {
				assertFalse(expectedContent.isEmpty(), name + ": the scenario has counterparts, so the comparison of their content is not empty");
			}
			assertFalse(without.ask(ofAnIndividual), name + ": no counterpart of an individual");
			without.log().add("# legacy result " + name + " without the parameter: " + without.vocabularyRows());
			for (String value : new String[] { "true", "false" }) {
				Harness h = Harness.fresh(profile).load(t("[] dec:useCounterparts " + value) + data);
				assertEquals(expected, h.rows(counterparts), name + ": the worlds that have counterparts, and how many, are the same with " + value + " and without the parameter");
				assertEquals(expectedContent, contentOfTheCounterparts(h), name + ": the counterparts hold the same with " + value + " and without the parameter");
				assertFalse(h.ask(ofAnIndividual), name + " with " + value + ": no counterpart of an individual");
				h.log().add("# legacy result " + name + " with " + value + ": " + h.vocabularyRows());
			}
		});
	}

	/**
	 * What the counterparts hold: for each counterpart, the world it stands for and the statements of the vocabulary of the data (the predicates of {@code urn:example:}) that its graph holds.
	 *
	 * @param h the dataset
	 * @return one row for each statement of each counterpart
	 */
	private static Set<String> contentOfTheCounterparts(Harness h) {
		Set<String> content = new java.util.TreeSet<>();
		for (String row : h.rows("SELECT ?c ?w WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?w } }")) {
			String name = row.replaceAll("^\\?c=(\\S+) .*$", "$1");
			String world = row.replaceAll("^.* \\?w=", "");
			for (String statement : h.rows("SELECT ?s ?p ?o WHERE { GRAPH <" + name + "> { ?s ?p ?o } FILTER (STRSTARTS(STR(?p), \"urn:example:\")) }")) {
				content.add(world + " | " + statement);
			}
		}
		return content;
	}
}
