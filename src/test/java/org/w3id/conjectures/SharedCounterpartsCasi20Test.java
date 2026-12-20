/*
 * SPDX-License-Identifier: MIT
 * SharedCounterpartsCasi20Test.java - the sharing of the levels and the pairs of the controls, of the occurrences of the tree and the projection of the unions do not change the answers on the files of the cases 2.0.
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
 * The cells of {@link Casi20Run} on the file of 1,250 graphs of the cases 2.0 (every engine, modes A, B and C) and on a sample of the series, evaluated without the sharing
 * ({@code dec.opt.sharedCounterparts=false}), with it, and with the check of the keys ({@code verify}, which compares every pair and fails when a key does not hold): the observables of the
 * judge ({@code .obs.tsv}) and the counters that the sharing must not change (graphs and statements of the answers, counterparts, circles, occurrences, visits, closures, the unions made) are the same.
 * With the sharing the pairs compared are fewer where the same levels come back, and the subtrees computed and reused are counted. The paths are those of the folder {@code reasoner}, where the tests run.
 *
 * <p>the reference is the evaluation with the three switches off ({@code dec.opt.sharedCounterparts=false}, {@code dec.opt.sharedTree=none}, {@code dec.opt.projectUnions=false}); the modes compared are
 * all on (the default), all on with the checks, and each of the two new switches alone. Besides the observables of the judge, the answer itself is compared: the digest of the default view, of every
 * named view and of every counterpart that {@link Casi20Run} writes when {@code casi20.digest} is true. The occurrences of the tree and the unions made are fewer, not different.
 */
