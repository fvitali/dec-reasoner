/*
 * SPDX-License-Identifier: MIT
 * IdentityInSharedCostTest.java - the cost of an identity between actors does not multiply the tree of the worlds.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A shared world with a conjecture is in every world at every level of nesting, and a conjecture receives its context, so the tree of the worlds repeats the
 * conjecture inside every world that cites it. With transparency ({@code dec:useCounterparts false}) three names of one individual (here {@code :i0}, {@code :i3} and
 * {@code :i4}) are three actors of the same conjecture in every context, and the answer of the reality lists the content of the conjecture once for each of them. Loaded
 * again, those statements made three worlds without a name for every context, each citing the other two: 321,805 occurrences from eight statements, more than 200
 * seconds to answer, against 1,005 occurrences and well under a second when the three names are one actor (the data of {@code IdentityRobustnessTest}, seed 15, with
 * the identity of the individuals). The ceilings are far from the measures (about 0.5 s) and far below the cost without the fix, so a return of the multiplication
 * fails here. The invariant: no value of {@code dec:useCounterparts} gives a cost that explodes.
 */
class IdentityInSharedCostTest {
	/** The ceiling of the reload and of the reading of its whole answer: measured about 0.5 s, it took more than 200 s without the identity of the actors. */
	private static final Duration CEILING = Duration.ofSeconds(3);

	/** The data: a shared conjecture, a belief that cites a world with an attribution, and three names of one individual. */
	private static final String DATA = """
		:believes a dec:doxasticPredicate . :supposes a dec:conjecturalPredicate . :isBelievedBy a dec:doxasticReversePredicate .
		:w0 { :i0 :supposes << :i0 a :C2 >> } . :w0 a dec:sharedWorld .
		:w1 { :w4 :isBelievedBy :i2 } . :w4 { :i1 a :C1 } . :i3 :believes :w1 .
		:i4 owl:sameAs :i0 . :i4 owl:sameAs :i3 .
		""";

	/** The data loaded, its answer written out as a client reads it (the dump), and that dump loaded in an empty dataset. */
	private static Harness reloaded(BaseReasoner reasoner, String option) {
		Harness first = CheckDatasets.open(reasoner, option).load(DATA);
		return CheckDatasets.open(reasoner, option).insertBlocks(Fixtures.blocksOf(first.dataset()));
	}

	@ParameterizedTest
	@ValueSource(strings = { "false", "true", "auto" })
	void theAnswerLoadedAgainIsCheapWithRdfs(String option) {
		try {
			Harness again = reloaded(BaseReasoner.RDFS, option);
			assertTimeoutPreemptively(CEILING, () -> assertFalse(again.snapshot().isEmpty(), "an answer"), "the whole answer of the reload, with " + option);
		} finally {
			CheckDatasets.closeAll();
		}
	}

	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void theAnswerLoadedAgainIsCheapWithTheOwlReasonersAndTransparency(BaseReasoner reasoner) {
		try {
			Harness again = reloaded(reasoner, "false");
			assertTimeoutPreemptively(Duration.ofSeconds(20), () -> assertFalse(again.snapshot().isEmpty(), "an answer"), "the whole answer of the reload, with " + reasoner);
		} finally {
			CheckDatasets.closeAll();
		}
	}

	/**
	 * The label of a counterpart that many contexts lead to lists ten of them and counts the others; when there are more than the evaluation keeps (the ways multiply with
	 * the depth of the tree), it says so instead of counting them: here the three names of the individual give at least three ways at each level.
	 */
	@Test
	void aCounterpartThatTooManyContextsLeadToSaysSo() {
		try {
			Harness again = reloaded(BaseReasoner.RDFS, "false");
			Map<String, Set<String>> answer = again.snapshot();
			List<String> labels = answer.getOrDefault("dec:counterparts", Set.of()).stream().filter(row -> row.contains(" rdfs:label ")).toList();
			assertFalse(labels.isEmpty(), "the labels of the counterparts");
			assertTrue(labels.stream().anyMatch(row -> row.contains(" and more than ")), "a label that cannot count its ways: " + labels);
			assertTrue(labels.stream().allMatch(row -> row.length() < 4000), "no label grows with the number of ways");
		} finally {
			CheckDatasets.closeAll();
		}
	}
}
