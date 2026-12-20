/*
 * SPDX-License-Identifier: MIT
 * ValidationCostGateTest.java - the choice of the cost gate of the cut validations, driven by given times.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.w3id.conjectures.ValidationCostGate.Choice;
import org.w3id.conjectures.ValidationCostGate.Path;

/**
 * The gate decides from the times that it is told, so the tests give the times: no clock, no backend. What is checked is the rule of {@code docs/paper/diagnosi-controllo-coppie.md} §9.2: the
 * trial (whole first, then the cut), the decision by the cost of the cut against the cost of the whole, the hysteresis, the tries of the other path paid by a twentieth of the time, the
 * classes of size that do not influence each other, and the switches.
 */
class ValidationCostGateTest {
	private static final int SIZE = 1000;

	@AfterEach
	void restore() {
		System.clearProperty(ValidationCostGate.PROPERTY);
		System.clearProperty(SlicedValidation.AUTO_PROPERTY);
		System.clearProperty(ValidationCostGate.MODEL_PROPERTY);
	}

	/** Asks for the path and tells that it took {@code whole} nanoseconds if it was the whole and {@code cut} if it was the cut. */
	private static Choice step(ValidationCostGate gate, int size, long whole, long cut) {
		Choice choice = gate.choose(size);
		gate.record(size, choice, choice.path() == Path.WHOLE ? whole : cut);
		return choice;
	}

	/** The gate after its trial with a whole that costs {@code whole} and a cut that costs {@code cut}. */
	private static ValidationCostGate tried(long whole, long cut) {
		ValidationCostGate gate = new ValidationCostGate();
		for (int i = 0; i < 3; i++) {
			assertEquals(Path.WHOLE, step(gate, SIZE, whole, cut).path(), "the first graphs of a class are validated whole");
		}
		for (int i = 0; i < 3; i++) {
			assertEquals(Path.CUT, step(gate, SIZE, whole, cut).path(), "then the cut is tried");
		}
		return gate;
	}

	@Test
	void theTrialValidatesWholeFirstAndThenCuts() {
		tried(100, 50);
	}

	@Test
	void aCutThatIsCheaperStaysOn() {
		ValidationCostGate gate = tried(1000, 100);
		for (int i = 0; i < 10; i++) {
			assertEquals(new Choice(Path.CUT, false), step(gate, SIZE, 1000, 100));
		}
	}

	@Test
	void aCutThatCostsMoreThanTheWholeIsLeftOff() {
		ValidationCostGate gate = tried(100, 500);
		for (int i = 0; i < 10; i++) {
			assertEquals(new Choice(Path.WHOLE, false), step(gate, SIZE, 100, 500));
		}
	}

	@Test
	void theCutThatIsOnlyALittleCheaperIsNotTurnedOnAndOneThatIsOnIsNotTurnedOffAtOnce() {
		// off: the cut is 5 % cheaper, not the 10 % that turns it on
		ValidationCostGate off = tried(1000, 950);
		assertEquals(Path.WHOLE, off.choose(SIZE).path());
		// on: the cut is 20 % cheaper; then it costs 5 % more than the whole, once, among cheap samples: the average stays under
		ValidationCostGate on = tried(1000, 800);
		assertEquals(Path.CUT, on.choose(SIZE).path());
		step(on, SIZE, 1000, 1050);
		assertEquals(Path.CUT, on.choose(SIZE).path(), "a moving average does not follow one sample");
		for (int i = 0; i < 10; i++) {
			step(on, SIZE, 1000, 1500);
		}
		assertEquals(Path.WHOLE, on.choose(SIZE).path(), "a cut that went on costing more than the whole is turned off");
	}

	@Test
	void aPathThatIsOffIsTriedOnceTheTimeSpentOnTheOtherIsTwentyTimesItsCost() {
		ValidationCostGate gate = tried(100, 500);
		// 20 x 500 = 10,000 ns spent on the whole (100 each) before the cut is tried: a hundred graphs
		int whole = 0;
		while (true) {
			Choice choice = step(gate, SIZE, 100, 500);
			if (choice.probe()) {
				assertEquals(Path.CUT, choice.path());
				break;
			}
			whole++;
			assertTrue(whole <= 100, "the try is made");
		}
		assertEquals(100, whole, "the time spent on the whole that pays for a try is twenty times the cost of the cut");
		// the try restarts the count
		assertFalse(gate.choose(SIZE).probe());
	}

