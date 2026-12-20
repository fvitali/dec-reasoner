/*
 * AnswerVocabularyTest.java - which of the types of a world the answers write.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * From the hierarchy of the user (2026-11-29, revised on 2026-12-05): a doxastic world is above the epistemic and the conjectural, verbatim is on its own branch, and a shared
 * world is no cognitive world, so it is not below the epistemic one: a world that is both says both.
 */
class AnswerVocabularyTest {
	@Test
	void aWorldThatIsEpistemicAndSharedSaysBothTypes() {
		assertEquals(List.of("epistemic", "shared"), AnswerVocabulary.mostSpecific(List.of("epistemic", "shared")));
		assertEquals(List.of("shared", "epistemic"), AnswerVocabulary.mostSpecific(List.of("shared", "epistemic")), "the order of the permeation is kept");
	}

	@Test
	void theEpistemicTypeIsDroppedForNothing() {
		assertEquals(List.of("epistemic"), AnswerVocabulary.mostSpecific(List.of("doxastic", "epistemic")), "only the generic doxastic type is redundant under it");
		assertEquals(List.of("epistemic", "conjectural"), AnswerVocabulary.mostSpecific(List.of("doxastic", "epistemic", "conjectural")));
	}

	@Test
	void verbatimAlwaysStays() {
		assertEquals(List.of("verbatim", "epistemic"), AnswerVocabulary.mostSpecific(List.of("verbatim", "epistemic")));
		assertEquals(List.of("verbatim", "shared"), AnswerVocabulary.mostSpecific(List.of("verbatim", "shared")));
	}
}
