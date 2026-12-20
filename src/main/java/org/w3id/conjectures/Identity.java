/*
 * SPDX-License-Identifier: MIT
 * Identity.java - the classes of names that an owl:sameAs makes one, and the substitution of one name for an equal one.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.OWL_SAME_AS;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * An identity that holds in a context (decision of 2026-11-27, E04): the classes of the names that its {@code owl:sameAs}
 * statements, closed by symmetry, transitivity and cycles, make one. It serves the transparency ({@code dec:useCounterparts false},
 * and the classic reification with {@code auto}), where an identity that is true in a context holds in the citations it contains:
 * {@link #close} adds to a content the statements it has with each name replaced by an equal one, which is not an inference and
 * is done whichever the base reasoner is, verbatim worlds and circular counterparts included.
 *
 * <p>Only the names that can be told apart are in a class: IRIs and blank nodes. Literals and triple terms are never; the
 * terms of the DEC namespace are left out too: an {@code owl:sameAs} that has one of them at an end is ignored, so the
 * vocabulary of the method is never rewritten. The substitution is for the subject and the object, never for the
 * predicate, and an {@code owl:sameAs} statement is not rewritten (the classes already say it all). Chains and cycles of
 * {@code owl:sameAs} make a class, and a class is finite, so every substitution ends.
 *
 * <p>State: the classes, immutable; the members of a class are sorted so that two identities with the same classes are equal.
 * Created by {@link Permeation}, which gives the identity of a context to the worlds below it, and read by {@link WorldRegistry}
 * (the worlds whose names are one).
 */
final class Identity {
	/** The identity that says nothing. */
	static final Identity NONE = new Identity(Map.of());

	private static final String OWL = DecUtils.OWL_NS;

	/** The OWL terms, besides owl:sameAs, that make two names one: keys, cardinalities, functional properties. */
	private static final Set<String> CONSTRUCT_TERMS = Set.of(OWL + "hasKey", OWL + "maxCardinality", OWL + "maxQualifiedCardinality",
		OWL + "cardinality", OWL + "qualifiedCardinality", OWL + "FunctionalProperty", OWL + "InverseFunctionalProperty");

	private static final Comparator<Node> ORDER = Comparator.comparing(Node::toString);

	/** For each member, its class (shared by all the members), sorted. */
	private final Map<Node, List<Node>> classes;

	private Identity(Map<Node, List<Node>> classes) {
		this.classes = classes;
	}

	/**
	 * Whether the data can derive an identity at all, which decides whether the identity is looked at: an {@code owl:sameAs}
	 * anywhere in a statement (a sub-property of it too), a functional or inverse functional property, {@code owl:hasKey}, a
	 * maximum cardinality, or a set of rules of the user. When none is there no name is ever replaced and the cost is the one of
	 * an evaluation without the parameter.
	 *
	 * @param backend the base reasoner of the evaluation
	 * @param snapshot the declared data
	 * @return true if some identity may hold
	 */
	static boolean mayDerive(Reasoner backend, Evaluation.Snapshot snapshot) {
		return backend.getClass() == GenericRuleReasoner.class || bears(snapshot.reality())
			|| snapshot.named().values().stream().anyMatch(Identity::bears);
	}

	private static boolean bears(Graph graph) {
		return graph.find().filterKeep(Identity::isConstruct).hasNext();
	}

	/** A statement of the constructs that give identity: owl:sameAs, functional and inverse functional properties, owl:hasKey, maximum cardinality. */
	private static boolean isConstruct(Triple t) {
		if (OWL_SAME_AS.equals(t.getSubject()) || OWL_SAME_AS.equals(t.getPredicate()) || OWL_SAME_AS.equals(t.getObject())) {
			return true;
		}
		return isConstructTerm(t.getPredicate()) || isConstructTerm(t.getObject());
	}

	private static boolean isConstructTerm(Node term) {
		return term.isURI() && CONSTRUCT_TERMS.contains(term.getURI());
	}

	/**
	 * Whether a node can be a member of a class: an IRI or a blank node that is not a term of the method.
	 *
	 * @param node a term
	 * @return true if an identity can say something about it
	 */
	static boolean canBeMember(Node node) {
		return (node.isURI() && !node.getURI().startsWith(DecUtils.decPrefix)) || node.isBlank();
	}

	/**
	 * The identity that the {@code owl:sameAs} statements of a content say, added to an identity that already holds.
	 *
	 * @param content the statements of a world (only the {@code owl:sameAs} ones count)
	 * @param inherited the identity that holds in the context of the world, or {@link #NONE}
	 * @return the classes of both, merged
	 */
	static Identity of(Collection<Triple> content, Identity inherited) {
		Map<Node, Node> parent = new HashMap<>();
		unionClassesOf(parent, inherited);
		boolean said = false;
		for (Triple t : content) {
			if (OWL_SAME_AS.equals(t.getPredicate()) && canBeMember(t.getSubject()) && canBeMember(t.getObject())) {
				union(parent, t.getSubject(), t.getObject());
				said = true;
			}
		}
		if (!said) {
			return inherited;
		}
		return build(parent);
	}

