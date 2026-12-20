/*
 * SPDX-License-Identifier: MIT
 * SharedWorldsHaveNoChildrenTest.java - the tree of the worlds never has an occurrence below a shared world.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.junit.jupiter.api.Test;

/**
 * A shared world is no cognitive world and is held like a verbatim one ({@link DecWorld#isHeld}): the registry does not follow the citations it contains, so the occurrence of a shared
 * world has no children, in the reality or inside another world, and a world that is given the shared type by a statement it receives is not expanded either. That is why a child can never
 * have a shared world as its context, and why {@link WorldLinks} needs no link from a shared context to its children. Worlds are built by the registry from TriG text.
 */
class SharedWorldsHaveNoChildrenTest {
	private static final String PREFIXES = """
		@prefix : <http://example.org/> .
		@prefix dec: <http://w3id.org/conjectures/> .
		@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
		:believes a dec:doxasticPredicate . :knows a dec:epistemicPredicate . :supposes a dec:conjecturalPredicate .
		""";

	/** The tree that the registry builds for the data, link included. */
	private static DecWorld treeOf(String trig) {
		DatasetGraph dataset = DatasetGraphFactory.create();
		RDFParser.create().source(new StringReader(PREFIXES + trig)).lang(Lang.TRIG).parse(dataset);
		Graph reality = dataset.getDefaultGraph();
		Map<Node, Graph> named = new HashMap<>();
		dataset.listGraphNodes().forEachRemaining(g -> named.put(g, dataset.getGraph(g)));
		WorldRegistry registry = new WorldRegistry(Declarations.read(reality), named, DecUtils.DEFAULT_GRAPH_TYPE, UseCounterparts.AUTO, new DerivedCitations(),
			WorldAliases.none(), false, Deadline.NONE);
		return registry.build(reality);
	}

	private static List<DecWorld> sharedOccurrences(DecWorld reality) {
		return reality.descendants().stream().filter(world -> world.hasType("shared")).toList();
	}

	private static void assertNoChildren(String trig, int expectedShared) {
		List<DecWorld> shared = sharedOccurrences(treeOf(trig));
		assertEquals(expectedShared, shared.size(), "the shared occurrences of the tree");
		for (DecWorld world : shared) {
			assertTrue(world.children().isEmpty(), world.id() + " is shared and has children: " + world.children().keySet());
		}
	}

	@Test
	void aSharedWorldInTheRealityCitingWorldsOfEveryTypeHasNoChildren() {
		assertNoChildren("""
			:S a dec:sharedWorld .
			:S { :Ann :believes :B . :Bob :knows :K . :Cy :supposes :C . :D :p << :x :q :y >> }
			:B { :b a :T } :K { :k a :T } :C { :c a :T }
			""", 1);
	}

	@Test
	void aSharedWorldInsideAnotherWorldHasNoChildren() {
		assertNoChildren("""
			:Alice :believes :A .
			:A { :Bob :believes :B . :S2 a dec:sharedWorld }
			:S2 { :Cy :knows :K . :Dee :believes :B }
			:B { :b a :T } :K { :k a :T }
			""", 1);
	}

	@Test
	void aWorldThatReceivesTheSharedTypeFromAStatementItIsGivenHasNoChildren() {
		// :A is believed in the reality, and a shared world says that :A is shared: the reality receives the declaration, as it would if it had been written there
		String trig = """
			:S a dec:sharedWorld .
			:Alice :believes :A .
			:S { :A a dec:sharedWorld }
			:A { :Bob :knows :B . :Cy :supposes :C }
			:B { :b a :T } :C { :c a :T }
			""";
		DecWorld reality = treeOf(trig);
		List<DecWorld> shared = sharedOccurrences(reality);
		assertFalse(shared.isEmpty(), "the declaration reaches the reality, so :A is shared there");
		for (DecWorld world : shared) {
			assertTrue(world.children().isEmpty(), world.id() + " is shared and has children: " + world.children().keySet());
		}
	}
}
