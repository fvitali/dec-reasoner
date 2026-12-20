/*
 * SPDX-License-Identifier: MIT
 * SharedDeclaredElsewhereTest.java - a shared world that is declared inside a world, received by permeation, or that cites itself.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The rules of the user about the shared world, in the situations that the first tests did not cover. "A shared world is only a
 * way to express compactly triples that would otherwise be repeated in all the other worlds, verbatim excluded": its triples hold in every world that is not verbatim under the
 * context that declares it, at any depth. A world that becomes shared by deduction is a shared world as one that is declared; a declaration written in a world, or received
 * from it as if it were written, holds for the worlds under the context that holds it; the citation of a shared world is inert, also inside the shared world
 * itself. With RDFS and the three profiles of OWL. Plain tests through SPARQL and the public interface; the worlds are found as the graph or as a counterpart of it, never by name.
 */
class SharedDeclaredElsewhereTest {
	private static final String COUNTERPARTS = "SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?x } }";

	private static Harness open(BaseReasoner reasoner, String trig) {
		return Harness.withReasoner(Profile.IO, reasoner.direct(), reasoner.name()).load(trig);
	}

	/** The statements that cite the shared world {@code :commonRules}: where each is written is the case of the test. */
	private static final String[] CITATIONS = { ":Ivo :knows :commonRules", ":Ivo :believes :commonRules", ":Ivo :supposes :commonRules", ":commonRules :isBelievedBy :Ivo" };

	/** The data where {@code :commonRules} is shared (declared with {@code rdf:type}); the citation is written in {@code place} when it is not null. */
	private static String sharedWorld(String citation, String place) {
		return sharedWorld(citation, place, t(":commonRules a dec:sharedWorld"));
	}

	/** The same with the way the world is shared given: a declaration, or an axiom that would derive it (ignored). */
	private static String sharedWorld(String citation, String place, String sharing) {
		return GOV + t(":isBelievedBy a dec:doxasticReversePredicate") + sharing
			+ t(":Ivo :believes :ivosBeliefs") + t(":Ivo :knows :ivosKnowledge") + t(":Ivo :supposes :ivosGuess") + t(":Ivo :quotes :ivosQuotation")
			+ ("reality".equals(place) ? t(citation) : "")
			+ world(":commonRules", t(":Canary rdfs:subClassOf :Bird"), t(":Bird rdfs:subClassOf :Animal"))
			+ world(":ivosBeliefs", t(":Tweety a :Canary"), "beliefs".equals(place) ? t(citation) : "")
			+ world(":ivosKnowledge", t(":Pip a :Canary"), "knowledge".equals(place) ? t(citation) : "")
			+ world(":ivosGuess", t(":Luna a :Canary"))
			+ world(":ivosQuotation", t(":Rex a :Canary"));
	}

	/** What the answer with the citation has beyond the one without it, but for the statement itself. */
	private static Set<String> beyondTheStatement(Map<String, Set<String>> without, Map<String, Set<String>> with, String statement) {
		Set<String> diff = new TreeSet<>();
		for (String line : RoundTripTest.differences(without, with)) {
			if (!line.endsWith(" | " + statement)) {
				diff.add(line);
			}
		}
		return diff;
	}

