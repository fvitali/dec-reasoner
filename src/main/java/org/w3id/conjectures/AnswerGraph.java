/*
 * SPDX-License-Identifier: MIT
 * AnswerGraph.java - the default graph of an answer as the closed reality read in place, with what the answer adds and takes away.
 */
package org.w3id.conjectures;

import java.util.HashSet;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.util.iterator.ExtendedIterator;

/**
 * A graph that is a graph nobody writes (the reality closed, with what it keeps apart and the qualifications the controls derived) plus the few statements that the answer adds to it
 * and the few that it takes away (the types a world has that a more specific one makes redundant). It can be written like the graph it stands for, and costs what is written, not what
 * is read: the answer is not a copy of millions of statements for every evaluation, which the closed reality of a catalogue is.
 *
 * <p>State: the base (read only, shared), the statements added (none of which the base has) and the base statements taken away; written while the answer is assembled and not afterwards,
 * when it is read by the threads that query. Used by {@link Evaluation}.
 */
final class AnswerGraph extends GraphBase {
	private final Graph base;
	private final Graph added = GraphFactory.createDefaultGraph();
	private final Set<Triple> removed = new HashSet<>();

	/**
	 * Reads a graph as an answer that can be written.
	 *
	 * @param base the graph the answer starts from; nobody writes it, and it is not copied
	 */
	AnswerGraph(Graph base) {
		this.base = base;
	}

	@Override
	protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
		ExtendedIterator<Triple> found = base.find(pattern);
		if (!removed.isEmpty()) {
			found = found.filterDrop(removed::contains);
		}
		return added.isEmpty() ? found : found.andThen(added.find(pattern));
	}

	@Override
	protected boolean graphBaseContains(Triple t) {
		if (!t.isConcrete()) {
			return graphBaseFind(t).hasNext();
		}
		return added.contains(t) || !removed.contains(t) && base.contains(t);
	}

	@Override
	protected int graphBaseSize() {
		return base.size() - removed.size() + added.size();
	}

	@Override
	public void performAdd(Triple t) {
		if (!removed.remove(t) && !base.contains(t)) {
			added.add(t);
		}
	}

	@Override
	public void performDelete(Triple t) {
		if (added.contains(t)) {
			added.delete(t);
		} else if (base.contains(t)) {
			removed.add(t);
		}
	}
}
