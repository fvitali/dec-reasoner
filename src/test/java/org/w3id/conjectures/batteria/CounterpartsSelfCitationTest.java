/*
 * SPDX-License-Identifier: MIT
 * CounterpartsSelfCitationTest.java - a world that cites itself cites the world it is in, and counterparts that hold the same are one.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * The cases of the viewer examples N24 and N25 (examples.html), where a conjecture cites itself because it receives the attribution that cites it: the citation
 * inside the graph names the graph, the citation inside a counterpart names that counterpart (the same one, not a new one), and no graph cites a counterpart of
 * itself in place of itself (decisions of 2026-11-29 and 2026-11-30, "Counterparts only if different" and "Circles" in docs/invarianti.md). Plain tests through SPARQL on the public interface.
 */
class CounterpartsSelfCitationTest {
	private static final String COUNTERPARTS = "SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?x } }";
	private static final String KINDS_IN_KNOWLEDGE = "SELECT ?kind WHERE { :Alice :knows ?k . GRAPH ?k { :Bruno :conjectures ?c } GRAPH ?c { :MobyDick a ?kind } "
		+ "FILTER (?kind IN (:Mammal, :Animal, :Living)) }";
	private static final String KINDS_IN_BELIEF = "SELECT ?kind WHERE { :Alice :believes ?a . GRAPH ?a { :Bruno :conjectures ?w } GRAPH ?w { :MobyDick a ?kind } "
		+ "FILTER (?kind IN (:Fish, :Mammal)) }";

	/** N25: the book Alice knows cites Bruno's conjecture, which receives the book and so cites itself. */
	private static String knowledge() {
		return ":knows a dec:epistemicPredicate . :conjectures a dec:conjecturalPredicate .\n" + t(":Animal rdfs:subClassOf :Living") + t(":Alice :knows :biologyBook")
			+ world(":biologyBook", t(":Whale rdfs:subClassOf :Mammal"), t(":Mammal rdfs:subClassOf :Animal"), t(":Bruno :conjectures :mobyConjecture"))
			+ world(":mobyConjecture", t(":MobyDick a :Whale"));
	}

	/** N24: Bruno's conjecture inside Alice's belief receives the belief and so cites itself. */
	private static String belief() {
		return ":believes a dec:doxasticPredicate . :conjectures a dec:conjecturalPredicate .\n" + t(":Whale rdfs:subClassOf :Mammal") + t(":Alice :believes :aliceView")
			+ world(":aliceView", t(":Whale rdfs:subClassOf :Fish"), t(":Bruno :conjectures :mobyConjecture")) + world(":mobyConjecture", t(":MobyDick a :Whale"))
			+ t(":Carla :conjectures :mobyConjecture");
	}

	/** The conjecture in the book is one counterpart that cites itself; the graph of the conjecture cites itself; no other counterpart exists; the answer is the same as before. */
	@Test
	void theConjectureInTheKnowledgeCitesItself() {
		Harness h = Harness.fresh(Profile.IR).load(knowledge());
		Set<String> counterparts = h.rows(COUNTERPARTS);
		assertEquals(1, counterparts.size(), "one counterpart, Bruno's conjecture in the book: " + counterparts);
		String name = h.expectCounterpart(h.citedIn(":biologyBook", ":Bruno :conjectures"));
		assertTrue(h.askGraph(":mobyConjecture", ":Bruno :conjectures :mobyConjecture"), "the graph of the conjecture cites itself");
		assertTrue(h.askGraph("<" + name + ">", ":Bruno :conjectures <" + name + ">"), "the counterpart cites itself");
		assertFalse(h.askGraph(":mobyConjecture", ":Bruno :conjectures ?other FILTER (?other != :mobyConjecture)"), "and nothing else");
		assertEquals(Set.of("?kind=urn:example:Mammal", "?kind=urn:example:Animal"), h.rows(KINDS_IN_KNOWLEDGE), "the conjecture received the book, not the reality");
		h.assertNoInternalIdentifiers();
		followingTheSelfCitationInfersNothing(h, Set.of("urn:example:Bruno urn:example:conjectures urn:example:mobyConjecture", "urn:example:Bruno urn:example:conjectures " + name));
		assertFalse(h.askGraph("<" + name + ">", ":MobyDick a :Living"), "the counterpart has the book and not the reality");
	}

	/** The conjecture in the belief is one counterpart that cites itself, and holds what the belief says. */
	@Test
	void theConjectureInTheBeliefCitesItself() {
		Harness h = Harness.fresh(Profile.IR).load(belief());
		assertEquals(1, h.rows(COUNTERPARTS).size(), "one counterpart, Bruno's conjecture in Alice's belief");
		String name = h.expectCounterpart(h.citedIn(":aliceView", ":Bruno :conjectures"));
		assertTrue(h.askGraph("<" + name + ">", ":Bruno :conjectures <" + name + ">"), "the counterpart cites itself");
		assertTrue(h.askGraph(":mobyConjecture", ":Carla :conjectures :mobyConjecture"), "the graph of the conjecture is the one of the reality");
		assertFalse(h.askGraph(":mobyConjecture", ":Bruno :conjectures ?other"), "and cites no counterpart");
		assertEquals(Set.of("?kind=urn:example:Fish"), h.rows(KINDS_IN_BELIEF));
		assertTrue(h.askGraph("<" + name + ">", ":Whale rdfs:subClassOf :Fish"));
		followingTheSelfCitationInfersNothing(h, Set.of("urn:example:Carla urn:example:conjectures urn:example:mobyConjecture", "urn:example:Bruno urn:example:conjectures " + name));
	}

	/**
	 * A citation of itself is blocked: it gives no inference and the counterpart shows what it holds, as a verbatim world would. Nothing but the citations that the data and the
	 * answers write says anything about the actor or the cited world, in the graphs and in the counterparts (the types are the vocabulary's).
	 *
	 * @param h the dataset
	 * @param expected the statements that may have the actor as subject or the conjecture or its counterpart as object, as {@code subject predicate object}
	 */
	private static void followingTheSelfCitationInfersNothing(Harness h, Set<String> expected) {
		String about = "SELECT DISTINCT ?s ?p ?o WHERE { { GRAPH ?g { ?s ?p ?o } } UNION { GRAPH dec:counterparts { ?g dec:counterpartOf ?x } GRAPH ?g { ?s ?p ?o } } "
			+ "FILTER (?s = :Bruno || ?o = :Bruno || ?o = :mobyConjecture || STRSTARTS(STR(?o), \"" + Harness.COUNTERPART_NAMESPACE + "\")) FILTER (?p != rdf:type) }";
		Set<String> found = new TreeSet<>();
		for (String row : h.rows(about)) {
			Matcher m = Pattern.compile("\\?(\\w)=(\\S+)").matcher(row);
			Map<String, String> values = new HashMap<>();
			while (m.find()) {
				values.put(m.group(1), m.group(2));
			}
			found.add(values.get("s") + " " + values.get("p") + " " + values.get("o"));
		}
		assertEquals(expected, found, "only the citations the data and the answers write");
	}
}
