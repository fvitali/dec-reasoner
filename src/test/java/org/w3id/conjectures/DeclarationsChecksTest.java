/*
 * SPDX-License-Identifier: MIT
 * DeclarationsChecksTest.java - how dec:checkInconsistencies is read: for every world, or for the worlds named.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.Test;

/** A blank subject asks for the control of every world, a named one for that world; the order of the statements does not matter. */
class DeclarationsChecksTest {
	private static final Node CHECK = NodeFactory.createURI(DecUtils.decPrefix + "checkInconsistencies");
	private static final Node LOIS_VIEW = NodeFactory.createURI("urn:example:LoisView");
	private static final Node CLARK_VIEW = NodeFactory.createURI("urn:example:ClarkView");

	private static Triple check(Node subject, boolean value) {
		return Triple.create(subject, CHECK, NodeFactory.createLiteralDT(Boolean.toString(value), org.apache.jena.datatypes.xsd.XSDDatatype.XSDboolean));
	}

	private static Declarations read(Triple... triples) {
		Graph g = GraphFactory.createDefaultGraph();
		for (Triple t : triples) {
			g.add(t);
		}
		return Declarations.read(g);
	}

	@Test
	void blankSubject_isTheGlobalControl() {
		Declarations d = read(check(NodeFactory.createBlankNode(), true));
		assertTrue(d.checkInconsistencies());
		assertEquals(Set.of(), d.checkedWorlds());
	}

	@Test
	void namedSubjects_areTheWorldsAskedOneByOne() {
		Declarations d = read(check(LOIS_VIEW, true), check(CLARK_VIEW, true));
		assertFalse(d.checkInconsistencies());
		assertEquals(Set.of(LOIS_VIEW, CLARK_VIEW), d.checkedWorlds());
	}

	@Test
	void false_asksForNothing_whateverTheOrder() {
		Declarations d = read(check(NodeFactory.createBlankNode(), false), check(LOIS_VIEW, false));
		assertFalse(d.checkInconsistencies());
		assertEquals(Set.of(), d.checkedWorlds());
		Declarations mixed = read(check(NodeFactory.createBlankNode(), true), check(NodeFactory.createBlankNode(), false));
		assertTrue(mixed.checkInconsistencies());
	}

	@Test
	void sameAs_seesTheWorldsAsked() {
		assertFalse(read(check(LOIS_VIEW, true)).sameAs(read(check(CLARK_VIEW, true))));
		assertTrue(read(check(LOIS_VIEW, true)).sameAs(read(check(LOIS_VIEW, true))));
	}
}
