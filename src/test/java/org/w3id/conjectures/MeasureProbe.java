/*
 * SPDX-License-Identifier: MIT
 * MeasureProbe.java - what the OWL backends do in an evaluation: runs per closure, time per run, and what the schema alone would cost.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.InfGraph;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMicroReasoner;
import org.apache.jena.reasoner.rulesys.OWLMicroReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasoner;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * Looks at what the OWL reasoners of Jena are asked in one evaluation, without touching the code of production: the base reasoner of the dataset is a subclass of the Jena
 * one that times each {@code bind} (and the preparation of the closure it starts, which is where the rules run), and {@link EvaluationStats#probe} tells when a closure of
 * {@link BackendClosure} is complete, so that the runs that made it are grouped. A subclass changes nothing the reasoner answers: the checks of the reasoner by class
 * ({@code instanceof}) hold, and the exact class is compared only for the RDFS and the generic rule reasoners, which are not wrapped (the RDFS one is closed by statement by
 * {@link RdfsClosure}, which does not ask Jena for a run; its time is seen by the {@link MeasureSampler}).
 *
 * <p>For each run that belongs to a closure it records the statements the run was given, how many of them are not the schema, the time of the run and the time that the
 * closure of the schema of that input alone takes (the statements about classes and properties, with the axioms of the reasoner: measured apart, three times, once for each
 * different schema, and kept out of the times of the run). That is the cost of the schema that every world pays again when its closure is made on its own.
 *
 * <p>State: the closures and runs recorded, written by the evaluating threads under a lock; {@link #begin()} clears them. One instance per measured run.
 */
final class MeasureProbe implements EvaluationStats.Probe {
	/** Who asked for the run: the closure of a world, a control, or another part. */
	enum Kind {
		CLOSURE, CONTROL, OTHER
	}

	/**
	 * One run of the backend.
	 *
	 * @param kind who asked for it
	 * @param input the statements it was given
	 * @param data how many of them are not schema
	 * @param bindNanos the time of the bind and of the preparation of the closure (the forward rules)
	 * @param schemaNanos the time the closure of the schema of the input takes alone, read in full, or 0 when it was not measured
	 * @param nanos the time of the run as the evaluation spends it: from the start of its bind to the start of the next run of the closure, or to the end of the closure for the
	 *        last one, without what the probe spent looking; it holds the reading of the closure, where the backward rules run, and what {@code BackendClosure} does with it. For a run that
	 *        belongs to no closure it is the time of the bind
	 */
	record Run(Kind kind, int input, int data, long bindNanos, long schemaNanos, long nanos) {
	}

	/** The runs that made one closure of the backend, in order: the first on the input, the next on what the earlier ones added. */
	record Closure(List<Run> runs) {
		long nanos() {
			return runs.stream().mapToLong(Run::nanos).sum();
		}

		long bindNanos() {
			return runs.stream().mapToLong(Run::bindNanos).sum();
		}
	}

	/** A run of a closure that is not complete yet: when it began, and how long the probe looked at it after it ended. */
	private record Pending(Run run, long start, long looked) {
	}

	private static final int SCHEMA_REPETITIONS = 3;

	private final boolean schemaEstimate;
	private final List<Closure> closures = new ArrayList<>();
	private final List<Run> controls = new ArrayList<>();
	private final ThreadLocal<List<Pending>> pending = ThreadLocal.withInitial(ArrayList::new);
	private final Map<Set<Triple>, Long> schemaCosts = new HashMap<>();
	private long emptyRuns;
	private long emptyNanos;
	private long otherRuns;
	private long otherNanos;
	private long overheadNanos;
	private boolean on;

	/**
	 * Creates a probe.
	 *
	 * @param schemaEstimate whether to measure the closure of the schema alone for each run (it makes the measured evaluation longer; the time is kept apart)
	 */
	MeasureProbe(boolean schemaEstimate) {
		this.schemaEstimate = schemaEstimate;
	}

	/** Starts recording: the listener of the closures is set and what was recorded is forgotten. */
	synchronized void begin() {
		closures.clear();
		controls.clear();
		pending.remove();
		emptyRuns = emptyNanos = otherRuns = otherNanos = overheadNanos = 0;
		on = true;
		EvaluationStats.probe(this);
	}

