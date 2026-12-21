/*
 * SPDX-License-Identifier: MIT
 * SliceIdentities.java - the identities that the schema is closed with, for the ties of the slicing: which of them are reduced and what the rules of a backend do with them.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.SliceLinks.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.TriplePattern;
import org.apache.jena.reasoner.rulesys.ClauseEntry;
import org.apache.jena.reasoner.rulesys.Functor;

/**
 * The identities ({@code owl:sameAs}, {@code owl:differentFrom}) that {@link SliceLinks} closes the schema with: the components of identities that are copies of one term that no atom of data
 * reads are reduced, and what the closure of a backend does with the identities is read from its rules ({@link IdentityShapes}). Working part of {@link SliceLinks}, split from it to keep each
 * file short; the switches and the counters of the reduction stay there. State: the shapes of the identities, kept by backend. Thread safe through the lock of the map.
 */
final class SliceIdentities {
	/**
	 * The identities that were not given to the closure of the schema because their components are reduced, and the pairs of nodes that those components make the same, which the closure would have
	 * (the rules derive them again as statements that {@link #refuseDerivedIdentities} must take for read, not for new).
	 *
	 * @param rootOf the component of each node of a reduced component (its representative), for a backend whose closure has every pair of nodes of a component
	 * @param statements the {@code owl:sameAs} statements of the reduced components, for the other backends: the closure has them (and the inverses of them when the backend reads {@code owl:sameAs} at all: Micro makes it symmetric)
	 * @param withInverses whether the closure has the inverse of each statement
	 */
	record Dropped(Map<Object, Object> rootOf, Map<Object, Node> termOf, Set<Triple> statements, boolean withInverses) {
		static final Dropped NONE = new Dropped(Map.of(), Map.of(), Set.of(), false);

		/**
		 * Whether the closure of the schema with the identities has {@code u owl:sameAs v}, for a node of a reduced component. With the pairs of the component (the identities of the
		 * component, closed), also the ones that the term of the component has in the facts that were read ({@code read}: the closure without the reduced components) with a node
		 * outside the component, and with the term of another reduced component (the closure of the identities of the whole is an equivalence: independent review, W4).
		 */
		boolean has(Node u, Node v, Set<Triple> read) {
			if (!rootOf.isEmpty()) {
				Object ru = rootOf.get(Slicing.key(u));
				Object rv = rootOf.get(Slicing.key(v));
				if (ru != null && ru.equals(rv)) {
					return true;
				}
				if (reduceMutant == 9) {
					return false;
				}
				Node same = NodeFactory.createURI(DecUtils.OWL_NS + "sameAs");
				if (ru != null && rv != null) {
					Node mu = termOf.get(ru);
					Node mv = termOf.get(rv);
					return read.contains(Triple.create(mu, same, mv)) || read.contains(Triple.create(mv, same, mu));
				}
				Object root = ru != null ? ru : rv;
				if (root != null) {
					Node m = termOf.get(root);
					Node w = ru != null ? v : u;
					return read.contains(Triple.create(m, same, w)) || read.contains(Triple.create(w, same, m));
				}
				return false;
			}
			Node same = NodeFactory.createURI(DecUtils.OWL_NS + "sameAs");
			return statements.contains(Triple.create(u, same, v)) || withInverses && statements.contains(Triple.create(v, same, u));
		}
	}

	record Reduction(List<Triple> kept, Dropped dropped) {
	}

	/**
	 * What the rules of a backend do with {@code owl:sameAs}, from {@link SliceRules#shapes} (C7 of {@code docs/paper/progetto-identita-ridotte.md}).
	 *
	 * @param known every rule that has {@code owl:sameAs} in its body is of a form that the reduction was proved for (symmetry, transitivity, the type {@code owl:Thing}, the copy of the statements of a
	 *        node to the nodes that are the same as it, the equivalences with the two ends typed as classes or properties, the rules of validation); with another form (a rule of the user) nothing is reduced
	 * @param closesPairs the closure has the pair {@code u owl:sameAs v} for every two nodes of a component (the rules of symmetry and of transitivity)
	 * @param readsSameAs some rule has {@code owl:sameAs} in its body (RDFS has none: its closure has no more identities than the ones it is given)
	 */
	record IdentityShapes(boolean known, boolean closesPairs, boolean readsSameAs) {
	}

