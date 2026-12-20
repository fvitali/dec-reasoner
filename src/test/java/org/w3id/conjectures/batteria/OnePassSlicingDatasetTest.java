/*
 * SPDX-License-Identifier: MIT
 * OnePassSlicingDatasetTest.java - a dataset closed with one run of the backend, with the slicing on, against the one run and the fixed point of the whole worlds.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.apache.jena.graph.Triple;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3id.conjectures.BlankHomomorphism;

/**
 * {@code renaissance-wd-1250-confine.trig} with the controls of variant C, loaded as the dataset of the evaluation is (one run of the backend per world, the default), with the slicing on (the least
 * data of a cut world lowered to 20, the cost gate off) and off, and with the fixed point of the backend and the slicing off. For OWL Micro, Mini and Full: every graph of the answer with the slicing
 * has the graph of the answer of the whole worlds in one run, but for the reflexive statements that Jena gives or not by the order of its nodes ({@code s p s}), and (Micro only: the fixed point of OWL Mini on this dataset
 * is more than the 20 seconds of the cap of the tests; Mini and Full are covered by {@code OnePassSlicingDifferentialTest}) every graph of it is in the fixed point of the whole worlds: the correctness. Blank nodes by implication ({@link BlankHomomorphism}).
 */
class OnePassSlicingDatasetTest {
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

	private static Map<String, Set<String>> answer(BaseReasoner reasoner, boolean slicing, boolean fixedPoint) throws Exception {
		String data = Files.readString(FILE);
		System.setProperty("dec.opt.slicing", String.valueOf(slicing));
		if (slicing) {
			System.setProperty("dec.opt.slicing.min", "20");
			System.setProperty("dec.opt.slicing.auto", "false");
		}
		if (fixedPoint) {
			System.setProperty("dec.opt.fixedPoint", "true");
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
			System.clearProperty("dec.opt.fixedPoint");
			CheckDatasets.closeAll();
		}
	}

	/** The statements of the rows of a graph. */
	private static List<Triple> triples(Set<String> rows, boolean withoutReflexive) {
		return BlankHomomorphism.triplesOfRows(rows).stream().filter(t -> !(withoutReflexive && t.getSubject().equals(t.getObject()))).toList();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("reasoners")
	void theAnswerWithTheSlicingHasWhatOneRunOfTheWholeWorldsHasAndIsInTheirFixedPoint(BaseReasoner reasoner) throws Exception {
		synchronized (OnePassSlicingDatasetTest.class) {
			Map<String, Set<String>> whole = answer(reasoner, false, false);
			Map<String, Set<String>> cut = answer(reasoner, true, false);
			Map<String, Set<String>> fixed = reasoner != BaseReasoner.OWL_MICRO ? null : answer(reasoner, false, true);
			Set<String> graphs = new TreeSet<>(whole.keySet());
			graphs.addAll(cut.keySet());
			for (String graph : graphs) {
				List<Triple> lacking = BlankHomomorphism.lost(triples(whole.getOrDefault(graph, Set.of()), true), triples(cut.getOrDefault(graph, Set.of()), false), Set.of());
				assertTrue(lacking.isEmpty(), reasoner + ", graph " + graph + ": the answer with the slicing lacks what one run of the whole world has: " + lacking.stream().limit(4).toList());
				if (fixed != null) {
					List<Triple> beyond = BlankHomomorphism.lost(triples(cut.getOrDefault(graph, Set.of()), false), triples(fixed.getOrDefault(graph, Set.of()), false), Set.of());
					assertTrue(beyond.isEmpty(), reasoner + ", graph " + graph + ": the answer with the slicing has what the fixed point of the whole world has not: " + beyond.stream().limit(4).toList());
				}
			}
		}
	}
}
