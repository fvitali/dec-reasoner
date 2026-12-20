/*
 * SPDX-License-Identifier: MIT
 * IdentityDifferentialTest.java - differential properties of dec:useCounterparts on pseudo-random datasets.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.w3id.conjectures.batteria.CheckDatasets.open;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.stream.Stream;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3id.conjectures.DecDataset;
import org.w3id.conjectures.batteria.RandomDatasets.Dataset;
import org.w3id.conjectures.batteria.RandomDatasets.Mix;

/**
 * Internal tests, not shown to the user, on the three guarantees that tie the values of {@code dec:useCounterparts} to each other and to
 * Fuseki (decisions of the user of 2026-11-27, E04): with {@code true} and with {@code false} the same belief written as a named graph, as a
 * classic reification and as a triple term gives the same answers (only for the cognitive worlds); without a term of dec the answers
 * are those of Jena with the same reasoner, whatever the value; without constructs of identity the three values answer alike, the classic
 * reification with {@code auto} apart. The datasets are pseudo-random with fixed seeds ({@link RandomDatasets}), so a failure is reproduced by
 * its seed; the datasets of a test run in parallel.
 */
@Tag("controparti")
class IdentityDifferentialTest {
	static {
		CheckDatasets.prepareJena();
	}

	private static final List<String> GOVERNING = List.of(":believes", ":supposes", ":quotes");
	/** What a belief says, in the vocabulary of the datasets: the rest is the noise of the base reasoner (its axioms, the identities). */
	private static final String VOCABULARY = ":p[01]|rdf:type";

	/** The reasoners of the three properties: RDFS, OWL Micro and OWL Full (the values of the option are those of each test). */
	static Stream<Arguments> reasoners() {
		return Stream.of(BaseReasoner.RDFS, BaseReasoner.OWL_MICRO, BaseReasoner.OWL_FULL).map(Arguments::of);
	}

	/** The reasoners that the reference of Jena knows. */
	static Stream<Arguments> jenaReasoners() {
		return Stream.of(BaseReasoner.RDFS, BaseReasoner.OWL_FULL).map(Arguments::of);
	}

	private static int datasetsOf(BaseReasoner reasoner) {
		return switch (reasoner) {
			case RDFS -> 60;
			case OWL_MICRO -> 30;
			default -> 5;
		};
	}

	// ---- the three syntaxes of a belief

	/** How a belief is written: as a named graph, as a classic reification, as a triple term. */
	private enum Syntax {
		GRAPH, REIFICATION, TERM
	}

	/** A belief of an actor with one statement, and what the reality and a shared world say about identity. */
	private record Scenario(String context, List<String[]> beliefs) {
		/** The beliefs as named graphs, as classic reifications and as triple terms: the same context, the same statements. */
		String as(Syntax syntax) {
			StringBuilder data = new StringBuilder(context);
			for (int k = 0; k < beliefs.size(); k++) {
				String[] belief = beliefs.get(k);
				String actor = ":a" + k;
				String subject = belief[1].split(" ")[0];
				String predicate = belief[1].split(" ")[1];
				String object = belief[1].split(" ")[2];
				switch (syntax) {
					case GRAPH -> data.append(actor + " " + belief[0] + " :v" + k + " .\n:v" + k + " { " + belief[1] + " . }\n");
					case REIFICATION -> data.append(actor + " " + belief[0] + " :r" + k + " .\n:r" + k + " a rdf:Statement ; rdf:subject " + subject + " ; rdf:predicate "
						+ (predicate.equals("a") ? "rdf:type" : predicate) + " ; rdf:object " + object + " .\n");
					case TERM -> data.append(actor + " " + belief[0] + " << " + belief[1] + " >> .\n");
				}
			}
			return data.toString();
		}
	}

	private static Scenario scenario(long seed) {
		Random random = new Random(seed);
		StringBuilder context = new StringBuilder();
		for (String predicate : GOVERNING) {
			context.append(predicate + " a dec:" + (predicate.equals(":believes") ? "doxastic" : predicate.equals(":supposes") ? "conjectural" : "verbatim") + "Predicate .\n");
		}
		boolean shared = random.nextBoolean();
		List<String> facts = new ArrayList<>();
		for (int n = 1 + random.nextInt(3); n > 0; n--) {
			switch (random.nextInt(5)) {
				case 0 -> facts.add(":i" + random.nextInt(5) + " owl:sameAs :i" + random.nextInt(5) + " .");
				case 1 -> {
					facts.add(":i0 owl:sameAs :i1 .");
					facts.add(":i1 owl:sameAs :i2 .");
				}
				case 2 -> {
					facts.add(":f0 a owl:FunctionalProperty .");
					facts.add(":i3 :f0 :i0 .");
					facts.add(":i3 :f0 :i" + (1 + random.nextInt(4)) + " .");
				}
				case 3 -> {
					facts.add(":g0 a owl:InverseFunctionalProperty .");
					facts.add(":i" + random.nextInt(5) + " :g0 :i4 .");
					facts.add(":i" + random.nextInt(5) + " :g0 :i4 .");
				}
				default -> facts.add(":C0 rdfs:subClassOf :C1 .");
			}
		}
		context.append(shared ? ":S a dec:sharedWorld .\n:S { " + String.join(" ", facts) + " }\n" : String.join("\n", facts) + "\n");
		List<String[]> beliefs = new ArrayList<>();
		for (int k = 1 + random.nextInt(3); k > 0; k--) {
			String statement = random.nextBoolean() ? ":i" + random.nextInt(5) + " a :C" + random.nextInt(2) : ":i" + random.nextInt(5) + " :p" + random.nextInt(2) + " :i" + random.nextInt(5);
			beliefs.add(new String[] { GOVERNING.get(random.nextInt(GOVERNING.size())), statement });
		}
		return new Scenario(context.toString(), beliefs);
	}

