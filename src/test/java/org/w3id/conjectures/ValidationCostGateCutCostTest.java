/*
 * SPDX-License-Identifier: MIT
 * ValidationCostGateCutCostTest.java - an attempt at the cut that stops after the partition is not charged the estimate of the whole validation.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.w3id.conjectures.ValidationCostGate.Choice;
import org.w3id.conjectures.ValidationCostGate.Path;

/**
 * Times are given, no clock and no backend. The case is the one of the cells of the cases 2.0 (Mini C, 10.000): in a large class the cut stops after the partition and the caller validates the graph whole.
 * The estimate of the whole (from the small classes, up to 8 per class) is far above what the whole costs; charged to the first attempts it kept the cut off for good, and the choice depended on the load.
 */
class ValidationCostGateCutCostTest {
	private static final int SMALL = 1000;
	private static final int LARGE = 8000;
	/** The partition of a graph of the large class, and what its whole validation really costs, in nanoseconds at no load. */
	private static final long PARTITION = 20_000_000L;
	private static final long REAL_WHOLE = 30_000_000L;

	@AfterEach
	void restore() {
		System.clearProperty(ValidationCostGate.CUT_COST_PROPERTY);
	}

	private static void measureSmallClass(ValidationCostGate gate, long load) {
		for (int i = 0; i < 6; i++) {
			Choice choice = gate.choose(SMALL);
			gate.record(SMALL, choice, (choice.path() == Path.WHOLE ? 1_000_000L : 900_000L) * load);
		}
	}

	/**
	 * The paths that the gate takes for {@code graphs} graphs of the large class whose cut always stops after the partition, with all the times multiplied by {@code load}; {@code paid} (one element) gets the time
	 * that the evaluation pays. {@code told}: whether the caller tells the gate the whole validation that follows a stopped cut ({@code OwlControl#validateThin}).
	 */
	private static List<Path> paths(int graphs, long load, boolean told, long[] paid) {
		ValidationCostGate gate = new ValidationCostGate();
		measureSmallClass(gate, load);
		List<Path> taken = new ArrayList<>();
		for (int i = 0; i < graphs; i++) {
			Choice choice = gate.choose(LARGE);
			taken.add(choice.path());
			if (choice.path() == Path.WHOLE) {
				paid[0] += REAL_WHOLE * load;
				gate.record(LARGE, choice, REAL_WHOLE * load);
			} else {
				paid[0] += (PARTITION + REAL_WHOLE) * load;
				gate.record(LARGE, choice, gate.cutCost(LARGE, PARTITION * load, true));
				if (told) {
					gate.sampleWhole(LARGE, REAL_WHOLE * load);
				}
			}
		}
		return taken;
	}

	private static List<Path> paths(int graphs, long load, boolean told) {
		return paths(graphs, load, told, new long[1]);
	}

	@Test
	void aStoppedAttemptIsChargedWhatTheCutDidWhenTheClassHasNoMeasureOfTheWhole() {
		ValidationCostGate gate = new ValidationCostGate();
		measureSmallClass(gate, 1);
		assertTrue(gate.wholeCost(LARGE) >= 500_000_000L, "the estimate for the large class is 512 ms and more");
		assertEquals(PARTITION, gate.cutCost(LARGE, PARTITION, true), "the partition, not the partition and the estimate");
		assertEquals(PARTITION, gate.cutCost(LARGE, PARTITION, false), "an attempt that went on to the end is charged its own work");
	}

	@Test
	void theEstimateIsStillChargedOnRequest() {
		ValidationCostGate gate = new ValidationCostGate();
		measureSmallClass(gate, 1);
		System.setProperty(ValidationCostGate.CUT_COST_PROPERTY, "estimate");
		assertEquals(PARTITION + gate.wholeCost(LARGE), gate.cutCost(LARGE, PARTITION, true), "the rule of before");
	}

	@Test
	void aMeasureOfTheWholeIsChargedToAStoppedAttempt() {
		ValidationCostGate gate = new ValidationCostGate();
		measureSmallClass(gate, 1);
		for (int i = 0; i < 3; i++) {
			gate.sampleWhole(LARGE, REAL_WHOLE);
		}
		assertEquals(PARTITION + REAL_WHOLE, gate.cutCost(LARGE, PARTITION, true), "the partition and the whole validation that follows, as measured");
		// a class that is measured by trial (not estimated) is charged as before
		assertEquals(PARTITION + 1_000_000L, gate.cutCost(SMALL, PARTITION, true));
	}

	@Test
	void theGateTurnsToTheWholeWhenTheCutAlwaysStopsAndTheWholeIsTold() {
		long[] paid = new long[1];
		List<Path> taken = paths(1000, 1, true, paid);
		assertEquals(List.of(Path.CUT, Path.CUT, Path.CUT), taken.subList(0, 3), "the first attempts of the class");
		long cuts = taken.stream().filter(path -> path == Path.CUT).count();
		assertTrue(cuts <= 3 + 1000 / 25, "the cut costs the partition and the whole, the whole alone is cheaper; the cut is only tried again (once in about 33 graphs): " + cuts + " cuts of 1000");
		long wholeOnly = 1000 * REAL_WHOLE;
		assertTrue(paid[0] <= wholeOnly * 1.03, "paid " + paid[0] + " ns against " + wholeOnly + " of the whole alone");
	}

	@Test
	void withoutTheMeasureOfTheWholeTheCutStaysOnAndPaysBothForGood() {
		// the case that the review found (RevGateStoppedTest): nobody told the gate the whole validation that follows a stopped cut, so no class is measured and the cut is on for good
		long[] paid = new long[1];
		List<Path> taken = paths(1000, 1, false, paid);
		assertTrue(taken.stream().allMatch(path -> path == Path.CUT), "the cut costs 20 ms against an estimate of 512 ms");
		assertEquals(1000 * (PARTITION + REAL_WHOLE), paid[0], "the evaluation pays the partition and the whole each time: that is why OwlControl tells the gate");
	}

	@Test
	void theChargedEstimateWouldHaveSentTheClassToTheWholeForGood() {
		System.setProperty(ValidationCostGate.CUT_COST_PROPERTY, "estimate");
		List<Path> taken = paths(60, 1, false);
		assertEquals(List.of(Path.CUT, Path.CUT, Path.CUT), taken.subList(0, 3), "the first attempts of the class");
		assertTrue(taken.subList(3, 60).stream().allMatch(path -> path == Path.WHOLE), "the poisoned average of the cut is never corrected: " + taken);
	}

	@Test
	void theChoicesDoNotDependOnTheLoad() {
		List<Path> free = paths(60, 1, true);
		for (long load : new long[] { 2, 10, 50 }) {
			assertEquals(free, paths(60, load, true), "all the times " + load + " times as long");
		}
	}
}
