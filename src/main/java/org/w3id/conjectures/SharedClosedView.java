/*
 * SPDX-License-Identifier: MIT
 * SharedClosedView.java - the graph of a shared world in the answer: what is written and, made when someone reads it, what the base reasoner derives from it alone.
 */
package org.w3id.conjectures;

import java.util.function.Supplier;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.util.iterator.ExtendedIterator;

/**
 * The graph that a query reads for a shared world: the content as written, with its qualifications, and the consequences that the
 * base reasoner draws from that content and from nothing else. What a world derives by joining the shared content with its own stays in that world. The consequences are made the
 * first time the graph is read, by whichever thread, once for the evaluation: an evaluation that does not read this graph (nor a list of graphs that goes through it) does no closure
 * for it. The written graph and the consequences have no statement in common ({@link Permeation#sharedConsequences}), so a search does not remove duplicates.
 *
 * <p>State: the written view, the supplier of the consequences and the consequences once made (guarded by the monitor of this graph). Nothing is written after the answer is assembled.
 * Used by {@link Evaluation} for the named graph of a shared world of the reality's context.
 */
final class SharedClosedView extends GraphBase {
	private final Graph written;
	private final Supplier<Graph> consequences;
	private Graph derived;

	/**
	 * Creates the view of a shared world.
	 *
	 * @param written the graph of the world as written, as every world has it in the answer
	 * @param consequences what the base reasoner derives from its content alone, called at most once, when the first read needs it
	 */
	SharedClosedView(Graph written, Supplier<Graph> consequences) {
		this.written = written;
		this.consequences = consequences;
	}

	/** The consequences, made on the first call and the same for every reader; safe with many readers. */
	private synchronized Graph derived() {
		if (derived == null) {
			derived = consequences.get();
		}
		return derived;
	}

	@Override
	protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
		return written.find(pattern).andThen(derived().find(pattern));
	}

	@Override
	protected boolean graphBaseContains(Triple t) {
		return written.contains(t) || derived().contains(t);
	}

	@Override
	protected int graphBaseSize() {
		return written.size() + derived().size();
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
