/*
 * SPDX-License-Identifier: MIT
 * SharedInput.java - the input of an occurrence of a world as the occurrences of one evaluation compare it.
 */
package org.w3id.conjectures;

import java.util.List;

import org.apache.jena.graph.Graph;

/**
 * The input of an occurrence as the occurrences of one evaluation compare it: the declared statements of its graph by reference (a graph of
 * the data is one object whatever the number of contexts it is cited in), what each donor handed on by reference or by content. Two occurrences
 * with an equal input get the same result, so {@link Permeation} computes it once.
 *
 * <p>Place in the model: the key of the results {@link Permeation} computed in the evaluation. Immutable; the hash is the one of the graphs it holds.
 */
final class SharedInput {
	private final boolean inferred;
	private final Graph base;
	private final List<Graph> given;
	private final Contents.Comparisons same;
	private final int hash;

	/**
	 * Creates the input of an occurrence.
	 *
	 * @param inferred whether the backend closes the world
	 * @param base the declared statements of the graph of the occurrence
	 * @param given what each donor handed on, null for a donor not computed
	 * @param same the comparisons of the evaluation
	 */
	SharedInput(boolean inferred, Graph base, List<Graph> given, Contents.Comparisons same) {
		this.same = same;
		this.inferred = inferred;
		this.base = base;
		this.given = given;
		int h = System.identityHashCode(base) * 31 + (inferred ? 1 : 0);
		for (Graph handed : given) {
			h = h * 31 + (handed == null ? -1 : UnionGraph.fingerprint(handed));
		}
		this.hash = h;
	}

	@Override
	public int hashCode() {
		return hash;
	}

	@Override
	public boolean equals(Object other) {
		if (!(other instanceof SharedInput that) || inferred != that.inferred || base != that.base || given.size() != that.given.size()) {
			return false;
		}
		for (int i = 0; i < given.size(); i++) {
			if (!same.test(given.get(i), that.given.get(i))) {
				return false;
			}
		}
		return true;
	}
}
