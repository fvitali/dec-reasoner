/*
 * SPDX-License-Identifier: MIT
 * CaseKey.java - a parameter that names its own case and profile, for tests generated from a catalog.
 */
package org.w3id.conjectures.batteria;

/** Lets {@link ExpectedOutcome} classify a generated execution under the key {@code code()/profile()} of attesi.tsv. */
interface CaseKey {
	/**
	 * The case code, the first part of the attesi.tsv key.
	 *
	 * @return the code
	 */
	String code();

	/**
	 * The profile name, the second part of the attesi.tsv key.
	 *
	 * @return the profile
	 */
	String profile();
}
