/*
 * SPDX-License-Identifier: MIT
 * OnePassKit.java - test support for the slicing of the closures made with one run of the backend: the closures, and the oracle of a run that is not a function of the content.
 */
package org.w3id.conjectures;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * What the tests of the slicing of one run share. A run of Jena is not a function of the content of the graph (section 2.3 of {@code docs/paper/progetto-slicing-un-passaggio.md}, M2): the same
 * statements with other names, or one more statement, give a statement more or less, so the oracle of the completeness is the <em>stable</em> part: what Jena gives in every one of {@code k} runs on
 * copies of the world whose names have another prefix (the decision D1 of the PM). The blank nodes that the backend invents are compared by implication ({@link BlankHomomorphism}).
 */
final class OnePassKit {
	/** The prefixes of the names the runs of the oracle give the world, the first one is the one of the worlds of {@link SlicingDifferentialTest}. */
	static final String[] NAMESPACES = { "urn:example:slicing:", "urn:ex:permuted:", "http://x.org/", "urn:a:", "urn:example:zz:" };

	private OnePassKit() {
	}

	/** What one run, a fixed point and a run with the cut give for a world: the whole graph (the input and what the backend adds), or null if the backend does not settle or lacks a statement. */
	static Graph closure(Reasoner backend, Graph world, boolean slicing, boolean fixedPoint) {
		System.setProperty(Slicing.PROPERTY, String.valueOf(slicing));
		EvaluationStats.begin();
		try {
			Graph added = new BackendClosure(backend, new ClosureMemo().begin(), EvaluationStats.current(), fixedPoint).deducedByBackend(world);
			if (added == null) {
				return null;
			}
			Graph all = GraphFactory.createDefaultGraph();
			world.find().forEachRemaining(all::add);
			added.find().forEachRemaining(all::add);
			return all;
		} catch (IllegalStateException | StackOverflowError | org.apache.jena.reasoner.ReasonerException e) {
			return null;
		} finally {
			EvaluationStats.end();
		}
	}

