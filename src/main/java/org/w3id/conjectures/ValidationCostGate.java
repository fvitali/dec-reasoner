/*
 * SPDX-License-Identifier: MIT
 * ValidationCostGate.java - the choice, before the partition, between cutting a validation in pieces and validating the graph whole, by the times that each path took.
 */
package org.w3id.conjectures;

import java.util.Map;
import java.util.TreeMap;

/**
 * Decides, for one graph that {@link SlicedValidation} is asked to validate, whether it is worth cutting it. The two paths give the same verdict (the cut is proved equivalent to the
 * validation of the whole: {@code docs/paper/progetto-slicing-completo.md} §5.2), so the choice is of time only; it is made from what each path cost on graphs of a similar size, counted as
 * the validations go, never from the name or the kind of the backend. The design is in {@code docs/paper/diagnosi-controllo-coppie.md} §9.2.
 *
 * <p>Graphs are grouped in classes by {@code floor(log2(statements))}. For each class: the cost {@code W} of a whole validation and the cost {@code C} of an attempt at the cut (the partition,
 * and the pieces and the confirmation if the cut is made; if it stops after the partition, the partition and the whole validation that follows), both as moving averages. The first
 * {@value #TRIAL} graphs of a class are validated whole and the next {@value #TRIAL} cut, which fills the averages; then the cut is on while {@code C <= W}, and, to avoid flapping, off
 * again only above {@code W}, back on only at {@code C <= 0.9 W}. The path that is not chosen is tried once the time spent on the chosen one since the last try reaches
 * {@value #PROBE_EVERY} times the cost of the other: the tries cost at most a twentieth of the time, whatever the difference between the paths.
 *
 * <p>Large graphs ({@value #MODEL_PROPERTY} {@code extrapolate}, the default): the trial above costs, in the classes of graphs of {@value #TRIAL_BELOW_DEFAULT} statements and more,
 * {@value #TRIAL} whole validations of the biggest graphs, which in Full are seconds each (the cost of a whole validation grows with the cube of the size) and were the largest cost of the gate
 * (13-62 s of the 148 s of Full C 5.000). In those classes no graph is ever validated whole to measure it, not even in the tries: the cut is made first ({@value #TRIAL} attempts), and the cost
 * {@code W} of the whole is <em>estimated</em> from the classes that were measured: the nearest measured class, scaled by the growth between classes, which is the one seen between the two nearest
 * measured classes (as a ratio per class, kept between {@value #MIN_GROWTH} and {@value #MAX_GROWTH}) and, with one measured class only, the declared model {@value #MAX_GROWTH} per class (cube law).
 * The measures of {@code W} that cost nothing are used when there are: the whole validations that the gate itself chooses, and the confirmations. The cut stays on while {@code C <= W}, with
 * the same hysteresis; when it is off the whole is chosen and the cut is tried once the time spent reaches {@value #PROBE_EVERY} times its cost, as before. Nothing in it looks at the name of the
 * backend: a backend for which the whole is cheap makes {@code W} small in the small classes, and the estimate follows. The two paths give the same verdict, so the estimate changes only the time,
 * never the answer. The choice in these classes does not depend on the threads (no graph is held for a trial) nor on the order of arrival of the trials: it is a function of the times of the
 * cut and of the estimate, and it is the same on every run unless these two are within the hysteresis of each other. {@value #MODEL_PROPERTY} {@code trial} brings back the old rule in every class.
 *
 * <p>What an attempt that stops is charged ({@value #CUT_COST_PROPERTY}): the partition, plus the whole validation that follows when the class has a measure of it, never the estimate. The estimate is a guess
 * by up to 8 per class from the small classes (from 12 ms to 100-400 s in five classes), and charged to the first attempts of a class it stayed in their average for good: the whole is chosen, which costs
 * 0.84 s, the cut is not tried again for twenty times the time that the guess says it cost, and the choice changed from a run to the next with the load of the machine (Mini C 10.000: 199 s or 34 s, the same file).
 * The estimate stays the threshold that the cut is compared with, as before; the cost of the cut is made only of what the cut and the measured wholes cost.
 *
 * <p>What is measured: the cost of an attempt at the cut is the time of the thread that makes it without the time it waited for another thread's closure of a schema ({@link SliceLinks#waitedNanos}),
 * and the estimated classes do not turn to the whole on the word of fewer than {@value #TRIAL} confirmations alone: the cut stays on, and such classes are not a source of the estimate for others.
 *
 * <p>State: the statistics of the classes, in an instance; safe for threads (the controls validate on several threads), each method under the lock of the instance, for the time of a
 * few operations on numbers. With threads the order in which the times arrive is not fixed, so the choices are not either, and the times and the counters of the gate change from a run to the
 * next; the verdicts do not, since both paths give the same. The graphs of a trial that are chosen and not yet recorded count as made, so that the threads that ask at the same time do not all
 * take part in the trial of a class.
 */
