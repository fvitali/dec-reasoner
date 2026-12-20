/*
 * SPDX-License-Identifier: MIT
 * DelusionAcceptanceTest.java - acceptance of the delusion as an input and as a deduction (points A1-A5).
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.AcceptanceData.BOLTRAFFIO;
import static org.w3id.conjectures.batteria.AcceptanceData.LEONARDO;
import static org.w3id.conjectures.batteria.AcceptanceData.NO_LABELS;
import static org.w3id.conjectures.batteria.AcceptanceData.REALITY_INCONSISTENT;
import static org.w3id.conjectures.batteria.AcceptanceData.contradictions;
import static org.w3id.conjectures.batteria.AcceptanceData.declaredDelusional;
import static org.w3id.conjectures.batteria.AcceptanceData.hasContradiction;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.CHECK;
import static org.w3id.conjectures.batteria.Diagnoses.DISJOINT;
import static org.w3id.conjectures.batteria.Diagnoses.answers;
import static org.w3id.conjectures.batteria.Diagnoses.diagnoses;
import static org.w3id.conjectures.batteria.Diagnoses.qualifications;
import static org.w3id.conjectures.batteria.Diagnoses.qualificationsIn;
import static org.w3id.conjectures.batteria.Diagnoses.view;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The delusion of a world is a qualification added to the doxastic and conjectural worlds. It is written in the data, with no
 * check (a world that states something false as a whole), or deduced from the disagreement with the reality. The data are
 * those of the examples: Lois Lane who believes that Clark Kent is not Superman, Jimmy Olsen who dreams, the reality of the
 * Daily Planet. Plain tests through SPARQL on the public interface.
 */
class DelusionAcceptanceTest {
	private static final String WORKS = ":ClarkKent :worksAt :DailyPlanet";
	private static final String COLLEAGUE = ":ClarkKent :colleagueOf :LoisLane";
	private static final String INCONSISTENT = "SELECT ?w WHERE { ?w a dec:inconsistentWorld }";
	private static final Set<String> ONLY_THE_REALITY = Set.of("?w=http://w3id.org/conjectures/reality");
	private static final String ANY_DISAGREEMENT = "?a dec:disagreesWith ?b";

	// ---- A1: declared delusion is an input

	/** A world of Lois (doxastic) and a dream of Jimmy (conjectural) declared delusional are accepted, with or without the control, and nothing else happens. */
	@Test
	void a1_declaredOnADoxasticAndOnAConjecturalWorldIsAccepted() {
		String data = GOV + t(WORKS) + t(":Lois :believes :LoisView") + t(":Jimmy :supposes :JimmyDream") + declaredDelusional(":LoisView") + declaredDelusional(":JimmyDream")
			+ world(":LoisView", t(":ClarkKent owl:differentFrom :Superman")) + world(":JimmyDream", t(":Superman :flewTo :Metropolis"));
		for (String control : new String[] { "", CHECK }) {
			Harness h = Harness.fresh(Profile.IO).load(data + control);
			assertTrue(h.askRoot(":LoisView a dec:delusionalWorld"), "the declaration is in the answer");
			assertTrue(h.askRoot(":JimmyDream a dec:delusionalWorld"));
			assertTrue(h.askRoot(":LoisView a dec:doxasticWorld") && h.askRoot(":JimmyDream a dec:conjecturalWorld"), "delusional is in addition to the type");
			assertFalse(h.askRoot(REALITY_INCONSISTENT));
			assertEquals(Set.of(), h.rows(INCONSISTENT));
			assertFalse(hasContradiction(h));
		}
	}