class SharedCounterpartsCasi20Test {
	static {
		// the cells are run in this JVM before anything else has started Jena
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final Path DATA = Path.of("bench/casi-2.0/dati");
	private static final Path EXPECTED = Path.of("bench/casi-2.0/expected-c20.tsv");
	private static final Path KNOWN = Path.of("bench/casi-2.0/expected-c20-noti.tsv");
	private static final List<String> SAME = List.of("status", "answerGraphs", "answerTriples", "counterparts", "circles", "closures", "passes", "casesAgree", "casesTotal", "disagreeing", "fKinds");

	/** The three switches of one run: the sharing of the levels, of the occurrences of the tree, and the projection of the unions to the backend. */
	private record Modes(String levels, String tree, String projection) {
		@Override
		public String toString() {
			return "levels " + levels + ", tree " + tree + ", projection " + projection;
		}
	}

	private static final Modes REFERENCE = new Modes("false", "none", "false");
	private static final List<Modes> COMPARED = List.of(new Modes("true", "true", "true"), new Modes("verify", "true", "verify"), new Modes("false", "true", "false"), new Modes("false", "none", "true"));

	@TempDir
	Path out;

	@AfterEach
	void restore() {
		System.clearProperty(SharedLevels.PROPERTY);
		System.clearProperty(SharedOccurrences.TREE_PROPERTY);
		System.clearProperty(BackendView.PROPERTY);
		System.clearProperty("casi20.digest");
		System.clearProperty(WorldIndex.NESTED_PROPERTY);
	}

	private Map<String, String> cell(String label, String overlay, Path expected, Path known, String engine, String mode, Modes modes) throws IOException {
		return cell(label, overlay, expected, known, engine, mode, modes, false);
	}

	/**
	 * Runs one cell. With {@code nestedIndexOff} the index of the levels below the root ({@link WorldIndex#NESTED_PROPERTY}) is off: the counters of the work are compared in that setting, because the
	 * reference (no sharing of the levels) indexes the nested levels and the sharing of the levels does not (a level with a shape of its own is not indexed), so with the index on the two sides
	 * would compare the index, not the sharing.
	 */
	private Map<String, String> cell(String label, String overlay, Path expected, Path known, String engine, String mode, Modes modes, boolean nestedIndexOff) throws IOException {
		Path folder = out.resolve(modes.toString().replace(", ", "_").replace(' ', '-') + (nestedIndexOff ? "_nested-index-off" : "")).resolve(label);
		Files.createDirectories(folder);
		if (nestedIndexOff) {
			System.setProperty(WorldIndex.NESTED_PROPERTY, "false");
		} else {
			System.clearProperty(WorldIndex.NESTED_PROPERTY);
		}
		System.setProperty(SharedLevels.PROPERTY, modes.levels());
		System.setProperty(SharedOccurrences.TREE_PROPERTY, modes.tree());
		System.setProperty(BackendView.PROPERTY, modes.projection());
		System.setProperty("casi20.digest", "true");
		Casi20Run.cell(label, "1250", overlay == null ? null : Path.of(overlay), engine, mode, expected, known, 600, folder);
		Map<String, String> values = new LinkedHashMap<>();
		for (String line : Files.readAllLines(folder.resolve(label + ".cell"))) {
			int at = line.indexOf('=');
			values.put(line.substring(0, at), line.substring(at + 1));
		}
		values.put("obs", String.join("\n", Files.readAllLines(folder.resolve(label + ".obs.tsv"))));
		values.put("digest", String.join("\n", Files.readAllLines(folder.resolve(label + ".digest"))));
		return values;
	}

	/** Runs a cell without any sharing, and in each mode compared with it; returns the counts of the default mode (subtrees computed, reused, pairs shared, occurrences saved, unions saved). */
	private long[] compare(String label, String overlay, Path expected, Path known, String engine, String mode) throws IOException {
		Map<String, String> without = cell(label, overlay, expected, known, engine, mode, REFERENCE);
		assertEquals("ok", without.get("status"), label + " without the sharing");
		Map<String, String> withoutWork = cell(label, overlay, expected, known, engine, mode, REFERENCE, true);
		long[] counted = null;
		for (Modes modes : COMPARED) {
			Map<String, String> with = cell(label, overlay, expected, known, engine, mode, modes);
			assertEquals(without.get("obs"), with.get("obs"), label + " (" + modes + "): the observables");
			assertEquals(without.get("digest"), with.get("digest"), label + " (" + modes + "): the answers, graph by graph");
			for (String key : SAME) {
				assertEquals(without.get(key), with.get(key), label + " (" + modes + "): " + key);
			}
			assertTrue(Long.parseLong(with.get("occurrences")) <= Long.parseLong(without.get("occurrences")), label + " (" + modes + "): no more occurrences than one for every path");
			// the counters of the work: both sides with the index of the nested levels off (see cell)
			Map<String, String> withWork = cell(label, overlay, expected, known, engine, mode, modes, true);
			assertTrue(Long.parseLong(withWork.get("unionRuns")) <= Long.parseLong(withoutWork.get("unionRuns")), label + " (" + modes + "): no more unions than as they are");
			assertTrue(Long.parseLong(withWork.get("pairsToUnite")) <= Long.parseLong(withoutWork.get("pairsToUnite")), label + " (" + modes + "): no more pairs than without");
			if (modes.equals(COMPARED.get(0))) {
				assertEquals(0, Long.parseLong(without.get("subtrees.computed")), label);
				assertEquals(0, Long.parseLong(without.get("shared.citations")), label);
				assertEquals(0, Long.parseLong(without.get("projected.graphs")), label);
				counted = new long[] { Long.parseLong(with.get("subtrees.computed")), Long.parseLong(with.get("subtrees.reused")), Long.parseLong(with.get("pairs.shared")),
					Long.parseLong(without.get("occurrences")) - Long.parseLong(with.get("occurrences")), Long.parseLong(without.get("unionRuns")) - Long.parseLong(with.get("unionRuns")) };
			}
		}
		return counted;
	}

	/** The file of 1,250 with all the cases: the four engines, the three modes. */
	@Test
	void theFileOf1250WithAllTheCases() throws IOException {
		org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(DATA), "the cases of the series (bench/casi-2.0) are not part of this repository");
		String overlay = DATA.resolve("renaissance-wd-1250-c20-overlay.trig").toString();
		long computed = 0;
		long reused = 0;
		long occurrences = 0;
		long unions = 0;
		for (String engine : List.of("rdfs", "micro", "mini", "full")) {
			for (String mode : List.of("A", "B", "C")) {
				long[] counts = compare("full__" + engine + "-" + mode, overlay, EXPECTED, KNOWN, engine, mode);
				computed += counts[0];
				reused += counts[1];
				occurrences += counts[3];
				unions += counts[4];
			}
		}
		assertTrue(computed > 0, "the controls of the mode C compare levels");
		assertTrue(reused > 0, "and the same levels come back");
		assertTrue(occurrences > 0, "the occurrences that the conjectures receive are shared, and the tree is smaller");
		assertTrue(unions > 0, "the unions that differ only in the citations are one");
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