	/** (1) A world that is shared brings its content to every world that is not verbatim, and not to the verbatim one. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void aSharedWorldReachesTheWorldsThatAreNotVerbatim(BaseReasoner reasoner) {
		Harness h = open(reasoner, sharedWorld("", null));
		assertAll(reasoner.name(),
			() -> h.expectWorld(":ivosBeliefs", ":Canary rdfs:subClassOf :Bird", true),
			() -> h.expectWorld(":ivosBeliefs", ":Tweety a :Animal", true),
			() -> h.expectWorld(":ivosKnowledge", ":Pip a :Bird", true),
			() -> h.expectWorld(":ivosGuess", ":Luna a :Bird", true),
			() -> h.expectRoot(":Canary rdfs:subClassOf :Bird", true),
			() -> h.expectWorld(":ivosQuotation", ":Canary rdfs:subClassOf :Bird", false),
			() -> h.expectWorld(":ivosQuotation", ":Rex a :Bird", false),
			() -> h.assertNoInternalIdentifiers());
	}

	/** (1) The citation of a world that is shared is inert wherever it is written: no counterpart, no type, no circle, and the answer is the one without it. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void theCitationOfASharedWorldIsInert(BaseReasoner reasoner) {
		for (String citation : CITATIONS) {
			for (String place : new String[] { "reality", "beliefs", "knowledge" }) {
				Harness with = open(reasoner, sharedWorld(citation, place));
				Harness without = open(reasoner, sharedWorld(citation, null));
				assertAll(reasoner + " " + citation + " in " + place,
					() -> assertEquals(Set.of(), beyondTheStatement(RoundTripTest.answer(without, false), RoundTripTest.answer(with, false), citation), "the same answer but for the statement"),
					() -> assertEquals(Set.of(), with.rows(COUNTERPARTS), "no counterpart"),
					() -> assertEquals(Set.of(), with.rows("SELECT ?t WHERE { { :commonRules a ?t } UNION { GRAPH ?g { :commonRules a ?t } } FILTER (?t IN (dec:doxasticWorld, dec:conjecturalWorld, dec:circularWorld)) }"),
						"no type that the citation would have given"),
					() -> assertEquals(without.circles(), with.circles(), "no circle that the citation adds (the conjectural world that receives the reality cites itself in both)"),
					() -> with.expectWorld(":ivosBeliefs", ":Tweety a :Bird", true),
					() -> with.expectWorld(":ivosQuotation", ":Rex a :Bird", false),
					() -> with.assertNoInternalIdentifiers());
			}
		}
	}

	/** (1) What would make a world shared by deduction (a class under {@code dec:sharedWorld}) is ignored: the world is not shared, and the report has the warning that names the axiom. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void aWorldThatWouldBeSharedByDeductionIsNotShared(BaseReasoner reasoner) {
		Harness h = open(reasoner, sharedWorld("", null, t(":Curated rdfs:subClassOf dec:sharedWorld") + t(":commonRules a :Curated")));
		assertAll(reasoner.name(),
			() -> h.expectWorld(":ivosBeliefs", ":Canary rdfs:subClassOf :Bird", false),
			() -> h.expectRoot(":Canary rdfs:subClassOf :Bird", false),
			() -> h.expectRoot(":commonRules a dec:sharedWorld", false),
			() -> assertTrue(h.ask("ASK { GRAPH dec:validationReport { [] sh:sourceConstraintComponent dec:IgnoredAxiom ; sh:resultSeverity sh:Warning ; sh:focusNode :Curated ; dec:validatedWorld dec:reality } }")));
	}

	// ---- the worlds reached through a chain of citations: each is the graph itself or a counterpart of it

	/**
	 * The pattern that follows a chain of citations from a start, each step a citation (a cognitive predicate) of the next world, taken as the graph or as a counterpart of it.
	 *
	 * @param start the graph the chain starts from, or null for the reality
	 * @param worlds the worlds of the chain, in order
	 * @return the pattern, whose last world is {@code ?x<n>}
	 */
	private static String chain(String start, String... worlds) {
		StringBuilder pattern = new StringBuilder();
		for (int i = 0; i < worlds.length; i++) {
			String from = i == 0 ? start : "?x" + i;
			String citation = "?a" + i + " ?p" + i + " ?x" + (i + 1);
			pattern.append(from == null ? citation + " . " : "GRAPH " + from + " { " + citation + " } ").append("?p").append(i).append(" a dec:cognitivePredicate . ")
				.append("FILTER (?x").append(i + 1).append(" = ").append(worlds[i]).append(" || EXISTS { GRAPH dec:counterparts { ?x").append(i + 1).append(" dec:counterpartOf ").append(worlds[i])
				.append(" } }) ");
		}
		return pattern.toString();
	}

	/** Whether the chain reaches the world, and the triple holds in everything it reaches. */
	private static void expectAlong(Harness h, String triple, boolean present, String start, String... worlds) {
		String pattern = chain(start, worlds);
		String last = "?x" + worlds.length;
		assertTrue(h.ask("ASK { " + pattern + " }"), "the chain reaches " + String.join(" > ", worlds));
		String lacking = present ? "SELECT ?w WHERE { " + pattern + " BIND (" + last + " AS ?w) FILTER NOT EXISTS { GRAPH " + last + " { " + triple + " } } }"
			: "SELECT ?w WHERE { " + pattern + " BIND (" + last + " AS ?w) FILTER EXISTS { GRAPH " + last + " { " + triple + " } } }";
		assertEquals(Set.of(), h.rows(lacking), (present ? "expected" : "forbidden") + " in " + String.join(" > ", worlds) + ": " + triple);
	}

