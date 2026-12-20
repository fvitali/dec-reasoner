/*
 * SPDX-License-Identifier: MIT
 * ReceivedEqualsNativeTest.java - a statement that a world receives gives what it would give if the world wrote it.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Decision of the user of 2026-12-05: there is no difference in the inference between the statements that a world holds natively and the ones it gets from a shared world or
 * by permeation ("prima la permeazione, poi il ragionamento"). Every case is a pair of datasets with the same statement: received (in a shared world, in an epistemic world,
 * in the container) and written in the world that receives it. What the world answers must be the same, with the reasoners RDFS, OWL Micro, Mini and Full. The comparison of
 * OWL Mini and Full is made only where Jena gives the same on the statements written together: its non-idempotence on written data is not what is tested here.
 * One test for each point of the decision: what a world keeps apart, the statements about the vocabulary, the types that a received citation gives, the circles, the closure
 * done once on what the donors start from, and the identity of the context.
 */
class ReceivedEqualsNativeTest {
	/** The name of a counterpart, which the same dataset gives the same in every evaluation but a written one does not give to a received one. */
	private static final Pattern COUNTERPART = Pattern.compile("dec:counterpart/[0-9a-f]+");

	/** What a reasoner profile answers, as the battery runs them. */
	private static Harness open(BaseReasoner reasoner, String trig) {
		return Harness.withReasoner(Profile.IO, reasoner.direct(), reasoner.name()).load(trig);
	}

	/**
	 * The statements of a graph of the answer that are about the data, with the names of the counterparts masked: what the backend says about its own vocabulary comes
	 * with the size of the data and is not what a world receives.
	 *
	 * @param h the dataset
	 * @param graph the graph, {@code R} for the default graph
	 * @return the rows
	 */
	private static Set<String> rowsOf(Harness h, String graph) {
		Set<String> rows = new TreeSet<>();
		Map<String, Set<String>> view = h.snapshot();
		for (String row : view.getOrDefault(graph, Set.of())) {
			String[] terms = row.split(" ", 3);
			boolean aboutTheVocabulary = terms[0].startsWith("rdf:") || terms[0].startsWith("rdfs:") || terms[0].startsWith("owl:") || terms[0].startsWith("xsd:");
			if (!aboutTheVocabulary || terms[1].startsWith(":")) {
				rows.add(COUNTERPART.matcher(row).replaceAll("<counterpart>"));
			}
		}
		return rows;
	}

	private static void sameAnswer(BaseReasoner reasoner, String received, String written, String graph, String what) {
		Harness a = open(reasoner, received);
		Harness b = open(reasoner, written);
		assertEquals(rowsOf(b, graph), rowsOf(a, graph), what + " (" + reasoner + "): received and written give the same in " + graph);
	}

	// ---- 1. what a world keeps apart, it keeps apart when it receives it too

