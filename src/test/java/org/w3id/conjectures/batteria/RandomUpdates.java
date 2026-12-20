/*
 * SPDX-License-Identifier: MIT
 * RandomUpdates.java - pseudo-random sequences of updates over the pieces of a RandomDatasets dataset, for the differential test of the incremental evaluation.
 */
package org.w3id.conjectures.batteria;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import org.w3id.conjectures.batteria.RandomDatasets.Dataset;
import org.w3id.conjectures.batteria.RandomDatasets.Piece;

/**
 * The same seed always gives the same sequence. A sequence starts from a subset of the pieces of a dataset and goes on with 1 to 12 operations,
 * each of which adds pieces, removes pieces, removes and puts back the same piece in one update (the delta is nothing), drops a graph, clears the
 * default graph, writes inside a transaction that is aborted, or writes twice and reads once (two commits become one delta). Pieces of any kind
 * are mixed: the generator does not know which ones are citations, identity constructs or declarations, and does not need to.
 */
final class RandomUpdates {
	/** What an operation does. */
	enum Kind {
		/** Adds one or two pieces that are not there. */
		ADD,
		/** Removes one or two pieces that are there. */
		REMOVE,
		/** Removes a piece and puts it back, in the same update. */
		REMOVE_AND_ADD,
		/** {@code DROP GRAPH} of a graph of the dataset. */
		DROP_GRAPH,
		/** {@code CLEAR DEFAULT}. */
		CLEAR_DEFAULT,
		/** Writes inside a transaction that is aborted, so nothing changes. */
		ABORTED_WRITE
	}

	/**
	 * One step of a sequence.
	 *
	 * @param kind what it does
	 * @param pieces the pieces it adds, removes or puts back (empty for a graph operation)
	 * @param graph the graph it drops, or null
	 * @param readAfter whether the answers are read (and compared) after it: when not, the next operation fuses with it
	 */
	record Operation(Kind kind, List<Piece> pieces, String graph, boolean readAfter) {
		@Override
		public String toString() {
			return kind + (graph != null ? " " + graph : "") + (pieces.isEmpty() ? "" : " " + pieces.stream().map(Piece::trig).map(String::strip).toList()) + (readAfter ? "" : " (no read)");
		}
	}

	/**
	 * A sequence.
	 *
	 * @param start the pieces loaded at the beginning
	 * @param operations the operations that follow
	 */
	record Sequence(List<Piece> start, List<Operation> operations) {
	}

	/** Static holder, not instantiable. */
	private RandomUpdates() {
	}

	/**
	 * The sequence of a seed over a dataset.
	 *
	 * @param seed the seed
	 * @param data the dataset whose pieces the operations use
	 * @return the sequence
	 */
	static Sequence of(long seed, Dataset data) {
		Random random = new Random(seed * 7919 + 13);
		List<Piece> all = data.pieces;
		Set<Piece> present = new LinkedHashSet<>();
		for (Piece piece : all) {
			if (random.nextInt(10) < 7) {
				present.add(piece);
			}
		}
		List<Piece> start = new ArrayList<>(present);
		List<Operation> operations = new ArrayList<>();
		int length = 1 + random.nextInt(12);
		for (int step = 0; step < length; step++) {
			Kind kind = Kind.values()[random.nextInt(Kind.values().length)];
			List<Piece> chosen = new ArrayList<>();
			String graph = null;
			switch (kind) {
				case ADD -> {
					List<Piece> absent = all.stream().filter(piece -> !present.contains(piece)).toList();
					pick(random, absent, chosen);
					present.addAll(chosen);
				}
				case REMOVE -> {
					pick(random, new ArrayList<>(present), chosen);
					present.removeAll(chosen);
				}
				case REMOVE_AND_ADD -> pick(random, new ArrayList<>(present), chosen, 1);
				case DROP_GRAPH -> {
					List<String> graphs = present.stream().map(Piece::graph).filter(g -> g != null).distinct().toList();
					if (!graphs.isEmpty()) {
						graph = graphs.get(random.nextInt(graphs.size()));
						String dropped = graph;
						present.removeIf(piece -> dropped.equals(piece.graph()));
					}
				}
				case CLEAR_DEFAULT -> present.removeIf(piece -> piece.graph() == null);
				case ABORTED_WRITE -> pick(random, all, chosen, 2);
			}
			operations.add(new Operation(kind, chosen, graph, random.nextInt(10) < 7));
		}
		return new Sequence(start, operations);
	}

	private static void pick(Random random, List<Piece> from, List<Piece> into) {
		pick(random, from, into, 1 + random.nextInt(2));
	}

	private static void pick(Random random, List<Piece> from, List<Piece> into, int count) {
		List<Piece> pool = new ArrayList<>(from);
		for (int i = 0; i < count && !pool.isEmpty(); i++) {
			into.add(pool.remove(random.nextInt(pool.size())));
		}
	}
}
