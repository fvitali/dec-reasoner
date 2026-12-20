/*
 * SPDX-License-Identifier: MIT
 * WorldFragments.java - the OWL and SHACL fragments that the worlds hold or receive, as content of their closures.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.OWL_NS;
import static org.w3id.conjectures.DecUtils.RDF_TYPE;
import static org.w3id.conjectures.DecUtils.SHACL_NS;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * Tells, for the worlds of one evaluation, which SHACL shapes they have or receive and whether they hold or receive
 * OWL fragments (decision of 2026-11-26, "forme SHACL e frammenti OWL dentro i mondi"). The shapes written in the data
 * are content like any other and follow the permeation of the world they are written in (E06, PM-6-212-1/2/3): written in a world
 * they hold for that world; written in the default graph they hold for the reality and for the worlds that receive it; written in a shared
 * world they hold for every world that receives shared. So the shapes of a world are read from its closure ({@link DecWorld#core()}), which
 * already holds what it receives.
 *
 * <p>Only the worlds are a source of shapes, that is the graphs that a statement cites (with a cognitive predicate or a
 * direct type): a named graph that nobody cites is not, and it gives no report. The default
 * graph is a source of shapes when the data call dec:, as the reality is a world then; without dec: statements the reasoner
 * answers as a plain Fuseki does and the data hold no shapes. A triple is a "shape triple" when
 * its predicate is in the SHACL namespace or it types a node with a SHACL class. The shapes graph of a world is its
 * whole closure (so the lists and blank nodes that shapes use come along), and it exists only if the closure has some shape triple.
 *
 * <p>An OWL fragment is looked for in what a world declares, not in its closure, because an OWL backend fills every
 * closure with axioms of its own. A statement is an OWL fragment when its predicate or its object is in the OWL
 * namespace. A world has OWL fragments if it declares one, or if a world it receives from, at any distance, does.
 *
 * <p>State: the answers computed so far; one instance per evaluation, created by {@link Evaluation}
 * after the permeation. Realises the decision "forme SHACL e frammenti OWL dentro i mondi" of docs/architettura.md.
 */
final class WorldFragments {
	private final boolean anyShapes;
	private final Map<DecWorld, Graph> shapes = new HashMap<>();
	private final Map<Graph, Boolean> declaresOwl = new IdentityHashMap<>();

	/**
	 * Looks for shapes in the worlds below the default graph and, when the data call dec:, in the default graph. A world is a graph that
	 * some statement cites; a named graph that nobody cites is no world here ({@link DecWorld#isCited()}), whether or not the data call dec:
	 * The shapes of {@code dec:shapesFile} are not written in the data and are not affected.
	 *
	 * @param root the default graph occurrence, with its worlds built
	 * @param callsDec whether the data call dec: (then the default graph is a source of shapes)
	 */
	WorldFragments(DecWorld root, boolean callsDec) {
		// a graph of the data is the content of the occurrences of a world in every context that cites it: each graph is read once
		Set<Graph> graphs = Collections.newSetFromMap(new IdentityHashMap<>());
		root.descendants().stream().filter(DecWorld::isCited).forEach(world -> graphs.add(world.declared()));
		if (callsDec) {
			graphs.add(root.declared());
		}
		boolean found = false;
		for (Graph graph : graphs) {
			found |= graph.find().filterKeep(WorldFragments::isShapeTriple).hasNext();
		}
		anyShapes = found;
	}

	/**
	 * Tells whether any world below the default graph (or the default graph, when the data call dec:) declares a shape triple; when not, there are no shapes in the data.
	 *
	 * @return true if some world declares SHACL content
	 */
	boolean anyShapes() {
		return anyShapes;
	}

	/**
	 * The shapes a world has or receives: its closure, when it holds a shape triple.
	 *
	 * @param world a world, evaluated
	 * @return the graph to read the shapes from, or null when the world has no shape triple or nobody cites it
	 */
	Graph shapesOf(DecWorld world) {
		if (!anyShapes || !world.isCited()) {
			return null;
		}
		if (!shapes.containsKey(world)) {
			shapes.put(world, world.core().find().filterKeep(WorldFragments::isShapeTriple).hasNext() ? world.core() : null);
		}
		return shapes.get(world);
	}

	/**
	 * Tells what {@link #shapesOf} will answer for a world without reading its closure: the world index knows that the world has the shapes that every world of its level has ({@link WorldIndex}).
	 *
	 * @param world a world, evaluated
	 * @param hasShapes whether its closure holds a shape triple
	 */
	void seed(DecWorld world, boolean hasShapes) {
		if (anyShapes && world.isCited()) {
			shapes.put(world, hasShapes ? world.core() : null);
		}
	}

	/**
	 * Whether a world holds or receives OWL or SHACL fragments, which is what makes it worth validating by itself.
	 *
	 * @param world a world, evaluated
	 * @return true if it has shapes or declares (or receives from a world that declares) OWL vocabulary
	 */
	boolean hasFragments(DecWorld world) {
		return shapesOf(world) != null || receivesOwl(world, new HashSet<>());
	}

	/** Whether the world or a world it receives declares OWL content; the visited set stops the walk in cycles of receiving worlds. */
	private boolean receivesOwl(DecWorld world, Set<DecWorld> visited) {
		if (!visited.add(world)) {
			return false;
		}
		if (declaresOwl.computeIfAbsent(world.declared(), g -> g.find().filterKeep(WorldFragments::isOwlTriple).hasNext())) {
			return true;
		}
		return world.donors().stream().anyMatch(donor -> receivesOwl(donor, visited));
	}

	private static boolean isShapeTriple(Triple t) {
		return inNamespace(t.getPredicate(), SHACL_NS) || (t.getPredicate().equals(RDF_TYPE) && inNamespace(t.getObject(), SHACL_NS));
	}

	static boolean isOwlTriple(Triple t) {
		return inNamespace(t.getPredicate(), OWL_NS) || inNamespace(t.getObject(), OWL_NS);
	}

	private static boolean inNamespace(Node node, String namespace) {
		return node.isURI() && node.getURI().startsWith(namespace);
	}
}
