/*
 * SPDX-License-Identifier: MIT
 * GridMeasure.java - one cell of the grid 2.0 against 1.0, and the comparison of two answers for the completeness.
 */
package org.w3id.conjectures;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.riot.system.StreamRDF;
import org.apache.jena.riot.system.StreamRDFWriter;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.Quad;

/**
 * One cell of the grid that compares the reasoner 2.0 with the 1.0 on the Renaissance paintings, run as a program so that every cell has a JVM of its own, cold, and its own peak of memory.
 * Run by {@code reasoner/bench/grid/run-grid.py}, which sets the switches of the slicing as system properties. Arguments:
 * <ul>
 * <li>{@code cell <engine> <size> <config> <label> <cellFolder> [dumpFolder]}: one evaluation of the dataset of the size ({@code 2500}, {@code 5000} or {@code 10k}) with the controls of the
 * configuration ({@code A} none, {@code B} three {@code dec:closedFor}, {@code C} B and {@code dec:checkInconsistencies}), by the base reasoner {@code rdfs}, {@code micro}, {@code mini} or
 * {@code full}, in the JVM's first evaluation, which always counts (no warm-up run). The time is the one the 1.0 calls load: from the beginning of the loading (a new dataset, the quads added, the commit)
 * to the end of the first evaluation, all the worlds computed as {@link MeasureRunner} does, under the cap {@code grid.cap} seconds; the loading and the evaluation are also given apart, and the
 * reading of the TriG (which the load of the 1.0 included) is timed before them. Writes {@code <cellFolder>/<label>.cell} (the numbers: times, load average, counters, the seeded cases against {@code expected-e06-t005f.tsv}, what the slicing did);
 * with a {@code dumpFolder} also {@code <dumpFolder>/<label>.nq}, the answer (the default graph and every world) in N-Quads, not timed.</li>
 * <li>{@code compare <reference.nq> <cell.nq> <out>}: the completeness of a cell against a reference answer (the same dataset evaluated without the slicing, one run of Jena per world): for every graph,
 * the statements without blank nodes of the reference that the cell does not have, among them the ones that are not reflexive ({@code s p s}: an accident of the order in which Jena sees the nodes, which
 * the design of E08-T082a does not count as missing), the groups of blank nodes of the reference with no image in the cell ({@link BlankHomomorphism#lost}), and how many ground statements the cell has
 * more. The blank nodes are all taken as variables, since two JVMs read the data with different labels. Writes {@code <out>} as lines {@code key=value}.</li>
 * </ul>
 * Properties: {@code measure.data} (the folder {@code data} of {@code docs/paper/evaluation-dec-1.0}), {@code grid.cap} (seconds of the cap of the evaluation, 120). State: none.
 */
public final class GridMeasure {
	private static final Path DATA = Path.of(System.getProperty("measure.data", "evaluation/data"));
	private static final String DEC = "http://w3id.org/conjectures/";
	/** The switches of the reasoner that the cell records, to say how it was run. */
	private static final List<String> SWITCHES = List.of("dec.opt.slicing", "dec.opt.slicing.maxSlice", "dec.opt.slicing.threads", "dec.opt.slicing.slices", "dec.opt.slicing.onePass",
		"dec.opt.slicing.costGate", "dec.opt.slicing.sharedBase", "dec.opt.slicing.sharedBase.memo", "dec.opt.slicing.sharedBase.confirm", "dec.opt.slicing.auto", "dec.opt.fixedPoint", "dec.opt.parallelUnions", "dec.opt.parallelUnions.threads");

	private GridMeasure() {
	}

	/**
	 * Runs one cell or one comparison.
	 *
	 * @param args the mode and its arguments (see the class)
	 * @throws Exception when a file cannot be read or written
	 */
	public static void main(String[] args) throws Exception {
		org.apache.jena.sys.JenaSystem.init();
		try {
			switch (args[0]) {
				case "cell" -> cell(args[1], args[2], args[3], args[4], Path.of(args[5]), args.length > 6 ? Path.of(args[6]) : null);
				case "compare" -> compare(Path.of(args[1]), Path.of(args[2]), Path.of(args[3]));
				default -> throw new IllegalArgumentException("mode " + args[0]);
			}
		} catch (Throwable error) {
			error.printStackTrace();
			System.exit(1);
		}
		// the threads of an evaluation that went over the cap may still be running: the cell is over
		System.exit(0);
	}

