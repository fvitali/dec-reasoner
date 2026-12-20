/*
 * SPDX-License-Identifier: MIT
 * Diagnostics.java - what an evaluation did, written to the log when the configuration asks for it.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.jena.graph.Graph;

/**
 * The diagnostics of an evaluation, for understanding afterwards what happened when the memory or the time of an evaluation explode
 * (decision of the user of 2026-11-27: the means are in place, no investigation is started). Off by default: with
 * {@code dec:diagnostics true} every evaluation writes, through {@link DecLog#diagnostics}, one line for each step with its time and the memory
 * used before and after, one line for each pass of the discovery of worlds with the occurrences and the counterparts by type, the number of
 * copies of a context materialized and of closures of the backend computed with their size, the rounds of the identity, and at the end a
 * summary with the chain of citations of the largest occurrence. When the evaluation exceeds a threshold of memory
 * ({@code dec:diagnosticsMemoryMegabytes}) or of time ({@code dec:diagnosticsMilliseconds}), or ends in an {@link OutOfMemoryError}, a
 * summary of the state at that point is written, once.
 *
 * <p>Off, the cost is nothing but one test of a counter in {@link #tick} (called from {@link Deadline#check}) and one of a thread-local
 * in the calls that count: no line is built, no tree is walked. State: one instance per evaluation, reachable from the thread that evaluates
 * ({@link #begin}, {@link #current}); the only static state is the number of evaluations that are being diagnosed. Used by {@link Evaluation},
 * {@link Permeation}, {@link WorldRegistry} and {@link Deadline}.
 */
final class Diagnostics {
	/**
	 * What the configuration says.
	 *
	 * @param enabled {@code dec:diagnostics}
	 * @param memoryMegabytes the heap in use above which the state is summarized, or 0 for no threshold
	 * @param milliseconds the time of an evaluation above which the state is summarized, or 0 for no threshold
	 */
	record Options(boolean enabled, long memoryMegabytes, long milliseconds) {
		/** Diagnostics off. */
		static final Options OFF = new Options(false, 0, 0);

		Options {
			if (memoryMegabytes < 0 || milliseconds < 0) {
				throw new IllegalArgumentException("the thresholds of dec:diagnostics cannot be negative: " + memoryMegabytes + " MB, " + milliseconds + " ms");
			}
			if (!enabled && (memoryMegabytes != 0 || milliseconds != 0)) {
				throw new IllegalArgumentException("dec:diagnosticsMemoryMegabytes and dec:diagnosticsMilliseconds need dec:diagnostics true");
			}
		}
	}

	/** A step being timed; closing it writes its line. The one of a evaluation that is not diagnosed does nothing. */
	interface Step extends AutoCloseable {
		@Override
		void close();
	}

	private static final Step NO_STEP = () -> { };
	private static final Diagnostics NONE = new Diagnostics(Options.OFF);
	private static final AtomicInteger RUNNING = new AtomicInteger();
	private static final ThreadLocal<Diagnostics> CURRENT = new ThreadLocal<>();
	private static final double MEGABYTE = 1024.0 * 1024.0;

	private final Options options;
	private final long startNanos = System.nanoTime();
	private DecWorld watched;
	private String stepName = "start";
	private int closures;
	private long closureInput;
	private long closureOutput;
	private int copies;
	private long copied;
	private int identityRounds;
	private int passes;
	private boolean summarized;
	private final Map<String, int[]> perStep = new TreeMap<>();

	private Diagnostics(Options options) {
		this.options = options;
	}

	/**
	 * Starts the diagnostics of the evaluation that the current thread is about to run; call {@link #end} when it is over.
	 *
	 * @param options the configuration
	 * @return the diagnostics of the evaluation; one that does nothing when they are off
	 */
	static Diagnostics begin(Options options) {
		if (!options.enabled()) {
			return NONE;
		}
		Diagnostics diagnostics = new Diagnostics(options);
		CURRENT.set(diagnostics);
		RUNNING.incrementAndGet();
		DecLog.diagnostics("evaluation starts, memory " + usedMegabytes() + " MB of " + maxMegabytes() + " MB"
			+ (options.milliseconds() > 0 ? ", time threshold " + options.milliseconds() + " ms" : "")
			+ (options.memoryMegabytes() > 0 ? ", memory threshold " + options.memoryMegabytes() + " MB" : ""));
		return diagnostics;
	}

