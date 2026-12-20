/*
 * SPDX-License-Identifier: MIT
 * CircleFromSharedTest.java - a ring of worlds that the citations of a shared world close is the ring that the same citations written in the worlds close.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * "Received as native" and "a circle born of citations that the shared world gives counts as a written one": the content of a
 * shared world declared in the reality is valid as written in every world that is not verbatim. Each case is a pair of datasets: one with the shared world {@code :S} holding
 * a citation, the other with the same citation written in every world that receives it ({@code :A}, {@code :B}, {@code :C}) and no shared world. The two answers must be the same
 * in every graph other than the reality and the shared world itself: the counterparts, their content, the circular ones and how deep the chain from Alice goes before it stops. With the reasoners
 * RDFS and OWL Mini. Plain tests through the public interface.
 */
class CircleFromSharedTest {
	private static final Pattern COUNTERPART = Pattern.compile("dec:counterpart/[0-9a-f]+");

	/** The worlds that receive the content of the shared world, with what each writes for itself. */
	private static final Map<String, String[]> OWN = Map.of(
		":A", new String[] { t(":Bob :believes :B") },
		":B", new String[] { t(":Cy :believes :C"), t(":b a :T") },
		":C", new String[] { t(":c a :T"), t(":T rdfs:subClassOf :U") });

	static Stream<Arguments> cases() {
		return Stream.of(BaseReasoner.RDFS, BaseReasoner.OWL_MINI).flatMap(reasoner -> Stream.of(
			// the arc from C to B comes from the shared world; B cites C by itself
			Arguments.of(reasoner, "oneArcReceived", t(":Q :believes :B"), true, ":A"),
			Arguments.of(reasoner, "startsAtB", t(":Q :believes :B"), true, ":B"),
			Arguments.of(reasoner, "startsAtBRing", t(":Q :believes :B") + t(":Q :believes :C"), false, ":B"),
			Arguments.of(reasoner, "startsAtC", t(":Q :believes :B"), true, ":C"),
			// the whole ring comes from the shared world: every world cites both
			Arguments.of(reasoner, "ringReceived", t(":Q :believes :B") + t(":Q :believes :C"), false, ":A"),
			Arguments.of(reasoner, "ringReceivedKnowledge", t(":Q :knows :B") + t(":Q :knows :C"), false, ":A")));
	}

	private static String data(String content, boolean shared, boolean ownRing, String start) {
		StringBuilder worlds = new StringBuilder();
		for (Map.Entry<String, String[]> entry : new TreeMap<>(OWN).entrySet()) {
			if (entry.getKey().equals(":A") && !start.equals(":A")) {
				continue;
			}
			boolean skipOwn = !ownRing && !entry.getKey().equals(":A");
			String[] own = entry.getValue();
			if (skipOwn) {
				own = Stream.of(own).filter(s -> !s.contains("believes")).toArray(String[]::new);
			}
			String[] all = shared ? own : Stream.concat(Stream.of(own), Stream.of(content)).toArray(String[]::new);
			worlds.append(world(entry.getKey(), all));
		}
		return GOV + t(":Alice :believes " + start) + (shared ? t(":S a dec:sharedWorld") + world(":S", content) : "") + worlds;
	}

	private static Harness open(BaseReasoner reasoner, String trig) {
		return Harness.withReasoner(Profile.IO, reasoner.direct(), reasoner.name()).load(trig);
	}

	/**
	 * The answer without the shared world and without the reality (it holds the shared world in one dataset and, for knowledge, receives from the worlds that hold it in the other), with the names of the counterparts masked (their digests include what the dataset says about the shared world), without the labels of the counterparts (they say how the chain was written) and without what the
	 * backend says about its own vocabulary.
	 */
	private static Set<String> answer(Harness h) {
		Set<String> view = new TreeSet<>();
		h.snapshot().forEach((graph, rows) -> {
			if (!graph.equals(":S") && !graph.equals("R")) {
				Set<String> masked = new TreeSet<>();
				for (String row : rows) {
					String[] terms = row.split(" ", 3);
					boolean aboutTheVocabulary = terms[0].startsWith("rdf:") || terms[0].startsWith("rdfs:") || terms[0].startsWith("owl:") || terms[0].startsWith("xsd:");
					if ((!aboutTheVocabulary || terms[1].startsWith(":")) && !row.contains(" rdfs:label ")) {
						masked.add(COUNTERPART.matcher(row).replaceAll("<counterpart>"));
					}
				}
				masked.forEach(row -> view.add(COUNTERPART.matcher(graph).replaceAll("<counterpart>") + " | " + row));
			}
		});
		return view;
	}

	private static Set<String> minus(Set<String> all, Set<String> some) {
		Set<String> rest = new TreeSet<>(all);
		rest.removeAll(some);
		return rest;
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("cases")
	void aRingThatTheSharedWorldClosesIsTheRingThatTheSameCitationsWrittenInTheWorldsClose(BaseReasoner reasoner, String name, String content, boolean ownRing, String start) {
		Harness received = open(reasoner, data(content, true, ownRing, start));
		Harness written = open(reasoner, data(content, false, ownRing, start));
		Set<String> counterparts = written.rows(Circles.COUNTERPARTS);
		assertFalse(counterparts.isEmpty(), "the chain from Alice has counterparts");
		assertAll(
			() -> assertEquals(written.rows("SELECT (COUNT(DISTINCT ?c) AS ?n) WHERE { " + Circles.CIRCULAR + " }"), received.rows("SELECT (COUNT(DISTINCT ?c) AS ?n) WHERE { " + Circles.CIRCULAR + " }"), "how many circular counterparts"),
			() -> assertEquals(written.rows("SELECT (COUNT(DISTINCT ?c) AS ?n) WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }"),
				received.rows("SELECT (COUNT(DISTINCT ?c) AS ?n) WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }"), "how many counterparts"),
			() -> assertEquals(Set.of(), minus(answer(written), answer(received)), "in the answer with the citations written and not in the one with the shared world"),
			() -> assertEquals(Set.of(), minus(answer(received), answer(written)), "in the answer with the shared world and not in the one with the citations written"),
			received::assertNoInternalIdentifiers);
	}
}
