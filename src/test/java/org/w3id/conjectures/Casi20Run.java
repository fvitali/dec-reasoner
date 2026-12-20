/*
 * SPDX-License-Identifier: MIT
 * Casi20Run.java - runs the cells of the cases of the 2.0: evaluates a dataset, judges the cases, writes the counters of the work. No time is recorded: this is for correctness and for the smell test.
 */
package org.w3id.conjectures;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.apache.jena.query.ReadWrite;

/**
 * Runs a list of cells, one after the other in the same JVM, each on a new dataset. Arguments: {@code <jobs.tsv> <outFolder>}. A line of the jobs file is tab separated:
 * {@code label, baseSize (1250..10k), overlay (or -), engine, config (A, B, C), expected.tsv, noti.tsv (or -), capSeconds}. The dataset is the base file of the size, the overlay and the controls of
 * the configuration (as {@link MeasureScenario#renaissance}). For each job it writes {@code <label>.cell} (key=value: status, the counters of {@link EvaluationStats}, the per-level ones, how
 * many observables and cases agree) and {@code <label>.obs.tsv} (one line per observable). The time is not written. Property {@code measure.data}: the folder {@code data} of the evaluation of the 1.0.
 * State: none.
 */
public final class Casi20Run {
	private static final Path DATA = Path.of(System.getProperty("measure.data", "evaluation/data"));

	private Casi20Run() {
	}

	/**
	 * Runs the jobs.
	 *
	 * @param args the jobs file and the output folder
	 * @throws Exception when a file cannot be read or written
	 */
	public static void main(String[] args) throws Exception {
		org.apache.jena.sys.JenaSystem.init();
		Path out = Path.of(args[1]);
		Files.createDirectories(out);
		for (String line : Files.readAllLines(Path.of(args[0]))) {
			if (line.isBlank() || line.startsWith("#")) {
				continue;
			}
			String[] f = line.split("\t", -1);
			try {
				cell(f[0], f[1], f[2].equals("-") ? null : Path.of(f[2]), f[3], f[4], Path.of(f[5]), f[6].equals("-") ? null : Path.of(f[6]), Integer.parseInt(f[7]), out);
			} catch (Throwable error) {
				error.printStackTrace();
				Files.writeString(out.resolve(f[0] + ".cell"), "status=crash\nerror=" + error + "\n");
			}
			System.out.println(f[0] + " done");
		}
		System.exit(0);
	}

