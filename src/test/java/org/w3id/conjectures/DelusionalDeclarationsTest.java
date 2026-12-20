/*
 * SPDX-License-Identifier: MIT
 * DelusionalDeclarationsTest.java - how the delusional predicates are read, and which statements are schema (E1, A3).
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.Test;

/**
 * {@code :denies a dec:delusionalPredicate} and {@code :deniedBy a dec:delusionalReversePredicate} declare a predicate that governs a doxastic world and declares it delusional;
 * {@code rdfs:range dec:delusionalWorld} (or {@code owl:range}) declares nothing; the schema statements of a world are not compared with the reality.
 */
class DelusionalDeclarationsTest {
	private static final Node DENIES = NodeFactory.createURI("urn:example:denies");
	private static final Node DENIED_BY = NodeFactory.createURI("urn:example:deniedBy");
	private static final Node REJECTS = NodeFactory.createURI("urn:example:rejects");

	private static Node dec(String name) {
		return NodeFactory.createURI(DecUtils.decPrefix + name);
	}

	private static Declarations read(Triple... triples) {
		Graph g = GraphFactory.createDefaultGraph();
		for (Triple t : triples) {
			g.add(t);
		}
		return Declarations.read(g);
	}

	@Test
	void aDelusionalPredicate_governsADoxasticWorldAndIsDelusional() {
		Declarations d = read(Triple.create(DENIES, DecUtils.RDF_TYPE, dec("delusionalPredicate")));
		assertEquals(Set.of(DENIES), d.delusionalForward());
		assertEquals(Set.of("doxastic"), d.forwardTypes(DENIES));
		assertEquals(Set.of(), d.delusionalReverse());
		assertTrue(d.isCognitive(DENIES));
	}

	@Test
	void aDelusionalReversePredicate_isTheSameWithTheEndsExchanged() {
		Declarations d = read(Triple.create(DENIED_BY, DecUtils.RDF_TYPE, dec("delusionalReversePredicate")));
		assertEquals(Set.of(DENIED_BY), d.delusionalReverse());
		assertEquals(Set.of("doxastic"), d.reverseTypes(DENIED_BY));
		assertEquals(Set.of(), d.delusionalForward());
	}

	@Test
	void aRangeDelusionalWorld_declaresNothing() {
		for (Node range : List.of(DecUtils.RDFS_RANGE, DecUtils.OWL_RANGE)) {
			Declarations d = read(Triple.create(REJECTS, range, dec("delusionalWorld")), Triple.create(REJECTS, range, dec("doxasticWorld")));
			assertEquals(Set.of(), d.delusionalForward());
			assertEquals(Set.of(), d.forwardTypes(REJECTS));
			assertFalse(d.isCognitive(REJECTS));
		}
	}

	@Test
	void anOrdinaryPredicate_isNotDelusional() {
		Declarations d = read(Triple.create(DENIES, DecUtils.RDF_TYPE, dec("doxasticPredicate")));
		assertEquals(Set.of(), d.delusionalForward());
		assertFalse(d.sameAs(read(Triple.create(DENIES, DecUtils.RDF_TYPE, dec("delusionalPredicate")))), "the tree is not reused for a predicate that has become delusional");
	}

	@Test
	void schemaStatements_areTheOnesAboutClassesPropertiesAndShapes() {
		Node superman = NodeFactory.createURI("urn:example:Superman");
		Node hero = NodeFactory.createURI("urn:example:Hero");
		Node flies = NodeFactory.createURI("urn:example:canFly");
		assertTrue(DecUtils.isSchemaTriple(Triple.create(hero, NodeFactory.createURI(DecUtils.RDFS_NS + "subClassOf"), superman)));
		assertTrue(DecUtils.isSchemaTriple(Triple.create(hero, DecUtils.RDF_TYPE, NodeFactory.createURI(DecUtils.OWL_NS + "Class"))));
		assertTrue(DecUtils.isSchemaTriple(Triple.create(flies, DecUtils.RDFS_RANGE, hero)));
		assertTrue(DecUtils.isSchemaTriple(Triple.create(hero, NodeFactory.createURI(DecUtils.SHACL_NS + "targetClass"), hero)));
		assertFalse(DecUtils.isSchemaTriple(Triple.create(superman, DecUtils.RDF_TYPE, hero)));
		assertFalse(DecUtils.isSchemaTriple(Triple.create(superman, flies, NodeFactory.createLiteralByValue(true))));
		assertFalse(DecUtils.isSchemaTriple(Triple.create(superman, NodeFactory.createURI(DecUtils.RDFS_NS + "label"), NodeFactory.createLiteralString("Kal-El"))));
		assertFalse(DecUtils.isSchemaTriple(Triple.create(superman, DecUtils.OWL_SAME_AS, NodeFactory.createURI("urn:example:ClarkKent"))));
	}
}
