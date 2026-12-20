/*
 * SPDX-License-Identifier: MIT
 * MeasureResult.java - everything measured for one scenario with one base reasoner.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.ToLongFunction;

/**
 * The outcome of {@link Measure20} for one scenario and one base reasoner: the timed runs, the same evaluation in the default lazy mode, the run seen by the
 * {@link MeasureProbe} and the runs seen by the {@link MeasureSampler}. A plain holder of what {@link MeasureReport} prints. State: filled by {@link Measure20}, read after.
 */
final class MeasureResult {
	final MeasureScenario scenario;
	final String reasoner;
	/** Why there is nothing or less than usual (skipped, failed, a single run), or null. */
	String note;
	/** The time of the run that warmed the JVM up, or 0 when there was none. */
	long warmupMillis;
	final List<MeasureRunner.Sample> timed = new ArrayList<>();
	final List<MeasureRunner.Sample> lazy = new ArrayList<>();
	/** The answers of the seeded cases in the first run, null when they were not asked. */
	Map<String, Boolean> answers;
	/** The size of the paintings ({@code 2500}, {@code 5000}, {@code 10k}), or null for the other scenarios. */
	String size;
	/** The evaluation under the probe (OWL only), null when it was not made. */
	MeasureRunner.Sample probeSample;
	List<MeasureProbe.Closure> closures = List.of();
	List<MeasureProbe.Run> controlRuns = List.of();
	long[] emptyRuns = { 0, 0 };
	long[] otherRuns = { 0, 0 };
	long probeOverheadNanos;
	/** The samples of the sampler, by key, and how many runs they come from. */
	Map<String, Integer> sampled = Map.of();
	int samplerRuns;

	MeasureResult(MeasureScenario scenario, String reasoner) {
		this.scenario = scenario;
		this.reasoner = reasoner;
	}

	/** @return whether at least one timed run ended */
	boolean hasTimes() {
		return !timed.isEmpty();
	}

	/**
	 * The median of a figure over the timed runs.
	 *
	 * @param figure what to take from a run
	 * @return the median, 0 when there is no run
	 */
	long median(ToLongFunction<MeasureRunner.Sample> figure) {
		return median(timed, figure);
	}

	/**
	 * The median of a figure over some runs.
	 *
	 * @param samples the runs
	 * @param figure what to take from a run
	 * @return the median (the lower middle of an even number), 0 when there is no run
	 */
	static long median(List<MeasureRunner.Sample> samples, ToLongFunction<MeasureRunner.Sample> figure) {
		long[] values = samples.stream().mapToLong(figure).sorted().toArray();
		return values.length == 0 ? 0 : values[(values.length - 1) / 2];
	}

	/**
	 * The smallest value of a figure over the timed runs.
	 *
	 * @param figure what to take from a run
	 * @return the minimum, 0 when there is no run
	 */
	long min(ToLongFunction<MeasureRunner.Sample> figure) {
		return timed.stream().mapToLong(figure).min().orElse(0);
	}

	/**
	 * The largest value of a figure over the timed runs.
	 *
	 * @param figure what to take from a run
	 * @return the maximum, 0 when there is no run
	 */
	long max(ToLongFunction<MeasureRunner.Sample> figure) {
		return timed.stream().mapToLong(figure).max().orElse(0);
	}
}
