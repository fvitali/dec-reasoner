/*
 * SPDX-License-Identifier: MIT
 * Deadline.java - the time cap of a request ({@code dec:queryTimeout}), checked along the evaluation.
 */
package org.w3id.conjectures;

import org.apache.jena.query.QueryCancelledException;

/**
 * The instant by which a request must be answered, the cap {@code dec:queryTimeout} gives. The evaluation (registry,
 * permeation with the inference, controls, SHACL, assembly of the answers) calls {@link #check()} between its steps,
 * so a request that runs out of time ends with a {@link Expired} before the evaluation is published: nothing partial
 * reaches the cache (the evaluation is a pure function of a copy of the declared data, and an exception leaves the store
 * and the cache as they were). The check is cooperative, and a single closure of the reasoner on one world cannot be
 * interrupted: so {@link DecDataset} also makes the request stop waiting at the cap ({@link #remainingNanos()}), and the
 * evaluation it abandons ends at its next check, discarding what it computed.
 *
 * <p>State: the instant, immutable. {@link #NONE} never expires (no {@code dec:queryTimeout}).
 */
final class Deadline {
	/** The absence of a cap. */
	static final Deadline NONE = new Deadline(0, 0);

	/**
	 * The error of a request that ran out of time. It is a {@link QueryCancelledException}, which Fuseki answers with
	 * 503 "Query timed out"; the message tells the cap that was exceeded, for the log and for the Java callers.
	 */
	static final class Expired extends QueryCancelledException {
		private static final long serialVersionUID = 1L;
		private final String message;

		Expired(long millis) {
			this.message = "the request exceeded dec:queryTimeout (" + millis + " ms) and was stopped; nothing was stored or cached by it";
		}

		@Override
		public String getMessage() {
			return message;
		}
	}

	private final long millis;
	private final long limitNanos;

	private Deadline(long millis, long limitNanos) {
		this.millis = millis;
		this.limitNanos = limitNanos;
	}

	/**
	 * A cap that starts at a given instant.
	 *
	 * @param millis the cap in milliseconds; zero or negative means no cap
	 * @param startNanos the {@link System#nanoTime()} at which the request began
	 * @return the deadline
	 */
	static Deadline of(long millis, long startNanos) {
		return millis <= 0 ? NONE : new Deadline(millis, startNanos + millis * 1_000_000L);
	}

	/**
	 * Stops the request if its time is over, or if the thread that works for it was interrupted because the request
	 * stopped waiting (see {@link DecDataset}: the evaluation of a capped request runs in a thread of its own).
	 *
	 * @throws Expired when the cap was exceeded
	 */
	void check() {
		Diagnostics.tick();
		if (this != NONE && (System.nanoTime() - limitNanos > 0 || Thread.currentThread().isInterrupted())) {
			throw new Expired(millis);
		}
	}

	/**
	 * The time left.
	 *
	 * @return the nanoseconds until the cap, zero or negative when it is over; meaningless for {@link #NONE}
	 */
	long remainingNanos() {
		return limitNanos - System.nanoTime();
	}

	/**
	 * Tells whether there is a cap.
	 *
	 * @return false for {@link #NONE}
	 */
	boolean isCapped() {
		return this != NONE;
	}

	/**
	 * The error to raise when the request stopped waiting.
	 *
	 * @return an {@link Expired} for this cap
	 */
	Expired expired() {
		return new Expired(millis);
	}
}
