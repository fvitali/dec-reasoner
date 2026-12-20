/*
 * SPDX-License-Identifier: MIT
 * DerivedCitations.java - the citations that the inference derived inside one occurrence of a world, and nowhere else.
 */
package org.w3id.conjectures;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * What {@link Discovery} found by inference in the occurrences of the named worlds, kept by occurrence (decision of
 * 2026-11-27): a citation derived in the closure of a world in one context holds in the counterpart of that context only, as
 * the invariant "Controparte indipendente per contesto" asks, so it is not written into the declared graph of the world, which
 * every context that cites the world shares. The occurrence is identified by {@link DecWorld#id()}, which is the same in every
 * pass of the evaluation, so what one pass derived is part of the declared content of the occurrence in the next pass
 * ({@link WorldRegistry} reads it when it creates the occurrence).
 *
 * <p>The circles are found on the names of the graphs and not on the occurrences, on a model that is a superset of any
 * context ({@link CitationCircles#find}); {@link #ofName} gives it the union of what every occurrence of a graph derived, so a
 * derived citation blocks a circle as a written one does, in every context, and the evaluation ends as before: the data only grow,
 * by statements of the closure, and the passes are capped.
 *
 * <p>State: two maps, owned by one evaluation and written by it only between two passes. Used by {@link Evaluation},
 * {@link Discovery} (writes) and {@link WorldRegistry} (reads).
 */
final class DerivedCitations {
	private final Map<String, Graph> byOccurrence = new HashMap<>();
	private final Map<Node, Graph> byName = new HashMap<>();

	/**
	 * Records a citation derived in an occurrence.
	 *
	 * @param occurrence the id of the occurrence of the world
	 * @param name the name of the graph the occurrence is of
	 * @param t the citation
	 * @return whether it was new
	 */
	boolean add(String occurrence, Node name, Triple t) {
		Graph own = byOccurrence.computeIfAbsent(occurrence, k -> GraphFactory.createDefaultGraph());
		if (own.contains(t)) {
			return false;
		}
		own.add(t);
		byName.computeIfAbsent(name, k -> GraphFactory.createDefaultGraph()).add(t);
		return true;
	}

	/**
	 * What was derived in an occurrence.
	 *
	 * @param occurrence the id of the occurrence
	 * @return the citations, or null if none
	 */
	Graph of(String occurrence) {
		return byOccurrence.get(occurrence);
	}

	/**
	 * What was derived in any occurrence of a graph, united.
	 *
	 * @param name the name of the graph
	 * @return the citations, or null if none
	 */
	Graph ofName(Node name) {
		return byName.get(name);
	}

	/**
	 * Whether nothing was derived yet, which is the state of the first pass.
	 *
	 * @return true if no occurrence has a derived citation
	 */
	boolean isEmpty() {
		return byOccurrence.isEmpty();
	}

	/**
	 * The names of the graphs with something derived.
	 *
	 * @return the names
	 */
	Set<Node> names() {
		return byName.keySet();
	}
}
