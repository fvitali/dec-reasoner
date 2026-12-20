/*
 * SPDX-License-Identifier: MIT
 * ParallelControlsIndependentTest.java - the controls on several threads, with the cut of the validations and the cost gate, answer as the controls one at a time.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.CHECK;
import static org.w3id.conjectures.batteria.Diagnoses.CLOSED_WINGS;
import static org.w3id.conjectures.batteria.Diagnoses.DISJOINT;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.query.ResultSet;
import org.apache.jena.sparql.core.DatasetGraph;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3id.conjectures.batteria.RandomDatasets.Dataset;
import org.w3id.conjectures.batteria.RandomDatasets.Mix;

/**
 * What the contract promises of the controls does not depend on how the controls are made: with one thread or with
 * several, with the validations cut in pieces or whole, with the cost gate on or off, the answers, the qualifications and the report (its content and the order of its statements) are the same.
 * Here the same data are evaluated with the controls one at a time and nothing cut (the reference) and with other settings of the system properties, on the four reasoners of the dataset
 * that validate (RDFS, OWL Micro, Mini and Full), with a global request, requests for single worlds, {@code dec:closedFor}, nested worlds, shared worlds, declared delusion, the reality
 * against the worlds, SHACL shapes and random datasets. Each is repeated with the names of the worlds permuted and the order of the statements shuffled, to show a race or a dependence on
 * the order: {@code -Dindependent.reps=N} sets how many times (5 by default), {@code -Dindependent.reasoners=RDFS,OWL_MINI} chooses the reasoners. The properties are always set here, so what the default of {@code dec.opt.parallelUnions} is does not matter.
 */
class ParallelControlsIndependentTest {
	static {
		CheckDatasets.prepareJena();
	}

	private static final int REPS = Integer.getInteger("independent.reps", 5);
	private static final String REPORT = "SELECT ?s ?p ?o WHERE { GRAPH <http://w3id.org/conjectures/validationReport> { ?s ?p ?o } }";
	private static final Pattern UUID = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
	/** The properties that a setting sets, always all of them: what is not asked for is cleared, so the default of the system does not decide anything. */
	private static final List<String> PROPERTIES = List.of("dec.opt.parallelUnions", "dec.opt.parallelUnions.threads", "dec.opt.slicing", "dec.opt.slicing.min", "dec.opt.slicing.maxSlice",
		"dec.opt.slicing.costGate", "dec.opt.slicing.auto", "dec.opt.slicing.validation");

	/**
	 * A setting of the system properties.
	 *
	 * @param name its name in the messages
	 * @param values the value of each property; a property that is not here is not set
	 */
	record Setting(String name, Map<String, String> values) {
		static Setting of(String name, String... pairs) {
			Map<String, String> values = new LinkedHashMap<>();
			for (int i = 0; i < pairs.length; i += 2) {
				values.put(pairs[i], pairs[i + 1]);
			}
			return new Setting(name, values);
		}
	}

	/** Nothing is cut and the controls are one at a time. */
	static final Setting REFERENCE = Setting.of("reference", "dec.opt.parallelUnions", "false", "dec.opt.slicing", "false", "dec.opt.slicing.costGate", "false");
	private static final String[] CUT = { "dec.opt.slicing", "true", "dec.opt.slicing.validation", "true", "dec.opt.slicing.min", "1", "dec.opt.slicing.maxSlice", "1" };

	private static Setting cutting(String name, String threads, String... more) {
		List<String> pairs = new ArrayList<>(List.of("dec.opt.parallelUnions", "true", "dec.opt.parallelUnions.threads", threads));
		pairs.addAll(List.of(CUT));
		pairs.addAll(List.of(more));
		return Setting.of(name, pairs.toArray(String[]::new));
	}

	static final List<Setting> SETTINGS = List.of(
		Setting.of("one thread, slicing as it is", "dec.opt.parallelUnions", "true", "dec.opt.parallelUnions.threads", "1", "dec.opt.slicing", "true"),
		cutting("2 threads, cut at every size", "2"),
		cutting("8 threads, cut at every size", "8"),
		cutting("8 threads, cut at every size, again", "8"),
		Setting.of("8 threads, slicing as it is", "dec.opt.parallelUnions", "true", "dec.opt.parallelUnions.threads", "8", "dec.opt.slicing", "true"),
		cutting("8 threads, cut, gate off", "8", "dec.opt.slicing.costGate", "false"),
		cutting("2 threads, cut, both gates off", "2", "dec.opt.slicing.auto", "false"),
		Setting.of("8 threads, no cut of the validations", "dec.opt.parallelUnions", "true", "dec.opt.parallelUnions.threads", "8", "dec.opt.slicing", "true", "dec.opt.slicing.validation", "false"));

