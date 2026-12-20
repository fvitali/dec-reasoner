/*
 * SPDX-License-Identifier: MIT
 * CitationCircles.java - finds the groups of worlds that cite each other, before any counterpart is built.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

import org.w3id.conjectures.Citations.Citation;

/**
 * The model of the citations between worlds and the circles found on it (decision PM-60-1, docs/architettura.md, voce Circoli). The model has one
 * node for each named graph and for each form a world without a name is cited with under an owner, and an arc from a node to every world its
 * content cites, declared or received by permeation. The circles are the strongly connected components of more than one node and the nodes that
 * cite themselves; the registry asks, for a world, which group it belongs to ({@link #groupOf}) and builds a circular counterpart where a citation
 * would go into the same group a second time.
 *
 * <p>State: the groups found, filled by {@link #find} and not changed afterwards; the declarations, the named graphs, what the earlier passes
 * derived, the reader of the citations and the type of the default graph that the search needs. One instance per pass, created by
 * {@link WorldRegistry}. Nothing static.
 */
final class CitationCircles {
	private final Declarations declarations;
	private final Map<Node, Graph> named;
	/** The citations derived in the occurrences of the worlds, which the model counts for every context. */
	private final DerivedCitations derived;
	private final WorldAliases aliases;
	private final Citations citations;
	private final Deadline deadline;
	/** The type of the default graph: epistemic, doxastic or verbatim. */
	private final String defaultGraphType;
	/** The group each world of a circle of citations belongs to (worlds with the same number are in the same group); the others are absent. */
	private final Map<Node, Integer> circleOf = new HashMap<>();
	/** The same on the statements that the graphs declare only: the circles that the data write, which a received citation does not make; what a shared world declares counts as written in every world that receives it. */
	private final Map<Node, Integer> declaredCircleOf = new HashMap<>();
	/** The citing statements each node of the model writes (graph content, derived citations, and what the shared worlds it receives declare): the arcs of the written circles. Empty when no circle is written. */
	private Map<Node, Set<Triple>> writtenBy = Map.of();
	/** The groups of declared citations that hold a negation written in the worlds: a delusional citation between two of their worlds. Only these are suspended. */
	private final Set<Integer> negatedGroups = new HashSet<>();
	/** The suspended groups each written citing statement is an arc of, by statement: a world outside the group that receives the statement does not read it either. */
	private final Map<Triple, Set<Integer>> suspendedStatements = new HashMap<>();
	/** The citing statements of the worlds that give to the reality which cite a world without a name of their own circle ({@link #closesForReality}). */
	private final Set<Triple> closing = new HashSet<>();
	private static final Node DELUSIONAL = org.apache.jena.graph.NodeFactory.createURI(DecUtils.delusionalWorld);

	/**
	 * Creates the search for one pass.
	 *
	 * @param declarations the global declarations, which say which statements are citations and which are kept apart
	 * @param named the declared named graphs, by name
	 * @param derived what the earlier passes derived in each occurrence
	 * @param aliases the names of worlds that are one world
	 * @param citations the reader of the citations of the data
	 * @param defaultGraphType the type of the default graph: {@code epistemic}, {@code doxastic} or {@code verbatim}
	 * @param deadline the time cap of the request, checked at every step of the model
	 */
	CitationCircles(Declarations declarations, Map<Node, Graph> named, DerivedCitations derived, WorldAliases aliases, Citations citations,
			String defaultGraphType, Deadline deadline) {
		this.declarations = declarations;
		this.named = named;
		this.derived = derived;
		this.aliases = aliases;
		this.citations = citations;
		this.defaultGraphType = defaultGraphType;
		this.deadline = deadline;
	}

	/**
	 * The group of citations a node of the model belongs to.
	 *
	 * @param node a graph name (its representative) or the model node of a world without a name
	 * @return the number of the group, or null if the node is in no circle
	 */
	Integer groupOf(Node node) {
		return circleOf.get(node);
	}

	/**
	 * The group of citations a node belongs to when only the statements that the graphs declare count: a world re-enters its own chain of
	 * graph names through a citation that the data write, not through one that the permeation hands down (the received citations of a conjecture
	 * lead to the worlds of its own chain, and that is no circle). The citations of the shared worlds are written in every world below them, so they count.
	 *
	 * @param node a graph name (its representative) or the model node of a world without a name
	 * @return the number of the group, or null if the node is in no circle of declared citations
	 */
	Integer declaredGroupOf(Node node) {
		return declaredCircleOf.get(node);
	}

	/**
	 * Whether the reality, which receives a statement from a world of a circle, would take the second step inside the group by reading it
	 * (decision of the user of 2026-11-27: a loop is recognised as soon as a citation leads into a group already crossed, not after the tree is
	 * expanded): the statement is declared by a graph that gives to the reality and belongs to a circle, and cites a world without a name that is in the
	 * same circle. The reality has crossed the group through that graph, so the world would be a circular counterpart and the statement
	 * stays as declared, in the graph and in the answer, without a world of its own in the reality. The worlds with a name are not concerned:
	 * they are worlds of the reality in any case, and not circular.
	 *
	 * @param t a citing statement, declared in the reality or received by it
	 * @return true if the reality gets no world from it
	 */
	boolean closesForReality(Triple t) {
		return closing.contains(t);
	}

