/*
 * SPDX-License-Identifier: MIT
 * NotObservable.java - raised when the reasoner under test has no public form for an observation the plan needs.
 */
package org.w3id.conjectures.batteria;

/**
 * The plan's oracles use observations (world occurrences, supports, negative commitments, backend calls...)
 * that the reasoner does not yet expose through the dataset or SPARQL. The harness raises this error instead
 * of guessing an answer: the case fails, and the failure is listed as "not realized".
 */
public class NotObservable extends AssertionError {
	/** Serialization version. */
	private static final long serialVersionUID = 1L;

	/**
	 * Creates the error.
	 *
	 * @param observation the observation the plan needs, e.g. {@code COUNT_W}
	 * @param why why the public interface cannot give it
	 */
	public NotObservable(String observation, String why) {
		super("NOT_OBSERVABLE " + observation + ": " + why);
	}
}