	/** What a dataset answers. */
	record Answers(Map<String, Set<String>> content, List<String> reportOrder, String error) {
	}

	/** How a scenario builds its data: the statements, in blocks that stand alone. */
	@FunctionalInterface
	interface Build {
		List<String> blocks(Random random, int[] names, int worlds);
	}

	/** A scenario: its data, and the option of the counterparts it needs. */
	record Scenario(String name, String option, Build build) {
		@Override
		public String toString() {
			return name;
		}
	}

	// ---- the data

	private static String name(int[] names, int index) {
		return ":W" + names[index];
	}

	/** What a world holds: clashes of several kinds, some inert statements for the cut to have groups to cut. */
	private static String[] body(Random random, int[] names, int index, boolean axioms) {
		List<String> lines = new ArrayList<>();
		if (axioms && random.nextInt(100) < 55) {
			lines.add(t(":Bird owl:disjointWith :Fish").trim());
		}
		if (random.nextInt(100) < 70) {
			lines.add(t(":flipper a :" + (random.nextBoolean() ? "Bird" : "Fish")).trim());
		}
		if (random.nextInt(100) < 30) {
			lines.add(t(":Dog owl:disjointWith :Cat").trim());
			lines.add(t(":rex a :" + (random.nextBoolean() ? "Dog" : "Cat")).trim());
		}
		if (random.nextInt(100) < 25) {
			lines.add(t(":wings a owl:FunctionalProperty").trim());
			lines.add(t(":wings a owl:DatatypeProperty").trim());
		}
		if (random.nextInt(100) < 40) {
			lines.add(t(":Superman :wings " + (random.nextBoolean() ? 2 : 0)).trim());
		}
		if (random.nextInt(100) < 10) {
			lines.add(t(":year rdfs:range xsd:integer").trim());
			lines.add(t(":Guernica :year \"unknown\"").trim());
		}
		if (random.nextInt(100) < 5) {
			lines.add(t(":duck a :Bird").trim());
			lines.add(t(":duck a :Fish").trim());
			lines.add(t(":Bird owl:disjointWith :Fish").trim());
		}
		int inert = 6 + random.nextInt(8);
		for (int j = 0; j < inert; j++) {
			lines.add(t(":item" + names[index] + "_" + j + " :label \"v" + j + "\"").trim());
			if (j > 0 && random.nextInt(3) == 0) {
				lines.add(t(":item" + names[index] + "_" + j + " :partOf :item" + names[index] + "_" + (j - 1)).trim());
			}
		}
		return lines.toArray(String[]::new);
	}

	private static String predicate(Random random) {
		int pick = random.nextInt(100);
		return pick < 50 ? ":believes" : pick < 75 ? ":supposes" : pick < 90 ? ":knows" : ":quotes";
	}

	/** Worlds at the root, cited by actors, each with its body. */
	private static List<String> flat(Random random, int[] names, int worlds, boolean axioms, String... preamble) {
		List<String> blocks = new ArrayList<>(List.of(GOV));
		blocks.addAll(List.of(preamble));
		for (int i = 0; i < worlds; i++) {
			blocks.add(t(":P" + names[i] + " " + predicate(random) + " " + name(names, i)));
			blocks.add(world(name(names, i), body(random, names, i, axioms)));
		}
		return blocks;
	}

	private static List<String> nested(Random random, int[] names, int worlds, String... preamble) {
		List<String> blocks = new ArrayList<>(List.of(GOV));
		blocks.addAll(List.of(preamble));
		int outers = Math.max(2, worlds / 3);
		int inner = 0;
		for (int o = 0; o < outers; o++) {
			List<String> lines = new ArrayList<>(List.of(body(random, names, o, true)));
			for (int k = 0; k < 3; k++) {
				int index = outers + inner++;
				lines.add(t(":Q" + names[index] + " " + predicate(random) + " " + name(names, index)).trim());
				blocks.add(world(name(names, index), body(random, names, index, o % 2 == 0)));
			}
			blocks.add(t(":P" + names[o] + " " + predicate(random) + " " + name(names, o)));
			blocks.add(world(name(names, o), lines.toArray(String[]::new)));
		}
		return blocks;
	}