final class ValidationCostGate {
	/** The system property that, set to false, turns this gate off: the cut is always tried (true by default; {@value SlicedValidation#AUTO_PROPERTY} false turns off this and the share of the pieces). */
	static final String PROPERTY = "dec.opt.slicing.costGate";
	/** The system property that sets the model of the cost of the large classes: {@code extrapolate} (default) estimates it, {@code trial} measures it with whole validations as before. */
	static final String MODEL_PROPERTY = "dec.opt.slicing.costGate.model";
	/**
	 * The system property that sets what an attempt at the cut that stops after the partition is charged: {@code measured} (the default) the partition and the whole validations of the class that
	 * were measured, nothing for a class where none was; {@code estimate} the partition and the estimate of the whole, as before.
	 */
	static final String CUT_COST_PROPERTY = "dec.opt.slicing.costGate.cutCost";
	/** The system property with the number of statements from which a class is not measured with whole validations (default {@value #TRIAL_BELOW_DEFAULT}). */
	static final String TRIAL_BELOW_PROPERTY = "dec.opt.slicing.costGate.trialBelow";
	/** The statements from which a graph is in a class that is estimated and not measured, by default. */
	static final int TRIAL_BELOW_DEFAULT = 2048;
	/** The growth of the cost of a whole validation from a class to the next, when no better is known: the cube law of Jena (doubling the graph, 8 times the cost). */
	static final double MAX_GROWTH = 8;
	/** The least growth from a class to the next that is believed: the cost is not believed to grow less than linearly. */
	static final double MIN_GROWTH = 2;
	/** How many graphs of a class are validated whole, and then cut, before the gate decides. */
	private static final int TRIAL = 3;
	/** The weight of a new sample in a moving average. */
	private static final double WEIGHT = 0.3;
	/** The time spent on the chosen path, in times the cost of the other, after which the other is tried once. */
	private static final double PROBE_EVERY = 20;
	/** The cost of the cut, in times that of the whole, at or under which a path that is off is turned on. */
	private static final double TURN_ON = 0.9;

	/** The two paths of a validation. */
	enum Path {
		CUT, WHOLE
	}

	/**
	 * What the gate says for a graph.
	 *
	 * @param path the path to take
	 * @param probe whether the path is a try of the one that is not chosen
	 * @param trial whether it is one of the graphs that fill the averages before the gate decides
	 */
	record Choice(Path path, boolean probe, boolean trial) {
		Choice(Path path, boolean probe) {
			this(path, probe, false);
		}
	}

	/** What is known of the graphs of a class. */
	private static final class Statistics {
		/** Whether the cost of the whole is estimated for this class and not measured by whole validations. */
		boolean estimated;
		int wholeSamples;
		/** How many of the samples of the whole are whole validations that the gate chose (the others are confirmations of cuts, taken in other conditions). */
		int wholeChosen;
		int cutSamples;
		/** The graphs chosen for the trial of a path whose time is not recorded yet. */
		int wholePending;
		int cutPending;
		double whole;
		double cut;
		boolean on;
		/** Nanoseconds spent on the chosen path since the last try of the other. */
		double spent;
	}

	private final Map<Integer, Statistics> classes = new TreeMap<>();

	/** Whether the gate is on: {@value #PROPERTY} and {@value SlicedValidation#AUTO_PROPERTY} are not false (read at each use). */
	static boolean enabled() {
		return !"false".equalsIgnoreCase(System.getProperty(PROPERTY)) && !"false".equalsIgnoreCase(System.getProperty(SlicedValidation.AUTO_PROPERTY));
	}

	private static int classOf(int statements) {
		return 32 - Integer.numberOfLeadingZeros(Math.max(statements, 1));
	}

	private Statistics of(int statements) {
		return classes.computeIfAbsent(classOf(statements), k -> {
			Statistics s = new Statistics();
			s.estimated = estimating(k);
			return s;
		});
	}

	/** Whether the classes of graphs of {@code k} bits are estimated: the model is {@code extrapolate} (the default) and the class is at or above {@value #TRIAL_BELOW_DEFAULT} statements. */
	private static boolean estimating(int k) {
		if ("trial".equalsIgnoreCase(System.getProperty(MODEL_PROPERTY))) {
			return false;
		}
		int below = TRIAL_BELOW_DEFAULT;
		try {
			below = Integer.parseInt(System.getProperty(TRIAL_BELOW_PROPERTY, Integer.toString(TRIAL_BELOW_DEFAULT)).trim());
		} catch (NumberFormatException wrong) {
			// the default
		}
		return k >= classOf(Math.max(below, 1));
	}

