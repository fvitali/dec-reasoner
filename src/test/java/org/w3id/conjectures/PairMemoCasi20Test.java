/*
 * SPDX-License-Identifier: MIT
 * PairMemoCasi20Test.java - the memory of the pair verdicts does not change the answers on the files of the cases 2.0.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The cells of {@link Casi20Run} on the file of 1,250 graphs of the cases 2.0 (every engine, modes A, B and C) and on a sample of the series, evaluated with the memory and without it
 * ({@code dec.opt.pairMemo=false}): the observables of the judge ({@code .obs.tsv}, expected, got and verdict of each) and the counters that the memory must not change (graphs and statements of
 * the answers, counterparts, circles, occurrences, visits, closures, the pairs that reach the question of the union, the cut and the unions made, the pairs by level) are the same; the
 * calls of the memory are the same and its computations are fewer where the same contents come back. The paths are those of the folder {@code reasoner}, where the tests run.
 */
class PairMemoCasi20Test {
	static {
		// the cells are run in this JVM before anything else has started Jena
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final Path DATA = Path.of("bench/casi-2.0/dati");
	private static final Path EXPECTED = Path.of("bench/casi-2.0/expected-c20.tsv");
	private static final Path KNOWN = Path.of("bench/casi-2.0/expected-c20-noti.tsv");
	private static final List<String> SAME = List.of("status", "answerGraphs", "answerTriples", "counterparts", "circles", "occurrences", "visits", "closures", "backendRuns", "passes", "reused",
		"pairsToUnite", "pairsCut", "unionRuns", "kinds", "casesAgree", "casesTotal", "disagreeing", "fKinds", "cuts.calls", "closedfor.calls");

	@TempDir
	Path out;

	@AfterEach
	void restore() {
		System.clearProperty(PairMemo.PROPERTY);
	}

	private Map<String, String> cell(String label, String overlay, Path expected, Path known, String engine, String mode, boolean memory) throws IOException {
		Path folder = out.resolve(memory ? "with" : "without").resolve(label);
		Files.createDirectories(folder);
		if (memory) {
			System.clearProperty(PairMemo.PROPERTY);
		} else {
			System.setProperty(PairMemo.PROPERTY, "false");
		}
		Casi20Run.cell(label, "1250", overlay == null ? null : Path.of(overlay), engine, mode, expected, known, 600, folder);
		Map<String, String> values = new LinkedHashMap<>();
		for (String line : Files.readAllLines(folder.resolve(label + ".cell"))) {
			int at = line.indexOf('=');
			values.put(line.substring(0, at), line.substring(at + 1));
		}
		values.put("obs", String.join("\n", Files.readAllLines(folder.resolve(label + ".obs.tsv"))));
		return values;
	}

	/** Runs a cell with and without the memory and compares; returns the counters with the memory (calls, hits). */
	private long[] compare(String label, String overlay, Path expected, Path known, String engine, String mode) throws IOException {
		Map<String, String> with = cell(label, overlay, expected, known, engine, mode, true);
		Map<String, String> without = cell(label, overlay, expected, known, engine, mode, false);
		assertEquals("ok", without.get("status"), label + " without the memory");
		assertEquals(without.get("obs"), with.get("obs"), label + ": the observables");
		for (String key : SAME) {
			assertEquals(without.get(key), with.get(key), label + ": " + key);
		}
		for (String key : without.keySet()) {
			if (key.matches("level\\.\\w+\\.(pairs_\\w+|worlds|visits|closures|counterparts|counterpart_forms)")) {
				assertEquals(without.get(key), with.get(key), label + ": " + key);
			}
		}
		long calls = Long.parseLong(with.get("cuts.calls"));
		long hits = Long.parseLong(with.get("cuts.hits"));
		long computed = Long.parseLong(with.get("cuts.computed"));
		assertEquals(calls, hits + computed, label);
		assertEquals(0, Long.parseLong(without.get("cuts.hits")), label);
		assertEquals(Long.parseLong(without.get("cuts.calls")), Long.parseLong(without.get("cuts.computed")), label);
		long closedCalls = Long.parseLong(with.get("closedfor.calls"));
		assertEquals(closedCalls, Long.parseLong(with.get("closedfor.hits")) + Long.parseLong(with.get("closedfor.computed")), label);
		return new long[] { calls, hits, closedCalls, Long.parseLong(with.get("closedfor.hits")) };
	}

	/** The file of 1,250 with all the cases: the four engines, the three modes. */
	@Test
	void theFileOf1250WithAllTheCases() throws IOException {
		org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(DATA), "the cases of the series (bench/casi-2.0) are not part of this repository");
		String overlay = DATA.resolve("renaissance-wd-1250-c20-overlay.trig").toString();
		long calls = 0;
		long hits = 0;
		for (String engine : List.of("rdfs", "micro", "mini", "full")) {
			for (String mode : List.of("A", "B", "C")) {
				long[] counts = compare("full__" + engine + "-" + mode, overlay, EXPECTED, KNOWN, engine, mode);
				calls += counts[0];
				hits += counts[1];
			}
		}
		assertTrue(calls > 0, "the controls ask the cut");
		assertTrue(hits > 0, "and the same contents come back");
	}

	/** A sample of the series (every fifth, by name), with RDFS and OWL Micro in the modes A and C. */
	@Test
	void aSampleOfTheSeries() throws IOException {
		org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(DATA), "the cases of the series (bench/casi-2.0) are not part of this repository");
		Path series = DATA.resolve("serie");
		List<String> names = new ArrayList<>();
		try (Stream<Path> files = Files.list(series)) {
			files.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".expected.tsv")).map(n -> n.substring(0, n.length() - ".expected.tsv".length())).sorted().forEach(names::add);
		}
		assertTrue(names.size() > 20, "the series are in " + series);
		for (int i = 0; i < names.size(); i += 5) {
			String name = names.get(i);
			compare(name + "__rdfs-C", series.resolve(name + "-overlay.trig").toString(), series.resolve(name + ".expected.tsv"), null, "rdfs", "C");
			compare(name + "__micro-A", series.resolve(name + "-overlay.trig").toString(), series.resolve(name + ".expected.tsv"), null, "micro", "A");
		}
	}
}
