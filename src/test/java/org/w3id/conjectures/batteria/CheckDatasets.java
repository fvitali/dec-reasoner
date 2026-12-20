/*
 * SPDX-License-Identifier: MIT
 * CheckDatasets.java - opens the datasets of a robustness check and closes them when the check ends.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.LongFunction;
import java.util.stream.LongStream;

/**
 * The robustness tests open thousands of datasets. Each {@link org.w3id.conjectures.DecDataset} keeps a pool of threads for the evaluations
 * that have a time cap, which lives for a minute after the last request unless the dataset is closed: left open, the threads of the datasets
 * of these tests are still there when the next classes run, and they disturb the timing of the tests that depend on it (U07, which reads while
 * an update is applied). So a check opens its datasets here, and {@link #closeAll} closes them at its end.
 */
final class CheckDatasets {
	/** The cap of every request: far above what any of these datasets needs, so that a request that reaches it is a loop. */
	static final int CAP = 20_000;

	/** The datasets that the current thread opened since it last closed them. */
	private static final ThreadLocal<List<Harness>> OPENED = ThreadLocal.withInitial(ArrayList::new);

	/** Static holder, not instantiable. */
	private CheckDatasets() {
	}

	/**
	 * Prepares Jena for the datasets of a check. Jena's own initialisation must run before a reasoner is created (as in {@link Harness}),
	 * and each reasoner is created once here, on one thread: the datasets of a check run in parallel, and the first creation of a reasoner in
	 * two threads at once fails in Jena's lazy initialisation. Called from the static initialiser of each check; repeating it does nothing.
	 */
	static synchronized void prepareJena() {
		org.apache.jena.sys.JenaSystem.init();
		for (BaseReasoner reasoner : BaseReasoner.values()) {
			BaseReasoner.assemble(reasoner.uri());
		}
	}

	/**
	 * Opens an empty dataset, assembled from a configuration, with {@link #CAP} as {@code dec:queryTimeout}.
	 *
	 * @param reasoner the base reasoner
	 * @param option the value of {@code dec:useCounterparts}
	 * @return the harness of the dataset
	 */
	static Harness open(BaseReasoner reasoner, String option) {
		Harness.beginCase();
		Harness harness = HarnessFactories.wrap(BaseReasoner.assemble(reasoner.uri(), option, CAP));
		OPENED.get().add(harness);
		return harness;
	}

	/** Closes the datasets that the current thread opened. */
	static void closeAll() {
		OPENED.get().forEach(harness -> harness.dataset().close());
		OPENED.get().clear();
	}

	/**
	 * Runs a check on the datasets of the seeds, in parallel (they share nothing), and fails once, at the end, with every violation found
	 * and the first dataset that has one. An exception of the check is a violation; the datasets it opened are closed after each seed.
	 *
	 * @param seeds how many datasets
	 * @param check the check of the dataset of a seed, which returns its violations
	 * @param describe the text of the dataset of a seed, for the message of the first failure
	 */
	static void forEachSeed(int seeds, LongFunction<List<String>> check, LongFunction<String> describe) {
		forEachSeed(LongStream.range(0, seeds), check, describe);
	}

	/**
	 * Runs a check on the datasets of the given seeds, like {@link #forEachSeed(int, LongFunction, LongFunction)}.
	 *
	 * @param seeds the seeds of the datasets
	 * @param check the check of the dataset of a seed, which returns its violations
	 * @param describe the text of the dataset of a seed, for the message of the first failure
	 */
	static void forEachSeed(LongStream seeds, LongFunction<List<String>> check, LongFunction<String> describe) {
		Map<Long, List<String>> problems = new ConcurrentSkipListMap<>();
		seeds.parallel().forEach(seed -> {
			List<String> found = new ArrayList<>();
			try {
				found.addAll(check.apply(seed));
			} catch (RuntimeException | StackOverflowError e) {
				found.add("exception " + e + (e.getCause() == null ? "" : ", caused by " + e.getCause()) + " at " + java.util.Arrays.stream(e.getStackTrace()).limit(6).map(StackTraceElement::toString).toList());
			} finally {
				closeAll();
			}
			if (!found.isEmpty()) {
				problems.put(seed, found.stream().map(problem -> "seed " + seed + ": " + problem).toList());
			}
		});
		List<String> all = problems.values().stream().flatMap(List::stream).toList();
		String first = problems.isEmpty() ? "" : "\nfirst dataset, seed " + problems.keySet().iterator().next() + ":\n" + describe.apply(problems.keySet().iterator().next());
		assertTrue(all.isEmpty(), all.size() + " violation(s): " + all.stream().limit(5).toList() + first);
	}
}