	/** A citation of a world without a name that a shared world gives to a doxastic world is kept apart there and read as an attribution, as the one the world writes. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void aCitationOfAWorldWithoutANameIsKeptApartWhenItIsReceived(BaseReasoner reasoner) {
		String citation = t(":Alice :believes << :x a :Cane >>");
		String schema = t(":Cane rdfs:subClassOf :Animal");
		String frame = GOV + t(":Bob :believes :D") + world(":D", t(":d :p :q"));
		String received = frame + t(":S a dec:sharedWorld") + world(":S", citation, schema);
		String written = frame.replace(world(":D", t(":d :p :q")), world(":D", t(":d :p :q"), citation, schema));
		sameAnswer(reasoner, received, written, ":D", "a nameless citation from the shared world");
	}

	/** The statements with a term of the DEC vocabulary that the reality receives from an epistemic world stay out of the inference, as the ones it writes do. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void aDeclarationOfTheVocabularyIsKeptApartWhenTheRealityReceivesIt(BaseReasoner reasoner) {
		String declaration = t(":trusts a dec:epistemicPredicate");
		String frame = GOV + t(":Alice :knows :W") + t(":Bob :trusts :V") + world(":V", t(":v1 :a :b"));
		String received = frame + world(":W", declaration);
		String written = frame + declaration + world(":W");
		sameAnswer(reasoner, received, written, "R", "a declaration of a predicate");
	}

	// ---- 2. a statement written with a subject of the standard vocabulary passes as the others

	/** A statement whose subject is in the RDFS namespace goes from an epistemic world to the reality, and from a shared world to a doxastic one. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void aStatementAboutTheVocabularyPassesWhenItIsWritten(BaseReasoner reasoner) {
		String note = t("rdfs:Class :note :n");
		String frame = GOV + t(":Alice :knows :W") + t(":Bob :believes :D") + world(":D", t(":d :p :q"));
		sameAnswer(reasoner, frame + world(":W", note), frame + note + world(":W"), "R", "a statement of the vocabulary from an epistemic world");
		String shared = t(":S a dec:sharedWorld");
		sameAnswer(reasoner, frame + shared + world(":S", note) + world(":W"),
			frame.replace(world(":D", t(":d :p :q")), world(":D", t(":d :p :q"), note)) + shared + world(":S") + world(":W"), ":D", "a statement of the vocabulary from a shared world");
	}

	// ---- 3. a received citation gives the types of a written one, and the ones that make the world give

	/** The world that a shared world cites as epistemic gives its content to the doxastic world that receives the citation, as it does when the doxastic world writes it. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void aReceivedCitationGivesTheTypesOfAWrittenOne(BaseReasoner reasoner) {
		String citation = t(":Carl :knows :F");
		String frame = GOV + t(":Bob :believes :D") + world(":F", t(":f1 :p :q"));
		String received = frame + world(":D", t(":d :p :q")) + t(":S a dec:sharedWorld") + world(":S", citation);
		String written = frame + world(":D", t(":d :p :q"), citation);
		sameAnswer(reasoner, received, written, ":D", "an epistemic citation from the shared world");
	}

	/** The type that a statement the world receives gives to a world that the context cites is read as the one it writes, and the reality reads what it receives as written. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void theTypeOfAReceivedDeclarationIsReadAsAWrittenOne(BaseReasoner reasoner) {
		String declaration = t(":G a dec:conjecturalWorld");
		String frame = GOV + t(":Alice :knows :W") + world(":G", t(":g1 :p :q"));
		sameAnswer(reasoner, frame + world(":W", declaration), frame + declaration + world(":W"), "R", "a type declaration the reality receives");
		String received = frame + world(":W", t(":w1 :p :q")) + t(":S a dec:sharedWorld") + world(":S", t(":Dan :believes :G"));
		String written = frame + world(":W", t(":w1 :p :q"), t(":Dan :believes :G"));
		sameAnswer(reasoner, received, written, ":W", "a citation of a named world from the shared world");
	}

	// ---- 4. a circle that the received citations close is a circle as if it were written

	/** Alice's belief and Bruno's belief cite each other through a shared world: the circle is the one that the same citations written in the two worlds close. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO" })
	void aCircleThatTheSharedWorldClosesIsACircleAsIfItWereWritten(BaseReasoner reasoner) {
		String frame = GOV + t(":Alice :believes :A");
		String received = frame + world(":A", t(":a1 :p :q"), t(":Xa :believes :B")) + world(":B", t(":b1 :p :q")) + t(":S a dec:sharedWorld") + world(":S", t(":Yb :believes :A"));
		String written = frame + world(":A", t(":a1 :p :q"), t(":Xa :believes :B"), t(":Yb :believes :A")) + world(":B", t(":b1 :p :q"), t(":Yb :believes :A"));
		sameAnswer(reasoner, received, written, ":B", "the world that closes the circle");
		sameAnswer(reasoner, received, written, ":A", "the world that opens the circle");
	}

	// ---- 5. the receiver reasons once on all that the donors start from

	/** The reality that receives the sub-classes of an epistemic world closes them once, as the reality that writes them: with OWL Mini and Full that is what Jena does in one pass. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void theRealityClosesWhatAnEpistemicWorldStartsFromOnce(BaseReasoner reasoner) {
		String schema = t(":Cane rdfs:subClassOf :Mammifero") + t(":Mammifero rdfs:subClassOf :Animale") + t(":fido a :Cane");
		String frame = GOV + t(":Alice :knows :W");
		sameAnswer(reasoner, frame + world(":W", schema), frame + schema + world(":W"), "R", "the sub-classes of an epistemic world");
	}

	/** The same for a conjecture that receives a part from the reality and a part from the shared world: one closure on both, in the world and in the reality that gives. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void aWorldThatGivesAndReceivesGivesWhatItStartsFrom(BaseReasoner reasoner) {
		String part1 = t(":Cane rdfs:subClassOf :Mammifero");
		String part2 = t(":Mammifero rdfs:subClassOf :Animale") + t(":fido a :Cane");
		String frame = GOV + t(":Alice :knows :W") + t(":S a dec:sharedWorld");
		String received = frame + world(":W", part1) + world(":S", part2);
		String written = frame + world(":W", part1, part2) + world(":S");
		sameAnswer(reasoner, received, written, ":W", "the world that receives the shared one");
		sameAnswer(reasoner, received, written, "R", "the reality that receives the world that receives the shared one");
	}

	// ---- 6. the identity that holds in a context holds in the worlds it cites, whether it is written or received

	/** With {@code dec:useCounterparts false} the identity of the container holds in the worlds it cites: the same when the container receives it from a shared world. */
	@ParameterizedTest
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO" })
	void theIdentityOfTheContextHoldsInTheWorldsItCitesWhenItIsReceived(BaseReasoner reasoner) {
		String identity = t(":a owl:sameAs :b");
		String frame = "[] dec:useCounterparts false .\n" + GOV + t(":Bob :believes :D") + world(":G", t(":b :p :q"));
		String received = frame + world(":D", t(":Carl :believes :G")) + t(":S a dec:sharedWorld") + world(":S", identity);
		String written = frame + world(":D", t(":Carl :believes :G"), identity);
		sameAnswer(reasoner, received, written, ":D", "the identity of the container from the shared world");
	}
}
