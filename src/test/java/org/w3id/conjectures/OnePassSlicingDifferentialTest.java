/*
 * SPDX-License-Identifier: MIT
 * OnePassSlicingDifferentialTest.java - the closure of a world cut in slices, with one run of the backend, against Jena on the whole world.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The criteria of {@code docs/paper/progetto-slicing-un-passaggio.md} (section 3.1) for the closures made with one run of the backend, the default, with the slicing on, for the four reasoners,
 * on the random worlds of {@link SlicingDifferentialTest} (the families of seeds 11,000,000, 12,000,000 and 13,000,000) and on its fixed worlds:
 * <ul>
 * <li><b>C1, correctness</b>: what the cut world has is in the fixed point of the whole world: the ground statements, and every group of blank nodes has an image there ({@link BlankHomomorphism#lost}).
 * Not a statement more than the fixed point, which is the closure.
 * <li><b>C2, completeness</b>: the cut world has the stable part of what Jena gives for the whole world in one run (decision D1): what it gives in every one of several runs on copies of the world with the names
 * under other prefixes ({@link OnePassKit#oracle}), because one run is not a function of the content (the order of the nodes decides some statements, section 2.3 of the design). The statements of one run
 * that the cut world has not and are not reflexive ({@code s p s}, the accidents of Jena) are not accepted either: reported as a failure too.
 * </ul>
 * The worlds that Jena does not settle, or the ones that the cut does not cut, are not compared; most of them must be.
 */
class OnePassSlicingDifferentialTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	/** The seeds of the worlds that OWL Full of Jena cannot give an answer to in a test (see {@link SlicingDifferentialTest}). */
	static final Set<Long> UNUSABLE_IN_FULL = Set.of(11_000_045L, 11_000_070L, 11_000_071L, 11_000_079L, 11_000_082L, 12_000_004L, 12_000_007L, 12_000_008L, 12_000_014L, 12_000_025L,
		13_000_011L, 13_000_012L, 13_000_018L, 13_000_053L, 13_000_031L);
	private static final int MAX_CLOSURE = 6000;

	static Stream<String> profiles() {
		return SlicingDifferentialTest.profiles();
	}

	@BeforeEach
	void settings() {
		System.setProperty(Slicing.MIN_PROPERTY, "12");
		System.setProperty(Slicing.SLICES_PROPERTY, "4");
	}

	@AfterEach
	void restore() {
		System.clearProperty(Slicing.PROPERTY);
		System.clearProperty(Slicing.MIN_PROPERTY);
		System.clearProperty(Slicing.SLICES_PROPERTY);
		Slicing.observer = null;
	}

	/** The comparison of one world; null if it was not compared, else the problems (empty if none). */
	static List<String> compare(Reasoner backend, Graph world, boolean full, AtomicInteger compared, AtomicInteger skipped) {
		Graph single = OnePassKit.closure(backend, world, false, false);
		if (single == null || single.size() > MAX_CLOSURE) {
			skipped.incrementAndGet();
			return null;
		}
		int[] cuts = { 0 };
		Slicing.observer = plan -> cuts[0]++;
		Graph cut = OnePassKit.closure(backend, world, true, false);
		Slicing.observer = null;
		if (cuts[0] == 0) {
			skipped.incrementAndGet();
			return null;
		}
		Graph fixed = OnePassKit.closure(backend, world, false, true);
		if (fixed == null || cut == null) {
			skipped.incrementAndGet();
			return cut == null && fixed != null ? List.of("the cut world gives no answer and the whole one does") : null;
		}
		compared.incrementAndGet();
		Set<Node> constants = OnePassKit.constants(world);
		List<String> problems = new ArrayList<>();
		List<Triple> beyond = BlankHomomorphism.lost(cut.find().toList(), fixed.find().toList(), constants);
		if (!beyond.isEmpty()) {
			problems.add("C1: not in the fixed point of the whole world: " + beyond.stream().limit(4).toList());
		}
		OnePassKit.Oracle oracle = OnePassKit.oracle(backend, world, OnePassKit.NAMESPACES[0], full ? 3 : 5);
		List<Triple> missing = OnePassKit.missingStable(oracle, cut, constants);
		if (!missing.isEmpty()) {
			problems.add("C2: the stable part of Jena has not: " + missing.stream().limit(4).toList());
		}
		List<Triple> accidents = OnePassKit.missingSingle(oracle, cut, constants);
		if (!accidents.isEmpty()) {
			problems.add("C2: a run of Jena has statements that are not reflexive and the cut has not: " + accidents.stream().limit(4).toList());
		}
		return problems;
	}

	private static void seeds(String profile, long from, int count) {
		boolean full = profile.equals(OWLFBRuleReasonerFactory.URI);
		Reasoner backend = BaseReasoners.create(profile, null, false);
		List<String> failures = new ArrayList<>();
		AtomicInteger compared = new AtomicInteger();
		AtomicInteger skipped = new AtomicInteger();
		for (long seed = from; seed < from + count; seed++) {
			if (full && UNUSABLE_IN_FULL.contains(seed)) {
				continue;
			}
			List<String> problems = compare(backend, SlicingDifferentialTest.world(seed), full, compared, skipped);
			if (problems != null && !problems.isEmpty()) {
				failures.add("seed " + seed + ": " + problems);
			}
		}
		assertTrue(failures.isEmpty(), failures.size() + " worlds differ; the first:\n" + String.join("\n", failures.subList(0, Math.min(3, failures.size()))));
		assertTrue(compared.get() * 100 >= 25 * (compared.get() + skipped.get()), "too few worlds compared: " + compared + " of " + (compared.get() + skipped.get()));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void randomWorldsCutInSlicesGiveWhatJenaGivesInOneRun(String profile) {
		boolean full = profile.equals(OWLFBRuleReasonerFactory.URI);
		seeds(profile, 11_000_000L, full ? 12 : Integer.getInteger("dec.test.onePassSeeds", 40));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void worldsWithAMinimumOnAnEnumerationGiveWhatJenaGivesInOneRun(String profile) {
		boolean full = profile.equals(OWLFBRuleReasonerFactory.URI);
		seeds(profile, 12_000_000L, full ? 8 : Integer.getInteger("dec.test.onePassSeeds", 40) * 3 / 4);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void worldsWithARestrictionOnAValueGiveWhatJenaGivesInOneRun(String profile) {
		boolean full = profile.equals(OWLFBRuleReasonerFactory.URI);
		seeds(profile, 13_000_000L, full ? 6 : Integer.getInteger("dec.test.onePassSeeds", 40) / 2);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("profiles")
	void fixedWorldsGiveWhatJenaGivesInOneRun(String profile) {
		boolean full = profile.equals(OWLFBRuleReasonerFactory.URI);
		Reasoner backend = BaseReasoners.create(profile, null, false);
		List<Graph> worlds = SlicingDifferentialTest.fixedWorlds();
		List<String> failures = new ArrayList<>();
		AtomicInteger compared = new AtomicInteger();
		AtomicInteger skipped = new AtomicInteger();
		for (int i = 0; i < worlds.size(); i++) {
			List<String> problems = compare(backend, worlds.get(i), full, compared, skipped);
			if (problems != null && !problems.isEmpty()) {
				failures.add("world " + i + ": " + problems);
			}
		}
		assertTrue(failures.isEmpty(), String.join("\n", failures));
		assertTrue(compared.get() >= worlds.size() - 3, "the fixed worlds are cut and compared: " + compared + " of " + worlds.size());
	}
}
