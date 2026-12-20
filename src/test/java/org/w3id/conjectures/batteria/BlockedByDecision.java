/*
 * SPDX-License-Identifier: MIT
 * BlockedByDecision.java - raised at the step of a case whose oracle depends on an open decision (D01-D07).
 */
package org.w3id.conjectures.batteria;

/**
 * Cases tied to an open decision of Indirizzo_implementazione_DEC.md, section 6, must not choose the
 * behavior: they run up to the step that depends on the decision, then raise this error.
 */
public class BlockedByDecision extends AssertionError {
	/** Serialization version. */
	private static final long serialVersionUID = 1L;

	/**
	 * Creates the error.
	 *
	 * @param decision the open decision, {@code D01} to {@code D07}
	 * @param what what the case cannot decide without it
	 */
	public BlockedByDecision(String decision, String what) {
		super("BLOCKED_BY_DECISION " + decision + ": " + what);
	}
}
