/*
 * SPDX-License-Identifier: MIT
 * LayeredGraphTest.java - two graphs read as one.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The union of two disjoint graphs, read without copying: every search sees both, the size is the sum, and nobody writes. */
class LayeredGraphTest {
	private static Node uri(String name) {
		return NodeFactory.createURI("urn:example:" + name);
	}

	private Graph first;
	private Graph second;
	private LayeredGraph layered;

	@BeforeEach
	void build() {
		first = GraphFactory.createDefaultGraph();
		second = GraphFactory.createDefaultGraph();
		first.add(Triple.create(uri("a"), uri("p"), uri("x")));
		first.add(Triple.create(uri("b"), uri("p"), uri("y")));
		second.add(Triple.create(uri("c"), uri("p"), uri("x")));
		second.add(Triple.create(uri("c"), uri("q"), uri("z")));
		layered = new LayeredGraph(first, second);
	}

	@Test
	void everySearchSeesBothGraphs() {
		assertEquals(4, layered.find().toList().size());
		assertEquals(3, layered.find(Node.ANY, uri("p"), Node.ANY).toList().size());
		assertEquals(Set.of(uri("a"), uri("c")), new HashSet<>(layered.find(Node.ANY, Node.ANY, uri("x")).mapWith(Triple::getSubject).toList()));
		assertEquals(2, layered.find(uri("c"), Node.ANY, Node.ANY).toList().size());
	}

	@Test
	void containsAndSizeAreThoseOfTheUnion() {
		assertTrue(layered.contains(Triple.create(uri("a"), uri("p"), uri("x"))));
		assertTrue(layered.contains(Triple.create(uri("c"), uri("q"), uri("z"))));
		assertFalse(layered.contains(Triple.create(uri("a"), uri("q"), uri("z"))));
		assertEquals(4, layered.size());
		assertFalse(layered.isEmpty());
	}

	@Test
	void nobodyWritesToIt() {
		Triple t = Triple.create(uri("d"), uri("p"), uri("w"));
		assertThrows(UnsupportedOperationException.class, () -> layered.add(t));
		assertThrows(UnsupportedOperationException.class, () -> layered.delete(Triple.create(uri("a"), uri("p"), uri("x"))));
		assertEquals(4, layered.size());
	}
}