	private static boolean decided(Statistics s) {
		return s.estimated ? s.cutSamples >= TRIAL : s.wholeSamples >= TRIAL && s.cutSamples >= TRIAL;
	}

	/**
	 * The cost of the whole for a class, in nanoseconds: the measure when there is one, and for the estimated classes without measures the estimate from the other classes (zero when no class
	 * was measured). Under the lock.
	 */
	private double wholeOf(int k, Statistics s) {
		if (s.wholeSamples > 0 || !s.estimated) {
			return s.whole;
		}
		return estimate(k);
	}

	/** The cost of the whole for the class {@code k} from the nearest measured classes (smaller preferred on a tie), or zero if there is none. */
	private double estimate(int k) {
		int first = Integer.MIN_VALUE;
		int second = Integer.MIN_VALUE;
		for (Map.Entry<Integer, Statistics> entry : classes.entrySet()) {
			int j = entry.getKey();
			if (j == k || entry.getValue().wholeSamples < TRIAL && entry.getValue().wholeChosen == 0) {
				continue;
			}
			if (first == Integer.MIN_VALUE || Math.abs(j - k) < Math.abs(first - k) || Math.abs(j - k) == Math.abs(first - k) && j < first) {
				second = first;
				first = j;
			} else if (second == Integer.MIN_VALUE || Math.abs(j - k) < Math.abs(second - k) || Math.abs(j - k) == Math.abs(second - k) && j < second) {
				second = j;
			}
		}
		if (first == Integer.MIN_VALUE) {
			return 0;
		}
		double growth = MAX_GROWTH;
		if (second != Integer.MIN_VALUE) {
			double a = Math.max(classes.get(first).whole, 1);
			double b = Math.max(classes.get(second).whole, 1);
			growth = Math.pow(first > second ? a / b : b / a, 1.0 / Math.abs(first - second));
			growth = Math.min(MAX_GROWTH, Math.max(MIN_GROWTH, growth));
		}
		return classes.get(first).whole * Math.pow(growth, k - first);
	}

	/** Turns the cut on or off for a class, with the hysteresis, from the cost of the cut and of the whole. */
	private void refresh(int k, Statistics s) {
		double whole = wholeOf(k, s);
		if (s.estimated && s.wholeChosen == 0 && s.wholeSamples > 0 && s.wholeSamples < TRIAL) {
			// a few confirmations are not a measure of the whole (they are taken when the machine is less loaded than when the whole is validated, and in the large classes the whole costs 2-4 times
			// as much): the cut is not given up on their word
			s.on = true;
		} else if (whole > 0 || !s.estimated) {
			s.on = s.on ? s.cut <= whole : s.cut <= TURN_ON * whole;
		} else {
			s.on = true;
		}
	}

	/**
	 * Chooses the path for a graph.
	 *
	 * @param statements the statements of the graph
	 * @return the path, and whether it is a try of the one that the gate does not choose
	 */
	synchronized Choice choose(int statements) {
		Choice choice = chooseInner(statements);
		long[] row = STATS.computeIfAbsent(classOf(statements), k -> new long[10]);
		row[choice.path() == Path.CUT ? 0 : 1]++;
		if (choice.probe()) {
			row[2]++;
		}
		if (choice.trial()) {
			row[3]++;
		}
		Statistics s = of(statements);
		row[8] = (long) wholeOf(classOf(statements), s);
		row[9] = (long) s.cut;
		return choice;
	}

	/** Counters for the measures (instrumentation only): by class of size (bits), how many times each path was chosen, the probes and trials, the attempts and whole validations recorded with their times, and the last estimate of the whole and average of the cut (ns). */
	static final java.util.concurrent.ConcurrentHashMap<Integer, long[]> STATS = new java.util.concurrent.ConcurrentHashMap<>();

	/** The counters of {@link #STATS} as lines of a cell. */
	static java.util.Map<String, String> snapshot() {
		java.util.Map<String, String> out = new java.util.TreeMap<>();
		STATS.forEach((k, r) -> out.put("gate.class." + (k < 10 ? "0" : "") + k, "bits=" + k + " choseCut=" + r[0] + " choseWhole=" + r[1] + " probes=" + r[2] + " trials=" + r[3] + " cutRecorded=" + r[4] + " cutMs=" + r[5] / 1_000_000 + " wholeRecorded=" + r[6]
			+ " wholeMs=" + r[7] / 1_000_000 + " wholeEstimateMs=" + r[8] / 1_000_000 + " cutAverageMs=" + r[9] / 1_000_000));
		return out;
	}