	/**
	 * The diagnostics of the evaluation that the current thread runs.
	 *
	 * @return the diagnostics, or one that does nothing
	 */
	static Diagnostics current() {
		if (RUNNING.get() == 0) {
			return NONE;
		}
		Diagnostics diagnostics = CURRENT.get();
		return diagnostics == null ? NONE : diagnostics;
	}

	/** Called at every check of the deadline: looks at the thresholds of the evaluation of the thread, if it is being diagnosed. */
	static void tick() {
		if (RUNNING.get() != 0) {
			Diagnostics diagnostics = CURRENT.get();
			if (diagnostics != null) {
				diagnostics.poll();
			}
		}
	}

	private boolean active() {
		return this != NONE;
	}

	/**
	 * Ends the evaluation: the summary, and the thread is not diagnosed any more.
	 *
	 * @param normally false when the evaluation did not give an answer; the summary says so
	 */
	void end(boolean normally) {
		if (!active()) {
			return;
		}
		try {
			if (normally || !summarized) {
				summary(normally ? "evaluation ends" : "evaluation ended without an answer");
			}
		} finally {
			CURRENT.remove();
			RUNNING.decrementAndGet();
		}
	}

	/**
	 * Makes the tree of worlds the one the summaries describe; the registry calls it as soon as the reality exists, so that a summary
	 * written while the tree is still being built describes what was built so far.
	 *
	 * @param root the reality occurrence
	 */
	void watch(DecWorld root) {
		if (active()) {
			watched = root;
		}
	}

	/**
	 * Starts timing a step.
	 *
	 * @param name what the step does
	 * @return the step; close it to write its line
	 */
	Step step(String name) {
		if (!active()) {
			return NO_STEP;
		}
		String previous = stepName;
		stepName = name;
		long start = System.nanoTime();
		double before = usedMegabytes();
		return () -> {
			long millis = (System.nanoTime() - start) / 1_000_000;
			DecLog.diagnostics("step " + name + ": " + millis + " ms, memory " + round(before) + " MB -> " + round(usedMegabytes()) + " MB");
			int[] total = perStep.computeIfAbsent(name, k -> new int[2]);
			total[0]++;
			total[1] += (int) Math.min(millis, Integer.MAX_VALUE);
			stepName = previous;
		};
	}

	/**
	 * Counts a closure of the backend.
	 *
	 * @param input the statements given to the backend
	 * @param output the statements of the closure
	 */
	void closure(long input, long output) {
		if (active()) {
			closures++;
			closureInput += input;
			closureOutput += output;
		}
	}

	/**
	 * Counts a copy of a context that was materialized as a graph of its own: the input of a world (its statements and those it receives)
	 * or the content of an occurrence.
	 *
	 * @param statements the statements copied
	 */
	void copy(long statements) {
		if (active()) {
			copies++;
			copied += statements;
		}
	}

	/** Counts one round of the identity applied again to what the backend derived. */
	void identityRound() {
		if (active()) {
			identityRounds++;
		}
	}

	/**
	 * Writes the line of a pass of the discovery of worlds, with what the tree holds after it.
	 *
	 * @param round the number of the pass, from 1
	 * @param grew whether the pass found something that asks for another one
	 * @param root the reality occurrence of the pass
	 */
	void pass(int round, boolean grew, DecWorld root) {
		if (active()) {
			passes = round;
			watched = root;
			DecLog.diagnostics("pass " + round + (grew ? " found something new" : " found nothing new") + ": " + describe(new Tree(root)));
		}
	}

	private void poll() {
		if (summarized) {
			return;
		}
		long millis = (System.nanoTime() - startNanos) / 1_000_000;
		boolean slow = options.milliseconds() > 0 && millis > options.milliseconds();
		boolean heavy = options.memoryMegabytes() > 0 && usedMegabytes() > options.memoryMegabytes();
		if (slow || heavy) {
			summarized = true;
			summary((slow ? "time threshold of " + options.milliseconds() + " ms exceeded" : "memory threshold of " + options.memoryMegabytes() + " MB exceeded")
				+ " in step " + stepName);
		}
	}

	/**
	 * Writes the summary of the state of an evaluation that ran out of memory, with what is still possible to compute without
	 * allocating much; the error is thrown again by the caller.
	 *
	 * @param error the error
	 */
	void outOfMemory(OutOfMemoryError error) {
		if (active()) {
			summarized = true;
			try {
				summary("OutOfMemoryError in step " + stepName + " (" + error.getMessage() + ")");
			} catch (Throwable inner) {
				DecLog.diagnostics("OutOfMemoryError in step " + stepName + " and the summary could not be written: " + inner);
			}
		}
	}

