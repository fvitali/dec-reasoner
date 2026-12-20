/*
 * SPDX-License-Identifier: MIT
 * Discovery.java - what an evaluation finds out by inference: predicate declarations and citations that nobody wrote.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.RDF_TYPE;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;

/**
 * The extra round of an evaluation (decisions of 2026-11-26 and 2026-11-27, PM-48, PM-50, PM-71-2; docs/architettura.md,
 * "Mondi scoperti per inferenza e dichiarazioni globali"). A declaration of a predicate
 * ({@code :p a dec:doxasticPredicate}) holds when it is true epistemically: written, in the reality or in a
 * world that is shared or epistemic there, directly or through the worlds that those receive; a citation (actor, cognitive predicate,
 * world) that the inference derives makes the world as a written one does. After a pass, {@link #widen} reads the declarations that the reality receives and the citations that the inference derived, and writes them as declared into the snapshot of the data that the evaluation owns; the
 * evaluation then runs again on the larger data, until nothing is added.
 *
 * <p>The reality also reads what it receives (principle of the user of 2026-11-27: the attributions have no order in time, the
 * evaluation is a fixed point, and what the reality holds, written, derived or received, counts as written): a citation that an epistemic or
 * shared world gives it makes the world it cites in the reality, in the next pass, as one written there ({@link #derivedCitations}).
 *
 * <p>A world does not become epistemic by what it says itself: the data grow from the declarations of the reality, so a
 * world is read for its declarations only once the declarations already there make it epistemic or shared, and a world that
 * would be epistemic only by a declaration of its own never is. Termination: the data only grow, by statements of the closure of
 * the data (finite: a statement with a blank node that the backend invented is never written), and the rounds are capped. The circles
 * are found on the data of each round, which already hold the derived citations, so they are blocked as the written ones.
 *
 * <p>The round is skipped when no rule can have produced anything: without a set of rules of the user or a schema axiom
 * in the data ({@link #mayDerive}) no citation is looked for in the closure of the worlds; a reality that receives nothing has no declaration to read. What the reality
 * receives is looked for with or without that: a received citation and a received declaration need no rule.
 *
 * <p>The nature of a world and of a predicate is read only from the explicit {@code rdf:type} statements with a DEC class, and from the use of the declared
 * predicates: an axiom that would give it indirectly is ignored ({@link IgnoredAxioms}), so there is no closure of the reality with such axioms to read
 * declarations from, and no type of a world derived by inference.
 *
 * <p>State: none (static functions); the data it widens belong to the evaluation. Called by {@link Evaluation}.
 */
final class Discovery {
	/** The most passes of one evaluation: a safety net, not reached when the derived statements are finite, as they are. */
	static final int MAX_ROUNDS = 64;
	private static final Set<String> NOT_AXIOMS = Set.of(DecUtils.RDFS_NS + "label", DecUtils.RDFS_NS + "comment",
		DecUtils.RDFS_NS + "seeAlso", DecUtils.RDFS_NS + "isDefinedBy");
	private static final Set<String> AXIOM_CLASSES = Set.of(DecUtils.OWL_NS + "FunctionalProperty", DecUtils.OWL_NS + "InverseFunctionalProperty",
		DecUtils.OWL_NS + "TransitiveProperty", DecUtils.OWL_NS + "SymmetricProperty");

	/** Not instantiable: the class only holds static functions. */
	private Discovery() {
	}

	/**
	 * Whether the inference can derive a declaration or a citation that nobody wrote: the base reasoner runs the rules of the user
	 * (any statement can then be derived), or the data hold an axiom of the schema that the standard reasoners apply (a statement
	 * of RDFS or OWL: sub-property, sub-class, domain, range, inverse, equivalence, sameAs, restrictions, functional, transitive
	 * and symmetric properties). With plain data the standard reasoners derive nothing but typings against their own vocabulary.
	 *
	 * @param backend the base reasoner of the evaluation
	 * @param snapshot the declared data
	 * @return true if the extra round may find something
	 */
	static boolean mayDerive(Reasoner backend, Evaluation.Snapshot snapshot) {
		return backend.getClass() == GenericRuleReasoner.class || hasAxiom(snapshot.reality())
			|| snapshot.named().values().stream().anyMatch(Discovery::hasAxiom);
	}

	static boolean hasAxiom(Graph graph) {
		return graph.find().filterKeep(Discovery::isAxiom).hasNext();
	}

	static boolean isAxiom(Triple t) {
		Node p = t.getPredicate();
		if (!p.isURI() || IgnoredAxioms.isIgnored(t)) {
			return false;
		}
		if (p.equals(RDF_TYPE)) {
			return t.getObject().isURI() && AXIOM_CLASSES.contains(t.getObject().getURI());
		}
		String uri = p.getURI();
		return (uri.startsWith(DecUtils.RDFS_NS) || uri.startsWith(DecUtils.OWL_NS)) && !NOT_AXIOMS.contains(uri);
	}