	/** Stops recording and switches the listener off. */
	synchronized void end() {
		on = false;
		EvaluationStats.probe(null);
	}

	@Override
	public void closureDone() {
		long end = System.nanoTime();
		List<Pending> runs = pending.get();
		if (!runs.isEmpty()) {
			List<Run> done = new ArrayList<>();
			for (int i = 0; i < runs.size(); i++) {
				Pending p = runs.get(i);
				long next = i + 1 < runs.size() ? runs.get(i + 1).start() : end;
				done.add(new Run(p.run().kind(), p.run().input(), p.run().data(), p.run().bindNanos(), p.run().schemaNanos(), Math.max(next - p.start() - p.looked(), p.run().bindNanos())));
			}
			synchronized (this) {
				closures.add(new Closure(List.copyOf(done)));
			}
			runs.clear();
		}
	}

	/** @return the closures recorded, each with its runs */
	synchronized List<Closure> closures() {
		return List.copyOf(closures);
	}

	/** @return the runs asked by the controls (consistency checks) */
	synchronized List<Run> controls() {
		return List.copyOf(controls);
	}

	/** @return how many runs were on the empty graph (the axioms of the reasoner), and their time in nanoseconds */
	synchronized long[] empty() {
		return new long[] { emptyRuns, emptyNanos };
	}

	/** @return how many runs were asked by neither a closure nor a control, and their time in nanoseconds */
	synchronized long[] other() {
		return new long[] { otherRuns, otherNanos };
	}

	/** @return the time spent looking at the runs (classifying the input, measuring the schema alone), which is not in any time above */
	synchronized long overheadNanos() {
		return overheadNanos;
	}

	/**
	 * Times one bind of a wrapped reasoner and records the run.
	 *
	 * @param input the graph the reasoner is bound to
	 * @param real the bind of the Jena reasoner
	 * @param bindOther the bind of the Jena reasoner for another graph, used for the schema alone
	 * @return what the Jena reasoner gave, already prepared
	 */
	InfGraph bound(Graph input, Supplier<InfGraph> real, Function<Graph, InfGraph> bindOther) {
		long start = System.nanoTime();
		InfGraph inf = real.get();
		inf.prepare();
		long nanos = System.nanoTime() - start;
		if (!on) {
			return inf;
		}
		long looking = System.nanoTime();
		Kind kind = caller();
		int size = 0;
		int data = 0;
		Graph schema = GraphFactory.createDefaultGraph();
		var found = input.find();
		try {
			while (found.hasNext()) {
				Triple t = found.next();
				size++;
				if (isSchema(t)) {
					schema.add(t);
				} else {
					data++;
				}
			}
		} finally {
			found.close();
		}
		long schemaNanos = kind == Kind.CLOSURE && size > 0 && schemaEstimate ? schemaCost(schema, bindOther) : 0;
		Run run = new Run(kind, size, data, nanos, schemaNanos, nanos);
		long looked = System.nanoTime() - looking;
		synchronized (this) {
			if (size == 0) {
				emptyRuns++;
				emptyNanos += nanos;
			} else if (kind == Kind.CLOSURE) {
				pending.get().add(new Pending(run, start, looked));
			} else if (kind == Kind.CONTROL) {
				controls.add(run);
			} else {
				otherRuns++;
				otherNanos += nanos;
			}
			overheadNanos += looked;
		}
		return inf;
	}

	/** The time of the closure of a schema alone: the median of three runs, measured once for each different schema. */
	private long schemaCost(Graph schema, Function<Graph, InfGraph> bindOther) {
		Set<Triple> key = schema.find().toSet();
		synchronized (schemaCosts) {
			Long known = schemaCosts.get(key);
			if (known != null) {
				return known;
			}
		}
		long[] times = new long[SCHEMA_REPETITIONS];
		for (int i = 0; i < times.length; i++) {
			long start = System.nanoTime();
			InfGraph closed = bindOther.apply(schema);
			closed.prepare();
			closed.find().forEachRemaining(t -> {
			});
			times[i] = System.nanoTime() - start;
		}
		Arrays.sort(times);
		synchronized (schemaCosts) {
			schemaCosts.put(key, times[times.length / 2]);
		}
		return times[times.length / 2];
	}