	/**
	 * What the actors believe, in the vocabulary of the dataset, as the answers say it in each syntax: the content of the graph of the belief, the
	 * statements that the reification nodes cited by the actor describe, the triple terms the actor cites.
	 *
	 * @param h the dataset, loaded with the scenario in the syntax
	 * @param syntax how the beliefs are written in the dataset
	 * @param beliefs how many beliefs there are
	 * @return one row per statement: the actor, the three terms
	 */
	private static Set<String> believed(Harness h, Syntax syntax, int beliefs) {
		Set<String> rows = new TreeSet<>();
		for (int k = 0; k < beliefs; k++) {
			String actor = ":a" + k;
			Set<String> found = switch (syntax) {
				case GRAPH -> h.rows("SELECT ?s ?p ?o WHERE { GRAPH :v" + k + " { ?s ?p ?o } }");
				case REIFICATION -> h.rows("SELECT ?s ?p ?o WHERE { " + actor + " ?g ?r . ?r rdf:subject ?s ; rdf:predicate ?p ; rdf:object ?o }");
				case TERM -> h.rows("SELECT ?s ?p ?o WHERE { " + actor + " ?g << ?s ?p ?o >> }");
			};
			for (String row : found) {
				String text = Harness.shorten(row.replace("?s=", "").replace(" ?p=", " ").replace(" ?o=", " "));
				String[] part = text.split(" ");
				if (part.length == 3 && part[1].matches(VOCABULARY) && (part[2].matches(":i\\d") || part[2].matches(":C\\d"))) {
					rows.add(actor + " " + text);
				}
			}
		}
		return rows;
	}

	/** With {@code true} and with {@code false}, a belief is the same in the three syntaxes. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("reasoners")
	void theThreeSyntaxesOfABeliefAnswerAlike(BaseReasoner reasoner) {
		CheckDatasets.forEachSeed(datasetsOf(reasoner), seed -> {
			Scenario scenario = scenario(seed);
			List<String> found = new ArrayList<>();
			for (String option : new String[] { "true", "false" }) {
				Set<String> graph = believed(open(reasoner, option).load(scenario.as(Syntax.GRAPH)), Syntax.GRAPH, scenario.beliefs().size());
				Set<String> reification = believed(open(reasoner, option).load(scenario.as(Syntax.REIFICATION)), Syntax.REIFICATION, scenario.beliefs().size());
				Set<String> term = believed(open(reasoner, option).load(scenario.as(Syntax.TERM)), Syntax.TERM, scenario.beliefs().size());
				if (graph.isEmpty()) {
					found.add(option + ": the belief is not in the answer");
				}
				if (!graph.equals(reification) || !graph.equals(term)) {
					found.add(option + ": graph " + graph + ", reification " + reification + ", triple term " + term);
				}
			}
			return found;
		}, seed -> scenario(seed).as(Syntax.GRAPH));
	}

	// ---- no term of dec, no difference from Jena

	/** The reasoners that the reference of Jena knows, with the values that have no difference from Jena. */
	static Stream<Arguments> jenaConfigurations() {
		return Stream.of(BaseReasoner.RDFS, BaseReasoner.OWL_FULL).flatMap(reasoner -> Stream.of("true", "auto").map(option -> Arguments.of(reasoner, option)));
	}

	private static String plain(long seed) {
		return RandomDatasets.generate(seed, Mix.PLAIN, seed % 2 == 0).trig();
	}

	/** The differences from Jena, for the datasets of the seeds without a term of dec. */
	private static void assertLikeJena(BaseReasoner reasoner, String option, int seeds) {
		String name = reasoner == BaseReasoner.RDFS ? "RDFS" : "OWLFull";
		CheckDatasets.forEachSeed(seeds, seed -> PlainJenaDifferentialTest.differences(plain(seed), name, (DecDataset) open(reasoner, option).dataset()).stream()
			.map(difference -> option + ": " + difference).toList(), IdentityDifferentialTest::plain);
	}