	static void cell(String label, String size, Path overlay, String engine, String config, Path expected, Path noti, int capSeconds, Path out) throws IOException {
		Casi20Observations judge = new Casi20Observations(expected, noti);
		Set<String> cases = overlay == null ? Set.of() : Casi20Observations.casesIn(overlay);
		MeasureScenario.Payload payload = MeasureScenario.renaissance(DATA, size, config, overlay == null ? List.of() : List.of(overlay)).payload();
		new DecDataset(null, false, false, 0, Measure20.reasoner(engine), "0").close();
		System.gc();
		String before = System.getProperty("dec.eagerWorlds");
		System.setProperty("dec.eagerWorlds", "true");
		Map<String, Object> cell = new LinkedHashMap<>();
		cell.put("label", label);
		cell.put("engine", engine);
		cell.put("size", size);
		cell.put("config", config);
		cell.put("overlay", overlay == null ? "-" : overlay.getFileName());
		cell.put("triples", payload.triples());
		cell.put("graphsLoaded", payload.graphs());
		cell.put("cases", cases.size());
		java.util.concurrent.atomic.AtomicInteger slicedWorlds = new java.util.concurrent.atomic.AtomicInteger();
		Map<String, java.util.concurrent.atomic.LongAdder> declined = new java.util.concurrent.ConcurrentHashMap<>();
		Slicing.observer = plan -> slicedWorlds.incrementAndGet();
		Slicing.declined = why -> declined.computeIfAbsent(why.length() > 80 ? why.substring(0, 80) : why, k -> new java.util.concurrent.atomic.LongAdder()).increment();
		cell.put("dec.opt.slicing", System.getProperty("dec.opt.slicing"));
		DecDataset dataset = null;
		List<Casi20Observations.Result> results = List.of();
		try {
			dataset = new DecDataset(null, false, false, capSeconds * 1000, Measure20.reasoner(engine), "0");
			dataset.begin(ReadWrite.WRITE);
			payload.quads().forEach(dataset::add);
			dataset.commit();
			dataset.end();
			dataset.begin(ReadWrite.READ);
			Evaluation evaluation;
			try {
				evaluation = dataset.evaluation();
			} finally {
				dataset.end();
			}
			results = judge.judge(dataset, cases, engine, config);
			// the cases F of the 1.0 in the same dataset, for the check that the new cases do not change their verdicts (casi-2.0 section 6.3)
			MeasureObservations seeded = new MeasureObservations(DATA);
			List<String> fKinds = new ArrayList<>();
			seeded.tally(seeded.ask(dataset, size), engine).forEach((kind, t) -> fKinds.add(kind + ":" + t.agree() + "/" + t.total() + "(m" + t.missed() + ",s" + t.without() + ")"));
			cell.put("fKinds", String.join(" ", fKinds));
			cell.put("counterparts", MeasureRunner.count(dataset));
			EvaluationStats stats = evaluation.stats();
			cell.put("status", "ok");
			cell.put("evaluations", dataset.evaluationsMade());
			cell.put("answerGraphs", evaluation.graphNames().size());
			long answers = evaluation.defaultView().size();
			for (var name : evaluation.graphNames()) {
				answers += evaluation.namedView(name).size();
			}
			cell.put("answerTriples", answers);
			cell.put("circles", dataset.getCircles().size());
			cell.put("visits", stats.visits());
			cell.put("closures", stats.closures());
			cell.put("backendRuns", stats.backendRuns());
			cell.put("passes", stats.passes());
			for (EvaluationStats.Phase phase : EvaluationStats.Phase.values()) {
				// the time of each phase, in milliseconds (the discovery of the reality with the axioms about the DEC vocabulary)
				cell.put("phase." + phase.name().toLowerCase(), stats.millis(phase));
			}
			cell.put("reused", stats.reused());
			cell.put("memoryHits", stats.memoryHits());
			cell.put("occurrences", stats.occurrences());
			cell.put("treesReused", stats.treesReused());
			cell.put("pairsToUnite", stats.pairsToUnite());
			cell.put("pairsCut", stats.pairsCut());
			cell.put("unionRuns", stats.unionRuns());
			// the memory of the pair verdicts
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
			stats.levelCounters().forEach(cell::put);
			// the choices of the cost gate by class of size (the cut stays chosen in the large classes)
			ValidationCostGate.snapshot().forEach(cell::put);
			if (Boolean.getBoolean("casi20.digest")) {
				writeDigest(out.resolve(label + ".digest"), evaluation);
			}
		} catch (Deadline.Expired expired) {
			cell.put("status", "over-cap");
		} catch (RuntimeException | OutOfMemoryError error) {
			cell.put("status", "error");
			cell.put("error", (error.getClass().getSimpleName() + ": " + error.getMessage()).replace('\n', ' ').replace('\t', ' '));
		} finally {
			if (before == null) {
				System.clearProperty("dec.eagerWorlds");
			} else {
				System.setProperty("dec.eagerWorlds", before);
			}
			if (dataset != null) {
				dataset.close();
			}
		}
		cell.put("slicedWorlds", slicedWorlds.get());
		Map<String, Long> reasons = new TreeMap<>();
		declined.forEach((why, count) -> reasons.put(why.replace('\t', ' ').replace('\n', ' '), count.sum()));
		cell.put("declined", reasons.toString());
		summarise(cell, results, judge);
		List<String> lines = new ArrayList<>();
		cell.forEach((key, value) -> lines.add(key + "=" + value));
		Files.write(out.resolve(label + ".cell"), lines, StandardCharsets.UTF_8);
		List<String> obs = new ArrayList<>();
		for (Casi20Observations.Result r : results) {
			obs.add(String.join("\t", r.row().cid(), r.row().family(), r.row().name(), String.valueOf(r.expected()), String.valueOf(r.got()), r.verdict()));
		}
		Files.write(out.resolve(label + ".obs.tsv"), obs, StandardCharsets.UTF_8);
	}

