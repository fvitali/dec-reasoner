/*
 * SPDX-License-Identifier: MIT
 * SlicingCostGateDatasetTest.java - the cost gate of the cut validations changes no answer of the controls: the gate on, the cut forced and the slicing off give the same graphs.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3id.conjectures.BlankHomomorphism;

/**
 * The dataset {@code renaissance-wd-1250-confine.trig} with the controls of variant C is loaded three times: with the slicing off, with the slicing on and the cut forced
 * ({@code dec.opt.slicing.auto=false}: the validations are always cut), and with the slicing on and the cost gate on, which chooses by the clock between the cut and the whole validation (the
 * first graphs of every class of size go whole and then cut, so both paths are taken whatever the clock says). Every graph of the answer, the disagreements and the delusional worlds
 * included, must be the same in the three, blank nodes up to {@link BlankHomomorphism}: the gate is a choice of time, never of answers. Micro, Mini and Full.
 */
class SlicingCostGateDatasetTest {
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
	private static final List<String> PROPERTIES = List.of("dec.opt.slicing", "dec.opt.slicing.min", "dec.opt.slicing.auto", "dec.opt.slicing.costGate");

	static Stream<BaseReasoner> reasoners() {
		return Stream.of(BaseReasoner.OWL_MICRO, BaseReasoner.OWL_MINI, BaseReasoner.OWL_FULL);
	}

	/** The answer with the slicing off, with the cut forced, or with the gate. */
	private static Map<String, Set<String>> answer(BaseReasoner reasoner, String how) throws Exception {
		String data = Files.readString(FILE);
		System.setProperty("dec.opt.slicing", String.valueOf(!how.equals("off")));
		if (!how.equals("off")) {
			System.setProperty("dec.opt.slicing.min", "20");
		}
		if (how.equals("cut")) {
			System.setProperty("dec.opt.slicing.auto", "false");
		}
		try {
			Harness harness = CheckDatasets.open(reasoner, "auto");
			harness.load(data);
			harness.load(CONTROLS);
			return harness.snapshot();
		} finally {
			PROPERTIES.forEach(System::clearProperty);
			CheckDatasets.closeAll();
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("reasoners")
	void theGateGivesTheAnswersOfTheCutAndOfTheWholeValidations(BaseReasoner reasoner) throws Exception {
		synchronized (SlicingCostGateDatasetTest.class) {
			Map<String, Set<String>> off = answer(reasoner, "off");
			Map<String, Set<String>> cut = answer(reasoner, "cut");
			Map<String, Set<String>> gated = answer(reasoner, "gate");
			assertEquals(off.keySet(), gated.keySet());
			assertEquals(off.keySet(), cut.keySet());
			int disagreements = 0;
			for (String graph : new TreeSet<>(off.keySet())) {
				BlankHomomorphism.Verdict withGate = BlankHomomorphism.compareRows(off.getOrDefault(graph, Set.of()), gated.getOrDefault(graph, Set.of()));
				assertTrue(withGate.equivalent(), reasoner + ", graph " + graph + " (gate against off): " + withGate.reason());
				BlankHomomorphism.Verdict forced = BlankHomomorphism.compareRows(cut.getOrDefault(graph, Set.of()), gated.getOrDefault(graph, Set.of()));
				assertTrue(forced.equivalent(), reasoner + ", graph " + graph + " (gate against the cut forced): " + forced.reason());
				disagreements += (int) off.getOrDefault(graph, Set.of()).stream().filter(row -> row.contains("disagreesWith") || row.contains("delusionalWorld")).count();
			}
			assertTrue(disagreements > 0, "the answer has no disagreement to compare: " + off.keySet());
		}
	}
}
