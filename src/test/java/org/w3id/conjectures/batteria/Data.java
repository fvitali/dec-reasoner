/*
 * SPDX-License-Identifier: MIT
 * Data.java - vocabulary shared by the battery cases: the abbreviations p, q, t and the governing-predicate declarations.
 */
package org.w3id.conjectures.batteria;

/** Constants of the plan's notation as concrete triples. */
final class Data {
	/** {@code p} of the plan: {@code :item :p :v}. */
	static final String P = ":item :p :v";
	/** {@code q} of the plan. */
	static final String Q = ":item :q :v";
	/** {@code t} of the plan. */
	static final String T = ":item :t :v";

	/** The four governing predicates, made available where a case needs them (cf. D07: never assumed to permeate). */
	static final String GOV = """
		:believes a dec:doxasticPredicate .
		:knows a dec:epistemicPredicate .
		:supposes a dec:conjecturalPredicate .
		:quotes a dec:verbatimPredicate .
		""";

	/** Counterparts switched on (CP=on), as in fixture F3. */
	static final String CP = "[] dec:useCounterparts true .\n";

	/** Static holder, not instantiable. */
	private Data() {
	}

	/**
	 * The triples of fixture F2 (two-step subPropertyOf), as bare triples that can be placed in any graph body.
	 *
	 * @return the resulting text
	 */
	static String f2() {
		StringBuilder triples = new StringBuilder();
		for (String line : Fixtures.readFixture("F2.ttl").split("\n")) {
			if (!line.isBlank() && !line.startsWith("#") && !line.startsWith("@prefix")) {
				triples.append(line).append('\n');
			}
		}
		return triples.toString();
	}

	/**
	 * A named graph block {@code name { body }} of a TriG text.
	 *
	 * @param name the name
	 * @param lines the lines of the world body
	 * @return the resulting text
	 */
	static String world(String name, String... lines) {
		return name + " {\n" + String.join("\n", lines) + "\n}\n";
	}

	/**
	 * Ends a triple text with a period and a newline.
	 *
	 * @param triple the triple text, e.g. {@code :item :p :v}
	 * @return the resulting text
	 */
	static String t(String triple) {
		return triple + " .\n";
	}
}
