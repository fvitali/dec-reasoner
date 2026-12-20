/*
 * SPDX-License-Identifier: MIT
 * ReceivedStatements.java - what a world keeps apart of what it receives, by the same rule by which it keeps apart what it writes.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.util.iterator.ExtendedIterator;

/**
 * A statement that a world receives must give what it would give if the world wrote it: a statement
 * that the world keeps apart when it is written ({@link Permeation#isKeptApart}: a triple term, a DEC statement in the reality, a component of a
 * reification that the world cites) is kept apart when it is received. It is not given to the backend, it does not permeate on, and it stays among the
 * {@link DecWorld#extras()} of the world, where the answers and the reading of the declarations find it.
 *
 * <p>What a donor hands on is the layers it is made of ({@link UnionGraph}), whose statements that some world may keep apart are known
 * ({@link ClosureMemo.Partition#candidates}); only those are asked, so a graph with none costs nothing. A layer that has a statement the receiver keeps apart
 * is read through a view without it ({@link Without}), made once for the layer and for the kind of receiver.
 *
 * <p>State: the candidates of every layer and the splits already made, for one evaluation; written by the thread that evaluates, under the lock of
 * {@link Permeation}. Used by {@link Permeation}.
 */
final class ReceivedStatements {
	/**
	 * What a world takes of what a donor hands on.
	 *
	 * @param rest what the world takes as content, the graph handed on when it keeps nothing apart
	 * @param apart what the world keeps apart, null when it keeps nothing
	 */
	record Split(Graph rest, Graph apart) {
	}

	private final Declarations declarations;
	/** The statements of every layer that a world may keep apart, by the layer. */
	private final Map<Graph, List<Triple>> candidates = new IdentityHashMap<>();
	/** What each kind of receiver (the reality, a world that gives to its context, the others) takes of a graph handed on, by the graph. */
	private final Map<Graph, Split[]> splits = new IdentityHashMap<>();

	/**
	 * Creates the reader for one evaluation.
	 *
	 * @param declarations the global declarations, which say which statements cite a world without a name
	 */
	ReceivedStatements(Declarations declarations) {
		this.declarations = declarations;
	}

	/**
	 * Tells the statements of a graph that a world may keep apart, which the declared graphs know since they were told apart.
	 *
	 * @param layer a graph that a world is made of
	 * @param mayBeKeptApart its statements that {@link Permeation#mayBeKeptApart} accepts
	 */
	void know(Graph layer, List<Triple> mayBeKeptApart) {
		candidates.put(layer, mayBeKeptApart);
	}

	/**
	 * Tells what a world takes of what a donor hands on.
	 *
	 * @param world the receiving world
	 * @param handed what the donor hands on
	 * @return the content for the world and what it keeps apart
	 */
	Split split(DecWorld world, Graph handed) {
		if (world.hasOpaqueReifications()) {
			// what the world keeps apart depends on the reifications it cites: it is not the same for every world of its kind
			return compute(world, handed);
		}
		int kind = world.isReality() ? 0 : Permeation.givesToContext(world) ? 1 : 2;
		Split[] known = splits.computeIfAbsent(handed, k -> new Split[3]);
		if (known[kind] == null) {
			known[kind] = compute(world, handed);
		}
		return known[kind];
	}

	private Split compute(DecWorld world, Graph handed) {
		List<Graph> layers = UnionGraph.layersOf(handed);
		List<Graph> rest = null;
		Set<Triple> apart = null;
		for (int i = 0; i < layers.size(); i++) {
			Graph layer = layers.get(i);
			List<Triple> maybe = candidatesOf(layer);
			Set<Triple> mine = null;
			for (Triple t : maybe) {
				if (Permeation.isKeptApart(t, world, declarations)) {
					if (mine == null) {
						mine = new LinkedHashSet<>();
					}
					mine.add(t);
				}
			}
			if (mine == null) {
				if (rest != null) {
					rest.add(layer);
				}
				continue;
			}
			if (rest == null) {
				rest = new ArrayList<>(layers.subList(0, i));
			}
			Graph without = new Without(layer, mine);
			Set<Triple> removed = mine;
			candidates.put(without, maybe.stream().filter(t -> !removed.contains(t)).toList());
			rest.add(without);
			if (apart == null) {
				apart = new LinkedHashSet<>();
			}
			apart.addAll(mine);
		}
		if (apart == null) {
			return new Split(handed, null);
		}
		Graph aside = new SetGraph();
		apart.forEach(aside::add);
		return new Split(UnionGraph.of(rest), aside);
	}

	private List<Triple> candidatesOf(Graph layer) {
		List<Triple> known = candidates.get(layer);
		if (known == null) {
			known = new ArrayList<>();
			var triples = layer.find();
			try {
				while (triples.hasNext()) {
					Triple t = triples.next();
					if (Permeation.mayBeKeptApart(t)) {
						known.add(t);
					}
				}
			} finally {
				triples.close();
			}
			candidates.put(layer, known);
		}
		return known;
	}

	/** A graph read without some of its statements, which it holds: nothing is copied. */
	private static final class Without extends GraphBase {
		private final Graph base;
		private final Set<Triple> removed;

		Without(Graph base, Set<Triple> removed) {
			this.base = base;
			this.removed = removed;
		}

		@Override
		protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
			return base.find(pattern).filterDrop(removed::contains);
		}

		@Override
		protected boolean graphBaseContains(Triple t) {
			return t.isConcrete() ? !removed.contains(t) && base.contains(t) : graphBaseFind(t).hasNext();
		}

		@Override
		protected int graphBaseSize() {
			return base.size() - removed.size();
		}

		@Override
		public void performAdd(Triple t) {
			throw new UnsupportedOperationException("the content of a world is read only");
		}

		@Override
		public void performDelete(Triple t) {
			throw new UnsupportedOperationException("the content of a world is read only");
		}
	}
}
