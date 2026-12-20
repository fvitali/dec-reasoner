/*
 * SPDX-License-Identifier: MIT
 * CappedEvaluator.java - runs an evaluation of the declared data, in another thread when the request has a time cap.
 */
package org.w3id.conjectures;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Makes the time cap of a request ({@code dec:queryTimeout}) hold over the evaluation. The closure of a reasoner on one world
 * cannot be interrupted, so a capped request waits for its evaluation in another thread and stops waiting at the cap; the
 * abandoned evaluation ends at its next {@link Deadline} check and is discarded. A request with no cap evaluates in its own thread.
 *
 * <p>Place in the model: owned by {@link DecDataset}, which calls it from the function it gives the {@link EvaluationCache}; closed with the dataset.
 * State: the threads that evaluate, daemons created when needed and gone when idle.
 */
final class CappedEvaluator implements AutoCloseable {
	private static final DecLog log = DecLog.of(DecLog.DATASET);

	private final ExecutorService evaluators = Executors.newCachedThreadPool(task -> {
		Thread thread = new Thread(task, "dec-evaluation");
		thread.setDaemon(true);
		return thread;
	});

	/**
	 * Runs an evaluation within the cap of the request that asked for it.
	 *
	 * @param evaluation the evaluation of a snapshot, which checks the deadline as it goes
	 * @param deadline the time cap of the request
	 * @return the evaluation
	 * @throws Deadline.Expired if the request ran out of time: nothing is returned, so nothing reaches the cache
	 */
	Evaluation run(Supplier<Evaluation> evaluation, Deadline deadline) {
		try {
			if (!deadline.isCapped()) {
				return evaluation.get();
			}
			Future<Evaluation> running = evaluators.submit(evaluation::get);
			try {
				return running.get(Math.max(deadline.remainingNanos(), 0), TimeUnit.NANOSECONDS);
			} catch (TimeoutException late) {
				running.cancel(true);
				throw deadline.expired();
			} catch (ExecutionException failed) {
				if (failed.getCause() instanceof RuntimeException error) {
					throw error;
				}
				if (failed.getCause() instanceof Error error) {
					throw error;
				}
				throw new IllegalStateException(failed.getCause());
			} catch (InterruptedException interrupted) {
				running.cancel(true);
				Thread.currentThread().interrupt();
				throw deadline.expired();
			}
		} catch (Deadline.Expired expired) {
			log.warn(expired.getMessage());
			throw expired;
		}
	}

	/** Stops the threads that evaluate. */
	@Override
	public void close() {
		evaluators.shutdownNow();
	}
}
