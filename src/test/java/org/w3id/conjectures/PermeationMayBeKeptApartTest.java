/*
 * SPDX-License-Identifier: MIT
 * PermeationMayBeKeptApartTest.java - which statements some world may keep apart when it receives them.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.Test;

/**
 * The filter that lets {@link ReceivedStatements} ask only some statements to the world that receives them: a statement is a candidate when it has a triple term, a term of the DEC
 * namespace, or is a component of a reification. Everything else is content for every world. From the contract of {@link Permeation#mayBeKeptApart}, not from its body.
 */
class PermeationMayBeKeptApartTest {
	private static final String EX = "urn:example:";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private static final Node ALICE = iri("Alice");
	private static final Node KNOWS = iri("knows");
	private static final Node REX = iri("Rex");
	private static final Node DOG = iri("Dog");
	private static final Node DEC_WORLD = NodeFactory.createURI(DecUtils.decPrefix + "epistemicWorld");
	private static final Node TYPE = NodeFactory.createURI(RDF + "type");
	private static final Triple QUOTED = Triple.create(REX, TYPE, DOG);

	private static Node iri(String name) {
		return NodeFactory.createURI(EX + name);
	}

	private static Node quoted() {
		return NodeFactory.createTripleNode(QUOTED);
	}

	@Test
	void aTripleTermInTheObjectIsACandidate() {
		assertTrue(Permeation.mayBeKeptApart(Triple.create(ALICE, KNOWS, quoted())));
	}

	@Test
	void aTripleTermInTheSubjectIsACandidate() {
		assertTrue(Permeation.mayBeKeptApart(Triple.create(quoted(), iri("isKnownBy"), ALICE)));
	}

	@Test
	void aTermOfTheDecNamespaceIsACandidateInAnyPosition() {
		assertTrue(Permeation.mayBeKeptApart(Triple.create(DEC_WORLD, KNOWS, ALICE)), "subject");
		assertTrue(Permeation.mayBeKeptApart(Triple.create(ALICE, DEC_WORLD, REX)), "predicate");
		assertTrue(Permeation.mayBeKeptApart(Triple.create(ALICE, TYPE, DEC_WORLD)), "object");
	}

	@Test
	void theComponentsOfAReificationAreCandidates() {
		Node statement = iri("statementOne");
		for (String component : new String[] { "subject", "predicate", "object" }) {
			assertTrue(Permeation.mayBeKeptApart(Triple.create(statement, NodeFactory.createURI(RDF + component), DOG)), "rdf:" + component);
		}
	}

	@Test
	void anOrdinaryStatementIsContentForEveryWorld() {
		assertFalse(Permeation.mayBeKeptApart(Triple.create(REX, TYPE, DOG)));
		assertFalse(Permeation.mayBeKeptApart(Triple.create(ALICE, KNOWS, REX)));
	}

	@Test
	void theTypeOfAReificationIsNotAComponent() {
		Node statement = iri("statementOne");
		assertFalse(Permeation.mayBeKeptApart(Triple.create(statement, TYPE, NodeFactory.createURI(RDF + "Statement"))));
	}

	@Test
	void aLiteralThatLooksLikeADecNameIsNotATerm() {
		assertFalse(Permeation.mayBeKeptApart(Triple.create(ALICE, iri("label"), NodeFactory.createLiteralString(DecUtils.decPrefix + "epistemicWorld"))));
	}

	@Test
	void anIriOfAnotherNamespaceWithTheSameStartIsNotATerm() {
		Node lookalike = NodeFactory.createURI("http://w3id.org/conjectures-other/epistemicWorld");
		assertFalse(Permeation.mayBeKeptApart(Triple.create(ALICE, TYPE, lookalike)));
	}
}
