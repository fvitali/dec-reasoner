/*
 * SPDX-License-Identifier: MIT
 * NestedKnowledgeStopsAtDoxasticTest.java - example N3 of the viewer: what Carla knows inside what Bruno believes stays in Bruno's world.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Bruno believes {@code :brunoBelief}, which says that Carla knows {@code :carlaKnowledge}. The knowledge gives to Bruno's world, which is doxastic and gives
 * nothing on: the content, and what the reasoner derives from it, is in Bruno's world and not in the reality, that is, not in the default graph of the answer.
 * Plain tests through SPARQL on the public interface.
 */
class NestedKnowledgeStopsAtDoxasticTest {
	private static final String DATA = """
		:believes a dec:doxasticPredicate . :knows a dec:epistemicPredicate .
		:Bruno :believes :brunoBelief .
		:brunoBelief { :Carla :knows :carlaKnowledge . }
		:carlaKnowledge { :Rex a :Dog . :Dog rdfs:subClassOf :Animal . }
		""";

	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void theKnowledgeIsInBrunosWorldAndNotInTheReality(Profile profile) {
		Harness h = Harness.fresh(profile).load(DATA);
		for (String triple : new String[] { ":Rex a :Dog", ":Dog rdfs:subClassOf :Animal", ":Rex a :Animal" }) {
			h.expectRoot(triple, false);
			assertEquals(Set.of("?x=\"true\"^^xsd:boolean"), h.rows("SELECT ?x WHERE { BIND(EXISTS { GRAPH :brunoBelief { " + triple + " } } AS ?x) }"), triple + " is in Bruno's world");
		}
		// the citation inside Bruno's world is about :carlaKnowledge itself: the epistemic counterpart of the graph there holds what the graph holds by itself, and a counterpart
		// exists only if it is different
		assertEquals(Set.of("?c=urn:example:carlaKnowledge"), h.rows("SELECT ?c WHERE { GRAPH :brunoBelief { :Carla :knows ?c } }"), "Carla's knowledge is cited in Bruno's world");
		assertFalse(h.askRoot("GRAPH dec:counterparts { ?c dec:counterpartOf :carlaKnowledge }"), "and it has no counterpart");
		h.expectRoot(":Carla :knows :carlaKnowledge", false);
		assertTrue(h.rows("SELECT ?s WHERE { ?s ?p :Dog }").isEmpty(), "nothing about Dog in the default graph");
		assertTrue(h.rows("SELECT ?s WHERE { :Rex ?p ?s }").isEmpty(), "nothing about Rex in the default graph");
		// N3::carlaKnowledge, cited only inside Bruno's world, is a doxastic world of the reality (no type before: it was a plain graph),
		// and an epistemic one in the world that cites it, whose graph says so; the graph holds what a doxastic world holds, its closure
		h.expectRoot(":carlaKnowledge a dec:doxasticWorld", true).expectRoot(":carlaKnowledge a dec:epistemicWorld", false);
		assertTrue(h.askGraph(":brunoBelief", ":carlaKnowledge a dec:epistemicWorld"), "the type relative to the container is in the graph of the container");
		assertFalse(h.askGraph(":brunoBelief", ":carlaKnowledge a dec:doxasticWorld"));
		assertFalse(h.askRoot(":carlaKnowledge a dec:cognitiveWorld"), "no class above the most specific type");
		assertEquals(Set.of("?x=\"true\"^^xsd:boolean"), h.rows("SELECT ?x WHERE { BIND(EXISTS { GRAPH :carlaKnowledge { :Rex a :Animal } } AS ?x) }"), "the graph is a doxastic world: it holds its closure");
	}
}
