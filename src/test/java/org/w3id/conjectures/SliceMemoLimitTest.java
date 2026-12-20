/*
 * SPDX-License-Identifier: MIT
 * SliceMemoLimitTest.java - the limit of the memory of the slices does not break the chain of the runs of a slice, and holds what it keeps.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The cases are the ones of the independent review: with a limit, a run that is over it is not kept, and a later run of the same slice that is under it was kept, which another closure of the same slice
 * then took on top of its own run 1 (made, with other blank nodes) and got a run 2 that speaks of nodes that its run 1 does not have. Backends are simulated (the runs return what the test says).
 */
class SliceMemoLimitTest {
	private static final String EX = "urn:example:";
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";

	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static Node ex(String name) {
		return NodeFactory.createURI(EX + name);
	}

	private static Graph graph(Triple... triples) {
		Graph graph = GraphFactory.createDefaultGraph();
		for (Triple triple : triples) {
			graph.add(triple);
		}
		return graph;
	}

	@AfterEach
	void restore() {
		System.clearProperty(SliceMemo.LIMIT_PROPERTY);
	}

	private final Graph schema = graph(Triple.create(ex("S"), ex("sub"), ex("T")));
	private final Graph slice = graph(Triple.create(ex("a"), ex("type"), ex("S")));
	private final Graph input = graph(Triple.create(ex("S"), ex("sub"), ex("T")), Triple.create(ex("a"), ex("type"), ex("S")));

	/** Run 1 of a closure: a witness of its own with three statements. */
	private Graph run1(Node witness) {
		return graph(Triple.create(ex("a"), ex("has"), witness), Triple.create(witness, ex("type"), ex("T")), Triple.create(witness, ex("label"), ex("l")));
	}

	@Test
	void aRunThatIsNotKeptDetachesTheLaterRunsOfThatSliceInThatClosure() {
		// room for the small run 2, not for the large run 1
		System.setProperty(SliceMemo.LIMIT_PROPERTY, "2");
		SliceMemo memo = new SliceMemo(SliceMemo.Mode.ON);
		Node w1 = NodeFactory.createBlankNode();
		SliceMemo.Session x = memo.open(schema, List.of(slice));
		x.run(0, 1, input, () -> input, in -> run1(w1), null);
		x.run(0, 2, input, () -> input, in -> graph(Triple.create(w1, ex("next"), ex("o"))), null);
		assertEquals(0, memo.heldStatements(), "nothing of the closure X is kept: run 1 is over the limit, and run 2 is about its witness");
		AtomicInteger computed = new AtomicInteger();
		Node y1 = NodeFactory.createBlankNode();
		SliceMemo.Session y = memo.open(schema, List.of(slice));
		y.run(0, 1, input, () -> input, in -> run1(y1), null);
		Graph second = y.run(0, 2, input, () -> input, in -> {
			computed.incrementAndGet();
			return graph(Triple.create(y1, ex("next"), ex("o")));
		}, null);
		assertEquals(1, computed.get(), "run 2 of the closure Y is made on Y's content");
		assertTrue(second.contains(y1, ex("next"), ex("o")), "and it is about the node of Y's run 1");
		assertFalse(second.contains(w1, ex("next"), ex("o")));
		long[] counts = y.drain();
		assertEquals(0, counts[1], "Y takes nothing from the memory");
	}

	@Test
	void aRunThatWasTakenFromTheMemoryDoesNotDetachTheNextOnesThatAreKept() {
		SliceMemo memo = new SliceMemo(SliceMemo.Mode.ON);
		Node w1 = NodeFactory.createBlankNode();
		SliceMemo.Session x = memo.open(schema, List.of(slice));
		x.run(0, 1, input, () -> input, in -> run1(w1), null);
		Node y1 = NodeFactory.createBlankNode();
		SliceMemo.Session y = memo.open(schema, List.of(slice));
		Graph first = y.run(0, 1, input, () -> input, in -> run1(y1), null);
		assertFalse(first.contains(ex("a"), ex("has"), w1), "taken from the memory, on a witness of Y's own");
		assertEquals(1, y.drain()[1]);
		Node latest = first.find(ex("a"), ex("has"), Node.ANY).next().getObject();
		y.run(0, 2, input, () -> input, in -> graph(Triple.create(latest, ex("next"), ex("o"))), null);
		SliceMemo.Session z = memo.open(schema, List.of(slice));
		z.run(0, 1, input, () -> input, in -> null, null);
		Graph second = z.run(0, 2, input, () -> input, in -> null, null);
		assertEquals(1, second.size(), "what Y kept for run 2 is given to Z");
		Node zWitness = z.run(0, 1, input, () -> input, in -> null, null).find(ex("a"), ex("has"), Node.ANY).next().getObject();
		assertTrue(second.contains(zWitness, ex("next"), ex("o")), "on Z's witness of run 1");
	}

