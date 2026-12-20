/*
 * SPDX-License-Identifier: MIT
 * ReceivedStatementsTest.java - what a world keeps apart of what it receives: know, split and the view without the statements kept apart.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * From the contract of {@link ReceivedStatements}: a statement that a world keeps apart when it writes it ({@link Permeation#isKeptApart}) is kept apart when it receives it, so
 * the world takes the rest as content and keeps those aside. Worlds are built by hand; the donors are plain graphs.
 */
class ReceivedStatementsTest {
	private static final String EX = "urn:example:";
	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private static final Node ALICE = iri("Alice");
	private static final Node KNOWS = iri("knows");
	private static final Node REX = iri("Rex");
	private static final Node DOG = iri("Dog");
	private static final Node TYPE = NodeFactory.createURI(RDF + "type");
	private static final Triple REX_IS_A_DOG = Triple.create(REX, TYPE, DOG);
	private static final Triple ALICE_KNOWS_REX = Triple.create(ALICE, KNOWS, REX);
	/** A statement that cites a triple term with a predicate that nobody governs. */
	private static final Triple QUOTATION = Triple.create(ALICE, iri("mentions"), NodeFactory.createTripleNode(REX_IS_A_DOG));
	/** A statement of the DEC namespace. */
	private static final Triple DEC_STATEMENT = Triple.create(iri("Lassie"), TYPE, NodeFactory.createURI(DecUtils.decPrefix + "epistemicWorld"));

	private Declarations nothingGoverned;
	private Declarations aliceKnowsTripleTerms;
	private DecWorld reality;

	private static Node iri(String name) {
		return NodeFactory.createURI(EX + name);
	}

	private static Graph graphOf(Triple... triples) {
		Graph graph = new SetGraph();
		for (Triple t : triples) {
			graph.add(t);
		}
		return graph;
	}

	private static Set<Triple> contentOf(Graph graph) {
		return graph.find().toSet();
	}

	/** A world named in the reality with the given types. */
	private DecWorld world(String name, String... types) {
		DecWorld world = new DecWorld(name, DecWorld.Kind.NAMED, reality, iri(name), new SetGraph());
		for (String type : types) {
			world.attribute(type, true, null);
		}
		return world;
	}

	@BeforeEach
	void setUp() {
		reality = new DecWorld("reality", DecWorld.Kind.REALITY, null, null, new SetGraph());
		nothingGoverned = Declarations.read(new SetGraph());
		aliceKnowsTripleTerms = Declarations.read(graphOf(Triple.create(KNOWS, TYPE, NodeFactory.createURI(DecUtils.decPrefix + "epistemicPredicate"))));
	}

	// ---- a graph with nothing to keep apart

	@Test
	void aGraphWithOnlyOrdinaryStatementsIsHandedOnAsItIs() {
		ReceivedStatements received = new ReceivedStatements(nothingGoverned);
		Graph handed = graphOf(REX_IS_A_DOG, ALICE_KNOWS_REX);
		ReceivedStatements.Split split = received.split(world("conjecture", "conjectural"), handed);
		assertSame(handed, split.rest());
		assertNull(split.apart());
	}

	// ---- what the world keeps apart depends on the world

	@Test
	void aQuotedTripleTermStaysApartInAConjecture() {
		ReceivedStatements received = new ReceivedStatements(nothingGoverned);
		ReceivedStatements.Split split = received.split(world("conjecture", "conjectural"), graphOf(REX_IS_A_DOG, QUOTATION));
		assertEquals(Set.of(REX_IS_A_DOG), contentOf(split.rest()));
		assertEquals(Set.of(QUOTATION), contentOf(split.apart()));
	}

	@Test
	void aDecStatementIsContentForAConjectureAndApartForTheReality() {
		ReceivedStatements received = new ReceivedStatements(nothingGoverned);
		Graph handed = graphOf(REX_IS_A_DOG, DEC_STATEMENT);
		ReceivedStatements.Split inConjecture = received.split(world("conjecture", "conjectural"), handed);
		assertSame(handed, inConjecture.rest(), "a conjecture takes everything");
		assertNull(inConjecture.apart());
		ReceivedStatements.Split inReality = received.split(reality, handed);
		assertEquals(Set.of(REX_IS_A_DOG), contentOf(inReality.rest()));
		assertEquals(Set.of(DEC_STATEMENT), contentOf(inReality.apart()));
	}