	/** The declaration changes no exchange: the dream still receives the reality and gives nothing, the doxastic world neither receives nor gives. */
	@Test
	void a1_declaredDelusionDoesNotChangeTheExchanges() {
		for (boolean declared : new boolean[] { true, false }) {
			Harness h = Harness.fresh(Profile.IO).load(GOV + t(WORKS) + t(":Lois :believes :LoisView") + t(":Jimmy :supposes :JimmyDream") + (declared ? declaredDelusional(":LoisView") + declaredDelusional(":JimmyDream") : "")
				+ world(":LoisView", t(":ClarkKent owl:differentFrom :Superman")) + world(":JimmyDream", t(":Superman :flewTo :Metropolis")));
			String how = declared ? "declared" : "not declared";
			assertTrue(h.inWorld(":JimmyDream", WORKS), how + ": the conjecture receives the reality");
			assertFalse(h.inRoot(":Superman :flewTo :Metropolis"), how + ": the conjecture gives nothing");
			assertFalse(h.inWorld(":LoisView", WORKS), how + ": the doxastic world does not receive the reality");
			assertFalse(h.inRoot(":ClarkKent owl:differentFrom :Superman"), how + ": and gives nothing");
		}
	}

	/** A verbatim world declared delusional has no effect in the answers, even when the reality holds everything it says. */
	@Test
	void a1_declaredOnAVerbatimWorldHasNoEffect() {
		String data = GOV + t(WORKS) + t(":Perry :quotes :Rumour") + declaredDelusional(":Rumour") + world(":Rumour", t(WORKS));
		for (String control : new String[] { "", CHECK }) {
			Harness h = Harness.fresh(Profile.IO).load(data + control);
			assertTrue(h.inWorld(":Rumour", WORKS), "the world says what it says");
			assertFalse(h.askRoot(REALITY_INCONSISTENT), "a verbatim world affirms nothing: no contradiction with the reality");
			assertEquals(Set.of(), h.rows(INCONSISTENT));
			assertFalse(hasContradiction(h));
			assertFalse(h.askRoot(ANY_DISAGREEMENT));
		}
	}

	// ---- A2: reality, epistemic and shared cannot be delusional

