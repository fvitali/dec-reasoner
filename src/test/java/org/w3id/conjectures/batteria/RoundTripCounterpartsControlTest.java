/*
 * SPDX-License-Identifier: MIT
 * RoundTripCounterpartsControlTest.java - the comparison of the answer loaded again, up to the counterparts, still sees the true differences.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/**
 * Control of {@link RoundTripTest#answer}: it forgives the names of the counterparts and nothing else. A difference outside the counterparts (an individual
 * triple more, another type of a named world, a lost citation) in the answer loaded again is still a difference.
 */
class RoundTripCounterpartsControlTest {
	private static final String TRIG = GOV + t(":Alice :believes :W") + t(":Bruno :believes :V")
		+ world(":W", t(":Carla :believes << :x a :Cane >>"), t(":S a dec:sharedWorld")) + world(":V", t(":Carla :believes << :x a :Cane >>"))
		+ world(":S", t(":Cane rdfs:subClassOf :Animale"));

	private static Map<String, Set<String>> copy(Map<String, Set<String>> answer) {
		Map<String, Set<String>> copy = new TreeMap<>();
		answer.forEach((graph, rows) -> copy.put(graph, new TreeSet<>(rows)));
		return copy;
	}

	private static Map<String, Set<String>> reloadedAnswer(Harness original) {
		Harness again = Harness.fresh(Profile.IR).insertBlocks(Fixtures.blocksOf(original.dataset()));
		return RoundTripTest.answer(again, true, original);
	}

	/** The control is meaningful only if the data have counterparts and the answer holds rows about the worlds. */
	@Test
	void theBaselineIsTheSameAnswerAndHasContent() {
		Harness original = Harness.fresh(Profile.IR).load(TRIG);
		Map<String, Set<String>> expected = RoundTripTest.answer(original, true);
		assertFalse(original.rows("SELECT DISTINCT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?f } }").isEmpty());
		assertTrue(expected.values().stream().anyMatch(rows -> rows.stream().anyMatch(row -> row.contains(":x rdf:type :Cane"))));
		assertEquals(Set.of(), RoundTripTest.differences(expected, reloadedAnswer(original)));
	}

	@Test
	void anIndividualTripleMoreInTheReloadedAnswerIsADifference() {
		Harness original = Harness.fresh(Profile.IR).load(TRIG);
		Map<String, Set<String>> expected = RoundTripTest.answer(original, true);
		Map<String, Set<String>> other = copy(reloadedAnswer(original));
		other.computeIfAbsent("R", g -> new TreeSet<>()).add(":intruder :p :v");
		assertEquals(Set.of("+ R | :intruder :p :v"), RoundTripTest.differences(expected, other));
	}

	@Test
	void aDifferentTypeOfANamedWorldIsADifference() {
		Harness original = Harness.fresh(Profile.IR).load(TRIG);
		Map<String, Set<String>> expected = RoundTripTest.answer(original, true);
		Map<String, Set<String>> other = copy(reloadedAnswer(original));
		other.computeIfAbsent("R", g -> new TreeSet<>()).add(":W rdf:type dec:circularWorld");
		assertEquals(Set.of("+ R | :W rdf:type dec:circularWorld"), RoundTripTest.differences(expected, other));
	}

	@Test
	void aLostCitationBetweenNamedWorldsIsADifference() {
		Harness original = Harness.fresh(Profile.IR).load(TRIG);
		Map<String, Set<String>> expected = RoundTripTest.answer(original, true);
		Map<String, Set<String>> other = copy(reloadedAnswer(original));
		Set<String> rows = other.get("R");
		String citation = rows.stream().filter(row -> row.matches(":Alice :believes :W")).findFirst().orElse(null);
		assertTrue(citation != null, "the reality cites W");
		rows.remove(citation);
		assertEquals(Set.of("- R | " + citation), RoundTripTest.differences(expected, other));
	}

	/** The counterpart is compared as the world it stands for: a row of the original about a counterpart equals the same row about the world. */
	@Test
	void aCounterpartRowIsComparedAsTheRowOfItsWorld() {
		Harness original = Harness.fresh(Profile.IR).load(TRIG);
		Map<String, Set<String>> expected = copy(RoundTripTest.answer(original, true));
		assertTrue(expected.values().stream().flatMap(Set::stream).noneMatch(row -> row.contains("counterpart")), "no name of a counterpart is left in the comparison");
		assertTrue(expected.values().stream().flatMap(Set::stream).noneMatch(row -> row.contains("\u0001") || row.contains("\u0002")));
	}

	/** An attribution to a world with a name (not a counterpart) with another subject is a difference, even if the subject is an alias of the right one. */
	@Test
	void anAttributionToANamedWorldWithAnotherSubjectIsADifference() {
		String trig = GOV + t(":Alice :believes :W") + t(":W2 owl:sameAs :Alice") + world(":W", t(":x a :Cane"));
		Harness original = Harness.fresh(Profile.IR).load(trig);
		Map<String, Set<String>> expected = RoundTripTest.answer(original, true);
		Map<String, Set<String>> other = copy(RoundTripTest.answer(Harness.fresh(Profile.IR).insertBlocks(Fixtures.blocksOf(original.dataset())), true, original));
		other.computeIfAbsent("R", g -> new TreeSet<>()).add(":W2 :believes :W");
		assertEquals(Set.of("+ R | :W2 :believes :W"), RoundTripTest.differences(expected, other));
	}

	/** An attribution to a counterpart is compared up to the aliases of its subject, but a subject that is no alias stays a difference. */
	@Test
	void anAttributionToACounterpartWithASubjectThatIsNoAliasIsADifference() {
		Harness original = Harness.fresh(Profile.IR).load(TRIG);
		Map<String, Set<String>> expected = RoundTripTest.answer(original, true);
		Map<String, Set<String>> other = copy(reloadedAnswer(original));
		other.computeIfAbsent("W", g -> new TreeSet<>()).add(":Zed :believes :x rdf:type :Cane");
		assertEquals(Set.of("+ W | :Zed :believes :x rdf:type :Cane"), RoundTripTest.differences(expected, other));
	}
}
