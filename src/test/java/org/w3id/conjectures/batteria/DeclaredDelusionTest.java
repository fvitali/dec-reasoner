/*
 * SPDX-License-Identifier: MIT
 * DeclaredDelusionTest.java - the delusion that the data declare: a qualification, an ingress, and what it does to the context (A1-A5, E1, F2-F4, F9).
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.CHECK;
import static org.w3id.conjectures.batteria.Diagnoses.DISJOINT;

import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/**
 * A world is declared delusional by {@code :W a dec:delusionalWorld} or by a delusional predicate ({@code :LoisLane :denies :W}). Superman flies in the
 * examples: the reality says so, and Lois's world {@code :denied} says the opposite, in the open world, by being delusional and holding only that. Plain
 * tests through SPARQL, with the OWL profile unless said.
 */
class DeclaredDelusionTest {
	private static final String INCONSISTENT = "SELECT ?w WHERE { ?w a dec:inconsistentWorld }";
	private static final String SHORT = "REPLACE(STR(%s), \"^.*[/:#]\", \"\")";
	/** The results of the report about a declared delusion: the world that is inconsistent, and the one it is compared with. */
	private static final String CONTRADICTIONS = "SELECT (CONCAT(" + SHORT.formatted("?w") + ", \" vs \", " + SHORT.formatted("?o") + ") AS ?c) WHERE { GRAPH dec:validationReport { "
		+ "?r sh:sourceConstraintComponent dec:DelusionContradiction ; dec:validatedWorld ?w ; dec:comparedWith ?o } }";
	private static final String FLIES = ":Superman :canFly true";
	private static final String IN_THE_REALITY = t(FLIES);
	/** Lois's world, believed by her and declared delusional: it says only that Superman flies. */
	private static final String DENIED = t(":Lois :believes :denied") + t(":denied a dec:delusionalWorld") + world(":denied", t(FLIES));

	private static Set<String> contradictions(Harness h) {
		Set<String> rows = new TreeSet<>();
		h.rows(CONTRADICTIONS).forEach(row -> rows.add(row.substring("?c=".length())));
		return rows;
	}

	private static Set<String> inconsistent(Harness h) {
		return h.rows(INCONSISTENT);
	}

	private static final Set<String> ONLY_THE_REALITY = Set.of("?w=http://w3id.org/conjectures/reality");

	// ---- A1: a qualification, not a type, and no change of the exchanges

