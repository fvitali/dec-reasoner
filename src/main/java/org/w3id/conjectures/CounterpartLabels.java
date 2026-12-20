/*
 * SPDX-License-Identifier: MIT
 * CounterpartLabels.java - the readable labels of the counterparts: who leads to each one, from the contexts of the tree.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Function;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.system.PrefixMap;

/**
 * The label of a counterpart, {@code "<graph> according to <agent>"}, and the ways the containers lead to it. Reads the tree and the contents of the
 * containers; it decides nothing about which occurrences are the same counterpart ({@link Counterparts}).
 */
final class CounterpartLabels {
	/** The labels of a counterpart that more contexts lead to are listed up to this many; the others are counted. */
	private static final int MAX_LABELS = 10;
	/**
	 * The ways that are kept for an occurrence, the smallest in order: the ways multiply with the depth of the tree (every agent of every level leads to the next), so a
	 * deep tree has more ways than anyone reads, and building them all costs more than the rest of the evaluation. Up to this many the label counts them exactly.
	 */
	static final int MAX_WAYS = 200;

	private final Declarations declarations;
	/** Computes the containers that were not computed with the others. */
	private final Permeation permeation;
	/** The prefixes the dataset knows; null when it knows none. */
	private final PrefixMap prefixes;
	/** The labels of an occurrence, once for each (the recursion goes up through the containers). */
	private final Map<DecWorld, Ways> alternatives = new HashMap<>();

	/**
	 * The ways that lead to a counterpart, sorted: all of them when there are at most {@link #MAX_WAYS}, else the smallest ones, which are enough to write the label.
	 *
	 * @param listed the ways kept
	 * @param complete whether no way was left out
	 */
	record Ways(SortedSet<String> listed, boolean complete) {
	}

	CounterpartLabels(Declarations declarations, Permeation permeation, PrefixMap prefixes) {
		this.declarations = declarations;
		this.permeation = permeation;
		this.prefixes = prefixes;
	}

	/**
	 * The readable label of a counterpart, in English: {@code "<graph> according to <agent>"}, with the agent that cites the graph in its container (the subject
	 * of the citation, or the object of a reverse one). When more agents lead to the same counterpart they are listed ({@code according to Harald, Ines}); when
	 * the same agent cites the graph from more containers, each is told apart by the container in parentheses; and the chain of containers composes
	 * ({@code ex:gazette according to Harald according to Alice}: Alice cites the world where Harald cites the gazette). The names are the abbreviated forms
	 * when the dataset has prefixes, else the IRIs. The ways are listed up to a limit, then counted.
	 */
	String label(Set<Node> forms, Ways ways) {
		String what = String.join(", ", forms.stream().map(this::render).sorted().toList());
		List<String> all = ways.listed().stream().filter(way -> !way.isEmpty()).toList();
		if (all.isEmpty()) {
			return what;
		}
		String more = (ways.complete() ? "" : "more than ") + (all.size() - MAX_LABELS);
		String listed = all.size() <= MAX_LABELS ? String.join(", ", all) : String.join(", ", all.subList(0, MAX_LABELS)) + " and " + more + " more";
		return what + " according to " + listed;
	}

	/** The ways the contexts lead to an occurrence ({@link #ways}), once for each. */
	private Ways viaContainers(DecWorld occurrence, CounterpartIndex known) {
		synchronized (alternatives) {
			Ways ways = alternatives.get(occurrence);
			if (ways != null) {
				return ways;
			}
		}
		List<DecWorld> containers = known.containers().getOrDefault(occurrence, List.of());
		Ways result;
		if (containers.size() < 2 || !occurrence.isPathsTold()) {
			result = ways(List.of(occurrence), known, Set.of());
		} else {
			// an occurrence that several contexts share where the data declare shared worlds stands for one occurrence for every path to it, each with its own container, whose ways are told on their own
			// (a container of the reality that the reality does not cite is a way when it is the only one of that path, not when another path has others)
			SortedSet<String> union = new TreeSet<>();
			boolean complete = true;
			for (DecWorld container : containers) {
				Ways one = ways(List.of(occurrence), known, Set.of(), world -> List.of(container));
				union.addAll(one.listed());
				complete &= one.complete();
			}
			while (union.size() > MAX_WAYS) {
				union.remove(union.last());
				complete = false;
			}
			result = new Ways(union, complete);
		}
		synchronized (alternatives) {
			alternatives.put(occurrence, result);
		}
		return result;
	}

	/**
	 * The ways the contexts lead to a counterpart, one for each agent that cites its graph in a container, from that agent up to the agent of the reality (empty when no
	 * agent cites it: a type declared by the container). A container of the reality's context that the reality itself does not cite is no way to a counterpart, unless
	 * there is no other; the counterpart cited inside itself is no context of its own either.
	 *
	 * @param members the occurrences that are the counterpart
	 * @param known the index of the tree
	 * @param left the occurrences whose containers are not told: the ones of the counterpart itself
	 * @return the ways, at most {@link #MAX_WAYS} (the smallest), and whether they are all
	 */
	Ways ways(List<DecWorld> members, CounterpartIndex known, Set<DecWorld> left) {
		return ways(members, known, left, member -> known.containers().getOrDefault(member, List.of()));
	}

