/*
 * SPDX-License-Identifier: MIT
 * SharedWorldContextTest.java - a world cited inside a shared world receives the shared world, as every world does (decision of the user).
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.time.Duration;
import java.util.Set;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * "Of course the world of Bruce contains 'Bruce believes g1'. But this has no side effect, because the inner world stops as a citation of itself" (the user, 2026-12-05,
 * after "every world carries the shared world along", 2026-12-04). The shared world says that Ugo believes (or knows) the world of Ivo; the world of Ivo, cited inside the
 * shared world, receives the shared world like the world of Ivo in the reality does, so it is the same graph: no counterpart, the shared world cites the graph, and the
 * citation of itself that the graph holds infers nothing. Plain tests through SPARQL on the public interface, with the RDFS and the OWL profiles.
 */
class SharedWorldContextTest {
	private static final String COUNTERPARTS = "SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?x } }";
	private static final String EX = "urn:example:";

	/** The reference case: a belief of Ugo in the shared world, and a rule in the world of Ivo that gives it something to infer. */
	private static String belief() {
		return t(":crede a dec:doxasticPredicate") + t(":mondoComune a dec:sharedWorld") + world(":mondoComune", t(":Ugo :crede :credenzaDiIvo"))
			+ world(":credenzaDiIvo", t(":Ivo :fratelloDi :Ugo"), t(":fratelloDi rdfs:subPropertyOf :parenteDi"));
	}

	/** The same with a knowledge: it gives to the shared world what it holds, and receives it back. */
	private static String knowledge() {
		return t(":sa a dec:epistemicPredicate") + t(":mondoComune a dec:sharedWorld") + world(":mondoComune", t(":Ugo :sa :conoscenzaDiIvo"))
			+ world(":conoscenzaDiIvo", t(":Ivo :fratelloDi :Ugo"), t(":fratelloDi rdfs:subPropertyOf :parenteDi"));
	}

	/**
	 * What every graph and counterpart says of the actor, or has the world as object, apart from the types and the identities of the backend, as {@code graph predicate object}:
	 * the citations of the data and nothing that following them would have added.
	 */
	private static Set<String> aboutTheActor(Harness h, String world) {
		return h.rows("SELECT DISTINCT ?g ?p ?o WHERE { { GRAPH ?g { ?s ?p ?o } } UNION { GRAPH dec:counterparts { ?g dec:counterpartOf ?x } GRAPH ?g { ?s ?p ?o } } "
			+ "FILTER (?s = :Ugo || ?o = :" + world + ") FILTER (?p NOT IN (rdf:type, owl:sameAs)) }");
	}

	private static void expectTheGraph(Harness h, String actor, String predicate, String world, String relative) {
		assertAll(
			() -> assertEquals(Set.of(), h.rows(COUNTERPARTS), "no counterpart"),
			() -> assertEquals(Set.of("?o=" + EX + world), h.rows("SELECT ?o WHERE { GRAPH :mondoComune { :" + actor + " :" + predicate + " ?o } }"), "the shared world cites the graph, and only it"),
			() -> assertEquals(Set.of("?o=" + EX + world), h.rows("SELECT ?o WHERE { GRAPH :" + world + " { :" + actor + " :" + predicate + " ?o } }"), "the graph holds the citation and cites itself, and only itself"),
			() -> assertEquals(Set.of("?p=" + EX + predicate + " ?o=" + EX + world + " ?g=" + EX + "mondoComune", "?p=" + EX + predicate + " ?o=" + EX + world + " ?g=" + EX + world),
				aboutTheActor(h, world), "the citation of itself infers nothing"),
			() -> h.expectWorld(":" + world, ":Ivo :" + relative + " :Ugo", true),
			() -> h.expectWorld(":" + world, ":Ivo :parenteDi :Ugo", true),
			h::assertNoInternalIdentifiers);
	}