	/**
	 * Writes into the data what the evaluation just done found out: the declarations of predicates that the reality holds (it
	 * receives the epistemic and shared worlds, so what they say and derive is in it) and, if the inference can derive them, the
	 * citations derived in the reality and in the named worlds. A citation derived in a named world is kept for the occurrence it was
	 * derived in ({@link DerivedCitations}) and holds in the counterpart of that context only, not in the graph of the world: the
	 * contexts that cite the same graph stay independent. One derived in the reality is written into the reality.
	 *
	 * @param snapshot the data of the evaluation, the snapshot it may change
	 * @param registry the registry of the pass
	 * @param root the reality of the pass, evaluated
	 * @param declarations the global declarations of the pass
	 * @param mayDerive the result of {@link #mayDerive}
	 * @param derived where a citation derived in a named world is kept: it holds in the occurrence it was derived in, and in no other
	 * @return whether the data grew, and the evaluation has to run again
	 */
	static boolean widen(Evaluation.Snapshot snapshot, WorldRegistry registry, DecWorld root, Declarations declarations, boolean mayDerive, DerivedCitations derived) {
		boolean grew = false;
		List<DecWorld> realities = new ArrayList<>();
		realities.add(root);
		if (registry.epistemicUnion() != null) {
			realities.add(registry.epistemicUnion());
		}
		for (DecWorld reality : realities) {
			if (!reality.donors().isEmpty()) {
				// what the reality receives and keeps apart, a declaration of a predicate written in a world that gives to it, is read as if the reality wrote it
				grew |= addDeclarations(snapshot.reality(), reality.extras());
			}
		}
		for (Map.Entry<DecWorld, List<Triple>> entry : derivedCitations(snapshot, registry, root, declarations, mayDerive).entrySet()) {
			DecWorld world = entry.getKey();
			for (Triple t : entry.getValue()) {
				if (world.isReality()) {
					if (!snapshot.reality().contains(t)) {
						snapshot.reality().add(t);
						grew = true;
					}
				} else {
					grew |= derived.add(world.id(), world.origins().iterator().next(), t);
				}
			}
		}
		return grew;
	}

	/** The declarations of predicates that a graph holds, written ({@code rdf:type} with a DEC class of predicates; the lookups are in the index of the object). */
	private static Set<Triple> declarations(Graph graph) {
		Set<Triple> found = new LinkedHashSet<>();
		find(graph, RDF_TYPE, DecUtils.DECpredicateTypes.keySet(), found);
		find(graph, RDF_TYPE, DecUtils.DECReversePredicateTypes.keySet(), found);
		return found;
	}

	/** Adds to the reality the declarations of predicates that a graph holds and the reality does not. */
	private static boolean addDeclarations(Graph reality, Graph graph) {
		boolean grew = false;
		for (Triple t : declarations(graph)) {
			if (!reality.contains(t)) {
				reality.add(t);
				grew = true;
			}
		}
		return grew;
	}

	/** Collects the statements of a graph with a predicate and one of the objects given. */
	private static void find(Graph graph, Node predicate, Set<String> objects, Collection<Triple> found) {
		for (String object : objects) {
			graph.find(Node.ANY, predicate, NodeFactory.createURI(object)).forEachRemaining(found::add);
		}
	}