	/** One run of the backend on a graph, as it is (a copy of what {@code createInfModel} gives). */
	static Graph run(Reasoner backend, Graph world) {
		Graph out = GraphFactory.createDefaultGraph();
		ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(world)).getGraph().find().forEachRemaining(out::add);
		return out;
	}

	/** The blank nodes of a world: constants, not what the backend invents. */
	static Set<Node> constants(Graph world) {
		Set<Node> constants = new HashSet<>();
		world.find().forEachRemaining(t -> {
			if (t.getSubject().isBlank()) {
				constants.add(t.getSubject());
			}
			if (t.getObject().isBlank()) {
				constants.add(t.getObject());
			}
		});
		return constants;
	}

	private static Node renamed(Node node, String from, String to) {
		return node.isURI() && node.getURI().startsWith(from) ? NodeFactory.createURI(to + node.getURI().substring(from.length())) : node;
	}

	/** A graph with the names that start with one prefix given another. */
	static Graph renamed(Iterable<Triple> triples, String from, String to) {
		Graph out = GraphFactory.createDefaultGraph();
		for (Triple t : triples) {
			out.add(Triple.create(renamed(t.getSubject(), from, to), renamed(t.getPredicate(), from, to), renamed(t.getObject(), from, to)));
		}
		return out;
	}

	/**
	 * What Jena gives for a world.
	 *
	 * @param single one run on the world as it is
	 * @param stableGround the statements without invented blank nodes that every run gives
	 * @param stableGroups the groups of invented blank nodes of {@code single} that have an image in the result of every run
	 */
	record Oracle(Set<Triple> single, Set<Triple> stableGround, List<List<Triple>> stableGroups) {
	}

	/**
	 * The runs of Jena on a world whose names have the prefix {@code namespace}, and on copies with the other prefixes of {@link #NAMESPACES}.
	 *
	 * @param backend the backend
	 * @param world the statements
	 * @param namespace the prefix of the names of the world
	 * @param runs how many runs (at most the number of prefixes)
	 * @return the oracle
	 */
	static Oracle oracle(Reasoner backend, Graph world, String namespace, int runs) {
		Set<Node> constants = constants(world);
		Graph first = run(backend, world);
		List<Set<Triple>> others = new ArrayList<>();
		int used = 0;
		for (String other : NAMESPACES) {
			if (used >= runs - 1) {
				break;
			}
			if (other.equals(namespace)) {
				continue;
			}
			used++;
			Graph moved = run(backend, renamed(world.find().toList(), namespace, other));
			others.add(renamed(moved.find().toList(), other, namespace).find().toSet());
		}
		Set<Triple> single = first.find().toSet();
		Set<Triple> ground = new LinkedHashSet<>();
		List<Triple> withBlanks = new ArrayList<>();
		for (Triple t : single) {
			if (variable(t.getSubject(), constants) || variable(t.getObject(), constants)) {
				withBlanks.add(t);
			} else if (others.stream().allMatch(o -> o.contains(t))) {
				ground.add(t);
			}
		}
		List<List<Triple>> stable = new ArrayList<>();
		for (List<Triple> group : groups(withBlanks, constants)) {
			if (others.stream().allMatch(o -> BlankHomomorphism.lost(group, o, constants).isEmpty())) {
				stable.add(group);
			}
		}
		return new Oracle(single, ground, stable);
	}

	private static boolean variable(Node node, Set<Node> constants) {
		return node.isBlank() && !constants.contains(node);
	}

	/** The statements with invented blank nodes, in groups of the ones that share a blank node. */
	static List<List<Triple>> groups(List<Triple> withBlanks, Set<Node> constants) {
		Map<Node, List<Triple>> byBlank = new HashMap<>();
		for (Triple t : withBlanks) {
			for (Node node : new Node[] { t.getSubject(), t.getObject() }) {
				if (variable(node, constants)) {
					byBlank.computeIfAbsent(node, k -> new ArrayList<>()).add(t);
				}
			}
		}
		List<List<Triple>> out = new ArrayList<>();
		Set<Node> done = new HashSet<>();
		for (Node blank : byBlank.keySet()) {
			if (!done.add(blank)) {
				continue;
			}
			Set<Triple> group = new LinkedHashSet<>();
			Deque<Node> work = new ArrayDeque<>(List.of(blank));
			while (!work.isEmpty()) {
				for (Triple t : byBlank.get(work.poll())) {
					group.add(t);
					for (Node other : new Node[] { t.getSubject(), t.getObject() }) {
						if (variable(other, constants) && done.add(other)) {
							work.add(other);
						}
					}
				}
			}
			out.add(new ArrayList<>(group));
		}
		return out;
	}

	/**
	 * What of the stable part of Jena a closure does not have.
	 *
	 * @param oracle the runs of Jena
	 * @param closure the closure to check (the input and what the backend adds)
	 * @param constants the blank nodes of the world
	 * @return the statements that are missing, empty if the closure holds the stable part
	 */
	static List<Triple> missingStable(Oracle oracle, Graph closure, Set<Node> constants) {
		List<Triple> missing = new ArrayList<>();
		for (Triple t : oracle.stableGround()) {
			if (!closure.contains(t)) {
				missing.add(t);
			}
		}
		Set<Triple> all = closure.find().toSet();
		for (List<Triple> group : oracle.stableGroups()) {
			missing.addAll(BlankHomomorphism.lost(group, all, constants));
		}
		return missing;
	}

	/** The statements of the single run of the oracle that a closure does not have, up to blank nodes, when they are not reflexive (an accident of the order of Jena, section 2.4 of the design). */
	static List<Triple> missingSingle(Oracle oracle, Graph closure, Set<Node> constants) {
		List<Triple> missing = new ArrayList<>();
		for (Triple t : oracle.single()) {
			if (!variable(t.getSubject(), constants) && !variable(t.getObject(), constants) && !closure.contains(t) && !t.getSubject().equals(t.getObject())) {
				missing.add(t);
			}
		}
		return missing;
	}

	/** Applies a function to the statements of a graph and gives a new graph. */
	static Graph map(Graph graph, UnaryOperator<Triple> f) {
		Graph out = GraphFactory.createDefaultGraph();
		graph.find().forEachRemaining(t -> out.add(f.apply(t)));
		return out;
	}
}
