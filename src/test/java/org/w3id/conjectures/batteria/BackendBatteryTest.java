/*
 * SPDX-License-Identifier: MIT
 * BackendBatteryTest.java - cases V01-V09 of the acceptance battery: backends, constraints and the full scenario.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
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
import static org.w3id.conjectures.batteria.Profile.SO;
import static org.w3id.conjectures.batteria.Profile.SR;

import java.time.Duration;
import java.util.Set;

import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.Rule;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Piano_test_DEC.md, section 8. SR and SO add SHACL validation, configured with the shapes of each case ({@link Harness#withShapes}). */
@Tag("gruppo-V")
@ExtendWith(ExpectedOutcome.class)
class BackendBatteryTest {
	/** Picasso painted Guernica, the content of the graph {@code :p}. */
	private static final String PAINTED = ":Picasso :painted :Guernica";
	/** Zervos attributed the content, which Alice knows. */
	private static final String ZERVOS_WROTE = ":Zervos :wrote :p";
	/** Vasari attributed the content, which only Bruno believes. */
	private static final String VASARI_WROTE = ":Vasari :wrote :p";

	/**
	 * The Guernica scenario with the (synthetic, not historical) death year of Vasari.
	 *
	 * @param profile the profile of the dataset
	 * @param vasariDeath the (synthetic) death year of Vasari
	 * @return this harness, for chaining
	 */
	private static Harness guernica(Profile profile, int vasariDeath) {
		return Harness.fresh(profile).load(Fixtures.readFixture("guernica.trig").replace("1574", Integer.toString(vasariDeath)));
	}

	/**
	 * Inside Bruno's belief Vasari's attribution points to the content as that belief holds it, and the same inside Alice's: the content cited in two
	 * worlds with the same type and nothing received is one counterpart or none (decision of the user of 2026-11-29: a counterpart exists only if it is
	 * different), and here it holds what the content holds by itself, so it is the graph itself; it holds what Picasso painted.
	 *
	 * @param h the dataset under test
	 */
	private static void assertBrunoCitesTheContentAsItHoldsIt(Harness h) {
		String bruno = h.citedIn(":brunoView", ":Vasari :wrote");
		String alice = h.citedIn(":aliceView", ":Zervos :wrote");
		assertEquals(alice, bruno, "the content cited in two different worlds with the same type and nothing received is one world");
		assertEquals("urn:example:p", bruno, "it holds what the graph holds by itself, so no counterpart exists");
		h.expectWorld("<" + bruno + ">", PAINTED, true);
	}

	/**
	 * What the scenario gives regardless of the chronological constraint (V01 positive and forbidden outcomes). That
	 * Picasso painted Guernica is in R through Alice and not through Bruno (the plan's ORIGIN(R,p), which has no public
	 * form) is checked by difference: without Alice's attribution R does not hold it, because Bruno's belief is doxastic.
	 *
	 * @param h the dataset under test
	 * @param profile the profile of the dataset
	 */
	private static void assertGuernicaNesting(Harness h, Profile profile) {
		h.expectRoot(PAINTED, true).expectRoot(ZERVOS_WROTE, true).expectRoot(VASARI_WROTE, false);
		assertBrunoCitesTheContentAsItHoldsIt(h);
		h.expectWorld(":brunoView", PAINTED, true);
		Harness withoutAlice = Harness.fresh(profile).load(Fixtures.readFixture("guernica.trig").replace(":Alice :knows :aliceView .", ""));
		withoutAlice.expectRoot(PAINTED, false).expectWorld(":brunoView", PAINTED, true);
	}

