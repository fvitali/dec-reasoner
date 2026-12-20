/*
 * SPDX-License-Identifier: MIT
 * ParallelUnionsTest.java - the unions to the backend of the OWL control on several threads change no answer.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.QueryCancelledException;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * With {@code dec.opt.parallelUnions} on (the default; {@code =false} turns it off) the unions to the backend that the comparisons of a level will ask are made on several threads ({@link OwlControl#uniteAhead}); the
 * comparisons then find them made. For the paintings of the 1.0 evaluation at the smallest size (35 worlds, with seeded disagreements of OWL between worlds) and for worlds written to
 * disagree in many pairs, with the switch off and on: the same unions are made (the same count of runs of the backend), and every answer, the diagnoses and the report included,
 * is the same; and no thread of the unions outlives an evaluation that ran out of time.
 */
@Tag("incrementale")
class ParallelUnionsTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String PREFIXES = "PREFIX : <urn:example:>\nPREFIX dec: <http://w3id.org/conjectures/>\nPREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\n"
		+ "PREFIX owl: <http://www.w3.org/2002/07/owl#>\nPREFIX xsd: <http://www.w3.org/2001/XMLSchema#>\n";

	/** What one evaluation gave: the answers in a form that does not depend on blank labels, and the counts of the control. */
	private record Run(Set<String> answers, int unions, int ahead, int disagreements, long millis) {
	}

	private static Path data() {
		String given = System.getProperty("paintings.data", System.getenv("BENCH_DATA"));
		if (given != null) {
			return Path.of(given);
		}
		return Path.of("evaluation", "data");
	}

	private static String form(Node node) {
		return node.isBlank() ? "_:b" : node.toString();
	}

	private static void collect(String graph, Graph view, Set<String> into) {
		view.find().forEachRemaining((Triple t) -> into.add(graph + " " + form(t.getSubject()) + " " + form(t.getPredicate()) + " " + form(t.getObject())));
	}

	/** Runs an evaluation with the switch as given (and the pair cut as given), and reads everything it answers. */
	private static Run run(Supplier<Reasoner> backend, Loader load, boolean parallel, int threads, boolean cut) {
		String[] before = { System.getProperty(OwlControl.PARALLEL_UNIONS_PROPERTY), System.getProperty(OwlControl.PARALLEL_UNIONS_THREADS_PROPERTY), System.getProperty(PairCut.PROPERTY) };
		System.setProperty(OwlControl.PARALLEL_UNIONS_PROPERTY, Boolean.toString(parallel));
		System.setProperty(OwlControl.PARALLEL_UNIONS_THREADS_PROPERTY, Integer.toString(threads));
		System.setProperty(PairCut.PROPERTY, Boolean.toString(!cut));
		System.setProperty("dec.eagerWorlds", "true");
		DecDataset dataset = new DecDataset(null, false, false, 600_000, backend.get(), "0");
		try {
			dataset.begin(ReadWrite.WRITE);
			load.into(dataset);
			dataset.commit();
			dataset.end();
			dataset.begin(ReadWrite.READ);
			Evaluation evaluation;
			long started = System.nanoTime();
			try {
				evaluation = dataset.evaluation();
			} finally {
				dataset.end();
			}
			long millis = (System.nanoTime() - started) / 1_000_000;
			Set<String> answers = new TreeSet<>();
			collect("default", evaluation.defaultView(), answers);
			for (Node name : evaluation.graphNames()) {
				collect(name.toString(), evaluation.namedView(name), answers);
			}
			EvaluationStats stats = evaluation.stats();
			long disagreements = answers.stream().filter(row -> row.contains("disagreesWith") || row.contains("inconsistentWorld")).count();
			return new Run(answers, stats.unionRuns(), stats.unionsAhead(), (int) disagreements, millis);
		} finally {
			System.clearProperty("dec.eagerWorlds");
			restore(OwlControl.PARALLEL_UNIONS_PROPERTY, before[0]);
			restore(OwlControl.PARALLEL_UNIONS_THREADS_PROPERTY, before[1]);
			restore(PairCut.PROPERTY, before[2]);
			dataset.close();
		}
	}

	private static void restore(String name, String value) {
		if (value == null) {
			System.clearProperty(name);
		} else {
			System.setProperty(name, value);
		}
	}

	/** Fills a dataset in a write transaction. */
	private interface Loader {
		void into(DecDataset dataset);
	}

	private static Loader paintings(String size, String config) {
		org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(data().resolve("renaissance-wd-" + size + ".trig")), "the data of the paintings are not in " + data().toAbsolutePath() + ": give them with -Dpaintings.data or BENCH_DATA");
		MeasureScenario.Payload payload = MeasureScenario.renaissance(data(), size, config).payload();
		return dataset -> {
			for (Quad quad : payload.quads()) {
				dataset.add(quad);
			}
		};
	}

	/** Worlds believed by one person each; the shared world holds a schema of disjoint classes and functional properties; the global control is asked for. */
	private static Loader written(String... worlds) {
		StringBuilder data = new StringBuilder(PREFIXES).append("INSERT DATA {\n:believes a dec:doxasticPredicate . [] dec:checkInconsistencies true . :sh a dec:sharedWorld .\n")
			.append("GRAPH :sh { :Bird owl:disjointWith :Fish . :born a owl:FunctionalProperty . :Vinci owl:differentFrom :Florence . }\n");
		for (int i = 0; i < worlds.length; i++) {
			data.append(":P").append(i + 1).append(" :believes :W").append(i + 1).append(" .\nGRAPH :W").append(i + 1).append(" { ").append(worlds[i]).append(" }\n");
		}
		String update = data.append("}").toString();
		return dataset -> UpdateExec.dataset(dataset).update(UpdateFactory.create(update)).execute();
	}

	/** Twelve worlds: the odd ones say that the hub is a bird, the even ones that it is a fish, and some give it two birthplaces: many pairs disagree, many do not. */
	private static Loader manyDisagreements() {
		String[] worlds = new String[12];
		for (int i = 0; i < worlds.length; i++) {
			worlds[i] = ":Leo a " + (i % 2 == 0 ? ":Bird" : ":Fish") + " . :Work" + i + " :by :Leo . " + (i % 3 == 0 ? ":Leo :born " + (i % 2 == 0 ? ":Vinci" : ":Florence") + " ." : "");
		}
		return written(worlds);
	}

	/** The counts go to the console and, if {@code -Dparallelunions.log} names a file, to it (the console of the build tool does not always show them). */
	private static void report(String line) {
		System.out.println(line);
		String file = System.getProperty("parallelunions.log");
		if (file != null) {
			try {
				Files.writeString(Path.of(file), line + "\n", java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
			} catch (java.io.IOException e) {
				throw new java.io.UncheckedIOException(e);
			}
		}
	}

	static Stream<Arguments> paintingCases() {
		return Stream.of("micro", "mini").flatMap(reasoner -> Stream.of("B", "C").map(config -> Arguments.of(reasoner, config)));
	}

	@ParameterizedTest(name = "paintings {0} {1}")
	@MethodSource("paintingCases")
	void thePaintingsAnswerTheSameWithTheSwitchOn(String reasoner, String config) {
		Loader load = paintings("1250", config);
		Run off = run(() -> Measure20.reasoner(reasoner), load, false, 4, true);
		Run on = run(() -> Measure20.reasoner(reasoner), load, true, 4, true);
		report("PARALLELUNIONS " + reasoner + " " + config + ": " + off.unions() + " unions, " + on.ahead() + " of them ahead on threads, " + off.disagreements() + " rows of disagreement");
		assertEquals(off.answers(), on.answers(), "the answers differ");
		assertEquals(off.unions(), on.unions(), "the same unions are made");
		assertEquals(0, off.ahead(), "nothing is made ahead with the switch off");
		assertTrue(on.unions() < 2 || on.ahead() > 0, "the unions are made ahead on threads: " + on);
	}

	static Stream<Arguments> writtenCases() {
		return Stream.of("rdfs", "micro", "mini", "full").flatMap(reasoner -> Stream.of(true, false).map(cut -> Arguments.of(reasoner, cut)));
	}

	@ParameterizedTest(name = "disagreements {0}, pair cut {1}")
	@MethodSource("writtenCases")
	void worldsThatDisagreeInManyPairsAnswerTheSameWithTheSwitchOn(String reasoner, boolean cut) {
		Loader load = manyDisagreements();
		Run off = run(() -> Measure20.reasoner(reasoner), load, false, 4, cut);
		Run on = run(() -> Measure20.reasoner(reasoner), load, true, 4, cut);
		report("PARALLELUNIONS written " + reasoner + " cut " + cut + ": " + off.unions() + " unions, " + on.ahead() + " ahead, " + off.disagreements() + " rows of disagreement");
		assertEquals(off.answers(), on.answers(), "the answers differ");
		assertEquals(off.unions(), on.unions(), "the same unions are made");
		if (!reasoner.equals("rdfs")) {
			assertTrue(off.disagreements() > 0, "the worlds disagree, or the comparison compares nothing");
			assertTrue(off.unions() < 2 || on.ahead() > 0, "the unions are made ahead on threads: " + on);
		}
	}

	static Stream<Arguments> eightThreadsCases() {
		return Stream.of("rdfs", "micro", "mini", "full").flatMap(reasoner -> Stream.of("B", "C").map(config -> Arguments.of(reasoner, config)));
	}

	/** How many times the run on eight threads is repeated against the run on one: {@code -Dparallelunions.repeat}, three by default (a race shows up in some runs only). */
	private static int repeat() {
		return Integer.getInteger("parallelunions.repeat", 3);
	}

	/**
	 * The validations of the worlds by themselves, of the unions and of the pieces of the unions that are cut are made on eight threads, with the cut and the cost gate at work: every
	 * answer, the diagnoses and the report included, and the unions that are made, are those of the run on one thread, in every repetition.
	 */
	@ParameterizedTest(name = "eight threads against one, paintings {0} {1}")
	@MethodSource("eightThreadsCases")
	void eightThreadsAnswerTheSameAsOneOnThePaintings(String reasoner, String config) {
		Loader load = paintings("1250", config);
		Run one = run(() -> Measure20.reasoner(reasoner), load, false, 1, true);
		long bestOne = one.millis();
		long bestEight = Long.MAX_VALUE;
		for (int i = 0; i < repeat(); i++) {
			Run eight = run(() -> Measure20.reasoner(reasoner), load, true, 8, true);
			Run again = run(() -> Measure20.reasoner(reasoner), load, false, 1, true);
			bestOne = Math.min(bestOne, again.millis());
			bestEight = Math.min(bestEight, eight.millis());
			report("PARALLELUNIONS 8 threads " + reasoner + " " + config + " #" + i + ": " + one.unions() + " unions, " + eight.ahead() + " ahead, " + one.disagreements() + " rows of disagreement; evaluation ms: one thread "
				+ again.millis() + " (first run " + one.millis() + "), eight threads " + eight.millis());
			assertEquals(one.answers(), eight.answers(), "the answers differ, repetition " + i);
			assertEquals(one.answers(), again.answers(), "one thread answers the same twice, repetition " + i);
			assertEquals(one.unions(), eight.unions(), "the same unions are made, repetition " + i);
		}
		report("PARALLELUNIONS best ms " + reasoner + " " + config + ": one thread " + bestOne + ", eight threads " + bestEight);
	}

	@ParameterizedTest(name = "eight threads against one, disagreements {0}")
	@MethodSource("engines")
	void eightThreadsAnswerTheSameAsOneOnWorldsThatDisagree(String reasoner) {
		Loader load = manyDisagreements();
		Run one = run(() -> Measure20.reasoner(reasoner), load, false, 1, true);
		for (int i = 0; i < repeat(); i++) {
			Run eight = run(() -> Measure20.reasoner(reasoner), load, true, 8, true);
			assertEquals(one.answers(), eight.answers(), "the answers differ, repetition " + i);
			assertEquals(one.unions(), eight.unions(), "the same unions are made, repetition " + i);
		}
	}

	static Stream<String> engines() {
		return Stream.of("rdfs", "micro", "mini", "full");
	}

	/** One thread, or the switch absent: the unions are made one at a time, as before. */
	@Test
	void oneThreadMakesNothingAhead() {
		Run one = run(() -> Measure20.reasoner("micro"), manyDisagreements(), true, 1, true);
		assertEquals(0, one.ahead());
		Run off = run(() -> Measure20.reasoner("micro"), manyDisagreements(), false, 1, true);
		assertEquals(off.answers(), one.answers());
	}

	/** A user's reasoner (not one of the standard ones) has no shortcuts, so no unions are kept by content and none is made ahead. */
	@Test
	void aReasonerOfTheUserIsNotParallel() {
		Run generic = run(() -> new org.apache.jena.reasoner.rulesys.GenericRuleReasoner(java.util.List.of()), manyDisagreements(), true, 4, true);
		assertEquals(0, generic.ahead());
	}

	private static long threadsOfUnions() {
		return Thread.getAllStackTraces().keySet().stream().filter(t -> t.getName().startsWith("dec-union-") && t.isAlive()).count();
	}

	/** An evaluation that runs out of time during the controls leaves no thread of the unions behind (the validation in progress ends by itself, and no other starts). */
	@Test
	void noThreadOutlivesAnEvaluationThatRanOutOfTime() throws InterruptedException {
		Loader load = paintings("1250", "B");
		System.setProperty(OwlControl.PARALLEL_UNIONS_PROPERTY, "true");
		System.setProperty(OwlControl.PARALLEL_UNIONS_THREADS_PROPERTY, "4");
		try {
			for (int cap : new int[] { 400, 900, 1600, 2500 }) {
				DecDataset dataset = new DecDataset(null, false, false, cap, Measure20.reasoner("mini"), "0");
				try {
					dataset.begin(ReadWrite.WRITE);
					load.into(dataset);
					dataset.commit();
					dataset.end();
					dataset.begin(ReadWrite.READ);
					try {
						dataset.evaluation();
					} catch (QueryCancelledException expired) {
						// the cap ended it, where it was
					} finally {
						dataset.end();
					}
				} finally {
					dataset.close();
				}
			}
			long limit = System.nanoTime() + 120_000_000_000L;
			while (threadsOfUnions() > 0 && System.nanoTime() < limit) {
				Thread.sleep(200);
			}
			assertEquals(0, threadsOfUnions(), "threads of the unions are still alive");
		} finally {
			System.clearProperty(OwlControl.PARALLEL_UNIONS_PROPERTY);
			System.clearProperty(OwlControl.PARALLEL_UNIONS_THREADS_PROPERTY);
		}
	}

	@Test
	void theSwitchIsOnByDefault() {
		String before = System.getProperty(OwlControl.PARALLEL_UNIONS_PROPERTY);
		String threads = System.getProperty(OwlControl.PARALLEL_UNIONS_THREADS_PROPERTY);
		try {
			System.clearProperty(OwlControl.PARALLEL_UNIONS_PROPERTY);
			System.setProperty(OwlControl.PARALLEL_UNIONS_THREADS_PROPERTY, "4");
			Reasoner mini = org.apache.jena.reasoner.ReasonerRegistry.getOWLMiniReasoner();
			assertTrue(new OwlControl(mini, null, null).parallelUnions());
			System.setProperty(OwlControl.PARALLEL_UNIONS_PROPERTY, "false");
			assertFalse(new OwlControl(mini, null, null).parallelUnions());
		} finally {
			restore(OwlControl.PARALLEL_UNIONS_PROPERTY, before);
			restore(OwlControl.PARALLEL_UNIONS_THREADS_PROPERTY, threads);
		}
	}
}
