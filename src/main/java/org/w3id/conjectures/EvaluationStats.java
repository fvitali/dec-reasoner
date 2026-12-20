/*
 * SPDX-License-Identifier: MIT
 * EvaluationStats.java - what an evaluation computed and what it reused, and the time of each phase (step 1 of INVALIDAZIONE.md).
 */
package org.w3id.conjectures;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.LongAdder;

/**
 * The counters of one {@link Evaluation}, always on (a few additions per occurrence), exposed to the tests and to the measurements of the
 * README: how many occurrences the evaluation had, how many times a world was computed, how many closures of the backend it made and how
 * many it took from the {@link ClosureMemo}, how many passes of discovery it needed, and how long each phase took. They say whether an
 * incremental evaluation really avoids work, which a differential test of the answers cannot tell (an evaluation that recomputes everything
 * gives the same answers).
 *
 * <p>State: the counters of one evaluation, written by the thread that evaluates and read afterwards; the one of the evaluation being made is
 * reachable from that thread ({@link #begin}, {@link #current}). The only static state besides that is the listener of a measurement ({@link Probe}), off by default.
 * Used by {@link Evaluation}, {@link Permeation}, {@link WorldRegistry}, {@link BackendClosure}.
 */
final class EvaluationStats {
	/** The phases whose time is measured. */
	enum Phase {
		/** The tree of the worlds, without the circles. */
		TREE,
		/** The search of the circles of citations. */
		CIRCLES,
		/** The permeation and the closures of the worlds. */
		PERMEATION,
		/** The discovery of declarations, citations and aliases. */
		DISCOVERY,
		/** The comparisons, the SHACL validation, the fragments. */
		CONTROLS,
		/** The assembly of the answers: the default view, the views of the worlds, the counterparts. */
		VIEWS
	}

	/** The kinds of identification of the slices whose time is counted: what it takes to decide how a graph is cut, apart from the validations and the closures that follow. */
	enum Identification {
		/** {@link Slicing#plan}: the cut of a world for its closure. */
		CLOSURE,
		/** {@link Slicing#groups}: the groups of a graph to validate in the controls. */
		GROUPING,
		/** What the cut of a validation does after the groups: the modules, the pieces to leave out (not the validations of the parts by themselves, which are the backend's). */
		CHOICE
	}

	/** The kinds of validation by the backend whose number and time are counted in the controls. */
	enum Validation {
		/** A graph of one part validated whole: a world by itself, or the closure of one. */
		ALONE,
		/** A graph of two parts or more validated whole: the union of two worlds. */
		UNION,
		/** A piece of a cut validation, with the module of the schema it reaches. */
		PIECE,
		/** The whole graph validated again because a piece was not valid ({@code SlicedValidation#confirm}). */
		CONFIRM,
		/** The statements of the schema validated by themselves. */
		SCHEMA,
		/** A piece that was not valid, validated again with the statements that the graph has about the nodes it blamed ({@code SlicedValidation}). */
		LOCAL
	}

