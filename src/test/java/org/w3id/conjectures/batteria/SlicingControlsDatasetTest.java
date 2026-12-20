/*
 * SPDX-License-Identifier: MIT
 * SlicingControlsDatasetTest.java - the controls of variants B and C give the same answers with the slicing on and off, on the dataset of the 1.0 in its smallest size with boundary cases.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3id.conjectures.BlankHomomorphism;
import org.w3id.conjectures.SlicedValidationWatch;

/**
 * The dataset {@code renaissance-wd-1250-confine.trig} (the 1,250 dataset of the evaluation of the 1.0 with synthetic boundary cases) is loaded with the controls of variant C
 * ({@code dec:closedFor} on three predicates, {@code dec:checkInconsistencies}) twice, with {@code -Ddec.opt.slicing} off and on (with the least data of a cut graph lowered to 20 statements and the
 * cost gate off, so that the validations are cut); every graph of the answer, the disagreements and the delusional worlds included, must be the same, blank nodes up to {@link BlankHomomorphism}
 * (OWL Full invents some and is not repeatable on them). Micro, Mini and Full. The boundary worlds are not valid with the reality, so the answer has disagreements to compare.
 */
class SlicingControlsDatasetTest {
	static {
		CheckDatasets.prepareJena();
	}

	private static final Path FILE = Path.of("src", "test", "resources", "bench", "renaissance-wd-1250-confine.trig");
	private static final String CONTROLS = """
		@prefix dec: <http://w3id.org/conjectures/> .
		@prefix ex: <http://example.org/renaissance/> .
		@prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
		rdf:subject dec:closedFor ex:mainAuthor .
		[] dec:checkInconsistencies true .
		""";

	static Stream<BaseReasoner> reasoners() {
		return Stream.of(BaseReasoner.OWL_MICRO, BaseReasoner.OWL_MINI, BaseReasoner.OWL_FULL);
	}

	private static Map<String, Set<String>> answer(BaseReasoner reasoner, boolean slicing) throws Exception {
		String data = Files.readString(FILE);
		System.setProperty("dec.opt.slicing", String.valueOf(slicing));
		if (slicing) {
			System.setProperty("dec.opt.slicing.min", "20");
			System.setProperty("dec.opt.slicing.auto", "false");
			SlicedValidationWatch.start();
		}
		try {
			Harness harness = CheckDatasets.open(reasoner, "auto");
			harness.load(data);
			harness.load(CONTROLS);
			return harness.snapshot();
		} finally {
			System.clearProperty("dec.opt.slicing");
			System.clearProperty("dec.opt.slicing.min");
			System.clearProperty("dec.opt.slicing.auto");
			SlicedValidationWatch.stop();
			CheckDatasets.closeAll();
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("reasoners")
	void theControlsGiveTheSameAnswersWithTheSlicingOnAndOff(BaseReasoner reasoner) throws Exception {
		synchronized (SlicingControlsDatasetTest.class) {
			Map<String, Set<String>> off = answer(reasoner, false);
			Map<String, Set<String>> on = answer(reasoner, true);
			assertTrue(SlicedValidationWatch.cut() + SlicedValidationWatch.confirmed() > 0, reasoner + ": no validation was cut: the test does not see the cut; declined: " + SlicedValidationWatch.declined());
			if (reasoner == BaseReasoner.OWL_MICRO) {
				// the rules of validation of Micro have no guard on prototypes (audit MONOTONE): the errors of a piece that is not valid are the errors of the union, no whole graph is validated again
				assertEquals(0, SlicedValidationWatch.confirmed(), reasoner + ": the errors of the pieces are taken as they are, no union is looked at again in the whole");
			} else {
				assertTrue(SlicedValidationWatch.confirmed() > 0, reasoner + ": no union that is not valid was looked at again in the whole");
			}
			Set<String> graphs = new TreeSet<>(off.keySet());
			graphs.addAll(on.keySet());
			int disagreements = 0;
			for (String graph : graphs) {
				BlankHomomorphism.Verdict verdict = BlankHomomorphism.compareRows(off.getOrDefault(graph, Set.of()), on.getOrDefault(graph, Set.of()));
				assertTrue(verdict.equivalent(), reasoner + ", graph " + graph + ": " + verdict.reason());
				disagreements += (int) off.getOrDefault(graph, Set.of()).stream().filter(row -> row.contains("disagreesWith") || row.contains("delusionalWorld")).count();
			}
			assertEquals(off.keySet(), on.keySet());
			assertTrue(disagreements > 0, "the answer has no disagreement to compare: " + off.keySet());
		}
	}
}
