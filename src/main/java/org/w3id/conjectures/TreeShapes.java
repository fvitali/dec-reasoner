/*
 * SPDX-License-Identifier: MIT
 * TreeShapes.java - whether an update touched anything the tree of the worlds depends on.
 */
package org.w3id.conjectures;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * Compares two versions of a graph for the one thing {@link WorldRegistry#reuse} needs to know: whether they differ in a statement that the tree
 * of the worlds is a function of. Those are the statements with the shape of a citation (a declared type of a world, a governing predicate, direct
 * or reverse), the components of a reification ({@code rdf:subject}, {@code rdf:predicate}, {@code rdf:object}), which decide what a citation
 * cites, and every statement with a term of the DEC namespace, kept as a safe superset (the declarations and the options are read from those).
 * Any other statement is content: it changes what a world holds, not which worlds there are. Stateless.
 */
final class TreeShapes {
	private TreeShapes() {
	}

	/**
	 * Whether two versions of a graph differ in no statement that the tree of the worlds depends on.
	 *
	 * @param citations the reader of the citations, with the declarations that say which predicates cite
	 * @param before the graph of the evaluation before
	 * @param after the graph of this evaluation
	 * @return true if every statement that is in one and not in the other is content
	 */
	static boolean same(Citations citations, Graph before, Graph after) {
		if (before == after) {
			return true;
		}
		return !changes(citations, before, after) && !changes(citations, after, before);
	}

	private static boolean isReificationComponent(Node predicate) {
		return predicate.equals(DecUtils.RDF_SUBJECT) || predicate.equals(DecUtils.RDF_PREDICATE) || predicate.equals(DecUtils.RDF_OBJECT);
	}

	/** Whether some statement of {@code from} that {@code other} does not have matters to the tree. */
	private static boolean changes(Citations citations, Graph from, Graph other) {
		var triples = from.find();
		try {
			while (triples.hasNext()) {
				Triple t = triples.next();
				if (!other.contains(t) && (citations.isCitingShape(t) || isReificationComponent(t.getPredicate()) || DecUtils.isDecStatement(t))) {
					return true;
				}
			}
			return false;
		} finally {
			triples.close();
		}
	}
}