	/**
	 * Whether some circle is suspended: a group of worlds closed by citations that the worlds write, with a negation inside (a delusional citation between two of its
	 * worlds). The data of most datasets have none, and the registry then does nothing more than before.
	 *
	 * @return true if some group of declared citations holds a negation
	 */
	boolean hasWrittenCircles() {
		return !negatedGroups.isEmpty();
	}

	/**
	 * Whether a world is in a suspended circle: its graph is in a group of declared citations of at least two worlds that holds a negation. The whole strongly connected group is
	 * suspended, so two cycles that share a world are one group and are both suspended when one has the negation.
	 *
	 * @param node a graph name (its representative) or the model node of a world without a name
	 * @return true if the citations of the group are not evaluated
	 */
	boolean isSuspended(Node node) {
		Integer group = declaredCircleOf.get(node);
		return group != null && negatedGroups.contains(group);
	}

	/**
	 * Whether a citation is an arc of a suspended circle: the statement is written in the graph the citation is read in (or declared by a shared world that graph
	 * receives), the world that cites and the world that is cited are in the same group of declared citations, and that group holds a negation. A citation that the reality writes, or
	 * that a world receives from the reality or from another world by permeation, is not: the reality is only the root of the model, and a conjecture that receives the whole
	 * reality cites the other conjectures without any paradox (the Modigliani heads); and a circle without a negation (Harald and the Gazette) is not a paradox either.
	 *
	 * @param from the model node of the world whose content holds the statement (a graph name, or the node of a world without a name)
	 * @param statement the citing statement
	 * @param to the model node of the world it cites
	 * @return true if the citation closes a suspended circle and must not be evaluated
	 */
	boolean isWrittenArc(Node from, Triple statement, Node to) {
		Integer group = declaredCircleOf.get(from);
		return group != null && negatedGroups.contains(group) && group.equals(declaredCircleOf.get(to)) && writtenBy.getOrDefault(from, Set.of()).contains(statement);
	}

	/**
	 * Whether a statement that a world receives, from a donor, is a citation of a suspended circle that the donor writes: the reality that reads what an epistemic world of
	 * the circle gives it, or a container that receives it, does not make the world it cites a world of its own either, or the content of the circle would rise through it.
	 *
	 * @param statement the citing statement the world receives
	 * @param to the model node of the world it cites
	 * @return true if the statement is written in a world of the suspended group that the cited world is in
	 */
	boolean isSuspendedStatement(Triple statement, Node to) {
		Integer group = declaredCircleOf.get(to);
		return group != null && suspendedStatements.getOrDefault(statement, Set.of()).contains(group);
	}

