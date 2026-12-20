/*
 * SPDX-License-Identifier: MIT
 * EvaluationCache.java - the cache of the evaluation and the per-thread state of the reads of a DecDataset.
 */
package org.w3id.conjectures;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import java.util.function.Supplier;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.query.TxnType;
import org.apache.jena.riot.system.PrefixMapFactory;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * Decides which {@link Evaluation} answers each read of a {@link DecDataset}, and when it must be made again.
 *
 * <p>The evaluation is a function of the declared data, so the cache has to know which state of the store each
 * evaluation was made for. A state is identified by two counters of commits, started and finished (a write
 * transaction or a write outside a transaction is a commit): they are equal when no commit is in progress, and a
 * state is the number of commits started while no other was in progress. A read that finds the same, steady stamp
 * before and inside its read transaction knows its snapshot is exactly that state. The rules, which are those of the
 * concurrency and isolation invariants (CONC, ISO, REG05), are in {@link #current()}.
 *
 * <p>State: the two counters; the shared evaluation with the version it was made for; the lock that serialises its
 * construction; and, per thread, the stamps read around the opening of the transaction, the evaluation a read
 * transaction holds and the private evaluation of a write transaction's uncommitted data. Nothing static. Owned by
 * {@link DecDataset}, which tells it when a transaction begins, commits, aborts or ends, and when the declared data
 * changes; the store and the way to evaluate a snapshot are given at construction.
 */
final class EvaluationCache {
	/**
	 * An evaluation and the version of the committed store it was made at.
	 *
	 * @param version the number of commits started when the evaluation was made, in a moment with none in progress
	 * @param evaluation the evaluation of exactly that state
	 */
	private record Cached(long version, Evaluation evaluation) {
	}

	/**
	 * How many commits have started and how many have finished. They are equal when no commit is in progress; a
	 * state of the store is identified by the number of commits started while no other was in progress.
	 *
	 * @param started commits started
	 * @param finished commits finished
	 */
	private record Stamp(long started, long finished) {
		/** @return whether no commit was in progress */
		boolean steady() {
			return started == finished;
		}
	}

	/**
	 * The declared data copied out of the store, with the stamp read inside the same transaction, after it began.
	 *
	 * @param snapshot the declared data
	 * @param after the stamp read once the reading transaction was open
	 */
	private record Read(Evaluation.Snapshot snapshot, Stamp after) {
	}

	private final DatasetGraph store;
	private final BiFunction<Evaluation.Snapshot, Deadline, Evaluation> evaluator;
	/** The time cap of a request in milliseconds ({@code dec:queryTimeout}); zero or less means no cap. */
	private final long timeoutMillis;
	private final AtomicLong started = new AtomicLong();
	private final AtomicLong finished = new AtomicLong();
	/** Serialises the construction of the shared evaluation, so concurrent readers do not evaluate twice. */
	private final Object evaluationLock = new Object();
	/** The evaluation shared by every reader, valid while the store is in the state it was made for. */
	private volatile Cached shared;
	/** Per thread: the stamp read just before and just after the current transaction began (null if it did not begin here). */
	private final ThreadLocal<Stamp[]> transactionStamps = new ThreadLocal<>();
	/** Per thread: the instant (nanoTime) the current transaction began, which is where the time cap of its request starts. */
	private final ThreadLocal<Long> requestStart = new ThreadLocal<>();
	/** Per thread: the evaluation a read transaction holds for its whole duration. */
	private final ThreadLocal<Evaluation> readerEvaluation = new ThreadLocal<>();
	/** Per thread: the evaluation of the uncommitted data of the current write transaction; never shared. */
	private final ThreadLocal<Evaluation> writerEvaluation = new ThreadLocal<>();

	/**
	 * Creates the cache of a store.
	 *
	 * @param store the declared data
	 * @param evaluator how a snapshot of the declared data is evaluated, within a deadline
	 * @param timeoutMillis the time cap of a request ({@code dec:queryTimeout}), zero or less for none
	 */
	EvaluationCache(DatasetGraph store, BiFunction<Evaluation.Snapshot, Deadline, Evaluation> evaluator, long timeoutMillis) {
		this.store = store;
		this.evaluator = evaluator;
		this.timeoutMillis = timeoutMillis;
	}

	/**
	 * The time cap of the request the current thread is serving: it started when the thread's transaction began, or starts
	 * now for a read outside any transaction.
	 *
	 * @return the deadline, which never expires without {@code dec:queryTimeout}
	 */
	Deadline deadline() {
		Long began = store.isInTransaction() ? requestStart.get() : null;
		return Deadline.of(timeoutMillis, began != null ? began : System.nanoTime());
	}

	/**
	 * Checks that the request of the current thread has not run out of time; the reads of the answers call it, so a query
	 * that goes on after its cap stops at its next read of the data.
	 *
	 * @throws Deadline.Expired if the cap of the request was exceeded
	 */
	void checkDeadline() {
		if (timeoutMillis > 0 && store.isInTransaction()) {
			deadline().check();
		}
	}

	/**
	 * Copies the declared data out of the store, in the caller's transaction or in a read transaction of its own.
	 *
	 * @return the declared reality and named graphs
	 */
	Evaluation.Snapshot declared() {
		return readOwnSnapshot().snapshot();
	}

	/**
	 * Copies the declared data out of the store, in the caller's transaction or in a read transaction of its own, and
	 * reads the stamp once that transaction is open, so the caller knows whether a commit overlapped it.
	 *
	 * @return the declared data and the stamp read inside the transaction
	 */
	private Read readOwnSnapshot() {
		Supplier<Read> read = () -> {
			Stamp after = stamp();
			Graph reality = GraphFactory.createDefaultGraph();
			store.getDefaultGraph().find().forEachRemaining(reality::add);
			Map<Node, Graph> named = new LinkedHashMap<>();
			Iterator<Node> names = store.listGraphNodes();
			while (names.hasNext()) {
				Node name = names.next();
				Graph content = GraphFactory.createDefaultGraph();
				store.getGraph(name).find().forEachRemaining(content::add);
				if (!content.isEmpty()) {
					named.put(name, content);
				}
			}
			return new Read(new Evaluation.Snapshot(reality, named, PrefixMapFactory.create(store.prefixes())), after);
		};
		return store.isInTransaction() ? read.get() : store.calc(TxnType.READ, read);
	}

	/** Reads the commit counters; finished first, so a commit that starts in between makes the stamp unsteady, never wrongly steady. */
	private Stamp stamp() {
		long done = finished.get();
		return new Stamp(started.get(), done);
	}

	/**
	 * The evaluation to answer the current thread's reads with.
	 *
	 * <p>A thread inside a write transaction gets a private evaluation of its own uncommitted data (a
	 * {@code DELETE WHERE} must see what the same update inserted earlier), rebuilt after each of its writes and
	 * dropped at commit, abort or end; no other thread ever sees it.
	 *
	 * <p>A thread inside a read transaction keeps one evaluation for the whole transaction, so two reads in it give
	 * the same answers, and that evaluation is consistent with the transaction's own snapshot. It is the shared one only
	 * when that is certain: the stamp of the commits read before and after the transaction began is the same and
	 * no commit was in progress, so the snapshot is exactly the state the shared evaluation was made for. Otherwise
	 * (a commit overlapped the opening) the evaluation is made from the transaction's own snapshot and not shared.
	 *
	 * <p>A thread outside a transaction reads the latest committed state, with the shared evaluation when no commit
	 * is in progress and the store is in the state it was made for, else with an evaluation of its own read. An
	 * evaluation is published for the others only when the same unchanged, steady stamp was read before and inside
	 * its read transaction, which makes it the exact evaluation of one committed state; one older than the cached
	 * one is never published.
	 *
	 * @return the evaluation of the data visible to the current thread
	 */
	Evaluation current() {
		boolean inTransaction = store.isInTransaction();
		if (inTransaction && store.transactionMode() == ReadWrite.WRITE) {
			Evaluation own = writerEvaluation.get();
			if (own == null) {
				own = evaluator.apply(readOwnSnapshot().snapshot(), deadline());
				writerEvaluation.set(own);
			}
			return own;
		}
		if (inTransaction) {
			Evaluation held = readerEvaluation.get();
			if (held != null) {
				return held;
			}
		}
		Stamp[] begun = inTransaction ? transactionStamps.get() : null;
		Stamp known = inTransaction ? (begun != null && begun[0].equals(begun[1]) ? begun[0] : null) : stamp();
		Evaluation hit = cached(known);
		if (hit != null) {
			return remember(hit);
		}
		synchronized (evaluationLock) {
			hit = cached(known);
			if (hit != null) {
				return remember(hit);
			}
			Stamp before = inTransaction ? (begun != null ? begun[0] : null) : stamp();
			Read read = readOwnSnapshot();
			Stamp after = inTransaction ? (begun != null ? begun[1] : null) : read.after();
			Evaluation fresh = evaluator.apply(read.snapshot(), deadline());
			if (before != null && before.steady() && before.equals(after)) {
				Cached current = shared;
				if (current == null || before.started() > current.version()) {
					shared = new Cached(before.started(), fresh);
				}
			}
			return remember(fresh);
		}
	}

	/** The shared evaluation if it was made for exactly the state the stamp identifies, else null. */
	private Evaluation cached(Stamp stamp) {
		Cached current = shared;
		return stamp != null && stamp.steady() && current != null && current.version() == stamp.started() ? current.evaluation() : null;
	}

	/** Makes a read transaction keep the evaluation it was given; outside a transaction nothing is kept. */
	private Evaluation remember(Evaluation evaluation) {
		if (store.isInTransaction()) {
			readerEvaluation.set(evaluation);
		}
		return evaluation;
	}

	/**
	 * Runs a change of the declared data. Inside a transaction only the current thread sees the change until commit,
	 * so only its own evaluations are dropped. Outside a transaction the change is visible to everyone as soon as the
	 * store applies it, so it counts as a commit: started before, finished after, which makes any reader that overlaps
	 * it see an unsteady stamp.
	 *
	 * @param change the change to apply to the store
	 */
	void change(Runnable change) {
		if (store.isInTransaction()) {
			change.run();
			writerEvaluation.remove();
			readerEvaluation.remove();
		} else {
			started.incrementAndGet();
			try {
				change.run();
			} finally {
				finished.incrementAndGet();
			}
		}
	}

	/**
	 * Opens a transaction of the store and records the stamp read just before and just after, which is what
	 * {@link #current()} uses to know whether a commit overlapped the opening: equal and steady means none did, so
	 * the snapshot of the transaction is exactly the state that stamp identifies.
	 *
	 * @param open opens the transaction in the store
	 */
	void begin(Runnable open) {
		Stamp before = stamp();
		open.run();
		requestStart.set(System.nanoTime());
		transactionStamps.set(new Stamp[] { before, stamp() });
	}

	/**
	 * Commits the current transaction of the store. A write transaction counts as a commit: started before the store
	 * commits, finished after, whatever the outcome.
	 *
	 * @param commit commits the transaction in the store
	 */
	void commit(Runnable commit) {
		boolean wrote = store.transactionMode() == ReadWrite.WRITE;
		if (wrote) {
			started.incrementAndGet();
		}
		try {
			commit.run();
		} finally {
			if (wrote) {
				finished.incrementAndGet();
			}
			forgetTransaction();
		}
	}

	/** Drops the per-thread state of the transaction that just finished (aborted, ended or committed). */
	void forgetTransaction() {
		writerEvaluation.remove();
		readerEvaluation.remove();
		transactionStamps.remove();
		requestStart.remove();
	}
}