	@Test
	void theCitationOfATripleTermByAGoverningPredicateIsContentForAWorldThatGivesToItsContext() {
		Triple citation = Triple.create(ALICE, KNOWS, NodeFactory.createTripleNode(REX_IS_A_DOG));
		ReceivedStatements received = new ReceivedStatements(aliceKnowsTripleTerms);
		Graph handed = graphOf(citation, REX_IS_A_DOG);
		ReceivedStatements.Split inKnowledge = received.split(world("knowledge", "epistemic"), handed);
		assertSame(handed, inKnowledge.rest(), "an epistemic world takes the citation as content");
		assertNull(inKnowledge.apart());
		ReceivedStatements.Split inBelief = received.split(world("belief", "doxastic"), handed);
		assertEquals(Set.of(REX_IS_A_DOG), contentOf(inBelief.rest()), "a belief keeps it apart");
		assertEquals(Set.of(citation), contentOf(inBelief.apart()));
		ReceivedStatements.Split inReality = received.split(reality, handed);
		assertEquals(Set.of(citation), contentOf(inReality.apart()), "the reality keeps the citation of a triple term apart");
	}

	@Test
	void theComponentsOfAReificationThatTheWorldCitesStayApart() {
		Node statement = iri("statementOne");
		Triple component = Triple.create(statement, NodeFactory.createURI(RDF + "subject"), REX);
		ReceivedStatements received = new ReceivedStatements(nothingGoverned);
		Graph handed = graphOf(REX_IS_A_DOG, component);
		DecWorld plain = world("plain", "conjectural");
		assertSame(handed, received.split(plain, handed).rest(), "a world that does not cite the reification takes the component as content");
		DecWorld citing = world("citing", "conjectural");
		citing.keepReificationApart(statement);
		ReceivedStatements.Split split = received.split(citing, handed);
		assertEquals(Set.of(REX_IS_A_DOG), contentOf(split.rest()));
		assertEquals(Set.of(component), contentOf(split.apart()));
	}

	// ---- know

	@Test
	void theStatementsTheLayerIsToldToHoldAreTheOnlyOnesAsked() {
		ReceivedStatements received = new ReceivedStatements(nothingGoverned);
		Graph layer = graphOf(REX_IS_A_DOG, QUOTATION);
		received.know(layer, List.of());
		ReceivedStatements.Split split = received.split(world("conjecture", "conjectural"), layer);
		assertSame(layer, split.rest(), "the layer was declared with no candidates, so nothing is asked of its statements");
		assertNull(split.apart());
	}

	@Test
	void aLayerToldToHoldACandidateIsReadThroughTheViewWithoutIt() {
		ReceivedStatements received = new ReceivedStatements(nothingGoverned);
		Graph layer = graphOf(REX_IS_A_DOG, QUOTATION);
		received.know(layer, List.of(QUOTATION));
		ReceivedStatements.Split split = received.split(world("conjecture", "conjectural"), layer);
		assertEquals(Set.of(REX_IS_A_DOG), contentOf(split.rest()));
		assertEquals(Set.of(QUOTATION), contentOf(split.apart()));
	}

	@Test
	void withoutKnowTheLayerIsReadOnceAndTheCandidatesAreFound() {
		ReceivedStatements received = new ReceivedStatements(nothingGoverned);
		Graph layer = graphOf(REX_IS_A_DOG, QUOTATION);
		assertEquals(Set.of(QUOTATION), contentOf(received.split(world("a", "conjectural"), layer).apart()));
		assertEquals(Set.of(QUOTATION), contentOf(received.split(world("b", "doxastic"), layer).apart()), "a second world of another kind finds the same candidates");
	}

	// ---- split: layers and sharing

	@Test
	void onlyTheLayerThatHasAStatementKeptApartIsWrapped() {
		ReceivedStatements received = new ReceivedStatements(nothingGoverned);
		Graph plainLayer = graphOf(REX_IS_A_DOG);
		Graph quotingLayer = graphOf(ALICE_KNOWS_REX, QUOTATION);
		Graph handed = UnionGraph.of(List.of(plainLayer, quotingLayer));
		ReceivedStatements.Split split = received.split(world("conjecture", "conjectural"), handed);
		List<Graph> layers = UnionGraph.layersOf(split.rest());
		assertEquals(2, layers.size());
		assertSame(plainLayer, layers.get(0), "the layer with nothing apart is the same graph");
		assertNotSame(quotingLayer, layers.get(1));
		assertEquals(Set.of(REX_IS_A_DOG, ALICE_KNOWS_REX), contentOf(split.rest()));
		assertEquals(Set.of(QUOTATION), contentOf(split.apart()));
	}

