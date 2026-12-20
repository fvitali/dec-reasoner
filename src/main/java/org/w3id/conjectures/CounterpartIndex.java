/*
 * SPDX-License-Identifier: MIT
 * CounterpartIndex.java - the counterparts of an evaluation by name, with the occurrences that are each one and the worlds that contain every occurrence.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.apache.jena.graph.Node;

/**
 * The index of the counterparts of {@link Counterparts}, built once the occurrences are told apart.
 *
 * @param byName the first occurrence of each counterpart, in the order the occurrences are found, preferring one that the answers reach (a counterpart whose occurrences are all below an occurrence that is the graph itself keeps the first found)
 * @param membersOf every occurrence that is the counterpart with that name
 * @param containers the worlds whose children include each occurrence (the root included), in the order of the tree
 * @param reached the names that an answer uses: the counterparts of the occurrences that the graphs of the worlds of the reality's context lead to, through the worlds
 *        that have a name of their own. A counterpart that only lies below an occurrence that is the graph itself is not here: no answer cites it (that occurrence keeps
 *        the name of the graph), so it is not listed and not served
 */
record CounterpartIndex(Map<Node, DecWorld> byName, Map<Node, List<DecWorld>> membersOf, Map<DecWorld, List<DecWorld>> containers, Set<Node> reached) {

	/**
	 * Builds the index.
	 *
	 * @param root the default graph occurrence, with its worlds built, or null for an evaluation without worlds
	 * @param occurrences the occurrences that are counterparts
	 * @param nameOf the name of the counterpart an occurrence is, or null if it is the graph itself
	 * @return the index
	 */
	static CounterpartIndex build(DecWorld root, List<DecWorld> occurrences, Function<DecWorld, Node> nameOf) {
		Map<Node, DecWorld> byName = new LinkedHashMap<>();
		Map<Node, List<DecWorld>> membersOf = new HashMap<>();
		for (DecWorld occurrence : occurrences) {
			Node name = nameOf.apply(occurrence);
			if (name != null) {
				byName.putIfAbsent(name, occurrence);
				membersOf.computeIfAbsent(name, k -> new ArrayList<>()).add(occurrence);
			}
		}
		Set<Node> reached = new HashSet<>();
		Set<DecWorld> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		if (root != null) {
			root.children().values().forEach(top -> reach(top, seen, nameOf, reached));
		}
		// The occurrences that are one counterpart cite worlds of their own chains (a circular counterpart has the name of its chain), and the view of the counterpart
		// names what its first occurrence cites. That one must be an occurrence that an answer reaches: one that lies only below an occurrence that is the graph itself
		// (a conjectural world that receives the citation of itself) cites circular counterparts that no answer serves, and the view would point to names with no graph.
		// The first in the order of the tree among the reached ones, so the choice does not depend on the order of anything else.
		membersOf.forEach((name, members) -> {
			if (!seen.contains(byName.get(name))) {
				members.stream().filter(seen::contains).findFirst().ifPresent(first -> byName.put(name, first));
			}
		});
		Map<DecWorld, List<DecWorld>> containers = new HashMap<>();
		if (root != null) {
			List<DecWorld> all = new ArrayList<>(root.allDescendants());
			all.add(0, root);
			for (DecWorld container : all) {
				for (DecWorld child : container.children().values()) {
					containers.computeIfAbsent(child, k -> new ArrayList<>()).add(container);
				}
			}
		}
		return new CounterpartIndex(byName, membersOf, containers, reached);
	}

	/** Collects the names of the counterparts below a world that an answer reaches: it goes down only through the occurrences that have a name of their own. */
	private static void reach(DecWorld world, Set<DecWorld> seen, Function<DecWorld, Node> nameOf, Set<Node> reached) {
		for (DecWorld child : world.children().values()) {
			Node name = nameOf.apply(child);
			if (name != null && seen.add(child)) {
				reached.add(name);
				reach(child, seen, nameOf, reached);
			}
		}
	}
}
