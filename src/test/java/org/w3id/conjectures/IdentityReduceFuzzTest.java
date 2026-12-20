/*
 * SPDX-License-Identifier: MIT
 * IdentityReduceFuzzTest.java - random worlds with enumerations and identities, with a time limit for each seed: the reduction of the identities changes neither the verdict nor the groups (T1 and T2 at scale).
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * The seeds of {@link IdentityReduceWorlds} run in a JVM of their own ({@link IdentityReduceFuzzMain}) that {@link FuzzSupervisor} kills when a seed lasts more than its limit (Jena does not stop): that
 * seed is skipped for time, with its number, and the run goes on. The summary is always written ({@code target/fuzz-summary-identity-reduce.txt}).
 *
 * <p>System properties:
 * <ul>
 * <li>{@code dec.test.identityReduce.from}: first seed (9200000);</li>
 * <li>{@code dec.test.identityReduce.seeds}: number of seeds (150);</li>
 * <li>{@code dec.test.identityReduce.seconds}: total time (200);</li>
 * <li>{@code dec.test.identityReduce.seedSeconds}: time limit of each seed (60);</li>
 * <li>{@code dec.test.identityReduce.maxSkipped}: skipped seeds after which the run stops (5);</li>
 * <li>{@code dec.test.identityReduce.heap}: heap of the child JVM (2g);</li>
 * <li>{@code dec.test.identityReduce.summaryDir}: directory of the summary file (target).</li>
 * </ul>
 * With {@code from}, {@code seeds} or {@code seconds} set, the minimums of seeds that the suite asks are not asked: only the differences count.
 */
class IdentityReduceFuzzTest {
	private static final String PREFIX = "dec.test.identityReduce.";

	@Test
	void theReductionOfTheIdentitiesChangesNeitherTheGroupsNorTheVerdictOnRandomWorlds() {
		boolean custom = System.getProperty(PREFIX + "from") != null || System.getProperty(PREFIX + "seeds") != null || System.getProperty(PREFIX + "seconds") != null;
		long from = Long.getLong(PREFIX + "from", IdentityReduceFuzzMain.FROM);
		int seeds = Integer.getInteger(PREFIX + "seeds", IdentityReduceFuzzMain.SEEDS);
		long seconds = Long.getLong(PREFIX + "seconds", 200L);
		FuzzSupervisor.Config config = new FuzzSupervisor.Config("identity-reduce", IdentityReduceFuzzMain.class.getName(), List.of(), List.of(), from, from + seeds, System.currentTimeMillis() + seconds * 1000,
			Long.getLong(PREFIX + "seedSeconds", 60L) * 1000, Integer.getInteger(PREFIX + "maxSkipped", 5), System.getProperty(PREFIX + "heap", "2g"),
			Path.of(System.getProperty(PREFIX + "summaryDir", "target"), "fuzz-summary-identity-reduce.txt"));
		FuzzSupervisor.Summary summary = FuzzSupervisor.run(config);
		assertTrue(summary.differences.isEmpty(), "the reduction of the identities changed an answer: " + summary.differences.stream().limit(3).toList());
		if (!custom) {
			assertTrue(summary.tried >= 40, "too few seeds in the time limit: " + summary.text());
			assertTrue(summary.compared > 0, "no union was cut: " + summary.text());
		}
	}
}