	private void summary(String reason) {
		long millis = (System.nanoTime() - startNanos) / 1_000_000;
		StringBuilder line = new StringBuilder("SUMMARY (").append(reason).append("): ").append(millis).append(" ms, ").append(passes).append(" passes of discovery, memory ")
			.append(usedMegabytes()).append(" MB of ").append(maxMegabytes()).append(" MB; ").append(copies).append(" copies of a context (")
			.append(copied).append(" statements), ").append(closures).append(" closures of the backend (").append(closureInput).append(" statements in, ")
			.append(closureOutput).append(" out), ").append(identityRounds).append(" rounds of identity");
		DecLog.diagnostics(line.toString());
		if (!perStep.isEmpty()) {
			StringBuilder steps = new StringBuilder("time by step:");
			perStep.forEach((name, total) -> steps.append(' ').append(name).append(' ').append(total[1]).append(" ms in ").append(total[0]).append(" runs;"));
			DecLog.diagnostics(steps.toString());
		}
		if (watched != null) {
			Tree tree = new Tree(watched);
			DecLog.diagnostics("tree: " + describe(tree));
			if (tree.largest != null) {
				DecLog.diagnostics("largest occurrence, " + tree.largestSize + " statements, citation chain: " + chain(tree.largest));
			}
		}
	}

	private static String describe(Tree tree) {
		return tree.occurrences + " occurrences below the reality (" + tree.counterparts + " counterparts, " + tree.circular + " circular, " + tree.nameless
			+ " without a name); by type " + tree.byType + ", counterparts by type " + tree.counterpartsByType;
	}

	/** The chain of contexts of a world from the reality down, each with the form or name it is cited with. */
	private static String chain(DecWorld world) {
		List<String> links = new ArrayList<>();
		for (DecWorld w = world; w != null; w = w.context()) {
			String name = w.origins().isEmpty() ? w.id() : w.origins().iterator().next().toString();
			links.add(name + (w.isCircular() ? " (circular)" : "") + " " + w.types());
		}
		StringBuilder text = new StringBuilder();
		for (int i = links.size() - 1; i >= 0; i--) {
			text.append(text.isEmpty() ? "" : " > ").append(links.get(i));
		}
		return text.toString();
	}

	/** What the tree of worlds holds at one moment: the occurrences and the counterparts, by type, and the largest occurrence. */
	private static final class Tree {
		int occurrences;
		int counterparts;
		int circular;
		int nameless;
		final Map<String, Integer> byType = new TreeMap<>();
		final Map<String, Integer> counterpartsByType = new TreeMap<>();
		DecWorld largest;
		long largestSize = -1;

		/** The occurrences counted: one that several contexts share is counted once. */
		private final Set<DecWorld> seen = Collections.newSetFromMap(new IdentityHashMap<>());

		Tree(DecWorld root) {
			walk(root, root);
		}

		private void walk(DecWorld world, DecWorld root) {
			for (DecWorld child : world.builtChildren().values()) {
				if (!seen.add(child)) {
					continue;
				}
				occurrences++;
				boolean counterpart = child.kind() != DecWorld.Kind.NAMED || world != root;
				if (counterpart) {
					counterparts++;
				}
				if (child.isCircular()) {
					circular++;
				}
				if (child.kind() == DecWorld.Kind.ANONYMOUS) {
					nameless++;
				}
				for (String type : child.types()) {
					byType.merge(type, 1, Integer::sum);
					if (counterpart) {
						counterpartsByType.merge(type, 1, Integer::sum);
					}
				}
				Graph content = child.core() != null ? child.core() : child.declared();
				long size = content.size();
				if (size > largestSize) {
					largestSize = size;
					largest = child;
				}
				walk(child, root);
			}
		}
	}

	private static double round(double value) {
		return Math.round(value * 10) / 10.0;
	}

	private static double usedMegabytes() {
		Runtime runtime = Runtime.getRuntime();
		return round((runtime.totalMemory() - runtime.freeMemory()) / MEGABYTE);
	}

	private static double maxMegabytes() {
		return round(Runtime.getRuntime().maxMemory() / MEGABYTE);
	}
}