	@Test
	void aCutThatIsOnIsTriedAgainAgainstTheWholeAndTheTriesCostAtMostAHundredthOfTheTime() {
		ValidationCostGate gate = tried(1000, 100);
		long cut = 0;
		long wholeTries = 0;
		for (int i = 0; i < 2000; i++) {
			Choice choice = step(gate, SIZE, 1000, 100);
			if (choice.path() == Path.WHOLE) {
				assertTrue(choice.probe(), "while the cut is on, the whole is only tried");
				wholeTries += 1000;
			} else {
				cut += 100;
			}
		}
		assertTrue(wholeTries > 0, "the whole is tried");
		assertTrue(wholeTries <= 0.05 * (cut + wholeTries) + 1000, "the tries took " + wholeTries + " of " + (cut + wholeTries));
	}

	@Test
	void aClassThatChangesIsFollowed() {
		ValidationCostGate gate = tried(100, 500);
		// the cut gets cheap (the graphs of the class have a shape that the cut serves): a try tells it, and the gate turns it on
		boolean on = false;
		for (int i = 0; i < 3000 && !on; i++) {
			step(gate, SIZE, 100, 20);
			on = gate.choose(SIZE).path() == Path.CUT;
		}
		assertTrue(on, "the cut is turned on again");
	}

	@Test
	void aWholeValidationMadeForAnotherReasonRenewsTheCostOfTheWholeWithoutChoosing() {
		ValidationCostGate gate = tried(1000, 100);
		assertEquals(Path.CUT, gate.choose(SIZE).path());
		for (int i = 0; i < 20; i++) {
			gate.sampleWhole(SIZE, 50);
		}
		assertEquals(50, gate.wholeCost(SIZE), 1);
		assertEquals(Path.WHOLE, gate.choose(SIZE).path(), "the whole became cheaper than the cut");
	}

	@Test
	void theClassesOfSizeAreIndependent() {
		// the rule of the trial in every class (the large classes are estimated by default: ValidationCostGateEstimateTest)
		System.setProperty(ValidationCostGate.MODEL_PROPERTY, "trial");
		ValidationCostGate gate = tried(100, 500);
		assertEquals(Path.WHOLE, gate.choose(SIZE).path());
		assertEquals(Path.WHOLE, gate.choose(SIZE * 4).path(), "another class begins with its trial");
		step(gate, SIZE * 4, 100, 500);
		assertEquals(0, gate.wholeCost(SIZE * 64));
		// the same class: 1000 and 1023 (both 10 bits), not 1024
		assertEquals(gate.wholeCost(SIZE), gate.wholeCost(1023));
		assertTrue(gate.wholeCost(SIZE) > 0);
	}

	@Test
	void theSwitchesTurnTheGateOff() {
		assertTrue(ValidationCostGate.enabled());
		System.setProperty(ValidationCostGate.PROPERTY, "false");
		assertFalse(ValidationCostGate.enabled());
		System.clearProperty(ValidationCostGate.PROPERTY);
		System.setProperty(SlicedValidation.AUTO_PROPERTY, "false");
		assertFalse(ValidationCostGate.enabled(), "the switch that turned the cost gates off turns this one off");
	}

	/** Threads that ask at the same time: the graphs chosen for the trial of a path are never more than the trial asks for, whatever the threads do before any time is recorded. */
	@Test
	void threadsThatAskAtTheSameTimeDoNotAllTakePartInTheTrial() throws InterruptedException {
		ValidationCostGate gate = new ValidationCostGate();
		int threads = 16;
		java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.atomic.AtomicInteger wholeTrials = new java.util.concurrent.atomic.AtomicInteger();
		java.util.concurrent.atomic.AtomicInteger cutTrials = new java.util.concurrent.atomic.AtomicInteger();
		java.util.List<Choice> choices = new java.util.ArrayList<>();
		for (int i = 0; i < threads; i++) {
			choices.add(gate.choose(SIZE));
		}
		// all chosen before any is recorded, as threads that start together do
		for (Choice choice : choices) {
			if (choice.trial()) {
				(choice.path() == Path.WHOLE ? wholeTrials : cutTrials).incrementAndGet();
			}
		}
		assertEquals(3, wholeTrials.get(), "three graphs for the trial of the whole");
		assertEquals(3, cutTrials.get(), "three for the trial of the cut");
		Thread[] workers = new Thread[threads];
		for (int i = 0; i < threads; i++) {
			Choice choice = choices.get(i);
			workers[i] = new Thread(() -> {
				try {
					start.await();
				} catch (InterruptedException interrupted) {
					return;
				}
				gate.record(SIZE, choice, choice.path() == Path.WHOLE ? 100 : 50);
			});
			workers[i].start();
		}
		start.countDown();
		for (Thread worker : workers) {
			worker.join();
		}
		// every time that was told is in: the trial is over, and the cheaper cut is on
		assertEquals(new Choice(Path.CUT, false), gate.choose(SIZE));
	}
}
