/*
 * SPDX-License-Identifier: MIT
 * CounterpartsDiamondMeasure.java - how many counterparts are born, and what a complete evaluation costs, on diamonds of citations.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.io.IOException;
import java.lang.ref.Reference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.apache.jena.query.QueryCancelledException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Not a test of correctness: a measurement, run by hand with {@code -Ddiamonds.measure=true}. Ignored unless the property is set, so the
 * suite does not run it.
 *
 * <p>A diamond: two worlds, an account of the first reporter and an account of the second, cite the same gazette, and a third world, the
 * desk that the publisher believes, cites the two accounts. So the desk believes that the first reporter believes the gazette and that the
 * second reporter believes it too. Counterparts are born per context (E04), so the gazette is born once for every path that leads to it.
 * Diamonds in series put the next diamond on the gazette of the previous one: depth is the number of diamonds in series, width is the number
 * of accounts between a desk and the next one (a diamond has width 2). The paths from the publisher to the last gazette are
 * {@code width^depth}.
 *
 * <p>For each reasoner and each width the depth grows from 1 until an evaluation takes more than {@code diamonds.stopSeconds}, so that no
 * evaluation reaches the cap of a request ({@code dec:queryTimeout}, 60 s, which the dataset of the measurement has too). The evaluation
 * measured is the first query after the load, which is the complete evaluation; a counter of the counterparts of the graph
 * {@code dec:counterparts} is its answer. Properties (all optional): {@code diamonds.maxDepth} (default 8), {@code diamonds.maxWidth}
 * (default 6), {@code diamonds.repetitions} (default 3; a measurement over the stop time is not repeated), {@code diamonds.stopSeconds}
 * (default 10), {@code diamonds.reasoners} (default {@code owl,rdfs}), {@code diamonds.counterparts} ({@code true}, {@code false} or
 * {@code auto}, default {@code true}), {@code diamonds.out} (a file the tab-separated lines are appended to; surefire does not always show
 * the output), {@code diamonds.shared} (default false: every desk and account declares the shared world {@code :sh}, so that each citation receives something and counterparts exist). A heap as large as the data needs ({@code -DargLine=-Xmx8g}) and one Java process at a time.
 */
@EnabledIfSystemProperty(named = "diamonds.measure", matches = "true")
class CounterpartsDiamondMeasure {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String COUNT_COUNTERPARTS = "SELECT (COUNT(DISTINCT ?c) AS ?n) WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?w } }";
	private static final String HEADER = "reasoner\tcounterparts\tdepth\twidth\tworlds\tborn\trepetitions\tmedian_eval_ms\tmin_ms\tmax_ms\tmedian_load_ms\tmedian_heap_mb\tnote";

	/**
	 * The graph names and the citations of a chain of diamonds.
	 *
	 * @param depth the number of diamonds in series, at least 1
	 * @param width the number of accounts between a desk and the next one, at least 2
	 * @param counterparts the value of {@code dec:useCounterparts}
	 * @return the TriG: the publisher believes {@code :Desk0}; every desk is cited by the accounts of the desk before it
	 */
	static String chainOfDiamonds(int depth, int width, String counterparts) {
		StringBuilder data = new StringBuilder(GOV).append(t("[] dec:useCounterparts " + counterparts));
		// with diamonds.shared=true every citation receives a shared world, so the counterparts exist; without it none is born after the fusion
		boolean shared = Boolean.getBoolean("diamonds.shared");
		String shares = shared ? t(":sh a dec:sharedWorld") : "";
		data.append(t(":Publisher :believes :Desk0"));
		if (shared) {
			data.append(world(":sh", t(":rule :v :shared")));
		}
		for (int level = 0; level < depth; level++) {
			StringBuilder desk = new StringBuilder(content("Desk" + level)).append(shares);
			for (int reporter = 1; reporter <= width; reporter++) {
				desk.append(t(":Reporter" + reporter + "OfDesk" + level + " :believes :Account" + reporter + "OfDesk" + level));
			}
			data.append(world(":Desk" + level, desk.toString()));
			for (int reporter = 1; reporter <= width; reporter++) {
				String account = "Account" + reporter + "OfDesk" + level;
				data.append(world(":" + account, content(account) + shares + t(":Editor" + reporter + "OfDesk" + level + " :believes :Desk" + (level + 1))));
			}
		}
		data.append(world(":Desk" + depth, content("Desk" + depth) + t(":Desk" + depth + " a :Newspaper")));
		return data.toString();
	}

