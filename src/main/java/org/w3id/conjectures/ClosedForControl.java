/*
 * SPDX-License-Identifier: MIT
 * ClosedForControl.java - the dec:closedFor control: two worlds whose values for a closed predicate do not correspond.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.OWL_SAME_AS;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * {@code dec:closedFor}: two worlds disagree on a predicate when, for a subject (or an object) that both describe, their values
 * are not in correspondence (equal, same entity through {@code owl:sameAs} of the reality, or a blank node on the other side).
 * {@link WorldControls} decides which pairs are compared and what a disagreement means; this class only finds it, between two worlds.
 *
 * <p>State: the declarations and the reality (for the identities); one instance per evaluation. The scan of a pair does not stop at the first
 * subject without values, and a blank node corresponds to any value whichever side it is on, so the outcome does not depend on the order of the two worlds
 * ({@code ClosedForSymmetryTest}).
 */
final class ClosedForControl {
	/** How many times larger a graph must be than the other for the other to be the one that is scanned. */
	private static final long SCAN_RATIO = 16;
	private final Declarations declarations;
	private final DecWorld reality;

	/**
	 * A closed predicate on which two worlds disagree.
	 *
	 * @param predicate the closed predicate
	 * @param bySubject true when the keys are subjects, false when they are objects
	 * @param keys the subjects (or objects) whose values do not correspond
	 */
	record Clash(Node predicate, boolean bySubject, Set<Node> keys) {
	}

	ClosedForControl(Declarations declarations, DecWorld reality) {
		this.declarations = declarations;
		this.reality = reality;
	}

	/**
	 * The closed predicates on which two worlds disagree.
	 *
	 * @param a one world, evaluated
	 * @param b the other world, evaluated
	 * @return one clash for each predicate, and direction, with some key whose values do not correspond; empty when they agree
	 */
	List<Clash> clashes(DecWorld a, DecWorld b) {
		return clashes(a.controlled(), b.controlled());
	}

	/**
	 * The same for two graphs that are not the closure of a world: what a world holds of its own, and what a shared world gives it ({@link WorldControls}).
	 *
	 * @param a one graph
	 * @param b the other graph
	 * @return one clash for each predicate, and direction, with some key whose values do not correspond; empty when they agree
	 */
	List<Clash> clashes(Graph a, Graph b) {
		List<Clash> found = new ArrayList<>();
		for (Node p : declarations.closedForSubjects()) {
			add(found, a, b, p, true);
		}
		for (Node p : declarations.closedForObjects()) {
			add(found, a, b, p, false);
		}
		return found;
	}

	private void add(List<Clash> found, Graph a, Graph b, Node p, boolean bySubject) {
		Set<Node> keys = disagreements(a, b, p, bySubject);
		if (!keys.isEmpty()) {
			found.add(new Clash(p, bySubject, keys));
		}
	}

	/** The subjects (or objects) of {@code p} in {@code g1} for which the values of the two graphs do not correspond. */
	private Set<Node> disagreements(Graph first, Graph second, Node p, boolean bySubject) {
		// the keys are those that both graphs have and the test is the same for the two sides, so the graph that is much the smaller can be the one that is scanned (the reality is read for the few
		// subjects of a small world, not the other way round): the set of keys is the same, listed in the order of the scanned graph
		boolean swap = second.size() * SCAN_RATIO < first.size();
		Graph g1 = swap ? second : first;
		Graph g2 = swap ? first : second;
		Set<Node> found = new LinkedHashSet<>();
		Iterator<Triple> it = g1.find(Node.ANY, p, Node.ANY);
		while (it.hasNext()) {
			Triple t = it.next();
			Node key = bySubject ? t.getSubject() : t.getObject();
			if (found.contains(key)) {
				continue;
			}
			Set<Node> values1 = valuesOf(g1, key, p, bySubject);
			Set<Node> values2 = valuesOf(g2, key, p, bySubject);
			if (values1.isEmpty() || values2.isEmpty()) {
				continue;
			}
			Set<Node> matched1 = new HashSet<>();
			Set<Node> matched2 = new HashSet<>();
			for (Node v1 : values1) {
				for (Node v2 : values2) {
					if (v1.equals(v2) || v1.isBlank() || v2.isBlank() || isSameEntity(v1, v2)) {
						matched1.add(v1);
						matched2.add(v2);
					}
				}
			}
			// matched values are subsets of the original ones, so the sets correspond exactly when the sizes are equal
			if (matched1.size() != values1.size() || matched2.size() != values2.size()) {
				found.add(key);
			}
		}
		return found;
	}

	/** The objects (or the subjects, with {@code bySubject} false) that {@code g} gives to {@code key} through {@code p}. */
	private static Set<Node> valuesOf(Graph g, Node key, Node p, boolean bySubject) {
		Set<Node> values = new HashSet<>();
		(bySubject ? g.find(key, p, Node.ANY) : g.find(Node.ANY, p, key))
			.forEachRemaining(t -> values.add(bySubject ? t.getObject() : t.getSubject()));
		return values;
	}

	/** Two values correspond if the reality says they are the same entity: an {@code owl:sameAs} in either direction. */
	private boolean isSameEntity(Node x, Node y) {
		Graph g = reality.core();
		return g.contains(x, OWL_SAME_AS, y) || g.contains(y, OWL_SAME_AS, x);
	}
}
