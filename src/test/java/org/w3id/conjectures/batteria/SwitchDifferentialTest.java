/*
 * SPDX-License-Identifier: MIT
 * SwitchDifferentialTest.java - the switches dec.rdfsClosure and dec.schemaBinding do not change the answers.
 */
package org.w3id.conjectures.batteria;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.w3id.conjectures.BlankHomomorphism;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3id.conjectures.batteria.RandomDatasets.Dataset;
import org.w3id.conjectures.batteria.RandomDatasets.Mix;
import org.w3id.conjectures.batteria.RandomDatasets.Piece;
import org.w3id.conjectures.batteria.RandomUpdates.Operation;
import org.w3id.conjectures.batteria.RandomUpdates.Sequence;

/**
 * The two system switches that turn off a service of the closure of the worlds ({@code -Ddec.rdfsClosure=false}: the Jena engine closes the RDFS
 * worlds and not {@code RdfsClosure}; {@code -Ddec.schemaBinding=false}: the OWL and rule worlds are closed without the schema compiled once) are the
 * references of the services, so they must give the same answers. For every random sequence of updates of {@link IncrementalDifferentialTest} two
 * datasets receive the same operations, one with the property as it is by default and one with the property false for the whole time it works (the
 * property is read at each evaluation); after every operation that is read, the default graph, the named graphs, the counterparts and the circles
 * must be the same. Seeds fixed; the seeds run one after the other because the property is global. The property is restored after every case.
 */
@Tag("incrementale")
class SwitchDifferentialTest {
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

	private static final String RDFS_PROPERTY = "dec.rdfsClosure";
	private static final String BINDING_PROPERTY = "dec.schemaBinding";
	/** The switch that is off by default: the twin of OWL Mini and Full with the forward substitution of owl:sameAs in the fixed point; the "switched" run sets it true, the others leave it off. */
	private static final String FORWARD_EQUALITY_PROPERTY = "dec.opt.forwardEquality";
	/** The switch that is off by default and matters only with the twin on: {@code oneOf3} restricted to owl:sameAs; its "switched" run sets it and {@link #FORWARD_EQUALITY_PROPERTY} true, the "normal" run is the standard reasoner. */
	private static final String ONE_OF_PROPERTY = "dec.opt.oneOfSameAs";
	/** The switch that is off by default: the fixed point of a world starts from the closure of the part that many worlds share; its "switched" run sets it true and lowers the least common part to three statements (the random worlds are small). */
	private static final String SEED_COMMON_PROPERTY = "dec.opt.seedCommon";
	private static final String SEED_COMMON_MIN_PROPERTY = "dec.opt.seedCommon.min";
	/** The switch that is off by default: the slicing of the closures and of the validations; its "switched" run sets it true, with the least data of a graph that is cut lowered to four statements and the cost gate off (the random worlds are small). */
	private static final String SLICING_PROPERTY = "dec.opt.slicing";
	private static final int SEEDS = Integer.getInteger("switch.seeds", 10);

	static Stream<Arguments> configurations() {
		List<Arguments> all = new ArrayList<>();
		for (Mix mix : Mix.values()) {
			all.add(Arguments.of(BaseReasoner.RDFS, RDFS_PROPERTY, mix));
			for (BaseReasoner reasoner : List.of(BaseReasoner.OWL_MICRO, BaseReasoner.OWL_MINI, BaseReasoner.OWL_FULL, BaseReasoner.JENA_RULES)) {
				all.add(Arguments.of(reasoner, BINDING_PROPERTY, mix));
			}
			for (BaseReasoner reasoner : List.of(BaseReasoner.OWL_MINI, BaseReasoner.OWL_FULL)) {
				all.add(Arguments.of(reasoner, FORWARD_EQUALITY_PROPERTY, mix));
				all.add(Arguments.of(reasoner, ONE_OF_PROPERTY, mix));
				all.add(Arguments.of(reasoner, SEED_COMMON_PROPERTY, mix));
			}
			for (BaseReasoner reasoner : List.of(BaseReasoner.OWL_MICRO, BaseReasoner.OWL_MINI)) {
				all.add(Arguments.of(reasoner, SLICING_PROPERTY, mix));
			}
		}
		return all.stream();
	}

	@ParameterizedTest(name = "{0} {1} switched {2}")
	@MethodSource("configurations")
	void theSwitchDoesNotChangeTheAnswers(BaseReasoner reasoner, String property, Mix mix) {
		synchronized (SwitchDifferentialTest.class) {
			List<String> problems = new ArrayList<>();
			String seedsFirst = null;
			int seeds = reasoner == BaseReasoner.OWL_FULL ? Math.max(1, SEEDS / 3) : SEEDS;
			for (long seed = 0; seed < seeds; seed++) {
				try {
					problems.addAll(check(reasoner, property, mix, seed));
				} catch (RuntimeException | StackOverflowError e) {
					problems.add("seed " + seed + ": exception " + e);
				} finally {
					System.clearProperty(property);
					System.clearProperty(FORWARD_EQUALITY_PROPERTY);
					System.clearProperty(SEED_COMMON_MIN_PROPERTY);
					CheckDatasets.closeAll();
				}
				if (!problems.isEmpty() && seedsFirst == null) {
					seedsFirst = "\nfirst dataset, seed " + seed + ":\n" + IncrementalDifferentialTest.dataOf(mix, true, seed).trig();
				}
			}
			org.junit.jupiter.api.Assertions.assertTrue(problems.isEmpty(), problems.size() + " violation(s): " + problems.stream().limit(5).toList() + seedsFirst);
		}
	}

