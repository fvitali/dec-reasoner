/*
 * SPDX-License-Identifier: MIT
 * SlicedValidationWatch.java - lets a test in another package see how many validations were cut.
 */
package org.w3id.conjectures;

import java.util.concurrent.atomic.AtomicInteger;

/** Test support: counts the validations that {@link SlicedValidation} cut in pieces and the ones it validated whole again after a piece that was not valid. */
public final class SlicedValidationWatch {
	private static final AtomicInteger CUT = new AtomicInteger();
	private static final AtomicInteger CONFIRMED = new AtomicInteger();
	private static final java.util.Set<String> DECLINED = java.util.concurrent.ConcurrentHashMap.newKeySet();

	private SlicedValidationWatch() {
	}

	/** Starts counting from zero. */
	public static void start() {
		CUT.set(0);
		CONFIRMED.set(0);
		DECLINED.clear();
		SlicedValidation.declined = DECLINED::add;
		SlicedValidation.observer = what -> (what.contains("whole graph") ? CONFIRMED : CUT).incrementAndGet();
	}

	/** Stops counting. */
	public static void stop() {
		SlicedValidation.observer = null;
		SlicedValidation.declined = null;
	}

	/** @return why the validations that were not cut were not */
	public static java.util.Set<String> declined() {
		return DECLINED;
	}

	/** @return how many validations were cut in pieces and had every piece valid */
	public static int cut() {
		return CUT.get();
	}

	/** @return how many validations had a piece that was not valid and were validated whole */
	public static int confirmed() {
		return CONFIRMED.get();
	}
}
