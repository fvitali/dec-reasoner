/*
 * SPDX-License-Identifier: MIT
 * InertScaleMeasure.java - one cell of the study of the scale of the inert data: dec 2.0 on a variant of the Renaissance 5000, or Jena OWL Mini alone on the same data.
 */
package org.w3id.conjectures;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.Dataset;
import org.apache.jena.reasoner.InfGraph;
import org.apache.jena.reasoner.rulesys.FBRuleReasoner;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.reasoner.rulesys.Rule;
import org.apache.jena.reasoner.rulesys.RuleDerivation;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.graph.GraphFactory;
import org.w3id.conjectures.bench.InertDataGenerator;

/**
 * One cell of the study of the scale of the inert data, run as a program so that every cell has a JVM of its own (and the peak of memory is its own). Arguments:
 * <ul>
 * <li>{@code dec <arm> <variant> <out>}: the evaluation of the reasoner 2.0 on the Renaissance 5000 with the controls of the configuration C ({@code dec:closedFor} for the three predicates and
 * {@code dec:checkInconsistencies}), Mini, one pass of Jena (the default), all the worlds, the time cap of 30 minutes. Writes {@code <out>/<arm>-<variant>.cell} (the numbers),
 * {@code .sampler} (where the time went) and {@code .outcomes} (what the worlds came to), and compares the outcomes with those of the base when its file is there.</li>
 * <li>{@code jena <arm> <variant> <out>}: Jena OWL Mini alone, one pass, on all the triples of the same files in one graph, without dec.</li>
 * <li>{@code rules <out>}: which rules of Mini fire on the new paintings (+5k, typed and not), with the derivations of Jena.</li>
 * </ul>
 * The arm is {@code reality} (variants {@code base}, {@code plus5k}, {@code plus25k}, {@code plus125k}) or {@code worlds} (variants {@code x1}, {@code x2}, {@code x5}, {@code x10}). The data are
 * made by {@link InertDataGenerator} in {@code <data>/inert}. Property {@code measure.data}: the folder {@code data} of {@code docs/paper/evaluation-dec-1.0}.
 *
 * <p>The outcomes of an evaluation are: the qualifications {@code dec:disagreesWith}, {@code dec:delusionalWorld}, {@code dec:inconsistentWorld} of every graph, the diagnoses of the report
 * {@code dec:validationReport} (the {@code dec:closedFor} ones too), the content of every world as the answer gives it, the default graph without the new nodes, and the answers of the
 * forty seeded cases. The names of the copies are brought back to the names of the originals ({@link InertDataGenerator#originalName}) before comparing. State: none.
 */
public final class InertScaleMeasure {
	private static final Path DATA = Path.of(System.getProperty("measure.data", "evaluation/data"));
	private static final String DEC = "http://w3id.org/conjectures/";
	private static final Set<String> QUALIFICATIONS = Set.of(DEC + "disagreesWith", DEC + "delusionalWorld", DEC + "inconsistentWorld");
	private static final int CAP_SECONDS = 1800;

	private InertScaleMeasure() {
	}

	/**
	 * Runs one cell.
	 *
	 * @param args the mode, the arm, the variant and the output folder (see the class)
	 * @throws Exception when a file cannot be read or written
	 */
	public static void main(String[] args) throws Exception {
		org.apache.jena.sys.JenaSystem.init();
		switch (args[0]) {
			case "dec" -> dec(args[1], args[2], Path.of(args[3]));
			case "jena" -> jena(args[1], args[2], Path.of(args[3]));
			case "rules" -> rules(Path.of(args[1]));
			default -> throw new IllegalArgumentException("mode " + args[0]);
		}
		System.exit(0);
	}

	/** The file added to the base for a variant, or null for the base. */
	private static Path extra(String arm, String variant) {
		if (variant.equals("base") || variant.equals("x1")) {
			return null;
		}
		String kind = switch (arm) {
			case "reality" -> "inert-";
			case "worlds" -> "worlds-";
			case "similar" -> "worlds-similar-";
			default -> throw new IllegalArgumentException("arm " + arm);
		};
		return DATA.resolve("inert").resolve("renaissance-wd-5000-" + kind + variant + ".trig");
	}