	private static List<String> shared(Random random, int[] names, int worlds, String... preamble) {
		List<String> blocks = new ArrayList<>(List.of(GOV));
		blocks.addAll(List.of(preamble));
		blocks.add(t(":rules a dec:sharedWorld"));
		blocks.add(world(":rules", t(":Bird owl:disjointWith :Fish").trim(), t(":Superman :wings 2").trim(), t(":flipper a :Bird").trim()));
		blocks.add(t(":rules2 a dec:sharedWorld"));
		blocks.add(world(":rules2", t(":Dog owl:disjointWith :Cat").trim(), t(":rex a :Dog").trim()));
		for (int i = 0; i < worlds; i++) {
			blocks.add(t(":P" + names[i] + " " + predicate(random) + " " + name(names, i)));
			blocks.add(world(name(names, i), body(random, names, i, false)));
		}
		return blocks;
	}

	private static List<String> delusion(Random random, int[] names, int worlds) {
		List<String> blocks = new ArrayList<>(List.of(GOV, CHECK, t(":denies a dec:delusionalPredicate"), t(":deniedBy a dec:delusionalReversePredicate"), t(":flipper a :Bird"), DISJOINT));
		for (int i = 0; i < worlds; i++) {
			int kind = random.nextInt(4);
			String citation = switch (kind) {
				case 0 -> t(":Lois" + names[i] + " :denies " + name(names, i));
				case 1 -> t(name(names, i) + " :deniedBy :Jimmy" + names[i]);
				case 2 -> t(name(names, i) + " a dec:delusionalWorld") + t(":P" + names[i] + " :believes " + name(names, i));
				default -> t(":P" + names[i] + " " + predicate(random) + " " + name(names, i));
			};
			blocks.add(citation);
			blocks.add(world(name(names, i), body(random, names, i, true)));
		}
		return blocks;
	}

	private static List<String> shapes(Random random, int[] names, int worlds) {
		List<String> blocks = new ArrayList<>(List.of(GOV, CHECK, ":PaintingShape a sh:NodeShape ; sh:targetClass :Painting ; sh:property :AuthorProperty .\n:AuthorProperty sh:path :author ; sh:maxCount 1 .\n"));
		blocks.add(t(":ruleset a dec:sharedWorld"));
		blocks.add(world(":ruleset", ":PaintingShape2 a sh:NodeShape ; sh:targetClass :Painting ; sh:property :Author2 .\n:Author2 sh:path :author ; sh:minCount 1 ."));
		for (int i = 0; i < worlds; i++) {
			List<String> lines = new ArrayList<>(List.of(body(random, names, i, true)));
			lines.add(t(":Guernica a :Painting").trim());
			for (int a = 0; a < 1 + random.nextInt(3); a++) {
				lines.add(t(":Guernica :author :A" + random.nextInt(3)).trim());
			}
			blocks.add(t(":P" + names[i] + " " + predicate(random) + " " + name(names, i)));
			blocks.add(world(name(names, i), lines.toArray(String[]::new)));
		}
		return blocks;
	}

	private static List<String> reality(Random random, int[] names, int worlds) {
		List<String> blocks = new ArrayList<>(List.of(GOV, CHECK, DISJOINT, t(":flipper a :Bird"), t(":Superman :wings 2"), t(":wings a owl:FunctionalProperty"), t(":wings a owl:DatatypeProperty")));
		for (int i = 0; i < worlds; i++) {
			blocks.add(t(":P" + names[i] + " " + (i % 2 == 0 ? ":supposes" : ":believes") + " " + name(names, i)));
			blocks.add(world(name(names, i), body(random, names, i, i % 3 == 0)));
		}
		return blocks;
	}

	/** Two of the worlds, by name, asked for alone. */
	private static String[] asked(Random random, int[] names, int worlds) {
		int a = random.nextInt(worlds);
		int b = (a + 1 + random.nextInt(worlds - 1)) % worlds;
		return new String[] { t(name(names, a) + " dec:checkInconsistencies true"), t(name(names, b) + " dec:checkInconsistencies true") };
	}

