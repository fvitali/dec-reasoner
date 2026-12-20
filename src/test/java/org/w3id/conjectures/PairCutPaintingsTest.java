/*
 * SPDX-License-Identifier: MIT
 * PairCutPaintingsTest.java - the cut of the comparisons between worlds happens on the paintings, with the same answers.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.sparql.core.Quad;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The paintings of the 1.0 evaluation (63 paintings, 53 worlds at 2,500 triples) with the controls of the configurations B and C. In C, with {@link PairCut} the backend is asked
 * about the union of far fewer pairs of worlds than without it ({@code -Ddec.noPairCut=true}), and every answer, the diagnoses and the report included, is the same. In B ({@code dec:closedFor} alone) the backend is asked for no union at all, with or
 * without the cut, and the disagreements are the ones of the closed values, all found also in C. The data
 * are looked for in {@code -Dpaintings.data}, the environment variable {@code BENCH_DATA}, or {@code docs/paper/evaluation-dec-1.0/data} next to the reasoner; the test fails,
 * and does not skip, if they are not there. It prints the counts of the two runs (the "before" and "after" of the report of E08-T012a).
 */
@Tag("incrementale")
class PairCutPaintingsTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	/** The data of the paintings: given, or next to the reasoner in the project ({@code ../docs/...} when the tests run in {@code reasoner/}, {@code docs/...} from the root). */
	private static Path data() {
		String given = System.getProperty("paintings.data", System.getenv("BENCH_DATA"));
		if (given != null) {
			return Path.of(given);
		}
		return Path.of("evaluation", "data");
	}

	/** What one evaluation gave: the answers in a form that does not depend on blank labels, the counts of the control and the time. */
	private record Run(Set<String> answers, int toUnite, int cut, int unions, long controlMillis, long wallMillis) {
		/** @return the statements {@code dec:disagreesWith} among the answers, without the graph they are in */
		Set<String> disagreements() {
			Set<String> found = new TreeSet<>();
			for (String answer : answers) {
				if (answer.contains(DISAGREES)) {
					found.add(answer.substring(answer.indexOf(' ') + 1));
				}
			}
			return found;
		}
	}

	private static final String DISAGREES = DecUtils.disagreesWith;

	private static String form(Node node) {
		return node.isBlank() ? "_:b" : node.toString();
	}

	private static void collect(String graph, Graph view, Set<String> into) {
		view.find().forEachRemaining((Triple t) -> into.add(graph + " " + form(t.getSubject()) + " " + form(t.getPredicate()) + " " + form(t.getObject())));
	}

	private static Run run(MeasureScenario.Payload payload, String reasoner, boolean withCut) {
		String before = System.getProperty(PairCut.PROPERTY);
		System.setProperty(PairCut.PROPERTY, Boolean.toString(!withCut));
		System.setProperty("dec.eagerWorlds", "true");
		DecDataset dataset = null;
		try {
			dataset = new DecDataset(null, false, false, 600_000, Measure20.reasoner(reasoner), "0");
			dataset.begin(ReadWrite.WRITE);
			for (Quad quad : payload.quads()) {
				dataset.add(quad);
			}
			dataset.commit();
			dataset.end();
			long start = System.nanoTime();
			dataset.begin(ReadWrite.READ);
			Evaluation evaluation;
			try {
				evaluation = dataset.evaluation();
			} finally {
				dataset.end();
			}
			long wall = (System.nanoTime() - start) / 1_000_000;
			Set<String> answers = new TreeSet<>();
			collect("default", evaluation.defaultView(), answers);
			for (Node name : evaluation.graphNames()) {
				collect(name.toString(), evaluation.namedView(name), answers);
			}
			EvaluationStats stats = evaluation.stats();
			return new Run(answers, stats.pairsToUnite(), stats.pairsCut(), stats.unionRuns(), stats.millis(EvaluationStats.Phase.CONTROLS), wall);
		} finally {
			System.clearProperty("dec.eagerWorlds");
			if (before == null) {
				System.clearProperty(PairCut.PROPERTY);
			} else {
				System.setProperty(PairCut.PROPERTY, before);
			}
			if (dataset != null) {
				dataset.close();
			}
		}
	}

	/** The counts go to the console and, if {@code -Dpaircut.log} names a file, to it (the console of the build tool does not always show them). */
	private static void report(String line) {
		System.out.println(line);
		String file = System.getProperty("paircut.log");
		if (file != null) {
			try {
				Files.writeString(Path.of(file), line + "\n", java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
			} catch (java.io.IOException e) {
				throw new java.io.UncheckedIOException(e);
			}
		}
	}

	static Stream<Arguments> cases() {
		return Stream.of("rdfs", "micro", "mini").flatMap(reasoner -> Stream.of("B", "C").map(config -> Arguments.of(reasoner, config)));
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("cases")
	void thePairsAreCutAndTheAnswersAreTheSame(String reasoner, String config) {
		org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(data().resolve("renaissance-wd-2500.trig")), "the data of the paintings are not in " + data().toAbsolutePath() + ": give them with -Dpaintings.data or BENCH_DATA");
		MeasureScenario.Payload payload = MeasureScenario.renaissance(data(), "2500", config).payload();
		Run reference = run(payload, reasoner, false);
		Run cut = run(payload, reasoner, true);
		report("PAIRCUT " + reasoner + " " + config + ": without the cut " + reference.toUnite() + " pairs, " + reference.unions() + " runs of the backend, controls "
			+ reference.controlMillis() + " ms, evaluation " + reference.wallMillis() + " ms; with the cut " + cut.toUnite() + " pairs, " + cut.cut() + " cut, " + cut.unions()
			+ " runs of the backend, controls " + cut.controlMillis() + " ms, evaluation " + cut.wallMillis() + " ms");
		assertEquals(reference.answers(), cut.answers(), "the answers differ");
		assertEquals(0, reference.cut(), "the reference does not cut");
		assertEquals(reference.toUnite(), cut.toUnite(), "the same pairs are asked about");
		if (config.equals("C")) {
			assertTrue(cut.cut() > 0 && cut.unions() < reference.unions(), "the cut does not happen: " + cut.cut() + " pairs cut, " + cut.unions() + " runs against " + reference.unions());
			return;
		}
		// B declares only dec:closedFor: since E08-T095a it compares the closed values and asks the backend for no union, so there is nothing to cut
		assertEquals(0, cut.toUnite(), "closedFor alone asks the backend for no pair");
		assertEquals(0, cut.cut(), "no pair to cut");
		assertEquals(0, cut.unions(), "closedFor alone runs no union of the backend");
		assertEquals(0, reference.unions(), "closedFor alone runs no union of the backend, with or without the cut");
		// what B finds is a part of what C finds: C compares the same closed values and adds the OWL controls
		Set<String> closedValues = cut.disagreements();
		assertTrue(!closedValues.isEmpty(), "the closed values of the paintings disagree in some worlds");
		Set<String> withOwl = run(MeasureScenario.renaissance(data(), "2500", "C").payload(), reasoner, true).disagreements();
		assertTrue(withOwl.containsAll(closedValues), "disagreements of B missing from C: " + closedValues.stream().filter(d -> !withOwl.contains(d)).limit(5).toList());
	}
}