	private static void cell(String engine, String size, String config, String label, Path out, Path dumpFolder) throws IOException {
		Files.createDirectories(out);
		int capSeconds = Integer.getInteger("grid.cap", 120);
		Map<String, Object> cell = new LinkedHashMap<>();
		cell.put("label", label);
		cell.put("engine", engine);
		cell.put("size", size);
		cell.put("config", config);
		cell.put("capSeconds", capSeconds);
		for (String name : SWITCHES) {
			cell.put(name, System.getProperty(name));
		}
		cell.put("java", System.getProperty("java.version"));
		cell.put("processors", Runtime.getRuntime().availableProcessors());
		cell.put("heapLimitMb", Runtime.getRuntime().maxMemory() >> 20);
		cell.put("loadStart", loadAverage());
		AtomicInteger slicedWorlds = new AtomicInteger();
		LongAdder slices = new LongAdder();
		AtomicInteger mostSlices = new AtomicInteger();
		Map<String, LongAdder> declined = new ConcurrentHashMap<>();
		Slicing.observer = plan -> {
			slicedWorlds.incrementAndGet();
			slices.add(plan.slices().size());
			mostSlices.accumulateAndGet(plan.slices().size(), Math::max);
		};
		Slicing.declined = why -> declined.computeIfAbsent(why.length() > 80 ? why.substring(0, 80) : why, k -> new LongAdder()).increment();
		long parseStart = System.nanoTime();
		// the engine "RDFS + SHACL + sameAs" reads the same dataset, plus the shapes that say its OWL axioms in SHACL
		List<Path> shapes = engine.equals(MeasureObservations.RDFSX) ? List.of(DATA.resolve("rdfs-shacl-sameas").resolve("renaissance-wd-" + size + "-shapes.trig")) : List.of();
		MeasureScenario.Payload payload = MeasureScenario.renaissance(DATA, size, config, shapes).payload();
		cell.put("parseMs", (System.nanoTime() - parseStart) / 1_000_000);
		cell.put("triples", payload.triples());
		MeasureObservations observations = new MeasureObservations(DATA);
		Consumer<Evaluation> reader = null;
		if (dumpFolder != null) {
			Files.createDirectories(dumpFolder);
			Path file = dumpFolder.resolve(label + ".nq");
			reader = evaluation -> dump(evaluation, file);
		}
		Run sample = run(payload, Measure20.reasoner(engine), capSeconds * 1000, observations, size, reader);
		cell.put("status", sample.error() == null ? "ok" : sample.error().startsWith("over the cap") ? "over-cap" : "error");
		cell.put("slicedWorlds", slicedWorlds.get());
		cell.put("slicesTotal", slices.sum());
		cell.put("slicesMost", mostSlices.get());
		Map<String, Long> reasons = new TreeMap<>();
		declined.forEach((why, count) -> reasons.put(why.replace('\t', ' ').replace('\n', ' '), count.sum()));
		cell.put("declined", reasons.toString());
		cell.put("validationPartitions", SlicedValidation.PARTITIONS.sum());
		cell.put("validationPartitionMs", SlicedValidation.PARTITION_NANOS.sum() / 1_000_000);
		cell.put("dec.opt.slicing.witnesses", Slicing.witnesses);
		WitnessMerge.Counters.snapshot().forEach(cell::put);
		ValidationCostGate.snapshot().forEach(cell::put);
		SliceLinks.snapshot().forEach(cell::put);
		if (sample.error() == null) {
			EvaluationStats stats = sample.stats();
			cell.put("loadMs", sample.loadMillis());
			cell.put("wallMs", sample.evalMillis());
			cell.put("totalMs", sample.loadMillis() + sample.evalMillis());
			cell.put("cpuMs", sample.cpuMillis());
			cell.put("loadAtEnd", sample.load());
			for (EvaluationStats.Phase phase : EvaluationStats.Phase.values()) {
				cell.put("phase." + phase.name().toLowerCase(), stats.millis(phase));
			}
			cell.put("statsTotalMs", stats.totalMillis());
			// the identification of the slices, apart from the rest: in the closure of the worlds (the sum of the threads when they run in parallel) and in the controls, and
			// the validations by the backend by kind, and what the cost gate chose
			for (EvaluationStats.Identification kind : EvaluationStats.Identification.values()) {
				cell.put("identification." + kind.name().toLowerCase() + ".ms", stats.identificationMillis(kind));
				cell.put("identification." + kind.name().toLowerCase() + ".n", stats.identifications(kind));
			}
			for (EvaluationStats.Validation kind : EvaluationStats.Validation.values()) {
				cell.put("validations." + kind.name().toLowerCase() + ".ms", stats.validationMillis(kind));
				cell.put("validations." + kind.name().toLowerCase() + ".n", stats.validations(kind));
			}
			cell.put("memoryHits", stats.memoryHits());
			cell.put("gate.cut", stats.gateCuts());
			cell.put("gate.whole", stats.gateWholes());
			cell.put("gate.probes", stats.gateProbes());
			// the unions made on other threads than the one of the evaluation: zero when the controls run on one thread
			cell.put("unionsAhead", stats.unionsAhead());
			cell.put("unionRuns", stats.unionRuns());
			// the memory of the pair verdicts: calls, answers from the memory and computations of the cut and of the comparison of the closed values
			cell.put("cuts.calls", stats.total(EvaluationStats.Counter.CUTS_CALLS));
			cell.put("cuts.hits", stats.total(EvaluationStats.Counter.CUTS_HITS));
			cell.put("cuts.computed", stats.total(EvaluationStats.Counter.CUTS_COMPUTED));
			cell.put("closedfor.calls", stats.total(EvaluationStats.Counter.CLOSEDFOR_CALLS));
			cell.put("closedfor.hits", stats.total(EvaluationStats.Counter.CLOSEDFOR_HITS));
			cell.put("closedfor.computed", stats.total(EvaluationStats.Counter.CLOSEDFOR_COMPUTED));
			// the subtrees (levels of controls) computed and reused, and the pairs that took the result of a pair of the same kind
			cell.put("subtrees.computed", stats.total(EvaluationStats.Counter.SUBTREES_COMPUTED));
			cell.put("subtrees.reused", stats.total(EvaluationStats.Counter.SUBTREES_REUSED));
			cell.put("pairs.shared", stats.total(EvaluationStats.Counter.PAIRS_SHARED));
			// the runs on slices made and taken from the memory of the slices
			cell.put("slices.closed", stats.total(EvaluationStats.Counter.SLICES_CLOSED));
			cell.put("slices.reused", stats.total(EvaluationStats.Counter.SLICES_REUSED));
			cell.put("slices.renamed", stats.total(EvaluationStats.Counter.SLICES_RENAMED));
			cell.put("projected.graphs", stats.total(EvaluationStats.Counter.PROJECTED_GRAPHS));
			cell.put("projected.triples", stats.total(EvaluationStats.Counter.PROJECTED_TRIPLES));
			cell.put("shared.citations", stats.total(EvaluationStats.Counter.SHARED_CITATIONS));
			cell.put("unshared.graphs", stats.total(EvaluationStats.Counter.UNSHARED_GRAPHS));
			cell.put("passes", stats.passes());
			cell.put("visits", stats.visits());
			cell.put("closures", stats.closures());
			cell.put("backendRuns", stats.backendRuns());
			cell.put("reused", stats.reused());
			cell.put("answerGraphs", sample.named());
			cell.put("answerTriples", sample.answerTriples());
			// the memory: the live heap at its peak after the collections (the primary measure, casi-2.0 section 7.2) and the sampled peak, an upper limit; usedAfterMb, the heap not collected, is gone
			cell.put("liveMb", sample.liveMb());
			cell.put("peakMb", sample.peakMb());
			// the counters of the levels of nesting: evaluations of the dataset, counterparts, and the counters per level that are not zero (level.<n>.<counter>)
			cell.put("evaluations", sample.evaluations());
			cell.put("counterparts", sample.counterparts());
			stats.levelCounters().forEach(cell::put);
			int agree = 0;
			int total = 0;
			List<String> kinds = new ArrayList<>();
			for (Map.Entry<String, MeasureObservations.Tally> kind : observations.tally(sample.answers(), engine).entrySet()) {
				MeasureObservations.Tally t = kind.getValue();
				if (kind.getKey().equals(MeasureObservations.COMPATIBLE)) {
					// the cases the engine can judge: given apart, they are not added to the others (they are counted in T1 to T4 already)
					cell.put("agreeCompatible", t.agree());
					cell.put("totalCompatible", t.total());
					kinds.add(kind.getKey() + ":" + t.agree() + "/" + t.total() + "(m" + t.missed() + ",s" + t.without() + ")");
					continue;
				}
				agree += t.agree();
				total += t.total();
				kinds.add(kind.getKey() + ":" + t.agree() + "/" + t.total() + "(m" + t.missed() + ",s" + t.without() + ")");
			}
			cell.put("agree", agree);
			cell.put("total", total);
			cell.put("kinds", String.join(" ", kinds));
			cell.put("seededCases", sample.answers().toString());
		} else {
			cell.put("error", sample.error().replace('\t', ' ').replace('\n', ' '));
		}
		cell.put("loadEnd", loadAverage());
		List<String> lines = new ArrayList<>();
		cell.forEach((key, value) -> lines.add(key + "=" + value));
		Files.write(out.resolve(label + ".cell"), lines, StandardCharsets.UTF_8);
		System.out.println(label + ": " + cell.get("status") + " " + cell.get("wallMs") + " ms");
	}

