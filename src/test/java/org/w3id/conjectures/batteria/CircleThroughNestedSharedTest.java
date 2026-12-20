/*
 * CircleThroughNestedSharedTest.java - the circles that the content of a shared world declared inside a world closes with the worlds below it.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The content of a shared world is valid as written in every world that is not verbatim below the context that declares it, at any depth, so the citations it contains
 * are citations of the worlds below that context and close the circles that they close there; the citation of the shared world itself is inert, what the shared world
 * contains is not. The reference is the shared world declared in the reality, which holds in the reality and in all the worlds below it, so in Alice's world {@code :A} and in the
 * worlds under it as the nested one does: what Alice has in her tree (the counterparts of the chains that start at Alice, their content and which of them are circular) must be the same
 * whether {@code :S} is declared in the reality or inside {@code :A}. Each case has a citation of {@code :B} in {@code :S}, which closes with the worlds under {@code :A} (which cites {@code :B}, which
 * cites {@code :C}) a ring of {@code :B} and {@code :C} that is written in no world below: {@code :C}, two levels down, receives it from the shared world of {@code :A}, which is not its context.
 * The cases where the shared world cites {@code :C} or {@code :A} have no such reference: in the reality the shared world reaches the graphs themselves, and a counterpart is made only
 * where an occurrence differs from its graph. With the reasoners RDFS and OWL Mini. Plain tests through SPARQL and the public interface.
 */
class CircleThroughNestedSharedTest {
	/** The counterparts that Alice's chains lead to: the label starts a chain with her, whatever the length. */
	private static final String ALICES = "GRAPH dec:counterparts { ?c rdfs:label ?l FILTER CONTAINS(STR(?l), \"Alice\") }";

	static Stream<Arguments> cases() {
		return Stream.of(BaseReasoner.RDFS, BaseReasoner.OWL_MINI).flatMap(reasoner -> Stream.of(
			Arguments.of(reasoner, "ringOfBeliefs", t(":Fay :believes :B")),
			Arguments.of(reasoner, "ringThroughKnowledge", t(":Fay :knows :B"))));
	}

	/** Alice believes {@code :A}, which cites {@code :B}, which cites {@code :C}; the shared world {@code :S} with the content is declared in the reality or in {@code :A}. */
	private static String data(String content, boolean inTheReality) {
		return GOV + t(":Alice :believes :A") + (inTheReality ? t(":S a dec:sharedWorld") : "")
			+ world(":A", t(":Bob :believes :B"), inTheReality ? "" : t(":S a dec:sharedWorld")) + world(":S", content)
			+ world(":B", t(":Cy :believes :C"), t(":b a :T")) + world(":C", t(":c a :T"), t(":T rdfs:subClassOf :U"));
	}

	private static Harness open(BaseReasoner reasoner, String trig) {
		return Harness.withReasoner(Profile.IO, reasoner.direct(), reasoner.name()).load(trig);
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("cases")
	void theCitationsOfASharedWorldCloseTheCirclesOfTheWorldsBelowItsContext(BaseReasoner reasoner, String name, String content) {
		Harness inTheReality = open(reasoner, data(content, true));
		Harness inA = open(reasoner, data(content, false));
		Set<String> counterparts = inTheReality.rows("SELECT ?c WHERE { " + ALICES + " }");
		assertFalse(counterparts.isEmpty(), "Alice has counterparts in her tree");
		assertAll(
			() -> assertEquals(counterparts, inA.rows("SELECT ?c WHERE { " + ALICES + " }"), "the counterparts of Alice's tree: the descent stops where the circle closes"),
			() -> assertEquals(inTheReality.rows("SELECT ?c ?s ?p ?o WHERE { " + ALICES + " GRAPH ?c { ?s ?p ?o } }"),
				inA.rows("SELECT ?c ?s ?p ?o WHERE { " + ALICES + " GRAPH ?c { ?s ?p ?o } }"), "what each of them holds"),
			() -> assertEquals(inTheReality.rows("SELECT DISTINCT ?c WHERE { " + ALICES + Circles.CIRCULAR + " }"), inA.rows("SELECT DISTINCT ?c WHERE { " + ALICES + Circles.CIRCULAR + " }"),
				"the circular counterparts"),
			inA::assertNoInternalIdentifiers);
	}
}
