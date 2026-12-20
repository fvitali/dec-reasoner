/*
 * SPDX-License-Identifier: MIT
 * DeletionBatteryTest.java - differential test of deletions.
 */
package org.w3id.conjectures.batteria;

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
 * Oracle (decision of the PM): dataset A loads everything, optionally queries (so the evaluation happens),
 * deletes X and queries; dataset B loads from scratch only what remains (all minus X, computed by applying the same
 * deletion to a plain Jena dataset) and queries. What is observable through SPARQL must coincide: the statements
 * of the root view, of every named world, and the DEC qualifications that are visible as statements
 * ({@code dec:disagreesWith}, {@code dec:delusionalWorld}, assigned types), hence also all the counts.
 *
 * <p>Not observable through the public interface, so not compared: the internal world map (an emptied world
 * that SPARQL does not list), supports and provenance, backend calls and cache state.
 * A failure names the scenario, the observation (R or the world) and the statements involved:
 * {@code stale} = still there after the deletion but absent from the fresh load; {@code missing} = the opposite.
 */
@Tag("gruppo-DEL")
@ExtendWith(ExpectedOutcome.class)
class DeletionBatteryTest {

	/**
	 * The executions of the differential test, from the catalog.
	 *
	 * @return every scenario x profile x form x query-between run
	 */
	static Stream<DeletionScenarios.Run> runs() {
		return DeletionScenarios.runs().stream();
	}

	/**
	 * After deleting X, what SPARQL shows must equal what a fresh load of the remaining data shows (root view and every world, DEC qualifications included). The message names the scenario, the observation and the statements involved. Requirement: R10. Failures are listed in {@code attesi.tsv} as {@code difetto-noto-cancellazione}.
	 *
	 * @param run the scenario, profile, deletion form and whether a query separates load and deletion
	 */
	@ParameterizedTest(name = "{0}")
	@MethodSource("runs")
	void deletionDifferential_matchesAFreshLoadOfWhatRemains(DeletionScenarios.Run run) {
		DeletionScenarios.Scenario scenario = run.scenario();
		String deletion = scenario.deletions().get(run.form());

		Harness reference = Harness.nativeReference().load(scenario.data());
		int before = Fixtures.blocksOf(reference.dataset()).size();
		reference.update(deletion);
		List<String> remaining = Fixtures.blocksOf(reference.dataset());
		assertTrue(remaining.size() < before, "scenario " + run.code() + " is vacuous: the deletion removes nothing");

		Harness deleted = scenario.opener().apply(run.on()).load(scenario.data());
		if (run.queryBetween()) {
			deleted.snapshot();
		}
		deleted.update(deletion);
		Map<String, Set<String>> actual = deleted.snapshot();

		Harness fresh = scenario.opener().apply(run.on()).insertBlocks(remaining);
		Map<String, Set<String>> expected = fresh.snapshot();

		String difference = describeDifference(actual, expected);
		assertTrue(difference.isEmpty(), run + " after " + run.form() + " deletion differs from a fresh load of the rest: " + difference);
	}

	/**
	 * Empty when the two views coincide; otherwise one clause per observation that differs.
	 *
	 * @param actual the statements seen after the deletion, by observation
	 * @param expected the statements seen after a fresh load of the rest, by observation
	 * @return the resulting text
	 */
	private static String describeDifference(Map<String, Set<String>> actual, Map<String, Set<String>> expected) {
		Set<String> keys = new TreeSet<>(actual.keySet());
		keys.addAll(expected.keySet());
		List<String> clauses = new ArrayList<>();
		for (String key : keys) {
			Set<String> a = actual.getOrDefault(key, Set.of());
			Set<String> b = expected.getOrDefault(key, Set.of());
			Set<String> stale = new TreeSet<>(a);
			stale.removeAll(b);
			Set<String> missing = new TreeSet<>(b);
			missing.removeAll(a);
			if (!stale.isEmpty() || !missing.isEmpty()) {
				String where = key.equals("R") ? "root view R" : "world " + key;
				clauses.add(where + " (" + a.size() + " vs " + b.size() + " statements)"
					+ (stale.isEmpty() ? "" : " stale " + list(stale)) + (missing.isEmpty() ? "" : " missing " + list(missing)));
			}
		}
		return String.join("; ", clauses);
	}

	/**
	 * At most four statements, DEC qualifications marked.
	 *
	 * @param statements the statements
	 * @return the resulting text
	 */
	private static String list(Set<String> statements) {
		List<String> shown = new ArrayList<>();
		List<String> ordered = new ArrayList<>(statements);
		ordered.sort(java.util.Comparator.comparing((String s) -> s.startsWith(":") || s.contains("dec:") ? 0 : 1));
		for (String statement : ordered) {
			if (shown.size() == 4) {
				break;
			}
			shown.add((statement.contains("dec:") ? "[DEC] " : "") + statement);
		}
		return shown + (statements.size() > 4 ? " +" + (statements.size() - 4) + " more" : "");
	}
}