	/** The occurrence of the world of Ivo in the shared world is the graph: no counterpart exists, and the citations point to the graph. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void theBeliefInTheSharedWorldIsTheGraph(Profile profile) {
		Harness h = Harness.fresh(profile).load(belief());
		expectTheGraph(h, "Ugo", "crede", "credenzaDiIvo", "fratelloDi");
		h.expectRoot(":Ugo :crede :credenzaDiIvo", true);
	}

	/**
	 * The same with a knowledge: no counterpart, and, a shared world being not a cognitive world, it receives nothing: what the knowledge holds does not go up to the shared
	 * world, which is as written, and infers nothing.
	 */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void theKnowledgeInTheSharedWorldIsTheGraphAndGivesNothingToTheSharedWorld(Profile profile) {
		Harness h = Harness.fresh(profile).load(knowledge());
		expectTheGraph(h, "Ugo", "sa", "conoscenzaDiIvo", "fratelloDi");
		h.expectWorld(":mondoComune", ":Ugo :sa :conoscenzaDiIvo", true);
		h.expectWorld(":mondoComune", ":Ivo :fratelloDi :Ugo", false);
		h.expectWorld(":mondoComune", ":Ivo :parenteDi :Ugo", false);
	}

	// ---- a shared world is valid in every world below the context that declares it, verbatim worlds apart (decision of the user)

	private static void in(Harness h, String path, String triple, boolean present) {
		assertEquals(present, h.askRoot(path + " { " + triple + " }"), (present ? "expected in " : "forbidden in ") + path + ": " + triple);
	}