	private Choice chooseInner(int statements) {
		Statistics s = of(statements);
		if (s.estimated) {
			return chooseEstimated(classOf(statements), s);
		}
		if (s.wholeSamples + s.wholePending < TRIAL) {
			s.wholePending++;
			return new Choice(Path.WHOLE, false, true);
		}
		if (s.cutSamples + s.cutPending < TRIAL) {
			s.cutPending++;
			return new Choice(Path.CUT, false, true);
		}
		if (!decided(s)) {
			// the trials are chosen and some are still running (only with threads): the whole graph, which is what the validation does without the cut
			return new Choice(Path.WHOLE, false);
		}
		if (s.on) {
			return s.spent >= PROBE_EVERY * s.whole ? new Choice(Path.WHOLE, true) : new Choice(Path.CUT, false);
		}
		return s.spent >= PROBE_EVERY * s.cut ? new Choice(Path.CUT, true) : new Choice(Path.WHOLE, false);
	}

	/** The choice in a class whose whole is estimated: the cut first, then by the estimate; never a whole validation to measure, never a try of the whole. */
	private Choice chooseEstimated(int k, Statistics s) {
		if (!decided(s)) {
			return new Choice(Path.CUT, false);
		}
		refresh(k, s);
		if (s.on) {
			return new Choice(Path.CUT, false);
		}
		return s.spent >= PROBE_EVERY * s.cut ? new Choice(Path.CUT, true) : new Choice(Path.WHOLE, false);
	}

	/**
	 * Records what the path that {@link #choose} gave took.
	 *
	 * @param statements the statements of the graph
	 * @param choice what {@link #choose} gave
	 * @param nanos the time of the whole validation, or of the attempt at the cut (see {@link #wholeCost})
	 */
	synchronized void record(int statements, Choice choice, long nanos) {
		long[] row = STATS.computeIfAbsent(classOf(statements), k -> new long[10]);
		row[choice.path() == Path.CUT ? 4 : 6]++;
		row[choice.path() == Path.CUT ? 5 : 7] += nanos;
		Statistics s = of(statements);
		boolean before = decided(s);
		if (choice.trial()) {
			if (choice.path() == Path.WHOLE) {
				s.wholePending--;
			} else {
				s.cutPending--;
			}
		}
		if (choice.path() == Path.WHOLE) {
			s.whole = s.wholeSamples++ == 0 ? nanos : s.whole + WEIGHT * (nanos - s.whole);
			s.wholeChosen++;
		} else {
			s.cut = s.cutSamples++ == 0 ? nanos : s.cut + WEIGHT * (nanos - s.cut);
		}
		if (decided(s)) {
			if (choice.probe()) {
				s.spent = 0;
			} else if (before && choice.path() == (s.on ? Path.CUT : Path.WHOLE)) {
				s.spent += nanos;
			}
			refresh(classOf(statements), s);
		}
	}

	/**
	 * Records a whole validation that was made for another reason (the confirmation of a cut): a sample of the cost of the whole, which does not change what the gate chose.
	 *
	 * @param statements the statements of the graph
	 * @param nanos its time
	 */
	synchronized void sampleWhole(int statements, long nanos) {
		Statistics s = of(statements);
		s.whole = s.wholeSamples++ == 0 ? nanos : s.whole + WEIGHT * (nanos - s.whole);
		if (decided(s)) {
			refresh(classOf(statements), s);
		}
	}

	/**
	 * What a whole validation of a graph of this size costs, as far as is known: measured, or for the classes that are estimated (see the class) the estimate.
	 *
	 * @param statements the statements of the graph
	 * @return nanoseconds, zero when nothing is known
	 */
	synchronized long wholeCost(int statements) {
		Statistics s = of(statements);
		return (long) wholeOf(classOf(statements), s);
	}

	/**
	 * What an attempt at the cut is charged, in nanoseconds, to record it with {@link #record}.
	 *
	 * @param statements the statements of the graph
	 * @param ownNanos the work of the attempt: the partition, and the pieces and the confirmation if the cut was made
	 * @param stopped whether the attempt stopped after the partition and the caller validates the graph whole
	 * @return {@code ownNanos}, and if {@code stopped} the measured cost of the whole validation of the class (nothing when the class has none, or with {@value #CUT_COST_PROPERTY} {@code estimate} the estimate)
	 */
	synchronized long cutCost(int statements, long ownNanos, boolean stopped) {
		if (!stopped) {
			return ownNanos;
		}
		Statistics s = of(statements);
		boolean measured = s.wholeSamples > 0 || !s.estimated;
		if (measured || "estimate".equalsIgnoreCase(System.getProperty(CUT_COST_PROPERTY))) {
			return ownNanos + (long) wholeOf(classOf(statements), s);
		}
		return ownNanos;
	}
}
