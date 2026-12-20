/*
 * SPDX-License-Identifier: MIT
 * ValidationCostGateEstimateTest.java - the cost gate does not validate whole the large graphs to measure them: it estimates the cost of the whole from the smaller classes.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.w3id.conjectures.ValidationCostGate.Choice;
import org.w3id.conjectures.ValidationCostGate.Path;

/**
 * Times are given, no clock and no backend. Small classes are the ones under {@value ValidationCostGate#TRIAL_BELOW_DEFAULT} statements (measured by trial), large ones are estimated.
 */
class ValidationCostGateEstimateTest {
	private static final int SMALL = 1000;
	private static final int LARGE = 8000;

	@AfterEach
	void restore() {
		System.clearProperty(ValidationCostGate.MODEL_PROPERTY);
		System.clearProperty(ValidationCostGate.TRIAL_BELOW_PROPERTY);
	}

	private static Choice step(ValidationCostGate gate, int size, long whole, long cut) {
		Choice choice = gate.choose(size);
		gate.record(size, choice, choice.path() == Path.WHOLE ? whole : cut);
		return choice;
	}

	/** Fills the trial of a small class: three whole validations of {@code whole} and three cuts of {@code cut}. */
	private static void measure(ValidationCostGate gate, int size, long whole, long cut) {
		for (int i = 0; i < 6; i++) {
			step(gate, size, whole, cut);
		}
	}

	@Test
	void aLargeClassIsNeverValidatedWholeToMeasureIt() {
		ValidationCostGate gate = new ValidationCostGate();
		measure(gate, SMALL, 1_000_000, 900_000);
		for (int i = 0; i < 50; i++) {
			// the cut costs far less than the estimate of the whole (512 ms): on from the start and for ever
			Choice choice = step(gate, LARGE, 512_000_000L, 20_000_000L);
			assertEquals(new Choice(Path.CUT, false), choice, "graph " + i);
		}
	}

	@Test
	void theCostOfTheWholeIsEstimatedWithTheCubeLawFromOneClass() {
		ValidationCostGate gate = new ValidationCostGate();
		measure(gate, SMALL, 1000, 5000);
		assertEquals(1000.0 * 8 * 8 * 8, gate.wholeCost(LARGE), 1, "three classes up: 8 per class");
		assertEquals(1000.0 * 8 * 8, gate.wholeCost(4000), 1, "two classes up");
		assertEquals(0, gate.wholeCost(2000), "a class under the threshold is measured by trial, not estimated");
	}

	@Test
	void theGrowthIsTheOneSeenBetweenTheNearestClassesAndKeptInTheLimits() {
		ValidationCostGate gate = new ValidationCostGate();
		measure(gate, 500, 100, 5000);
		measure(gate, SMALL, 200, 5000);
		// 500 is class 9 and 1000 class 10: the growth is 2 per class, 4000 is class 12: 200 * 2 * 2
		assertEquals(800, gate.wholeCost(4000), 2);
		ValidationCostGate steep = new ValidationCostGate();
		measure(steep, 500, 1, 5000);
		measure(steep, SMALL, 1_000_000, 5000);
		assertEquals(1_000_000.0 * 64, steep.wholeCost(4000), 1, "a growth above the cube is not believed");
		ValidationCostGate flat = new ValidationCostGate();
		measure(flat, 500, 100, 5000);
		measure(flat, SMALL, 100, 5000);
		assertEquals(100.0 * 4, flat.wholeCost(4000), 1, "less than linear is not believed");
	}

	@Test
	void aCutThatCostsMoreThanTheEstimateTurnsTheClassToTheWholeAndTriesTheCutAtACost() {
		ValidationCostGate gate = new ValidationCostGate();
		measure(gate, SMALL, 1000, 5000);
		// the estimate for the large class is 512,000; the cut costs 5,000,000
		for (int i = 0; i < 3; i++) {
			assertEquals(Path.CUT, step(gate, LARGE, 512_000, 5_000_000).path(), "the first attempts are cuts");
		}
		long wholeSpent = 0;
		int cuts = 0;
		for (int i = 0; i < 400; i++) {
			Choice choice = step(gate, LARGE, 512_000, 5_000_000);
			if (choice.path() == Path.WHOLE) {
				assertFalse(choice.probe());
				wholeSpent += 512_000;
			} else {
				assertTrue(choice.probe(), "a cut after the attempts is a try, paid by a twentieth of the time");
				cuts++;
			}
		}
		assertTrue(cuts > 0 && wholeSpent > 0);
		assertTrue(cuts * 5_000_000L <= 0.06 * (wholeSpent + cuts * 5_000_000L) + 5_000_000L, "the tries of the cut took too much");
	}