	/**
	 * The counters kept for each level of nesting. The level of a world is the number of contexts above it: the reality is 0, the worlds cited in the reality 1, the
	 * worlds cited in those 2, and so on; the levels from {@value #LEVELS} - 1 down are counted together. Work done outside the visit of a world (the discovery of declarations, the
	 * controls) is in the slot {@link #OUTSIDE}. Each is a fixed array of {@value #SLOTS} numbers: nothing grows with the data.
	 */
	enum Counter {
		/** The occurrences of the tree in the last pass, the reality included. */
		WORLDS,
		/** The visits of a world by the permeation, in every pass. */
		VISITS,
		/** The closures of the backend that were computed. */
		CLOSURES,
		/** The visits that took the result of the occurrence from the memo. */
		REUSED,
		/** The runs of the backend that closed a graph (the turns of the fixed point of the closures). */
		BACKEND_RUNS,
		/** The most runs that one closure needed. */
		MAX_RUNS,
		/** The closures whose size was recorded ({@link #TRIPLES_IN}, {@link #TRIPLES_OUT}). */
		SIZED,
		/** The statements the closures were given, written and received, added up. */
		TRIPLES_IN,
		/** The statements of the closures, added up. */
		TRIPLES_OUT,
		/** The statements of the largest closure. */
		TRIPLES_MAX,
		/** The counterparts of the answers whose first occurrence is at this level, once the index of the counterparts is built. */
		COUNTERPARTS,
		/** The occurrences that are counterparts at this level, once the index of the counterparts is built. */
		COUNTERPART_FORMS,
		/** The pairs of worlds compared by the controls between siblings, at the level of the siblings. */
		PAIRS_SIBLINGS,
		/** The pairs compared by the controls where one is the context (the reality or the container) of the other, at the level of the other. */
		PAIRS_CONTEXT,
		/** The pairs that reached the question about their union ({@link #pair}). */
		PAIRS_TO_UNITE,
		/** The pairs among them that {@link PairCut} spared the question. */
		PAIRS_CUT,
		/** The questions of {@link PairCut#cuts} that reached {@link PairMemo}, at the level of the worlds compared. */
		CUTS_CALLS,
		/** The questions of the cut that the memory answered. */
		CUTS_HITS,
		/** The questions of the cut that were computed (calls minus hits). */
		CUTS_COMPUTED,
		/** The questions of {@link ClosedForControl#clashes(DecWorld, DecWorld)} that reached {@link PairMemo}. */
		CLOSEDFOR_CALLS,
		/** The questions of the comparison of the closed values that the memory answered. */
		CLOSEDFOR_HITS,
		/** The questions of the comparison of the closed values that were computed. */
		CLOSEDFOR_COMPUTED,
		/** The subtrees whose level of controls was computed, at the level of the worlds it compares: the distinct ones ({@link SharedLevels}). */
		SUBTREES_COMPUTED,
		/** The subtrees whose level of controls was taken from another with the same key, at the level of the worlds it compares. */
		SUBTREES_REUSED,
		/** The pairs whose controls were not made because a pair of the same kind in another level had made them, at the level of the worlds compared. */
		PAIRS_SHARED,
		/** The graphs (closures of worlds) that have statements the backend does not read, counted once each ({@link BackendView}). */
		PROJECTED_GRAPHS,
		/** The statements that the validations leave out, added up over those graphs. */
		PROJECTED_TRIPLES,
		/** The citations that found the occurrence they cite already made by another context, in every pass: the paths the tree folded into an occurrence ({@link SharedOccurrences}). */
		SHARED_CITATIONS,
		/** The graphs whose occurrences are one for every path because a circular counterpart lies below them (the last pass): the occurrences that cannot be shared. */
		UNSHARED_GRAPHS,
		/** The runs of the backend on a slice that were made, in the closures of the worlds cut in slices ({@link SliceMemo}). */
		SLICES_CLOSED,
		/** The runs on a slice that were taken from the memory of the slices closed before, not made. */
		SLICES_REUSED,
		/** Among the runs taken from the memory, the ones whose answer has blank nodes that the backend invented, given as copies with blank nodes of their own. */
		SLICES_RENAMED,
		/** The closures of the content of a shared world made for its answer, once each, only when an answer reads that graph; zero for an evaluation that does not read it. */
		SHARED_CLOSURES,
		/** The pairs of the levels that the world index took in hand ({@link WorldIndex}): all the pairs the cycle of today would have made. */
		INDEX_POSSIBLE,
		/** The pairs that the world index listed: the only ones compared. */
		INDEX_CANDIDATES,
		/** The pairs whose SHACL validation looked at the touched nodes only, not at the whole closures. */
		INDEX_SHACL_SLICED,
		/** The microseconds of the cycle of the pairs of the indexed levels, the building of the index included. */
		INDEX_MICROS,
		/** The validations of a large graph that an evaluation did not make because the evaluation before had made them on the same graph ({@link ShaclRun}, {@link OwlControl}). */
		INDEX_PERSISTED,
		/** The circular counterparts that the world index took for worlds with the schema of their level ({@link WorldIndex}). */
		INDEX_BARE,
		/** The pairs of the levels below the root that the world index took in hand: all the pairs of the cycle of today. */
		INDEX_NESTED_POSSIBLE,
		/** The pairs of the levels below the root that the world index listed. */
		INDEX_NESTED_CANDIDATES,
		/** The validations of a graph that holds the whole closure of the reality, made as the validation of the reality and of what the graph adds to it ({@link OwlControl}, C3 of E09-T141). */
		REALITY_BASE,
		/** The levels whose kinds of worlds were made up to the names of the blank nodes ({@link WorldControls}, C2 of E09-T141). */
		ISO_LEVELS
	}

