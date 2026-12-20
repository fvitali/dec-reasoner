/*
 * SPDX-License-Identifier: MIT
 * WorldAliases.java - the names of worlds that the reality says are the same world (dec:useCounterparts false).
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.apache.jena.graph.Node;

/**
 * With transparency, {@code :W1 owl:sameAs :W2} between the names of two worlds makes the two graphs one world, with the content and the
 * types of both (decision of 2026-11-27, E04). Which names are one is known only after a pass has computed the identity that holds in
 * the reality, so the evaluation records here what each pass found and the next pass builds the worlds with it, as it does with the
 * citations that the inference derived ({@link DerivedCitations}). Only the identity of the reality applies to the names of the
 * worlds: an {@code owl:sameAs} between two names written inside a world makes the names equal in the content
 * of that world and of the worlds below it, and does not merge their graphs.
 *
 * <p>The class of a name is the set of the world names that are one with it; its representative is the smallest by text, so the same
 * data give the same worlds. A class only grows: what a pass merged stays merged, which with the cap on the passes makes the evaluation
 * end, a world that is the same as one that cites it included (the model of the circles is built on the representatives, so such a
 * world cites itself and is a circular counterpart).
 *
 * <p>The same identity makes the actors that are one the same actor of the worlds without a name ({@link #actor}): with transparency {@code :i0} and {@code :i3},
 * when the reality says they are one individual, cite one world for the same predicate in a context, not one each, and the tree of the worlds does not multiply by the
 * names of an individual.
 *
 * <p>State: the classes, owned by one evaluation and changed only between two passes. Created by {@link Evaluation}, written by it,
 * read by {@link WorldRegistry} and {@link Counterparts}.
 */
final class WorldAliases {
	private static final Comparator<Node> ORDER = Comparator.comparing(Node::toString);
	private static final WorldAliases NONE = new WorldAliases();

	private final Map<Node, Node> parent = new HashMap<>();
	private final Map<Node, Node> actors = new HashMap<>();

	/**
	 * The aliases of an evaluation that has none and never will.
	 *
	 * @return a shared instance, which {@link #merge} must not be called on
	 */
	static WorldAliases none() {
		return NONE;
	}

	/**
	 * A new, empty set of aliases.
	 *
	 * @return an instance to fill between the passes
	 */
	static WorldAliases create() {
		return new WorldAliases();
	}

	/**
	 * Whether no two names are one.
	 *
	 * @return true if the names stand for themselves
	 */
	boolean isEmpty() {
		return parent.isEmpty();
	}

	/**
	 * The representative of a name.
	 *
	 * @param name a graph name, or any term
	 * @return the smallest name of its class, the name itself when it is in no class
	 */
	Node canon(Node name) {
		if (parent.isEmpty()) {
			return name;
		}
		Node root = parent.get(name);
		return root == null ? name : root;
	}

	/**
	 * The names that are one with a name.
	 *
	 * @param name a graph name
	 * @return the members of its class, the name itself included, sorted
	 */
	List<Node> members(Node name) {
		Node root = canon(name);
		List<Node> members = new ArrayList<>();
		if (parent.isEmpty() || !parent.containsKey(root)) {
			members.add(name);
			return members;
		}
		parent.forEach((member, rep) -> {
			if (rep.equals(root)) {
				members.add(member);
			}
		});
		members.sort(ORDER);
		return members;
	}

	/**
	 * Records that the names of the classes are the same worlds. The classes are those of the identity of the reality, restricted by the
	 * caller to the names of worlds.
	 *
	 * @param classes groups of names that are one
	 * @return whether some name joined a class it was not in, which makes another pass necessary
	 */
	boolean merge(Collection<? extends Collection<Node>> classes) {
		if (this == NONE) {
			throw new IllegalStateException("the shared empty aliases cannot change");
		}
		boolean changed = false;
		for (Collection<Node> group : classes) {
			Set<Node> all = new TreeSet<>(ORDER);
			for (Node member : group) {
				all.add(member);
				all.add(canon(member));
			}
			// the members of the classes that the names already had join too
			for (Node member : new ArrayList<>(all)) {
				all.addAll(members(member));
			}
			if (all.size() < 2) {
				continue;
			}
			Node rep = all.iterator().next();
			for (Node member : all) {
				if (!rep.equals(parent.get(member))) {
					parent.put(member, rep);
					changed = true;
				}
			}
		}
		return changed;
	}

	/**
	 * The representative of a term as the actor of a world without a name: with transparency the reality's identity makes the actors that are one the same actor.
	 *
	 * @param actor the other end of a citing statement
	 * @return the smallest term of its class, the term itself when it is in no class
	 */
	Node actor(Node actor) {
		Node rep = actors.get(actor);
		return rep == null ? actor : rep;
	}

	/**
	 * Records the classes of the identity of the reality as classes of actors.
	 *
	 * @param identity the identity that holds in the reality, which holds in every world below it
	 * @return whether some term joined a class it was not in, which makes another pass necessary
	 */
	boolean mergeActors(Identity identity) {
		if (this == NONE) {
			throw new IllegalStateException("the shared empty aliases cannot change");
		}
		boolean changed = false;
		for (List<Node> group : identity.groups()) {
			Node rep = group.stream().min(ORDER).orElseThrow();
			for (Node member : group) {
				if (!rep.equals(actors.get(member)) && !rep.equals(member)) {
					actors.put(member, rep);
					changed = true;
				}
			}
		}
		return changed;
	}

	/**
	 * The groups of names of worlds that the identity of the reality makes one (transparency): the classes of the identity, cut to the
	 * names of the worlds that a statement cites by name, and only the groups that have at least two of them.
	 *
	 * @param identity the identity that holds in the reality
	 * @param reality the reality, with the worlds below it
	 * @return the groups of world names to give to {@link #merge}
	 */
	static List<List<Node>> worldsThatAreOne(Identity identity, DecWorld reality) {
		if (identity.isEmpty()) {
			return List.of();
		}
		// only the cognitive worlds, those that some statement cites: two names of plain graphs stay two graphs, as in Fuseki
		Set<Node> names = new HashSet<>();
		for (DecWorld world : reality.descendants()) {
			if (world.kind() == DecWorld.Kind.NAMED && world.isCited()) {
				names.addAll(world.origins());
			}
		}
		List<List<Node>> groups = new ArrayList<>();
		for (List<Node> group : identity.groups()) {
			List<Node> worlds = group.stream().filter(names::contains).toList();
			if (worlds.size() > 1) {
				groups.add(worlds);
			}
		}
		return groups;
	}
}