	/** Without a term of dec the dataset is Jena with the same reasoner, with identities between individuals, worlds and both. */
	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("jenaConfigurations")
	void withoutTermsOfDecTheAnswersAreThoseOfJena(BaseReasoner reasoner, String option) {
		assertLikeJena(reasoner, option, datasetsOf(reasoner));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("jenaReasoners")
	void withoutTermsOfDecTheAnswersAreThoseOfJenaWithFalse(BaseReasoner reasoner) {
		assertLikeJena(reasoner, "false", datasetsOf(reasoner));
	}

	private static void assertMinimalCaseLikeJena(String data) {
		List<String> differences = PlainJenaDifferentialTest.differences(data, "RDFS", (DecDataset) open(BaseReasoner.RDFS, "false").dataset());
		CheckDatasets.closeAll();
		assertTrue(differences.isEmpty(), differences.toString());
	}

	@Test
	void withFalseAnIdentityOfTheRealityDoesNotEnterAGraphThatNobodyCites() {
		assertMinimalCaseLikeJena(":i0 owl:sameAs :i1 . :w0 { :i0 :p :b } :w1 { :c :q :i1 }");
	}

	@Test
	void withFalseTwoNamesOfPlainGraphsAreTwoGraphs() {
		assertMinimalCaseLikeJena(":w0 owl:sameAs :w1 . :w0 { :a :p :b } :w1 { :c :q :d }");
	}

	// ---- no identity, the three values answer alike

	private static Map<String, Map<String, Set<String>>> answers(BaseReasoner reasoner, Dataset data) {
		Map<String, Map<String, Set<String>>> answers = new ConcurrentSkipListMap<>();
		for (String option : new String[] { "true", "false", "auto" }) {
			answers.put(option, open(reasoner, option).insertBlocks(Dataset.blocks(data.pieces)).snapshot());
		}
		return answers;
	}

	/** Without constructs of identity and without classic reifications the three values answer alike: the option is never looked at. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("reasoners")
	void withoutConstructsOfIdentityTheThreeValuesAnswerAlike(BaseReasoner reasoner) {
		CheckDatasets.forEachSeed(datasetsOf(reasoner), seed -> {
			Map<String, Map<String, Set<String>>> answers = answers(reasoner, RandomDatasets.generate(seed, Mix.NO_IDENTITY, false));
			List<String> found = new ArrayList<>();
			for (String option : new String[] { "false", "auto" }) {
				if (!answers.get("true").equals(answers.get(option))) {
					found.add("true and " + option + " differ: " + onlyIn(answers.get("true"), answers.get(option)) + " and " + onlyIn(answers.get(option), answers.get("true")));
				}
			}
			return found;
		}, seed -> RandomDatasets.generate(seed, Mix.NO_IDENTITY, false).trig());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("reasoners")
	void withoutConstructsOfIdentityTrueAndFalseAnswerAlikeWithClassicReifications(BaseReasoner reasoner) {
		CheckDatasets.forEachSeed(datasetsOf(reasoner), seed -> {
			Map<String, Map<String, Set<String>>> answers = answers(reasoner, RandomDatasets.generate(seed, Mix.NO_IDENTITY, true));
			return answers.get("true").equals(answers.get("false")) ? List.<String>of()
				: List.of("true and false differ: " + onlyIn(answers.get("true"), answers.get("false")) + " and " + onlyIn(answers.get("false"), answers.get("true")));
		}, seed -> RandomDatasets.generate(seed, Mix.NO_IDENTITY, true).trig());
	}

	@Test
	void withAClassicReificationTrueAndFalseAnswerAlike() {
		String data = Data.GOV + Data.t(":r0 a rdf:Statement ; rdf:subject :i1 ; rdf:predicate rdf:type ; rdf:object :C1") + Data.t(":i1 :believes :r0")
			+ Data.t(":i4 :supposes :w1") + Data.world(":w1", Data.t(":i2 a :C1"));
		Map<String, Set<String>> asked = open(BaseReasoner.RDFS, "true").load(data).snapshot();
		Map<String, Set<String>> other = open(BaseReasoner.RDFS, "false").load(data).snapshot();
		CheckDatasets.closeAll();
		assertEquals(asked, other);
	}

	private static List<String> onlyIn(Map<String, Set<String>> view, Map<String, Set<String>> other) {
		List<String> rows = new ArrayList<>();
		view.forEach((graph, statements) -> statements.stream().filter(row -> !other.getOrDefault(graph, Set.of()).contains(row)).limit(3).forEach(row -> rows.add(graph + ": " + row)));
		return rows.stream().limit(6).toList();
	}
}
