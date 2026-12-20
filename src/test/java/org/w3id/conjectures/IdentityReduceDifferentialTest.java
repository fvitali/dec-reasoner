/*
 * SPDX-License-Identifier: MIT
 * IdentityReduceDifferentialTest.java - the reduction of the identities that the schema is closed with changes neither the groups, nor the slices, nor the verdict, nor the answer (T1, T2 and the comparison on the same answer).
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.reasoner.Reasoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Worlds with enumerations and identities of their members ({@link IdentityReduceWorlds}), for RDFS, Micro, Mini and Full, raw and closed as the cores are, with
 * {@link SliceLinks#identityReduce} off and on: the groups of {@link Slicing#groups} and the slices of {@link Slicing#plan} with the reduction are the ones without it or coarser (the reduction gives the
 * guards the same environments up to a copy of a term, which can only tie more, never less: Lemmas 1-3 and the theorem of {@code docs/paper/progetto-identita-ridotte.md}); the verdict of the cut
 * validation is Jena's; the closure of the world cut in slices is the same answer with the reduction and without. A larger run, with a limit of time for each seed, is {@link IdentityReduceFuzzTest}.
 */
class IdentityReduceDifferentialTest {
	/** The seeds of the three tests; the fuzz test starts at 9200000. */
	private static final long FROM = 9_300_000L;

	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	@BeforeEach
	void settings() {
		IdentityReduceWorlds.settings();
	}

	@AfterEach
	void restore() {
		IdentityReduceWorlds.restore();
		System.clearProperty(Slicing.PROPERTY);
		System.clearProperty(Slicing.MIN_PROPERTY);
		Slicing.observer = null;
	}

	/** T1: groups and slices admissible and not finer, with components of identities reduced (the counter is above zero). */
	@ParameterizedTest(name = "{0}")
	@ValueSource(ints = { 0, 1, 2, 3 })
	void theGroupsAndTheSlicesAreAdmissibleAndNotFinerWithTheReduction(int profile) {
		long dropped = SliceLinks.REDUCE_DROPPED.get();
		IdentityReduceWorlds.Tally tally = new IdentityReduceWorlds.Tally();
		int seeds = 150;
		for (long seed = FROM; seed < FROM + seeds; seed++) {
			List<String> bad = IdentityReduceWorlds.check(seed, new int[] { profile }, false, true, tally);
			assertTrue(bad.isEmpty(), bad.toString());
		}
		assertTrue(tally.groupsCompared >= 2 * seeds / 2, IdentityReduceWorlds.NAMES[profile] + ": too few worlds compared: " + tally);
		assertTrue(tally.groupsCut >= 20, IdentityReduceWorlds.NAMES[profile] + ": too few unions cut: " + tally);
		assertTrue(SliceLinks.REDUCE_DROPPED.get() > dropped, IdentityReduceWorlds.NAMES[profile] + ": no component of identities was reduced: " + tally);
	}

	/** T2: the verdict of the cut validation is Jena's with the reduction, nothing that was cut is not cut. */
	@ParameterizedTest(name = "{0}")
	@ValueSource(ints = { 1, 2, 3 })
	void theVerdictIsJenasWithTheReduction(int profile) {
		IdentityReduceWorlds.Tally tally = new IdentityReduceWorlds.Tally();
		int seeds = 60;
		for (long seed = FROM + 1_000; seed < FROM + 1_000 + seeds; seed++) {
			List<String> bad = IdentityReduceWorlds.check(seed, new int[] { profile }, true, false, tally);
			assertTrue(bad.isEmpty(), bad.toString());
		}
		assertTrue(tally.verdicts >= seeds, IdentityReduceWorlds.NAMES[profile] + ": too few verdicts compared: " + tally);
		assertTrue(tally.cutValidations >= 10, IdentityReduceWorlds.NAMES[profile] + ": too few validations cut: " + tally);
	}

	// ---- the answer ----

	/** What the backend deduces for a graph with the slicing on, as the evaluation asks it (the fixed point); null if the backend does not settle or the closure is not served. */
	private static Graph deduced(Reasoner backend, Graph graph, AtomicInteger cuts) {
		System.setProperty(Slicing.PROPERTY, "true");
		System.setProperty(Slicing.MIN_PROPERTY, "12");
		Slicing.observer = plan -> cuts.incrementAndGet();
		EvaluationStats.begin();
		try {
			return new BackendClosure(backend, new ClosureMemo().begin(), EvaluationStats.current(), true).deducedByBackend(graph);
		} catch (IllegalStateException | StackOverflowError | org.apache.jena.reasoner.ReasonerException e) {
			return null;
		} finally {
			EvaluationStats.end();
			Slicing.observer = null;
		}
	}

	private static boolean same(Graph first, Graph second, Graph world, boolean full) {
		if (first.isIsomorphicWith(second)) {
			return true;
		}
		if (!full) {
			return false;
		}
		Set<Node> constants = new HashSet<>();
		world.find().forEachRemaining(t -> {
			if (t.getSubject().isBlank()) {
				constants.add(t.getSubject());
			}
			if (t.getObject().isBlank()) {
				constants.add(t.getObject());
			}
		});
		return BlankHomomorphism.compare(first.find().toList(), second.find().toList(), constants).equivalent();
	}

	/** The comparison on the same answer: the closure of a world cut in slices is the same with the reduction as without it, for the four backends (OWL Full up to blank nodes, as the slicing is compared everywhere). */
	@ParameterizedTest(name = "{0}")
	@ValueSource(ints = { 0, 1, 2, 3 })
	void theClosureOfTheWorldIsTheSameAnswerWithAndWithoutTheReduction(int profile) {
		Reasoner backend = BaseReasoners.create(IdentityReduceWorlds.PROFILES[profile], null, false);
		int compared = 0;
		long dropped = SliceLinks.REDUCE_DROPPED.get();
		for (long seed = FROM + 2_000; seed < FROM + 2_000 + 160; seed++) {
			Graph world = IdentityReduceWorlds.union(IdentityReduceWorlds.parts(seed).get(0), IdentityReduceWorlds.parts(seed).get(1));
			AtomicInteger cuts = new AtomicInteger();
			SliceLinks.identityReduce = false;
			Graph without = deduced(backend, world, cuts);
			SliceLinks.identityReduce = true;
			Graph with = deduced(backend, world, cuts);
			if (without == null || cuts.get() == 0) {
				continue;
			}
			assertTrue(with != null, "seed " + seed + ": the closure cut with the reduction is not settled, and without it is");
			assertTrue(same(without, with, world, profile == 3), "seed " + seed + ": the closure differs with the reduction");
			compared++;
		}
		assertTrue(compared >= (profile < 2 ? 10 : 4), IdentityReduceWorlds.NAMES[profile] + ": too few worlds cut: " + compared);
		assertTrue(profile < 2 || SliceLinks.REDUCE_DROPPED.get() > dropped, "no component reduced");
	}

	@Test
	void theDefaultIsTheReductionAndTheSwitchIsTheSystemProperty() {
		assertEquals("dec.opt.slicing.identityReduce", SliceLinks.IDENTITY_REDUCE_PROPERTY);
		assertTrue(SliceLinks.identityReduce || "false".equalsIgnoreCase(System.getProperty(SliceLinks.IDENTITY_REDUCE_PROPERTY)), "on unless the property says false");
	}
}