	/** (2) A shared world declared inside an epistemic world holds in every world that is not verbatim under it, nested at any depth. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void aSharedWorldDeclaredInAnEpistemicWorldHoldsUnderIt(BaseReasoner reasoner) {
		Harness h = open(reasoner, GOV + t(":Alice :knows :alicesKnowledge")
			+ world(":alicesKnowledge", t(":commonRules a dec:sharedWorld"), t(":Bruce :believes :brucesBeliefs"), t(":Dora :quotes :quotation"))
			+ world(":commonRules", t(":Canary rdfs:subClassOf :Bird"))
			+ world(":brucesBeliefs", t(":Tweety a :Canary"), t(":Carol :supposes :carolsGuess"))
			+ world(":carolsGuess", t(":Pip a :Canary"))
			+ world(":quotation", t(":Rex a :Canary")));
		assertAll(reasoner.name(),
			() -> expectAlong(h, ":Tweety a :Bird", true, ":alicesKnowledge", ":brucesBeliefs"),
			() -> expectAlong(h, ":Pip a :Bird", true, ":alicesKnowledge", ":brucesBeliefs", ":carolsGuess"),
			() -> expectAlong(h, ":Rex a :Bird", false, ":alicesKnowledge", ":quotation"),
			() -> h.assertNoInternalIdentifiers());
	}

	/**
	 * (2) A shared world declared in an epistemic world is received by the reality as if it were written there: the reality declares it, and its triples hold in
	 * the worlds of the reality that are not verbatim.
	 */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void aSharedDeclarationReceivedByThePermeationHoldsInTheReceiver(BaseReasoner reasoner) {
		Harness h = open(reasoner, GOV + t(":Alice :knows :alicesKnowledge") + t(":Alice :believes :alicesBeliefs") + t(":Alice :quotes :alicesQuotation")
			+ world(":alicesKnowledge", t(":commonRules a dec:sharedWorld"))
			+ world(":commonRules", t(":Canary rdfs:subClassOf :Bird"))
			+ world(":alicesBeliefs", t(":Tweety a :Canary"))
			+ world(":alicesQuotation", t(":Rex a :Canary")));
		assertAll(reasoner.name(),
			() -> h.expectRoot(":commonRules a dec:sharedWorld", true),
			() -> h.expectWorld(":alicesBeliefs", ":Tweety a :Bird", true),
			() -> h.expectWorld(":alicesQuotation", ":Rex a :Bird", false),
			() -> h.assertNoInternalIdentifiers());
	}

	/**
	 * (2) The same through two levels of knowledge: Bruce's knowledge, inside Alice's, declares the shared world; Alice's knowledge receives the declaration from inside, and the
	 * worlds under Alice's knowledge that are not verbatim hold the shared triples.
	 */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void aSharedDeclarationReceivedFromANestedKnowledgeHoldsInTheReceiver(BaseReasoner reasoner) {
		Harness h = open(reasoner, GOV + t(":Alice :knows :alicesKnowledge")
			+ world(":alicesKnowledge", t(":Bruce :knows :brucesKnowledge"), t(":Carol :believes :carolsBeliefs"), t(":Dora :quotes :quotation"))
			+ world(":brucesKnowledge", t(":commonRules a dec:sharedWorld"))
			+ world(":commonRules", t(":Canary rdfs:subClassOf :Bird"))
			+ world(":carolsBeliefs", t(":Tweety a :Canary"))
			+ world(":quotation", t(":Rex a :Canary")));
		assertAll(reasoner.name(),
			() -> expectAlong(h, ":Tweety a :Bird", true, ":alicesKnowledge", ":carolsBeliefs"),
			() -> expectAlong(h, ":Rex a :Bird", false, ":alicesKnowledge", ":quotation"),
			() -> h.assertNoInternalIdentifiers());
	}

