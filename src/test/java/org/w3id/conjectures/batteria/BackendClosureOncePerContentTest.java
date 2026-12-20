/*
 * SPDX-License-Identifier: MIT
 * BackendClosureOncePerContentTest.java - the backend closes a graph once in an evaluation, however many worlds hold the same statements.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The answer of a dataset loaded again from its own answer (IdentityRobustnessTest, seed 15) has a tree of 446 occurrences from eight statements, made of a few distinct
 * graphs: the worlds that hold the same statements in many contexts. OWL Mini and Full take about a hundred milliseconds to close a graph of six hundred statements, so
 * closing it for every occurrence took more than a hundred seconds, and the request ended at its time cap. With the cap at ten seconds, far above the two seconds the
 * evaluation takes when each graph is closed once, a request that closes it again for every occurrence fails here.
 */
class BackendClosureOncePerContentTest {
	/** The data, written by hand: a shared world with a conjecture, a belief that cites a world with a declared conjectural world and a doxastic one, and a conjectural one. */
	private static String data() {
		return GOV + t(":w0 a dec:sharedWorld") + t(":i3 :believes :w1") + t(":cp1 a dec:conjecturalWorld") + world(":w0", t(":i0 :supposes << :i0 a :C2 >>"))
			+ world(":w1", t(":cp2 a dec:conjecturalWorld"), t(":w4 a dec:doxasticWorld"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "false", "true", "auto" })
	void aGraphIsClosedOncePerEvaluationWithOwlMini(String option) {
		Harness h = HarnessFactories.wrap(BaseReasoner.assemble(BaseReasoner.OWL_MINI.uri(), option, 10_000));
		try {
			assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
				h.load(data());
				assertFalse(h.snapshot().isEmpty(), "an answer");
			});
		} finally {
			h.dataset().close();
		}
	}

	/** The same with the other bigger reasoner, once. */
	@Test
	void aGraphIsClosedOncePerEvaluationWithOwlFull() {
		Harness h = HarnessFactories.wrap(BaseReasoner.assemble(BaseReasoner.OWL_FULL.uri(), "false", 10_000));
		try {
			assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
				h.load(data());
				assertFalse(h.snapshot().isEmpty(), "an answer");
			});
		} finally {
			h.dataset().close();
		}
	}
}
