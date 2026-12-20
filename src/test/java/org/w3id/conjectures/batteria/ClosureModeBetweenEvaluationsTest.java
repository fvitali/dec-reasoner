/*
 * SPDX-License-Identifier: MIT
 * ClosureModeBetweenEvaluationsTest.java - what an evaluation keeps for the next one is made in the mode of closure of the next: one run or the fixed point.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.w3id.conjectures.batteria.Data.t;

import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * Without a statement with a term of dec the backend runs once, as Jena does; with one, and the option {@code dec.opt.fixedPoint} on (which the class switches on, E08-T073a: the
 * default is one run whatever the data), it runs to its fixed point. The option put on and off between two evaluations changes the mode in the same way ({@link #theOptionPutOnAndOffBetweenEvaluationsGivesTheAnswerFromScratch}). A statement of dec put in the data or taken out between
 * two evaluations of the same dataset changes the mode, and the closures that the first evaluation kept (the memo of the occurrences, {@code ClosureMemo.Entry}) must not
 * be taken by the second: each answer must be the answer of the same data loaded from scratch. The schema is a chain of sub-classes whose classes are not typed
 * {@code owl:Class}, which OWL Mini does not chain in one run.
 */
class ClosureModeBetweenEvaluationsTest {
	static {
		CheckDatasets.prepareJena();
	}

	/** The test is about the fixed point of the backend, which is the option {@code dec.opt.fixedPoint} and not the default: it is switched on for the class. */
	@BeforeAll
	static void fixedPointOn() {
		System.setProperty("dec.opt.fixedPoint", "true");
	}

	@AfterAll
	static void fixedPointOff() {
		System.clearProperty("dec.opt.fixedPoint");
	}

	private static final String DATA = t(":Cane rdfs:subClassOf :Mammifero") + t(":Mammifero rdfs:subClassOf :Animale") + t(":Animale rdfs:subClassOf :Vivente") + t(":x a :Cane");
	/** A statement with a term of dec, which says nothing about the data. */
	private static final String DEC = t(":believes a dec:doxasticPredicate");

	@AfterEach
	void closeDatasets() {
		CheckDatasets.closeAll();
	}

	/** The rows of the reality about the names of the user, which do not depend on the blank nodes or on the statements of the version. */
	private static Set<String> userRows(Harness h) {
		return h.snapshot().getOrDefault("R", Set.of()).stream().filter(row -> row.startsWith(":") && row.split(" ", 3)[2].startsWith(":")).collect(Collectors.toCollection(TreeSet::new));
	}

	private static Set<String> fromScratch(String data) {
		return userRows(CheckDatasets.open(BaseReasoner.OWL_MINI, "auto").load(data));
	}

	@Test
	void aStatementOfDecPutInAndTakenOutBetweenEvaluationsGivesTheAnswerFromScratch() {
		Set<String> plain = fromScratch(DATA);
		Set<String> called = fromScratch(DATA + DEC);
		assertNotEquals(plain, called, "the two modes give different answers on this schema, or the test shows nothing");
		Harness h = CheckDatasets.open(BaseReasoner.OWL_MINI, "auto").load(DATA);
		assertEquals(plain, userRows(h), "without dec");
		h.load(DEC);
		assertEquals(called, userRows(h), "with the statement of dec put in");
		h.remove(DEC);
		assertEquals(plain, userRows(h), "with the statement of dec taken out");
	}

	/** The same in a world cited by the reality, whose closure is an occurrence of the memo. */
	@Test
	void theSameInAWorld() {
		String gov = t(":Alice :believes :W");
		String world = Data.world(":W", DATA.split("\n"));
		Set<String> plain = worldRows(CheckDatasets.open(BaseReasoner.OWL_MINI, "auto").load(world));
		Set<String> called = worldRows(CheckDatasets.open(BaseReasoner.OWL_MINI, "auto").load(world + gov + t(":believes a dec:doxasticPredicate")));
		Harness h = CheckDatasets.open(BaseReasoner.OWL_MINI, "auto").load(world);
		assertEquals(plain, worldRows(h), "without dec");
		h.load(gov + t(":believes a dec:doxasticPredicate"));
		assertEquals(called, worldRows(h), "with dec put in");
		h.remove(gov + t(":believes a dec:doxasticPredicate"));
		assertEquals(plain, worldRows(h), "with dec taken out");
	}

	private static Set<String> worldRows(Harness h) {
		return h.snapshot().getOrDefault(":W", Set.of()).stream().filter(row -> row.startsWith(":") && row.split(" ", 3)[2].startsWith(":")).collect(Collectors.toCollection(TreeSet::new));
	}

	private static final String OPTION = "dec.opt.fixedPoint";

	/**
	 * The mode of the closures can change with no change of the data about the mode: the option put on or off between two evaluations. What the evaluation before kept
	 * (the memo of the occurrences) was made in the other mode, and must not be taken: the reality and a world, with the dec statement always in the data, are answered as the same data
	 * loaded from scratch with the option as it is at that moment. A statement that says nothing is written between the evaluations, so that the occurrences are looked up in the memo.
	 */
	@Test
	void theOptionPutOnAndOffBetweenEvaluationsGivesTheAnswerFromScratch() {
		String gov = t(":Alice :believes :W");
		String data = DEC + DATA + gov + Data.world(":W", DATA.split("\n"));
		String first = t(":z :q :z");
		String second = t(":y :q :y");
		try {
			System.clearProperty(OPTION);
			Set<String> onceReality = userRows(CheckDatasets.open(BaseReasoner.OWL_MINI, "auto").load(data));
			Set<String> onceWorld = worldRows(CheckDatasets.open(BaseReasoner.OWL_MINI, "auto").load(data));
			System.setProperty(OPTION, "true");
			Set<String> fixedReality = userRows(CheckDatasets.open(BaseReasoner.OWL_MINI, "auto").load(data + first));
			Set<String> fixedWorld = worldRows(CheckDatasets.open(BaseReasoner.OWL_MINI, "auto").load(data + first));
			assertNotEquals(onceReality, fixedReality, "the two modes give different answers on this schema, or the test shows nothing");
			assertNotEquals(onceWorld, fixedWorld, "the same in the world");
			System.clearProperty(OPTION);
			Set<String> onceAgain = userRows(CheckDatasets.open(BaseReasoner.OWL_MINI, "auto").load(data + first + second));
			Harness h = CheckDatasets.open(BaseReasoner.OWL_MINI, "auto").load(data);
			assertEquals(onceReality, userRows(h), "one run");
			assertEquals(onceWorld, worldRows(h), "one run, in the world");
			System.setProperty(OPTION, "true");
			h.load(first);
			assertEquals(fixedReality, userRows(h), "the option put on");
			assertEquals(fixedWorld, worldRows(h), "the option put on, in the world");
			System.clearProperty(OPTION);
			h.load(second);
			assertEquals(onceAgain, userRows(h), "the option put off again");
		} finally {
			System.setProperty(OPTION, "true");
		}
	}
}
