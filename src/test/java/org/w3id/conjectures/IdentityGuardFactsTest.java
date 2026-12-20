/*
 * SPDX-License-Identifier: MIT
 * IdentityGuardFactsTest.java - hypothesis G of the reduction of the identities checked directly on the closure of the schema (from the independent review).
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.TriplePattern;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.Test;

/**
 * G, for the worlds of {@link IdentityReduceProbeTest} in which every component of identities is reduced: with {@code F} the guard facts (the ones whose predicate is the one of an atom of schema of
 * a rule) of the closure of the schema with the identities of the data and {@code F'} the ones of the closure of the schema alone, every fact of {@code F} that is not in {@code F'} has a node of
 * the component that is not its term ({@code B}) and its image, the node put back to the term, is in {@code F'}; and {@code F'} is in {@code F}. For Micro (no copy of the equality) {@code F = F'}.
 * The reason that G holds, which this test only checks: the copies of the equality ({@code equality1}) are rules that go backwards and the rules that go forwards do not see them (the rules that read
 * the structure of a list, {@code oneOf1} with {@code listMapAsSubject}, {@code oneOf2} with {@code listEqual}, {@code oneOfFP}, {@code prototype1}, the tests {@code noValue}), and the nodes of
 * {@code B} are never in the schema ({@link Slicing#isSchema}), so no statement of the schema is about them. A guard fact on the terms of the vocabularies alone ({@code owl:sameAs owl:equivalentProperty owl:sameAs}, which
 * Micro has when its closure has a statement with {@code owl:sameAs} as predicate) is not asked: no rule that reads it has an atom of data, so it gives no environment (the environments are compared in {@link IdentityReduceShadowTest}).
 */
class IdentityGuardFactsTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static boolean guard(Triple t) {
		return SliceRules.isSchemaAtom(new TriplePattern(t.getSubject(), t.getPredicate(), t.getObject()));
	}

	private static boolean vocabularyOnly(Triple t) {
		for (Node n : new Node[] { t.getSubject(), t.getPredicate(), t.getObject() }) {
			if (!n.isURI() || !(n.getURI().startsWith(DecUtils.RDF_NS) || n.getURI().startsWith(DecUtils.RDFS_NS) || n.getURI().startsWith(DecUtils.OWL_NS))) {
				return false;
			}
		}
		return true;
	}

	private static Set<Triple> close(List<Triple> schema, List<Triple> identities, Reasoner backend) {
		Graph g = GraphFactory.createDefaultGraph();
		schema.forEach(g::add);
		identities.forEach(g::add);
		return new HashSet<>(backend.bind(g).find(Node.ANY, Node.ANY, Node.ANY).toList());
	}

	@Test
	void theGuardFactsOfTheClosureWithAReducedComponentAreTheOnesWithoutItAndTheCopiesOfThem() {
		int checked = 0;
		for (String[] w : IdentityReduceProbeTest.WORLDS) {
			for (int p = 0; p < 3; p++) {
				Reasoner backend = BaseReasoners.create(SlicingKit.PROFILES[p], null, false);
				Graph in = IdentityReduceWorlds.union(SlicingKit.parse(w[1]), SlicingKit.parse(w[2]));
				List<Triple> schema = new ArrayList<>();
				List<Triple> data = new ArrayList<>();
				List<Triple> ids = new ArrayList<>();
				in.find().forEachRemaining(t -> {
					if (Slicing.isSchema(t)) {
						schema.add(t);
					} else {
						data.add(t);
						if (t.getPredicate().getURI().endsWith("#sameAs")) {
							ids.add(t);
						}
					}
				});
				Set<Node> mentioned = new HashSet<>();
				schema.forEach(t -> {
					mentioned.add(t.getSubject());
					mentioned.add(t.getObject());
				});
				Map<Node, Node> parent = new HashMap<>();
				ids.forEach(t -> parent.put(rootOf(parent, t.getSubject()), rootOf(parent, t.getObject())));
				Set<Node> roots = new HashSet<>();
				ids.forEach(t -> roots.add(rootOf(parent, t.getSubject())));
				long before = SliceLinks.REDUCE_DROPPED.get();
				SliceLinks.environmentsOf(data, schema, backend);
				// the components that are reduced all together: the others are kept, and G is not asked of them
				if (SliceLinks.REDUCE_DROPPED.get() - before != roots.size() || ids.isEmpty()) {
					continue;
				}
				Set<Node> bs = new HashSet<>();
				Map<Node, Node> term = new HashMap<>();
				for (Triple t : ids) {
					for (Node n : new Node[] { t.getSubject(), t.getObject() }) {
						if (mentioned.contains(n)) {
							term.put(rootOf(parent, n), n);
						}
					}
				}
				for (Triple t : ids) {
					for (Node n : new Node[] { t.getSubject(), t.getObject() }) {
						if (!mentioned.contains(n)) {
							bs.add(n);
						}
					}
				}
				Map<Node, Node> termOfNode = new HashMap<>();
				for (Node n : bs) {
					termOfNode.put(n, term.get(rootOf(parent, n)));
				}
				Set<Triple> f = close(schema, ids, backend);
				Set<Triple> f1 = close(schema, List.of(), backend);
				String key = w[0] + " " + SlicingKit.NAMES[p];
				for (Triple t : f1) {
					assertTrue(!guard(t) || f.contains(t), key + ": F' is not in F: " + t);
				}
				for (Triple t : f) {
					if (!guard(t) || f1.contains(t)) {
						continue;
					}
					if (vocabularyOnly(t)) {
						continue; // a fact on owl:sameAs as a property (it appears when the closure has a statement with it): see the class
					}
					assertTrue(p > 0, key + ": Micro has a guard fact more with the identities: " + t);
					boolean hasB = bs.contains(t.getSubject()) || bs.contains(t.getObject()) || bs.contains(t.getPredicate());
					assertTrue(hasB, key + ": a guard fact with no node of B: " + t);
					Triple img = Triple.create(termOfNode.getOrDefault(t.getSubject(), t.getSubject()), termOfNode.getOrDefault(t.getPredicate(), t.getPredicate()), termOfNode.getOrDefault(t.getObject(), t.getObject()));
					assertTrue(f1.contains(img), key + ": the image of " + t + " is not in F'");
				}
				checked++;
			}
		}
		assertTrue(checked >= 6, "too few worlds with a reduced component: " + checked);
	}

	private static Node rootOf(Map<Node, Node> parent, Node n) {
		Node at = n;
		while (parent.containsKey(at) && !parent.get(at).equals(at)) {
			at = parent.get(at);
		}
		parent.putIfAbsent(at, at);
		return at;
	}
}