	/** What every world holds for the backend to work on: a class, an axiom and an individual. */
	private static String content(String name) {
		return t(":Reporter rdfs:subClassOf :Person") + t(":Person owl:disjointWith :Machine") + t(":Author" + name + " a :Reporter");
	}

	/** The result of one evaluation. */
	private record Run(long evaluationMs, long loadMs, long heapMb, int born) {
	}

	/**
	 * Loads the data in a new dataset and runs the complete evaluation once.
	 *
	 * @param profile the backend
	 * @param data the TriG
	 * @return the times, the memory the dataset holds after the evaluation and the counterparts born; the evaluation time is the cap if the request was cancelled and the number born is -1
	 */
	private static Run run(Profile profile, String data) {
		Harness.beginCase();
		// the thread keeps the evaluation of its last query: a small one takes the place of the big one before the heap is read
		Harness.fresh(profile).load(t(":Gazette a :Newspaper")).rows(COUNT_COUNTERPARTS);
		System.gc();
		long before = usedHeap();
		long start = System.nanoTime();
		Harness h = Harness.fresh(profile).load(data);
		long loaded = System.nanoTime();
		int born;
		try {
			String row = h.rows(COUNT_COUNTERPARTS).iterator().next();
			born = Integer.parseInt(row.replaceAll("^\\?n=\"?(\\d+).*$", "$1"));
		} catch (QueryCancelledException e) {
			born = -1;
		}
		long evaluated = System.nanoTime();
		System.gc();
		long heap = (usedHeap() - before) / (1024 * 1024);
		Reference.reachabilityFence(h);
		return new Run((evaluated - loaded) / 1_000_000, (loaded - start) / 1_000_000, heap, born);
	}

	private static long usedHeap() {
		return Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
	}

	private static long median(List<Long> values) {
		List<Long> sorted = new ArrayList<>(values);
		sorted.sort(null);
		return sorted.get(sorted.size() / 2);
	}

	private static void report(String line) throws IOException {
		System.out.println("MEASURE " + line);
		String out = System.getProperty("diamonds.out");
		if (out != null) {
			Files.writeString(Path.of(out), line + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		}
	}

	/** Measures every width and every depth for each reasoner, and stops each series of depths at the first evaluation over the stop time. */
	@Test
	void measure() throws IOException {
		int maxDepth = Integer.getInteger("diamonds.maxDepth", 8);
		int maxWidth = Integer.getInteger("diamonds.maxWidth", 6);
		int repetitions = Integer.getInteger("diamonds.repetitions", 3);
		long stopMs = Long.getLong("diamonds.stopSeconds", 10) * 1000;
		String counterparts = System.getProperty("diamonds.counterparts", "true");
		assertTrue(Arrays.asList("true", "false", "auto").contains(counterparts), "diamonds.counterparts is true, false or auto");
		report(HEADER);
		for (String name : System.getProperty("diamonds.reasoners", "owl,rdfs").split(",")) {
			Profile profile = "rdfs".equals(name) ? Profile.IR : Profile.IO;
			for (int width = 2; width <= maxWidth; width++) {
				for (int depth = 1; depth <= maxDepth; depth++) {
					String data = chainOfDiamonds(depth, width, counterparts);
					List<Long> evaluations = new ArrayList<>();
					List<Long> loads = new ArrayList<>();
					List<Long> heaps = new ArrayList<>();
					int born = 0;
					for (int repetition = 0; repetition < repetitions; repetition++) {
						Run run = run(profile, data);
						evaluations.add(run.evaluationMs());
						loads.add(run.loadMs());
						heaps.add(run.heapMb());
						born = run.born();
						if (run.evaluationMs() > stopMs) {
							break;
						}
					}
					long slowest = evaluations.stream().max(Long::compare).get();
					String note = born < 0 ? "cancelled by the cap" : slowest > stopMs ? "over the stop time, series stopped" : "";
					report(String.join("\t", name, counterparts, String.valueOf(depth), String.valueOf(width), String.valueOf(depth + 1 + depth * width), String.valueOf(born),
						String.valueOf(evaluations.size()), String.valueOf(median(evaluations)), String.valueOf(Collections.min(evaluations)), String.valueOf(slowest),
						String.valueOf(median(loads)), String.valueOf(median(heaps)), note));
					if (!note.isEmpty()) {
						break;
					}
				}
			}
		}
	}
}