	private static List<String> check(BaseReasoner reasoner, String property, Mix mix, long seed) {
		Dataset data = IncrementalDifferentialTest.dataOf(mix, true, seed);
		Sequence sequence = RandomUpdates.of(seed, data);
		Harness normal = CheckDatasets.open(reasoner, "auto");
		Harness switched = CheckDatasets.open(reasoner, "auto");
		Set<Piece> present = new LinkedHashSet<>(sequence.start());
		Set<Piece> presentSwitched = new LinkedHashSet<>(sequence.start());
		List<String> problems = new ArrayList<>();
		if (!sequence.start().isEmpty()) {
			normal.load(IncrementalDifferentialTest.trig(sequence.start()));
			switched(property, () -> switched.load(IncrementalDifferentialTest.trig(sequence.start())));
		}
		compare(property, normal, switched, "seed " + seed + " start", problems);
		List<String> done = new ArrayList<>();
		for (Operation operation : sequence.operations()) {
			done.add(operation.toString());
			IncrementalDifferentialTest.apply(normal, operation, present);
			switched(property, () -> IncrementalDifferentialTest.apply(switched, operation, presentSwitched));
			if (operation.readAfter() || operation == sequence.operations().get(sequence.operations().size() - 1)) {
				compare(property, normal, switched, "seed " + seed + " after " + done, problems);
			}
			if (!problems.isEmpty()) {
				break;
			}
		}
		return problems;
	}

	private static void compare(String property, Harness normal, Harness switched, String when, List<String> problems) {
		Map<String, Set<String>> expected = switched(property, () -> IncrementalDifferentialTest.everything(switched));
		Map<String, Set<String>> actual = IncrementalDifferentialTest.everything(normal);
		if (!expected.equals(actual)) {
			problems.add(when + ": " + IncrementalDifferentialTest.difference(expected, actual));
			return;
		}
		compareWithBlankNodes(property, normal, switched, when, problems);
	}

	/**
	 * The comparison above masks the labels of the blank nodes that the reasoner invents, so it does not see the loss of a witness of an existential restriction. Here, graph by graph, the rows
	 * of the two datasets as they are have the same ground part and imply each other by simple RDF entailment in both directions ({@link BlankHomomorphism}): the number of invented blank nodes is not an invariant
	 * (it depends on the number of runs that the fixed point accepts, and the seed of the common part changes it), what they say is. The random datasets of the battery have no existential
	 * restriction, so the answers of most of them have no invented blank node and this check is then the identity: the case that has them is {@link SeedCommonWitnessDatasetTest}.
	 */
	private static void compareWithBlankNodes(String property, Harness normal, Harness switched, String when, List<String> problems) {
		Map<String, Set<String>> expected = switched(property, switched::snapshot);
		Map<String, Set<String>> actual = normal.snapshot();
		Set<String> graphs = new java.util.TreeSet<>(expected.keySet());
		graphs.addAll(actual.keySet());
		for (String graph : graphs) {
			Set<String> rowsOfSwitched = expected.getOrDefault(graph, Set.of());
			Set<String> rowsOfNormal = actual.getOrDefault(graph, Set.of());
			BlankHomomorphism.Verdict verdict = BlankHomomorphism.compareRows(rowsOfSwitched, rowsOfNormal);
			if (!verdict.equivalent()) {
				problems.add(when + ", graph " + graph + ": with the blank nodes the answers are not equivalent (first: the switched, second: the normal): " + verdict.reason());
			}
		}
	}

	/** Runs with the property switched (false, or true for the one that is off by default) and restores it. */
	private static void switched(String property, Runnable work) {
		switched(property, () -> {
			work.run();
			return null;
		});
	}

	private static <T> T switched(String property, java.util.function.Supplier<T> work) {
		boolean offByDefault = FORWARD_EQUALITY_PROPERTY.equals(property) || ONE_OF_PROPERTY.equals(property) || SEED_COMMON_PROPERTY.equals(property)
			|| SLICING_PROPERTY.equals(property);
		System.setProperty(property, offByDefault ? "true" : "false");
		if (SLICING_PROPERTY.equals(property)) {
			System.setProperty("dec.opt.slicing.min", "4");
			System.setProperty("dec.opt.slicing.auto", "false");
		}
		if (SEED_COMMON_PROPERTY.equals(property)) {
			System.setProperty(SEED_COMMON_MIN_PROPERTY, "3");
		}
		if (ONE_OF_PROPERTY.equals(property)) {
			System.setProperty(FORWARD_EQUALITY_PROPERTY, "true");
		}
		try {
			return work.get();
		} finally {
			System.clearProperty(property);
			System.clearProperty(SEED_COMMON_MIN_PROPERTY);
			if (SLICING_PROPERTY.equals(property)) {
				System.clearProperty("dec.opt.slicing.min");
				System.clearProperty("dec.opt.slicing.auto");
			}
			if (ONE_OF_PROPERTY.equals(property)) {
				System.clearProperty(FORWARD_EQUALITY_PROPERTY);
			}
		}
	}
}