	/** How many levels of nesting are told apart: the last one is that level and all the deeper ones. */
	static final int LEVELS = 8;
	/** The slot of the work done outside the visit of a world. */
	static final int OUTSIDE = LEVELS;
	/** The slots of each counter per level. */
	static final int SLOTS = LEVELS + 1;
	private static final ThreadLocal<int[]> LEVEL = ThreadLocal.withInitial(() -> new int[] { OUTSIDE });

	/**
	 * A listener of the measurement bench ({@code MeasureProbe} in the tests): told when a closure of the backend is complete, so that it can group the runs of the backend
	 * that made it. Null in production: the cost when off is one read of a static field per closure.
	 */
	@FunctionalInterface
	interface Probe {
		/** A closure of the backend was computed (all its runs are over), on the calling thread. */
		void closureDone();
	}

	private static final ThreadLocal<EvaluationStats> CURRENT = new ThreadLocal<>();
	private static final EvaluationStats NONE = new EvaluationStats();
	private static volatile Probe probe;

	private final long[] nanos = new long[Phase.values().length];
	private final AtomicInteger visits = new AtomicInteger();
	private final AtomicInteger closures = new AtomicInteger();
	private final AtomicInteger backendRuns = new AtomicInteger();
	private final AtomicInteger reused = new AtomicInteger();
	private final AtomicInteger pairsToUnite = new AtomicInteger();
	private final AtomicInteger pairsCut = new AtomicInteger();
	private final AtomicInteger unionRuns = new AtomicInteger();
	private final AtomicInteger unionsAhead = new AtomicInteger();
	private final AtomicInteger seeded = new AtomicInteger();
	private final AtomicLongArray[] byLevel = levelArrays();
	private final LongAdder[] identificationNanos = adders(Identification.values().length);
	private final LongAdder[] identifications = adders(Identification.values().length);
	private final LongAdder[] validationNanos = adders(Validation.values().length);
	private final LongAdder[] validations = adders(Validation.values().length);
	private final AtomicInteger gateCuts = new AtomicInteger();
	private final AtomicInteger gateWholes = new AtomicInteger();
	private final AtomicInteger gateProbes = new AtomicInteger();
	private final AtomicInteger memoryHits = new AtomicInteger();
	private int passes;
	private int treeReused;
	private int occurrences;
	private long totalNanos;

	/**
	 * Starts the counters of the evaluation that the current thread is about to run.
	 *
	 * @return the counters; call {@link #end} when the evaluation is over
	 */
	static EvaluationStats begin() {
		EvaluationStats stats = new EvaluationStats();
		CURRENT.set(stats);
		return stats;
	}

	/**
	 * Makes the current thread count in the given counters, as the thread of an evaluation does: a world that is computed on demand, after the
	 * evaluation ended, is counted by the evaluation it belongs to.
	 *
	 * @param stats the counters to count in
	 * @return the counters the thread had, to give back to {@link #resume}
	 */
	static EvaluationStats adopt(EvaluationStats stats) {
		EvaluationStats before = CURRENT.get();
		CURRENT.set(stats);
		return before;
	}

	/**
	 * Gives back to the thread the counters it had before {@link #adopt}.
	 *
	 * @param before what {@link #adopt} returned, or null
	 */
	static void resume(EvaluationStats before) {
		if (before == null) {
			CURRENT.remove();
		} else {
			CURRENT.set(before);
		}
	}

	/** The thread is not counting any more. */
	static void end() {
		CURRENT.remove();
	}

	/**
	 * The counters of the evaluation that the current thread runs.
	 *
	 * @return the counters, or some that nobody reads when no evaluation is running
	 */
	static EvaluationStats current() {
		EvaluationStats stats = CURRENT.get();
		return stats == null ? NONE : stats;
	}

	/**
	 * Starts timing a phase.
	 *
	 * @return the instant to give to {@link #add}
	 */
	static long start() {
		return System.nanoTime();
	}

	/**
	 * Adds the time since {@code start} to a phase.
	 *
	 * @param phase the phase
	 * @param start what {@link #start} returned
	 */
	void add(Phase phase, long start) {
		long spent = System.nanoTime() - start;
		nanos[phase.ordinal()] += spent;
		mark("end " + phase + " " + spent / 1_000_000 + " ms");
	}