	/** The reality declared delusional is an inconsistent dataset. */
	@Test
	void a2_theRealityDeclaredDelusionalIsInconsistent() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(WORKS) + t("dec:reality a dec:delusionalWorld"));
		assertTrue(h.askRoot(REALITY_INCONSISTENT));
		assertEquals(ONLY_THE_REALITY, h.rows(INCONSISTENT));
	}

	/** An epistemic or a shared world declared delusional makes the reality inconsistent and has no qualification of its own; if the declaration goes, the reality is consistent again. */
	@ParameterizedTest
	@ValueSource(strings = { ":Perry :knows :PerryView", ":Registry a dec:sharedWorld" })
	void a2_anEpistemicOrSharedWorldDeclaredDelusionalMakesTheRealityInconsistent(String citation) {
		String name = citation.startsWith(":Perry") ? ":PerryView" : ":Registry";
		String declaration = declaredDelusional(name);
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(citation) + declaration + world(name, t(":Superman :flewTo :Metropolis")));
		assertTrue(h.askRoot(REALITY_INCONSISTENT));
		assertEquals(ONLY_THE_REALITY, h.rows(INCONSISTENT), "only the reality: the world has no qualification of its own");
		assertFalse(h.askRoot("?s ?p dec:contradictoryWorld"));
		h.remove(declaration);
		assertFalse(h.askRoot(REALITY_INCONSISTENT));
	}

	/** A world that would be delusional by deduction (the class it belongs to is a subclass of the delusional worlds) is not: the axiom is ignored, epistemic or not. */
	@Test
	void a2_anEpistemicWorldThatWouldBeDelusionalByDeductionIsNotDelusional() {
		String hoax = t(":PerryView a :Hoax") + t(":Hoax rdfs:subClassOf dec:delusionalWorld") + world(":PerryView", t(":Superman :flewTo :Metropolis"));
		assertFalse(Harness.fresh(Profile.IO).load(GOV + t(":Perry :knows :PerryView") + hoax).askRoot(REALITY_INCONSISTENT));
		assertFalse(Harness.fresh(Profile.IO).load(GOV + t(":Perry :believes :PerryView") + hoax).askRoot(REALITY_INCONSISTENT));
	}

	// ---- A3: a declared delusion says something false as a whole

	/** The reality holds everything that the world says: the reality is inconsistent and the report tells it, with the world it was compared with. */
	@ParameterizedTest
	@ValueSource(strings = { "believes", "supposes" })
	void a3_theRealityContainsWhatTheWorldSaysIsAContradiction(String predicate) {
		String data = GOV + t(WORKS) + t(COLLEAGUE) + t(":Lois :" + predicate + " :LoisView") + declaredDelusional(":LoisView") + world(":LoisView", t(WORKS), t(COLLEAGUE));
		for (String control : new String[] { "", CHECK }) {
			Harness h = Harness.fresh(Profile.IO).load(data + control);
			assertTrue(h.askRoot(REALITY_INCONSISTENT), predicate);
			assertEquals(ONLY_THE_REALITY, h.rows(INCONSISTENT), "only the reality");
			assertEquals(Set.of("reality -> LoisView (DelusionContradiction)"), contradictions(h, NO_LABELS));
			assertTrue(h.askRoot(":LoisView a dec:delusionalWorld"), "the declaration stays");
			assertEquals(Set.of(), diagnoses(h, NO_LABELS), "it is a contradiction of the declaration, not a disagreement");
			assertFalse(h.askRoot(ANY_DISAGREEMENT));
		}
	}

	/** The reality holds only a part of what the world says: nothing is contradicted. The rest arrives, and the contradiction with it, and goes when it goes. */
	@Test
	void a3_aPartOfTheWorldIsNotAContradiction() {
		String data = GOV + t(WORKS) + t(":Lois :believes :LoisView") + declaredDelusional(":LoisView") + world(":LoisView", t(WORKS), t(COLLEAGUE));
		Harness h = Harness.fresh(Profile.IO).load(data);
		assertFalse(h.askRoot(REALITY_INCONSISTENT));
		assertFalse(hasContradiction(h));
		assertTrue(h.askRoot(":LoisView a dec:delusionalWorld"));
		h.load(t(COLLEAGUE));
		assertTrue(h.askRoot(REALITY_INCONSISTENT));
		assertEquals(Set.of("reality -> LoisView (DelusionContradiction)"), contradictions(h, NO_LABELS));
		h.remove(t(COLLEAGUE));
		assertEquals(answers(Harness.fresh(Profile.IO).load(data)), answers(h), "deleting equals never having loaded");
	}

	/** The schema triples of the world are not part of what it states: the reality does not need to contain them. */
	@Test
	void a3_theSchemaOfTheWorldIsLeftOut() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":ClarkKent a :Reporter") + t(":Lois :believes :LoisView") + declaredDelusional(":LoisView")
			+ world(":LoisView", t(":Reporter rdfs:subClassOf :Journalist"), t(":Reporter owl:disjointWith :Spy"), t(":ClarkKent a :Reporter")));
		assertTrue(h.askRoot(REALITY_INCONSISTENT));
		assertEquals(Set.of("reality -> LoisView (DelusionContradiction)"), contradictions(h, NO_LABELS));
	}

	/** What the reality holds includes what it derives. */
	@Test
	void a3_theRealityContainsWhatItDerives() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":ClarkKent :employedBy :DailyPlanet") + t(":employedBy rdfs:subPropertyOf :worksAt") + t(":Lois :believes :LoisView")
			+ declaredDelusional(":LoisView") + world(":LoisView", t(WORKS)));
		assertTrue(h.askRoot(REALITY_INCONSISTENT));
		assertEquals(Set.of("reality -> LoisView (DelusionContradiction)"), contradictions(h, NO_LABELS));
	}

	/** A world of one triple declared delusional is the open-world negation of the triple: the reality that does not have it is fine, the reality that has it is inconsistent. */
	@Test
	void a3_aWorldOfOneTripleIsTheNegationOfTheTriple() {
		String base = GOV + t(":Curator :believes :NotBoltraffio") + declaredDelusional(":NotBoltraffio") + world(":NotBoltraffio", BOLTRAFFIO) + LEONARDO;
		Harness h = Harness.fresh(Profile.IO).load(base);
		assertFalse(h.askRoot(REALITY_INCONSISTENT), "the reality says Leonardo, which is not Boltraffio");
		assertFalse(h.inRoot(":SalvatorMundi :attributedTo :Boltraffio"));
		h.load(BOLTRAFFIO);
		assertTrue(h.askRoot(REALITY_INCONSISTENT), "now the reality says what the world calls false");
		assertEquals(Set.of("reality -> NotBoltraffio (DelusionContradiction)"), contradictions(h, NO_LABELS));
		h.remove(BOLTRAFFIO);
		assertEquals(answers(Harness.fresh(Profile.IO).load(base)), answers(h));
	}

	/** Inside the delusional world the inferences are made as in any other. */
	@Test
	void a3_insideTheWorldTheInferencesAreNormal() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :believes :LoisView") + declaredDelusional(":LoisView")
			+ world(":LoisView", t(":Reporter rdfs:subClassOf :Journalist"), t(":ClarkKent a :Reporter")));
		assertTrue(h.inWorld(":LoisView", ":ClarkKent a :Journalist"));
		assertFalse(h.inRoot(":ClarkKent a :Journalist"), "and nothing reaches the reality");
		assertFalse(h.askRoot(REALITY_INCONSISTENT));
	}

	// ---- A4: deduced delusion

	/** A world that disagrees with the reality is delusional by deduction, with the result of the disagreement and no contradiction. */
	@Test
	void a4_aDeducedDelusionHasTheDisagreementResult() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + DISJOINT + t(":flipper a :Bird") + t(":Lois :believes :LoisView") + view(":LoisView", "Fish") + CHECK);
		assertEquals(Set.of("LoisView disagreesWith reality", "LoisView type delusionalWorld"), qualifications(h, NO_LABELS));
		assertEquals(Set.of("LoisView -> reality @ flipper on - (OwlInconsistency)"), diagnoses(h, NO_LABELS));
		assertFalse(hasContradiction(h));
		assertFalse(h.askRoot(REALITY_INCONSISTENT), "a deduced delusion does not make the reality inconsistent");
	}

	/** A declared delusion is told only when contradicted: the world also disagrees with the reality, but there is no contradiction. */
	@Test
	void a4_aDeclaredDelusionWithNoContradictionIsNotTold() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + DISJOINT + t(":flipper a :Bird") + t(":Lois :believes :LoisView") + view(":LoisView", "Fish") + declaredDelusional(":LoisView") + CHECK);
		assertFalse(hasContradiction(h));
		assertFalse(h.askRoot(REALITY_INCONSISTENT));
		assertTrue(h.askRoot(":LoisView a dec:delusionalWorld"));
	}

	/** A world that agrees with the reality is not delusional. */
	@Test
	void a4_aWorldThatAgreesIsNotDelusional() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + DISJOINT + t(":flipper a :Bird") + t(":Lois :believes :LoisView") + view(":LoisView", "Bird") + CHECK);
		assertEquals(Set.of(), qualifications(h, NO_LABELS));
	}

	// ---- A5: nested worlds, one level at a time

	private static String nested(String realityFlipper, String outerFlipper, String innerAnimal) {
		return GOV + DISJOINT + realityFlipper + t(":Lois :believes :Outer") + world(":Outer", DISJOINT, outerFlipper, t(":Clark :believes :Inner"))
			+ world(":Inner", DISJOINT, t(":flipper a :" + innerAnimal));
	}

	/** A nested world is delusional only against its container; the qualification is written in the graph of the container, not in the default graph. */
	@Test
	void a5_aNestedWorldIsDelusionalAgainstItsContainer() {
		String data = nested(t(":flipper a :Fish"), t(":flipper a :Bird"), "Fish");
		Harness h = Harness.fresh(Profile.IO).load(data + CHECK);
		// Inner is cited by Outer, so it is a doxastic world of the reality too: there it is a sibling of Outer and clashes with it
		assertEquals(Set.of("Outer disagreesWith reality", "Outer type delusionalWorld", "Inner disagreesWith Outer", "Outer disagreesWith Inner"), qualifications(h, NO_LABELS),
			"in the default graph only what is about the reality: the graph Inner, as a sibling of Outer, and Outer with the reality");
		// the occurrence of Inner in Outer holds what the graph holds, so it has the name of the graph; it agrees with the reality, but the reality is not its reference: its container is
		assertEquals(Set.of("Inner disagreesWith Outer", "Inner type delusionalWorld"), qualificationsIn(h, NO_LABELS, ":Outer"), "the qualification of the occurrence is in the graph of its container");
		assertFalse(h.askRoot(":Inner a dec:delusionalWorld"), "the qualification is of the occurrence, not of the graph with a name in the reality");
	}

	/**
	 * The nested world is not compared with the reality: it clashes with it, but its container does not, so it is not delusional. Only the graph Inner, as a
	 * doxastic world of the reality that Outer's citation makes of it, is.
	 */
	@Test
	void a5_aNestedWorldIsNotComparedWithTheReality() {
		Harness h = Harness.fresh(Profile.IO).load(nested(t(":flipper a :Bird"), "", "Fish") + CHECK);
		// the counterpart inside Outer holds what the graph Inner holds by itself, so it is the graph itself (decision of 2026-11-29: a counterpart exists only if it is
		// different); Inner is a doxastic world of the reality too, because Outer cites it, and as such it clashes with the reality
		assertEquals(Set.of("Inner disagreesWith reality", "Inner type delusionalWorld"), qualifications(h, NO_LABELS));
	}

	/**
	 * A delusion declared on a nested world and contradicted by the container makes the container inconsistent, not the reality. The declaration is written
	 * in the container, with the name of the graph: the type of a world is local to the context that cites it, and the name of a counterpart is never written
	 * (contratto-api.md, "Tipo diretto di un mondo" and "Controparti annidate").
	 */
	@Test
	void a5_aDeclaredNestedDelusionContradictedByTheContainerMakesTheContainerInconsistent() {
		String data = GOV + t(":Lois :believes :Outer") + world(":Outer", t(":Clark :believes :Inner"), t(":flipper a :Fish"), declaredDelusional(":Inner").trim()) + world(":Inner", t(":flipper a :Fish"));
		Harness h = Harness.fresh(Profile.IO).load(data);
		assertEquals(Harness.worldRows("w", "Outer"), h.rows(INCONSISTENT), "the container, its counterpart for the reality: not the reality");
		assertFalse(h.askRoot(REALITY_INCONSISTENT));
		// the occurrence of Inner in Outer holds what the graph holds: it has the name of the graph
		assertEquals(Set.of("Outer -> Inner (DelusionContradiction)"), contradictions(h, NO_LABELS));
	}

	/** The same declaration, with a container that does not say what the nested world says, is harmless. */
	@Test
	void a5_aDeclaredNestedDelusionThatTheContainerDoesNotContradictIsHarmless() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :believes :Outer") + world(":Outer", t(":Clark :believes :Inner"), declaredDelusional(":Inner").trim()) + world(":Inner", t(":flipper a :Fish")));
		assertEquals(Set.of(), h.rows(INCONSISTENT));
		assertFalse(hasContradiction(h));
	}

	/** The inconsistency of the container goes up only if the container is epistemic. */
	@ParameterizedTest
	@CsvSource({ "believes,false", "knows,true" })
	void a5_theInconsistencyOfTheContainerRisesOnlyIfItIsEpistemic(String predicate, boolean reaches) {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :" + predicate + " :Outer") + world(":Outer", t(":Clark :believes :Inner"), t(":flipper a :Fish"), declaredDelusional(":Inner").trim())
			+ world(":Inner", t(":flipper a :Fish")));
		assertTrue(h.askRoot(":Outer a dec:inconsistentWorld"), predicate);
		assertEquals(reaches, h.askRoot(REALITY_INCONSISTENT), predicate);
	}

	/** Along a chain of three levels the inconsistency of the innermost container goes up as far as the worlds that give. */
	@ParameterizedTest
	@CsvSource({ "knows,knows,true,true", "believes,knows,true,false", "knows,believes,false,false" })
	void a5_theInconsistencyRisesAlongAnEpistemicChain(String mid, String inner, boolean midInconsistent, boolean realityInconsistent) {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":Lois :" + mid + " :Mid") + world(":Mid", t(":Frank :" + inner + " :Inner")) + world(":Inner", t(":Greta :believes :Deep"), t(":flipper a :Fish"),
			declaredDelusional(":Deep").trim()) + world(":Deep", t(":flipper a :Fish")));
		// :Inner in :Mid receives nothing (no shared world): it holds what the graph holds, it has no counterpart and keeps the name of the graph
		String cpInner = h.expectNotCounterpart(h.citedIn(":Mid", ":Frank :" + inner));
		assertEquals("urn:example:Inner", cpInner);
		String how = mid + " then " + inner;
		assertTrue(h.askGraph(":Mid", "<" + cpInner + "> a dec:inconsistentWorld"), how + ": the container of the declaration is inconsistent, in the graph that contains it");
		assertEquals(midInconsistent, h.askRoot(":Mid a dec:inconsistentWorld"), how);
		assertEquals(realityInconsistent, h.askRoot(REALITY_INCONSISTENT), how);
		// the occurrences of Inner in Mid and of Deep in Inner hold what the graphs hold: they have the names of the graphs
		assertTrue(contradictions(h, NO_LABELS).contains("Inner -> Deep (DelusionContradiction)"),
			how + ": the declaration is contradicted by its container (other results come from the content that goes up and from the graph Inner as a world of its own)");
	}

	// ---- E1: delusion declared by a predicate

	private static final String FLIGHT = ":ClarkKent :flewTo :Metropolis";
	/** The ways to say that Jimmy dreams a world: the declaration of the predicate and the attribution, by label. */
	private static final String[][] DREAMS = {
		{ "direct predicate", ":dreams a dec:delusionalPredicate .\n:JimmyOlsen :dreams :JimmyDream .\n" },
		{ "reverse predicate", ":dreamtBy a dec:delusionalReversePredicate .\n:JimmyDream :dreamtBy :JimmyOlsen .\n" } };

	/** The delusional predicate par excellence: Lois Lane denies a world of one triple, the open-world negation that Clark Kent is Superman, in the direct and reverse forms. */
	@Test
	void e1_deniesIsTheDelusionalPredicate() {
		String same = ":ClarkKent owl:sameAs :Superman";
		String[][] forms = {
			{ "denies", ":denies a dec:delusionalPredicate .\n:LoisLane :denies :Denied .\n" },
			{ "deniedBy", ":deniedBy a dec:delusionalReversePredicate .\n:Denied :deniedBy :LoisLane .\n" } };
		for (String[] form : forms) {
			String how = form[0];
			Harness h = Harness.fresh(Profile.IO).load(GOV + form[1] + world(":Denied", t(same)));
			assertTrue(h.askRoot(":Denied a dec:doxasticWorld"), how);
			assertFalse(h.askRoot(REALITY_INCONSISTENT), how + ": the reality does not say that Clark Kent is Superman");
			assertFalse(h.inRoot(same), how + ": and the denied world gives nothing to it");
			h.load(t(same));
			assertTrue(h.askRoot(REALITY_INCONSISTENT), how + ": the reality that says it is inconsistent");
			assertEquals(Set.of("reality -> Denied (DelusionContradiction)"), contradictions(h, NO_LABELS), how);
			h.remove(t(same));
			assertFalse(h.askRoot(REALITY_INCONSISTENT), how);
		}
	}

	/** A delusional predicate, direct or reverse, makes the world a doxastic world declared delusional, with the effects of the declaration. */
	@Test
	void e1_aDelusionalPredicateDeclaresADelusionalDoxasticWorld() {
		for (String[] form : DREAMS) {
			String how = form[0];
			String data = GOV + form[1] + t(WORKS) + world(":JimmyDream", t(FLIGHT));
			Harness h = Harness.fresh(Profile.IO).load(data);
			assertTrue(h.askRoot(":JimmyDream a dec:doxasticWorld"), how + ": the world is doxastic");
			assertFalse(h.inWorld(":JimmyDream", WORKS), how + ": and as a doxastic world it does not receive the reality");
			assertFalse(h.askRoot(REALITY_INCONSISTENT), how);
			assertFalse(hasContradiction(h), how);
			h.load(t(FLIGHT));
			assertTrue(h.askRoot(REALITY_INCONSISTENT), how + ": the reality holds what the dream says");
			assertEquals(Set.of("reality -> JimmyDream (DelusionContradiction)"), contradictions(h, NO_LABELS), how);
			h.remove(t(FLIGHT));
			assertFalse(h.askRoot(REALITY_INCONSISTENT), how + ": and not any more");
		}
	}

	/**
	 * The predicate follows the rules of the other declarations: true epistemically (in an epistemic or a shared world), ignored in a world that is not
	 * epistemic. The effect is seen on the reality, which holds what the denied world says.
	 */
	@Test
	void e1_theDeclarationOfTheDelusionalPredicateFollowsTheRulesOfTheDeclarations() {
		String dream = t(FLIGHT) + t(":JimmyOlsen :dreams :JimmyDream") + world(":JimmyDream", t(FLIGHT));
		String declaration = t(":dreams a dec:delusionalPredicate");
		assertFalse(Harness.fresh(Profile.IO).load(GOV + t(":Lois :believes :LoisView") + world(":LoisView", declaration) + dream).askRoot(REALITY_INCONSISTENT), "in a doxastic world it is ignored");
		assertFalse(Harness.fresh(Profile.IO).load(GOV + t(":Lois :supposes :LoisView") + world(":LoisView", declaration) + dream).askRoot(REALITY_INCONSISTENT), "in a conjecture too");
		assertTrue(Harness.fresh(Profile.IO).load(GOV + t(":Perry :knows :PerryRules") + world(":PerryRules", declaration) + dream).askRoot(REALITY_INCONSISTENT), "in an epistemic world it is true in the reality");
		assertTrue(Harness.fresh(Profile.IO).load(GOV + t(":Rules a dec:sharedWorld") + world(":Rules", declaration) + dream).askRoot(REALITY_INCONSISTENT), "in a shared world too");
	}

	/** A world that a delusional predicate declares delusional and an epistemic one makes epistemic is the incompatibility. */
	@Test
	void e1_aDelusionalPredicateOnAnEpistemicWorldMakesTheRealityInconsistent() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(":dreams a dec:delusionalPredicate") + t(":JimmyOlsen :dreams :JimmyDream") + t(":Perry :knows :JimmyDream") + world(":JimmyDream", t(FLIGHT)));
		assertTrue(h.askRoot(REALITY_INCONSISTENT));
		assertEquals(ONLY_THE_REALITY, h.rows(INCONSISTENT));
	}

	/** Inside a world the delusional predicate gives a declared delusion of the nested world, contradicted by the container: the container is inconsistent. */
	@Test
	void e1_aDelusionalPredicateInsideAWorldDeclaresTheNestedWorldDelusional() {
		String data = GOV + t(":dreams a dec:delusionalPredicate") + t(":Lois :believes :Outer") + world(":Outer", t(":Clark :dreams :Inner"), t(FLIGHT)) + world(":Inner", t(FLIGHT));
		Harness h = Harness.fresh(Profile.IO).load(data);
		assertEquals(Harness.worldRows("w", "Outer"), h.rows(INCONSISTENT));
		assertEquals(Set.of("Outer -> Inner (DelusionContradiction)"), contradictions(h, NO_LABELS), "the occurrence of Inner in Outer holds what the graph holds: it has the name of the graph");
		assertFalse(h.askRoot(REALITY_INCONSISTENT));
	}

	// ---- F9: an empty world declared delusional

	/** A world that is cited and has no content, declared delusional, says nothing: no effect. */
	@Test
	void f9_anEmptyWorldDeclaredDelusionalHasNoEffect() {
		Harness h = Harness.fresh(Profile.IO).load(GOV + t(WORKS) + t(":Lois :believes :Dream") + declaredDelusional(":Dream"));
		assertFalse(h.askRoot(REALITY_INCONSISTENT));
		assertEquals(Set.of(), h.rows(INCONSISTENT));
		assertFalse(hasContradiction(h));
	}
}