	/**
	 * Whether a written statement is a negation inside the group: a citation with a delusional predicate between two worlds of the group (the world that cites may be the one cited, in
	 * a group of more worlds), or {@code :x a dec:delusionalWorld} written in a world of the group about another world of the group.
	 */
	private boolean negates(Triple t, Node from, Node owner, Integer group) {
		if (t.getPredicate().equals(DecUtils.RDF_TYPE) && t.getObject().equals(DELUSIONAL)) {
			Node cited = aliases.canon(t.getSubject());
			return !cited.equals(from) && group.equals(declaredCircleOf.get(cited));
		}
		if (!declarations.delusionalForward().contains(t.getPredicate()) && !declarations.delusionalReverse().contains(t.getPredicate())) {
			return false;
		}
		for (Citation citation : citations.of(t, owner)) {
			if (group.equals(declaredCircleOf.get(Citations.modelNode(owner, citation)))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Finds the circles on the graph of the citations between the named graphs, before any counterpart is built. An arc goes from a
	 * graph to every world it cites in the content it declares and in the content it receives by permeation. The circles
	 * are the strongly connected components of more than one world, and the worlds that cite themselves (Tarjan,
	 * without recursion, so a long chain of graphs cannot exhaust the stack). Fills the groups of {@code circleOf}.
	 *
	 * <p>What a graph receives depends on the types it has, which depend on the citations, so the citing statements of each
	 * graph are followed to a fixed point on a model with one node per graph and not per context: a graph holds the union of
	 * what it holds in every context it is cited in. That is a superset of what any one context holds, so a
	 * chain of contexts cannot come back to a group more than one step, whatever the occurrence.
	 * The cost is polynomial in the number of graphs and does not depend on the depth of the tree.
	 *
	 * @param reality the declared default graph
	 */
	private Map<Node, Set<Triple>> lastCites;
	private Set<Triple> lastRealityCiting;
	private Map<SortedSet<String>, Node> lastTwins = Map.of();

	void find(Graph reality) {
		boolean classes = aliases.isEmpty() && derived.isEmpty() && !Boolean.getBoolean("dec.noCircleClasses");
		CitationModel model;
		Set<Node> skipped;
		while (true) {
			model = new CitationModel();
			// which contexts are above which matters only for the shared worlds a context holds among its worlds; the model that shares sets is made again when there are some
			model.trackParents = !classes;
			model.separate = !"epistemic".equals(defaultGraphType);
			Set<Node> graphs = new LinkedHashSet<>(named.keySet());
			graphs.addAll(derived.names());
			for (Node member : graphs) {
				// the names that are one world are one node of the model, which holds the union of what each name holds
				Node name = aliases.canon(member);
				Set<Triple> cites = model.holds.computeIfAbsent(name, k -> new HashSet<>());
				// what any occurrence derived counts for every context: the model is a superset of each one
				for (Graph source : new Graph[] { named.get(member), derived.ofName(member) }) {
					if (source != null) {
						citingIn(source, cites);
					}
				}
				model.declares.computeIfAbsent(name, k -> new HashSet<>()).addAll(cites);
				model.declaresInCircles.computeIfAbsent(name, k -> new HashSet<>()).addAll(cites);
			}
			CitationModel built = model;
			Set<Triple> realityCiting = new HashSet<>();
			citingIn(reality, realityCiting);
			built.realityDeclares.addAll(realityCiting);
			built.realityHolds.addAll(realityCiting);
			Map<Node, Set<Triple>> graphCites = new HashMap<>(model.declares);
			if (classes && !describesReifications(reality) && adoptPrevious(graphCites, realityCiting)) {
				return;
			}
			lastCites = graphCites;
			lastRealityCiting = realityCiting;
			EvaluationStats.mark("circles: model built");
			skipped = classes ? aliasClasses(model) : Set.of();
			EvaluationStats.mark("circles: classes " + skipped.size() + " of " + model.holds.size());
			boolean grew = true;
			while (grew) {
				deadline.check();
				EvaluationStats.mark("circles: round");
				grew = settle(null, model);
				for (Node context : new ArrayList<>(model.holds.keySet())) {
					if (!skipped.contains(context)) {
						grew |= settle(context, model);
					}
				}
			}
			if (classes && !model.sharedOf.isEmpty()) {
				// a world below the reality holds a shared world among the worlds it cites: which contexts are above which matters, and the worlds that share a set are not told apart: the model is made again
				classes = false;
				continue;
			}
			break;
		}
		EvaluationStats.mark("circles: fixed point");
		// the arcs of the graph of the citations: a world gives the same arcs as another that shares its set of statements
		Map<Node, List<Node>> successors = new HashMap<>();
		Map<Set<Triple>, List<Node>> sharedArcs = new java.util.IdentityHashMap<>();
		for (Map.Entry<Node, Set<Triple>> graph : model.holds.entrySet()) {
			Node owner = model.ownerOf.getOrDefault(graph.getKey(), graph.getKey());
			boolean shares = skipped.contains(graph.getKey()) || sharedSet(model, graph.getValue());
			List<Node> out = shares ? sharedArcs.get(graph.getValue()) : null;
			if (out == null) {
				out = new ArrayList<>();
				for (Triple t : graph.getValue().stream().sorted(Comparator.comparing(Triple::toString)).toList()) {
					for (Citation citation : citations.of(t, owner)) {
						out.add(Citations.modelNode(owner, citation));
					}
				}
				if (shares) {
					sharedArcs.put(graph.getValue(), out);
				}
			}
			if (!out.isEmpty()) {
				successors.put(graph.getKey(), out);
			}
		}
		EvaluationStats.mark("circles: arcs");
		List<Node> arcOwners = new ArrayList<>(successors.keySet());
		arcOwners.sort(Comparator.comparing(Node::toString));
		int groupNumber = 0;
		for (List<Node> component : StrongComponents.of(arcOwners, successors)) {
			boolean selfCiting = component.size() == 1 && successors.getOrDefault(component.get(0), List.of()).contains(component.get(0));
			if (component.size() > 1 || selfCiting) {
				groupNumber++;
				for (Node world : component) {
					circleOf.put(world, groupNumber);
				}
			}
		}
		EvaluationStats.mark("circles: components");
		Map<Node, List<Node>> declaredSuccessors = new HashMap<>();
		for (Map.Entry<Node, Set<Triple>> graph : model.declaresInCircles.entrySet()) {
			Node owner = model.ownerOf.getOrDefault(graph.getKey(), graph.getKey());
			for (Triple t : graph.getValue().stream().sorted(Comparator.comparing(Triple::toString)).toList()) {
				for (Citation citation : citations.of(t, owner)) {
					declaredSuccessors.computeIfAbsent(graph.getKey(), k -> new ArrayList<>()).add(Citations.modelNode(owner, citation));
				}
			}
		}
		List<Node> declaring = new ArrayList<>(declaredSuccessors.keySet());
		declaring.sort(Comparator.comparing(Node::toString));
		int declaredNumber = 0;
		Map<Integer, Integer> declaredSize = new HashMap<>();
		for (List<Node> component : StrongComponents.of(declaring, declaredSuccessors)) {
			boolean selfCiting = component.size() == 1 && declaredSuccessors.getOrDefault(component.get(0), List.of()).contains(component.get(0));
			if (component.size() > 1 || selfCiting) {
				declaredNumber++;
				declaredSize.put(declaredNumber, component.size());
				for (Node world : component) {
					declaredCircleOf.put(world, declaredNumber);
				}
			}
		}
		for (Map.Entry<Node, Set<Triple>> graph : model.declaresInCircles.entrySet()) {
			// a group of one world that cites itself is the liar of one world, which DeclaredDelusions marks: here only the groups of two worlds or more
			Integer group = declaredCircleOf.get(graph.getKey());
			if (group == null || declaredSize.get(group) < 2 || negatedGroups.contains(group)) {
				continue;
			}
			Node owner = model.ownerOf.getOrDefault(graph.getKey(), graph.getKey());
			for (Triple t : graph.getValue()) {
				if (negates(t, graph.getKey(), owner, group)) {
					negatedGroups.add(group);
					break;
				}
			}
		}
		if (!negatedGroups.isEmpty()) {
			writtenBy = model.declaresInCircles;
			for (Map.Entry<Node, Set<Triple>> graph : writtenBy.entrySet()) {
				Integer group = declaredCircleOf.get(graph.getKey());
				if (group != null && negatedGroups.contains(group)) {
					for (Triple t : graph.getValue()) {
						suspendedStatements.computeIfAbsent(t, k -> new HashSet<>()).add(group);
					}
				}
			}
		}
		EvaluationStats.mark("circles: declared components");
		for (Node giver : model.givers) {
			Integer group = circleOf.get(giver);
			Node owner = model.ownerOf.getOrDefault(giver, giver);
			if (group == null) {
				continue;
			}
			for (Triple t : model.declares.getOrDefault(giver, Set.of())) {
				for (Citation citation : citations.of(t, owner)) {
					if (citation.name() == null && group.equals(circleOf.get(Citations.modelNode(owner, citation)))) {
						closing.add(t);
					}
				}
			}
		}
		previous = classes && lastCites != null && !describesReifications(reality)
			? new Previous(declarations, defaultGraphType, lastCites, lastRealityCiting, model.twins, circleOf, declaredCircleOf, negatedGroups, writtenBy, suspendedStatements, closing) : null;
	}

	/** Whether the reality or a graph describes a reification (a node with {@code rdf:subject}, {@code rdf:predicate} or {@code rdf:object}): what a statement cites then depends on the graph it is read in. */
	private boolean describesReifications(Graph reality) {
		if (reality.contains(Node.ANY, DecUtils.RDF_SUBJECT, Node.ANY) || reality.contains(Node.ANY, DecUtils.RDF_PREDICATE, Node.ANY) || reality.contains(Node.ANY, DecUtils.RDF_OBJECT, Node.ANY)) {
			return true;
		}
		for (Graph graph : named.values()) {
			if (graph.contains(Node.ANY, DecUtils.RDF_SUBJECT, Node.ANY) || graph.contains(Node.ANY, DecUtils.RDF_PREDICATE, Node.ANY) || graph.contains(Node.ANY, DecUtils.RDF_OBJECT, Node.ANY)) {
				return true;
			}
		}
		return false;
	}

	/** What the last search found, for the next one when the graph of the citations did not change but for worlds that are twins of worlds it had. */
	private record Previous(Declarations declarations, String defaultGraphType, Map<Node, Set<Triple>> cites, Set<Triple> realityCiting, Map<SortedSet<String>, Node> twins,
		Map<Node, Integer> circleOf, Map<Node, Integer> declaredCircleOf, Set<Integer> negatedGroups, Map<Node, Set<Triple>> writtenBy, Map<Triple, Set<Integer>> suspended, Set<Triple> closing) {
	}

	private static volatile Previous previous;
	private static final java.util.concurrent.atomic.AtomicInteger TAKEN = new java.util.concurrent.atomic.AtomicInteger();

	/** @return how many searches took the result of the last one ({@link #adoptPrevious}) */
	static int taken() {
		return TAKEN.get();
	}

	/** Forgets what the last search found; for the tests, which compare a search with a search from nothing. */
	static void forgetPrevious() {
		previous = null;
	}

	/**
	 * Takes the result of the last search when this one has the same graph of citations plus worlds that cite nothing and are cited by one new statement of the reality each, with the types
	 * of a world the model cannot tell apart from another that the last search had (its twin): a twin has the arcs of its twin, so it joins the group of its twin (or none), and no group,
	 * circle or suspended citation of the others changes. A world that is new and cites something, a statement that goes away or changes, other declarations, a world of another kind:
	 * the search is made again.
	 *
	 * @param cites the citing statements of each named graph
	 * @param realityCiting the citing statements of the reality
	 * @return whether the result was taken
	 */
	private boolean adoptPrevious(Map<Node, Set<Triple>> cites, Set<Triple> realityCiting) {
		Previous before = previous;
		if (before == null || !before.defaultGraphType().equals(defaultGraphType) || !before.declarations().sameAs(declarations) || !realityCiting.containsAll(before.realityCiting())) {
			return false;
		}
		for (Map.Entry<Node, Set<Triple>> old : before.cites().entrySet()) {
			Set<Triple> now = cites.get(old.getKey());
			if (now == null || !now.equals(old.getValue())) {
				return false;
			}
		}
		Set<Node> added = new HashSet<>(cites.keySet());
		added.removeAll(before.cites().keySet());
		for (Node world : added) {
			Graph graph = named.get(world);
			if (!cites.get(world).isEmpty() || graph == null || graph.contains(Node.ANY, DecUtils.RDF_SUBJECT, Node.ANY) || graph.contains(Node.ANY, DecUtils.RDF_PREDICATE, Node.ANY)
				|| graph.contains(Node.ANY, DecUtils.RDF_OBJECT, Node.ANY)) {
				return false;
			}
		}
		Set<Triple> more = new HashSet<>(realityCiting);
		more.removeAll(before.realityCiting());
		Map<Node, SortedSet<String>> types = new HashMap<>();
		for (Triple t : more) {
			int cited = 0;
			for (Citation citation : citations.of(t, Citations.REALITY_OWNER)) {
				if (citation.name() == null || !added.contains(citation.name())) {
					return false;
				}
				types.computeIfAbsent(citation.name(), k -> new TreeSet<>()).add(citation.type());
				cited++;
			}
			if (cited != 1) {
				return false;
			}
		}
		Map<Node, Node> twinOf = new HashMap<>();
		for (Node world : added) {
			SortedSet<String> kind = types.getOrDefault(world, new TreeSet<>());
			Node twin = allowedKind(kind) ? before.twins().get(kind) : null;
			if (twin == null) {
				return false;
			}
			twinOf.put(world, twin);
		}
		circleOf.putAll(before.circleOf());
		declaredCircleOf.putAll(before.declaredCircleOf());
		negatedGroups.addAll(before.negatedGroups());
		writtenBy = before.writtenBy();
		suspendedStatements.putAll(before.suspended());
		closing.addAll(before.closing());
		twinOf.forEach((world, twin) -> {
			if (before.circleOf().get(twin) != null) {
				circleOf.put(world, before.circleOf().get(twin));
			}
			if (before.declaredCircleOf().get(twin) != null) {
				declaredCircleOf.put(world, before.declaredCircleOf().get(twin));
			}
		});
		previous = new Previous(declarations, defaultGraphType, cites, realityCiting, before.twins(), circleOf, declaredCircleOf, negatedGroups, writtenBy, suspendedStatements, closing);
		TAKEN.incrementAndGet();
		EvaluationStats.mark("circles: taken from the last search");
		return true;
	}

	private static boolean allowedKind(Set<String> types) {
		return types.isEmpty() || Set.of("doxastic").equals(types) || Set.of("conjectural").equals(types) || Set.of("verbatim").equals(types) || Set.of("conjectural", "doxastic").equals(types);
	}

	/**
	 * The statements of a graph that have the shape of a citation ({@link Citations#isCitingShape}), found through the index of the predicates and of the objects of the type declarations: what
	 * the graph holds that is not a citation is not read (a graph of a million statements has few).
	 */
	private void citingIn(Graph graph, Set<Triple> into) {
		for (Node predicate : declarations.cognitivePredicates()) {
			graph.find(Node.ANY, predicate, Node.ANY).forEachRemaining(into::add);
		}
		for (String type : DecUtils.DECtypes.keySet()) {
			graph.find(Node.ANY, DecUtils.RDF_TYPE, org.apache.jena.graph.NodeFactory.createURI(type)).forEachRemaining(into::add);
		}
	}

	/** Whether a set of statements is held by more than one world of the model (a world is its owner only once): the arcs of those are made once. */
	private static boolean sharedSet(CitationModel model, Set<Triple> set) {
		return model.aliased.contains(set);
	}

	/**
	 * Makes the worlds that cannot be told apart by the model share one set of statements: the graphs that cite nothing, are cited only by statements of the reality (one
	 * world each, with the same types), hold no reification and are conjectural, doxastic or verbatim, receive the same from every context that cites them and give the same to the worlds
	 * they cite, and the model is the least fixed point of constraints that do not name them one by one, so at the fixed point they hold the same statements, and sharing the set from the
	 * start gives the same fixed point at the cost of one. Only one of them (the first) is then settled as a context: the others would do, on the same set, what it does. The cost of the
	 * model is no longer the square of the worlds that a conjecture cites. Returns the worlds that need not be settled.
	 */
	private Set<Node> aliasClasses(CitationModel model) {
		Set<Node> notAlike = new HashSet<>();
		for (Map.Entry<Node, Set<Triple>> declaring : model.declares.entrySet()) {
			for (Triple t : declaring.getValue()) {
				for (Citation citation : citations.of(t, declaring.getKey())) {
					if (citation.name() != null) {
						notAlike.add(citation.name());
					}
				}
			}
		}
		Map<Node, SortedSet<String>> typesInTheReality = new HashMap<>();
		for (Triple t : model.realityDeclares) {
			List<Node> cited = new ArrayList<>();
			for (Citation citation : citations.of(t, Citations.REALITY_OWNER)) {
				if (citation.name() != null) {
					cited.add(citation.name());
					typesInTheReality.computeIfAbsent(citation.name(), k -> new TreeSet<>()).add(citation.type());
				}
			}
			if (cited.size() > 1) {
				notAlike.addAll(cited);
			}
		}
		Map<SortedSet<String>, List<Node>> kinds = new HashMap<>();
		for (Node name : model.holds.keySet()) {
			Graph graph = named.get(name);
			SortedSet<String> types = typesInTheReality.getOrDefault(name, new TreeSet<>());
			if (graph == null || notAlike.contains(name) || !model.declares.get(name).isEmpty() || !model.declaresInCircles.get(name).isEmpty()
				|| !(types.isEmpty() || Set.of("doxastic").equals(types) || Set.of("conjectural").equals(types) || Set.of("verbatim").equals(types) || Set.of("conjectural", "doxastic").equals(types))
				|| graph.contains(Node.ANY, DecUtils.RDF_SUBJECT, Node.ANY) || graph.contains(Node.ANY, DecUtils.RDF_PREDICATE, Node.ANY) || graph.contains(Node.ANY, DecUtils.RDF_OBJECT, Node.ANY)) {
				continue;
			}
			kinds.computeIfAbsent(types, k -> new ArrayList<>()).add(name);
		}
		Set<Node> skipped = new HashSet<>();
		for (Map.Entry<SortedSet<String>, List<Node>> kind : kinds.entrySet()) {
			List<Node> alike = kind.getValue();
			alike.sort(Comparator.comparing(Node::toString));
			model.twins.put(kind.getKey(), alike.get(0));
			if (alike.size() > 1) {
				alike.sort(Comparator.comparing(Node::toString));
				Set<Triple> one = new HashSet<>();
				model.aliased.add(one);
				for (Node name : alike) {
					model.holds.put(name, one);
				}
				skipped.addAll(alike.subList(1, alike.size()));
			}
		}
		return skipped;
	}

	/**
	 * One step of the model of {@link #find} for one context: reads the worlds its statements cite, with the types
	 * they give them, and moves the citing statements the way the permeation moves content. The context receives from the
	 * children that give to it, a child receives from the context and from the siblings its types admit. A world gives and
	 * receives with all of its types, whether the statement that gave it a type is written or received. When the default graph is not epistemic the
	 * reality receives like a world of its type and the conjectural worlds receive the union of the epistemic ones instead.
	 *
	 * @param self the graph whose context it is, null for the reality
	 * @param model the citing statements that every graph (or world without a name) holds and declares
	 * @return whether some set grew
	 */
	private boolean settle(Node self, CitationModel model) {
		boolean isRoot = self == null;
		boolean grew = false;
		Map<Node, SortedSet<String>> types = new HashMap<>();
		Map<Node, SortedSet<String>> giving = new HashMap<>();
		// what was merged into each set in this call: the worlds that share a set (see aliasClasses) are merged into once
		Set<Set<Triple>> fedWithContext = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		Set<Set<Triple>> fedWithShared = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		Set<Node> sharedHere = isRoot ? Set.of() : sharedAbove(self, model);
		// the worlds that share a set and are cited in the same way get the same from this context: the second is not told (unless a shared world declares something that each of them gets in a set of its own)
		boolean memberSpecific = false;
		for (Node shared : sharedHere) {
			memberSpecific |= !model.declaresInCircles.getOrDefault(shared, Set.of()).isEmpty();
		}
		Map<Set<Triple>, List<Object[]>> told = isRoot || memberSpecific ? null : new java.util.IdentityHashMap<>();
		if (isRoot) {
			// every named graph is a world of the reality, verbatim unless some statement cites it (doxastic if a world below cites it)
			named.keySet().forEach(name -> types.computeIfAbsent(aliases.canon(name), k -> new TreeSet<>()));
		}
		Node owner = isRoot ? Citations.REALITY_OWNER : model.ownerOf.getOrDefault(self, self);
		// the reality reads what it holds, written or received, as written: what a child gives it counts as if the reality declared it
		for (Triple t : new ArrayList<>(isRoot ? model.realityHolds : model.holds.get(self))) {
			Node reader = isRoot ? ownerOfReceived(t, model) : owner;
			for (Citation citation : citations.of(t, reader)) {
				Node child = Citations.modelNode(owner, citation);
				if (citation.name() == null) {
					// a world without a name: one node for each form it is cited with, which holds the content that cites something
					model.ownerOf.put(child, owner);
					if (citations.isCitingShape(citation.content())) {
						grew |= model.holds.computeIfAbsent(child, k -> new HashSet<>()).add(citation.content());
						model.declares.computeIfAbsent(child, k -> new HashSet<>()).add(citation.content());
						model.declaresInCircles.computeIfAbsent(child, k -> new HashSet<>()).add(citation.content());
					}
				}
				types.computeIfAbsent(child, k -> new TreeSet<>()).add(citation.type());
				if (!isRoot && citation.name() != null && !"verbatim".equals(citation.type())) {
					// a graph that a cognitive predicate cites inside a world is a world of the reality too, doxastic if nothing else cites it there
					grew |= model.citedBelow.add(child);
				}
				// a world gives with every type a statement of its context gives it, written or received
				giving.computeIfAbsent(child, k -> new TreeSet<>()).add(citation.type());
			}
		}
		if (isRoot) {
			for (Node child : model.citedBelow) {
				SortedSet<String> own = types.get(child);
				if (own != null && own.isEmpty()) {
					own.add("doxastic");
					giving.computeIfAbsent(child, k -> new TreeSet<>()).add("doxastic");
				}
			}
		}
		for (Node child : types.keySet()) {
			if (!model.holds.containsKey(child)) {
				model.holds.put(child, new HashSet<>());
				grew = true;
			}
			if (types.get(child).isEmpty()) {
				types.get(child).add("verbatim");
				giving.computeIfAbsent(child, k -> new TreeSet<>()).add("verbatim");
			}
		}
		Set<Triple> context = isRoot ? model.realityHolds : model.holds.get(self);
		Set<Triple> contextGives = isRoot && model.separate ? model.union : context;
		if (isRoot) {
			// what the reality keeps apart does not permeate, whether it wrote it or received it
			contextGives = contextGives.stream().filter(t -> !Permeation.isKeptApart(t, true, declarations)).collect(Collectors.toSet());
		}
		SortedSet<String> nothing = new TreeSet<>();
		Map<SortedSet<String>, List<Node>> givingKinds = new HashMap<>();
		for (Node other : types.keySet()) {
			givingKinds.computeIfAbsent(giving.getOrDefault(other, nothing), k -> new ArrayList<>()).add(other);
		}
		for (Map.Entry<Node, SortedSet<String>> entry : types.entrySet()) {
			Set<Triple> held = model.holds.get(entry.getKey());
			Set<String> gives = giving.getOrDefault(entry.getKey(), new TreeSet<>());
			if (told != null) {
				List<Object[]> kinds = told.computeIfAbsent(held, k -> new ArrayList<>(2));
				boolean again = false;
				for (Object[] kind : kinds) {
					again |= kind[0].equals(entry.getValue()) && kind[1].equals(gives);
				}
				if (again) {
					continue;
				}
				kinds.add(new Object[] { entry.getValue(), gives });
			}
			if (isRoot && (model.separate ? gives.contains("epistemic") : DecUtils.contextReceives(gives))) {
				model.givers.add(entry.getKey());
			}
			if (DecUtils.isShared(gives)) {
				// a shared world is valid in every world below the context that declares it: the reality's for every context, a nested one's for the contexts below it
				grew |= isRoot ? model.sharedOfReality.add(entry.getKey()) : model.sharedOf.computeIfAbsent(self, k -> new HashSet<>()).add(entry.getKey());
			}
			if (!isRoot && model.trackParents) {
				grew |= model.parents.computeIfAbsent(entry.getKey(), k -> new HashSet<>()).add(self);
			}
			if (isRoot && model.separate) {
				if (gives.contains("epistemic")) {
					grew |= model.union.addAll(new ArrayList<>(held));
				}
				if (DecUtils.receives(List.of(defaultGraphType), gives)) {
					grew |= context.addAll(new ArrayList<>(held));
				}
			} else if (DecUtils.contextReceives(gives)) {
				grew |= context.addAll(new ArrayList<>(held));
			}
			if (DecUtils.receivesContext(entry.getValue()) && held != contextGives && fedWithContext.add(held)) {
				grew |= held.addAll(new ArrayList<>(contextGives));
			}
			if (!isRoot && DecUtils.receives(entry.getValue(), DecUtils.SHARED_TYPE)) {
				// the shared worlds of the reality, and of the contexts above this one, are valid in every world below them: what they cite, every world cites
				boolean first = fedWithShared.add(held);
				for (Node shared : sharedHere) {
					if (!shared.equals(entry.getKey())) {
						if (first) {
							grew |= held.addAll(new ArrayList<>(model.holds.getOrDefault(shared, Set.of())));
						}
						// what a shared world declares is written in every world that receives it: the circles of the declared statements have it too
						model.declaresInCircles.computeIfAbsent(entry.getKey(), k -> new HashSet<>()).addAll(model.declaresInCircles.getOrDefault(shared, Set.of()));
					}
				}
			}
			// the siblings that give to this one: the worlds are told apart by what they give, and the ones that give what this world receives are the few that give anything
			for (Map.Entry<SortedSet<String>, List<Node>> kind : givingKinds.entrySet()) {
				if (DecUtils.receives(entry.getValue(), kind.getKey())) {
					for (Node other : kind.getValue()) {
						if (!other.equals(entry.getKey())) {
							grew |= held.addAll(new ArrayList<>(model.holds.get(other)));
						}
					}
				}
			}
		}
		return grew;
	}

	/**
	 * The shared worlds that are valid in the worlds that a context cites, besides the ones it cites itself: the shared worlds of the reality and the ones that the contexts
	 * which cite this graph hold among their worlds, at any distance (the model is by graph: a graph is the context of its citations wherever it is cited, so a shared world
	 * declared where the graph is cited is taken to be valid wherever it is, a superset of what the tree has).
	 */
	private static Set<Node> sharedAbove(Node context, CitationModel model) {
		Set<Node> shared = new HashSet<>(model.sharedOfReality);
		if (model.sharedOf.isEmpty()) {
			// no context below the reality holds a shared world among the worlds it cites: the ones the reality holds are all there are
			return shared;
		}
		Set<Node> visited = new HashSet<>();
		java.util.ArrayDeque<Node> queue = new java.util.ArrayDeque<>(model.parents.getOrDefault(context, Set.of()));
		while (!queue.isEmpty()) {
			Node above = queue.poll();
			if (visited.add(above)) {
				shared.addAll(model.sharedOf.getOrDefault(above, Set.of()));
				queue.addAll(model.parents.getOrDefault(above, Set.of()));
			}
		}
		return shared;
	}

	/**
	 * The graph a statement that the reality holds is read under: the reality for what it declares, else the first graph, in order, that declares it (what the reality
	 * receives is read in the graph that gives it, which holds the components of a reification).
	 */
	private static Node ownerOfReceived(Triple t, CitationModel model) {
		if (model.realityDeclares.contains(t)) {
			return Citations.REALITY_OWNER;
		}
		for (Map.Entry<Node, Set<Triple>> graph : model.declares.entrySet().stream().sorted(Comparator.comparing(e -> e.getKey().toString())).toList()) {
			if (graph.getValue().contains(t)) {
				return model.ownerOf.getOrDefault(graph.getKey(), graph.getKey());
			}
		}
		return Citations.REALITY_OWNER;
	}

	/**
	 * What the model of {@link #find} keeps for the graphs, one node for each named graph and for each form a world
	 * without a name is cited with under an owner: the citing statements it holds (declared and received) and the ones it declares, and the statements of the reality.
	 */
	private static final class CitationModel {
		final Map<Node, Set<Triple>> holds = new HashMap<>();
		final Map<Node, Set<Triple>> declares = new HashMap<>();
		/** The same, with what the shared worlds declare added to every world that receives them: the circles of the declared statements (not the statements the reality drops, which are {@link #declares}). */
		final Map<Node, Set<Triple>> declaresInCircles = new HashMap<>();
		/** The owner of each node of a world without a name: the reality or the named graph its citation is under. */
		final Map<Node, Node> ownerOf = new HashMap<>();
		/** The statements of the reality that cite a world. */
		final Set<Triple> realityDeclares = new HashSet<>();
		/** What the reality holds: its citing statements and what it receives from its children, which it reads as written; what it keeps apart does not permeate. */
		final Set<Triple> realityHolds = new HashSet<>();
		/** What the union of the epistemic worlds holds, when the default graph is not epistemic. */
		final Set<Triple> union = new HashSet<>();
		/** The named graphs that give to the reality, whatever they declare (collected while the model settles). */
		final Set<Node> givers = new HashSet<>();
		/** The named graphs that are shared worlds of the reality: valid in every world below it. */
		final Set<Node> sharedOfReality = new HashSet<>();
		/** The shared worlds that each world below the reality declares among the worlds it cites (the reality's are {@link #sharedOfReality}). */
		final Map<Node, Set<Node>> sharedOf = new HashMap<>();
		/** The worlds below the reality that cite each graph (its contexts): where to look for the shared worlds that are valid in the worlds of a context. */
		final Map<Node, Set<Node>> parents = new HashMap<>();
		/** The named graphs that a statement of a world cites, below the reality: in the reality they are doxastic worlds when nothing there cites them. */
		final Set<Node> citedBelow = new HashSet<>();
		boolean separate;
		/** A world of each kind of the worlds that the model cannot tell apart ({@link CitationCircles#aliasClasses}), by what the reality says they are. */
		final Map<SortedSet<String>, Node> twins = new HashMap<>();
		/** Whether the contexts that cite each world are recorded ({@link #parents}). */
		boolean trackParents = true;
		/** The sets of statements that several worlds share ({@link CitationCircles#aliasClasses}), by identity. */
		final Set<Set<Triple>> aliased = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
	}
}