	private static final boolean PHASE_LOG = Boolean.getBoolean("dec.phaseLog");

	/**
	 * Writes a line with the time to the error stream when {@code -Ddec.phaseLog=true}: where an evaluation that does not finish is.
	 *
	 * @param what what has just happened
	 */
	static void mark(String what) {
		if (PHASE_LOG) {
			System.err.println("PHASELOG " + System.currentTimeMillis() + " " + what);
		}
	}

	/**
	 * Takes the total time of the evaluation.
	 *
	 * @param start what {@link #start} returned when the evaluation began
	 */
	void finish(long start) {
		totalNanos = System.nanoTime() - start;
	}

	/** Counts one visit of a world by the permeation: its input was built and its content decided. */
	void visit() {
		visits.incrementAndGet();
	}

	/**
	 * Counts one visit of a world by the permeation, in the total and at its level.
	 *
	 * @param depth the contexts above the world ({@link DecWorld#depth})
	 */
	void visit(int depth) {
		visits.incrementAndGet();
		byLevel[Counter.VISITS.ordinal()].incrementAndGet(slot(depth));
	}

	/** @return the slot of a depth of nesting: the depth, or the last level for the deeper ones */
	static int slot(int depth) {
		return Math.min(depth, LEVELS - 1);
	}

	/**
	 * Makes the current thread count what it does at the level of a world, until {@link #leave}: the closures and the runs of the backend are the ones of that level.
	 *
	 * @param depth the contexts above the world being visited
	 * @return what to give to {@link #leave}
	 */
	static int enter(int depth) {
		int[] level = LEVEL.get();
		int before = level[0];
		level[0] = slot(depth);
		return before;
	}

	/**
	 * The thread is back to the level it had before {@link #enter}.
	 *
	 * @param before what {@link #enter} returned
	 */
	static void leave(int before) {
		LEVEL.get()[0] = before;
	}

	private static AtomicLongArray[] levelArrays() {
		AtomicLongArray[] arrays = new AtomicLongArray[Counter.values().length];
		for (int i = 0; i < arrays.length; i++) {
			arrays[i] = new AtomicLongArray(SLOTS);
		}
		return arrays;
	}

	/**
	 * What a counter says at a level.
	 *
	 * @param counter the counter
	 * @param slot a level ({@link #slot}), or {@link #OUTSIDE}
	 * @return its value
	 */
	long level(Counter counter, int slot) {
		return byLevel[counter.ordinal()].get(slot);
	}

	/**
	 * The counters per level that are not zero, with the key {@code level.<n>.<counter>} (the work outside the visit of a world: {@code level.outside.<counter>}), for the file of a measurement.
	 *
	 * @return the values, in the order of the levels
	 */
	Map<String, Long> levelCounters() {
		Map<String, Long> all = new LinkedHashMap<>();
		for (int slot = 0; slot < SLOTS; slot++) {
			for (Counter counter : Counter.values()) {
				long value = level(counter, slot);
				if (value != 0) {
					all.put("level." + (slot == OUTSIDE ? "outside" : String.valueOf(slot)) + "." + counter.name().toLowerCase(), value);
				}
			}
		}
		return all;
	}

	/**
	 * Records the worlds of a pass at their levels (the counter is of the last pass, as {@link #occurrences}).
	 *
	 * @param reality the root of the tree
	 * @param descendants the occurrences below it
	 */
	void worlds(DecWorld reality, List<DecWorld> descendants) {
		AtomicLongArray worlds = byLevel[Counter.WORLDS.ordinal()];
		for (int slot = 0; slot < SLOTS; slot++) {
			worlds.set(slot, 0);
		}
		worlds.incrementAndGet(slot(reality.depth()));
		for (DecWorld world : descendants) {
			worlds.incrementAndGet(slot(world.depth()));
		}
	}

	/**
	 * Records the size of a closure at the level of the thread.
	 *
	 * @param given the statements the closure started from
	 * @param closed the statements of the closure
	 */
	void closureSize(int given, int closed) {
		int slot = LEVEL.get()[0];
		byLevel[Counter.SIZED.ordinal()].incrementAndGet(slot);
		byLevel[Counter.TRIPLES_IN.ordinal()].addAndGet(slot, given);
		byLevel[Counter.TRIPLES_OUT.ordinal()].addAndGet(slot, closed);
		byLevel[Counter.TRIPLES_MAX.ordinal()].accumulateAndGet(slot, closed, Math::max);
	}