	static final Map<Reasoner, IdentityShapes> SHAPES = new WeakHashMap<>();

	/** The forms of the rules that read {@code owl:sameAs}, once for a backend, the nodes of a rule renamed by the order of their first use ({@code v0, v1, ...}) and the terms of the vocabularies, but {@code owl:sameAs} and {@code rdf:type}, as {@code V}. */
	private static final Set<String> SAME_AS_FORMS = Set.of(
		"v0 sameAs v1 => v1 sameAs v0",
		"v0 sameAs v1, v1 sameAs v2 => v0 sameAs v2",
		"v0 sameAs v1 => v0 type V",
		"v0 sameAs v1, notEqual(v0 v1), v1 v2 v3 => v0 v2 v3",
		"v0 sameAs v1, notEqual(v0 v1), v2 v3 v1 => v2 v3 v0",
		"v0 sameAs v1, v0 type V, v1 type V => v0 V v1",
		"v0 sameAs v1, v0 type V => v0 V v1");

	/**
	 * The forms of the rules of a backend that read {@code owl:sameAs}: whether they are the ones that the reduction of the identities is proved for, and what its closure does with the identities.
	 * The rules of validation are accepted by their head (they only derive violations). Memory by backend.
	 *
	 * @param backend the backend
	 * @return the inventory
	 */
	static IdentityShapes identityShapes(Reasoner backend) {
		synchronized (SHAPES) {
			IdentityShapes known = SHAPES.get(backend);
			if (known != null) {
				return known;
			}
		}
		boolean ok = true;
		boolean symmetry = false;
		boolean transitivity = false;
		boolean reads = false;
		for (SliceRules.Shape shape : SliceRules.shapes(backend)) {
			if (!readsSameAs(shape)) {
				continue;
			}
			reads = true;
			if (derivesViolationsOnly(shape)) {
				continue;
			}
			String form = formOf(shape);
			ok &= SAME_AS_FORMS.contains(form);
			symmetry |= form.equals("v0 sameAs v1 => v1 sameAs v0");
			transitivity |= form.equals("v0 sameAs v1, v1 sameAs v2 => v0 sameAs v2");
		}
		IdentityShapes shapes = new IdentityShapes(ok, symmetry && transitivity, reads);
		synchronized (SHAPES) {
			SHAPES.put(backend, shapes);
		}
		return shapes;
	}

	/** Whether a rule has {@code owl:sameAs} as the predicate of an atom of its body. */
	private static boolean readsSameAs(SliceRules.Shape shape) {
		return shape.body().stream().anyMatch(c -> c instanceof TriplePattern t && t.getPredicate().isURI() && t.getPredicate().getURI().equals(DecUtils.OWL_NS + "sameAs"));
	}

	/** Whether a rule of validation: all that it derives is violations. */
	private static boolean derivesViolationsOnly(SliceRules.Shape shape) {
		return shape.head().stream().allMatch(c -> c instanceof TriplePattern t && SliceRules.isRubrik(t.getPredicate()));
	}

	/**
	 * The rules of a backend that read {@code owl:sameAs}, each as the line of text that {@link #identityShapes} tells from the forms that it knows (for the tests: what the backend has, so that a version of
	 * Jena that changes it is noticed); the rules of validation are not in it.
	 *
	 * @param backend the backend
	 * @return the forms
	 */
	static Set<String> identityForms(Reasoner backend) {
		Set<String> forms = new java.util.TreeSet<>();
		for (SliceRules.Shape shape : SliceRules.shapes(backend)) {
			if (readsSameAs(shape) && !derivesViolationsOnly(shape)) {
				forms.add(formOf(shape));
			}
		}
		return forms;
	}

	/** A rule as a line of text, to be told from the forms of {@link #SAME_AS_FORMS}: nodes by their first use, vocabulary terms in the place of the type or of a predicate as {@code V}, builtins by name and arguments. */
	private static String formOf(SliceRules.Shape shape) {
		Map<String, String> names = new HashMap<>();
		StringBuilder text = new StringBuilder();
		String separator = "";
		for (ClauseEntry clause : shape.body()) {
			text.append(separator).append(clauseText(clause, names));
			separator = ", ";
		}
		text.append(" =>");
		for (ClauseEntry clause : shape.head()) {
			text.append(' ').append(clauseText(clause, names));
		}
		return text.toString();
	}