	@Test
	void noWholeIsEverATryInALargeClassWhileTheCutIsOn() {
		ValidationCostGate gate = new ValidationCostGate();
		measure(gate, SMALL, 1000, 5000);
		for (int i = 0; i < 5000; i++) {
			Choice choice = step(gate, LARGE, 512_000, 100);
			assertEquals(Path.CUT, choice.path());
			assertFalse(choice.probe() || choice.trial());
		}
	}

	@Test
	void theSameTimesGiveTheSameChoicesWhateverTheThreads() throws InterruptedException {
		List<List<Choice>> runs = new ArrayList<>();
		for (int run = 0; run < 3; run++) {
			ValidationCostGate gate = new ValidationCostGate();
			measure(gate, SMALL, 1000, 5000);
			// sixteen graphs of a large class are asked before any time is recorded, as threads that start together do
			List<Choice> asked = new ArrayList<>();
			for (int i = 0; i < 16; i++) {
				asked.add(gate.choose(LARGE));
			}
			Thread[] workers = new Thread[16];
			for (int i = 0; i < 16; i++) {
				Choice choice = asked.get(run == 1 ? 15 - i : i);
				workers[i] = new Thread(() -> gate.record(LARGE, choice, 100));
				workers[i].start();
			}
			for (Thread worker : workers) {
				worker.join();
			}
			List<Choice> then = new ArrayList<>(asked);
			for (int i = 0; i < 20; i++) {
				then.add(step(gate, LARGE, 512_000, 100));
			}
			runs.add(then);
		}
		for (Choice choice : runs.get(0)) {
			assertEquals(new Choice(Path.CUT, false), choice, "no graph is held for a trial and none is a whole");
		}
		assertEquals(runs.get(0), runs.get(1));
		assertEquals(runs.get(0), runs.get(2));
	}

	@Test
	void withNothingMeasuredTheLargeClassCutsFirst() {
		ValidationCostGate gate = new ValidationCostGate();
		assertEquals(0, gate.wholeCost(LARGE));
		for (int i = 0; i < 10; i++) {
			assertEquals(new Choice(Path.CUT, false), step(gate, LARGE, 1, 1_000_000));
		}
	}

	@Test
	void theTrialModelBringsBackTheOldRuleInEveryClass() {
		System.setProperty(ValidationCostGate.MODEL_PROPERTY, "trial");
		ValidationCostGate gate = new ValidationCostGate();
		for (int i = 0; i < 3; i++) {
			assertEquals(new Choice(Path.WHOLE, false, true), step(gate, LARGE, 100, 50));
		}
		for (int i = 0; i < 3; i++) {
			assertEquals(new Choice(Path.CUT, false, true), step(gate, LARGE, 100, 50));
		}
	}

	@Test
	void theThresholdOfTheLargeClassesIsAProperty() {
		System.setProperty(ValidationCostGate.TRIAL_BELOW_PROPERTY, "100");
		ValidationCostGate gate = new ValidationCostGate();
		assertEquals(Path.CUT, gate.choose(SMALL).path(), "a class of 1,000 statements is estimated when the threshold is 100: the cut first");
		System.setProperty(ValidationCostGate.TRIAL_BELOW_PROPERTY, "not a number");
		assertEquals(Path.WHOLE, new ValidationCostGate().choose(SMALL).path(), "a wrong value is the default: a class of 1,000 is measured by trial");
	}

	@Test
	void fewerThanThreeConfirmationsDoNotTurnTheLargeClassToTheWhole() {
		ValidationCostGate gate = new ValidationCostGate();
		measure(gate, SMALL, 1000, 5000);
		for (int i = 0; i < 3; i++) {
			step(gate, LARGE, 0, 9_000_000);
		}
		// two confirmations of the whole that are cheaper than the cut (as in Full C 10.000, taken when the machine was quiet)
		gate.sampleWhole(LARGE, 1_000_000);
		gate.sampleWhole(LARGE, 1_000_000);
		for (int i = 0; i < 10; i++) {
			assertEquals(Path.CUT, step(gate, LARGE, 0, 9_000_000).path(), "two samples are not a measure: cut");
		}
		// the third makes it a measure: the whole is cheaper, the gate turns to it
		gate.sampleWhole(LARGE, 1_000_000);
		assertEquals(Path.WHOLE, step(gate, LARGE, 1_000_000, 9_000_000).path());
	}

	@Test
	void aClassWithFewerThanThreeMeasuresIsNotASourceOfTheEstimate() {
		ValidationCostGate gate = new ValidationCostGate();
		gate.sampleWhole(SMALL, 1000);
		gate.sampleWhole(SMALL, 1000);
		assertEquals(0, gate.wholeCost(LARGE));
		gate.sampleWhole(SMALL, 1000);
		assertEquals(1000.0 * 8 * 8 * 8, gate.wholeCost(LARGE), 1);
	}
}