	/**
	 * Records the runs that a closure needed to settle, at the level of the thread.
	 *
	 * @param runs the runs of the backend of that closure
	 */
	void settledAfter(int runs) {
		byLevel[Counter.MAX_RUNS.ordinal()].accumulateAndGet(LEVEL.get()[0], runs, Math::max);
	}

	/**
	 * Records the counterparts of the answers, once the index is built.
	 *
	 * @param depth the level of the first occurrence of a counterpart
	 * @param forms the occurrences that are that counterpart
	 */
	void counterpart(int depth, int forms) {
		byLevel[Counter.COUNTERPARTS.ordinal()].incrementAndGet(slot(depth));
		byLevel[Counter.COUNTERPART_FORMS.ordinal()].addAndGet(slot(depth), forms);
	}

	/**
	 * Counts a pair of worlds that the controls compare.
	 *
	 * @param depth the level of the worlds compared
	 * @param withContext whether one of the two is the context of the other
	 */
	void compared(int depth, boolean withContext) {
		byLevel[(withContext ? Counter.PAIRS_CONTEXT : Counter.PAIRS_SIBLINGS).ordinal()].incrementAndGet(slot(depth));
	}

	/**
	 * Counts a question of the memory of the pair verdicts ({@link PairMemo}): one call, and a hit or a computation.
	 *
	 * @param calls the counter of the calls
	 * @param hits the counter of the answers from the memory
	 * @param computed the counter of the computations
	 * @param depth the level of the worlds compared
	 * @param hit whether the memory answered
	 */
	void memo(Counter calls, Counter hits, Counter computed, int depth, boolean hit) {
		byLevel[calls.ordinal()].incrementAndGet(slot(depth));
		byLevel[(hit ? hits : computed).ordinal()].incrementAndGet(slot(depth));
	}

	/**
	 * Counts one event of a counter at a level.
	 *
	 * @param counter the counter
	 * @param depth the level of the worlds the event is about
	 */
	void count(Counter counter, int depth) {
		byLevel[counter.ordinal()].incrementAndGet(slot(depth));
	}

	/**
	 * Adds an amount to a counter that is not about a level (the slot of the work outside the visit of a world).
	 *
	 * @param counter the counter
	 * @param amount how much to add
	 */
	void addOutside(Counter counter, long amount) {
		byLevel[counter.ordinal()].addAndGet(OUTSIDE, amount);
	}

	/** Adds an amount to a counter that is not about a level, from the thread of the evaluation ({@link #addOutside}). */
	void addCounter(Counter counter, long amount) {
		addOutside(counter, amount);
	}

	/** Sets a counter that is not about a level to a value (the last one wins). */
	void setCounter(Counter counter, long value) {
		byLevel[counter.ordinal()].set(OUTSIDE, value);
	}

	/**
	 * What a counter says in all the levels together.
	 *
	 * @param counter the counter
	 * @return the sum of its slots
	 */
	long total(Counter counter) {
		long sum = 0;
		for (int slot = 0; slot < SLOTS; slot++) {
			sum += level(counter, slot);
		}
		return sum;
	}

	/**
	 * Counts the runs on the slices of a closure ({@link SliceMemo}), at the level of the world whose closure it is (the calling thread is the thread that evaluates it).
	 *
	 * @param closed the runs that were made
	 * @param reused the runs taken from the memory
	 * @param renamed the runs taken from the memory that were given blank nodes of their own
	 */
	void sliceRuns(long closed, long reused, long renamed) {
		int slot = LEVEL.get()[0];
		byLevel[Counter.SLICES_CLOSED.ordinal()].addAndGet(slot, closed);
		byLevel[Counter.SLICES_REUSED.ordinal()].addAndGet(slot, reused);
		byLevel[Counter.SLICES_RENAMED.ordinal()].addAndGet(slot, renamed);
	}

	/** Counts the closure of the content of a shared world made for its answer ({@link Counter#SHARED_CLOSURES}), at the level of the calling thread. */
	void sharedClosure() {
		byLevel[Counter.SHARED_CLOSURES.ordinal()].incrementAndGet(LEVEL.get()[0]);
	}