	/**
	 * The anachronistic attribution scenario (Guernica, Vasari): a conflict localized on Bruno's attribution,
	 * with the nesting itself correct.
	 *
	 * <p>Fixture: guernica.trig with Vasari dead in 1574 and Zervos in 1970; the F5 chronology shape in its flat form
	 * (F5-union.ttl) as SHACL shapes of the dataset.
	 * Oracle: Nesting checks (public): Picasso painted Guernica in R through Alice, no Vasari attribution in
	 * R, Bruno's belief intact. Then, by the provisional criterion (a world is delusional if its content united with
	 * the reality violates a shape the reality alone respects): brunoView is delusional, the validation report
	 * names Vasari in brunoView, and neither aliceView nor the inner graph is delusional.
	 * Requirement: R06,R08,R09.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ SR, SO })
	void V01_anachronisticAttributionIsALocalizedConflict(Profile profile) {
		Harness h = HarnessFactories.withShapes(profile, Fixtures.readFixture("F5-union.ttl"))
			.load(Fixtures.readFixture("guernica.trig"));
		assertGuernicaNesting(h, profile);
		h.expectRoot(":brunoView a dec:delusionalWorld", true).expectRoot(":brunoView dec:disagreesWith dec:reality", true);
		h.expectRoot(":aliceView a dec:delusionalWorld", false).expectRoot(":p a dec:delusionalWorld", false);
		assertEquals(Set.of("?focus=urn:example:Vasari ?world=urn:example:brunoView ?severity=http://www.w3.org/ns/shacl#Violation"),
			h.validationReport(), "the report names the record of Vasari, found in brunoView and not in the reality");
		h.finish();
	}

	/**
	 * Without the chronological rule the dates alone do not conflict: the result depends on the rule, not on
	 * the validator.
	 *
	 * <p>Fixture: The Guernica data, no shape and no refutation.
	 * Oracle: Nesting checks as V01; brunoView not delusional (public); no BAD(R,brunoView).
	 * Requirement: R06,R08,R09. Needs contextual conflicts, which the public interface does not give (a gap is
	 * reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO })
	void V02_withoutTheRuleDatesAloneDoNotConflict(Profile profile) {
		Harness h = guernica(profile, 1574);
		assertGuernicaNesting(h, profile);
		h.expectRoot(":brunoView a dec:delusionalWorld", false);
		h.soft(() -> assertEquals(Set.of(), PlanObservations.conflicts("R", ":brunoView"), "no BAD(R,brunoView) from the dates alone"));
		h.finish();
	}

	/**
	 * With a compatible chronology (Vasari dead in 1950) there is no violation and no delusion from the
	 * constraint.
	 *
	 * <p>Fixture: The Guernica data with 1950, with the shape of V01.
	 * Oracle: Nesting checks as V01; no delusion label (public); the report conforms (no result).
	 * Requirement: R06,R08,R09.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ SR, SO })
	void V03_compatibleChronologyGivesNoViolation(Profile profile) {
		Harness h = HarnessFactories.withShapes(profile, Fixtures.readFixture("F5-union.ttl"))
			.load(Fixtures.readFixture("guernica.trig").replace("1574", "1950"));
		assertGuernicaNesting(h, profile);
		h.expectRoot(":brunoView a dec:delusionalWorld", false);
		assertEquals(Set.of(), h.validationReport(), "no violation: the report has no result");
		h.finish();
	}

	/**
	 * A SHACL minCount violation is incompleteness, not falsity: non-conforming report, no negative
	 * commitment, no delusion, and the report resolves once the title is added.
	 *
	 * <p>Fixture: F6 (title required) with a book that has no title, then the title.
	 * Oracle: Report names the book as a result of the reality alone; no world is delusional; the report is empty
	 * after the insert. NEG(R) has no public form (no negative commitment is ever written), so the oracle reads the
	 * public answer: nothing but the declared data and the DEC diagnoses.
	 * Requirement: R08,R09.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ SR })
	void V04_incompletenessIsNotFalsity(Profile profile) {
		Harness h = HarnessFactories.withShapes(profile, Fixtures.readFixture("F6.ttl")).load(t(":Book a :Publication"));
		h.expectRoot(":Book a dec:delusionalWorld", false);
		assertEquals(Set.of("?focus=urn:example:Book ?world=http://w3id.org/conjectures/reality ?severity=http://www.w3.org/ns/shacl#Violation"),
			h.validationReport(), "non-conforming report for the book without title, found in the reality alone");
		assertFalse(h.askRoot("?w a dec:delusionalWorld"), "incompleteness qualifies no world");
		h.load(t(":Book :title \"A title\""));
		assertEquals(Set.of(), h.validationReport(), "after the next query the report is resolved and not kept as a permanent negative constraint");
	}

	/**
	 * RDFS is local unless the schema is shared: local F2 gives p, q, t in the belief and none in R; F2 in R
	 * does not reach the belief; F2 in an authorized shared world does.
	 *
	 * <p>Fixture: Three datasets: F2 inside the world, F2 in R, F2 in a {@code dec:sharedWorld} graph.
	 * Oracle: Presence and absence of p, q, t per world and in R (all public).
	 * Requirement: R09. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR })
	void V05_rdfsLocalVersusGlobal(Profile profile) {
		Harness local = Harness.fresh(profile).load(GOV + t(":Alice :believes :G") + world(":G", t(P), Data.f2()));
		for (String triple : new String[] { P, Q, T }) {
			local.expectWorld(":G", triple, true).expectRoot(triple, false);
		}
		Harness external = Harness.fresh(profile).load(GOV + Data.f2() + t(":Alice :believes :G") + world(":G", t(P)));
		external.expectWorld(":G", P, true).expectWorld(":G", Q, false).expectWorld(":G", T, false);
		Harness shared = Harness.fresh(profile).load(GOV + t(":schema a dec:sharedWorld") + world(":schema", Data.f2())
			+ t(":Alice :believes :G") + world(":G", t(P)));
		shared.expectWorld(":G", Q, true).expectWorld(":G", T, true);
	}

	/**
	 * OWL disjointness needs an OWL backend: the triples stay available in both profiles, only IO may call the
	 * content inconsistent, and IR never calls it consistent.
	 *
	 * <p>Fixture: {@code :A owl:disjointWith :B} and {@code :x a :A, :B} in one world.
	 * Oracle: Triples visible in the world (public); the consistency state is inconsistent in IO and not
	 * 'consistent' in IR.
	 * Requirement: R09. Needs the consistency state of a world, which the public interface does not give (a
	 * gap is reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ IR, IO })
	void V06_owlDisjointnessNeedsAnOwlBackend(Profile profile) {
		Harness h = Harness.fresh(profile).load(GOV + t(":Alice :believes :G") + world(":G", t(":A owl:disjointWith :B"), t(":x a :A"), t(":x a :B")));
		h.expectWorld(":G", ":x a :A", true).expectWorld(":G", ":x a :B", true);
		h.soft(() -> {
			if (profile == IO) {
				assertEquals("inconsistent", PlanObservations.consistency(":G"), "the chosen OWL reasoner detects the disjointness violation");
			} else {
				assertNotEquals("consistent", PlanObservations.consistency(":G"), "RDFS has no such capability: the content is unchecked, never called consistent");
			}
		});
		h.finish();
	}

	/**
	 * Configuration errors (invalid shape, unsupported SPARQL constraint; the variant "SHACL module missing" is
	 * not applicable, see below) each give an explicit error, never a dataset that validates nothing or an empty 'conforms' report. A configuration
	 * error stops the dataset from opening: the shapes are checked once, when the dataset is created.
	 *
	 * <p>Fixture: a truncated shape, a SHACL graph that is not a shape, and a SPARQL constraint that is not a SELECT
	 * of {@code $this}. The first variant of the plan (the SHACL module not installed) is not applicable: jena-shacl
	 * is a dependency of the reasoner, so the module is always there.
	 * Oracle: an exception that names the problem, for each of the two that can happen.
	 * Requirement: R09. Where it fails, the reason is listed in {@code attesi.tsv}.
	 */
	@Test
	void V07_configurationErrorsAreExplicit() {
		String prefixes = "@prefix : <urn:example:> . @prefix sh: <http://www.w3.org/ns/shacl#> . ";
		String[][] requests = {
			{ "syntactically invalid shape", "@prefix sh: <http://www.w3.org/ns/shacl#> . :Bad a sh:NodeShape ; sh:property [ sh:path" },
			{ "SHACL graph that is not a valid shape", prefixes + ":Bad a sh:NodeShape ; sh:property [ sh:path :p ; sh:minCount \"many\" ] ." },
			{ "unsupported SPARQL constraint", prefixes + ":Bad a sh:NodeShape ; sh:targetNode :a ; sh:sparql [ sh:select \"ASK { ?s ?p ?o }\" ] ." } };
		for (String[] request : requests) {
			RuntimeException error = assertThrows(RuntimeException.class, () -> HarnessFactories.withShapes(SR, request[1]), request[0] + ": an explicit error");
			assertFalse(String.valueOf(error.getMessage()).isBlank(), request[0] + ": the error says what is wrong");
		}
		// Variant "SHACL module not installed": not applicable, jena-shacl is a dependency of the reasoner and is always there.
	}