	/** The declaration is a qualification more: the world keeps its type and gives and receives as before, the declaration is in the answer as written. */
	@Test
	void a1_declaredDelusion_isAQualificationAndChangesNoExchange() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Metropolis a :City") + t(":Lois :believes :denied") + t(":denied a dec:delusionalWorld") + world(":denied", t(":Superman a :Hero"))
			+ t(":Perry :supposes :guess") + t(":guess a dec:delusionalWorld") + world(":guess", t(":Jimmy a :Photographer")));
		h.expectRoot(":denied a dec:doxasticWorld", true).expectRoot(":denied a dec:delusionalWorld", true).expectRoot(":guess a dec:conjecturalWorld", true).expectRoot(":guess a dec:delusionalWorld", true);
		h.expectRoot(":Superman a :Hero", false).expectRoot(":Jimmy a :Photographer", false);
		h.expectWorld(":denied", ":Metropolis a :City", false).expectWorld(":guess", ":Metropolis a :City", true);
		assertEquals(Set.of(), inconsistent(h));
		assertEquals(Set.of(), contradictions(h));
		Harness without = Harness.fresh(Profile.IO).load(GOV + t(":Metropolis a :City") + t(":Lois :believes :denied") + world(":denied", t(":Superman a :Hero"))
			+ t(":Perry :supposes :guess") + world(":guess", t(":Jimmy a :Photographer")));
		assertEquals(without.snapshot().get("denied"), h.snapshot().get("denied"), "the world answers the same without the declaration");
	}

	// ---- A3, F2, F3, F9: the world that says something false as a whole

	/** The reality contains what the world writes: it is inconsistent, with no control asked for (F2), and the report says which world it was compared with (F1). */
	@Test
	void a3_theRealityContainsWhatTheWorldWrites_theRealityIsInconsistent() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + IN_THE_REALITY + DENIED);
		assertEquals(ONLY_THE_REALITY, inconsistent(h));
		assertEquals(Set.of("reality vs denied"), contradictions(h));
		h.expectRoot("dec:reality a dec:inconsistentWorld", true).expectRoot(":denied dec:disagreesWith ?x", false);
		assertEquals(Set.of("?c=\"false\"^^xsd:boolean"), h.rows("SELECT ?c WHERE { GRAPH dec:validationReport { ?r a sh:ValidationReport ; sh:conforms ?c } }"));
	}

	/** A declared delusion is not deduced: with no contradiction there is no diagnosis, and the reality is consistent. */
	@Test
	void a3_theRealityDoesNotContainIt_nothingHappens() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Clark :worksAt :Planet") + DENIED);
		assertEquals(Set.of(), inconsistent(h));
		assertEquals(Set.of(), contradictions(h));
		h.expectRoot(":denied dec:disagreesWith dec:reality", false);
	}

	/** An atomic world is the negation of one statement under the open world; a world of two statements is false as a whole, so one is not enough. */
	@Test
	void a3_theWorldIsFalseAsAWhole() {
		String two = t(":Lois :believes :denied") + t(":denied a dec:delusionalWorld") + world(":denied", t(FLIES), t(":Superman :canTeleport true"));
		assertEquals(Set.of(), inconsistent(Harness.fresh(Profile.IO).load(GOV + IN_THE_REALITY + two)), "only one of the two statements is in the reality");
		assertEquals(ONLY_THE_REALITY, inconsistent(Harness.fresh(Profile.IO).load(GOV + IN_THE_REALITY + t(":Superman :canTeleport true") + two)));
	}

	/** The statements of schema of the world are what it asserts but are not compared: the reality does not have to hold them. */
	@Test
	void a3_theSchemaOfTheWorldIsNotCompared() {
		String denied = t(":Lois :believes :denied") + t(":denied a dec:delusionalWorld") + world(":denied", t(FLIES), t(":Kryptonian rdfs:subClassOf :Alien"), t(":Kryptonian a owl:Class"));
		Harness h = Harness.fresh(Profile.IO).load(GOV + IN_THE_REALITY + denied);
		assertEquals(ONLY_THE_REALITY, inconsistent(h));
		assertEquals(Set.of("reality vs denied"), contradictions(h));
	}

	/** A world with nothing but schema, or with nothing at all, asserts nothing: no effect (F9). */
	@Test
	void f9_aWorldThatAssertsNothingHasNoEffect() {
		Harness onlySchema = Harness.fresh(Profile.IO).load(GOV + IN_THE_REALITY + t(":Lois :believes :denied") + t(":denied a dec:delusionalWorld")
			+ world(":denied", t(":Kryptonian rdfs:subClassOf :Alien")));
		assertEquals(Set.of(), inconsistent(onlySchema));
		Harness empty = Harness.fresh(Profile.IO).load(GOV + IN_THE_REALITY + t(":Lois :believes :denied") + t(":denied a dec:delusionalWorld"));
		assertEquals(Set.of(), inconsistent(empty));
		assertEquals(Set.of(), contradictions(empty));
	}

	/** The reality that counts is the closed one: written, received and deduced (F3). */
	@Test
	void f3_theRealityIsTheClosedReality() {
		String denied = t(":Lois :believes :denied") + t(":denied a dec:delusionalWorld") + world(":denied", t(":Superman a :Hero"));
		Harness deduced = Harness.fresh(Profile.IR).load(GOV + t(":Superman a :Kryptonian") + t(":Kryptonian rdfs:subClassOf :Hero") + denied);
		assertEquals(ONLY_THE_REALITY, inconsistent(deduced));
		Harness received = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :archive") + world(":archive", t(":Superman a :Hero")) + denied);
		assertEquals(ONLY_THE_REALITY, inconsistent(received));
		assertEquals(Set.of("reality vs denied"), contradictions(received));
	}

	/** The world is a doxastic or conjectural one and has the axiom K: what it infers inside is its own, and the contradiction is about what it writes. */
	@Test
	void a3_theWorldInfersNormallyInsideItself() {
		String denied = t(":Lois :believes :denied") + t(":denied a dec:delusionalWorld") + world(":denied", t(":Superman a :Kryptonian"), t(":Kryptonian rdfs:subClassOf :Hero"));
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Superman a :Hero") + denied);
		h.expectWorld(":denied", ":Superman a :Hero", true);
		assertEquals(Set.of(), inconsistent(h), "the reality has the statement that the world infers but not what the world writes");
		assertEquals(ONLY_THE_REALITY, inconsistent(Harness.fresh(Profile.IR).load(GOV + t(":Superman a :Kryptonian") + denied)),
			"what the world writes besides its schema is in the reality: the schema is not compared");
	}

	// ---- A2: what cannot be delusional

	/** An epistemic world, a shared one and the reality cannot be delusional: the dataset is inconsistent, and the world has no qualification of its own. */
	@Test
	void a2_epistemicSharedAndRealityCannotBeDelusional() {
		Harness epistemic = Harness.fresh(Profile.IO).load(GOV + t(":Alice :knows :archive") + t(":archive a dec:delusionalWorld") + world(":archive", t(":Clark :worksAt :Planet")));
		assertEquals(ONLY_THE_REALITY, inconsistent(epistemic));
		epistemic.expectRoot(":archive a dec:epistemicWorld", true).expectRoot(":archive a dec:delusionalWorld", true);
		assertEquals(Set.of("reality vs archive"), contradictions(epistemic));
		Harness shared = Harness.fresh(Profile.IO).load(GOV + t(":archive a dec:sharedWorld") + t(":archive a dec:delusionalWorld") + world(":archive", t(":Clark :worksAt :Planet")));
		assertEquals(ONLY_THE_REALITY, inconsistent(shared));
		Harness reality = Harness.fresh(Profile.IO).load(GOV + t(":Clark :worksAt :Planet") + t("dec:reality a dec:delusionalWorld"));
		assertEquals(ONLY_THE_REALITY, inconsistent(reality));
		Harness fine = Harness.fresh(Profile.IO).load(GOV + t(":Lois :believes :archive") + t(":archive a dec:delusionalWorld") + world(":archive", t(":Clark :worksAt :Planet")));
		assertEquals(Set.of(), inconsistent(fine));
	}

	/** An axiom that would make a class of worlds delusional has no effect (F4 before): the delusion is declared only with {@code rdf:type dec:delusionalWorld}. */
	@Test
	void f4_anAxiomThatWouldDeduceADelusionHasNoEffect() {
		String axiom = t(":Hoax rdfs:subClassOf dec:delusionalWorld");
		Harness epistemic = Harness.fresh(Profile.IR).load(GOV + axiom + t(":Alice :knows :archive") + t(":archive a :Hoax") + world(":archive", t(":Clark :worksAt :Planet")));
		assertEquals(Set.of(), inconsistent(epistemic));
		epistemic.expectRoot(":archive a dec:delusionalWorld", false);
		String denied = t(":Lois :believes :denied") + t(":denied a :Hoax") + world(":denied", t(FLIES));
		Harness doxastic = Harness.fresh(Profile.IR).load(GOV + axiom + IN_THE_REALITY + denied);
		assertEquals(Set.of(), inconsistent(doxastic), "a doxastic world of that class is not delusional: nothing declares it");
		doxastic.expectRoot(":denied a dec:delusionalWorld", false);
	}

	/** A verbatim world asserts nothing and is never delusional: the declaration has no effect on the answers. */
	@Test
	void a2_aVerbatimWorldIsNeverDelusional() {
		String quoted = t(":Lois :quotes :rumor") + t(":rumor a dec:delusionalWorld") + world(":rumor", t(FLIES));
		Harness h = Harness.fresh(Profile.IO).load(GOV + IN_THE_REALITY + quoted);
		assertEquals(Set.of(), inconsistent(h));
		assertEquals(Set.of(), contradictions(h));
		Harness plain = Harness.fresh(Profile.IO).load(GOV + IN_THE_REALITY + t(":Lois :quotes :rumor") + world(":rumor", t(FLIES)));
		assertEquals(plain.snapshot().get("rumor"), h.snapshot().get("rumor"));
		assertFalse(h.askRoot(":rumor dec:disagreesWith ?x"));
	}

	// ---- A4: the two roads

	/** The deduced road shows with the result of the disagreement; the declared one only with a contradiction, and never both for the same world. */
	@Test
	void a4_theDiagnosisTellsTheTwoRoadsApart() {
		String deduced = DISJOINT + t(":flipper a :Bird") + t(":Perry :believes :guess") + world(":guess", t(":flipper a :Fish"));
		Harness h = Harness.fresh(Profile.IO).load(GOV + CHECK + deduced + IN_THE_REALITY + DENIED);
		h.expectRoot(":guess dec:disagreesWith dec:reality", true).expectRoot(":guess a dec:delusionalWorld", true);
		assertEquals(Set.of("guess -> reality @ flipper on - (OwlInconsistency)"), Diagnoses.diagnoses(h, java.util.Map.of()));
		assertEquals(Set.of("reality vs denied"), contradictions(h));
		h.expectRoot(":denied dec:disagreesWith ?x", false);
	}

	// ---- A5: worlds inside worlds

	/** Lois believes Outer, in which Clark believes the inner world, declared delusional and contradicted by Outer: the counterpart of Outer is inconsistent, the reality is not. */
	@Test
	void a5_aDeclaredDelusionInsideAContradictedContainer_makesTheContainerInconsistent() {
		String data = GOV + t(":Lois :believes :Outer") + world(":Outer", t(FLIES), t(":Clark :believes :Inner"), t(":Inner a dec:delusionalWorld")) + world(":Inner", t(FLIES));
		Harness h = Harness.fresh(Profile.IO).load(data);
		assertEquals(Set.of("?w=urn:example:Outer"), inconsistent(h), "the container is, the reality is not: the container is doxastic and gives nothing");
		assertEquals(Set.of("Outer vs Inner"), contradictions(h), "the occurrence of Inner in Outer holds what the graph holds: it has the name of the graph");
		assertEquals("urn:example:Inner", h.expectNotCounterpart(h.citedIn(":Outer", ":Clark :believes")), "and it is not a counterpart");
	}

	/** The inconsistency of a container goes up while the container gives: an epistemic container makes the reality inconsistent. */
	@Test
	void a5_theInconsistencyOfAnEpistemicContainerGoesUpToTheReality() {
		String data = GOV + t(":Alice :knows :Outer") + world(":Outer", t(FLIES), t(":Clark :believes :Inner"), t(":Inner a dec:delusionalWorld")) + world(":Inner", t(FLIES));
		Harness h = Harness.fresh(Profile.IO).load(data);
		assertEquals(Set.of("?w=urn:example:Outer", "?w=http://w3id.org/conjectures/reality"), inconsistent(h));
	}

	/** The qualification is on the counterpart, not on the graph: another context that cites the same graph is not touched. */
	@Test
	void a5_aDeclarationInsideIsAboutTheCounterpartOnly() {
		String data = GOV + t(":Lois :believes :Outer") + world(":Outer", t(":Clark :believes :Inner"), t(":Inner a dec:delusionalWorld")) + t(":Perry :believes :Inner") + world(":Inner", t(FLIES));
		Harness h = Harness.fresh(Profile.IO).load(data);
		assertEquals(Set.of(), inconsistent(h), "Outer does not contain what the inner world writes");
		assertFalse(h.askRoot(":Inner a dec:delusionalWorld"));
		h.expectWorld(":Outer", ":Inner a dec:delusionalWorld", true);
	}

	/** A world inside another one does not touch the reality: only the container is compared, one level only. */
	@Test
	void a5_theRealityIsNotComparedWithAWorldTwoLevelsDown() {
		String data = GOV + IN_THE_REALITY + t(":Lois :believes :Outer") + world(":Outer", t(":Clark :believes :Inner"), t(":Inner a dec:delusionalWorld")) + world(":Inner", t(FLIES));
		assertEquals(Set.of(), inconsistent(Harness.fresh(Profile.IO).load(data)), "the reality has what Inner writes, but Outer, its container, does not");
	}

	// ---- E1: the delusional predicates

	/** {@code :LoisLane :denies :W} declares W delusional, the same as {@code :W a dec:delusionalWorld} with the attribution. */
	@Test
	void e1_aDelusionalPredicateDeclaresTheWorldDelusional() {
		String denies = t(":denies a dec:delusionalPredicate") + t(":LoisLane :denies :denied") + world(":denied", t(FLIES));
		Harness h = Harness.fresh(Profile.IO).load(GOV + IN_THE_REALITY + denies);
		assertEquals(ONLY_THE_REALITY, inconsistent(h));
		assertEquals(Set.of("reality vs denied"), contradictions(h));
		h.expectRoot(":denied a dec:doxasticWorld", true).expectRoot(":denied a dec:delusionalWorld", true).expectRoot(":denies a dec:cognitivePredicate", true);
		Harness open = Harness.fresh(Profile.IO).load(GOV + denies);
		assertEquals(Set.of(), inconsistent(open), "the negation is of the open world: nothing is contradicted until the reality says Superman flies");
	}

	/** The world that a predicate declares delusional is in the answers as the world declared with {@code :W a dec:delusionalWorld} is, the types it has from the predicate being there too. */
	@Test
	void e1_aWorldDeclaredByAPredicateAppearsAsTheOneDeclaredByType() {
		Harness byPredicate = Harness.fresh(Profile.IO).load(GOV + t(":denies a dec:delusionalPredicate") + t(":LoisLane :denies :denied") + world(":denied", t(FLIES)));
		Harness byType = Harness.fresh(Profile.IO).load(GOV + t(":LoisLane :believes :denied") + t(":denied a dec:delusionalWorld") + world(":denied", t(FLIES)));
		for (String type : new String[] { "dec:delusionalWorld", "dec:doxasticWorld" }) {
			assertTrue(byPredicate.askRoot(":denied a " + type), "by predicate: " + type);
			assertTrue(byType.askRoot(":denied a " + type), "by type: " + type);
		}
		assertFalse(byPredicate.askRoot(":denied a dec:cognitiveWorld"), "the most specific types only: no class above them (decision of 2026-11-29)");
		assertFalse(byType.askRoot(":denied a dec:cognitiveWorld"));
		assertEquals(byType.snapshot().get("denied"), byPredicate.snapshot().get("denied"));
		Harness reverse = Harness.fresh(Profile.IO).load(GOV + t(":deniedBy a dec:delusionalReversePredicate") + t(":denied :deniedBy :LoisLane") + world(":denied", t(FLIES)));
		assertTrue(reverse.askRoot(":denied a dec:delusionalWorld"));
		Harness none = Harness.fresh(Profile.IO).load(GOV + t(":LoisLane :believes :denied") + world(":denied", t(FLIES)));
		assertFalse(none.askRoot(":denied a dec:delusionalWorld"), "a world that nothing declares delusional is not");
	}

	/** The reverse predicate does the same with subject and object exchanged. */
	@Test
	void e1_theReverseDelusionalPredicateDoesTheSame() {
		String deniedBy = t(":deniedBy a dec:delusionalReversePredicate") + t(":denied :deniedBy :LoisLane") + world(":denied", t(FLIES));
		Harness h = Harness.fresh(Profile.IO).load(GOV + IN_THE_REALITY + deniedBy);
		assertEquals(ONLY_THE_REALITY, inconsistent(h));
		assertEquals(Set.of("reality vs denied"), contradictions(h));
		h.expectRoot(":denied a dec:doxasticWorld", true).expectRoot(":LoisLane :deniedBy :denied", false);
	}

	/** A range declares no delusional predicate, neither with rdfs:range nor with owl:range: the use of the predicate is content. */
	@Test
	void e1_aRangeDeclaresNoDelusionalPredicate() {
		for (String range : new String[] { "rdfs:range", "owl:range" }) {
			Harness h = Harness.fresh(Profile.IO).load(GOV + IN_THE_REALITY + t(":rejects " + range + " dec:delusionalWorld") + t(":LoisLane :rejects :denied") + world(":denied", t(FLIES)));
			assertEquals(Set.of(), inconsistent(h), range);
			assertFalse(h.askRoot(":denied a dec:delusionalWorld"), range);
		}
	}

	/** The declaration of the predicate counts when it is true epistemically: in an epistemic world, yes; in a doxastic one, it is only content. */
	@Test
	void e1_theDeclarationOfAPredicateFollowsTheRulesOfTheOthers() {
		String use = t(":LoisLane :denies :denied") + world(":denied", t(FLIES));
		Harness epistemic = Harness.fresh(Profile.IO).load(GOV + IN_THE_REALITY + t(":Alice :knows :rules") + world(":rules", t(":denies a dec:delusionalPredicate")) + use);
		assertEquals(ONLY_THE_REALITY, inconsistent(epistemic));
		Harness doxastic = Harness.fresh(Profile.IO).load(GOV + IN_THE_REALITY + t(":Bruno :believes :rules") + world(":rules", t(":denies a dec:delusionalPredicate")) + use);
		assertEquals(Set.of(), inconsistent(doxastic));
		Harness shared = Harness.fresh(Profile.IO).load(GOV + IN_THE_REALITY + t(":rules a dec:sharedWorld") + world(":rules", t(":denies a dec:delusionalPredicate")) + use);
		assertEquals(ONLY_THE_REALITY, inconsistent(shared));
	}

	/** Several declarations for the same predicate are fine: it is also an ordinary doxastic predicate for the exchanges. */
	@Test
	void e1_aDelusionalPredicateIsDoxasticForTheExchanges() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Metropolis a :City") + t(":denies a dec:delusionalPredicate") + t(":LoisLane :denies :denied") + world(":denied", t(":Superman a :Hero")));
		h.expectRoot(":Superman a :Hero", false).expectWorld(":denied", ":Metropolis a :City", false);
		assertTrue(h.askRoot(":denied a dec:doxasticWorld"));
	}
}