	/**
	 * (4) A shared world that cites itself, with any predicate, keeps the statement as written: no counterpart, no circle, no type from the citation (the inert shared world
	 * prevails over the blocked self-citation), and its content still reaches the worlds that are not verbatim.
	 */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void aSharedWorldThatCitesItselfStaysAsWritten(BaseReasoner reasoner) {
		Harness h = open(reasoner, GOV + t(":commonRules a dec:sharedWorld") + t(":Ivo :believes :ivosBeliefs")
			+ world(":commonRules", t(":Canary rdfs:subClassOf :Bird"), t(":Ivo :knows :commonRules"), t(":Ivo :believes :commonRules"), t(":Ivo :supposes :commonRules"))
			+ world(":ivosBeliefs", t(":Tweety a :Canary")));
		assertAll(reasoner.name(),
			() -> h.expectWorld(":commonRules", ":Ivo :knows :commonRules", true),
			() -> h.expectWorld(":commonRules", ":Ivo :believes :commonRules", true),
			() -> h.expectWorld(":commonRules", ":Ivo :supposes :commonRules", true),
			() -> assertEquals(Set.of(), h.rows(COUNTERPARTS), "no counterpart"),
			() -> assertEquals(java.util.List.of(), h.circles(), "no circle"),
			() -> assertEquals(Set.of(), h.rows("SELECT ?t WHERE { { :commonRules a ?t } UNION { GRAPH ?g { :commonRules a ?t } } FILTER (?t IN (dec:doxasticWorld, dec:conjecturalWorld, dec:circularWorld)) }"),
				"no type given by the self-citation"),
			() -> h.expectWorld(":ivosBeliefs", ":Tweety a :Bird", true),
			() -> h.assertNoInternalIdentifiers());
	}

	/** (4) Two shared worlds that cite each other are no circle: each citation is of a shared world, so it is inert. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void twoSharedWorldsThatCiteEachOtherAreNoCircle(BaseReasoner reasoner) {
		Harness h = open(reasoner, GOV + t(":birdRules a dec:sharedWorld") + t(":petRules a dec:sharedWorld") + t(":Ivo :believes :ivosBeliefs")
			+ world(":birdRules", t(":Canary rdfs:subClassOf :Bird"), t(":Ivo :knows :petRules"))
			+ world(":petRules", t(":Dog rdfs:subClassOf :Pet"), t(":Ivo :knows :birdRules"))
			+ world(":ivosBeliefs", t(":Tweety a :Canary"), t(":Rex a :Dog")));
		assertAll(reasoner.name(),
			() -> assertEquals(Set.of(), h.rows(COUNTERPARTS), "no counterpart"),
			() -> assertEquals(java.util.List.of(), h.circles(), "no circle"),
			() -> assertEquals(Set.of(), h.rows("SELECT ?c WHERE { ?c a dec:circularWorld }"), "no circular world"),
			() -> h.expectWorld(":birdRules", ":Ivo :knows :petRules", true),
			() -> h.expectWorld(":petRules", ":Ivo :knows :birdRules", true),
			() -> h.expectWorld(":ivosBeliefs", ":Tweety a :Bird", true),
			() -> h.expectWorld(":ivosBeliefs", ":Rex a :Pet", true),
			() -> h.assertNoInternalIdentifiers());
	}

	/** The triples of a graph, one row each as {@code subject predicate object}. */
	private static Set<String> triplesOf(Harness h, String graph) {
		return h.rows("SELECT ?t WHERE { GRAPH " + graph + " { ?s ?p ?o } BIND (CONCAT(STR(?s), \" \", STR(?p), \" \", STR(?o)) AS ?t) }");
	}

	/**
	 * A shared world is not a cognitive world: it receives nothing, neither from the reality, nor by the permeation of an epistemic world (also a nested one, which
	 * would give to the context), nor from another shared world. Its content reaches the worlds, but the shared graph keeps what is written in it.
	 */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void aSharedWorldReceivesNothing(BaseReasoner reasoner) {
		Harness h = open(reasoner, GOV + t(":commonRules a dec:sharedWorld") + t(":birdRules a dec:sharedWorld") + t(":Gardener :likes :Robin2") + t(":Robin2 a :Sparrow")
			+ t(":Alice :knows :alicesKnowledge")
			+ world(":alicesKnowledge", t(":Sparrow rdfs:subClassOf :Bird"), t(":Bruce :knows :brucesKnowledge"))
			+ world(":brucesKnowledge", t(":Tweety a :Sparrow"), t(":Finch rdfs:subClassOf :Bird"))
			+ world(":commonRules", t(":Robin a :Sparrow"))
			+ world(":birdRules", t(":Wren a :Sparrow")));
		assertAll(reasoner.name(),
			() -> h.expectWorld(":commonRules", ":Robin a :Sparrow", true),
			() -> h.expectWorld(":commonRules", ":Sparrow rdfs:subClassOf :Bird", false),
			() -> h.expectWorld(":commonRules", ":Tweety a :Sparrow", false),
			() -> h.expectWorld(":commonRules", ":Robin2 a :Sparrow", false),
			() -> h.expectWorld(":commonRules", ":Wren a :Sparrow", false),
			() -> h.expectWorld(":birdRules", ":Robin a :Sparrow", false),
			() -> h.expectWorld(":birdRules", ":Tweety a :Sparrow", false),
			() -> h.expectWorld(":alicesKnowledge", ":Robin a :Bird", true),
			() -> h.expectWorld(":alicesKnowledge", ":Wren a :Bird", true),
			() -> h.expectWorld(":brucesKnowledge", ":Robin a :Sparrow", true),
			() -> h.assertNoInternalIdentifiers());
	}

