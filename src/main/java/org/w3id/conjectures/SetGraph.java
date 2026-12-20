/*
 * SPDX-License-Identifier: MIT
 * SetGraph.java - a graph that is a set of statements, indexed only when something asks for a pattern.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.util.iterator.ExtendedIterator;
import org.apache.jena.util.iterator.WrappedIterator;

/**
 * The input of a world is built once for each world that is computed (a copy of what the graph declares and of what the donors hand on, often some
 * hundreds of statements) and most of the time only asked "is this statement in it" and "give me every statement": a graph of the in-memory kind
 * builds three indexes for each statement it takes and the copy costs several times a plain set. This graph keeps the statements in a set, answers
 * those two questions from it, and builds the indexes of a graph of the in-memory kind the first time a pattern with a variable is searched (a
 * reasoner searches by pattern, so a world that is closed by the backend pays as before, once).
 *
 * <p>State: the statements, and the indexes once built; written while the world is built, and not afterwards (an add or a delete after a search is an
 * error), when it is shared by the threads that read the evaluation (an index is made once under a lock). Used by {@link Permeation}.
 */
final class SetGraph extends GraphBase {
	private final Set<Triple> triples = new HashSet<>();
	private volatile Graph index;
	private volatile Map<Node, List<Triple>> predicates;

	@Override
	protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
		if (pattern.isConcrete()) {
			return WrappedIterator.create((triples.contains(pattern) ? List.of(pattern) : List.<Triple>of()).iterator());
		}
		if (Node.ANY.equals(pattern.getSubject()) && Node.ANY.equals(pattern.getPredicate()) && Node.ANY.equals(pattern.getObject())) {
			return WrappedIterator.createNoRemove(triples.iterator());
		}
		if (Node.ANY.equals(pattern.getSubject()) && pattern.getPredicate().isConcrete()) {
			// the search the discovery makes in every world, by predicate: one pass that groups the statements, not the three indexes
			List<Triple> same = byPredicate().getOrDefault(pattern.getPredicate(), List.of());
			if (Node.ANY.equals(pattern.getObject())) {
				return WrappedIterator.createNoRemove(same.iterator());
			}
			return WrappedIterator.createNoRemove(same.iterator()).filterKeep(t -> pattern.getObject().equals(t.getObject()));
		}
		return indexed().find(pattern);
	}

	@Override
	protected boolean graphBaseContains(Triple t) {
		return t.isConcrete() ? triples.contains(t) : indexed().contains(t);
	}

	@Override
	protected int graphBaseSize() {
		return triples.size();
	}

	@Override
	public void performAdd(Triple t) {
		Graph built = index;
		if (built != null || predicates != null) {
			throw new IllegalStateException("a graph that was searched is not written");
		}
		triples.add(t);
	}

	@Override
	public void performDelete(Triple t) {
		if (index != null || predicates != null) {
			throw new IllegalStateException("a graph that was searched is not written");
		}
		triples.remove(t);
	}

	private Map<Node, List<Triple>> byPredicate() {
		Map<Node, List<Triple>> grouped = predicates;
		if (grouped == null) {
			synchronized (this) {
				grouped = predicates;
				if (grouped == null) {
					grouped = new HashMap<>();
					for (Triple t : triples) {
						grouped.computeIfAbsent(t.getPredicate(), k -> new ArrayList<>()).add(t);
					}
					predicates = grouped;
				}
			}
		}
		return grouped;
	}

	private Graph indexed() {
		Graph built = index;
		if (built == null) {
			synchronized (this) {
				built = index;
				if (built == null) {
					built = GraphFactory.createDefaultGraph();
					for (Triple t : triples) {
						built.add(t);
					}
					index = built;
				}
			}
		}
		return built;
	}
}
