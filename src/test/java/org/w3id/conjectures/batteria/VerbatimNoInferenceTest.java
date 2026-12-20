/*
 * SPDX-License-Identifier: MIT
 * VerbatimNoInferenceTest.java - a verbatim world is the triples as written and nothing else (decision of the user).
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * "Verbatim does not mean to report the text string, but to generate the right RDF triple in correspondence AND THEN NOT GO ON WITH THE INFERENCES".
 * A newspaper reports word for word that "Bruce believes that Tweety is a canary": in the verbatim world there are the triples as written, among them
 * {@code :Bruce :believes :bruceB}, and the cited graph with its content. Nothing is inferred there: no deduction inside the verbatim world, no citation inside it followed
 * to infer, no permeation from or to the worlds cited inside it, even when what they hold would otherwise go up. Three scenes, with the RDFS and the OWL profiles: a verbatim
 * with a belief, a verbatim with a piece of knowledge and a rule of subclass, a verbatim nested in a piece of knowledge. Each world of the verbatim is compared with the
 * triples written for it, exactly; a control with a non-verbatim predicate proves that the same data would give deductions and permeation.
 */
class VerbatimNoInferenceTest {
	private static final String GOV = """
		:quotes a dec:verbatimPredicate . :believes a dec:doxasticPredicate . :knows a dec:epistemicPredicate .
		""";

	/** A belief reported word for word. */
	private static final String BELIEF = GOV + """
		:Gazette :quotes :g1 .
		:g1 { :Bruce :believes :bruceB . }
		:bruceB { :Tweety a :Canary . :Canary rdfs:subClassOf :Bird . }
		""";

	/** A knowledge reported word for word, with a rule of subclass in the verbatim world and one in the knowledge. */
	private static final String KNOWLEDGE = GOV + """
		:Gazette :quotes :g2 .
		:g2 { :Alice :knows :aliceK . :Spot a :Dog . :Dog rdfs:subClassOf :Animal . }
		:aliceK { :Rex a :Dog . :Dog rdfs:subClassOf :Pet . }
		""";

	/** A verbatim in a piece of knowledge, with a belief and a knowledge inside it. */
	private static final String NESTED = GOV + """
		:Zoe :knows :zoeK .
		:zoeK { :Tweety a :Canary . :Canary rdfs:subClassOf :Bird . :Gazette :quotes :g3 . }
		:g3 { :Rex a :Dog . :Dog rdfs:subClassOf :Animal . :Bruce :believes :bruceB . :Carla :knows :carlaK . }
		:bruceB { :Polly a :Parrot . :Parrot rdfs:subClassOf :Bird . }
		:carlaK { :Sue a :Cat . :Cat rdfs:subClassOf :Pet . }
		""";

	/** The written triples of a world, as {@code s p o}. */
	private static Set<String> written(String... triples) {
		return new TreeSet<>(List.of(triples));
	}

	/** Every triple that the public view shows in the world reached by the path, as {@code s p o}, but the types of the worlds it cites. */
	private static Set<String> content(Harness h, String path) {
		Set<String> result = new TreeSet<>();
		for (String row : h.rows("SELECT ?s ?p ?o WHERE { " + path + " { ?s ?p ?o } }")) {
			String triple = Harness.shorten(row.replaceAll("\\?[spo]=", ""));
			// the type that the registry shows for a cited world (:bruceB rdf:type dec:doxasticWorld) is the description of the citation, not a statement of the world
			if (!triple.matches("\\S+ rdf:type dec:\\w+World")) {
				result.add(triple);
			}
		}
		return result;
	}

	private static void exactly(Harness h, String path, Set<String> expected) {
		assertEquals(expected, content(h, path), "the world must hold the triples as written and nothing else: " + path);
	}

	private static void in(Harness h, String path, String triple, boolean present) {
		assertEquals(present, h.askRoot(path + " { " + triple + " }"), (present ? "expected in " : "forbidden in ") + path + ": " + triple);
	}