	/**
	 * The citations that the reality and the worlds hold and that nobody wrote (decisions of 2026-11-26 and 2026-11-27, PM-48, PM-50,
	 * and the principle of the user of 2026-11-27: the answer is a fixed point with no order in time, and what the reality
	 * holds at the fixed point, written, derived or received, counts as written). Statements with a governing predicate, or a direct type
	 * declaration of a world, that the closure of a context holds, that it does not declare and that make something new in the context:
	 * a world that is not there yet, or a type it does not have.
	 *
	 * <ul>
	 * <li>The reality (and the union of the epistemic worlds, which counts as the reality) reads what it derives and what it receives
	 * from its donors, whether or not the data can derive anything: a citation received from an epistemic world makes the world it
	 * cites in the reality as one written there. The declared statements of the donors are read by the registry in the same pass
	 * ({@link WorldRegistry#readByReality}), and those that lead back into a circle of the donor make no world ({@link WorldRegistry#closesCircle});
	 * what is left here is what the inference derived or the chains the registry does not follow. With the classic reification the components of the reified statement are written
	 * together with the citation, since they are what makes the node a reification.</li>
	 * <li>The named worlds read only what they derive, and only when the inference can derive something: what a world receives it does
	 * not read here, its donors are where the statement is declared or derived, and the world already reads it as a counterpart in its own
	 * context ({@link WorldRegistry}, "received" attributions), which receives and does not give, so that a circle stays cut.
	 * Only the reality and the named worlds read them, in every occurrence (a world without a name is content, and a circular counterpart is shown as
	 * declared).</li>
	 * </ul>
	 *
	 * A statement with a blank node that the backend invented is left out, since it would be a new node at every round.
	 *
	 * @return the statements to add, for the reality or a named world (the union of the epistemic worlds counts as the reality)
	 */
	private static Map<DecWorld, List<Triple>> derivedCitations(Evaluation.Snapshot snapshot, WorldRegistry registry, DecWorld root,
		Declarations declarations, boolean mayDerive) {
		Set<Node> declaredBlanks = new HashSet<>();
		snapshot.reality().find().forEachRemaining(t -> Permeation.collectBlanks(t, declaredBlanks));
		snapshot.named().values().forEach(graph -> graph.find().forEachRemaining(t -> Permeation.collectBlanks(t, declaredBlanks)));
		List<DecWorld> sources = new ArrayList<>();
		sources.add(root);
		if (registry.epistemicUnion() != null) {
			sources.add(registry.epistemicUnion());
		}
		if (mayDerive) {
			for (DecWorld world : root.descendants()) {
				if (world.kind() == DecWorld.Kind.NAMED && !world.isCircular() && world.core() != null) {
					sources.add(world);
				}
			}
		}
		Map<DecWorld, List<Triple>> derived = new LinkedHashMap<>();
		for (DecWorld source : sources) {
			boolean reality = source.isReality();
			if (!mayDerive && source.donors().isEmpty()) {
				continue;
			}
			DecWorld context = source == registry.epistemicUnion() ? root : source;
			for (Triple t : citingTriples(readOf(source, reality), declarations)) {
				if (reality && (registry.closesCircle(t) || registry.readByReality(t))) {
					continue;
				}
				if (DecUtils.isTrivial(t) || source.declared().contains(t) || context.declared().contains(t) || !HandedOn.isHandedOn(t, declaredBlanks)
					|| (!reality && source.donors().stream().anyMatch(donor -> donor.core().contains(t))) || !registry.makesSomethingNew(context, t)) {
					continue;
				}
				List<Triple> list = derived.computeIfAbsent(context, k -> new ArrayList<>());
				if (!list.contains(t)) {
					list.add(t);
					if (reality) {
						addReificationOf(t.getSubject(), source.core(), list);
						addReificationOf(t.getObject(), source.core(), list);
					}
				}
			}
		}
		return derived;
	}

	/**
	 * What of a world's core the derived citations are looked for in. A world that receives the closed reality as a shared layer ({@link DecWorld#base()}) holds every citation of the reality
	 * and the loop below leaves out a statement that a donor holds, the reality being one: reading the layers of the reality again for each of the worlds that receive it (thousands, each time
	 * the reality has thousands of citations) found nothing but what that test left out. Only what the world owns ({@link DecWorld#delta()}) can pass it, in the same order.
	 */
	private static Graph readOf(DecWorld source, boolean reality) {
		if (reality || source.base() == null || !SharedReality.enabled()) {
			return source.core();
		}
		for (DecWorld donor : source.donors()) {
			if (donor.isReality() && donor.core() == source.base()) {
				return source.delta();
			}
		}
		return source.core();
	}

	/** Adds to the list the components of the complete reification that a graph describes for a node ({@code rdf:subject}, {@code rdf:predicate}, {@code rdf:object}), if it describes one. */
	private static void addReificationOf(Node node, Graph graph, List<Triple> list) {
		if (node.isNodeTriple() || node.isLiteral()) {
			return;
		}
		List<Triple> parts = new ArrayList<>(3);
		for (Node slot : List.of(DecUtils.RDF_SUBJECT, DecUtils.RDF_PREDICATE, DecUtils.RDF_OBJECT)) {
			List<Triple> found = graph.find(node, slot, Node.ANY).toList();
			if (found.isEmpty()) {
				return;
			}
			parts.addAll(found);
		}
		parts.stream().filter(part -> !list.contains(part)).forEach(list::add);
	}

	/** The statements of a graph that have the shape of a citation, found through the index of the cognitive predicates. */
	private static List<Triple> citingTriples(Graph core, Declarations declarations) {
		List<Triple> found = new ArrayList<>();
		for (Node predicate : declarations.cognitivePredicates()) {
			core.find(Node.ANY, predicate, Node.ANY).forEachRemaining(found::add);
		}
		return found;
	}
}
