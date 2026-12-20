/*
 * SPDX-License-Identifier: MIT
 * ContextIdentity.java - the identity that a world reads from the context it is cited in, and the worlds that read the identity of a world.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * Who reads the identity of whom, in the evaluation of {@link Permeation}. With {@code dec:useCounterparts false} (transparency) the {@code owl:sameAs} of a context holds in
 * the worlds it cites, and each world holds the identity of its own statements united with the one it inherits; with {@code auto} the worlds cited by a classic reification
 * (a node described by {@code rdf:subject}, {@code rdf:predicate} and {@code rdf:object}) read the content of their context instead. Without a live identity nothing is read and
 * the permeation costs what it costs.
 *
 * <p>State: the identity each world holds and the worlds that read each world; filled by {@link #register} before the first world is computed and by {@link #update} as the
 * worlds are. Used by one {@link Permeation}, under its lock.
 */
final class ContextIdentity {
	private final boolean transparent;
	private final boolean reified;
	/** The identity that each world holds and gives to the worlds it cites (transparency). */
	private final Map<DecWorld, Identity> held = new HashMap<>();
	/** For each world, the worlds that read its identity (transparency) or its content (reified citations). */
	private final Map<DecWorld, List<DecWorld>> readers = new HashMap<>();
	private DecWorld realityRoot;
	private DecWorld realityUnion;

	/**
	 * Creates the reading of one evaluation.
	 *
	 * @param identityLive whether the data can derive an identity at all ({@link Identity#mayDerive}); without it no world reads anything
	 * @param useCounterparts the effective {@code dec:useCounterparts}: with {@code false} the identity of a context holds in the worlds it cites, with {@code auto} in the
	 *        worlds cited by a classic reification
	 */
	ContextIdentity(boolean identityLive, UseCounterparts useCounterparts) {
		this.transparent = identityLive && useCounterparts == UseCounterparts.FALSE;
		this.reified = identityLive && useCounterparts == UseCounterparts.AUTO;
	}

	/**
	 * Says which worlds are the reality and the union of the epistemic worlds, whose identity the worlds of the reality read.
	 *
	 * @param root the default graph occurrence
	 * @param epistemicUnion the union of the epistemic worlds, or null
	 */
	void setReality(DecWorld root, DecWorld epistemicUnion) {
		realityRoot = root;
		realityUnion = epistemicUnion;
	}

	/** Whether any world reads an identity or the content of its context in this evaluation. */
	boolean active() {
		return transparent || reified;
	}

	/**
	 * Whether the readers of a world are woken by a change of its identity (transparency), and not by a growth of its content (the reified citations of {@code auto}).
	 *
	 * @return true with transparency
	 */
	boolean readsIdentity() {
		return transparent;
	}

	/**
	 * The identity that holds in the reality once evaluated: the classes of names that its statements make one. Empty unless transparency is on and the data say something
	 * about identity.
	 *
	 * @return the identity of the reality, and of the union of the epistemic worlds when there is one
	 */
	Identity realityIdentity() {
		return Identity.merge(held.getOrDefault(realityRoot, Identity.NONE), held.getOrDefault(realityUnion, Identity.NONE));
	}

	/**
	 * Whether a world reads its context: with transparency every world cited by a context, with {@code auto} the ones cited by a classic reification. The result of such a
	 * world depends on the context and is not kept for another occurrence.
	 *
	 * @param world a world of the tree
	 * @return true if its content depends on the context
	 */
	boolean reads(DecWorld world) {
		return world.context() != null && (transparent || (reified && isClassicReification(world)));
	}

	/**
	 * Notes that a world reads the worlds it takes the identity from, so they wake it when theirs changes.
	 *
	 * @param world a world of the tree
	 */
	void register(DecWorld world) {
		if (reads(world)) {
			for (DecWorld source : sourcesOf(world)) {
				readers.computeIfAbsent(source, k -> new ArrayList<>()).add(world);
			}
		}
	}

	/**
	 * The worlds whose identity or content a world reads: the context it is cited in and, for a world of the reality, the union of the epistemic worlds too.
	 *
	 * @param world a world of the tree
	 * @return the worlds, none if it reads nothing
	 */
	List<DecWorld> sourcesOf(DecWorld world) {
		if (!reads(world)) {
			return List.of();
		}
		DecWorld context = world.context();
		return context == realityRoot && realityUnion != null ? List.of(context, realityUnion) : List.of(context);
	}

