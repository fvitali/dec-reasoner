/*
 * SPDX-License-Identifier: MIT
 * SharedIsNotAContextTest.java - a shared world is no cognitive world: no counterparts, no permeation in, no inference of its own.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * "I mondi condivisi NON SONO MONDI COGNITIVI. Non hanno controparti, non hanno permeazioni in entrata, non interagiscono con gli altri mondi. Sono frammenti di mondo che
 * appartengono a tutti i mondi cognitivi veri e che sono stati raggruppati per convenienza". What follows from it, written from the rule
 * and not from the code: a shared world holds what the data write in it and nothing else (nothing from the reality, from another shared world, from itself; no inference of
 * its own); the citations it contains give no counterpart inside it; its content is in every cognitive world as if written there, so what the data write in the cognitive
 * worlds themselves gives the same. With the reasoners RDFS and OWL Mini. Plain tests through the public interface.
 */
class SharedIsNotAContextTest {
	private static final Pattern COUNTERPART = Pattern.compile("dec:counterpart/[0-9a-f]+");

	private static Harness open(BaseReasoner reasoner, String trig) {
		return Harness.withReasoner(Profile.IO, reasoner.direct(), reasoner.name()).load(trig);
	}

	private static Set<String> rowsOf(Harness h, String graph) {
		return h.snapshot().getOrDefault(graph, Set.of());
	}

	/** What the answer says in a graph about the data, the names of the counterparts masked, the backend's own vocabulary left out. */
	private static Set<String> aboutTheData(Harness h, String graph) {
		Set<String> rows = new TreeSet<>();
		for (String row : rowsOf(h, graph)) {
			String[] terms = row.split(" ", 3);
			boolean aboutTheVocabulary = terms[0].startsWith("rdf:") || terms[0].startsWith("rdfs:") || terms[0].startsWith("owl:") || terms[0].startsWith("xsd:")
				|| row.contains("www.w3.org") || row.contains("owl:Thing") || row.contains("owl:Nothing");
			if (!aboutTheVocabulary || terms[1].startsWith(":")) {
				rows.add(COUNTERPART.matcher(row).replaceAll("<counterpart>"));
			}
		}
		return rows;
	}

	/** A shared world that cites a conjecture of Carol, in the reality, with two worlds of beliefs, one inside the other. */
	private static String commonGround() {
		return GOV + t(":commonGround a dec:sharedWorld") + world(":commonGround", t(":Carol :supposes << :sunflowers a :Forgery >>"))
			+ t(":Alice :believes :alicesBeliefs") + world(":alicesBeliefs", t(":Bruce :believes :brucesBeliefs"), t(":a :p :b")) + world(":brucesBeliefs", t(":c :q :d"));
	}

	/** The citation inside a shared world gives no counterpart in it: the graph shows the statement as written, and the worlds that receive it have the counterpart. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MINI" })
	void aSharedWorldHasNoCounterpartsInsideIt(BaseReasoner reasoner) {
		Harness h = open(reasoner, commonGround());
		Set<String> inside = aboutTheData(h, ":commonGround");
		assertAll(
			() -> assertEquals(Set.of(":Carol :supposes :sunflowers rdf:type :Forgery"), inside, "the shared world holds what is written in it, and no counterpart"),
			() -> assertTrue(aboutTheData(h, ":alicesBeliefs").stream().anyMatch(row -> row.startsWith(":Carol :supposes <counterpart>")), "Alice's beliefs receive the citation as written there"),
			() -> assertTrue(aboutTheData(h, ":brucesBeliefs").stream().anyMatch(row -> row.startsWith(":Carol :supposes <counterpart>")), "so do the beliefs of Bruce inside them"),
			() -> assertTrue(rowsOf(h, "R").contains(":commonGround rdf:type dec:sharedWorld"), "its type stays the declared one"),
			h::assertNoInternalIdentifiers);
	}

	/**
	 * A shared world shows what is written in it plus what follows from that content alone (which supersedes "as written, no inference"): nothing comes from
	 * outside it. The worlds that receive it infer on what it says, as before.
	 */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MINI" })
	void aSharedWorldShowsItsContentAndItsOwnConsequences(BaseReasoner reasoner) {
		Harness h = open(reasoner, GOV + t(":comune a dec:sharedWorld") + world(":comune", t(":Tweety a :Canary"), t(":Canary rdfs:subClassOf :Bird"))
			+ t(":Dave :believes :daveB") + world(":daveB", t(":Fido a :Canary")));
		assertAll(
			() -> assertEquals(Set.of(":Tweety rdf:type :Canary", ":Canary rdfs:subClassOf :Bird", ":Tweety rdf:type :Bird"), aboutTheData(h, ":comune"),
				"as written plus its own consequences"),
			() -> h.expectWorld(":daveB", ":Tweety a :Bird", true),
			() -> h.expectWorld(":daveB", ":Fido a :Bird", true),
			() -> h.expectRoot(":Tweety a :Bird", true),
			() -> h.expectRoot(":Fido a :Bird", false));
	}

