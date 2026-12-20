/*
 * SPDX-License-Identifier: MIT
 * SliceMemoCasi20Test.java - the memory of the slices already closed does not change the answers on the files of the cases 2.0.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The cells of {@link Casi20Run} on the files of 1,250 and 2,500 graphs of the cases 2.0, with the memory of the slices off ({@code dec.opt.sliceMemo=false}: the slicing as it was) and on (and, at
 * 1,250, with {@code verify}, which runs again every slice that it takes from the memory and fails when a run differs): the observables of the judge ({@code .obs.tsv}), the digest of every graph
 * of the answer and the counters that the memory must not change are the same. The size of the slices is the default and a smaller one ({@value SliceMemo#SIZE_PROPERTY}), so that the packing is
 * the stable one in the worlds of the file of 1,250 as in the ones of 2,500. The memory must have acted: runs of slices taken from it. The paths are those of the folder {@code reasoner}.
 */
class SliceMemoCasi20Test {
	static {
		// the cells are run in this JVM before anything else has started Jena
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final Path DATA = Path.of("bench/casi-2.0/dati");
	private static final Path EXPECTED = Path.of("bench/casi-2.0/expected-c20.tsv");
	private static final Path KNOWN = Path.of("bench/casi-2.0/expected-c20-noti.tsv");
	private static final List<String> SAME = List.of("status", "answerGraphs", "answerTriples", "counterparts", "circles", "closures", "passes", "casesAgree", "casesTotal", "disagreeing", "fKinds");

	@TempDir
	Path out;

	@AfterEach
	void restore() {
		System.clearProperty(SliceMemo.PROPERTY);
		System.clearProperty(SliceMemo.SIZE_PROPERTY);
		System.clearProperty("casi20.digest");
	}

	private Map<String, String> cell(String label, String size, String engine, String mode, String memo, String sliceSize) throws IOException {
		Path folder = out.resolve(label + "-memo-" + memo + "-" + sliceSize);
		Files.createDirectories(folder);
		System.setProperty(SliceMemo.PROPERTY, memo);
		System.setProperty(SliceMemo.SIZE_PROPERTY, sliceSize);
		System.setProperty("casi20.digest", "true");
		Casi20Run.cell(label, size, DATA.resolve("renaissance-wd-" + size + "-c20-overlay.trig"), engine, mode, EXPECTED, KNOWN, 600, folder);
		Map<String, String> values = new LinkedHashMap<>();
		for (String line : Files.readAllLines(folder.resolve(label + ".cell"))) {
			int at = line.indexOf('=');
			values.put(line.substring(0, at), line.substring(at + 1));
		}
		values.put("obs", String.join("\n", Files.readAllLines(folder.resolve(label + ".obs.tsv"))));
		values.put("digest", String.join("\n", Files.readAllLines(folder.resolve(label + ".digest"))));
		return values;
	}

	/** Runs a cell with the memory off and again with it as asked; returns the runs of slices that the second made, the ones it took from the memory and, among these, the ones given blank nodes of their own. */
	private long[] compare(String size, String engine, String mode, String memo, String sliceSize) throws IOException {
		String label = size + "__" + engine + "-" + mode;
		Map<String, String> without = cell(label, size, engine, mode, "false", sliceSize);
		assertEquals("ok", without.get("status"), label + " without the memory");
		assertEquals("0", without.get("slices.reused"), label + ": no run is taken from a memory that is off");
		Map<String, String> with = cell(label, size, engine, mode, memo, sliceSize);
		assertEquals(without.get("obs"), with.get("obs"), label + " (" + memo + ", " + sliceSize + "): the observables");
		assertEquals(without.get("digest"), with.get("digest"), label + " (" + memo + ", " + sliceSize + "): the answers, graph by graph");
		for (String key : SAME) {
			assertEquals(without.get(key), with.get(key), label + " (" + memo + ", " + sliceSize + "): " + key);
		}
		return new long[] { Long.parseLong(with.get("slices.closed")), Long.parseLong(with.get("slices.reused")), Long.parseLong(with.get("slices.renamed")) };
	}

	/** The file of 1,250 with all the cases: the four engines, the three modes, with the check of the memory. */
	@Test
	void theFileOf1250WithAllTheCases() throws IOException {
		org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(DATA), "the cases of the series (bench/casi-2.0) are not part of this repository");
		long closed = 0;
		for (String engine : List.of("rdfs", "micro", "mini", "full")) {
			for (String mode : List.of("A", "B", "C")) {
				closed += compare("1250", engine, mode, "verify", "40")[0];
			}
		}
		// at 1,250 only the reality is cut (the worlds that receive it have five to seven statements of data of their own): the slices are run with the memory and the packing is the stable one, and
		// no slice comes back in an evaluation (what comes back is the contents of the files of 2,500 and more)
		assertTrue(closed > 0, "the reality is cut and its slices are run through the memory: " + closed);
	}

	/** The file of 2,500: the four engines, the modes A and C, with the sizes of the slices of the default and a smaller one. */
	@Test
	void theFileOf2500WithAllTheCases() throws IOException {
		org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(DATA), "the cases of the series (bench/casi-2.0) are not part of this repository");
		long reused = 0;
		long renamedInFull = 0;
		for (String engine : List.of("rdfs", "micro", "mini", "full")) {
			long[] a = compare("2500", engine, "A", "true", "150");
			long[] c = compare("2500", engine, "C", "true", "40");
			reused += a[1] + c[1];
			if (engine.equals("full")) {
				renamedInFull += a[2] + c[2];
			}
		}
		assertTrue(reused > 0, "runs taken from the memory " + reused);
		// OWL Full makes the nodes of the prototypes of the restrictions in every slice: the runs that are taken from the memory are given blank nodes of their own
		assertTrue(renamedInFull > 0, "runs of OWL Full given blank nodes of their own: " + renamedInFull);
	}
}