	private static String clauseText(ClauseEntry clause, Map<String, String> names) {
		if (clause instanceof TriplePattern t) {
			return nodeText(t.getSubject(), names) + ' ' + nodeText(t.getPredicate(), names) + ' ' + nodeText(t.getObject(), names);
		}
		if (clause instanceof Functor f) {
			StringBuilder text = new StringBuilder(f.getName()).append('(');
			for (int i = 0; i < f.getArgLength(); i++) {
				text.append(i == 0 ? "" : " ").append(nodeText(f.getArgs()[i], names));
			}
			return text.append(')').toString();
		}
		return clause.toString();
	}

	private static String nodeText(Node node, Map<String, String> names) {
		if (SliceRules.isVariable(node)) {
			return names.computeIfAbsent(node.toString(), k -> "v" + names.size());
		}
		if (node.isURI()) {
			String uri = node.getURI();
			if (uri.equals(DecUtils.OWL_NS + "sameAs")) {
				return "sameAs";
			}
			if (uri.equals(RDF_TYPE)) {
				return "type";
			}
			if (isOfVocabularies(uri) || SliceRules.isRubrik(node)) {
				return "V";
			}
		}
		return node.toString();
	}

	/**
	 * The identities that the schema is closed with, without the components of {@code owl:sameAs} that are copies of one term that no atom of data reads.
	 * A component is reduced if it has exactly one node that is a term (as in {@link #withTerms}), no literal, no {@code owl:differentFrom} at one of its nodes, and in the term of it none of the environments
	 * of the rules, made without the reduced components, has an atom of data, the predicate of a head, a test of the kind of a node or a {@code notEqual} (the environments that the identity adds
	 * to these are the same as the others with the nodes of the component in the place of the term, only in the heads: Lemma 1 of the document). The choice is a fixed point: it starts with every
	 * component that may be reduced and gives back to the closure the ones whose term an environment reads, until none does. A backend with a rule that reads {@code owl:sameAs} in another form does not
	 * come here ({@link #identityShapes}).
	 *
	 * @param given the identities that {@link #withTerms} gives
	 * @param schema the statements of the schema
	 * @param data the statements of the data
	 * @param used the properties that the data use
	 * @param backend the backend
	 * @return the identities that remain, and the ones that the refusal of the identities that the rules derive reads as if the closure had them
	 */
	static Reduction reduce(List<Triple> given, List<Triple> schema, List<Triple> data, Set<Node> used, Reasoner backend) {
		Set<Object> terms = termsOf(schema, data, used);
		Map<Object, Object> parent = new HashMap<>();
		Set<Object> touchedByDifference = new HashSet<>();
		for (Triple t : given) {
			if (!t.getPredicate().getURI().equals(DecUtils.OWL_NS + "sameAs")) {
				touchedByDifference.add(Slicing.key(t.getSubject()));
				touchedByDifference.add(Slicing.key(t.getObject()));
				continue;
			}
			Object a = root(parent, Slicing.key(t.getSubject()));
			Object b = root(parent, Slicing.key(t.getObject()));
			if (!a.equals(b)) {
				parent.put(a, b);
			}
		}
		Map<Object, List<Object>> members = new HashMap<>();
		for (Object node : new ArrayList<>(parent.keySet())) {
			members.computeIfAbsent(root(parent, node), k -> new ArrayList<>()).add(node);
		}
		Map<Object, Node> candidates = new HashMap<>();
		for (Map.Entry<Object, List<Object>> component : members.entrySet()) {
			Node term = null;
			int count = 0;
			boolean ok = true;
			for (Object member : component.getValue()) {
				// a literal has for key its value, which is not a node
				if (!(member instanceof Node) && reduceMutant != 8 || reduceMutant != 4 && touchedByDifference.contains(member)) {
					ok = false;
					break;
				}
				if (member instanceof Node node && isTerm(node, terms)) {
					count++;
					term = node;
				}
			}
			if (ok && (count == 1 || reduceMutant == 2 && count >= 1)) {
				candidates.put(component.getKey(), term);
			}
		}
		if (candidates.isEmpty()) {
			return new Reduction(given, Dropped.NONE);
		}
		Set<Object> dropped = new HashSet<>(candidates.keySet());
		List<Triple> kept;
		while (true) {
			kept = new ArrayList<>();
			for (Triple t : given) {
				if (!(t.getPredicate().getURI().equals(DecUtils.OWL_NS + "sameAs") && dropped.contains(root(parent, Slicing.key(t.getSubject()))))) {
					kept.add(t);
				}
			}
			if (dropped.isEmpty()) {
				break;
			}
			Environments preps = prepsOf(withUsage(facts(schema, kept, backend), data, backend), used, backend);
			Set<Object> blocked = new HashSet<>();
			for (Object root : dropped) {
				if (reduceMutant != 1 && reads(candidates.get(root), preps)) {
					blocked.add(root);
				}
			}
			if (blocked.isEmpty()) {
				break;
			}
			REDUCE_BLOCKED.addAndGet(blocked.size());
			dropped.removeAll(blocked);
		}
		REDUCE_DROPPED.addAndGet(dropped.size());
		return new Reduction(kept, droppedOf(given, dropped, candidates, members, parent, backend));
	}

