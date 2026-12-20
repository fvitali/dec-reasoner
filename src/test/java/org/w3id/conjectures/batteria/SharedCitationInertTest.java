/*
 * SPDX-License-Identifier: MIT
 * SharedCitationInertTest.java - a citation of a shared world is inert: it changes nothing of the answer but itself.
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
 * "A shared world is already known to every world. If in a world X I say that Ivo knows a shared world, I am adding nothing to the world X nor to the beliefs of Ivo. That
 * triple is not wrong and changes no world: it is only useless". A citation of a shared world, with a predicate of knowledge, belief or
 * supposition, forward or reverse, written or received, in the reality, in a world or in a world nested in it, stays in the answer as written, makes no counterpart, gives
 * no type to the shared world and closes no circle; the shared world reaches every world that is not verbatim as before. Every case is a pair of datasets: the same data
 * with and without the citation. The answer must be the same, but for the statement itself (wherever it is written or reaches), and loaded again it must be the same
 * answer. With the reasoners RDFS and OWL Mini. Plain tests through SPARQL and the public interface.
 */
class SharedCitationInertTest {
	private static final String COUNTERPARTS = "SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?x } }";

	/** The citations of the shared world {@code :w1} that the cases write, by predicate: the statement, and where the reverse ones have the world. */
	enum Citation {
		KNOWS(":i0 :knows :w1"), BELIEVES(":i0 :believes :w1"), SUPPOSES(":i0 :supposes :w1"),
		IS_KNOWN_BY(":w1 :isKnownBy :i0"), IS_BELIEVED_BY(":w1 :isBelievedBy :i0"), IS_SUPPOSED_BY(":w1 :isSupposedBy :i0");

		private final String statement;

		Citation(String statement) {
			this.statement = statement;
		}
	}

	/** Where the citation is written: the reality (which a conjectural world receives), a doxastic world, a world nested in it, an epistemic world (which the reality receives it from). */
	enum Place { REALITY, WORLD, NESTED, EPISTEMIC }

	/** The data of a case, with the citation in its place or without it: the worlds of every place are always there, with their own content. */
	private static String data(Citation citation, Place place, boolean cited) {
		String s = citation.statement;
		return GOV + t(":isKnownBy a dec:epistemicReversePredicate") + t(":isBelievedBy a dec:doxasticReversePredicate") + t(":isSupposedBy a dec:conjecturalReversePredicate")
			+ t(":w1 a dec:sharedWorld") + t(":i0 :believes :w0") + t(":i0 :knows :w4") + t(":i0 :supposes :w3")
			+ (cited && place == Place.REALITY ? t(s) : "")
			+ world(":w1", t(":Canary rdfs:subClassOf :Bird"), t(":w1 :isBelievedBy :i4"))
			+ world(":w0", t(":Tweety a :Canary"), t(":i1 :believes :w2"), cited && place == Place.WORLD ? t(s) : "")
			+ world(":w2", t(":Pip a :Canary"), cited && place == Place.NESTED ? t(s) : "")
			+ world(":w3", t(":Rex a :Canary"))
			+ world(":w4", t(":Fido a :Canary"), cited && place == Place.EPISTEMIC ? t(s) : "");
	}

	private static Harness open(BaseReasoner reasoner, String trig) {
		return Harness.withReasoner(Profile.IO, reasoner.direct(), reasoner.name()).load(trig);
	}

	/** The answer read back from a dataset and loaded in an empty one with the same reasoner. */
	private static Harness reloaded(BaseReasoner reasoner, Harness h) {
		return Harness.withReasoner(Profile.IO, reasoner.direct(), reasoner.name()).insertBlocks(Fixtures.blocksOf(h.dataset()));
	}

	/** What the answer with the citation has beyond the one without it, but for the statement itself: empty when the citation changed nothing. */
	private static Set<String> beyondTheStatement(Map<String, Set<String>> without, Map<String, Set<String>> with, String statement) {
		Set<String> diff = new TreeSet<>();
		for (String line : RoundTripTest.differences(without, with)) {
			if (!line.endsWith(" | " + statement)) {
				diff.add(line);
			}
		}
		return diff;
	}