	/** A belief in a verbatim: the triples as written, the belief world as written, no deduction. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void aBeliefReportedWordForWord(Profile profile) {
		Harness h = Harness.fresh(profile).load(BELIEF);
		String g1 = ":Gazette :quotes ?g . GRAPH ?g";
		String bruceB = ":Gazette :quotes ?g . GRAPH ?g { :Bruce :believes ?b } GRAPH ?b";
		List<Executable> checks = new ArrayList<>();
		checks.add(() -> exactly(h, g1, written(":Bruce :believes :bruceB")));
		checks.add(() -> exactly(h, bruceB, written(":Tweety rdf:type :Canary", ":Canary rdfs:subClassOf :Bird")));
		checks.add(() -> h.expectRoot(":Tweety a :Canary", false));
		checks.add(() -> h.expectRoot(":Tweety a :Bird", false));
		checks.add(() -> h.expectRoot(":Gazette :quotes ?g", true));
		// control: the same belief cited by a doxastic predicate is a world that infers
		Harness control = Harness.fresh(profile).load(GOV + ":Gazette :believes :c1 . :c1 { :Bruce :believes :bruceB . } :bruceB { :Tweety a :Canary . :Canary rdfs:subClassOf :Bird . }");
		checks.add(() -> in(control, ":Gazette :believes ?g . GRAPH ?g { :Bruce :believes ?b } GRAPH ?b", ":Tweety a :Bird", true));
		assertAll(checks);
	}

	/** A knowledge in a verbatim: it does not rise into the verbatim, and nothing is deduced in the verbatim or in the knowledge. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void aKnowledgeWithARuleReportedWordForWord(Profile profile) {
		Harness h = Harness.fresh(profile).load(KNOWLEDGE);
		String g2 = ":Gazette :quotes ?g . GRAPH ?g";
		String aliceK = ":Gazette :quotes ?g . GRAPH ?g { :Alice :knows ?a } GRAPH ?a";
		List<Executable> checks = new ArrayList<>();
		checks.add(() -> exactly(h, g2, written(":Alice :knows :aliceK", ":Spot rdf:type :Dog", ":Dog rdfs:subClassOf :Animal")));
		checks.add(() -> exactly(h, aliceK, written(":Rex rdf:type :Dog", ":Dog rdfs:subClassOf :Pet")));
		for (String triple : new String[] { ":Rex a :Dog", ":Rex a :Animal", ":Rex a :Pet", ":Spot a :Dog", ":Spot a :Animal", ":Dog rdfs:subClassOf :Pet", ":Dog rdfs:subClassOf :Animal" }) {
			checks.add(() -> h.expectRoot(triple, false));
		}
		// control: the same data cited by an epistemic predicate: the knowledge rises and the rule of the container acts on it
		Harness control = Harness.fresh(profile).load(GOV + ":Gazette :knows :g2 . :g2 { :Alice :knows :aliceK . :Spot a :Dog . :Dog rdfs:subClassOf :Animal . } :aliceK { :Rex a :Dog . :Dog rdfs:subClassOf :Pet . }");
		checks.add(() -> in(control, ":Gazette :knows ?g . GRAPH ?g", ":Rex a :Animal", true));
		checks.add(() -> control.expectRoot(":Rex a :Animal", true));
		assertAll(checks);
	}

	/** A verbatim in a knowledge: the knowledge goes on as always, the verbatim and what it cites are as written, nothing goes up from them. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void aVerbatimNestedInAKnowledge(Profile profile) {
		Harness h = Harness.fresh(profile).load(NESTED);
		String zoe = ":Zoe :knows ?z . GRAPH ?z";
		String g3 = ":Zoe :knows ?z . GRAPH ?z { :Gazette :quotes ?g } GRAPH ?g";
		String bruceB = g3 + " { :Bruce :believes ?b } GRAPH ?b";
		String carlaK = g3 + " { :Carla :knows ?c } GRAPH ?c";
		List<Executable> checks = new ArrayList<>();
		checks.add(() -> exactly(h, g3, written(":Rex rdf:type :Dog", ":Dog rdfs:subClassOf :Animal", ":Bruce :believes :bruceB", ":Carla :knows :carlaK")));
		checks.add(() -> exactly(h, bruceB, written(":Polly rdf:type :Parrot", ":Parrot rdfs:subClassOf :Bird")));
		checks.add(() -> exactly(h, carlaK, written(":Sue rdf:type :Cat", ":Cat rdfs:subClassOf :Pet")));
		// the knowledge keeps its own content and its own deduction, and gives them to the reality
		for (String triple : new String[] { ":Tweety a :Canary", ":Tweety a :Bird", ":Gazette :quotes ?g" }) {
			checks.add(() -> in(h, zoe, triple, true));
			checks.add(() -> h.expectRoot(triple, true));
		}
		// nothing of the verbatim, of what it cites, or derived from them, is in the knowledge or in the reality; nothing of the knowledge is in the verbatim
		for (String triple : new String[] { ":Rex a :Dog", ":Rex a :Animal", ":Dog rdfs:subClassOf :Animal", ":Polly a :Parrot", ":Polly a :Bird", ":Sue a :Cat", ":Sue a :Pet",
			":Cat rdfs:subClassOf :Pet" }) {
			checks.add(() -> in(h, zoe, triple, false));
			checks.add(() -> h.expectRoot(triple, false));
		}
		for (String path : new String[] { g3, bruceB, carlaK }) {
			for (String triple : new String[] { ":Tweety a :Canary", ":Tweety a :Bird", ":Canary rdfs:subClassOf :Bird" }) {
				checks.add(() -> in(h, path, triple, false));
			}
		}
		checks.add(() -> in(h, bruceB, ":Polly a :Bird", false));
		checks.add(() -> in(h, carlaK, ":Sue a :Pet", false));
		checks.add(() -> in(h, g3, ":Sue a :Cat", false));
		checks.add(() -> in(h, g3, ":Polly a :Parrot", false));
		assertAll(checks);
	}
}
