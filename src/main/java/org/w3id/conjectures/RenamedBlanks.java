/*
 * SPDX-License-Identifier: MIT
 * RenamedBlanks.java - whether the statements a run of the inference backend added say nothing new, up to the blank nodes it invented.
 */
package org.w3id.conjectures;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * The test that stops the runs of {@link BackendClosure}: a run adds nothing when what it adds is a copy of what the graph has with other blank nodes, or is redundant under a
 * mapping of the blank nodes that the backend invented (OWL Full applies {@code owl:sameAs} to the nodes it invents, and invents one more at every run for an existential
 * restriction on a class given by {@code owl:oneOf}: E07-T032d). The mappings are searched statement by statement, with the nodes each blank node can be mapped to narrowed first
 * and the search bounded, so a closure that does not settle says no and runs again, and never gives a wrong yes.
 *
 * <p>State: none, the methods are static.
 */
final class RenamedBlanks {
	/** The most assignments that the search of a mapping of invented blank nodes tries, for a group of linked statements. */
	private static final int SEARCH_STEPS = 100_000;

	private RenamedBlanks() {
	}

	/**
	 * Whether statements add nothing to a graph that it does not say already, up to the blank nodes that the backend invented: first the statements are copies of what
	 * the graph has with other blank nodes ({@link #onlyNewBlankNodes}), else they are redundant under a mapping of the invented blank nodes, new or already in the graph
	 * ({@link #onlyInventedBlankNodes}). True for no statements.
	 *
	 * @param added statements that the graph does not have
	 * @param known the graph
	 * @param input the graph the closure started from, whose blank nodes are not invented by the backend
	 * @return whether the statements say nothing that the graph does not
	 */
	static boolean addNothing(List<Triple> added, Graph known, Graph input) {
		return onlyNewBlankNodes(added, known) || onlyInventedBlankNodes(added, known, input);
	}