	/**
	 * A non-terminating backend is stopped by an iteration limit and a timeout: incomplete state naming the
	 * limit, no stuck thread, the next query still works.
	 *
	 * <p>Fixture: A test rule that creates a new term at every round (never loaded with data until the limits
	 * can be set).
	 * Oracle: Completeness state says incomplete; a later query on a valid dataset answers.
	 * Requirement: R07,R09. Needs configurable evaluation limits, which the public interface does not give (a
	 * gap is reported as not observable). Where it fails, the reason is listed in {@code attesi.tsv}.
	 */
	@Test
	void V08_nonTerminatingBackendIsStopped() {
		GenericRuleReasoner grows = new GenericRuleReasoner(Rule.parseRules(
			"[grow: (?x <urn:example:next> ?y) makeTemp(?z) -> (?y <urn:example:next> ?z)]"));
		grows.setMode(GenericRuleReasoner.FORWARD_RETE);
		Harness h = Harness.withReasoner(IR, grows, "test backend: a new term at every round");
		// The limits are set before any data arrives: this backend never terminates, so no data is loaded
		// in a reasoner that cannot be told to stop.
		PlanObservations.configureLimits(5, 2000);
		h.load(t(":a :next :b"));
		assertTimeoutPreemptively(Duration.ofSeconds(30), () -> h.rows("SELECT * WHERE { :a :next ?x }"));
		assertTrue(PlanObservations.completeness().contains("incomplete"), "incomplete state naming the limit reached");
		Harness valid = Harness.fresh(IR).load(t(P));
		valid.expectRoot(P, true);
	}

	/**
	 * The same occurrence typed with incompatible natures (epistemic and doxastic, epistemic and conjectural)
	 * gives a deterministic, visible outcome and no opportunistic promotion.
	 *
	 * <p>Fixture: Alice knows and believes G; Alice knows and supposes G.
	 * Oracle: The loads; the expected policy is not decided (D04, D07), so the case ends blocked.
	 * Requirement: R05,R09. Blocked by (D04, D07 (open decision): the case runs up to the step that depends on
	 * it. Where it fails, the reason is listed in {@code attesi.tsv}.
	 *
	 * @param profile the profile this execution runs in
	 */
	@Profiles({ I0, IR })
	void V09_incompatibleNatureDeclarations(Profile profile) {
		Harness.fresh(profile).load(GOV + t(":Alice :knows :G") + t(":Alice :believes :G") + world(":G", t(P)));
		Harness.fresh(profile).load(GOV + t(":Alice :knows :G") + t(":Alice :supposes :G") + world(":G", t(P)));
		throw new BlockedByDecision("D04", "precedence or profile error for the same occurrence typed epistemic and doxastic (or epistemic and conjectural), and D07 for root versus local declarations, are not decided");
	}
}
