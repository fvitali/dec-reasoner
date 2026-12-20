/*
 * SPDX-License-Identifier: MIT
 * IdentityOfIndividualsTest.java - dec:useCounterparts true, false and auto on the identity of the individuals.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Decisions of the user of 2026-11-27 (E04): with {@code true} the worlds are closed to the identity that holds outside them
 * (referential opacity), and an identity that a world receives holds; with {@code false} an identity that is true in a context holds in
 * all the citations the context contains (transparency, the paradoxes included), and two names of worlds that are one are one world;
 * with {@code auto} the classic reification is transparent and named graphs and triple terms are opaque, as in Jena 5.1.0. The answers
 * always give the names of the individuals as they were written. The examples N18 to N21 are those of {@code viewer/public/examples.html}.
 * Plain tests through SPARQL, on the OWL reasoner of the legacy tests.
 */
@Tag("controparti")
class IdentityOfIndividualsTest {
	private static final Duration LIMIT = Duration.ofSeconds(60);
	private static final String WHO_FLIES = "SELECT ?who WHERE { GRAPH :loisView { ?who a :Flyer } }";
	/** What the answers say for the two names. */
	private static final Set<String> ONLY_SUPERMAN = Set.of("?who=urn:example:Superman");
	private static final Set<String> BOTH = Set.of("?who=urn:example:Superman", "?who=urn:example:Clark");

	private static Harness harness(String option, String data) {
		return Harness.fresh(Profile.IO).load((option == null ? "" : t("[] dec:useCounterparts \"" + option + "\"")) + data);
	}

	// ---- N18, N19: Lois Lane

	private static final String LOIS = GOV + t(":Clark owl:sameAs :Superman") + t(":Lois :believes :loisView") + world(":loisView", t(":Superman a :Flyer"));

	@Test
	void withOpacityLoisDoesNotBelieveThatClarkFlies() {
		assertEquals(ONLY_SUPERMAN, harness("true", LOIS).rows(WHO_FLIES));
	}

	@Test
	void withTransparencyTheParadox() {
		assertEquals(BOTH, harness("false", LOIS).rows(WHO_FLIES));
	}

	@Test
	void anIdentityThatLoisReceivesHolds() {
		String office = world(":dailyPlanetOffice", t(":Clark owl:sameAs :Superman")) + t(":dailyPlanetOffice a dec:sharedWorld");
		assertEquals(BOTH, harness("true", LOIS + office).rows(WHO_FLIES));
		assertEquals(ONLY_SUPERMAN, harness("true", LOIS).rows(WHO_FLIES), "without the shared world the answer goes back to N18");
	}

	@Test
	void autoIsOpaqueForTheNamedGraphs() {
		assertEquals(ONLY_SUPERMAN, harness("auto", LOIS).rows(WHO_FLIES));
		assertEquals(ONLY_SUPERMAN, harness(null, LOIS).rows(WHO_FLIES), "without the parameter it is auto");
	}

	// ---- N20: the identity derived by OWL

	private static final String PASSPORT = GOV + t(":passportNumber a owl:InverseFunctionalProperty") + t(":MrBlack :passportNumber \"X1234567\"")
		+ t(":MrWhite :passportNumber \"X1234567\"") + t(":Maria :believes :mariaView") + world(":mariaView", t(":MrWhite a :Donor"));
	private static final String WHO_GIVES = "SELECT ?who WHERE { GRAPH :mariaView { ?who a :Donor } }";

	@Test
	void anIdentityDerivedByAnInverseFunctionalPropertyIsOutsideTheWorldWithOpacity() {
		Harness h = harness("true", PASSPORT);
		assertTrue(h.askRoot(":MrBlack owl:sameAs :MrWhite"), "the identity is true in the reality");
		assertEquals(Set.of("?who=urn:example:MrWhite"), h.rows(WHO_GIVES));
	}

	@Test
	void aDerivedIdentityWithTransparencyHoldsInTheCitation() {
		assertEquals(Set.of("?who=urn:example:MrWhite", "?who=urn:example:MrBlack"), harness("false", PASSPORT).rows(WHO_GIVES));
	}

