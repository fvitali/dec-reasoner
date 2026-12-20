/*
 * SPDX-License-Identifier: MIT
 * BlankHomomorphism.java - test support: equivalence of two sets of statements with blank nodes by simple RDF entailment.
 */
package org.w3id.conjectures;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * The comparison that a closure with blank nodes invented by the backend allows: the number and the labels of those nodes are not an invariant (the number of the runs that the fixed point
 * accepts depends on its input, and with it the layers of witnesses of the existential restrictions: E08-T051a), what is is that the two answers say the same thing. Two answers
 * {@code A} and {@code B} are <em>equivalent</em> when they have the same ground part (the statements with no blank node) and each one is implied by the other in the sense of simple RDF
 * entailment: there is a map of the blank nodes of {@code A} to the nodes of {@code B}, the identity on all the other nodes, that takes every statement of {@code A} to a statement of {@code B},
 * and the same the other way. The blank nodes that the world declares (they are in the input of both closures) are constants, not variables.
 *
 * <p>Two forms of input: sets of {@link Triple}, and the rows {@code "s p o"} that {@code Harness#snapshot} gives (the labels of the blank nodes that the reasoner invents are recognised by
 * their shape, as in {@code IncrementalDifferentialTest}; every other string is a constant, whatever it is).
 *
 * <p>The search of the map is a backtracking over the statements of one group of linked blank nodes at a time, the statement with the fewest candidates first; it is bounded
 * ({@value #STEPS} assignments for a group) and, when it runs out, it throws instead of answering, so that a test never fails nor passes for a limit.
 *
 * <p>State: none, the methods are static. Test support only.
 */
public final class BlankHomomorphism {
	/** The most assignments tried for one group of statements linked by blank nodes. */
	private static final int STEPS = 2_000_000;
	/** The label of a blank node that the reasoner invents, as it prints in a row of an answer. */
	private static final Pattern INVENTED = Pattern.compile("(_:)?[0-9a-fA-F]{8}-[0-9a-fA-F-]{20,}|_:[0-9a-fA-F-]{20,}");

	private BlankHomomorphism() {
	}

	/** The result of a comparison, with what to say when it is not an equivalence. */
	public record Verdict(boolean equivalent, String reason) {
	}

	/**
	 * Compares two answers.
	 *
	 * @param first the statements of one answer
	 * @param second the statements of the other
	 * @param constants the blank nodes that are constants (the ones of the input), not variables
	 * @return the verdict: equivalent, or the reason why not (the ground part that differs, or the statements that have no image in the other answer)
	 */
	public static Verdict compare(Collection<Triple> first, Collection<Triple> second, Set<Node> constants) {
		Set<Triple> groundFirst = ground(first, constants);
		Set<Triple> groundSecond = ground(second, constants);
		if (!groundFirst.equals(groundSecond)) {
			Set<Triple> onlyFirst = new LinkedHashSet<>(groundFirst);
			onlyFirst.removeAll(groundSecond);
			Set<Triple> onlySecond = new LinkedHashSet<>(groundSecond);
			onlySecond.removeAll(groundFirst);
			return new Verdict(false, "the ground parts differ: only in the first " + sample(onlyFirst) + ", only in the second " + sample(onlySecond));
		}
		List<Triple> lost = unmapped(first, second, constants);
		if (!lost.isEmpty()) {
			return new Verdict(false, "the second answer does not imply the first: no image for " + sample(lost) + " (" + lost.size() + " statements of the group)");
		}
		lost = unmapped(second, first, constants);
		if (!lost.isEmpty()) {
			return new Verdict(false, "the first answer does not imply the second: no image for " + sample(lost) + " (" + lost.size() + " statements of the group)");
		}
		return new Verdict(true, "");
	}

	/**
	 * Compares two answers given as rows {@code "s p o"} (the object is the rest of the row, it may hold spaces), as {@code Harness#snapshot} gives them.
	 *
	 * @param first the rows of one answer
	 * @param second the rows of the other
	 * @return the verdict
	 */
	public static Verdict compareRows(Collection<String> first, Collection<String> second) {
		return compare(triplesOfRows(first), triplesOfRows(second), Set.of());
	}

	/**
	 * The statements of the rows {@code "s p o"}: a label of the shape of the ones the reasoner invents is a blank node, any other string is a constant.
	 *
	 * @param rows the rows
	 * @return the statements
	 */
	public static Set<Triple> triplesOfRows(Collection<String> rows) {
		Set<Triple> out = new LinkedHashSet<>();
		for (String row : rows) {
			int firstSpace = row.indexOf(' ');
			int secondSpace = row.indexOf(' ', firstSpace + 1);
			if (firstSpace < 0 || secondSpace < 0) {
				throw new IllegalArgumentException("not a row 's p o': " + row);
			}
			out.add(Triple.create(nodeOfLabel(row.substring(0, firstSpace)), NodeFactory.createURI(row.substring(firstSpace + 1, secondSpace)), nodeOfLabel(row.substring(secondSpace + 1))));
		}
		return out;
	}

	/**
	 * Whether the label of a node is of the shape of the ones the reasoner invents.
	 *
	 * @param label the printed node
	 * @return true for a blank node
	 */
	public static boolean isInventedLabel(String label) {
		return INVENTED.matcher(label).matches();
	}

	private static Node nodeOfLabel(String label) {
		return isInventedLabel(label) ? NodeFactory.createBlankNode(label) : NodeFactory.createURI(label);
	}

	private static boolean variable(Node node, Set<Node> constants) {
		return node.isBlank() && !constants.contains(node);
	}

	/** The statements that have no blank node that is a variable. */
	private static Set<Triple> ground(Collection<Triple> triples, Set<Node> constants) {
		Set<Triple> out = new HashSet<>();
		for (Triple t : triples) {
			if (!variable(t.getSubject(), constants) && !variable(t.getObject(), constants)) {
				out.add(t);
			}
		}
		return out;
	}

	/**
	 * One direction of {@link #compare}: whether {@code into} implies {@code from}, the ground statements of {@code from} are in {@code into} and every group of blank nodes of {@code from} has an
	 * image in {@code into}.
	 *
	 * @param from the statements that must be implied
	 * @param into the statements that imply them
	 * @param constants the blank nodes that are constants
	 * @return the statements of the first ground statement or group of {@code from} that has no image, or an empty list if there is none
	 */
	public static List<Triple> lost(Collection<Triple> from, Collection<Triple> into, Set<Node> constants) {
		return unmapped(from, into, constants);
	}

	private static String sample(Collection<Triple> triples) {
		List<Triple> list = triples.stream().limit(5).toList();
		return triples.size() > 5 ? list + " and " + (triples.size() - 5) + " more" : list.toString();
	}

	/** The statements of the first group of {@code from} that cannot be mapped into {@code into} (the whole group), or an empty list if every group can. */
	private static List<Triple> unmapped(Collection<Triple> from, Collection<Triple> into, Set<Node> constants) {
		Graph target = GraphFactory.createDefaultGraph();
		into.forEach(target::add);
		Map<Node, List<Triple>> byBlank = new HashMap<>();
		for (Triple t : from) {
			boolean any = false;
			for (Node node : new Node[] { t.getSubject(), t.getObject() }) {
				if (variable(node, constants)) {
					byBlank.computeIfAbsent(node, k -> new ArrayList<>()).add(t);
					any = true;
				}
			}
			if (!any && !target.contains(t)) {
				return List.of(t);
			}
		}
		Set<Node> done = new HashSet<>();
		for (Node blank : byBlank.keySet()) {
			if (done.contains(blank)) {
				continue;
			}
			Set<Triple> group = new LinkedHashSet<>();
			Deque<Node> work = new ArrayDeque<>(List.of(blank));
			done.add(blank);
			while (!work.isEmpty()) {
				Node next = work.poll();
				for (Triple t : byBlank.get(next)) {
					group.add(t);
					for (Node other : new Node[] { t.getSubject(), t.getObject() }) {
						if (variable(other, constants) && done.add(other)) {
							work.add(other);
						}
					}
				}
			}
			if (!assign(new ArrayList<>(group), target, constants, new HashMap<>(), new int[] { STEPS })) {
				return new ArrayList<>(group);
			}
		}
		return List.of();
	}

	/** Backtracking: the statement with the fewest images under the assignment so far is taken first. */
	private static boolean assign(List<Triple> pending, Graph target, Set<Node> constants, Map<Node, Node> assignment, int[] steps) {
		if (pending.isEmpty()) {
			return true;
		}
		Triple best = null;
		List<Triple> bestImages = null;
		for (Triple t : pending) {
			List<Triple> images = target.find(image(t.getSubject(), constants, assignment), t.getPredicate(), image(t.getObject(), constants, assignment)).toList();
			if (bestImages == null || images.size() < bestImages.size()) {
				best = t;
				bestImages = images;
				if (images.isEmpty()) {
					return false;
				}
			}
		}
		List<Triple> rest = new ArrayList<>(pending);
		rest.remove(best);
		for (Triple image : bestImages) {
			if (--steps[0] < 0) {
				throw new IllegalStateException("the search of the map of the blank nodes ran out of its " + STEPS + " steps: inconclusive");
			}
			Map<Node, Node> extended = new HashMap<>(assignment);
			if (bind(best.getSubject(), image.getSubject(), constants, extended) && bind(best.getObject(), image.getObject(), constants, extended)
				&& assign(rest, target, constants, extended, steps)) {
				return true;
			}
		}
		return false;
	}

	private static Node image(Node node, Set<Node> constants, Map<Node, Node> assignment) {
		return variable(node, constants) ? assignment.getOrDefault(node, Node.ANY) : node;
	}

	private static boolean bind(Node node, Node target, Set<Node> constants, Map<Node, Node> assignment) {
		if (!variable(node, constants)) {
			return node.equals(target);
		}
		Node bound = assignment.putIfAbsent(node, target);
		return bound == null || bound.equals(target);
	}
}
