/*
 * SPDX-License-Identifier: MIT
 * Measure20.java - the measurement bench of the reasoner 2.0: where the time of an evaluation goes.
 */
package org.w3id.conjectures;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.reasoner.rulesys.OWLMicroReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Not a test of correctness: a measurement, run by hand with {@code reasoner/bench/run-bench.sh} (which sets {@code -Dmeasure.run=true}), ignored by the suite. For every
 * scenario ({@link MeasureScenario}) and every base reasoner (RDFS as Jena's standard, OWL Micro, Mini and Full) it evaluates the dataset in a new dataset several times and
 * reports the median and the spread of the total time and of its phases ({@link EvaluationStats}), the size of what was evaluated and the memory
 * ({@link MeasureRunner}); then once under the {@link MeasureProbe} (runs of the OWL backends, schema alone against data) and some times under the {@link MeasureSampler}
 * (where the time goes in the parts no counter separates). {@link MeasureReport} writes the tables and the estimates of what each lever could save.
 *
 * <p>The JVM is warmed up by the first evaluation of each combination, which is not counted when it takes less than {@value #WARMUP_SECONDS} s; a longer one is counted as the
 * first timed run (the warming of the JVM is nothing against ten seconds, and a run more would double the cost). The number of timed runs is the one that fits the budget of the combination, between 1 and {@code measure.maxRuns}, and
 * at least 3 when an evaluation is short enough. A combination whose evaluation does not end (over the cap, or an error) is reported as such, and the bigger sizes of the same
 * configuration and reasoner are skipped.
 *
 * <p>Properties, all optional: {@code measure.out} (folder of the results, default {@code target/measure}), {@code measure.data} (the folder {@code data} of
 * {@code docs/paper/evaluation-dec-1.0}), {@code measure.families} ({@code renaissance,cost,diamonds}), {@code measure.sizes} ({@code 1250,2500,5000,10k}, the 1250 only if its dataset exists),
 * {@code measure.configs} ({@code A,B,C}: A inference only, B with {@code dec:closedFor}, C with also {@code dec:checkInconsistencies}), {@code measure.reasoners} ({@code rdfs,micro,mini,full}), {@code measure.maxRuns} (3), {@code measure.budget} (seconds of timed runs
 * for each combination, 40), {@code measure.cap} (seconds, the cap of one evaluation, 120 as in the fifth measure of the 1.0), {@code measure.capC} (the same for the configuration C, 600), {@code measure.profile} (probe and sampler, default true),
 * {@code measure.skip} (the {@code reasoner:configuration:size} combinations of the paintings left out, {@code *} for any, default {@code none}),
 * {@code measure.diamonds} (the diamonds, {@code depth}x{@code width}:{@code both|shared|noshared}, default {@code 8x3:both,10x4:noshared}: with a shared world the time grows by the width for each
 * diamond, and at 10x4 it is minutes), {@code measure.maxLoad} (load average of one minute under which the bench starts, 0 = not looked at; {@code measure.waitLoad} seconds to wait for it, 1800), {@code measure.total} (seconds the whole bench may take: a combination that would not fit is skipped, default 3300), {@code measure.profileLimit} (the probe and the sampler are only
 * run for evaluations up to this many seconds, default 40), {@code measure.lazy} (also time the default lazy mode, default false), {@code measure.quick} (a small bench to check that everything works, default false).
 */
@EnabledIfSystemProperty(named = "measure.run", matches = "true")
class Measure20 {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final int WARMUP_SECONDS = 10;
	private static final int SAMPLES_WANTED = 600;

	private final Path out = Path.of(System.getProperty("measure.out", "target/measure"));
	private final Path data = Path.of(System.getProperty("measure.data", "evaluation/data"));
	private final boolean quick = Boolean.getBoolean("measure.quick");
	private final List<String> families = list("measure.families", "renaissance,cost,diamonds");
	private final List<String> sizes = list("measure.sizes", quick ? "2500" : existingSizes());
	private final List<String> configs = list("measure.configs", quick ? "A" : "A,B,C");
	private final List<String> reasoners = list("measure.reasoners", "rdfs,micro,mini,full");
	private final int maxRuns = Integer.getInteger("measure.maxRuns", 3);
	private final int budgetSeconds = Integer.getInteger("measure.budget", quick ? 10 : 40);
	private final int capMillis = Integer.getInteger("measure.cap", 120) * 1000;
	private final int capMillisC = Integer.getInteger("measure.capC", 600) * 1000;
	private final boolean profile = !"false".equals(System.getProperty("measure.profile"));
	private final boolean lazy = Boolean.getBoolean("measure.lazy");
	private final List<String> skipped = Arrays.asList(System.getProperty("measure.skip", "none").split(","));
	private final long totalSeconds = Long.getLong("measure.total", quick ? 600 : 3300);
	private final long profileSeconds = Long.getLong("measure.profileLimit", 40);
	private final double maxLoad = Double.parseDouble(System.getProperty("measure.maxLoad", "0"));
	private final long waitLoadSeconds = Long.getLong("measure.waitLoad", 1800);
	private MeasureObservations observations;
	private final Set<String> failed = new HashSet<>();
	private final List<MeasureResult> results = new ArrayList<>();
	private final long begun = System.nanoTime();
	private final java.util.Map<String, Long> lastSeconds = new java.util.HashMap<>();
	private final java.util.Map<String, Long> lastTriples = new java.util.HashMap<>();

	/** The sizes of the paintings that have a dataset, in the order of size: 1250 was added by E08-T014a and may not be there. */
	private String existingSizes() {
		String sizes = "2500,5000,10k";
		return Files.exists(data.resolve("renaissance-wd-1250.trig")) ? "1250," + sizes : sizes;
	}

	private static List<String> list(String property, String fallback) {
		return Arrays.asList(System.getProperty(property, fallback).split(","));
	}

	/** Runs the whole bench and writes the tables. */
	@Test
	void measure() throws IOException {
		Files.createDirectories(out);
		observations = new MeasureObservations(data);
		waitForQuietMachine();
		Files.writeString(out.resolve("runs.tsv"), MeasureReport.RUNS_HEADER + "\n");
		for (MeasureScenario scenario : scenarios()) {
			for (String reasoner : reasoners) {
				measure(scenario, reasoner);
			}
		}
		MeasureReport.write(out.resolve("rapporto.md"), results, describe(), data.resolveSibling("..").resolve("misure-1.0.md").normalize(), observations);
		log("done in " + (System.nanoTime() - begun) / 1_000_000_000 + " s; report in " + out.resolve("rapporto.md"));
	}

	/**
	 * The scenarios in the order they are measured: the small ones first (the tests' scenarios), then the paintings by size ascending, so that when the time budget of the
	 * bench runs out the biggest sizes are the ones left out, and a failure of a size skips the bigger ones of the same configuration.
	 */
	private List<MeasureScenario> scenarios() {
		List<MeasureScenario> all = new ArrayList<>();
		if (families.contains("cost")) {
			all.add(MeasureScenario.worldsThatCiteEachOther(quick ? 4 : 12));
		}
		if (families.contains("diamonds")) {
			for (String shape : list("measure.diamonds", quick ? "3x2:both" : "8x3:both,10x4:noshared")) {
				String[] parts = shape.split("[x:]");
				int depth = Integer.parseInt(parts[0]);
				int width = Integer.parseInt(parts[1]);
				if (!parts[2].equals("shared")) {
					all.add(MeasureScenario.diamonds(depth, width, false));
				}
				if (!parts[2].equals("noshared")) {
					all.add(MeasureScenario.diamonds(depth, width, true));
				}
			}
		}
		if (families.contains("renaissance")) {
			for (String size : sizes) {
				for (String config : configs) {
					all.add(MeasureScenario.renaissance(data, size, config));
				}
			}
		}
		return all;
	}

	private void measure(MeasureScenario scenario, String name) throws IOException {
		MeasureResult result = new MeasureResult(scenario, name);
		results.add(result);
		String group = group(scenario, name);
		if (isSkipped(scenario, name)) {
			result.note = "not measured by default: too long for the time of the bench (a pilot run is in the report, `--skip none` includes it)";
			log(scenario + " " + name + ": " + result.note);
			return;
		}
		if (failed.contains(group)) {
			result.note = "skipped: a smaller size of the same configuration did not end";
			log(scenario + " " + name + ": " + result.note);
			return;
		}
		MeasureScenario.Payload payload = scenario.payload();
		long elapsed = (System.nanoTime() - begun) / 1_000_000_000;
		Long before = lastSeconds.get(group);
		long predicted = before == null ? 0 : Math.round(before * Math.pow((double) payload.triples() / lastTriples.get(group), 2));
		if (elapsed >= totalSeconds || elapsed + predicted >= totalSeconds) {
			result.note = "skipped: " + (elapsed >= totalSeconds ? "the time budget of the bench (" + totalSeconds + " s) was over" : "it would not fit in the time budget of the bench ("
				+ totalSeconds + " s): the size before took " + before + " s, about " + predicted + " s are expected");
			log(scenario + " " + name + ": " + result.note);
			return;
		}
		boolean paintings = scenario.family().equals("renaissance");
		result.size = paintings ? scenario.name().substring("wd-".length(), scenario.name().indexOf('/')) : null;
		int cap = capOf(scenario);
		if (before != null && predicted > 2L * cap / 1000) {
			result.note = "over the cap of " + cap / 1000 + " s, extrapolated and not run: the size before took " + before + " s, about " + predicted + " s are expected";
			failed.add(group);
			log(scenario + " " + name + ": " + result.note);
			return;
		}
		MeasureRunner.Sample first = MeasureRunner.run(payload, reasoner(name), cap, false, paintings ? observations : null, result.size);
		result.answers = first.answers();
		if (!first.ok()) {
			result.note = first.error();
			failed.add(group);
			log(scenario + " " + name + ": " + first.error());
			return;
		}
		long estimate = Math.max(first.wallMillis(), 1);
		lastSeconds.put(group, estimate / 1000);
		lastTriples.put(group, payload.triples());
		if (estimate < WARMUP_SECONDS * 1000L) {
			result.warmupMillis = estimate;
		} else {
			result.timed.add(first);
		}
		int wanted = (int) Math.max(1, Math.min(maxRuns, budgetSeconds * 1000L / estimate));
		if (estimate * 3 <= budgetSeconds * 1000L) {
			wanted = Math.max(wanted, Math.min(3, maxRuns));
		}
		while (result.timed.size() < wanted) {
			MeasureRunner.Sample sample = MeasureRunner.run(payload, reasoner(name), cap, false);
			if (!sample.ok()) {
				result.note = "a later run did not end: " + sample.error();
				break;
			}
			result.timed.add(sample);
		}
		if (result.timed.size() < 3 && result.note == null) {
			result.note = result.timed.size() + " run" + (result.timed.size() == 1 ? "" : "s") + ": the evaluation is too long for more in the budget";
		}
		for (int i = 0; i < result.timed.size(); i++) {
			Files.writeString(out.resolve("runs.tsv"), MeasureReport.runLine(result, i) + "\n", StandardOpenOption.APPEND);
		}
		long median = result.hasTimes() ? result.median(MeasureRunner.Sample::wallMillis) : estimate;
		if (lazy) {
			for (int i = 0; i < Math.min(3, Math.max(1, wanted)); i++) {
				MeasureRunner.Sample sample = MeasureRunner.run(payload, reasoner(name), cap, true);
				if (sample.ok()) {
					result.lazy.add(sample);
				}
			}
		}
		if (profile && median <= profileSeconds * 1000L) {
			probe(result, payload, name);
			sample(result, payload, name, median);
		}
		log(scenario + " " + name + ": median " + median + " ms over " + result.timed.size() + " runs" + (result.note == null ? "" : " (" + result.note + ")"));
	}

	/**
	 * With {@code measure.maxLoad} (the load average of one minute below which the machine is quiet; 0 does not look) waits, up to {@code measure.waitLoad} seconds (1800), for the
	 * load to fall under it, and fails if it does not: the times of a bench on a machine that other work shares are not a yardstick.
	 */
	private void waitForQuietMachine() throws IOException {
		if (maxLoad <= 0) {
			return;
		}
		java.lang.management.OperatingSystemMXBean os = java.lang.management.ManagementFactory.getOperatingSystemMXBean();
		long until = System.nanoTime() + waitLoadSeconds * 1_000_000_000L;
		while (os.getSystemLoadAverage() >= maxLoad) {
			if (System.nanoTime() > until) {
				throw new IllegalStateException("the load of the machine stayed at " + os.getSystemLoadAverage() + " (limit " + maxLoad + ") for " + waitLoadSeconds + " s: the bench was not run");
			}
			log("waiting for the load of the machine (" + os.getSystemLoadAverage() + ") to fall under " + maxLoad);
			try {
				Thread.sleep(30_000);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return;
			}
		}
	}

	/** The cap of one evaluation: the longer one for the configuration with all the controls, which the 1.0 could not reach. */
	private int capOf(MeasureScenario scenario) {
		return scenario.name().endsWith("/C") ? capMillisC : capMillis;
	}

	/** Whether a combination is in {@code measure.skip}: {@code reasoner:configuration:size} with {@code *} for any, which only the paintings have. */
	private boolean isSkipped(MeasureScenario scenario, String reasoner) {
		if (!scenario.family().equals("renaissance")) {
			return false;
		}
		String[] parts = scenario.name().substring("wd-".length()).split("/");
		for (String pattern : skipped) {
			String[] fields = pattern.split(":");
			if (fields.length == 3 && (fields[0].equals("*") || fields[0].equals(reasoner)) && (fields[1].equals("*") || fields[1].equals(parts[1])) && (fields[2].equals("*") || fields[2].equals(parts[0]))) {
				return true;
			}
		}
		return false;
	}

	/** One evaluation under the probe, for the OWL reasoners (RDFS is closed by statement, without asking Jena for runs). */
	private void probe(MeasureResult result, MeasureScenario.Payload payload, String name) {
		if (name.equals("rdfs")) {
			return;
		}
		MeasureProbe probe = new MeasureProbe(true);
		probe.begin();
		try {
			result.probeSample = MeasureRunner.run(payload, MeasureProbe.timed(name, probe), capOf(result.scenario), false);
		} finally {
			probe.end();
		}
		result.closures = probe.closures();
		result.controlRuns = probe.controls();
		result.emptyRuns = probe.empty();
		result.otherRuns = probe.other();
		result.probeOverheadNanos = probe.overheadNanos();
	}

	/** Evaluations under the sampler, as many as give enough samples (at most 3, and one only when an evaluation is long). */
	private void sample(MeasureResult result, MeasureScenario.Payload payload, String name, long median) {
		MeasureSampler sampler = new MeasureSampler();
		sampler.start();
		int runs = 0;
		try {
			while (runs < 3 && (runs == 0 || (median < 20_000 && sampler.samples() < SAMPLES_WANTED))) {
				MeasureRunner.run(payload, reasoner(name), capOf(result.scenario), false);
				runs++;
			}
		} finally {
			sampler.stop();
		}
		result.sampled = sampler.counts();
		result.samplerRuns = runs;
	}

	/** The configuration and the reasoner, which a failure of a size rules out for the bigger ones (the same for the other scenarios: each is its own group). */
	private static String group(MeasureScenario scenario, String reasoner) {
		String name = scenario.name();
		return scenario.family() + "/" + reasoner + "/" + (scenario.family().equals("renaissance") ? name.substring(name.indexOf('/') + 1) : name);
	}

	/** A new base reasoner: RDFS as Jena's standard one, the OWL ones as the reasoner creates them. */
	static Reasoner reasoner(String name) {
		return switch (name) {
			case "rdfs" -> ReasonerRegistry.getRDFSReasoner();
			case "micro" -> OWLMicroReasonerFactory.theInstance().create(null);
			case "mini" -> OWLMiniReasonerFactory.theInstance().create(null);
			case "full" -> ReasonerRegistry.getOWLReasoner();
			// RDFS and the equality of owl:sameAs as the rules of the user, created as dec creates a rule reasoner from dec:rulesFile; the SHACL shapes are data (GridMeasure loads them)
			case MeasureObservations.RDFSX -> BaseReasoners.create(BaseReasoners.RULES_REASONER,
				System.getProperty("measure.data", "evaluation/data") + "/rdfs-shacl-sameas/rdfs-sameas.rules", true);
			default -> throw new IllegalArgumentException("unknown reasoner " + name + ", use rdfs, micro, mini, full or rdfsx");
		};
	}

	private String describe() {
		return "Java " + System.getProperty("java.version") + " (" + System.getProperty("java.vm.name") + "), " + System.getProperty("os.name") + " " + System.getProperty("os.version")
			+ " " + System.getProperty("os.arch") + ", " + Runtime.getRuntime().availableProcessors() + " processors, heap limit " + (Runtime.getRuntime().maxMemory() >> 20) + " MB; sizes "
			+ sizes + ", configurations " + configs + ", reasoners " + reasoners + ", at most " + maxRuns + " runs and " + budgetSeconds + " s of timed runs per combination, cap of one evaluation "
			+ capMillis / 1000 + " s (" + capMillisC / 1000 + " s with all the controls), profile " + profile + ", lazy " + lazy;
	}

	private void log(String line) throws IOException {
		String text = (System.nanoTime() - begun) / 1_000_000_000 + " s  " + line;
		System.out.println("MEASURE " + text);
		Files.writeString(out.resolve("progress.log"), text + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
	}
}