	/**
	 * The graph of a shared world in the answer shows its content plus what follows from that content alone, whatever the reasoner; nothing comes
	 * from outside it.
	 */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void theGraphOfASharedWorldIsItsContentPlusItsOwnConsequences(BaseReasoner reasoner) {
		Harness h = open(reasoner, GOV + t(":commonRules a dec:sharedWorld") + t(":Ivo :believes :ivosBeliefs")
			+ world(":commonRules", t(":Canary rdfs:subClassOf :Bird"), t(":Tweety a :Canary"))
			+ world(":ivosBeliefs", t(":Pip a :Canary")));
		String ex = "urn:example:";
		assertAll(reasoner.name(),
			() -> assertEquals(Set.of("?t=" + ex + "Canary http://www.w3.org/2000/01/rdf-schema#subClassOf " + ex + "Bird",
				"?t=" + ex + "Tweety http://www.w3.org/1999/02/22-rdf-syntax-ns#type " + ex + "Canary",
				"?t=" + ex + "Tweety http://www.w3.org/1999/02/22-rdf-syntax-ns#type " + ex + "Bird"), triplesOf(h, ":commonRules"), "what is written plus its own consequences, and nothing of Pip"),
			() -> h.expectWorld(":ivosBeliefs", ":Tweety a :Bird", true),
			() -> h.expectWorld(":ivosBeliefs", ":Pip a :Bird", true),
			() -> h.expectRoot(":Tweety a :Bird", true));
	}

	/**
	 * A shared world has no counterparts inside it: a world that its triples cite is not turned into a counterpart in the context of the shared world, while the
	 * worlds that hold its content evaluate the citation inside themselves.
	 */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void aSharedWorldHasNoCounterpartsInsideIt(BaseReasoner reasoner) {
		Harness h = open(reasoner, GOV + t(":commonGround a dec:sharedWorld") + t(":Alice :believes :alicesBeliefs")
			+ world(":commonGround", t(":Carol :supposes :carolsGuess"))
			+ world(":carolsGuess", t(":Sunflowers a :Forgery"), t(":Forgery rdfs:subClassOf :Fake"))
			+ world(":alicesBeliefs", t(":Daisy a :Flower")));
		assertAll(reasoner.name(),
			() -> h.expectWorld(":commonGround", ":Carol :supposes :carolsGuess", true),
			() -> assertEquals(Set.of(), h.rows("SELECT ?x WHERE { GRAPH :commonGround { ?a ?p ?x } GRAPH dec:counterparts { ?x dec:counterpartOf ?y } }"),
				"nothing the shared world cites is a counterpart"),
			() -> h.expectWorld(":carolsGuess", ":Sunflowers a :Fake", true));
	}

	/** The same with a supposition about a statement: {@code commonGround {:Carol:supposes <<:Sunflowers a:Forgery >> }} makes no "according to Carol" counterpart in the shared context. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void aSupposedStatementInASharedWorldMakesNoCounterpartInIt(BaseReasoner reasoner) {
		Harness h = open(reasoner, GOV + t(":commonGround a dec:sharedWorld") + t(":Alice :believes :alicesBeliefs")
			+ world(":commonGround", t(":Carol :supposes << :Sunflowers a :Forgery >>"), t(":Forgery rdfs:subClassOf :Fake"))
			+ world(":alicesBeliefs", t(":Daisy a :Flower")));
		assertAll(reasoner.name(),
			() -> assertEquals(Set.of(), h.rows("SELECT ?x WHERE { GRAPH :commonGround { ?a ?p ?x } GRAPH dec:counterparts { ?x dec:counterpartOf ?y } }"),
				"nothing in the shared world is a counterpart"),
			() -> assertEquals(Set.of(), h.rows("SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?y } GRAPH :commonGround { ?c ?p ?o } }"),
				"no counterpart has triples in the shared context"),
			() -> h.expectWorld(":commonGround", ":Forgery rdfs:subClassOf :Fake", true),
			() -> h.expectWorld(":commonGround", ":Sunflowers a :Fake", false));
	}
}