	// ---- N21: the same belief in three syntaxes

	private static final String THREE = GOV + t(":Clark owl:sameAs :Superman")
		+ t(":Lois :believes :loisView") + world(":loisView", t(":Superman a :Flyer"))
		+ t(":Jimmy :believes :jimmyStatement") + t(":jimmyStatement a rdf:Statement ; rdf:subject :Superman ; rdf:predicate rdf:type ; rdf:object :Flyer")
		+ t(":Perry :believes << :Superman a :Flyer >>");
	private static final String JIMMY = "SELECT ?who WHERE { :Jimmy :believes ?s . ?s rdf:subject ?who ; rdf:predicate rdf:type ; rdf:object :Flyer }";
	private static final String PERRY = "SELECT ?who WHERE { :Perry :believes << ?who a :Flyer >> }";

	@Test
	void withOpacityTheThreeSyntaxesBehaveInTheSameWay() {
		Harness h = harness("true", THREE);
		assertEquals(ONLY_SUPERMAN, h.rows(WHO_FLIES));
		assertEquals(ONLY_SUPERMAN, h.rows(JIMMY));
		assertEquals(ONLY_SUPERMAN, h.rows(PERRY));
	}

	@Test
	void withTransparencyTheThreeSyntaxesBehaveInTheSameWay() {
		Harness h = harness("false", THREE);
		assertEquals(BOTH, h.rows(WHO_FLIES));
		assertEquals(BOTH, h.rows(JIMMY));
		assertEquals(BOTH, h.rows(PERRY));
	}

	/** With auto, as in Jena 5.1.0 and Fuseki: the classic reification is transparent, the named graph and the triple term are opaque. */
	@Test
	void withAutoTheClassicReificationIsTransparent() {
		Harness h = harness("auto", THREE);
		assertEquals(ONLY_SUPERMAN, h.rows(WHO_FLIES));
		assertEquals(BOTH, h.rows(JIMMY));
		assertEquals(ONLY_SUPERMAN, h.rows(PERRY));
	}

	/** The reification as Jena closes it: in the reality the components say the equal name too, with auto and not with true or false (decision of 2026-11-27: the three syntaxes cited as worlds behave alike with both). */
	@Test
	void theComponentsOfAReificationThatIsCitedAreOpaqueWithTrueAndFalseNotWithAuto() {
		assertFalse(harness("true", THREE).askRoot(":jimmyStatement rdf:subject :Clark"));
		assertTrue(harness("auto", THREE).askRoot(":jimmyStatement rdf:subject :Clark"));
		assertFalse(harness("false", THREE).askRoot(":jimmyStatement rdf:subject :Clark"));
	}

	/** Opacity concerns the worlds of DEC: a reification that no governing predicate cites is data like in Fuseki. */
	@Test
	void aReificationThatNobodyCitesIsOrdinaryData() {
		String uncited = t(":Clark owl:sameAs :Superman") + t(":jimmyStatement a rdf:Statement ; rdf:subject :Superman ; rdf:predicate rdf:type ; rdf:object :Flyer");
		assertTrue(harness("true", uncited).askRoot(":jimmyStatement rdf:subject :Clark"));
		assertTrue(harness("true", GOV + uncited + t(":Lois :believes :loisView")).askRoot(":jimmyStatement rdf:subject :Clark"));
	}

	// ---- the answers never show anything but the names the data wrote

	@ParameterizedTest
	@ValueSource(strings = { "true", "false", "auto" })
	void theAnswersNeverShowACounterpartOfAnIndividual(String option) {
		Harness h = harness(option, LOIS + PASSPORT);
		for (Map.Entry<String, Set<String>> graph : h.snapshot().entrySet()) {
			for (String row : graph.getValue()) {
				assertFalse(row.contains("counterpart") && !row.contains("counterpartOf"), option + " " + graph.getKey() + ": " + row);
			}
		}
	}