	/** Counts one closure of the backend that was computed. */
	void closure() {
		closures.incrementAndGet();
		byLevel[Counter.CLOSURES.ordinal()].incrementAndGet(LEVEL.get()[0]);
		Probe listener = probe;
		if (listener != null) {
			listener.closureDone();
		}
	}

	/** Counts one run of the backend on a graph to close it (a closure of the worlds is one run, or more than one when the backend is run to its fixed point). */
	void backendRun() {
		backendRuns.incrementAndGet();
		byLevel[Counter.BACKEND_RUNS.ordinal()].incrementAndGet(LEVEL.get()[0]);
	}

	/**
	 * Counts a pair of worlds of the OWL control whose union would be asked of the backend: both worlds are valid by themselves and the pair is not excluded by the content.
	 *
	 * @param depth the level of the worlds of the pair
	 * @param cut whether {@link PairCut} spared the backend the question
	 */
	void pair(int depth, boolean cut) {
		pairsToUnite.incrementAndGet();
		byLevel[Counter.PAIRS_TO_UNITE.ordinal()].incrementAndGet(slot(depth));
		if (cut) {
			pairsCut.incrementAndGet();
			byLevel[Counter.PAIRS_CUT.ordinal()].incrementAndGet(slot(depth));
		}
	}

	/** Counts one run of the backend on the union of two worlds (a union already asked for the same contents is not a run). */
	void unionRun() {
		unionRuns.incrementAndGet();
	}

	/** Counts unions of the backend that were made on other threads than the one of the evaluation ({@link OwlControl#uniteAhead}); they are runs of the backend too. */
	void unionsAhead(int count) {
		unionsAhead.addAndGet(count);
	}

	/** Counts one world whose fixed point started from the closure of a common part ({@link CommonSeed}). */
	void seed() {
		seeded.incrementAndGet();
	}

	/** @return the worlds whose fixed point was seeded with the closure of a common part (zero unless {@code dec.opt.seedCommon} is on) */
	int seeded() {
		return seeded.get();
	}

	private static LongAdder[] adders(int count) {
		LongAdder[] adders = new LongAdder[count];
		for (int i = 0; i < count; i++) {
			adders[i] = new LongAdder();
		}
		return adders;
	}

	/**
	 * Counts one identification of slices and the time it took; safe for the threads that identify at the same time (the sum is then of the threads, not of the clock).
	 *
	 * @param kind what was identified
	 * @param start what {@link #start} returned when it began
	 * @param excluded nanoseconds inside it that are not identification (the validations of the parts by themselves that the choice of the pieces asked of the backend), zero if none
	 */
	void identification(Identification kind, long start, long excluded) {
		identificationNanos[kind.ordinal()].add(System.nanoTime() - start - excluded);
		identifications[kind.ordinal()].increment();
	}

	/**
	 * Counts one validation by the backend of a kind and the time it took.
	 *
	 * @param kind what was validated
	 * @param start what {@link #start} returned when it began
	 */
	void validation(Validation kind, long start) {
		validationNanos[kind.ordinal()].add(System.nanoTime() - start);
		validations[kind.ordinal()].increment();
	}

	/**
	 * Counts what the cost gate of the cut validations chose ({@code SlicedValidation}).
	 *
	 * @param cut whether it chose the cut (false: the whole graph)
	 * @param probe whether it was a periodic probe of the path that the gate had not chosen
	 */
	void gate(boolean cut, boolean probe) {
		(cut ? gateCuts : gateWholes).incrementAndGet();
		if (probe) {
			gateProbes.incrementAndGet();
		}
	}

	/** Counts a piece whose validation was found in the memory of {@code SlicedValidation}. */
	void memoryHit() {
		memoryHits.incrementAndGet();
	}

	/** @return how many pieces were found validated already, by their statements */
	int memoryHits() {
		return memoryHits.get();
	}

	/** @return the time of an identification of slices in milliseconds, all together (the sum of the threads where they ran in parallel) */
	long identificationMillis(Identification kind) {
		return identificationNanos[kind.ordinal()].sum() / 1_000_000;
	}

	/** @return how many times the slices of that kind were identified */
	long identifications(Identification kind) {
		return identifications[kind.ordinal()].sum();
	}

	/** @return the time of the validations of a kind in milliseconds */
	long validationMillis(Validation kind) {
		return validationNanos[kind.ordinal()].sum() / 1_000_000;
	}

