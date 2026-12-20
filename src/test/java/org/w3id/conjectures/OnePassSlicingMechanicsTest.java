/*
 * SPDX-License-Identifier: MIT
 * OnePassSlicingMechanicsTest.java - one run per world, the switches and the memory of the closures with the slicing and one run.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The mechanics of the slicing with one run of the backend: the backend is run once for the world ({@link EvaluationStats#backendRuns()} is 1, as in {@code SinglePassDefaultTest}) however many slices
 * the world is cut in; the switch {@value Slicing#ONE_PASS_PROPERTY} off gives back what E08-T073a did (no cut with one run, the answer is the run of the whole world); the answer of a world cut with
 * the master switch on is not given back for an evaluation that has it off ({@link ClosureMemo.Entry}); the seed 13000052 of OWL Full, whose cut had the copies of the groups of the schema counted by
 * the runs, is in the fixed point of the whole world and has what Jena gives in every run.
 */
class OnePassSlicingMechanicsTest {
	@BeforeEach
	void settings() {
		System.setProperty(Slicing.MIN_PROPERTY, "12");
		System.setProperty(Slicing.SLICES_PROPERTY, "4");
		System.setProperty(Slicing.PROPERTY, "true");
	}

	@AfterEach
	void restore() {
		System.clearProperty(Slicing.PROPERTY);
		System.clearProperty(Slicing.MIN_PROPERTY);
		System.clearProperty(Slicing.SLICES_PROPERTY);
		System.clearProperty(Slicing.ONE_PASS_PROPERTY);
		Slicing.observer = null;
	}

	static java.util.stream.Stream<String> profiles() {
		return SlicingDifferentialTest.profiles();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void theBackendIsRunOnceForAWorldCutInSlices(String profile) {
		Reasoner backend = BaseReasoners.create(profile, null, false);
		Graph world = SlicingDifferentialTest.fixedWorlds().get(2);
		int[] cuts = { 0 };
		Slicing.observer = plan -> cuts[0]++;
		EvaluationStats.begin();
		try {
			assertNotNull(new BackendClosure(backend, new ClosureMemo().begin(), EvaluationStats.current(), false).deducedByBackend(world));
			assertEquals(1, cuts[0], "the world is cut");
			assertEquals(1, EvaluationStats.current().backendRuns(), "one run of the backend for the world");
			assertEquals(1, EvaluationStats.current().closures());
		} finally {
			EvaluationStats.end();
		}
	}

	@Test
	void theSwitchForOneRunOffGivesTheRunOfTheWholeWorld() {
		System.setProperty(Slicing.ONE_PASS_PROPERTY, "false");
		Reasoner backend = BaseReasoners.create(RDFSRuleReasonerFactory.URI, null, false);
		Graph world = SlicingDifferentialTest.fixedWorlds().get(2);
		assertNull(Slicing.plan(world, backend, true), "a world closed with one run is not cut");
		assertNotNull(Slicing.plan(world, backend, false), "the fixed point is cut as before");
		Graph cutOff = OnePassKit.closure(backend, world, true, false);
		Graph whole = OnePassKit.closure(backend, world, false, false);
		assertTrue(cutOff.isIsomorphicWith(whole), "the answer is the run of the whole world");
		System.setProperty(Slicing.PROPERTY, "true");
		assertFalse(new BackendClosure(backend, new ClosureMemo().begin(), EvaluationStats.current(), false).sliced());
		assertTrue(new BackendClosure(backend, new ClosureMemo().begin(), EvaluationStats.current(), true).sliced(), "the fixed point is cut whatever the switch for one run says");
		System.clearProperty(Slicing.ONE_PASS_PROPERTY);
		assertTrue(new BackendClosure(backend, new ClosureMemo().begin(), EvaluationStats.current(), false).sliced());
		System.setProperty(Slicing.PROPERTY, "false");
		assertFalse(new BackendClosure(backend, new ClosureMemo().begin(), EvaluationStats.current(), false).sliced());
	}

	@Test
	void theMemoryDoesNotGiveTheAnswerOfACutWorldToAnEvaluationThatDoesNotCutAndTheOtherWayRound() {
		Reasoner backend = BaseReasoners.create(OWLMiniReasonerFactory.URI, null, false);
		Graph base = SlicingDifferentialTest.fixedWorlds().get(0);
		ClosureMemo.Entry cut = new ClosureMemo.Entry(backend, true, false, true, base, List.of(), Set.of(), base, base);
		assertTrue(cut.sameInput(backend, true, false, true, base, List.of(), Set.of(), (a, b) -> a == b));
		assertFalse(cut.sameInput(backend, true, false, false, base, List.of(), Set.of(), (a, b) -> a == b), "an evaluation that does not cut does not take the closure of one that cuts");
		ClosureMemo.Entry whole = new ClosureMemo.Entry(backend, true, false, false, base, List.of(), Set.of(), base, base);
		assertFalse(whole.sameInput(backend, true, false, true, base, List.of(), Set.of(), (a, b) -> a == b));
	}

	/** Seed 13000052 with OWL Full: the copies of the groups of the schema that a slice gives up are the ones it has, with one run too. */
	@Test
	void theWorldOfSeed13000052OfOwlFullCutWithOneRunIsInTheFixedPointAndHasTheStablePart() {
		Reasoner backend = BaseReasoners.create(org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory.URI, null, false);
		Graph world = SlicingDifferentialTest.world(13_000_052L);
		java.util.concurrent.atomic.AtomicInteger compared = new java.util.concurrent.atomic.AtomicInteger();
		java.util.concurrent.atomic.AtomicInteger skipped = new java.util.concurrent.atomic.AtomicInteger();
		for (int run = 0; run < 3; run++) {
			List<String> problems = OnePassSlicingDifferentialTest.compare(backend, SlicingDifferentialTest.world(13_000_052L), true, compared, skipped);
			assertTrue(problems == null || problems.isEmpty(), "run " + run + ": " + problems);
		}
		assertTrue(world.size() > 0);
	}
}