	/** An identity inside the world that makes two names one: the answer shows both rows, each with its own name. */
	@ParameterizedTest
	@ValueSource(strings = { "true", "false", "auto" })
	void anIdentityInsideTheWorldShowsTheNamesOfBothRows(String option) {
		Harness h = harness(option, GOV + t(":Lois :believes :loisView")
			+ world(":loisView", t(":Clark owl:sameAs :Superman"), t(":Superman a :Flyer")));
		assertEquals(BOTH, h.rows(WHO_FLIES));
	}

	// ---- false: the identity holds in every citation

	@Test
	void falseVerbatimWorldsAndTheirContentToo() {
		String data = GOV + t(":Clark owl:sameAs :Superman") + t(":Lois :quotes :loisView") + world(":loisView", t(":Superman a :Flyer"));
		assertEquals(BOTH, harness("false", data).rows(WHO_FLIES));
		assertEquals(ONLY_SUPERMAN, harness("true", data).rows(WHO_FLIES));
	}

	@Test
	void falseTheIdentityOfAContextHoldsInTheNestedCitations() {
		// the shared world in :aliceView gives :brunoView content it does not declare, so its occurrence there is a counterpart and not the graph itself
		String data = GOV + t(":Clark owl:sameAs :Superman") + t(":Alice :believes :aliceView")
			+ world(":aliceView", t(":Bruno :believes :brunoView"), t(":office a dec:sharedWorld")) + world(":brunoView", t(":Superman a :Flyer"))
			+ world(":office", t(":desk :in :office"));
		for (String option : new String[] { "true", "false" }) {
			Harness h = harness(option, data);
			String bruno = h.expectCounterpart(h.citedIn(":aliceView", ":Bruno :believes"));
			assertTrue(h.askGraph("<" + bruno + ">", ":desk :in :office"), option + ": the counterpart holds what the shared world gives it");
			Set<String> flyers = h.rows("SELECT ?who WHERE { GRAPH <" + bruno + "> { ?who a :Flyer } }");
			assertEquals("true".equals(option) ? ONLY_SUPERMAN : BOTH, flyers, option);
		}
	}

	@Test
	void falseTheDerivedConsequencesHoldForBothNames() {
		String data = GOV + t(":Clark owl:sameAs :Superman") + t(":Lois :believes :loisView")
			+ world(":loisView", t(":Flyer rdfs:subClassOf :Hero"), t(":Superman a :Flyer"));
		Set<String> heroes = harness("false", data).rows("SELECT ?who WHERE { GRAPH :loisView { ?who a :Hero } }");
		assertEquals(BOTH, heroes);
	}

	@Test
	void falseAnIdentityBetweenTheNamesOfTwoWorldsMakesThemOneWorld() {
		String data = GOV + t(":Lois :believes :W1") + t(":Perry :supposes :W2") + t(":W1 owl:sameAs :W2")
			+ world(":W1", t(":Superman a :Flyer")) + world(":W2", t(":Clark a :Reporter"));
		Harness h = harness("false", data);
		for (String name : new String[] { ":W1", ":W2" }) {
			assertTrue(h.askGraph(name, ":Superman a :Flyer"), name + " holds the content of W1");
			assertTrue(h.askGraph(name, ":Clark a :Reporter"), name + " holds the content of W2");
			// the types of W1 (doxastic) and of W2 (conjectural) are both its types; the answer writes only the most specific, conjectural, because doxastic is its generic
			// (decision of 2026-11-29: no subclass rule, the answers write only the most specific type)
			assertFalse(h.askRoot(name + " a dec:doxasticWorld"), name + " has the type of W1, which the answer does not write: it is the generic of the type of W2");
			assertTrue(h.askRoot(name + " a dec:conjecturalWorld"), name + " has the type of W2, the most specific");
		}
		Harness opaque = harness("true", data);
		assertFalse(opaque.askGraph(":W1", ":Clark a :Reporter"), "with opacity they are two worlds");
		assertFalse(opaque.askGraph(":W2", ":Superman a :Flyer"), "and W2 does not hold the content of W1");
	}

	// ---- false: never an error, never a cycle

	private static void ends(String option, String data) {
		assertTimeoutPreemptively(LIMIT, () -> {
			Harness h = harness(option, GOV + data);
			assertFalse(h.snapshot().isEmpty(), option + ": the evaluation answers");
		}, option + " ends");
	}

