/*
 * SPDX-License-Identifier: MIT
 * MeasureSampler.java - where the time of an evaluation goes, by sampling the stack of the thread that evaluates.
 */
package org.w3id.conjectures;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * A sampler of the stack of the evaluating thread, for the parts of an evaluation that no counter of {@link EvaluationStats} separates: the comparisons of the controls
 * (consistency, closedFor, SHACL), the counterparts, the closures of the backend, the inference by statement of RDFS. Every {@value #INTERVAL_MS} ms it takes the stack of
 * the thread of the evaluation (the one named {@code dec-evaluation} when the dataset has a time cap, else the thread that asked) and, if the stack is inside
 * {@link Evaluation}, counts it under a key made of the phase (the class that {@code Evaluation} called: permeation, controls, counterparts...) and of what the stack
 * holds below it (the backend closure, an OWL check, the closedFor comparison, SHACL, the closure by statement of RDFS, a world computed late).
 *
 * <p>It does not change what it samples but it is not exact: the samples are taken when the thread reaches a safepoint, so a part that never reaches one is counted too
 * little, and a part shorter than the interval is seen only through repetition. The shares it gives are for orders of magnitude, and the exact ones are the phases of
 * {@link EvaluationStats}. State: the counts, written by the sampling thread and read after {@link #stop()}.
 */
final class MeasureSampler {
	/** The time between two samples. */
	static final int INTERVAL_MS = 5;
	private static final String PACKAGE = "org.w3id.conjectures.";
	private static final Map<String, String> PHASES = Map.ofEntries(
		Map.entry("Permeation", "permeation"), Map.entry("WorldRegistry", "tree"), Map.entry("Discovery", "discovery"), Map.entry("Counterparts", "counterparts"),
		Map.entry("WorldControls", "controls"), Map.entry("ClosureMemo", "memo"), Map.entry("AnswerVocabulary", "views"), Map.entry("OriginForms", "views"),
		Map.entry("Declarations", "declarations"), Map.entry("Identity", "identity"), Map.entry("NestedQualifications", "views"));

	private final Map<String, Integer> counts = new HashMap<>();
	private final Thread caller = Thread.currentThread();
	private volatile boolean running;
	private Thread sampler;
	private int samples;

	/** Starts sampling. */
	void start() {
		running = true;
		sampler = new Thread(this::sample, "measure-sampler");
		sampler.setDaemon(true);
		sampler.start();
	}

	/** Stops sampling and waits for the sampler to end. */
	void stop() {
		running = false;
		try {
			sampler.join();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/** @return the samples taken inside an evaluation */
	synchronized int samples() {
		return samples;
	}

	/** @return how many samples each key got; the keys are {@code phase > what the stack holds} */
	synchronized Map<String, Integer> counts() {
		return new HashMap<>(counts);
	}

	private void sample() {
		while (running) {
			for (Map.Entry<Thread, StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
				Thread thread = entry.getKey();
				if (thread == caller || "dec-evaluation".equals(thread.getName())) {
					String key = key(entry.getValue());
					if (key != null) {
						synchronized (this) {
							samples++;
							counts.merge(key, 1, Integer::sum);
						}
					}
				}
			}
			try {
				Thread.sleep(INTERVAL_MS);
			} catch (InterruptedException e) {
				return;
			}
		}
	}

	/**
	 * The key of a stack.
	 *
	 * @param stack the frames, the innermost first
	 * @return the key, or null when the stack is not inside {@link Evaluation}
	 */
	static String key(StackTraceElement[] stack) {
		int evaluation = -1;
		for (int i = 0; i < stack.length; i++) {
			if (stack[i].getClassName().equals(PACKAGE + "Evaluation") || stack[i].getClassName().startsWith(PACKAGE + "Evaluation$")) {
				evaluation = i;
				break;
			}
		}
		if (evaluation < 0) {
			return null;
		}
		String phase = "evaluation (own)";
		for (int i = evaluation - 1; i >= 0; i--) {
			String name = simple(stack[i]);
			if (name != null && !name.startsWith("Evaluation")) {
				phase = PHASES.getOrDefault(name, name);
				break;
			}
		}
		Set<String> classes = new java.util.HashSet<>();
		boolean shacl = false;
		boolean jena = false;
		for (int i = 0; i < evaluation; i++) {
			String name = simple(stack[i]);
			if (name != null) {
				classes.add(name);
			}
			shacl |= stack[i].getClassName().startsWith("org.apache.jena.shacl");
			jena |= stack[i].getClassName().startsWith("org.apache.jena.reasoner");
		}
		StringBuilder what = new StringBuilder();
		if (classes.contains("Permeation") && !phase.equals("permeation")) {
			what.append("world computed late > ");
		}
		if (classes.contains("Slicing") || classes.contains("SliceLinks") || classes.contains("SliceBridges")) {
			what.append("slicing: partition of the groups");
		} else if (classes.contains("SliceSchema")) {
			what.append("slicing: schema of the module");
		} else if (classes.contains("SlicedValidation")) {
			what.append("slicing: validation of the slices (rest)");
		} else if (classes.contains("OwlControl")) {
			what.append("OWL check");
		} else if (classes.contains("ClosedForControl")) {
			what.append("closedFor comparison");
		} else if (shacl || classes.contains("ShaclRun")) {
			what.append("SHACL");
		} else if (classes.contains("DeclaredDelusions")) {
			what.append("declared delusions");
		} else if (classes.contains("RdfsClosure")) {
			what.append("RDFS closure by statement");
		} else if (classes.contains("BackendClosure") || classes.contains("SchemaBinding")) {
			what.append(jena ? "backend closure (Jena rules)" : "backend closure (copy, compare)");
		} else if (jena) {
			what.append("Jena reasoner, other");
		} else if (classes.contains("WorldControls")) {
			what.append("control loop and diagnoses");
		} else {
			what.append("own");
		}
		return phase + " > " + what;
	}

	/** The simple name of the class of a frame if it is of the reasoner 2.0 and not of the bench, else null. */
	private static String simple(StackTraceElement frame) {
		String name = frame.getClassName();
		if (!name.startsWith(PACKAGE) || name.contains("Measure")) {
			return null;
		}
		String simple = name.substring(PACKAGE.length());
		int nested = simple.indexOf('$');
		return nested < 0 ? simple : simple.substring(0, nested);
	}
}
