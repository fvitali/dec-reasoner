/*
 * SPDX-License-Identifier: MIT
 * ClosedForSymmetryTest.java - the closedFor comparison of two graphs gives the same outcome whichever of the two is first.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Two worlds are compared once for each pair, so the outcome must not depend on which is the first: a blank node on either side corresponds to
 * an explicit value (no disagreement), and a clash is a clash from both sides.
 */
class ClosedForSymmetryTest {
	private static final Node WINGS = NodeFactory.createURI("urn:example:wings");
	private static final Node SUPERMAN = NodeFactory.createURI("urn:example:Superman");
	private static final Node CLOSED_FOR = NodeFactory.createURI(DecUtils.decPrefix + "closedFor");
	private static final Node RDF_SUBJECT = NodeFactory.createURI("http://www.w3.org/1999/02/22-rdf-syntax-ns#subject");

	private static Node number(int n) {
		return NodeFactory.createLiteralDT(Integer.toString(n), org.apache.jena.datatypes.xsd.XSDDatatype.XSDinteger);
	}

	private static Graph wings(Node... values) {
		Graph g = GraphFactory.createDefaultGraph();
		for (Node value : values) {
			g.add(Triple.create(SUPERMAN, WINGS, value));
		}
		return g;
	}

	private static List<ClosedForControl.Clash> clashes(Graph a, Graph b) {
		Graph reality = GraphFactory.createDefaultGraph();
		reality.add(Triple.create(RDF_SUBJECT, CLOSED_FOR, WINGS));
		DecWorld world = new DecWorld("R", DecWorld.Kind.REALITY, null, null, reality);
		world.setGraphs(reality, GraphFactory.createDefaultGraph());
		return new ClosedForControl(Declarations.read(reality), world).clashes(a, b);
	}

	static Stream<Object[]> pairs() {
		Node blank = NodeFactory.createBlankNode();
		return Stream.of(
			new Object[] { "explicit values that differ", wings(number(2)), wings(number(0)), true },
			new Object[] { "the same value", wings(number(2)), wings(number(2)), false },
			new Object[] { "a blank node and an explicit value", wings(blank), wings(number(2)), false },
			new Object[] { "a blank node, and two values", wings(blank), wings(number(2), number(3)), false },
			new Object[] { "a blank node and a value, against two values", wings(blank, number(5)), wings(number(2), number(3)), true },
			new Object[] { "a world that says nothing of the subject", wings(), wings(number(2)), false });
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("pairs")
	void theOutcomeDoesNotDependOnTheOrderOfTheTwoWorlds(String description, Graph a, Graph b, boolean disagree) {
		List<ClosedForControl.Clash> forward = clashes(a, b);
		List<ClosedForControl.Clash> backward = clashes(b, a);
		assertEquals(disagree, !forward.isEmpty(), description + ": first order");
		assertEquals(disagree, !backward.isEmpty(), description + ": swapped");
		if (disagree) {
			assertEquals(Set.of(SUPERMAN), forward.get(0).keys());
			assertTrue(backward.get(0).keys().contains(SUPERMAN));
		}
	}
}