	/** Who is asking: the first frame of the reasoner 2.0 above the wrapper. */
	private static Kind caller() {
		String name = StackWalker.getInstance().walk(frames -> frames.map(StackWalker.StackFrame::getClassName)
			.filter(c -> c.startsWith("org.w3id.conjectures.") && !c.contains("Measure")).findFirst().orElse(""));
		if (name.endsWith(".BackendClosure")) {
			return Kind.CLOSURE;
		}
		return name.endsWith(".OwlControl") ? Kind.CONTROL : Kind.OTHER;
	}

	/** Whether a statement is about classes and properties (the schema), whatever the world: a rule of the schema, not of the data. */
	static boolean isSchema(Triple t) {
		if (!t.getPredicate().isURI()) {
			return false;
		}
		String uri = t.getPredicate().getURI();
		String rdfs = "http://www.w3.org/2000/01/rdf-schema#";
		String owl = "http://www.w3.org/2002/07/owl#";
		String rdf = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
		if (uri.startsWith(rdfs)) {
			return !Set.of("label", "comment", "seeAlso", "isDefinedBy").contains(uri.substring(rdfs.length()));
		}
		if (uri.startsWith(owl)) {
			return !Set.of("sameAs", "differentFrom").contains(uri.substring(owl.length()));
		}
		if (uri.equals(rdf + "first") || uri.equals(rdf + "rest")) {
			return true;
		}
		if (!uri.equals(rdf + "type") || !t.getObject().isURI()) {
			return false;
		}
		String type = t.getObject().getURI();
		return type.equals(rdfs + "Class") || type.equals(rdf + "Property") || type.startsWith(owl) && !type.equals(owl + "Thing") && !type.equals(owl + "Nothing");
	}

	/**
	 * The base reasoner of a measurement: the Jena reasoner of a profile with its binds timed by a probe.
	 *
	 * @param profile {@code micro}, {@code mini} or {@code full}
	 * @param probe the probe that records the runs
	 * @return the reasoner, a subclass of the Jena one
	 */
	static Reasoner timed(String profile, MeasureProbe probe) {
		return switch (profile) {
			case "micro" -> new TimedMicro(probe);
			case "mini" -> new TimedMini(probe);
			case "full" -> new TimedFull(probe);
			default -> throw new IllegalArgumentException("no timed reasoner for " + profile);
		};
	}

	/** OWL Micro with the binds timed. */
	private static final class TimedMicro extends OWLMicroReasoner {
		private final MeasureProbe probe;

		TimedMicro(MeasureProbe probe) {
			super(OWLMicroReasonerFactory.theInstance());
			this.probe = probe;
		}

		@Override
		public InfGraph bind(Graph data) {
			return probe.bound(data, () -> super.bind(data), other -> super.bind(other));
		}
	}

	/** OWL Mini with the binds timed. */
	private static final class TimedMini extends OWLMiniReasoner {
		private final MeasureProbe probe;

		TimedMini(MeasureProbe probe) {
			super(OWLMiniReasonerFactory.theInstance());
			this.probe = probe;
		}

		@Override
		public InfGraph bind(Graph data) {
			return probe.bound(data, () -> super.bind(data), other -> super.bind(other));
		}
	}

	/** OWL Full with the binds timed. */
	private static final class TimedFull extends OWLFBRuleReasoner {
		private final MeasureProbe probe;

		TimedFull(MeasureProbe probe) {
			super(OWLFBRuleReasonerFactory.theInstance());
			this.probe = probe;
		}

		@Override
		public InfGraph bind(Graph data) {
			return probe.bound(data, () -> super.bind(data), other -> super.bind(other));
		}
	}

	/**
	 * The makespan of closures on workers, by the rule of the longest first: an estimate of what the closures take when made in parallel.
	 *
	 * @param durations the time of each closure
	 * @param workers the number of workers
	 * @return the time at which the last worker ends
	 */
	static long makespan(List<Long> durations, int workers) {
		long[] load = new long[workers];
		for (long d : durations.stream().sorted((a, b) -> Long.compare(b, a)).collect(Collectors.toList())) {
			int least = 0;
			for (int i = 1; i < load.length; i++) {
				if (load[i] < load[least]) {
					least = i;
				}
			}
			load[least] += d;
		}
		return Arrays.stream(load).max().orElse(0);
	}
}