	/**
	 * The worlds that read a world.
	 *
	 * @param world a world of the tree
	 * @return the readers, not to be changed
	 */
	List<DecWorld> readersOf(DecWorld world) {
		return readers.getOrDefault(world, List.of());
	}

	/**
	 * The identity that holds in the context of a world: what the worlds it reads give. Only the cognitive worlds have one: a graph that no statement cites is a plain graph, as in
	 * Fuseki, which still passes on to the worlds it cites the identity that holds in it.
	 *
	 * @param world a world of the tree
	 * @return the identity, or {@link Identity#NONE}
	 */
	Identity inheritedBy(DecWorld world) {
		if (!transparent || world.context() == null) {
			return Identity.NONE;
		}
		Identity inherited = Identity.NONE;
		for (DecWorld source : sourcesOf(world)) {
			inherited = Identity.merge(inherited, held.getOrDefault(source, Identity.NONE));
		}
		return inherited;
	}

	/**
	 * The identity under which the names of a world are replaced by the equal ones: the one it inherits when it is cited by a context, else none.
	 *
	 * @param world a world of the tree
	 * @param inherited what {@link #inheritedBy} gave for it
	 * @return the identity to apply
	 */
	Identity appliedTo(DecWorld world, Identity inherited) {
		return transparent && world.context() != null && world.isCited() ? inherited : Identity.NONE;
	}

	/**
	 * Whether a world is cited by a classic reification under {@code auto}, so that the statements its context says about it are part of its content.
	 *
	 * @param world a world of the tree
	 * @return true if {@link #addReifiedContents} applies
	 */
	boolean isReifiedHere(DecWorld world) {
		return reified && world.context() != null && isClassicReification(world);
	}

	/**
	 * Takes the identity that a world holds after it was computed: what its closure says (a statement of identity can follow from a functional property), not only what it
	 * starts from.
	 *
	 * @param world a world of the tree, computed
	 * @param inherited the identity it inherited
	 * @param declaredBlanks the blank nodes that the declared graphs hold
	 * @return true if the identity of the world is not the one it held, so its readers are computed again; always false without transparency
	 */
	boolean update(DecWorld world, Identity inherited, Set<Node> declaredBlanks) {
		if (!transparent) {
			return false;
		}
		List<Triple> sameAs = world.core().find(Node.ANY, DecUtils.OWL_SAME_AS, Node.ANY).filterKeep(t -> !DecUtils.isTrivial(t) && HandedOn.isHandedOn(t, declaredBlanks)).toList();
		Identity now = Identity.of(sameAs, inherited);
		return !now.equals(held.put(world, now));
	}

	/** Whether a world is cited as a classic reification (a node described by {@code rdf:subject}, {@code rdf:predicate} and {@code rdf:object}), not as a triple term. */
	private static boolean isClassicReification(DecWorld world) {
		return world.kind() == DecWorld.Kind.ANONYMOUS && world.origins().stream().anyMatch(node -> !node.isNodeTriple());
	}

	/**
	 * Adds to the content of a world cited by a classic reification the statements that the context says about it, as Jena does: the
	 * components of the reification are triples of the graph that describes it, so the closure of that graph can hold more than one subject
	 * (the name and the equal one) and the reification says each combination. What the backend of the context did not close stays as declared.
	 *
	 * @param world a world cited by a classic reification
	 * @param input the statements of the world, to which the combinations are added
	 */
	static void addReifiedContents(DecWorld world, Graph input) {
		Graph closure = world.context().core();
		if (closure == null) {
			return;
		}
		for (Node node : world.origins()) {
			if (node.isNodeTriple()) {
				continue;
			}
			List<Node> subjects = closure.find(node, DecUtils.RDF_SUBJECT, Node.ANY).mapWith(Triple::getObject).toList();
			List<Node> predicates = closure.find(node, DecUtils.RDF_PREDICATE, Node.ANY).mapWith(Triple::getObject).toList();
			List<Node> objects = closure.find(node, DecUtils.RDF_OBJECT, Node.ANY).mapWith(Triple::getObject).toList();
			for (Node s : subjects) {
				for (Node p : predicates) {
					for (Node o : objects) {
						if (!s.isLiteral() && p.isURI()) {
							input.add(Triple.create(s, p, o));
						}
					}
				}
			}
		}
	}
}