	/**
	 * A shared world receives nothing: not the reality, not another shared world, not what a world gives; a doxastic world gets the shared ones and not the reality.
	 * Its graph shows its content and its own consequences only.
	 */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MINI" })
	void aSharedWorldReceivesNothing(BaseReasoner reasoner) {
		Harness h = open(reasoner, GOV + t(":r1 a :C") + t(":S1 a dec:sharedWorld") + t(":S2 a dec:sharedWorld") + world(":S1", t(":s1 a :C"), t(":C rdfs:subClassOf :D"))
			+ world(":S2", t(":s2 a :C")) + t(":Dave :believes :daveB") + world(":daveB", t(":d a :C")));
		assertAll(
			() -> assertEquals(Set.of(":s1 rdf:type :C", ":C rdfs:subClassOf :D", ":s1 rdf:type :D"), aboutTheData(h, ":S1"),
				"the first shared world holds what it says and its own consequences, nothing of the reality, of the second one or of the worlds"),
			() -> assertEquals(Set.of(":s2 rdf:type :C"), aboutTheData(h, ":S2"), "the second one too"),
			() -> h.expectWorld(":daveB", ":s1 a :D", true),
			() -> h.expectWorld(":daveB", ":s2 a :D", true),
			() -> h.expectWorld(":daveB", ":r1 a :D", false));
	}

	/**
	 * The content of a shared world is in every cognitive world as if written there: the data with the shared world, and the same data with its content written in the reality and
	 * in each world of beliefs (the one inside the other too), give the same answer in all of them, counterparts included.
	 */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MINI" })
	void theContentOfASharedWorldIsAsWrittenInEveryCognitiveWorld(BaseReasoner reasoner) {
		String content = t(":Carol :supposes << :sunflowers a :Forgery >>") + t(":Canary rdfs:subClassOf :Bird");
		String frame = GOV + t(":Alice :believes :alicesBeliefs");
		String received = frame + t(":S a dec:sharedWorld") + world(":S", content) + world(":alicesBeliefs", t(":Bruce :believes :brucesBeliefs"), t(":Tweety a :Canary"))
			+ world(":brucesBeliefs", t(":Pip a :Canary"));
		String written = frame + content + world(":alicesBeliefs", t(":Bruce :believes :brucesBeliefs"), t(":Tweety a :Canary"), content)
			+ world(":brucesBeliefs", t(":Pip a :Canary"), content);
		Harness a = open(reasoner, received);
		Harness b = open(reasoner, written);
		Map<String, Set<String>> inA = Map.of("R", aboutWithoutShared(a, "R"), ":alicesBeliefs", aboutTheData(a, ":alicesBeliefs"), ":brucesBeliefs", aboutTheData(a, ":brucesBeliefs"));
		Map<String, Set<String>> inB = Map.of("R", aboutWithoutShared(b, "R"), ":alicesBeliefs", aboutTheData(b, ":alicesBeliefs"), ":brucesBeliefs", aboutTheData(b, ":brucesBeliefs"));
		assertEquals(inB, inA, "received and written give the same in the reality and in the worlds of beliefs");
		assertFalse(inA.get(":brucesBeliefs").isEmpty());
	}

	private static Set<String> aboutWithoutShared(Harness h, String graph) {
		Set<String> rows = new TreeSet<>(aboutTheData(h, graph));
		rows.removeIf(row -> row.startsWith(":S "));
		return rows;
	}
}
