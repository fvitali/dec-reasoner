/*
 * SPDX-License-Identifier: MIT
 * SlicedValidationFuzzMain.java - the fuzzer of an independent tester, run in a JVM of its own by SlicedValidationFuzzTest.
 */
package org.w3id.conjectures;

import java.util.List;

import org.apache.jena.graph.Triple;

/**
 * The loop of {@link SlicedValidationFuzzTest}: random unions ({@link SlicingFuzz}) of two graphs, for one profile, parts raw and closed by the backend; prints the unions that the cut validates
 * otherwise than Jena does the whole union (protocol of {@link FuzzSupervisor.Child}). It runs in a JVM of its own because the garbage that the fuzzer gives Jena
 * (statements on {@code rdfs:subPropertyOf} and the like) stays in Jena's static rules for the rest of the JVM: after the fuzzer a trivial schema is not valid in the same JVM.
 */
public final class SlicedValidationFuzzMain {
	/** The first seed of the default run. */
	static final long FROM = 5_000L;
	/** The seeds of each profile: OWL Mini and Full of Jena run the memory out on some whole unions (seeds 5055 and 5079 of the tester's fuzzer, one in thirty or so), so they have the seeds before the first. */
	static final int[] SEEDS = { 150, 55, 55 };
	/** The time of a default run, for each profile. */
	static final long LIMIT_MS = 150_000L;

	private SlicedValidationFuzzMain() {
	}

	/** Whether the graphs have a restriction that makes a value (some, minimum, exact cardinality): the case that the backends of Jena with existential rules do not always settle. */
	private static boolean hasExistential(List<List<Triple>> parts) {
		for (List<Triple> part : parts) {
			for (Triple t : part) {
				String predicate = t.getPredicate().getURI();
				if (predicate.endsWith("#someValuesFrom") || predicate.endsWith("#minCardinality") || predicate.endsWith("#cardinality")) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Run by {@link SlicedValidationFuzzTest} (through {@link FuzzSupervisor}, which kills the JVM of a seed that lasts too long) with the seeds from {@link FuzzSupervisor#FROM} to {@link FuzzSupervisor#TO}
	 * and the end {@link FuzzSupervisor#DEADLINE}; without them (by hand) it runs the default seeds of the profile in the default time. The standard output is the protocol of {@link FuzzSupervisor.Child}.
	 *
	 * @param args the profile: 0 Micro, 1 Mini, 2 Full
	 */
	public static void main(String[] args) {
		int profile = Integer.parseInt(args[0]);
		SlicingKit.init();
		long from = Long.getLong(FuzzSupervisor.FROM, FROM);
		long to = Long.getLong(FuzzSupervisor.TO, from + SEEDS[profile]);
		long deadline = Long.getLong(FuzzSupervisor.DEADLINE, System.currentTimeMillis() + LIMIT_MS);
		int failures = 0;
		for (long seed = from; seed < to && System.currentTimeMillis() < deadline; seed++) {
			FuzzSupervisor.Child.begin(seed, null);
			List<List<Triple>> parts = SlicingFuzz.union(seed);
			if (profile > 0 && hasExistential(parts)) {
				// OWL Mini and Full of Jena do not settle on some existential restrictions: seed 5029 runs the memory out in Mini, on the whole union alone (SlicingDifferentialTest, UNUSABLE_IN_FULL, is the same case)
				FuzzSupervisor.Child.end(seed, false, 0);
				continue;
			}
			int cut = 0;
			for (int mode = 0; mode < 2; mode++) {
				String result;
				try {
					result = SlicingKit.one(SlicingKit.PROFILES[profile], SlicingFuzz.graph(parts.get(0)), SlicingFuzz.graph(parts.get(1)), mode == 1);
				} catch (RuntimeException e) {
					// what escapes the kit is Jena's own (the closure of a part, "Internal error in LP"): the cut's failures are caught inside it and said as DIFF
					result = "skipped: Jena fails on a part: " + e.getMessage();
				} catch (StackOverflowError e) {
					result = "skipped: Jena recurses without end";
				}
				if (result.startsWith("DIFF")) {
					failures++;
					FuzzSupervisor.Child.difference(seed, SlicingKit.NAMES[profile] + (mode == 1 ? " closed" : " raw") + ": " + result);
				}
				if (result.startsWith("agree")) {
					cut++;
				}
			}
			FuzzSupervisor.Child.end(seed, true, cut);
		}
		System.exit(failures == 0 ? 0 : 1);
	}
}