	/**
	 * Whether statements add nothing to a graph but what its statements say of other blank nodes, when the blank nodes that the backend invented in earlier runs
	 * are taken as variables too. OWL Full gives a new blank node to an existential restriction at every run, and applies {@code owl:sameAs} to it: it
	 * is equal to the earlier ones and to the named individual of a class given by {@code owl:oneOf}, and the statements about the old ones that the equality gives
	 * to the new one come a run later, when the old ones are not new any more. The statements are redundant if the invented blank nodes that they mention, with all
	 * the statements that the graph has about them, can be mapped to nodes of the graph so that every one of those statements is in the graph. A statement that
	 * mentions no invented blank node is new.
	 */
	private static boolean onlyInventedBlankNodes(List<Triple> added, Graph known, Graph input) {
		Map<Node, List<Triple>> byBlank = new HashMap<>();
		Set<Triple> seen = new HashSet<>();
		Deque<Node> work = new ArrayDeque<>();
		for (Triple t : added) {
			boolean mentions = false;
			for (Node node : new Node[] { t.getSubject(), t.getObject() }) {
				if (invented(node, input)) {
					mentions = true;
					enlist(node, t, byBlank, work);
				}
			}
			if (!mentions) {
				return false;
			}
			seen.add(t);
		}
		while (!work.isEmpty()) {
			Node blank = work.poll();
			for (Triple t : known.find(blank, Node.ANY, Node.ANY).toList()) {
				enlistKnown(t, input, byBlank, work, seen);
			}
			for (Triple t : known.find(Node.ANY, Node.ANY, blank).toList()) {
				enlistKnown(t, input, byBlank, work, seen);
			}
		}
		Set<Node> done = new HashSet<>();
		for (Node blank : byBlank.keySet()) {
			if (done.contains(blank)) {
				continue;
			}
			List<Triple> group = new ArrayList<>();
			collect(blank, byBlank, done, new HashSet<>(), group);
			if (!homomorphic(group, byBlank.keySet(), known)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Whether the blank nodes of a group of linked statements can be mapped to nodes of the graph so that every statement is in the graph. The nodes that each one can be
	 * mapped to are narrowed first by the statements, until no statement rules one out: a group that cannot be mapped is almost always found out there, and the search of a
	 * mapping among the nodes that are left is bounded ({@value #SEARCH_STEPS} assignments): when it runs out the answer is no, which only makes the closure run again.
	 */
	private static boolean homomorphic(List<Triple> group, Set<Node> fresh, Graph known) {
		Map<Node, Set<Node>> domain = new HashMap<>();
		boolean changed = true;
		while (changed) {
			changed = false;
			for (Triple t : group) {
				boolean subjectFree = fresh.contains(t.getSubject());
				boolean objectFree = fresh.contains(t.getObject());
				Set<Node> subjects = new HashSet<>();
				Set<Node> objects = new HashSet<>();
				var found = known.find(subjectFree ? Node.ANY : t.getSubject(), t.getPredicate(), objectFree ? Node.ANY : t.getObject());
				try {
					while (found.hasNext()) {
						Triple m = found.next();
						if (subjectFree && !allowed(domain, t.getSubject(), m.getSubject()) || objectFree && !allowed(domain, t.getObject(), m.getObject())
							|| subjectFree && objectFree && t.getSubject().equals(t.getObject()) && !m.getSubject().equals(m.getObject())) {
							continue;
						}
						subjects.add(m.getSubject());
						objects.add(m.getObject());
					}
				} finally {
					found.close();
				}
				if (subjectFree) {
					changed |= narrow(domain, t.getSubject(), subjects);
					if (domain.get(t.getSubject()).isEmpty()) {
						return false;
					}
				}
				if (objectFree) {
					changed |= narrow(domain, t.getObject(), objects);
					if (domain.get(t.getObject()).isEmpty()) {
						return false;
					}
				}
			}
		}
		return assign(group, fresh, known, domain, new HashMap<>(), new int[] { SEARCH_STEPS });
	}

	private static boolean allowed(Map<Node, Set<Node>> domain, Node blank, Node target) {
		Set<Node> nodes = domain.get(blank);
		return nodes == null || nodes.contains(target);
	}

	/** Keeps of the nodes a blank node can be mapped to those of {@code supported}; true if some are taken out. */
	private static boolean narrow(Map<Node, Set<Node>> domain, Node blank, Set<Node> supported) {
		Set<Node> nodes = domain.get(blank);
		if (nodes == null) {
			domain.put(blank, supported);
			return true;
		}
		return nodes.retainAll(supported);
	}

	/** The search among the nodes that are left: the blank node with the fewest first, each statement checked as soon as all its nodes are mapped. */
	private static boolean assign(List<Triple> group, Set<Node> fresh, Graph known, Map<Node, Set<Node>> domain, Map<Node, Node> binding, int[] steps) {
		Node next = null;
		for (Map.Entry<Node, Set<Node>> entry : domain.entrySet()) {
			if (!binding.containsKey(entry.getKey()) && (next == null || entry.getValue().size() < domain.get(next).size())) {
				next = entry.getKey();
			}
		}
		if (next == null) {
			return true;
		}
		for (Node target : domain.get(next)) {
			if (--steps[0] < 0) {
				return false;
			}
			binding.put(next, target);
			if (consistent(group, fresh, known, binding) && assign(group, fresh, known, domain, binding, steps)) {
				return true;
			}
			binding.remove(next);
		}
		return false;
	}

	private static boolean consistent(List<Triple> group, Set<Node> fresh, Graph known, Map<Node, Node> binding) {
		for (Triple t : group) {
			Node s = fresh.contains(t.getSubject()) ? binding.get(t.getSubject()) : t.getSubject();
			Node o = fresh.contains(t.getObject()) ? binding.get(t.getObject()) : t.getObject();
			if (s != null && o != null && !known.contains(s, t.getPredicate(), o)) {
				return false;
			}
		}
		return true;
	}

	/** Whether a node is a blank node that the graph the closure started from does not have, so the backend invented it. */
	private static boolean invented(Node node, Graph input) {
		return node.isBlank() && !input.contains(node, Node.ANY, Node.ANY) && !input.contains(Node.ANY, Node.ANY, node);
	}

	private static void enlist(Node blank, Triple t, Map<Node, List<Triple>> byBlank, Deque<Node> work) {
		List<Triple> triples = byBlank.get(blank);
		if (triples == null) {
			triples = new ArrayList<>();
			byBlank.put(blank, triples);
			work.add(blank);
		}
		triples.add(t);
	}

	private static void enlistKnown(Triple t, Graph input, Map<Node, List<Triple>> byBlank, Deque<Node> work, Set<Triple> seen) {
		if (!seen.add(t)) {
			return;
		}
		for (Node node : new Node[] { t.getSubject(), t.getObject() }) {
			if (invented(node, input)) {
				enlist(node, t, byBlank, work);
			}
		}
	}

	/**
	 * Whether statements add nothing to a graph but copies of what it has with other blank nodes: every blank node that the graph does not have can be mapped to a node
	 * of the graph so that all the statements that mention it are in the graph. True for no statements. The statements are split in the groups that share a new blank
	 * node, which are searched apart.
	 *
	 * @param added statements that the graph does not have
	 * @param known the graph
	 * @return whether the statements say nothing that the graph does not
	 */
	private static boolean onlyNewBlankNodes(List<Triple> added, Graph known) {
		Map<Node, List<Triple>> byBlank = new HashMap<>();
		for (Triple t : added) {
			List<Node> blanks = new ArrayList<>(2);
			for (Node node : new Node[] { t.getSubject(), t.getObject() }) {
				if (node.isBlank() && !known.contains(node, Node.ANY, Node.ANY) && !known.contains(Node.ANY, Node.ANY, node)) {
					blanks.add(node);
				}
			}
			if (blanks.isEmpty()) {
				return false;
			}
			blanks.forEach(blank -> byBlank.computeIfAbsent(blank, b -> new ArrayList<>()).add(t));
		}
		Set<Node> done = new HashSet<>();
		for (Node blank : byBlank.keySet()) {
			if (done.contains(blank)) {
				continue;
			}
			List<Triple> group = new ArrayList<>();
			collect(blank, byBlank, done, new HashSet<>(), group);
			if (!maps(group, 0, new HashMap<>(), byBlank.keySet(), known)) {
				return false;
			}
		}
		return true;
	}

	/** The statements of the group of the new blank nodes that are linked, from one of them. */
	private static void collect(Node blank, Map<Node, List<Triple>> byBlank, Set<Node> done, Set<Triple> seen, List<Triple> group) {
		if (!done.add(blank)) {
			return;
		}
		for (Triple t : byBlank.get(blank)) {
			if (seen.add(t)) {
				group.add(t);
				for (Node node : new Node[] { t.getSubject(), t.getObject() }) {
					if (byBlank.containsKey(node)) {
						collect(node, byBlank, done, seen, group);
					}
				}
			}
		}
	}

	/** Whether the statements from the i-th on can be found in the graph with the new blank nodes mapped as in {@code binding}, extended. */
	private static boolean maps(List<Triple> added, int i, Map<Node, Node> binding, Set<Node> fresh, Graph known) {
		if (i == added.size()) {
			return true;
		}
		Triple t = added.get(i);
		var found = known.find(image(t.getSubject(), binding, fresh), t.getPredicate(), image(t.getObject(), binding, fresh));
		try {
			while (found.hasNext()) {
				Triple match = found.next();
				List<Node> bound = new ArrayList<>(2);
				if (bind(t.getSubject(), match.getSubject(), binding, fresh, bound) && bind(t.getObject(), match.getObject(), binding, fresh, bound)
					&& maps(added, i + 1, binding, fresh, known)) {
					return true;
				}
				bound.forEach(binding::remove);
			}
		} finally {
			found.close();
		}
		return false;
	}

	/** What a node stands for in the search: itself, or what a new blank node is mapped to so far, or anything. */
	private static Node image(Node node, Map<Node, Node> binding, Set<Node> fresh) {
		return fresh.contains(node) ? binding.getOrDefault(node, Node.ANY) : node;
	}

	/** Maps a new blank node to the node it was matched with; false if it is mapped to another node already. */
	private static boolean bind(Node node, Node target, Map<Node, Node> binding, Set<Node> fresh, List<Node> bound) {
		if (!fresh.contains(node)) {
			return true;
		}
		Node mapped = binding.get(node);
		if (mapped != null) {
			return mapped.equals(target);
		}
		binding.put(node, target);
		bound.add(node);
		return true;
	}
}