	private static List<String> random(Mix mix, long seed, int[] names) {
		Dataset random = RandomDatasets.generate(seed, mix, true);
		List<String> blocks = new ArrayList<>(List.of(GOV, CHECK, t(":C0 owl:disjointWith :C1"), t(":i0 a :C0")));
		for (RandomDatasets.Piece piece : random.pieces) {
			blocks.add(piece.trig());
		}
		// the worlds of a random dataset are :w0, :w1...: their numbers are permuted, the individuals and the rest are not
		List<String> renamed = new ArrayList<>();
		Pattern world = Pattern.compile(":w(\\d+)\\b");
		for (String block : blocks) {
			java.util.regex.Matcher matcher = world.matcher(block);
			StringBuilder out = new StringBuilder();
			while (matcher.find()) {
				matcher.appendReplacement(out, ":w" + (1000 + names[Integer.parseInt(matcher.group(1)) % names.length]));
			}
			matcher.appendTail(out);
			renamed.add(out.toString());
		}
		return renamed;
	}

	static List<Scenario> scenarios() {
		List<Scenario> all = new ArrayList<>();
		all.add(new Scenario("global request", "auto", (r, n, w) -> flat(r, n, w, true, CHECK)));
		all.add(new Scenario("requests for single worlds", "auto", (r, n, w) -> flat(r, n, w, true, asked(r, n, w))));
		all.add(new Scenario("closedFor alone", "auto", (r, n, w) -> flat(r, n, w, true, CLOSED_WINGS)));
		all.add(new Scenario("closedFor with the global request", "auto", (r, n, w) -> flat(r, n, w, true, CLOSED_WINGS, CHECK)));
		all.add(new Scenario("closedFor with requests for single worlds", "auto", (r, n, w) -> {
			List<String> preamble = new ArrayList<>(List.of(CLOSED_WINGS));
			preamble.addAll(List.of(asked(r, n, w)));
			return flat(r, n, w, true, preamble.toArray(String[]::new));
		}));
		all.add(new Scenario("nested worlds, global request", "auto", (r, n, w) -> nested(r, n, w, CHECK)));
		all.add(new Scenario("nested worlds, closedFor and global request", "auto", (r, n, w) -> nested(r, n, w, CHECK, CLOSED_WINGS)));
		all.add(new Scenario("nested worlds, a request for one outer world", "auto", (r, n, w) -> nested(r, n, w, t(name(n, 0) + " dec:checkInconsistencies true"))));
		all.add(new Scenario("nested worlds with counterparts", "true", (r, n, w) -> nested(r, n, w, CHECK)));
		all.add(new Scenario("shared worlds, global request", "auto", (r, n, w) -> shared(r, n, w, CHECK)));
		all.add(new Scenario("shared worlds, closedFor", "auto", (r, n, w) -> shared(r, n, w, CLOSED_WINGS)));
		all.add(new Scenario("shared worlds, closedFor and global request", "auto", (r, n, w) -> shared(r, n, w, CLOSED_WINGS, CHECK)));
		all.add(new Scenario("declared delusion", "auto", ParallelControlsIndependentTest::delusion));
		all.add(new Scenario("the reality against the worlds", "auto", ParallelControlsIndependentTest::reality));
		all.add(new Scenario("SHACL shapes", "auto", ParallelControlsIndependentTest::shapes));
		for (Mix mix : Mix.values()) {
			all.add(new Scenario("random " + mix, "auto", (r, n, w) -> {
				List<String> blocks = new ArrayList<>();
				for (int k = 0; k < 2; k++) {
					blocks.addAll(random(mix, r.nextInt(1000), n));
					blocks.add("\n");
				}
				return blocks;
			}));
		}
		return all;
	}

	private static List<BaseReasoner> reasoners() {
		String only = System.getProperty("independent.reasoners", "");
		return Stream.of(BaseReasoner.RDFS, BaseReasoner.OWL_MICRO, BaseReasoner.OWL_MINI, BaseReasoner.OWL_FULL).filter(reasoner -> only.isEmpty() || only.contains(reasoner.name())).toList();
	}

	static Stream<Arguments> cases() {
		List<Arguments> all = new ArrayList<>();
		for (BaseReasoner reasoner : reasoners()) {
			for (Scenario scenario : scenarios()) {
				all.add(Arguments.of(reasoner, scenario));
			}
		}
		return all.stream();
	}

