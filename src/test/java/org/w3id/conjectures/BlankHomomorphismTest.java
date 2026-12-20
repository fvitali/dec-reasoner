/*
 * SPDX-License-Identifier: MIT
 * BlankHomomorphismTest.java - the support comparison of closures with blank nodes tells the equivalent from the ones that are not.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.Test;

/** The comparison of {@link BlankHomomorphism}, with the cases that a wrong one would get wrong: renaming, a redundant witness, a lost witness, a different ground part, a chain, a constant. */
class BlankHomomorphismTest {
	private static Node u(String name) {
		return NodeFactory.createURI("urn:example:hom:" + name);
	}

	private static Node b(String label) {
		return NodeFactory.createBlankNode(label);
	}

	private static Triple t(Node s, String p, Node o) {
		return Triple.create(s, u(p), o);
	}

	@Test
	void renamedBlankNodesAreEquivalent() {
		assertTrue(BlankHomomorphism.compare(List.of(t(u("x"), "p", b("1")), t(b("1"), "type", u("D"))), List.of(t(u("x"), "p", b("2")), t(b("2"), "type", u("D"))), Set.of()).equivalent());
	}

	@Test
	void aWitnessThatIsRedundantUnderTheMapIsEquivalent() {
		List<Triple> with = List.of(t(u("x"), "p", u("y")), t(u("y"), "type", u("D")), t(u("x"), "p", b("1")), t(b("1"), "type", u("D")));
		List<Triple> without = List.of(t(u("x"), "p", u("y")), t(u("y"), "type", u("D")));
		assertTrue(BlankHomomorphism.compare(with, without, Set.of()).equivalent());
	}

	@Test
	void aLostWitnessIsNotEquivalent() {
		List<Triple> with = List.of(t(u("x"), "p", u("y")), t(u("x"), "p", b("1")), t(b("1"), "type", u("D")));
		List<Triple> without = List.of(t(u("x"), "p", u("y")), t(b("2"), "type", u("D")));
		BlankHomomorphism.Verdict verdict = BlankHomomorphism.compare(with, without, Set.of());
		assertFalse(verdict.equivalent(), "the second does not say that x has a p of type D");
		assertTrue(verdict.reason().contains("does not imply"), verdict.reason());
	}

	@Test
	void aDifferentGroundPartIsNotEquivalent() {
		assertFalse(BlankHomomorphism.compare(List.of(t(u("x"), "p", u("y"))), List.of(t(u("x"), "p", u("z"))), Set.of()).equivalent());
	}

	@Test
	void aChainOfBlankNodesIsMappedAsAWhole() {
		List<Triple> chain = List.of(t(u("x"), "p", b("1")), t(b("1"), "p", b("2")), t(b("2"), "type", u("D")));
		List<Triple> broken = List.of(t(u("x"), "p", b("3")), t(b("3"), "p", b("4")), t(b("5"), "type", u("D")));
		assertFalse(BlankHomomorphism.compare(chain, broken, Set.of()).equivalent());
		List<Triple> folded = List.of(t(u("x"), "p", b("3")), t(b("3"), "p", b("3")), t(b("3"), "type", u("D")));
		assertTrue(BlankHomomorphism.compare(chain, folded, Set.of()).equivalent() == false, "the chain does not map on a loop that the chain does not say: the loop does not map on the chain");
	}

	@Test
	void aLoopIsMappedOnlyOnALoop() {
		List<Triple> loop = List.of(t(u("x"), "p", b("1")), t(b("1"), "p", b("1")));
		List<Triple> noLoop = List.of(t(u("x"), "p", b("2")), t(b("2"), "p", b("3")));
		assertFalse(BlankHomomorphism.compare(loop, noLoop, Set.of()).equivalent());
	}

	@Test
	void aDeclaredBlankNodeIsAConstant() {
		Node declared = b("declared");
		assertFalse(BlankHomomorphism.compare(List.of(t(declared, "p", u("y"))), List.of(t(b("other"), "p", u("y"))), Set.of(declared)).equivalent());
		assertTrue(BlankHomomorphism.compare(List.of(t(declared, "p", u("y"))), List.of(t(declared, "p", u("y"))), Set.of(declared)).equivalent());
	}

	@Test
	void rowsAreReadWithTheObjectAsTheRestOfTheRow() {
		String blank = "42639bf0-2ab5-457f-9597-ba1a907a58c2";
		assertTrue(BlankHomomorphism.isInventedLabel(blank));
		assertFalse(BlankHomomorphism.isInventedLabel(":x"));
		assertTrue(BlankHomomorphism.compareRows(List.of(":x :p " + blank, blank + " rdf:type :D", ":x :label a b c"), List.of(":x :p 11111111-2ab5-457f-9597-ba1a907a58c2", "11111111-2ab5-457f-9597-ba1a907a58c2 rdf:type :D",
			":x :label a b c")).equivalent());
		assertFalse(BlankHomomorphism.compareRows(List.of(":x :label a b c"), List.of(":x :label a b d")).equivalent());
	}
}