	@Test
	void whatIsKeptApartInEveryLayerIsCollected() {
		Triple otherQuotation = Triple.create(iri("Bruno"), iri("mentions"), NodeFactory.createTripleNode(Triple.create(iri("Tom"), TYPE, iri("Cat"))));
		ReceivedStatements received = new ReceivedStatements(nothingGoverned);
		Graph handed = UnionGraph.of(List.of(graphOf(QUOTATION, REX_IS_A_DOG), graphOf(otherQuotation, ALICE_KNOWS_REX)));
		ReceivedStatements.Split split = received.split(world("conjecture", "conjectural"), handed);
		assertEquals(Set.of(QUOTATION, otherQuotation), contentOf(split.apart()));
		assertEquals(Set.of(REX_IS_A_DOG, ALICE_KNOWS_REX), contentOf(split.rest()));
	}

	@Test
	void theSameGraphAndTheSameKindOfReceiverGiveTheSameAnswer() {
		ReceivedStatements received = new ReceivedStatements(nothingGoverned);
		Graph handed = graphOf(REX_IS_A_DOG, QUOTATION);
		ReceivedStatements.Split first = received.split(world("one", "conjectural"), handed);
		assertSame(first, received.split(world("two", "doxastic"), handed), "two worlds that are neither the reality nor give to their context");
		assertNotSame(first, received.split(world("three", "epistemic"), handed), "a world that gives to its context is another kind of receiver");
		assertNotSame(first, received.split(reality, handed), "the reality is another kind of receiver");
	}

	@Test
	void aWorldThatKeepsReificationsApartIsNotAnsweredFromWhatAnotherOneGot() {
		Node statement = iri("statementOne");
		Triple component = Triple.create(statement, NodeFactory.createURI(RDF + "object"), DOG);
		ReceivedStatements received = new ReceivedStatements(nothingGoverned);
		Graph handed = graphOf(REX_IS_A_DOG, component);
		DecWorld plain = world("plain", "conjectural");
		DecWorld citing = world("citing", "conjectural");
		citing.keepReificationApart(statement);
		assertSame(handed, received.split(plain, handed).rest());
		assertEquals(Set.of(component), contentOf(received.split(citing, handed).apart()));
		assertSame(handed, received.split(world("plainAgain", "conjectural"), handed).rest(), "and a plain world after it still takes everything");
	}

	// ---- the view without the statements kept apart

	@Test
	void theViewWithoutTheStatementsHoldsTheRestAndRefusesWrites() {
		ReceivedStatements received = new ReceivedStatements(nothingGoverned);
		Graph layer = graphOf(REX_IS_A_DOG, ALICE_KNOWS_REX, QUOTATION);
		Graph rest = received.split(world("conjecture", "conjectural"), layer).rest();
		assertEquals(2, rest.size(), "the layer has three statements, one is kept apart");
		assertFalse(rest.contains(QUOTATION));
		assertTrue(rest.contains(REX_IS_A_DOG));
		assertTrue(rest.contains(Triple.create(REX, Node.ANY, Node.ANY)), "a pattern finds the statement that stays");
		assertFalse(rest.contains(Triple.create(ALICE, iri("mentions"), Node.ANY)), "a pattern does not find the one kept apart");
		assertEquals(Set.of(REX_IS_A_DOG), rest.find(REX, Node.ANY, Node.ANY).toSet());
		assertEquals(3, layer.size(), "the layer itself is not touched");
		assertThrows(UnsupportedOperationException.class, () -> rest.add(Triple.create(iri("a"), iri("b"), iri("c"))));
		assertThrows(UnsupportedOperationException.class, () -> rest.delete(REX_IS_A_DOG));
	}

	@Test
	void theViewAnswersTheWorldsOfAnotherKindWithTheirOwnCandidates() {
		ReceivedStatements received = new ReceivedStatements(nothingGoverned);
		Graph layer = graphOf(REX_IS_A_DOG, DEC_STATEMENT, QUOTATION);
		ReceivedStatements.Split inReality = received.split(reality, layer);
		assertEquals(Set.of(REX_IS_A_DOG, QUOTATION), contentOf(inReality.rest()), "the reality keeps apart the DEC statement, and a triple term it does not govern stays content");
		assertEquals(Set.of(DEC_STATEMENT), contentOf(inReality.apart()));
		ReceivedStatements.Split inConjecture = received.split(world("conjecture", "conjectural"), layer);
		assertEquals(Set.of(REX_IS_A_DOG, DEC_STATEMENT), contentOf(inConjecture.rest()));
		assertEquals(Set.of(QUOTATION), contentOf(inConjecture.apart()));
	}
}