	@ParameterizedTest
	@ValueSource(strings = { "true", "false", "auto" })
	void aChainAndACycleOfIdentitiesEnd(String option) {
		StringBuilder chain = new StringBuilder(t(":Lois :believes :loisView") + world(":loisView", t(":n0 a :Flyer")));
		for (int i = 0; i < 25; i++) {
			chain.append(t(":n" + i + " owl:sameAs :n" + (i + 1)));
		}
		chain.append(t(":n25 owl:sameAs :n0"));
		ends(option, chain.toString());
	}

	@Test
	void aChainOfIdentitiesGivesEveryNameOfTheChain() {
		StringBuilder chain = new StringBuilder(t(":Lois :believes :loisView") + world(":loisView", t(":n0 a :Flyer")));
		for (int i = 0; i < 6; i++) {
			chain.append(t(":n" + i + " owl:sameAs :n" + (i + 1)));
		}
		Set<String> flyers = harness("false", GOV + chain).rows(WHO_FLIES);
		Set<String> expected = new TreeSet<>();
		for (int i = 0; i <= 6; i++) {
			expected.add("?who=urn:example:n" + i);
		}
		assertEquals(expected, flyers);
	}

	@ParameterizedTest
	@ValueSource(strings = { "true", "false", "auto" })
	void aWorldTheSameAsAnIndividualEnds(String option) {
		ends(option, t(":Lois :believes :W1") + world(":W1", t(":Superman a :Flyer")) + t(":W1 owl:sameAs :Clark") + t(":Clark owl:sameAs :Superman"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "true", "false", "auto" })
	void aWorldTheSameAsTheWorldThatCitesItEnds(String option) {
		ends(option, t(":Lois :believes :W1") + t(":W1 owl:sameAs :W2") + world(":W1", t(":Bruno :believes :W2"), t(":a :p :b"))
			+ world(":W2", t(":c :q :d")));
	}

	@ParameterizedTest
	@ValueSource(strings = { "true", "false", "auto" })
	void aWorldTheSameAsItselfOrACycleOfWorldsEnds(String option) {
		ends(option, t(":Lois :believes :W1") + t(":W1 owl:sameAs :W1") + t(":W1 owl:sameAs :W2") + t(":W2 owl:sameAs :W3") + t(":W3 owl:sameAs :W1")
			+ world(":W1", t(":Bruno :believes :W3")) + world(":W2", t(":Carla :believes :W1")) + world(":W3", t(":x :y :z")));
	}

	@ParameterizedTest
	@ValueSource(strings = { "true", "false", "auto" })
	void aWorldTheSameAsItsCounterpartEnds(String option) {
		// the shared world in :W1 gives :W2 content it does not declare: its occurrence in :W1 is a counterpart, a world different from the graph :W2
		Harness h = harness(option, GOV + t(":Alice :believes :W1") + world(":W1", t(":Bruno :believes :W2"), t(":Superman a :Flyer"), t(":S a dec:sharedWorld"))
			+ world(":W2", t(":b :p :c")) + world(":S", t(":s :q :r")));
		String counterpart = h.expectCounterpart(h.citedIn(":W1", ":Bruno :believes"));
		assertTrue(h.askGraph("<" + counterpart + ">", ":s :q :r"), "the counterpart holds the shared content, the graph :W2 does not");
		assertFalse(h.askGraph(":W2", ":s :q :r"));
		assertTimeoutPreemptively(LIMIT, () -> {
			h.load(t(":W2 owl:sameAs <" + counterpart + ">") + t(":W1 owl:sameAs <" + counterpart + ">") + t(":Clark owl:sameAs :Superman"));
			assertFalse(h.snapshot().isEmpty());
		});
	}

	@ParameterizedTest
	@ValueSource(strings = { "true", "false", "auto" })
	void anIdentityOfTheTermsOfDecEnds(String option) {
		ends(option, t(":Lois :believes :W1") + world(":W1", t(":a owl:sameAs dec:reality"), t(":Superman a :Flyer"), t("dec:epistemicWorld owl:sameAs :Clark"))
			+ t("dec:reality owl:sameAs :W1") + t(":believes owl:sameAs dec:doxasticWorld") + t(":Clark owl:sameAs :Superman") + t(":Clark owl:sameAs dec:cognitiveWorld"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "true", "false", "auto" })
	void anIdentityInsideACircleEnds(String option) {
		ends(option, t(":Clark owl:sameAs :Superman") + t(":Lois :believes :W1") + t(":W2 owl:sameAs :W1")
			+ world(":W1", t(":Bruno :believes :W2"), t(":Superman a :Flyer")) + world(":W2", t(":Carla :believes :W1"), t(":Clark a :Reporter")));
	}

	/** A circular counterpart is shown as declared, and with transparency the identity of the context holds in it too. */
	@Test
	void falseTheIdentityHoldsInACircularCounterpart() {
		String data = GOV + t(":Clark owl:sameAs :Superman") + t(":Lois :believes :W1")
			+ world(":W1", t(":Bruno :believes :W2"), t(":Superman a :Flyer")) + world(":W2", t(":Carla :believes :W1"), t(":Superman a :Flyer"));
		assertTimeoutPreemptively(LIMIT, () -> {
			Harness h = harness("false", data);
			assertTrue(h.askGraph(":W1", ":Clark a :Flyer"));
			assertFalse(harness("true", data).askGraph(":W1", ":Clark a :Flyer"));
		});
	}

	/** The substitution is not an inference: with transparency it holds whichever the base reasoner is, the one that knows nothing of owl:sameAs included. */
	@BaseReasoner.EachReasoner
	void theLoisExampleWithEveryBaseReasoner(BaseReasoner reasoner) {
		assertEquals(ONLY_SUPERMAN, reasoner.fresh().load(t("[] dec:useCounterparts \"true\"") + LOIS).rows(WHO_FLIES), reasoner + " true");
		assertEquals(BOTH, reasoner.fresh().load(t("[] dec:useCounterparts \"false\"") + LOIS).rows(WHO_FLIES), reasoner + " false");
	}

	/** Changing the option in the data changes the answers at once, and changing it back gives the first answers again (case U06 of the battery, the part that is observable). */
	@Test
	void changingTheOptionInTheDataChangesTheAnswersAndBack() {
		Harness h = harness("true", LOIS);
		assertEquals(ONLY_SUPERMAN, h.rows(WHO_FLIES));
		h.update("DELETE WHERE { ?x dec:useCounterparts ?v }");
		h.load(t("[] dec:useCounterparts false"));
		assertEquals(BOTH, h.rows(WHO_FLIES));
		h.update("DELETE WHERE { ?x dec:useCounterparts ?v }");
		h.load(t("[] dec:useCounterparts true"));
		assertEquals(ONLY_SUPERMAN, h.rows(WHO_FLIES));
		assertTrue(h.askRoot(":Clark owl:sameAs :Superman"), "the identity of the reality is the same all along");
	}

	// ---- the cost of the data without identity

	/** No construct of identity in the data: the three values answer the same, the option apart (nothing is replaced, nothing is looked at). */
	@Test
	void withoutConstructsOfIdentityTheValuesAnswerAlike() {
		String data = GOV + t(":Lois :believes :loisView") + world(":loisView", t(":Flyer rdfs:subClassOf :Hero"), t(":Superman a :Flyer"), t(":Bruno :believes :bView"))
			+ world(":bView", t(":Clark a :Reporter")) + t(":Jimmy :believes :jimmyStatement")
			+ t(":jimmyStatement a rdf:Statement ; rdf:subject :Superman ; rdf:predicate rdf:type ; rdf:object :Flyer") + t(":Perry :believes << :Superman a :Flyer >>");
		Map<String, Set<String>> auto = withoutOption(harness("auto", data));
		assertEquals(auto, withoutOption(harness("false", data)));
		assertEquals(auto, withoutOption(harness("true", data)));
	}

	private static Map<String, Set<String>> withoutOption(Harness h) {
		Map<String, Set<String>> view = h.snapshot();
		view.values().forEach(rows -> rows.removeIf(row -> row.contains("useCounterparts")));
		return view;
	}
}
