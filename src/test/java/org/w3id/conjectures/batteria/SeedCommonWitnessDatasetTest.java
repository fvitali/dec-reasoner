/*
 * SPDX-License-Identifier: MIT
 * SeedCommonWitnessDatasetTest.java - the case of SeedCommonWitnessTest through a dataset: shared world, worlds, SPARQL, OWL Full, the seed off and on.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.w3id.conjectures.BlankHomomorphism;

/**
 * The shared world holds {@code Z subClassOf some(p, D)}, {@code q subPropertyOf p}, {@code x q y} and {@code x type Z}, and three worlds have a statement each: every world has the common part, and the
 * ones after the first are seeded ({@code dec.opt.seedCommon}, with {@code dec.opt.seedCommon.min} lowered to three statements). The dataset is read through SPARQL ({@code Harness#snapshot}) with the
 * switch off and on, and for every graph (the default graph, the shared world, the worlds) the rows have the same ground part and imply each other in both directions ({@link BlankHomomorphism}),
 * as the statement of E08-T051a says. The same case as a closure alone, with the reasons, is {@code SeedCommonWitnessTest}; the random sequences of {@link SwitchDifferentialTest} do not have
 * existential restrictions, so this is the case that the dataset level has.
 */
class SeedCommonWitnessDatasetTest {
	static {
		CheckDatasets.prepareJena();
	}

	/** The optimizations of the fixed point have an effect only in it, which is the option {@code dec.opt.fixedPoint} and not the default: it is switched on for the class. */
	@BeforeAll
	static void fixedPointOn() {
		System.setProperty("dec.opt.fixedPoint", "true");
	}

	@AfterAll
	static void fixedPointOff() {
		System.clearProperty("dec.opt.fixedPoint");
	}

	private static final String SEED = "dec.opt.seedCommon";
	private static final String SEED_MIN = "dec.opt.seedCommon.min";

	private static String data(boolean rangeOfP) {
		StringBuilder data = new StringBuilder(":believes a dec:doxasticPredicate . :sh a dec:sharedWorld .\n"
			+ "GRAPH :sh { :Z rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :p ; owl:someValuesFrom :D ] . :q rdfs:subPropertyOf :p . :x :q :y . :x a :Z . "
			+ (rangeOfP ? ":p rdfs:range :D . " : "") + "}\n");
		for (int i = 0; i < 3; i++) {
			data.append(":P").append(i).append(" :believes :W").append(i).append(" .\nGRAPH :W").append(i).append(" { :own").append(i).append(" :related :thing").append(i).append(" . }\n");
		}
		return data.toString();
	}

	private static Map<String, Set<String>> answers(boolean seed, boolean rangeOfP) {
		synchronized (SwitchDifferentialTest.class) {
			System.setProperty(SEED, String.valueOf(seed));
			System.setProperty(SEED_MIN, "3");
			try {
				Harness harness = CheckDatasets.open(BaseReasoner.OWL_FULL, "auto");
				harness.load(data(rangeOfP));
				return harness.snapshot();
			} finally {
				System.clearProperty(SEED);
				System.clearProperty(SEED_MIN);
				CheckDatasets.closeAll();
			}
		}
	}

	/** The graphs where the rows of the two answers are not equivalent, with the reason. */
	private static String firstDifference(Map<String, Set<String>> without, Map<String, Set<String>> with) {
		Set<String> graphs = new TreeSet<>(without.keySet());
		graphs.addAll(with.keySet());
		for (String graph : graphs) {
			BlankHomomorphism.Verdict verdict = BlankHomomorphism.compareRows(without.getOrDefault(graph, Set.of()), with.getOrDefault(graph, Set.of()));
			if (!verdict.equivalent()) {
				return "graph " + graph + ": " + verdict.reason();
			}
		}
		return null;
	}

	private static boolean hasInventedBlank(Map<String, Set<String>> answers) {
		return answers.values().stream().flatMap(Set::stream).anyMatch(row -> {
			int first = row.indexOf(' ');
			int second = row.indexOf(' ', first + 1);
			return BlankHomomorphism.isInventedLabel(row.substring(0, first)) || BlankHomomorphism.isInventedLabel(row.substring(second + 1));
		});
	}

	/** Control: with {@code p rdfs:range D} the value {@code y} is a {@code D}, and the answers with the seed and without are equivalent. */
	@Test
	void aRestrictionWhoseRangeTypesTheValueGivesEquivalentAnswersWithTheSeed() {
		Map<String, Set<String>> without = answers(false, true);
		Map<String, Set<String>> with = answers(true, true);
		assertTrue(hasInventedBlank(without), "the answers have blank nodes that the reasoner invents, or the comparison is blind");
		assertTrue(without.get(":W1").contains(":x rdf:type :Z"), "the worlds are closed");
		assertEquals(null, firstDifference(without, with));
	}

	/**
	 * Found by E08-T052a (without a range of {@code p} the seeded worlds had {@code x p y} and no {@code x p _:b} with {@code _:b} of type {@code D}, which the answer without the seed has) and
	 * corrected by E08-T053a (the seed is not used where the restrictions are not certified); see {@code SeedCommonWitnessTest}.
	 */
	@Test
	void anExistentialRestrictionWithoutARangeGivesEquivalentAnswersWithTheSeed() {
		Map<String, Set<String>> without = answers(false, false);
		Map<String, Set<String>> with = answers(true, false);
		assertTrue(hasInventedBlank(without), "the answers have blank nodes that the reasoner invents, or the comparison is blind");
		assertEquals(null, firstDifference(without, with), "the answers with the seed say that x has a p of type D");
	}
}