	/** What the refusal of the derived identities reads of the reduced components: the pairs of their nodes when the closure of the backend has them all, else their statements. */
	private static Dropped droppedOf(List<Triple> given, Set<Object> dropped, Map<Object, Node> terms, Map<Object, List<Object>> members, Map<Object, Object> parent, Reasoner backend) {
		if (dropped.isEmpty() || reduceMutant == 3) {
			return Dropped.NONE;
		}
		IdentityShapes shapes = identityShapes(backend);
		if (shapes.closesPairs()) {
			Map<Object, Object> rootOf = new HashMap<>();
			Map<Object, Node> termOf = new HashMap<>();
			for (Object root : dropped) {
				termOf.put(root, terms.get(root));
				for (Object node : members.get(root)) {
					rootOf.put(node, root);
				}
			}
			return new Dropped(rootOf, termOf, Set.of(), false);
		}
		Set<Triple> statements = new HashSet<>();
		for (Triple t : given) {
			if (t.getPredicate().getURI().equals(DecUtils.OWL_NS + "sameAs") && dropped.contains(root(parent, Slicing.key(t.getSubject())))) {
				statements.add(t);
			}
		}
		return new Dropped(Map.of(), Map.of(), statements, shapes.readsSameAs());
	}

	/** Whether an environment has the node in an atom of data, as the predicate of a head, in a test of the kind of a node or in a {@code notEqual}: where the node is not only copied by the identity. */
	private static boolean reads(Node m, Environments environments) {
		if (reduceMutant != 10 && environments.discardedByNotEqual().contains(m)) {
			return true;
		}
		for (Prep prep : environments.preps()) {
			for (Pat atom : prep.atoms()) {
				for (Node n : atom.pos()) {
					if (n != null && reduceMutant != 5 && (m.equals(n) || reduceMutant != 12 && insideFunctor(m, n))) {
						return true;
					}
				}
			}
			for (Pat head : prep.heads()) {
				if (m.equals(head.pos()[1]) && reduceMutant != 6) {
					return true;
				}
				// a head with the term as subject and nothing else known: its copy for a node of the component is not told from the statement of the identity that it was made with (Lemma 2)
				if (m.equals(head.pos()[0]) && head.pos()[1] == null && head.pos()[2] == null && reduceMutant != 11) {
					return true;
				}
				if (head.pos()[2] != null && insideFunctor(m, head.pos()[2]) && reduceMutant != 5) {
					return true;
				}
			}
			for (Object[] check : prep.checks()) {
				if (m.equals(value((Node) check[1], prep.env())) && reduceMutant != 7) {
					return true;
				}
			}
			for (Object[] pair : prep.notEqual()) {
				if ((m.equals(value((Node) pair[0], prep.env())) || m.equals(value((Node) pair[1], prep.env()))) && reduceMutant != 7) {
					return true;
				}
			}
		}
		return false;
	}

