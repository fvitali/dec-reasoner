/*
 * SPDX-License-Identifier: MIT
 * Contents.java - comparisons of the contents that worlds hand on, made once per pair of graphs.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;

import org.apache.jena.graph.Graph;

/**
 * What a world hands on is a graph that nobody writes after the world is computed, and the same graph is handed to many receivers (the reality's
 * to every occurrence of the tree). To know whether an occurrence would be computed from the input it was computed from, the evaluation compares the
 * graphs its donors hand on with the ones of the last time, and without a memory it would read the same two graphs again for every one of the tens
 * of thousands of occurrences that receive them. {@link Comparisons} remembers the answer for a pair of graphs, which cannot change since
 * the graphs are never written, and does not read a {@link UnionGraph} as a whole: it compares its layers one by one.
 *
 * <p>State: none for the functions; a {@link Comparisons} holds the answers of one evaluation and is used by the thread that evaluates. Used by
 * {@link Permeation} and {@link ClosureMemo}.
 */
final class Contents {
	/** Not instantiable: the class only holds functions and a nested class. */
	private Contents() {
	}

	/**
	 * Whether a graph holds every statement of another one.
	 *
	 * @param whole the graph that should hold them
	 * @param part the graph whose statements are looked for
	 * @return true if every statement of {@code part} is in {@code whole}
	 */
	static boolean containsAll(Graph whole, Graph part) {
		if (whole == part) {
			return true;
		}
		List<Graph> held = UnionGraph.layersOf(whole);
		for (Graph layer : UnionGraph.layersOf(part)) {
			if (isOneOf(layer, held)) {
				continue;
			}
			var triples = layer.find();
			try {
				while (triples.hasNext()) {
					if (!whole.contains(triples.next())) {
						return false;
					}
				}
			} finally {
				triples.close();
			}
		}
		return true;
	}

	private static boolean isOneOf(Graph layer, List<Graph> layers) {
		for (Graph held : layers) {
			if (held == layer) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether two graphs hold the same statements.
	 *
	 * @param a a graph, or null
	 * @param b a graph, or null
	 * @return true if both are null or both hold the same statements
	 */
	static boolean same(Graph a, Graph b) {
		if (a == b) {
			return true;
		}
		return a != null && b != null && a.size() == b.size() && containsAll(a, b);
	}

	/** The answers to {@link #same} that one evaluation has already given, by the two graphs as objects. */
	static final class Comparisons implements BiPredicate<Graph, Graph> {
		/** The layers that differ between two unions are read to compare them only if they are not more than this many statements together. */
		private static final int MAX_DIFFERENT_STATEMENTS = 2000;

		private final Map<Graph, Map<Graph, Boolean>> known = new IdentityHashMap<>();

		@Override
		public boolean test(Graph a, Graph b) {
			if (a == b) {
				return true;
			}
			if (a == null || b == null) {
				return false;
			}
			return known.computeIfAbsent(a, k -> new IdentityHashMap<>()).computeIfAbsent(b, k -> a instanceof UnionGraph || b instanceof UnionGraph ? sameUnions(a, b) : same(a, b));
		}

		/**
		 * Whether two worlds hold the same: a union is not read as a whole (that costs every statement times every layer). The layers that the two
		 * have in common (the same graph or one with the same statements) are left out, and what is left of each is looked up in the other: if it
		 * is all there, the two are the same, as when a world derived a statement that it is now given. If what is left is too much to read, they are
		 * taken as different, and the worlds are computed again, which gives the same answer.
		 */
		private boolean sameUnions(Graph a, Graph b) {
			List<Graph> onlyMine = new ArrayList<>(UnionGraph.layersOf(a));
			List<Graph> onlyTheirs = new ArrayList<>(UnionGraph.layersOf(b));
			for (int i = onlyMine.size() - 1; i >= 0; i--) {
				Graph mine = onlyMine.get(i);
				for (int j = 0; j < onlyTheirs.size(); j++) {
					if (test(mine, onlyTheirs.get(j))) {
						onlyMine.remove(i);
						onlyTheirs.remove(j);
						break;
					}
				}
			}
			long size = 0;
			for (Graph layer : onlyMine) {
				size += layer.size();
			}
			for (Graph layer : onlyTheirs) {
				size += layer.size();
			}
			return size <= MAX_DIFFERENT_STATEMENTS && onlyMine.stream().allMatch(layer -> containsAll(b, layer))
				&& onlyTheirs.stream().allMatch(layer -> containsAll(a, layer));
		}
	}
}