	/** The shared world of the reality is in a knowledge and in a belief nested at two levels, with what the worlds derive from it. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void aSharedWorldOfTheRealityIsInEveryNestedWorld(Profile profile) {
		Harness h = Harness.fresh(profile).load(t(":sa a dec:epistemicPredicate") + t(":crede a dec:doxasticPredicate") + t(":comune a dec:sharedWorld")
			+ t(":Alice :sa :aliceK") + world(":comune", t(":Canary rdfs:subClassOf :Bird"), t(":Bird rdfs:subClassOf :Animal"))
			+ world(":aliceK", t(":Bruno :sa :brunoK"), t(":Carla :crede :carlaB"), t(":Tweety a :Canary")) + world(":brunoK", t(":Pip a :Canary"), t(":Dan :crede :danB"))
			+ world(":carlaB", t(":Zip a :Canary")) + world(":danB", t(":Rex a :Canary")));
		String alice = ":Alice :sa ?a . GRAPH ?a";
		String bruno = ":Alice :sa ?a . GRAPH ?a { :Bruno :sa ?b } GRAPH ?b";
		String carlaInAlice = ":Alice :sa ?a . GRAPH ?a { :Carla :crede ?c } GRAPH ?c";
		String danInBruno = ":Alice :sa ?a . GRAPH ?a { :Bruno :sa ?b } GRAPH ?b { :Dan :crede ?d } GRAPH ?d";
		assertAll(
			() -> h.expectRoot(":Tweety a :Animal", true),
			() -> in(h, alice, ":Canary rdfs:subClassOf :Bird", true),
			() -> in(h, alice, ":Tweety a :Animal", true),
			() -> in(h, bruno, ":Canary rdfs:subClassOf :Bird", true),
			() -> in(h, bruno, ":Pip a :Animal", true),
			() -> in(h, carlaInAlice, ":Zip a :Bird", true),
			() -> in(h, carlaInAlice, ":Zip a :Animal", true),
			() -> in(h, danInBruno, ":Rex a :Bird", true),
			() -> in(h, danInBruno, ":Rex a :Animal", true),
			() -> in(h, danInBruno, ":Pip a :Canary", false),
			() -> in(h, carlaInAlice, ":Tweety a :Canary", false),
			() -> assertEquals(Set.of(), h.rows(COUNTERPARTS_OF_SHARED), "the worlds cited are the graphs where they receive the same"));
	}

	private static final String COUNTERPARTS_OF_SHARED = "SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf :comune } }";

	/** The shared world declared inside Alice is in Carla, who is inside Alice, and not in a belief of the reality outside Alice. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void aSharedWorldOfAliceIsInCarlaAndNotOutsideAlice(Profile profile) {
		Harness h = Harness.fresh(profile).load(t(":crede a dec:doxasticPredicate") + t(":Alice :crede :aliceB") + t(":Dave :crede :daveB")
			+ world(":aliceB", t(":aliceShared a dec:sharedWorld"), t(":Carla :crede :carlaB"), t(":Tweety a :Canary")) + world(":aliceShared", t(":Canary rdfs:subClassOf :Bird"))
			+ world(":carlaB", t(":Zip a :Canary")) + world(":daveB", t(":Fido a :Canary")));
		String alice = ":Alice :crede ?a . GRAPH ?a";
		String carla = ":Alice :crede ?a . GRAPH ?a { :Carla :crede ?c } GRAPH ?c";
		String dave = ":Dave :crede ?d . GRAPH ?d";
		assertAll(
			() -> in(h, alice, ":Tweety a :Bird", true),
			() -> in(h, carla, ":Canary rdfs:subClassOf :Bird", true),
			() -> in(h, carla, ":Zip a :Bird", true),
			() -> in(h, carla, ":Tweety a :Canary", false),
			() -> in(h, dave, ":Fido a :Canary", true),
			() -> in(h, dave, ":Fido a :Bird", false),
			() -> in(h, dave, ":Canary rdfs:subClassOf :Bird", false),
			() -> h.expectRoot(":Canary rdfs:subClassOf :Bird", false));
	}

	/** A verbatim world is the triples as written: it does not receive the shared world, in the reality or nested. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void aVerbatimWorldDoesNotReceiveTheSharedWorld(Profile profile) {
		Harness h = Harness.fresh(profile).load(t(":dice a dec:verbatimPredicate") + t(":crede a dec:doxasticPredicate") + t(":comune a dec:sharedWorld") + t(":Eve :dice :eveV")
			+ t(":Dave :crede :daveB") + world(":comune", t(":Canary rdfs:subClassOf :Bird")) + world(":eveV", t(":Tweety a :Canary")) + world(":daveB", t(":Fido a :Canary"), t(":Gus :dice :gusV"))
			+ world(":gusV", t(":Pip a :Canary")));
		String eve = ":Eve :dice ?e . GRAPH ?e";
		String gus = ":Dave :crede ?d . GRAPH ?d { :Gus :dice ?g } GRAPH ?g";
		assertAll(
			() -> in(h, eve, ":Tweety a :Canary", true),
			() -> in(h, eve, ":Tweety a :Bird", false),
			() -> in(h, eve, ":Canary rdfs:subClassOf :Bird", false),
			() -> in(h, gus, ":Pip a :Canary", true),
			() -> in(h, gus, ":Pip a :Bird", false),
			() -> in(h, gus, ":Canary rdfs:subClassOf :Bird", false),
			() -> in(h, ":Dave :crede ?d . GRAPH ?d", ":Fido a :Bird", true));
	}

	/**
	 * A shared world that cites a world without a name (a classic reification) is in every world, and the world it cites receives the shared world too, so it cites itself: the
	 * citation of itself stops there. The worlds do not grow with the depth (before the stop, the evaluation did not end).
	 */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void aSharedWorldThatCitesAReificationDoesNotGrowWithTheDepth(Profile profile) {
		Harness h = Harness.fresh(profile).load(t(":believes a dec:doxasticPredicate") + t(":S a dec:sharedWorld")
			+ world(":S", t(":a :believes :r0"), t(":r0 a rdf:Statement"), t(":r0 rdf:subject :x"), t(":r0 rdf:predicate :p"), t(":r0 rdf:object :y"))
			+ t(":b :believes :W1") + world(":W1", t(":c :believes :W2")) + world(":W2", t(":d :believes :W3")) + world(":W3", t(":z a :T")));
		assertTimeoutPreemptively(Duration.ofSeconds(20), () -> assertTrue(h.rows(COUNTERPARTS).size() <= 8, "few counterparts: " + h.rows(COUNTERPARTS)));
		h.expectWorld(":W3", ":z a :T", true);
	}
}
