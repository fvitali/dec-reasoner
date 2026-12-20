/*
 * SPDX-License-Identifier: MIT
 * BaseReasonerOutcome.java - the gate of the cases run with each base reasoner, against ragionatori-attesi.tsv.
 */
package org.w3id.conjectures.batteria;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The gate of {@link ExpectedOutcome} with its own table of expected failures, one per case and reasoner, its own outcomes in
 * {@code target/batteria/ragionatori-esiti.tsv} and its own logs in {@code target/batteria/ragionatori-log/}. The record mode
 * is {@code -Dragionatori.record=true}.
 * The table is {@code ragionatori-attesi.tsv}: code, reasoner ({@code -} for a case without reasoner parameter), reason
 * ({@code limite-del-ragionatore}, {@code difetto-noto} or {@code non-realizzato}), note.
 */
public final class BaseReasonerOutcome extends ExpectedOutcome {
	/** One row of ragionatori-attesi.tsv. */
	record Expected(String code, String reasoner, String reason, String note) {
	}

	/** The expected failures, by {@code code/reasoner}. */
	private static final Map<String, Expected> EXPECTED = readExpected();

	/** The gate of the cases with each base reasoner. */
	public BaseReasonerOutcome() {
		super(new Gate(Path.of("target", "batteria", "ragionatori-esiti.tsv"), "ragionatori-log", "ragionatori.record",
			"ragionatori-attesi.tsv", key -> EXPECTED.containsKey(key) ? EXPECTED.get(key).reason() : null, BaseReasoner.class, false));
	}

	/**
	 * The expected failures, keyed by {@code code/reasoner}.
	 *
	 * @return the resulting map
	 */
	static Map<String, Expected> expected() {
		return EXPECTED;
	}

	/**
	 * Reads ragionatori-attesi.tsv.
	 *
	 * @return the resulting map
	 */
	private static Map<String, Expected> readExpected() {
		Map<String, Expected> table = new LinkedHashMap<>();
		for (String[] f : Manifest.table("/batteria/ragionatori-attesi.tsv")) {
			table.put(f[0] + "/" + f[1], new Expected(f[0], f[1], f[2], f.length > 3 ? f[3] : ""));
		}
		return table;
	}
}