	private static void dec(String arm, String variant, Path out) throws Exception {
		Files.createDirectories(out);
		String cell = arm + "-" + variant;
		Path extra = extra(arm, variant);
		MeasureScenario scenario = MeasureScenario.renaissance(DATA, "5000", "C", extra == null ? List.of() : List.of(extra));
		MeasureScenario.Payload payload = scenario.payload();
		long reality = payload.quads().stream().filter(q -> Quad.isDefaultGraph(q.getGraph())).count();
		MeasureObservations observations = new MeasureObservations(DATA);
		Outcomes[] outcomes = new Outcomes[1];
		MeasureSampler sampler = new MeasureSampler();
		double loadBefore = loadAverage();
		sampler.start();
		MeasureRunner.Sample sample = MeasureRunner.run(payload, Measure20.reasoner("mini"), CAP_SECONDS * 1000, false, observations, "5000", evaluation -> outcomes[0] = Outcomes.of(evaluation));
		sampler.stop();
		Map<String, Object> cellData = new LinkedHashMap<>();
		cellData.put("cell", cell);
		cellData.put("slicing", System.getProperty("dec.opt.slicing"));
		cellData.put("fixedPoint", System.getProperty("dec.opt.fixedPoint"));
		cellData.put("realityTriples", reality);
		cellData.put("worldTriples", payload.triples() - reality);
		cellData.put("worldGraphs", payload.graphs());
		cellData.putAll(contentsOf(payload));
		cellData.put("loadBefore", loadBefore);
		if (!sample.ok()) {
			cellData.put("error", sample.error());
			write(out.resolve(cell + ".cell"), cellData);
			System.out.println(cell + ": " + sample.error());
			return;
		}
		EvaluationStats stats = sample.stats();
		cellData.put("wallMs", sample.wallMillis());
		cellData.put("cpuMs", sample.cpuMillis());
		cellData.put("loadAtEnd", sample.load());
		for (EvaluationStats.Phase phase : EvaluationStats.Phase.values()) {
			cellData.put("phase." + phase.name().toLowerCase(), stats.millis(phase));
		}
		cellData.put("statsTotalMs", stats.totalMillis());
		cellData.put("passes", stats.passes());
		cellData.put("occurrences", stats.occurrences());
		cellData.put("visits", stats.visits());
		cellData.put("closures", stats.closures());
		cellData.put("backendRuns", stats.backendRuns());
		cellData.put("reused", stats.reused());
		// what the memory of identical contents spared: a visit of a world that is not the root and did not close, a pair that reached the question about its union and did not run it
		cellData.put("closuresAvoided", stats.visits() - 1 - stats.closures());
		cellData.put("unionsAvoided", stats.pairsToUnite() - stats.pairsCut() - stats.unionRuns());
		cellData.put("pairsToUnite", stats.pairsToUnite());
		cellData.put("pairsCut", stats.pairsCut());
		cellData.put("unionRuns", stats.unionRuns());
		cellData.put("answerGraphs", sample.named());
		cellData.put("answerTriples", sample.answerTriples());
		cellData.put("counterparts", sample.counterparts());
		cellData.put("peakMb", sample.peakMb());
		cellData.put("liveMb", sample.liveMb());
		cellData.put("retainedMb", sample.retainedMb());
		cellData.put("heapLimitMb", Runtime.getRuntime().maxMemory() >> 20);
		Outcomes mine = outcomes[0];
		Files.write(out.resolve(cell + ".outcomes"), mine.lines(sample.answers()), StandardCharsets.UTF_8);
		Path reference = out.resolve("reality-base.outcomes");
		cellData.put("outcomesVersus", reference.getFileName().toString());
		cellData.put("outcomes", cell.equals("reality-base") || !Files.exists(reference) ? "reference" : Outcomes.compare(reference, out.resolve(cell + ".outcomes"), arm.equals("similar")));
		if (arm.equals("similar")) {
			cellData.putAll(Outcomes.newWorlds(mine.lines(null)));
		}
		cellData.put("seededCases", sample.answers() == null ? "" : sample.answers().toString());
		write(out.resolve(cell + ".cell"), cellData);
		Map<String, Integer> counts = new TreeMap<>(sampler.counts());
		List<String> lines = new ArrayList<>();
		lines.add("samples\t" + sampler.samples());
		counts.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).forEach(e -> lines.add(e.getValue() + "\t" + String.format("%.1f%%", 100.0 * e.getValue() / Math.max(1, sampler.samples())) + "\t" + e.getKey()));
		Files.write(out.resolve(cell + ".sampler"), lines, StandardCharsets.UTF_8);
		System.out.println(cell + ": " + cellData);
	}

	/** The contents of the named graphs as the data declare them: how many graphs, how many different contents, how many have schema, and how many different schemas they have between them. */
	private static Map<String, Object> contentsOf(MeasureScenario.Payload payload) {
		Map<Node, Set<Triple>> contents = new HashMap<>();
		for (Quad quad : payload.quads()) {
			if (!Quad.isDefaultGraph(quad.getGraph())) {
				contents.computeIfAbsent(quad.getGraph(), k -> new HashSet<>()).add(quad.asTriple());
			}
		}
		Set<Set<Triple>> distinct = new HashSet<>(contents.values());
		Set<Set<Triple>> schemas = new HashSet<>();
		int withSchema = 0;
		for (Set<Triple> content : contents.values()) {
			Set<Triple> schema = new HashSet<>();
			content.stream().filter(Slicing::isSchema).forEach(schema::add);
			if (!schema.isEmpty()) {
				withSchema++;
				schemas.add(schema);
			}
		}
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("distinctContents", distinct.size());
		data.put("worldsWithSchema", withSchema);
		data.put("distinctSchemas", schemas.size());
		return data;
	}

	private static double loadAverage() {
		return java.lang.management.ManagementFactory.getOperatingSystemMXBean().getSystemLoadAverage();
	}

	private static void write(Path file, Map<String, Object> data) throws IOException {
		List<String> lines = new ArrayList<>();
		data.forEach((k, v) -> lines.add(k + "=" + v));
		Files.write(file, lines, StandardCharsets.UTF_8);
	}

	/** All the triples of the base and of the variant in one graph (the default graph and the named ones together). */
	private static Graph merged(String arm, String variant) {
		Graph all = GraphFactory.createDefaultGraph();
		List<Path> files = new ArrayList<>(List.of(DATA.resolve("renaissance-wd-5000.trig")));
		if (extra(arm, variant) != null) {
			files.add(extra(arm, variant));
		}
		for (Path file : files) {
			Dataset dataset = RDFDataMgr.loadDataset(file.toString());
			dataset.asDatasetGraph().find().forEachRemaining(q -> all.add(q.asTriple()));
		}
		return all;
	}

	private static void jena(String arm, String variant, Path out) throws Exception {
		Files.createDirectories(out);
		Graph all = merged(arm, variant);
		long input = all.size();
		System.gc();
		long base = used();
		double load = loadAverage();
		long start = System.nanoTime();
		InfGraph inf = OWLMiniReasonerFactory.theInstance().create(null).bind(all);
		// first the forward rules (what size() asks for), then the closure read in full, which also runs the backward rules
		long forward = inf.size();
		long forwardMillis = (System.nanoTime() - start) / 1_000_000;
		long closed = inf.find().toList().size();
		long millis = (System.nanoTime() - start) / 1_000_000;
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("cell", "jena-" + arm + "-" + variant);
		data.put("inputTriples", input);
		data.put("closedTriples", closed);
		data.put("inferredTriples", closed - input);
		data.put("forwardTriples", forward);
		data.put("forwardMs", forwardMillis);
		data.put("closureMs", millis);
		data.put("heapUsedAfterMb", Math.max(0, used() - base) >> 20);
		data.put("loadBefore", load);
		write(out.resolve("jena-" + arm + "-" + variant + ".cell"), data);
		System.out.println(data);
	}

	private static long used() {
		Runtime runtime = Runtime.getRuntime();
		return runtime.totalMemory() - runtime.freeMemory();
	}

	/** The rules of Mini that fire on the new paintings: the derivations of the triples that the closure with them has and the one without them has not. */
	private static void rules(Path out) throws Exception {
		Files.createDirectories(out);
		InertDataGenerator.BaseCounts counts = InertDataGenerator.count(DATA.resolve("renaissance-wd-5000.trig"));
		List<String> report = new ArrayList<>();
		Graph base = merged("reality", "base");
		Set<Triple> closedBase = closure(base, false, null);
		report.add("base: " + base.size() + " triples, closure " + closedBase.size());
		for (boolean typed : List.of(false, true)) {
			Graph with = merged("reality", "base");
			Dataset added = org.apache.jena.query.DatasetFactory.create();
			org.apache.jena.riot.RDFParser.create().source(new java.io.StringReader(InertDataGenerator.addition(2 * counts.paintings(), 5_000, typed))).lang(org.apache.jena.riot.Lang.TRIG)
				.parse(added.asDatasetGraph());
			added.asDatasetGraph().find().forEachRemaining(q -> with.add(q.asTriple()));
			Map<String, Integer> rules = new TreeMap<>();
			Set<Triple> closed = closure(with, true, rules);
			long inertInput = with.size() - base.size();
			Set<Triple> delta = new HashSet<>(closed);
			delta.removeAll(closedBase);
			long inferredOnInert = 0;
			long inferredElsewhere = 0;
			Map<String, Integer> shapes = new TreeMap<>();
			for (Triple t : delta) {
				if (with.contains(t)) {
					continue;
				}
				if (isInert(t.getSubject()) || isInert(t.getObject())) {
					inferredOnInert++;
					shapes.merge(shape(t), 1, Integer::sum);
				} else {
					inferredElsewhere++;
					shapes.merge("ELSEWHERE " + shape(t), 1, Integer::sum);
				}
			}
			report.add("typed=" + typed + ": added " + inertInput + " triples; closure grows by " + (closed.size() - closedBase.size()) + " (of which declared " + inertInput + "); inferred on the new nodes "
				+ inferredOnInert + ", inferred elsewhere because of them " + inferredElsewhere);
			shapes.forEach((k, v) -> report.add("  shape " + v + "  " + k));
			rules.forEach((k, v) -> report.add("  rule " + v + "  " + k));
		}
		Files.write(out.resolve("rules.txt"), report, StandardCharsets.UTF_8);
		report.forEach(System.out::println);
	}

	private static boolean isInert(Node node) {
		return node.isURI() && node.getURI().contains("/Inert");
	}

	private static String shape(Triple t) {
		return (isInert(t.getSubject()) ? "<new>" : t.getSubject().toString()) + " " + t.getPredicate() + " " + (isInert(t.getObject()) ? "<new>" : t.getObject().isLiteral() ? "<literal>" : t.getObject().toString());
	}

	/** The closure of a graph with Mini in one pass; with the rules count when asked: which rule derived each triple of the closure that no other triple of the graph is. */
	private static Set<Triple> closure(Graph graph, boolean log, Map<String, Integer> rules) {
		FBRuleReasoner reasoner = (FBRuleReasoner) OWLMiniReasonerFactory.theInstance().create(null);
		reasoner.setDerivationLogging(log);
		InfGraph inf = reasoner.bind(graph);
		Set<Triple> closed = new HashSet<>(inf.find().toList());
		if (log) {
			for (Triple t : closed) {
				if (graph.contains(t) || !(isInert(t.getSubject()) || isInert(t.getObject()) || t.getSubject().isURI() && t.getSubject().getURI().endsWith("rdf-schema#comment"))) {
					continue;
				}
				var derivations = inf.getDerivation(t);
				Set<String> seen = new TreeSet<>();
				while (derivations != null && derivations.hasNext()) {
					var derivation = derivations.next();
					if (derivation instanceof RuleDerivation ruleDerivation) {
						Rule rule = ruleDerivation.getRule();
						seen.add(rule.getName() == null ? rule.toShortString() : rule.getName());
					} else {
						seen.add("(" + derivation.getClass().getSimpleName() + ")");
					}
				}
				for (String name : seen) {
					rules.merge(name, 1, Integer::sum);
				}
			}
		}
		return closed;
	}

	/** What an evaluation came to, in a form that can be written, read again and compared (see the class). */
	private static final class Outcomes {
		final Map<String, Set<String>> qualifications = new TreeMap<>();
		final Set<String> report = new TreeSet<>();
		final Map<String, Set<String>> views = new TreeMap<>();
		final Set<String> defaults = new TreeSet<>();
		long inertTriplesInAnswer;

		static String norm(Node node) {
			if (node.isBlank()) {
				return "_:b";
			}
			if (node.isURI()) {
				return "<" + InertDataGenerator.originalName(node.getURI()) + ">";
			}
			return node.toString();
		}

		static String raw(Node node) {
			return node.isBlank() ? "_:b" : node.toString();
		}

		static Outcomes of(Evaluation evaluation) {
			Outcomes o = new Outcomes();
			Graph view = evaluation.defaultView();
			view.find().forEachRemaining(t -> o.add("default", t));
			for (Node name : evaluation.graphNames()) {
				if (name.equals(Validation.REPORT_GRAPH)) {
					o.reportOf(evaluation.namedView(name));
					continue;
				}
				evaluation.namedView(name).find().forEachRemaining(t -> o.add(name.getURI(), t));
				o.views.computeIfAbsent(name.getURI(), k -> new TreeSet<>());
			}
			return o;
		}

		private void add(String graph, Triple t) {
			if (QUALIFICATIONS.contains(t.getPredicate().getURI())) {
				qualifications.computeIfAbsent(raw(t.getSubject()) + " " + t.getPredicate() + " " + raw(t.getObject()) + " @" + graph, k -> new TreeSet<>());
				return;
			}
			if (graph.equals("default")) {
				if (isInert(t.getSubject()) || isInert(t.getObject())) {
					inertTriplesInAnswer++;
				} else {
					defaults.add(norm(t.getSubject()) + " " + norm(t.getPredicate()) + " " + norm(t.getObject()));
				}
			} else {
				views.computeIfAbsent(graph, k -> new TreeSet<>()).add(norm(t.getSubject()) + " " + norm(t.getPredicate()) + " " + norm(t.getObject()));
			}
		}

		/** A diagnosis of the report is a node with properties: it is written as the sorted list of them, the nodes inside it by name. */
		private void reportOf(Graph graph) {
			Map<Node, TreeSet<String>> bySubject = new HashMap<>();
			graph.find().forEachRemaining(t -> bySubject.computeIfAbsent(t.getSubject(), k -> new TreeSet<>()).add(norm(t.getPredicate()) + " " + norm(t.getObject())));
			bySubject.forEach((subject, properties) -> report.add(String.join(" ; ", properties)));
		}

		List<String> lines(Map<String, Boolean> answers) {
			List<String> lines = new ArrayList<>();
			qualifications.keySet().forEach(k -> lines.add("Q\t" + k));
			report.forEach(k -> lines.add("R\t" + k));
			defaults.forEach(k -> lines.add("D\t" + k));
			views.forEach((graph, triples) -> triples.forEach(t -> lines.add("V\t" + graph + "\t" + t)));
			views.forEach((graph, triples) -> {
				if (triples.isEmpty()) {
					lines.add("V\t" + graph + "\t(empty)");
				}
			});
			lines.add("I\t" + inertTriplesInAnswer);
			if (answers != null) {
				new TreeMap<>(answers).forEach((k, v) -> lines.add("A\t" + k + "\t" + v));
			}
			return lines;
		}

		/**
		 * Compares the outcomes of a cell with those of the reference. The reference is the base; for each kind of line a difference is a finding, said with a few examples.
		 *
		 * @return {@code identical}, or what differs
		 */
		static String compare(Path reference, Path cell, boolean similar) throws IOException {
			Map<String, Set<String>> a = group(Files.readAllLines(reference));
			// the new worlds of the third arm are not the originals: what the outcomes say of them (and of the originals against them) is counted apart, and the originals are compared among themselves
			Map<String, Set<String>> b = group(similar ? Files.readAllLines(cell).stream().filter(line -> !NEW.matcher(line).find()).toList() : Files.readAllLines(cell));
			List<String> findings = new ArrayList<>();
			for (String kind : List.of("Q", "R", "D", "A")) {
				Set<String> x = a.getOrDefault(kind, Set.of());
				Set<String> y = new TreeSet<>(b.getOrDefault(kind, Set.of()));
				Set<String> missing = new TreeSet<>(x);
				missing.removeAll(y);
				Set<String> extra = new TreeSet<>(y);
				extra.removeAll(x);
				if (kind.equals("Q")) {
					// the qualifications carry the names of the copies: compared once the names are brought back, and also one world at a time below
					missing = new TreeSet<>(normalised(x));
					missing.removeAll(normalised(y));
					extra = new TreeSet<>(normalised(y));
					extra.removeAll(normalised(x));
				}
				if (!missing.isEmpty() || !extra.isEmpty()) {
					findings.add(kind + ": " + missing.size() + " lines of the base are missing, " + extra.size() + " lines are new, e.g. " + first(missing) + " / " + first(extra));
				}
			}
			// the content of each world: the original keeps its content and each copy has the content of the original
			Map<String, Set<String>> baseViews = views(a.getOrDefault("V", Set.of()));
			Map<String, Set<String>> cellViews = views(b.getOrDefault("V", Set.of()));
			int copies = 0;
			int different = 0;
			for (Map.Entry<String, Set<String>> view : cellViews.entrySet()) {
				String original = InertDataGenerator.originalName(view.getKey());
				if (!original.equals(view.getKey())) {
					copies++;
				}
				Set<String> expected = baseViews.get(original);
				if (expected == null || !expected.equals(view.getValue())) {
					different++;
					if (different <= 3) {
						findings.add("world " + view.getKey() + " differs from " + original + ": " + (expected == null ? "no such world in the base" : (view.getValue().size() + " lines against " + expected.size())));
					}
				}
			}
			for (String original : baseViews.keySet()) {
				if (!cellViews.containsKey(original)) {
					findings.add("world " + original + " is not in the cell");
				}
			}
			// the qualifications of each world, copy or not: those of the original, with the names of the copies brought back
			Map<String, Set<String>> baseQ = bySubject(a.getOrDefault("Q", Set.of()));
			Map<String, Set<String>> cellQ = bySubject(b.getOrDefault("Q", Set.of()));
			int qualificationDifferences = 0;
			for (Map.Entry<String, Set<String>> entry : cellQ.entrySet()) {
				String original = InertDataGenerator.originalName(entry.getKey());
				if (!entry.getValue().equals(baseQ.getOrDefault(original, Set.of()))) {
					qualificationDifferences++;
					if (qualificationDifferences <= 3) {
						findings.add("qualifications of " + entry.getKey() + " differ from those of " + original);
					}
				}
			}
			findings.add(0, "worlds compared " + cellViews.size() + " (copies " + copies + ", different " + different + "), subjects of qualifications " + cellQ.size() + " (different " + qualificationDifferences + ")");
			boolean same = findings.size() == 1 && different == 0 && qualificationDifferences == 0;
			return same ? "identical: " + findings.get(0) : String.join(" | ", findings);
		}

		private static final java.util.regex.Pattern NEW = java.util.regex.Pattern.compile("_v\\d+(?=[>\\s@]|$)");

		/** What the outcomes say of the new worlds of the third arm: how many there are, how many are inconsistent, delusional or in disagreement, and the originals that disagree with one. */
		static Map<String, Object> newWorlds(List<String> lines) {
			Set<String> worlds = new TreeSet<>();
			Set<String> inconsistent = new TreeSet<>();
			Set<String> delusional = new TreeSet<>();
			Set<String> disagreeing = new TreeSet<>();
			Set<String> originalsAgainstNew = new TreeSet<>();
			Set<String> newAgainstNew = new TreeSet<>();
			for (String line : lines) {
				String[] f = line.split("\t");
				if (f[0].equals("V") && NEW.matcher(f[1]).find()) {
					worlds.add(f[1]);
				} else if (f[0].equals("Q")) {
					String[] q = f[1].split(" ");
					boolean subjectNew = NEW.matcher(q[0]).find();
					if (q[1].endsWith("inconsistentWorld") && subjectNew) {
						inconsistent.add(q[0]);
					} else if (q[1].endsWith("delusionalWorld") && subjectNew) {
						delusional.add(q[0]);
					} else if (q[1].endsWith("disagreesWith")) {
						boolean objectNew = NEW.matcher(q[2]).find();
						if (subjectNew) {
							disagreeing.add(q[0]);
						}
						if (!subjectNew && objectNew) {
							originalsAgainstNew.add(q[0]);
						}
						if (subjectNew && objectNew) {
							newAgainstNew.add(q[0] + " " + q[2]);
						}
					}
				}
			}
			Map<String, Object> data = new LinkedHashMap<>();
			data.put("newWorlds", worlds.size());
			data.put("newInconsistent", inconsistent.size());
			data.put("newDelusional", delusional.size());
			data.put("newDisagreeing", disagreeing.size());
			data.put("originalsDisagreeingWithNew", originalsAgainstNew.size());
			data.put("newPairsDisagreeing", newAgainstNew.size());
			return data;
		}

		private static String first(Set<String> set) {
			return set.isEmpty() ? "-" : set.iterator().next();
		}

		private static Set<String> normalised(Set<String> lines) {
			Set<String> out = new TreeSet<>();
			for (String line : lines) {
				out.add(line.replaceAll("_c\\d+(?=[>\\s@]|$)", ""));
			}
			return out;
		}

		private static Map<String, Set<String>> group(List<String> lines) {
			Map<String, Set<String>> groups = new HashMap<>();
			for (String line : lines) {
				int tab = line.indexOf('\t');
				groups.computeIfAbsent(line.substring(0, tab), k -> new TreeSet<>()).add(line.substring(tab + 1));
			}
			return groups;
		}

		private static Map<String, Set<String>> views(Set<String> lines) {
			Map<String, Set<String>> views = new HashMap<>();
			for (String line : lines) {
				int tab = line.indexOf('\t');
				Set<String> triples = views.computeIfAbsent(line.substring(0, tab), k -> new TreeSet<>());
				String triple = line.substring(tab + 1);
				if (!triple.equals("(empty)")) {
					triples.add(triple);
				}
			}
			return views;
		}

		private static Map<String, Set<String>> bySubject(Set<String> lines) {
			Map<String, Set<String>> map = new HashMap<>();
			for (String line : lines) {
				// "<subject> <predicate> <object> @graph": the subject is the name of the world, the line is compared with the names of the copies brought back
				String subject = line.substring(0, line.indexOf(' '));
				String key = subject.startsWith("<") ? subject.substring(1, subject.length() - 1) : subject;
				map.computeIfAbsent(key, k -> new TreeSet<>()).add(normalised(Set.of(line)).iterator().next());
			}
			return map;
		}
	}
}