	@Test
	void theContentsThatAreNotKeysAreNotHeldAndTheKeysCountAgainstTheLimit() {
		System.setProperty(SliceMemo.LIMIT_PROPERTY, "4");
		SliceMemo memo = new SliceMemo(SliceMemo.Mode.ON);
		for (int i = 0; i < 50; i++) {
			Graph other = graph(Triple.create(ex("a" + i), ex("type"), ex("S")));
			Graph given = graph(Triple.create(ex("S"), ex("sub"), ex("T")), Triple.create(ex("a" + i), ex("type"), ex("S")));
			SliceMemo.Session session = memo.open(schema, List.of(other));
			session.run(0, 1, given, () -> given, in -> graph(Triple.create(ex("a"), ex("p"), ex("b")), Triple.create(ex("a"), ex("q"), ex("b"))), null);
		}
		assertEquals(4, memo.heldStatements(), "the first run, the schema and its slice fit; no other does");
		assertEquals(2, memo.heldContents(), "the schema and the first slice; the 49 other slices are not held");
	}

	@Test
	void theKeepingCountsTheContentsOfTheKeysOnceAndTheyAreSharedByEqualOnes() {
		SliceMemo memo = new SliceMemo(SliceMemo.Mode.ON);
		for (int i = 0; i < 3; i++) {
			Graph again = graph(Triple.create(ex("a"), ex("type"), ex("S")));
			SliceMemo.Session session = memo.open(graph(Triple.create(ex("S"), ex("sub"), ex("T"))), List.of(again));
			session.run(0, 1, input, () -> input, in -> graph(Triple.create(ex("a"), ex("p"), ex("b"))), null);
		}
		assertEquals(2, memo.heldContents(), "one schema and one slice, whatever the number of closures");
		assertEquals(3, memo.heldStatements(), "the run, the schema and the slice");
	}

	/**
	 * The facets that the memory gives back for the first run of a slice ({@link SliceMemo.Side}) are not renamed with the run: they hold no blank node that the backend invented, so a closure that takes them
	 * has none of another closure's nodes. Real Jena Full, a schema that invents witnesses (an existential and a minimum), the facets of the closure of the slice.
	 */
	@Test
	void theFacetsOfTheCertificateHoldNoBlankNodeThatTheBackendInvented() {
		Reasoner backend = BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false);
		String owl = "http://www.w3.org/2002/07/owl#";
		Node some = NodeFactory.createBlankNode();
		Node min = NodeFactory.createBlankNode();
		Node type = NodeFactory.createURI("http://www.w3.org/1999/02/22-rdf-syntax-ns#type");
		Node restriction = NodeFactory.createURI(owl + "Restriction");
		List<Triple> schemaTriples = List.of(Triple.create(some, type, restriction), Triple.create(some, NodeFactory.createURI(owl + "onProperty"), ex("madeIn")),
			Triple.create(some, NodeFactory.createURI(owl + "someValuesFrom"), ex("Place")), Triple.create(ex("Work"), NodeFactory.createURI(RDFS + "subClassOf"), some),
			Triple.create(min, type, restriction), Triple.create(min, NodeFactory.createURI(owl + "onProperty"), ex("hasPart")),
			Triple.create(min, NodeFactory.createURI(owl + "minCardinality"), NodeFactory.createLiteralByValue(1, org.apache.jena.datatypes.xsd.XSDDatatype.XSDnonNegativeInteger)),
			Triple.create(ex("Thing"), NodeFactory.createURI(RDFS + "subClassOf"), min));
		Set<Triple> content = new HashSet<>(schemaTriples);
		Node own = NodeFactory.createBlankNode();
		content.add(Triple.create(ex("w1"), type, ex("Work")));
		content.add(Triple.create(ex("t1"), type, ex("Thing")));
		content.add(Triple.create(ex("t1"), ex("sees"), own));
		content.add(Triple.create(own, type, ex("Thing")));
		WitnessMerge merge = WitnessMerge.prepared(backend, schemaTriples);
		Graph given = GraphFactory.createDefaultGraph();
		content.forEach(given::add);
		org.apache.jena.reasoner.InfGraph closed = backend.bind(given);
		// the closure has witnesses that the backend invented
		Set<Node> inputNodes = new HashSet<>();
		content.forEach(t -> {
			inputNodes.add(t.getSubject());
			inputNodes.add(t.getObject());
		});
		boolean invented = closed.find(Node.ANY, Node.ANY, Node.ANY).toList().stream().anyMatch(t -> t.getSubject().isBlank() && !inputNodes.contains(t.getSubject()) || t.getObject().isBlank() && !inputNodes.contains(t.getObject()));
		assertTrue(invented, "the backend invents blank nodes for these restrictions");
		WitnessMerge.Facets facets = merge.facetsOfClosed(content, closed);
		assertTrue(facets != null, "the facets can be read");
		assertTrue(facets.witnesses() > 0, "and they count the witnesses: " + facets);
		Set<Object> nodes = new HashSet<>();
		nodes.addAll(facets.taint());
		nodes.addAll(facets.occurrences());
		nodes.addAll(facets.anchors());
		nodes.addAll(facets.needs());
		nodes.addAll(facets.typed());
		for (Object node : nodes) {
			if (node instanceof Node n && n.isBlank()) {
				assertTrue(inputNodes.contains(n), "a blank node of the facets that is not one of the slice's own: " + n);
			}
		}
	}
}
