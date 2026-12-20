/*
 * SPDX-License-Identifier: MIT
 * DecGraphView.java - a graph of the dataset as queried, which writes to the declared data.
 */
package org.w3id.conjectures;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.util.iterator.ExtendedIterator;
import org.apache.jena.util.iterator.WrappedIterator;

/**
 * What {@link DecDataset#getDefaultGraph()} and {@link DecDataset#getGraph(Node)} return: reading goes to the
 * evaluated answer (inferences and permeated content included), writing goes to the declared data like any other
 * update, so a client that adds or deletes through the graph (Graph Store Protocol, LOAD) gets the same result as
 * through the dataset. Deleting a statement that is only inferred leaves the declared data untouched.
 *
 * <p>State: the dataset and the graph name only (no statements), so it is created freely, one per call of
 * {@code getDefaultGraph}/{@code getGraph}. Place in the model: the facade between the Jena query engine and the
 * {@link Evaluation}. Realises the decision that the declared graph is the only thing writable (invariant
 * "cancellare equivale a non aver mai caricato").
 */
final class DecGraphView extends GraphBase {
	private final DecDataset dataset;
	private final Node name;

	/**
	 * Creates a view of one graph of the dataset.
	 *
	 * @param dataset the dataset the graph belongs to
	 * @param name the graph name, or {@link Quad#defaultGraphNodeGenerated} for the default graph
	 */
	DecGraphView(DecDataset dataset, Node name) {
		this.dataset = dataset;
		this.name = name;
	}

	/** The current evaluated graph for this name; the evaluation is redone first if something was written since the last one. */
	private Graph answer() {
		return Quad.isDefaultGraph(name) ? dataset.evaluation().defaultView() : dataset.evaluation().namedView(name);
	}

	/** Reads from the evaluated answer; a copy is returned so that an iterator survives a later evaluation. Called by every query. */
	@Override
	protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
		return WrappedIterator.create(answer().find(pattern).toList().iterator());
	}

	/** Whether the evaluated answer holds the triple. */
	@Override
	protected boolean graphBaseContains(Triple t) {
		return answer().contains(t);
	}

	/** Size of the evaluated answer (inferred statements included). */
	@Override
	protected int graphBaseSize() {
		return answer().size();
	}

	/** Adds the triple to the declared data of this graph through {@link DecDataset#add}, which makes the next read evaluate the declared data again. */
	@Override
	public void performAdd(Triple t) {
		dataset.add(name, t.getSubject(), t.getPredicate(), t.getObject());
	}

	/** Deletes the triple from the declared data; a triple that is only inferred is not declared, so nothing changes. */
	@Override
	public void performDelete(Triple t) {
		dataset.delete(name, t.getSubject(), t.getPredicate(), t.getObject());
	}

	/**
	 * Empties the graph in the declared data, not in the answer: the answer may hide a declared statement (a direct type
	 * that precedence overrides), and what is hidden must go too, or {@code CLEAR} would leave it behind.
	 */
	@Override
	public void clear() {
		dataset.deleteAny(name, Node.ANY, Node.ANY, Node.ANY);
	}

	/**
	 * Deletes by pattern in the declared data, for the same reason as {@link #clear()}.
	 *
	 * @param s subject, null for any
	 * @param p predicate, null for any
	 * @param o object, null for any
	 */
	@Override
	public void remove(Node s, Node p, Node o) {
		dataset.deleteAny(name, s == null ? Node.ANY : s, p == null ? Node.ANY : p, o == null ? Node.ANY : o);
	}
}