	/** The statement is inert wherever it is written or received: the answer is the one of the data without it. */
	@ParameterizedTest(name = "{0}")
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MINI" })
	void theAnswerIsTheOneWithoutTheCitation(BaseReasoner reasoner) {
		for (Citation citation : Citation.values()) {
			for (Place place : Place.values()) {
				Harness with = open(reasoner, data(citation, place, true));
				Harness without = open(reasoner, data(citation, place, false));
				String where = reasoner + " " + citation + " " + place;
				assertAll(where,
					() -> assertEquals(Set.of(), beyondTheStatement(RoundTripTest.answer(without, false), RoundTripTest.answer(with, false), citation.statement),
						"the same answer but for the statement"),
					() -> assertEquals(Set.of(), with.rows(COUNTERPARTS), "no counterpart"),
					() -> assertEquals(Set.of(), without.rows(COUNTERPARTS), "none without the citation either"),
					() -> assertTrue(statementIsWritten(with, citation, place), "the statement stays as written"),
					() -> with.assertNoInternalIdentifiers());
			}
		}
	}

	/** Whether the statement is in the answer where it was written. */
	private static boolean statementIsWritten(Harness h, Citation citation, Place place) {
		String s = citation.statement;
		return switch (place) {
			case REALITY -> h.askRoot(s);
			case WORLD -> h.askGraph(":w0", s);
			case NESTED -> h.askGraph(":w2", s);
			case EPISTEMIC -> h.askGraph(":w4", s);
		};
	}

	/** What differs between two answers, but for what OWL Mini says of the datatypes of XSD, which the second closure adds with the size of the data. */
	private static Set<String> differencesWithoutDatatypes(Map<String, Set<String>> first, Map<String, Set<String>> second) {
		Set<String> diff = new TreeSet<>(RoundTripTest.differences(first, second));
		diff.removeIf(line -> line.contains("http://www.w3.org/2001/XMLSchema#"));
		return diff;
	}

	/** The answer with the citation, read back and loaded again, is the same answer, and again a third time. */
	@ParameterizedTest(name = "{0}")
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MINI" })
	void theAnswerLoadedAgainIsTheSame(BaseReasoner reasoner) {
		for (Citation citation : Citation.values()) {
			for (Place place : Place.values()) {
				Harness original = open(reasoner, data(citation, place, true));
				Map<String, Set<String>> expected = RoundTripTest.answer(original, false);
				Harness again = reloaded(reasoner, original);
				String where = reasoner + " " + citation + " " + place;
				assertEquals(Set.of(), differencesWithoutDatatypes(expected, RoundTripTest.answer(again, false)), where + ", loaded again");
				assertEquals(Set.of(), differencesWithoutDatatypes(expected, RoundTripTest.answer(reloaded(reasoner, again), false)), where + ", a third time");
			}
		}
	}

	/**
	 * The example of the seed 13, minimal: in {@code :w0} Ivo knows the shared {@code :w1}; the world keeps the statement with {@code :w1} itself, there is no counterpart of
	 * {@code :w1} and no type for it that the shared world did not have, and what the shared world says arrives in {@code :w0} as it does in every world.
	 */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MINI" })
	void theSeedThirteenExample(BaseReasoner reasoner) {
		Harness h = open(reasoner, t(":i0 :believes :w0") + t(":w1 a dec:sharedWorld") + t(":knows a dec:epistemicPredicate") + t(":believes a dec:doxasticPredicate")
			+ t(":isBelievedBy a dec:doxasticReversePredicate") + world(":w0", t(":i0 :knows :w1")) + world(":w1", t(":w1 :isBelievedBy :i4"), t(":Canary rdfs:subClassOf :Bird")));
		assertAll(
			() -> assertTrue(h.askGraph(":w0", ":i0 :knows :w1"), "the statement is in :w0 with :w1 itself"),
			() -> assertEquals(Set.of(), h.rows(COUNTERPARTS), "no counterpart"),
			() -> assertEquals(Set.of(), h.rows("SELECT ?t WHERE { { :w1 a ?t } UNION { GRAPH ?g { :w1 a ?t } } FILTER (?t IN (dec:doxasticWorld, dec:conjecturalWorld)) }"),
				"no doxastic or conjectural type for :w1"),
			() -> assertTrue(h.askGraph(":w0", ":w1 :isBelievedBy :i4"), "what the shared world says arrives in :w0"),
			() -> assertTrue(h.askGraph(":w0", ":Canary rdfs:subClassOf :Bird"), "and its schema"),
			() -> h.assertNoInternalIdentifiers());
	}
}