	/** The data of a repetition: the names permuted and the blocks shuffled, from the seed of the repetition. */
	private static List<String> data(Scenario scenario, BaseReasoner reasoner, int repetition) {
		Random random = new Random(7919L * (repetition + 1) + scenario.name().hashCode());
		int worlds = reasoner == BaseReasoner.OWL_FULL ? 5 : 8;
		int[] names = new int[64];
		for (int i = 0; i < names.length; i++) {
			names[i] = i;
		}
		List<Integer> shuffled = new ArrayList<>();
		for (int n : names) {
			shuffled.add(n);
		}
		Collections.shuffle(shuffled, random);
		for (int i = 0; i < names.length; i++) {
			names[i] = shuffled.get(i);
		}
		List<String> blocks = new ArrayList<>(scenario.build().blocks(new Random(random.nextLong()), names, worlds));
		blocks.removeIf(String::isEmpty);
		if (repetition % 2 == 1) {
			Collections.shuffle(blocks, random);
		}
		return blocks;
	}

	// ---- what a dataset answers

	private static Map<String, String> apply(Setting setting) {
		Map<String, String> before = new LinkedHashMap<>();
		for (String property : PROPERTIES) {
			before.put(property, System.getProperty(property));
			String value = setting.values().get(property);
			if (value == null) {
				System.clearProperty(property);
			} else {
				System.setProperty(property, value);
			}
		}
		return before;
	}

	private static void restore(Map<String, String> before) {
		before.forEach((property, value) -> {
			if (value == null) {
				System.clearProperty(property);
			} else {
				System.setProperty(property, value);
			}
		});
	}

	private static String masked(String row) {
		return UUID.matcher(row).replaceAll("_:uuid");
	}

	private static Map<String, Set<String>> everything(Harness h) {
		Map<String, Set<String>> all = new TreeMap<>();
		h.snapshot().forEach((graph, rows) -> {
			Set<String> kept = new TreeSet<>();
			rows.forEach(row -> kept.add(masked(row)));
			all.put(graph, kept);
		});
		for (String row : h.rows("SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?w } }")) {
			String name = row.substring(row.indexOf('=') + 1);
			Set<String> kept = new TreeSet<>();
			h.rows("SELECT ?s ?p ?o WHERE { GRAPH <" + name + "> { ?s ?p ?o } }").forEach(r -> kept.add(masked(r)));
			all.put("counterpart " + name, kept);
		}
		all.put("circles", new TreeSet<>(h.circles()));
		return all;
	}

	/** The statements of the report in the order the graph gives them: they are written in the order of the diagnoses, with labels that do not change from one evaluation to the next. */
	private static List<String> reportOrder(Harness h) {
		DatasetGraph dataset = h.dataset();
		List<String> rows = new ArrayList<>();
		dataset.begin(ReadWrite.READ);
		try (QueryExecution execution = QueryExecutionFactory.create(QueryFactory.create(REPORT), DatasetFactory.wrap(dataset))) {
			ResultSet results = execution.execSelect();
			while (results.hasNext()) {
				var row = results.next();
				rows.add(masked(row.get("s") + " " + row.get("p") + " " + row.get("o")));
			}
		} finally {
			dataset.end();
		}
		return rows;
	}

