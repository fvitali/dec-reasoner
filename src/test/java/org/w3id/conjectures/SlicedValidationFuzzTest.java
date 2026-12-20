/*
 * SPDX-License-Identifier: MIT
 * SlicedValidationFuzzTest.java - the fuzzer of an independent tester, at fixed seeds and with a time limit.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Random unions of two graphs with a wide vocabulary of constructs ({@link SlicingFuzz}: constraints on the classes of the vocabularies, annotations said to be functional, sub-properties of
 * annotations, inverses, restrictions, enumerations, blank nodes), for Micro, Mini and Full, parts raw and closed by the backend (as the cores of the worlds are): the verdict of the cut
 * validation and the nodes it blames are Jena's on the whole union. The seeds are fixed and each profile has a time limit ({@link SlicedValidationFuzzMain}). Each profile runs in a JVM of its own,
 * because the fuzzer's statements on the terms of the vocabularies stay in Jena's static rules and would spoil the other tests of the JVM, and {@link FuzzSupervisor} kills it when a seed lasts too long
 * (Jena does not stop): that seed is skipped for time, with its number, and the run goes on. The summary is always written (standard error and {@code target/fuzz-summary-<profile>.txt}).
 *
 * <p>System properties (the defaults are the fixed values of the suite):
 * <ul>
 * <li>{@code dec.test.fuzz.from}: first seed (5000);</li>
 * <li>{@code dec.test.fuzz.seeds}: number of seeds of each profile (150 Micro, 55 Mini, 55 Full);</li>
 * <li>{@code dec.test.fuzz.seconds}: total time of each profile (150);</li>
 * <li>{@code dec.test.fuzz.engines}: profiles to run, separated by commas: micro, mini, full (all);</li>
 * <li>{@code dec.test.fuzz.seedSeconds}: time limit of each seed (60);</li>
 * <li>{@code dec.test.fuzz.maxSkipped}: skipped seeds after which the run stops with its summary (5);</li>
 * <li>{@code dec.test.fuzz.heap}: heap of the child JVM (2g);</li>
 * <li>{@code dec.test.fuzz.summaryDir}: directory of the summary files (target).</li>
 * </ul>
 * With any of {@code from}, {@code seeds}, {@code seconds} set, the minimums of seeds that the suite asks are not asked: only the differences count.
 */
class SlicedValidationFuzzTest {
	private static final String PREFIX = "dec.test.fuzz.";

	private static void fuzz(int profile, int minimumSeeds) {
		String name = SlicingKit.NAMES[profile];
		List<String> engines = List.of(System.getProperty(PREFIX + "engines", "micro,mini,full").toLowerCase().split("\\s*,\\s*"));
		Assumptions.assumeTrue(engines.contains(name.toLowerCase()), name + " is not in dec.test.fuzz.engines");
		boolean custom = System.getProperty(PREFIX + "from") != null || System.getProperty(PREFIX + "seeds") != null || System.getProperty(PREFIX + "seconds") != null;
		long from = Long.getLong(PREFIX + "from", SlicedValidationFuzzMain.FROM);
		int seeds = Integer.getInteger(PREFIX + "seeds", SlicedValidationFuzzMain.SEEDS[profile]);
		long seconds = Long.getLong(PREFIX + "seconds", SlicedValidationFuzzMain.LIMIT_MS / 1000);
		FuzzSupervisor.Config config = new FuzzSupervisor.Config(name, SlicedValidationFuzzMain.class.getName(), List.of("-Ddec.opt.slicing.links.validation=" + Slicing.validationLinkMode), List.of(String.valueOf(profile)), from, from + seeds,
			System.currentTimeMillis() + seconds * 1000, Long.getLong(PREFIX + "seedSeconds", 60L) * 1000, Integer.getInteger(PREFIX + "maxSkipped", 5), System.getProperty(PREFIX + "heap", "2g"),
			Path.of(System.getProperty(PREFIX + "summaryDir", "target"), "fuzz-summary-" + name.toLowerCase() + ".txt"));
		FuzzSupervisor.Summary summary = FuzzSupervisor.run(config);
		assertTrue(summary.differences.isEmpty(), "unions differ from Jena on the whole union: " + summary.differences.stream().limit(3).toList());
		if (!custom) {
			assertTrue(summary.tried >= minimumSeeds, "too few seeds in the time limit: " + summary.text());
			assertTrue(summary.compared > 0, "no union was cut: " + summary.text());
		}
	}

	@Test
	void microGivesJenasVerdict() {
		fuzz(0, 100);
	}

	@Test
	void miniGivesJenasVerdict() {
		fuzz(1, 20);
	}

	@Test
	void fullGivesJenasVerdict() {
		fuzz(2, 20);
	}
}
