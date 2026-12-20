/*
 * SPDX-License-Identifier: MIT
 * BaseReasonerDeletionTest.java - the differential test of the deletions (DeletionBatteryTest) run with each of the five base reasoners selected through dec:baseReasoner.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Same oracle as {@link DeletionBatteryTest} (what SPARQL shows after a deletion equals what a fresh load of the rest
 * shows), same scenarios ({@link DeletionScenarios}), but the datasets are opened with each base reasoner instead of
 * the three profiles of the plan. A scenario runs on the reasoners it applies to ({@link BaseReasoner#appliesTo}, in
 * practice all five, the rule reasoner through its RDFS-like rules); the scenario whose backend is a test rule is left out.
 * Failures are listed in {@code ragionatori-attesi.tsv} ({@link BaseReasonerOutcome}).
 */
@Tag("ragionatori")
@ExtendWith(BaseReasonerOutcome.class)
class BaseReasonerDeletionTest {
	/** The scenario of {@code DeletionScenarios} whose backend is a test rule, which no choice of reasoner changes. */
	private static final String RULE_SCENARIO = "1-07-regola-di-test-realta";

	/**
	 * One execution of the deletion differential test.
	 *
	 * @param scenario the scenario
	 * @param on the reasoner the datasets use
	 * @param form the deletion form
	 * @param queryBetween whether a query separates load and deletion
	 */
	record DeletionRun(DeletionScenarios.Scenario scenario, BaseReasoner on, String form, boolean queryBetween) implements CaseKey {
		@Override
		public String code() {
			return "DEL-" + scenario.id() + "." + form + "." + (queryBetween ? "q" : "noq");
		}

		@Override
		public String profile() {
			return on.name();
		}

		@Override
		public String toString() {
			return code() + " [" + on + "]";
		}
	}

	/**
	 * The executions of the deletion differential test: every scenario of {@code DeletionScenarios} that does not fix its
	 * own backend, on every reasoner it applies to, by deletion form, with and without a query between load and deletion.
	 *
	 * @return the runs
	 */
	static Stream<DeletionRun> deletionRuns() {
		List<DeletionRun> runs = new ArrayList<>();
		for (DeletionScenarios.Scenario scenario : DeletionScenarios.scenarios()) {
			for (BaseReasoner reasoner : BaseReasoner.values()) {
				if (!scenario.id().equals(RULE_SCENARIO) && reasoner.appliesTo(scenario.profiles())) {
					for (String form : scenario.deletions().keySet()) {
						runs.add(new DeletionRun(scenario, reasoner, form, true));
						runs.add(new DeletionRun(scenario, reasoner, form, false));
					}
				}
			}
		}
		return runs.stream();
	}

	/**
	 * After deleting X, what SPARQL shows equals what a fresh load of the remaining data shows, on the root view and on
	 * every world, whichever reasoner is configured (the oracle of {@code DeletionBatteryTest}).
	 *
	 * <p>Requirement: R10.
	 *
	 * @param run the scenario, reasoner, deletion form and whether a query separates load and deletion
	 */
	@ParameterizedTest(name = "{0}")
	@MethodSource("deletionRuns")
	void DEL_deletionMatchesAFreshLoadOfWhatRemains(DeletionRun run) {
		String deletion = run.scenario().deletions().get(run.form());
		Harness reference = Harness.nativeReference().load(run.scenario().data());
		int before = Fixtures.blocksOf(reference.dataset()).size();
		reference.update(deletion);
		List<String> remaining = Fixtures.blocksOf(reference.dataset());
		assertTrue(remaining.size() < before, "scenario " + run.code() + " is vacuous: the deletion removes nothing");
		Harness deleted = run.on().fresh().load(run.scenario().data());
		if (run.queryBetween()) {
			deleted.snapshot();
		}
		deleted.update(deletion);
		Map<String, Set<String>> actual = deleted.snapshot();
		Map<String, Set<String>> expected = run.on().fresh().insertBlocks(remaining).snapshot();
		assertEquals(expected, actual, () -> run + " after " + run.form() + " deletion differs from a fresh load of the rest: " + difference(actual, expected));
	}

	/**
	 * One clause per observation that differs between the view after the deletion and the view of the fresh load.
	 *
	 * @param actual the statements seen after the deletion, by observation
	 * @param expected the statements seen after a fresh load of the rest, by observation
	 * @return the resulting text
	 */
	private static String difference(Map<String, Set<String>> actual, Map<String, Set<String>> expected) {
		List<String> clauses = new ArrayList<>();
		Set<String> keys = new TreeSet<>(actual.keySet());
		keys.addAll(expected.keySet());
		for (String key : keys) {
			Set<String> stale = new TreeSet<>(actual.getOrDefault(key, Set.of()));
			stale.removeAll(expected.getOrDefault(key, Set.of()));
			Set<String> missing = new TreeSet<>(expected.getOrDefault(key, Set.of()));
			missing.removeAll(actual.getOrDefault(key, Set.of()));
			if (!stale.isEmpty() || !missing.isEmpty()) {
				clauses.add((key.equals("R") ? "root view R" : "world " + key) + (stale.isEmpty() ? "" : " stale " + stale)
					+ (missing.isEmpty() ? "" : " missing " + missing));
			}
		}
		return String.join("; ", clauses);
	}
}
