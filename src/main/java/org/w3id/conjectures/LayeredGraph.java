/*
 * SPDX-License-Identifier: MIT
 * LayeredGraph.java - two graphs with no statement in common, read as one.
 */
package org.w3id.conjectures;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.util.iterator.ExtendedIterator;

/**
 * A read-only graph that is the union of two graphs that have no statement in common, without copying either: the default graph of an answer is
 * the reality with its qualifications and, apart, what the answer says about the counterparts, which is the same for as long as the tree of the
 * worlds is ({@link WorldRegistry#reuse}), so it is built once for the tree and not once for every evaluation. The caller guarantees that
 * the graphs are disjoint (here the statements of the second have for subject the name of a counterpart, which the first never has), so a search
 * does not need to remove duplicates.
 *
 * <p>State: the two graphs, which nobody writes after the answer is assembled. Used by {@link Evaluation}.
 */
final class LayeredGraph extends GraphBase {
	private final Graph first;
	private final Graph second;

	/**
	 * Reads two graphs as one.
	 *
	 * @param first a graph
	 * @param second a graph with no statement of the first
	 */
	LayeredGraph(Graph first, Graph second) {
		this.first = first;
		this.second = second;
	}

	/**
	 * The first graph.
	 *
	 * @return the graph that was given first
	 */
	Graph first() {
		return first;
	}

	/**
	 * The second graph.
	 *
	 * @return the graph that was given second
	 */
	Graph second() {
		return second;
	}

	@Override
	protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
		return first.find(pattern).andThen(second.find(pattern));
	}

	@Override
	protected boolean graphBaseContains(Triple t) {
		return first.contains(t) || second.contains(t);
	}

	@Override
	protected int graphBaseSize() {
		return first.size() + second.size();
	}

	@Override
	public void performAdd(Triple t) {
		throw new UnsupportedOperationException("the answer is read only");
	}

	@Override
	public void performDelete(Triple t) {
		throw new UnsupportedOperationException("the answer is read only");
	}
}