	/** @return how many validations of a kind were made */
	long validations(Validation kind) {
		return validations[kind.ordinal()].sum();
	}

	/** @return how many times the cost gate chose the cut */
	int gateCuts() {
		return gateCuts.get();
	}

	/** @return how many times the cost gate chose the whole graph */
	int gateWholes() {
		return gateWholes.get();
	}

	/** @return how many of the choices were probes of the path that was not the chosen one */
	int gateProbes() {
		return gateProbes.get();
	}

	/**
	 * Sets the listener of the closures of the backend, for a measurement.
	 *
	 * @param listener the listener, or null to switch it off (the default)
	 */
	static void probe(Probe listener) {
		probe = listener;
	}

	/** Counts one occurrence whose result the {@link ClosureMemo} gave back: its input was built no more and its closure run no more. */
	void reuse(int depth) {
		reused.incrementAndGet();
		byLevel[Counter.REUSED.ordinal()].incrementAndGet(slot(depth));
	}

	/**
	 * Records a pass of the discovery of worlds.
	 *
	 * @param occurrenceCount the occurrences of the tree of that pass, the reality and the union of the epistemic worlds included
	 */
	void pass(int occurrenceCount) {
		passes++;
		occurrences = occurrenceCount;
	}

	/**
	 * Says how many occurrences the tree has once the controls have run, which build the levels that were not built.
	 *
	 * @param occurrenceCount the occurrences of the tree, the reality and the union of the epistemic worlds included
	 */
	void occurrencesNow(int occurrenceCount) {
		occurrences = occurrenceCount;
	}

	/** Counts a pass whose tree of worlds was the tree of the evaluation before, copied, not built ({@link WorldRegistry#reuse}). */
	void treeReused() {
		treeReused++;
	}

	/** @return the passes whose tree of worlds was copied from the evaluation before: 1 after an update that no citation, declaration or reification was touched by */
	int treesReused() {
		return treeReused;
	}

	/** @return the visits of a world by the permeation, in every pass */
	int visits() {
		return visits.get();
	}

	/** @return the closures of the backend that were computed, in every pass */
	int closures() {
		return closures.get();
	}

	/** @return the runs of the backend that closed a graph of a world, in every pass: as many as the closures when the backend is run once, as Jena */
	int backendRuns() {
		return backendRuns.get();
	}

	/** @return the pairs of worlds that reached the question about their union, with or without the cut ({@link #pair}) */
	int pairsToUnite() {
		return pairsToUnite.get();
	}

	/** @return the pairs among them that {@link PairCut} spared the question */
	int pairsCut() {
		return pairsCut.get();
	}

	/** @return the runs of the backend on the union of two worlds, in the controls */
	int unionRuns() {
		return unionRuns.get();
	}

	/** @return the runs of the backend on a union that were made on other threads (zero unless {@code dec.opt.parallelUnions} is on) */
	int unionsAhead() {
		return unionsAhead.get();
	}

	/** @return the visits that took the result of the occurrence from the memo */
	int reused() {
		return reused.get();
	}

	/** @return the passes of the discovery of worlds, at least one for a dataset that is not empty */
	int passes() {
		return passes;
	}

	/** @return the occurrences of the last pass */
	int occurrences() {
		return occurrences;
	}

	/**
	 * The time of a phase.
	 *
	 * @param phase the phase
	 * @return milliseconds, all passes together (the tree without the circles, which are measured apart)
	 */
	long millis(Phase phase) {
		long taken = phase == Phase.TREE ? nanos[Phase.TREE.ordinal()] - nanos[Phase.CIRCLES.ordinal()] : nanos[phase.ordinal()];
		return taken / 1_000_000;
	}

	/** @return the time of the whole evaluation in milliseconds */
	long totalMillis() {
		return totalNanos / 1_000_000;
	}

	@Override
	public String toString() {
		StringBuilder text = new StringBuilder("total ").append(totalMillis()).append(" ms");
		for (Phase phase : Phase.values()) {
			text.append(", ").append(phase.name().toLowerCase()).append(' ').append(millis(phase));
		}
		return text.append("; ").append(passes).append(" passes, ").append(occurrences).append(" occurrences, ").append(visits()).append(" visits, ")
			.append(closures()).append(" closures, ").append(reused()).append(" reused").append(treeReused > 0 ? ", tree reused" : "").toString();
	}
}