	/** Whether the node is an argument of the functor that {@link #pat} makes a node of ({@code urn:dec:functor:max:P:1}: the class of the members of a restriction). */
	private static boolean insideFunctor(Node m, Node n) {
		return n.isURI() && n.getURI().startsWith("urn:dec:functor:") && n.getURI().contains(m.toString().replace(" ", "_"));
	}

	/** The nodes that a guard may read: the ones that the schema mentions, the properties that the data use and the classes that the data type with (by {@link Slicing#key}). */
	private static Set<Object> termsOf(List<Triple> schema, List<Triple> data, Set<Node> used) {
		Set<Object> terms = new HashSet<>();
		for (Triple t : schema) {
			terms.add(Slicing.key(t.getSubject()));
			terms.add(Slicing.key(t.getObject()));
		}
		for (Node predicate : used) {
			terms.add(Slicing.key(predicate));
		}
		for (Triple t : data) {
			if (t.getPredicate().isURI() && t.getPredicate().getURI().equals(RDF_TYPE)) {
				terms.add(Slicing.key(t.getObject()));
			}
		}
		return terms;
	}

	private static boolean isTerm(Object node, Set<Object> terms) {
		return terms.contains(node) || node instanceof Node n && n.isURI() && isOfVocabularies(n.getURI());
	}

	/**
	 * The identities of the data that the schema is closed with: the ones of the components of identities (the nodes that {@code owl:sameAs} and {@code owl:differentFrom} put together, through
	 * the nodes that they have in common) that have a node that a guard may read: a node that the schema mentions, a property that the data use, a class that the data type with, a node of the vocabularies.
	 * An identity of a component that has none is not given to the closure. The closure of the schema with it only says things of nodes that no statement of the schema names, that are not
	 * the predicate of a statement and are not the class of a typing: an equality rule copies the statements of a node to the nodes that are the same as it, and these nodes have none that a guard reads;
	 * the guards that read an identity ({@code (?X rdf:type rdf:Property)}, the equivalences of classes and properties) are on the nodes that are classes and properties, and a chain of identities that
	 * ends in one has one in its component. The identities of the data are in the pool in any case: it is where the rules tie the statements of the nodes they say are the same. What the closure
	 * of the schema does not have is a fact on nodes of no term, which no environment can use: the environments are the same ({@code SliceLinksIdentitiesTest}). A closure that costs 8-12 times
	 * more in OWL Mini and Full with 46 identities of the data between works does not need them.
	 */
	static List<Triple> withTerms(List<Triple> identities, List<Triple> schema, List<Triple> data, Set<Node> used) {
		if (identities.isEmpty()) {
			return identities;
		}
		if (identityMutant == 1) {
			return new ArrayList<>();
		}
		Set<Object> terms = termsOf(schema, data, used);
		// the components of the identities, by union-find over the nodes
		Map<Object, Object> parent = new HashMap<>();
		for (Triple t : identities) {
			Object a = root(parent, Slicing.key(t.getSubject()));
			Object b = root(parent, Slicing.key(t.getObject()));
			if (!a.equals(b)) {
				parent.put(a, b);
			}
		}
		if (identityMutant == 2) {
			List<Triple> own = new ArrayList<>();
			for (Triple t : identities) {
				if (terms.contains(Slicing.key(t.getSubject())) || terms.contains(Slicing.key(t.getObject()))) {
					own.add(t);
				}
			}
			return own;
		}
		Set<Object> read = new HashSet<>();
		for (Object node : new ArrayList<>(parent.keySet())) {
			if (isTerm(node, terms)) {
				read.add(root(parent, node));
			}
		}
		List<Triple> kept = new ArrayList<>();
		for (Triple t : identities) {
			if (read.contains(root(parent, Slicing.key(t.getSubject())))) {
				kept.add(t);
			}
		}
		return kept;
	}

	private static boolean isOfVocabularies(String uri) {
		return uri.startsWith(DecUtils.RDF_NS) || uri.startsWith(DecUtils.RDFS_NS) || uri.startsWith(DecUtils.OWL_NS);
	}

	private static Object root(Map<Object, Object> parent, Object node) {
		Object at = node;
		while (true) {
			Object up = parent.putIfAbsent(at, at);
			if (up == null || up.equals(at)) {
				break;
			}
			at = up;
		}
		return at;
	}
}