	/**
	 * What one cell gave.
	 *
	 * @param error why there is no evaluation (over the cap, or the message of the error), or null
	 * @param loadMillis from the new dataset to the end of the commit of the quads
	 * @param evalMillis the first evaluation
	 * @param cpuMillis the processor time of the JVM during the evaluation
	 * @param load the load average of one minute at the end of the evaluation
	 * @param stats the counters of the evaluation, null on an error
	 * @param named the graphs of the answer
	 * @param answerTriples the statements of the answer
	 * @param liveMb the most heap in use right after a collection while the dataset was loaded and evaluated (the live data, {@link MeasureRunner.Meter}), from the heap in use when the run began
	 * @param peakMb the most heap in use at any sample, garbage not yet collected included (an upper limit)
	 * @param evaluations the evaluations the dataset made
	 * @param counterparts the counterparts of the answers (asking for them builds the index of the counterparts, which the counters per level read)
	 * @param answers the seeded cases asked after the evaluation
	 */
	private record Run(String error, long loadMillis, long evalMillis, long cpuMillis, double load, EvaluationStats stats, int named, long answerTriples, long liveMb, long peakMb, int evaluations, long counterparts,
			Map<String, Boolean> answers) {
	}

	/**
	 * The run of {@link MeasureRunner} (a fresh dataset and base reasoner, the quads added in one write transaction, the evaluation in a read transaction with every world computed), with the
	 * loading timed too, which {@link MeasureRunner} leaves out: the 1.0 timed the whole load, so the two are put side by side. Not timed: the count of the answers, the seeded cases and the dump.
	 */
	private static Run run(MeasureScenario.Payload payload, Reasoner reasoner, int capMillis, MeasureObservations observe, String size, Consumer<Evaluation> reader) {
		// the dataset keeps itself in a static field: an empty one takes the place of the last run's
		new DecDataset(null, false, false, 0, reasoner, "0").close();
		System.gc();
		Runtime heap = Runtime.getRuntime();
		long base = heap.totalMemory() - heap.freeMemory();
		MeasureRunner.Meter meter = new MeasureRunner.Meter();
		meter.start();
		String before = System.getProperty("dec.eagerWorlds");
		System.setProperty("dec.eagerWorlds", "true");
		DecDataset dataset = null;
		try {
			var os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
			long start = System.nanoTime();
			dataset = new DecDataset(null, false, false, capMillis, reasoner, "0");
			dataset.begin(ReadWrite.WRITE);
			for (Quad quad : payload.quads()) {
				dataset.add(quad);
			}
			dataset.commit();
			dataset.end();
			long loaded = System.nanoTime();
			long cpuStart = os.getProcessCpuTime();
			dataset.begin(ReadWrite.READ);
			Evaluation evaluation;
			try {
				evaluation = dataset.evaluation();
			} finally {
				dataset.end();
			}
			long done = System.nanoTime();
			meter.stop();
			long cpu = (os.getProcessCpuTime() - cpuStart) / 1_000_000;
			double load = loadAverage();
			long answers = evaluation.defaultView().size();
			for (Node name : evaluation.graphNames()) {
				answers += evaluation.namedView(name).size();
			}
			long counterparts = MeasureRunner.count(dataset);
			Map<String, Boolean> answered = observe.ask(dataset, size);
			if (reader != null) {
				reader.accept(evaluation);
			}
			return new Run(null, (loaded - start) / 1_000_000, (done - loaded) / 1_000_000, cpu, load, evaluation.stats(), evaluation.graphNames().size(), answers, meter.live() >> 20,
				Math.max(0, meter.peak() - base) >> 20, dataset.evaluationsMade(), counterparts, answered);
		} catch (Deadline.Expired expired) {
			return new Run("over the cap of " + capMillis / 1000 + " s", 0, 0, 0, 0, null, 0, 0, 0, 0, 0, 0, null);
		} catch (RuntimeException | OutOfMemoryError error) {
			return new Run(error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage()), 0, 0, 0, 0, null, 0, 0, 0, 0, 0, 0, null);
		} finally {
			meter.stop();
			if (before == null) {
				System.clearProperty("dec.eagerWorlds");
			} else {
				System.setProperty("dec.eagerWorlds", before);
			}
			if (dataset != null) {
				dataset.close();
			}
		}
	}

	/** The answer in N-Quads: the default graph and every world, the way the evaluation gives them. */
	private static void dump(Evaluation evaluation, Path file) {
		try (OutputStream stream = new BufferedOutputStream(Files.newOutputStream(file), 1 << 16)) {
			StreamRDF writer = StreamRDFWriter.getWriterStream(stream, Lang.NQUADS);
			writer.start();
			evaluation.defaultView().find().forEachRemaining(t -> writer.quad(Quad.create(Quad.defaultGraphIRI, t)));
			for (Node name : evaluation.graphNames()) {
				evaluation.namedView(name).find().forEachRemaining(t -> writer.quad(Quad.create(name, t)));
			}
			writer.finish();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static double loadAverage() {
		return ManagementFactory.getOperatingSystemMXBean().getSystemLoadAverage();
	}

	/** What the comparison found in one graph. */
	private record Found(int reference, int cell, int missingGround, int missingNotReflexive, int extraGround, String blankGroup, List<Triple> samples) {
	}

	private static void compare(Path reference, Path cell, Path out) throws IOException {
		DatasetGraph ref = RDFDataMgr.loadDatasetGraph(reference.toString());
		DatasetGraph got = RDFDataMgr.loadDatasetGraph(cell.toString());
		Set<Node> names = new LinkedHashSet<>();
		ref.listGraphNodes().forEachRemaining(names::add);
		got.listGraphNodes().forEachRemaining(names::add);
		Map<String, Found> found = new LinkedHashMap<>();
		found.put("(default graph)", compareGraphs(ref.getDefaultGraph(), got.getDefaultGraph()));
		for (Node name : names) {
			found.put(name.toString(), compareGraphs(ref.getGraph(name), got.getGraph(name)));
		}
		int onlyInReference = 0;
		int onlyInCell = 0;
		int missingGround = 0;
		int missingNotReflexive = 0;
		int extraGround = 0;
		int graphsMissing = 0;
		int graphsLostBlank = 0;
		int graphsUndecided = 0;
		long statements = 0;
		List<String> samples = new ArrayList<>();
		for (Map.Entry<String, Found> entry : found.entrySet()) {
			Found f = entry.getValue();
			statements += f.reference();
			onlyInReference += f.cell() == 0 && f.reference() > 0 ? 1 : 0;
			onlyInCell += f.reference() == 0 && f.cell() > 0 ? 1 : 0;
			missingGround += f.missingGround();
			missingNotReflexive += f.missingNotReflexive();
			extraGround += f.extraGround();
			graphsMissing += f.missingNotReflexive() > 0 ? 1 : 0;
			graphsLostBlank += f.blankGroup().equals("lost") ? 1 : 0;
			graphsUndecided += f.blankGroup().equals("undecided") ? 1 : 0;
			for (Triple t : f.samples()) {
				if (samples.size() < 20) {
					samples.add("sample=" + entry.getKey() + " " + t);
				}
			}
		}
		List<String> lines = new ArrayList<>();
		lines.add("graphs=" + found.size());
		lines.add("referenceStatements=" + statements);
		lines.add("graphsOnlyInReference=" + onlyInReference);
		lines.add("graphsOnlyInCell=" + onlyInCell);
		lines.add("missingGround=" + missingGround);
		lines.add("missingNotReflexive=" + missingNotReflexive);
		lines.add("graphsWithMissingNotReflexive=" + graphsMissing);
		lines.add("graphsWithLostBlankGroup=" + graphsLostBlank);
		lines.add("graphsUndecided=" + graphsUndecided);
		lines.add("extraGround=" + extraGround);
		lines.addAll(samples);
		Files.write(out, lines, StandardCharsets.UTF_8);
		System.out.println(String.join("\n", lines.subList(0, 10)));
	}

	/** One graph of the reference against the same graph of the cell; the statement that says when the build was made is not compared (it is a note of the jar, not of the inference). */
	private static Found compareGraphs(Graph reference, Graph cell) {
		Set<Triple> r = withoutBuildTime(reference);
		Set<Triple> c = withoutBuildTime(cell);
		int missingGround = 0;
		int missingNotReflexive = 0;
		int extraGround = 0;
		List<Triple> samples = new ArrayList<>();
		List<Triple> withBlanks = new ArrayList<>();
		for (Triple t : r) {
			if (hasBlank(t)) {
				withBlanks.add(t);
			} else if (!c.contains(t)) {
				missingGround++;
				if (!t.getSubject().equals(t.getObject())) {
					missingNotReflexive++;
					if (samples.size() < 5) {
						samples.add(t);
					}
				}
			}
		}
		for (Triple t : c) {
			if (!hasBlank(t) && !r.contains(t)) {
				extraGround++;
			}
		}
		String blank = "none";
		if (!withBlanks.isEmpty()) {
			try {
				blank = BlankHomomorphism.lost(withBlanks, c, Set.of()).isEmpty() ? "ok" : "lost";
			} catch (RuntimeException e) {
				// the search of the map ran out of its steps: not decided, and said so
				blank = "undecided";
			}
		}
		return new Found(r.size(), c.size(), missingGround, missingNotReflexive, extraGround, blank, samples);
	}

	private static Set<Triple> withoutBuildTime(Graph graph) {
		Set<Triple> statements = new HashSet<>();
		graph.find().forEachRemaining(t -> {
			if (!t.getPredicate().getURI().equals(DEC + "buildTime")) {
				statements.add(t);
			}
		});
		return statements;
	}

	private static boolean hasBlank(Triple t) {
		return t.getSubject().isBlank() || t.getObject().isBlank();
	}
}