	static Answers answers(BaseReasoner reasoner, Scenario scenario, List<String> blocks, Setting setting) {
		Map<String, String> before = apply(setting);
		try {
			Harness h = CheckDatasets.open(reasoner, scenario.option());
			h.load(String.join("", blocks));
			return new Answers(everything(h), reportOrder(h), null);
		} catch (RuntimeException e) {
			return new Answers(Map.of(), List.of(), e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()).replaceAll("\\s+", " "));
		} finally {
			restore(before);
			CheckDatasets.closeAll();
		}
	}

	static String describe(Answers reference, Answers actual) {
		if (reference.error() != null || actual.error() != null) {
			return "error: reference " + reference.error() + ", actual " + actual.error();
		}
		if (!reference.content().equals(actual.content())) {
			return IncrementalDifferentialTest.difference(reference.content(), actual.content());
		}
		return "same statements, other order of the report:\n  reference " + reference.reportOrder().stream().limit(40).toList() + "\n  actual    " + actual.reportOrder().stream().limit(40).toList();
	}

	/**
	 * Whether the order of the report is a thing to ask. The statements of a result that is about one world and has several focus nodes come in the order that Jena's report of validity gives
	 * them, and that order is not the same from one evaluation to the next even with the controls one at a time (the reference of this test is not repeatable there: the first run of
	 * this test found it, with random datasets on OWL Mini). Where no two results of the report are about the same world, compared with the same world, by the same component, the order is
	 * the order of the diagnoses and it is asked.
	 */
	static boolean orderIsAsked(Answers answers) {
		Map<String, StringBuilder> keys = new TreeMap<>();
		for (String row : answers.reportOrder()) {
			String[] part = row.split(" ", 3);
			if (part[1].endsWith("validatedWorld") || part[1].endsWith("comparedWith") || part[1].endsWith("sourceConstraintComponent")) {
				keys.computeIfAbsent(part[0], k -> new StringBuilder()).append(part[1]).append('=').append(part[2]).append(';');
			}
		}
		Set<String> seen = new TreeSet<>();
		for (StringBuilder key : keys.values()) {
			if (!seen.add(key.toString())) {
				return false;
			}
		}
		return true;
	}

	private static boolean same(Answers reference, Answers actual) {
		return java.util.Objects.equals(reference.error(), actual.error()) && reference.content().equals(actual.content())
			&& (!orderIsAsked(reference) || reference.reportOrder().equals(actual.reportOrder()));
	}

	// ---- the tests

	/** The answers, the qualifications, the report and its order with 1, 2 and 8 threads, cut and whole, gate on and off, are those of the controls one at a time. */
	@ParameterizedTest(name = "{0}: {1}")
	@MethodSource("cases")
	void everySettingAnswersAsTheReference(BaseReasoner reasoner, Scenario scenario) {
		synchronized (ParallelControlsIndependentTest.class) {
			List<String> problems = new ArrayList<>();
			for (int repetition = 0; repetition < REPS; repetition++) {
				List<String> blocks = data(scenario, reasoner, repetition);
				Answers reference = answers(reasoner, scenario, blocks, REFERENCE);
				for (Setting setting : SETTINGS) {
					Answers actual = answers(reasoner, scenario, blocks, setting);
					if (!same(reference, actual)) {
						problems.add("repetition " + repetition + ", " + setting.name() + ": " + describe(reference, actual) + "\n  data: " + String.join("", blocks).replace("\n", " "));
					}
				}
			}
			assertTrue(problems.isEmpty(), () -> problems.size() + " difference(s) from the reference, the first:\n" + problems.get(0).substring(0, Math.min(problems.get(0).length(), 6000)));
		}
	}

	/** The reference is itself repeatable, in content and in the order of the report: otherwise the order would not be a thing to ask of the other settings. */
	@ParameterizedTest(name = "{0}: {1}")
	@MethodSource("cases")
	void theReferenceIsRepeatable(BaseReasoner reasoner, Scenario scenario) {
		if (reasoner == BaseReasoner.OWL_FULL) {
			return;
		}
		synchronized (ParallelControlsIndependentTest.class) {
			List<String> blocks = data(scenario, reasoner, 0);
			Answers first = answers(reasoner, scenario, blocks, REFERENCE);
			Answers second = answers(reasoner, scenario, blocks, REFERENCE);
			assertTrue(same(first, second), describe(first, second));
		}
	}

	/** The data do give something to compare: across the scenarios, controls that find clashes and a report, so that the equality above is not the equality of empty answers. */
	@Test
	void theScenariosFindSomething() {
		synchronized (ParallelControlsIndependentTest.class) {
			int disagreements = 0;
			int reports = 0;
			int ordered = 0;
			for (Scenario scenario : scenarios()) {
				for (int repetition = 0; repetition < 2; repetition++) {
					Answers reference = answers(BaseReasoner.OWL_MINI, scenario, data(scenario, BaseReasoner.OWL_MINI, repetition), REFERENCE);
					assertEquals(null, reference.error(), scenario.name());
					reports += reference.reportOrder().isEmpty() ? 0 : 1;
					ordered += !reference.reportOrder().isEmpty() && orderIsAsked(reference) ? 1 : 0;
					disagreements += reference.content().values().stream().flatMap(Set::stream).anyMatch(row -> row.contains("dec:disagreesWith") || row.contains("dec:inconsistentWorld")) ? 1 : 0;
				}
			}
			assertTrue(reports >= 20, "reports found: " + reports);
			assertTrue(ordered >= 12, "datasets whose report has an order to ask: " + ordered);
			assertTrue(disagreements >= 14, "datasets with a disagreement or an incoherent world: " + disagreements);
		}
	}
}