	/** The ways, with the containers of each member given by {@code containersOf}. */
	private Ways ways(List<DecWorld> members, CounterpartIndex known, Set<DecWorld> left, Function<DecWorld, List<DecWorld>> containersOf) {
		SortedSet<String> ways = new TreeSet<>();
		boolean complete = true;
		for (boolean cited : new boolean[] { true, false }) {
			List<DecWorld[]> pairs = new ArrayList<>();
			Map<String, Set<String>> worldsOf = new HashMap<>();
			for (DecWorld member : members) {
				for (DecWorld container : containersOf.apply(member)) {
					if (!left.contains(container) && !(cited && isUncitedOfTheReality(container, known))) {
						pairs.add(new DecWorld[] { member, container });
						agentsOf(container, member).forEach(agent -> worldsOf.computeIfAbsent(agent, k -> new TreeSet<>()).add(nameOf(container)));
					}
				}
			}
			for (DecWorld[] pair : pairs) {
				List<String> who = new ArrayList<>();
				for (String agent : agentsOf(pair[1], pair[0])) {
					who.add(worldsOf.get(agent).size() > 1 ? agent + " (in " + nameOf(pair[1]) + ")" : agent);
				}
				if (who.isEmpty() && !pair[1].isReality()) {
					who.add("the world " + nameOf(pair[1]));
				}
				Ways above = pair[1].isReality() ? new Ways(new TreeSet<>(Set.of("")), true) : viaContainers(pair[1], known);
				complete &= above.complete();
				for (String agent : who.isEmpty() ? List.of("") : who) {
					for (String way : above.listed()) {
						ways.add(way.isEmpty() ? agent : agent + " according to " + way);
					}
				}
			}
			if (!ways.isEmpty()) {
				break;
			}
		}
		// the smallest ways of the whole are among the smallest of each part: for an agent the order of the ways follows the order of the ways above
		while (ways.size() > MAX_WAYS) {
			ways.remove(ways.last());
			complete = false;
		}
		return new Ways(ways, complete);
	}

	/** Whether a container is a world of the reality's context that the reality does not cite: it holds a graph of the dataset that only deeper citations make a world. */
	private boolean isUncitedOfTheReality(DecWorld container, CounterpartIndex known) {
		List<DecWorld> above = known.containers().getOrDefault(container, List.of());
		return above.size() == 1 && above.get(0).isReality() && agentsOf(above.get(0), container).isEmpty();
	}

	/** A world as the labels call it: the graph it stands for, in the form it is cited with. */
	private String nameOf(DecWorld world) {
		return world.isReality() ? "the reality" : render(world.origins().iterator().next());
	}

	/** The agents that cite an occurrence in its container: subjects of a direct cognitive statement about its graph, objects of a reverse one. */
	private SortedSet<String> agentsOf(DecWorld container, DecWorld occurrence) {
		SortedSet<String> agents = new TreeSet<>();
		if (occurrence.kind() == DecWorld.Kind.ANONYMOUS) {
			for (Triple citing : occurrence.citingStatements()) {
				agents.add(render(occurrence.origins().contains(citing.getObject()) ? citing.getSubject() : citing.getObject()));
			}
			return agents;
		}
		if (permeation != null) {
			permeation.ensure(container);
		}
		Graph content = container.core();
		if (content == null) {
			return agents;
		}
		for (Node form : occurrence.origins()) {
			for (Node predicate : declarations.cognitivePredicates()) {
				if (!declarations.forwardTypes(predicate).isEmpty()) {
					content.find(Node.ANY, predicate, form).forEachRemaining(t -> agents.add(render(t.getSubject())));
				}
				if (!declarations.reverseTypes(predicate).isEmpty()) {
					content.find(form, predicate, Node.ANY).forEachRemaining(t -> agents.add(render(t.getObject())));
				}
			}
		}
		return agents;
	}

	/** A term as the labels write it: the abbreviated form of an IRI when the dataset has a prefix for it, else the IRI. */
	private String render(Node node) {
		if (node.isURI()) {
			String abbreviated = prefixes == null ? null : prefixes.abbreviate(node.getURI());
			return abbreviated != null ? abbreviated : node.getURI();
		}
		if (node.isBlank()) {
			return "_:" + node.getBlankNodeLabel();
		}
		if (node.isLiteral()) {
			return node.getLiteralLexicalForm();
		}
		if (node.isNodeTriple()) {
			Triple t = node.getTriple();
			return "<<" + render(t.getSubject()) + " " + render(t.getPredicate()) + " " + render(t.getObject()) + ">>";
		}
		return node.toString();
	}
}