	/**
	 * The identity that the {@code owl:sameAs} statements of a graph say, added to an identity that already holds.
	 *
	 * @param content the content of a world
	 * @param inherited the identity that holds in the context of the world, or {@link #NONE}
	 * @return the classes of both, merged
	 */
	static Identity of(Graph content, Identity inherited) {
		return of(content.find(Node.ANY, OWL_SAME_AS, Node.ANY).toList(), inherited);
	}

	/** The identity of the classes that two identities say together. */
	static Identity merge(Identity a, Identity b) {
		if (a.isEmpty()) {
			return b;
		}
		if (b.isEmpty()) {
			return a;
		}
		Map<Node, Node> parent = new HashMap<>();
		unionClassesOf(parent, a);
		unionClassesOf(parent, b);
		return build(parent);
	}

	/** Puts the classes of an identity in the structure of the classes that are being built. */
	private static void unionClassesOf(Map<Node, Node> parent, Identity identity) {
		for (List<Node> group : new LinkedHashSet<>(identity.classes.values())) {
			for (Node member : group) {
				union(parent, group.get(0), member);
			}
		}
	}

	private static Identity build(Map<Node, Node> parent) {
		Map<Node, List<Node>> byRoot = new HashMap<>();
		for (Node member : new ArrayList<>(parent.keySet())) {
			byRoot.computeIfAbsent(find(parent, member), k -> new ArrayList<>()).add(member);
		}
		Map<Node, List<Node>> classes = new HashMap<>();
		for (List<Node> group : byRoot.values()) {
			if (group.size() > 1) {
				group.sort(ORDER);
				List<Node> shared = List.copyOf(group);
				group.forEach(member -> classes.put(member, shared));
			}
		}
		return classes.isEmpty() ? NONE : new Identity(classes);
	}

	private static Node find(Map<Node, Node> parent, Node node) {
		Node root = node;
		while (parent.containsKey(root) && !parent.get(root).equals(root)) {
			root = parent.get(root);
		}
		Node step = node;
		while (!step.equals(root)) {
			Node next = parent.get(step);
			parent.put(step, root);
			step = next;
		}
		return root;
	}

	private static void union(Map<Node, Node> parent, Node a, Node b) {
		parent.putIfAbsent(a, a);
		parent.putIfAbsent(b, b);
		Node ra = find(parent, a);
		Node rb = find(parent, b);
		if (!ra.equals(rb)) {
			// the smaller one is the root, so the structure does not depend on the order the statements are read in
			if (ORDER.compare(ra, rb) <= 0) {
				parent.put(rb, ra);
			} else {
				parent.put(ra, rb);
			}
		}
	}

	/**
	 * Whether the identity says nothing.
	 *
	 * @return true if no two names are one
	 */
	boolean isEmpty() {
		return classes.isEmpty();
	}

	/**
	 * The names that are one with a name, itself included.
	 *
	 * @param node a term
	 * @return its class, or the term alone
	 */
	List<Node> equivalents(Node node) {
		List<Node> group = classes.get(node);
		return group == null ? List.of(node) : group;
	}

	/**
	 * The classes that have at least two members.
	 *
	 * @return each class once, sorted
	 */
	Collection<List<Node>> groups() {
		return new LinkedHashSet<>(classes.values());
	}

	/**
	 * The statements with each name replaced by an equal one: for every statement, those with every combination of the equal
	 * names of the subject and of the object. The statements themselves are kept; a statement whose names are in no class is as it was.
	 *
	 * @param content a content, not modified
	 * @return a new graph with the content and its variants
	 */
	Graph close(Graph content) {
		Graph closed = GraphFactory.createDefaultGraph();
		content.find().forEachRemaining(closed::add);
		if (!classes.isEmpty()) {
			content.find().toList().forEach(t -> addVariants(t, closed::add));
		}
		return closed;
	}

	/**
	 * The statements of a set with every name replaced by an equal one, as {@link #close(Graph)} gives them.
	 *
	 * @param content the statements
	 * @return the statements and their variants, in a new set
	 */
	Set<Triple> close(Set<Triple> content) {
		Set<Triple> closed = new HashSet<>(content);
		if (!classes.isEmpty()) {
			content.forEach(t -> addVariants(t, closed::add));
		}
		return closed;
	}

	/** Gives the variants of a statement, with the equal names of the subject and of the object; an {@code owl:sameAs} has none. */
	private void addVariants(Triple t, Consumer<Triple> sink) {
		if (OWL_SAME_AS.equals(t.getPredicate())) {
			return;
		}
		for (Node s : equivalents(t.getSubject())) {
			for (Node o : equivalents(t.getObject())) {
				sink.accept(Triple.create(s, t.getPredicate(), o));
			}
		}
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof Identity that && classes.equals(that.classes);
	}

	@Override
	public int hashCode() {
		return classes.hashCode();
	}

	@Override
	public String toString() {
		return "identity" + groups();
	}
}