	/**
	 * The answer of the evaluation as a digest per graph (the default view, every named view and every counterpart), one line each: the name, the number of statements and the hash of the sorted
	 * statements. Two runs of the same data that give the same lines give the same answers: it is how a change of cost is shown not to change them.
	 */
	private static void writeDigest(Path file, Evaluation evaluation) throws IOException {
		Map<String, String> lines = new TreeMap<>();
		lines.put("<default>", digestOf(evaluation.defaultView()));
		if (Boolean.getBoolean("casi20.digest.rows")) {
			java.util.SortedSet<String> rows = new java.util.TreeSet<>();
			evaluation.defaultView().find().forEachRemaining(t -> rows.add(t.toString()));
			Files.write(Path.of(file + ".default"), rows, StandardCharsets.UTF_8);
		}
		Set<org.apache.jena.graph.Node> names = new java.util.LinkedHashSet<>(evaluation.graphNames());
		var counterparts = evaluation.defaultView().find(org.apache.jena.graph.Node.ANY, org.apache.jena.graph.NodeFactory.createURI(DecUtils.counterpartOf), org.apache.jena.graph.Node.ANY);
		counterparts.forEachRemaining(t -> names.add(t.getSubject()));
		for (org.apache.jena.graph.Node name : names) {
			lines.put(name.toString(), digestOf(evaluation.namedView(name)));
		}
		Files.write(file, lines.entrySet().stream().map(e -> e.getKey() + "\t" + e.getValue()).toList(), StandardCharsets.UTF_8);
	}

	private static String digestOf(org.apache.jena.graph.Graph graph) {
		java.util.SortedSet<String> rows = new java.util.TreeSet<>();
		// the label of a blank node made at a load, and the build time, are new at every load
		graph.find().filterDrop(t -> t.getPredicate().getURI().equals(DecUtils.decPrefix + "buildTime")).forEachRemaining(t -> rows.add(t.toString().replaceAll("_:[0-9a-fA-F]{8}-[0-9a-fA-F-]{27}|_:[0-9a-f]{32}", "_:loaded")));
		return rows.size() + "\t" + DecUtils.digest(String.join("\n", rows));
	}

	/** The agreement by case, by family and by kind (AN, NE, CI), in the form {@code AN:60/60(m0,s0)}; the cases that are known not to be found are counted apart. */
	private static void summarise(Map<String, Object> cell, List<Casi20Observations.Result> results, Casi20Observations judge) {
		Map<String, boolean[]> byCase = new TreeMap<>();
		Map<String, String> familyOf = new TreeMap<>();
		Map<String, int[]> missed = new TreeMap<>();
		for (Casi20Observations.Result r : results) {
			boolean[] state = byCase.computeIfAbsent(r.row().cid(), k -> new boolean[] { true });
			state[0] &= r.verdict().equals("ok");
			familyOf.put(r.row().cid(), r.row().family());
			int[] m = missed.computeIfAbsent(r.row().cid(), k -> new int[3]);
			m[0] += r.verdict().equals("m") ? 1 : 0;
			m[1] += r.verdict().equals("s") ? 1 : 0;
			m[2] += r.verdict().equals("e") ? 1 : 0;
		}
		Map<String, int[]> groups = new TreeMap<>();
		List<String> disagree = new ArrayList<>();
		for (Map.Entry<String, boolean[]> e : byCase.entrySet()) {
			String cid = e.getKey();
			for (String key : cid.substring(0, 2).equals(familyOf.get(cid)) ? List.of(familyOf.get(cid)) : List.of(cid.substring(0, 2), familyOf.get(cid))) {
				int[] g = groups.computeIfAbsent(key, k -> new int[4]);
				g[1]++;
				g[0] += e.getValue()[0] ? 1 : 0;
				g[2] += missed.get(cid)[0] > 0 ? 1 : 0;
				g[3] += missed.get(cid)[1] > 0 ? 1 : 0;
			}
			if (!e.getValue()[0]) {
				disagree.add(cid + "(m" + missed.get(cid)[0] + ",s" + missed.get(cid)[1] + ",e" + missed.get(cid)[2] + (judge.knownReason(cid) == null ? "" : ",noto") + ")");
			}
		}
		List<String> kinds = new ArrayList<>();
		groups.forEach((key, g) -> kinds.add(key + ":" + g[0] + "/" + g[1] + "(m" + g[2] + ",s" + g[3] + ")"));
		cell.put("kinds", String.join(" ", kinds));
		cell.put("casesAgree", byCase.values().stream().filter(s -> s[0]).count());
		cell.put("casesTotal", byCase.size());
		cell.put("disagreeing", String.join(" ", disagree));
	}
}
