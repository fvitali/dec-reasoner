/*
 * SPDX-License-Identifier: MIT
 * NestedCounterpartsTest.java - the counterparts of the worlds cited inside other worlds can be queried.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Harness.COUNTERPART_NAMESPACE;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.core.Quad;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3id.conjectures.DecDataset;
import org.w3id.conjectures.batteria.BaseReasoner.EachReasoner;

/**
 * Inside the graph of a world, an attribution with a cognitive predicate points to the counterpart of the cited world in
 * the context of that world, an opaque name that {@code GRAPH} understands; the default graph says what each name stands
 * for. Plain tests through SPARQL and the public interface of {@link DecDataset}.
 *
 * <p>The data is a chain of three worlds with two shared worlds, so that a counterpart holds more than the world it
 * stands for: Alice believes {@code :g1}; in {@code :g1} Bruno believes {@code :g2} and a shared world {@code :sh} is
 * cited; in {@code :g2} Dora believes {@code :g3} and a shared world {@code :sh2} is cited. A world receives the shared
 * worlds of the contexts above it (a shared world is valid in every world below the context that declares
 * it), so {@code :g2} as {@code :g1} cites it holds the rule of {@code :sh}, and {@code :g2} in the reality does not; {@code :g3}
 * as {@code :g2} cites it inside {@code :g1} holds the rules of both, and {@code :g3} as the real {@code :g2} cites it only the one of {@code :sh2}.
 */
@Tag("controparti")
class NestedCounterpartsTest {
	/** The chain of the user: two cognitive attributions in a row, then the content of the world reached. */
	private static final String CHAIN_TWO = """
		?p1 a dec:cognitivePredicate . ?a1 ?p1 ?w1 .
		GRAPH ?w1 { ?a2 ?p2 ?w2 } ?p2 a dec:cognitivePredicate .
		GRAPH ?w2 { ?s ?p ?o }""";
	/** One more step of the chain. */
	private static final String CHAIN_THREE = """
		?p1 a dec:cognitivePredicate . ?a1 ?p1 ?w1 .
		GRAPH ?w1 { ?a2 ?p2 ?w2 } ?p2 a dec:cognitivePredicate .
		GRAPH ?w2 { ?a3 ?p3 ?w3 } ?p3 a dec:cognitivePredicate .
		GRAPH ?w3 { ?s ?p ?o }""";
	/** The third step of the chain up to the name of the world, without looking inside it. */
	private static final String CHAIN_THREE_TO_THE_NAME = CHAIN_THREE.substring(0, CHAIN_THREE.lastIndexOf("GRAPH ?w3"));
	/** Keeps the statements of the examples (their predicate is in the namespace of the examples). */
	private static final String ONLY_EXAMPLES = "FILTER (STRSTARTS(STR(?p), 'urn:example:'))";
	/** How a counterpart name looks inside the text of a row. */
	private static final Pattern NAME = Pattern.compile(Pattern.quote(COUNTERPART_NAMESPACE) + "[0-9a-f]+");
	/** Every pair of a counterpart and the world it stands for. */
	private static final String COUNTERPARTS = "SELECT ?c ?g WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?g } }";
	/** The graph names the dataset lists. */
	private static final String LISTED_GRAPHS = "SELECT DISTINCT ?g WHERE { GRAPH ?g { ?s ?p ?o } }";
	/** The worlds of the example, by name. */
	private static final Set<String> LISTED = Set.of("?g=urn:example:g1", "?g=urn:example:g2", "?g=urn:example:g3",
		"?g=urn:example:sh", "?g=urn:example:sh2");

	/**
	 * The text of the example without the parts named in {@code omitted}: {@code alice} (Alice's attribution),
	 * {@code g1.bruno}, {@code g1.shares}, {@code g1.own}, {@code g2.dora}, {@code g2.shares}, {@code g2.own},
	 * {@code g3.own}, {@code sh.own}, {@code sh2.own}.
	 *
	 * @param omitted the parts to leave out
	 * @return the TriG text
	 */
	private static String data(String... omitted) {
		Set<String> out = Set.of(omitted);
		return GOV + part(out, "alice", t(":Alice :believes :g1"))
			+ world(":g1", part(out, "g1.bruno", t(":Bruno :believes :g2")), part(out, "g1.shares", t(":sh a dec:sharedWorld")), part(out, "g1.own", t(":a1 :v :one")))
			+ world(":g2", part(out, "g2.dora", t(":Dora :believes :g3")), part(out, "g2.shares", t(":sh2 a dec:sharedWorld")), part(out, "g2.own", t(":a2 :v :two")))
			+ world(":g3", part(out, "g3.own", t(":a3 :v :three")))
			+ world(":sh", part(out, "sh.own", t(":rule :v :shared")))
			+ world(":sh2", part(out, "sh2.own", t(":rule2 :v :shared2")));
	}

	/**
	 * A line of the example, or nothing if it is omitted.
	 *
	 * @param omitted the parts left out
	 * @param key the name of the part
	 * @param text the text of the part
	 * @return the text, or an empty one
	 */
	private static String part(Set<String> omitted, String key, String text) {
		return omitted.contains(key) ? "" : text;
	}

	/**
	 * The rows with the names of the counterparts replaced by a fixed word, to compare a content that does not depend on
	 * the digests.
	 *
	 * @param rows the rows of a query
	 * @return the same rows, with the names masked
	 */
	private static Set<String> masked(Set<String> rows) {
		Set<String> result = new TreeSet<>();
		rows.forEach(row -> result.add(NAME.matcher(row).replaceAll("<counterpart>")));
		return result;
	}

	/**
	 * The statements of the examples in the graph with the given name, with the counterpart names masked.
	 *
	 * @param h the dataset
	 * @param graph the name of the graph, as SPARQL text (a prefixed name or an IRI in angle brackets)
	 * @return the rows
	 */
	private static Set<String> contentOf(Harness h, String graph) {
		return masked(h.rows("SELECT ?s ?p ?o WHERE { GRAPH " + graph + " { ?s ?p ?o } " + ONLY_EXAMPLES + " }"));
	}

	/**
	 * The one name that a query binds to {@code ?w}, which must be a counterpart of {@code stands}.
	 *
	 * @param h the dataset
	 * @param chain the chain of patterns that binds the variable
	 * @param variable the name of the variable, without the question mark
	 * @param stands the world the name must stand for, e.g. {@code :g3}
	 * @return the IRI in angle brackets, to use after {@code GRAPH}
	 */
	private static String reached(Harness h, String chain, String variable, String stands) {
		Set<String> names = h.rows("SELECT DISTINCT ?" + variable + " WHERE { " + chain + " GRAPH dec:counterparts { ?" + variable + " dec:counterpartOf " + stands + " } }");
		assertEquals(1, names.size(), "one counterpart of " + stands + " is reached: " + names);
		return "<" + names.iterator().next().replace("?" + variable + "=", "") + ">";
	}

	/**
	 * The pairs of a counterpart and its world, as the default graph says them.
	 *
	 * @param h the dataset
	 * @return the rows
	 */
	private static Set<String> names(Harness h) {
		return h.rows(COUNTERPARTS);
	}

	/**
	 * Everything that is visible: the default graph, the listed graphs and the content of every counterpart.
	 *
	 * @param h the dataset
	 * @return what each place holds, by name
	 */
	private static Map<String, Set<String>> picture(Harness h) {
		Map<String, Set<String>> view = new TreeMap<>(h.snapshot());
		for (String row : names(h)) {
			String name = row.substring(row.indexOf("?c=") + 3, row.indexOf(' '));
			view.put(name, h.rows("SELECT ?s ?p ?o WHERE { GRAPH <" + name + "> { ?s ?p ?o } }"));
		}
		return view;
	}

	/**
	 * The same dataset in another {@link Harness}, to look at its public interface.
	 *
	 * @param h the harness
	 * @return the dataset
	 */
	private static DecDataset decDataset(Harness h) {
		return (DecDataset) h.dataset();
	}

	/** The chain of two attributions reaches the world as the first one sees it, which holds the shared rule that the world in the reality lacks. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IO" })
	void chainOfTwoLevelsReachesTheCounterpartAndItsContent(Profile profile) {
		Harness h = Harness.fresh(profile).load(data());
		String counterpart = reached(h, CHAIN_TWO, "w2", ":g2");
		assertEquals(Set.of("?s=urn:example:Dora ?p=urn:example:believes ?o=<counterpart>",
			"?s=urn:example:a2 ?p=urn:example:v ?o=urn:example:two", "?s=urn:example:rule2 ?p=urn:example:v ?o=urn:example:shared2",
			"?s=urn:example:rule ?p=urn:example:v ?o=urn:example:shared"), contentOf(h, counterpart), "g2 as g1 cites it");
		assertEquals(contentOf(h, counterpart), masked(h.rows("SELECT ?s ?p ?o WHERE { " + CHAIN_TWO + " GRAPH dec:counterparts { ?w2 dec:counterpartOf :g2 } " + ONLY_EXAMPLES + " }")),
			"the chain gives the content of that counterpart");
		assertEquals(Set.of("?s=urn:example:Dora ?p=urn:example:believes ?o=<counterpart>",
			"?s=urn:example:a2 ?p=urn:example:v ?o=urn:example:two", "?s=urn:example:rule2 ?p=urn:example:v ?o=urn:example:shared2"),
			contentOf(h, ":g2"), "g2 in the reality has no rule of sh, which is cited in g1 only");
		h.expectWorld(":g2", ":rule :v :shared", false);
	}

	/**
	 * The chain written by the user, without constraints, follows attributions: the world it reaches in the second step is the counterpart of g2.
	 * The shared world is cited inside g1 by a type declaration ({@code :sh a dec:sharedWorld}), not by an attribution (there is no shared
	 * predicate), so the chain does not reach it; its occurrence in g1 holds what the graph holds by itself, so it is the graph.
	 */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IO" })
	void chainOfTwoLevelsReachesEveryWorldCitedByTheFirstOne(Profile profile) {
		Harness h = Harness.fresh(profile).load(data());
		assertEquals(Set.of("?w1=urn:example:g1 ?of=urn:example:g2"),
			h.rows("SELECT DISTINCT ?w1 ?of WHERE { " + CHAIN_TWO + " GRAPH dec:counterparts { ?w2 dec:counterpartOf ?of } }"));
		assertFalse(h.ask("ASK { GRAPH dec:counterparts { ?c dec:counterpartOf :sh } }"), "the shared world cited in g1 holds what sh holds by itself: it has no counterpart (decision of 2026-11-29)");
		assertTrue(h.ask("ASK { GRAPH :g1 { :sh a dec:sharedWorld } }"), "and its type in g1 is in the graph of g1, with its own name");
		assertEquals(Set.of("?w1=urn:example:g1"), h.rows("SELECT DISTINCT ?w1 WHERE { " + CHAIN_TWO + " }"), "the first step is the world of the reality that Alice believes");
	}

	/** Three levels: the world reached at the third step is the counterpart of g3 as g2 cites it inside g1, which holds the shared rules of g2 and of g1. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IO" })
	void chainOfThreeLevelsReachesTheInnermostCounterpart(Profile profile) {
		Harness h = Harness.fresh(profile).load(data());
		String counterpart = reached(h, CHAIN_THREE_TO_THE_NAME, "w3", ":g3");
		assertEquals(Set.of("?s=urn:example:a3 ?p=urn:example:v ?o=urn:example:three", "?s=urn:example:rule2 ?p=urn:example:v ?o=urn:example:shared2",
			"?s=urn:example:rule ?p=urn:example:v ?o=urn:example:shared"), contentOf(h, counterpart), "g3 holds the rule of sh2, cited in its context g2, and the rule of sh, cited in g1 above it");
		assertEquals(contentOf(h, counterpart), masked(h.rows("SELECT ?s ?p ?o WHERE { " + CHAIN_THREE + " GRAPH dec:counterparts { ?w3 dec:counterpartOf :g3 } " + ONLY_EXAMPLES + " }")));
		assertEquals(Set.of("?s=urn:example:a3 ?p=urn:example:v ?o=urn:example:three"), contentOf(h, ":g3"), "g3 in the reality holds only its own statement");
		h.expectWorld(":g3", ":rule2 :v :shared2", false);
	}

	/**
	 * The occurrences of one world in different contexts that give it the same are one counterpart, with one name: g3 as the real
	 * g2 cites it holds the rule of sh2, g3 as g2 cites it inside g1 holds the rule of sh too (a shared world is valid in every world below the context that declares it,
	 * PM-7-387-1), so they are two counterparts; g2, which only g1 cites, has its own.
	 */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IO" })
	void occurrencesThatHoldTheSameAreOneCounterpart(Profile profile) {
		Harness h = Harness.fresh(profile).load(data());
		Set<String> g3 = h.rows("SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf :g3 } }");
		assertEquals(2, g3.size(), "g3 as the real g2 cites it, and g3 as g2 cites it inside g1, hold different shared rules: " + g3);
		assertEquals(1, h.rows("SELECT ?c WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf :g2 } }").size(), "g2 is cited by g1 only");
		String inReality = reached(h, "GRAPH :g2 { :Dora :believes ?w }", "w", ":g3");
		String inG1 = reached(h, CHAIN_THREE_TO_THE_NAME, "w3", ":g3");
		assertNotEquals(inReality, inG1);
		assertEquals(Set.of("?s=urn:example:a3 ?p=urn:example:v ?o=urn:example:three", "?s=urn:example:rule2 ?p=urn:example:v ?o=urn:example:shared2"), contentOf(h, inReality));
		assertEquals(Set.of("?s=urn:example:a3 ?p=urn:example:v ?o=urn:example:three", "?s=urn:example:rule2 ?p=urn:example:v ?o=urn:example:shared2",
			"?s=urn:example:rule ?p=urn:example:v ?o=urn:example:shared"), contentOf(h, inG1));
	}

	/** Everything of the counterparts is stable: two evaluations, another order of loading, other statements elsewhere, a deletion and a reload give the same names. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IO" })
	void namesAreStable(Profile profile) {
		Harness h = Harness.fresh(profile).load(data());
		Set<String> first = names(h);
		assertEquals(3, first.size(), "g2 in g1; g3 in the real g2, and g3 in g2 as g1 cites it, which differ by the rule of sh; sh2 is a shared world, not a cognitive one: it has no counterparts: " + first);
		assertEquals(first, names(h), "a second evaluation of the same data");
		assertEquals(first, names(Harness.fresh(profile).load(data())), "another dataset with the same data");

		Harness reversed = Harness.fresh(profile);
		List<String> blocks = new ArrayList<>(Fixtures.quadBlocks(data()));
		Collections.reverse(blocks);
		assertEquals(first, names(reversed.insertBlocks(blocks)), "the blocks inserted in the opposite order");
		Harness oneByOne = Harness.fresh(profile);
		for (String block : blocks) {
			oneByOne.load(block);
		}
		assertEquals(first, names(oneByOne), "the blocks inserted one at a time in the opposite order");

		h.load(world(":g2", t(":a2 :w :changed")) + world(":g9", t(":unrelated :v :world")));
		assertEquals(first, names(h), "content added to the worlds and an unrelated world do not change the names");

		Harness cycle = Harness.fresh(profile).load(data());
		cycle.remove(world(":g1", t(":Bruno :believes :g2")));
		Set<String> without = names(cycle);
		assertTrue(first.containsAll(without) && without.size() < first.size(), "the names that remain are among the old ones: " + without);
		assertFalse(cycle.ask("ASK { GRAPH dec:counterparts { ?c dec:counterpartOf :g2 } }"), "no counterpart of g2 once g1 does not cite it");
		assertEquals(first, names(cycle.load(world(":g1", t(":Bruno :believes :g2")))), "reloaded, the same names come back");
	}

	/** The counterparts are not in the lists of the graphs: not in listGraphNodes, not in GRAPH with a free variable, not in a search over every graph. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IO" })
	void counterpartsAreNotListed(Profile profile) {
		Harness h = Harness.fresh(profile).load(data());
		DecDataset d = decDataset(h);
		assertFalse(names(h).isEmpty(), "there are counterparts");
		Set<String> listed = new TreeSet<>();
		for (Iterator<Node> it = d.listGraphNodes(); it.hasNext();) {
			listed.add("?g=" + it.next().getURI());
		}
		assertEquals(LISTED, listed, "listGraphNodes");
		assertEquals(LISTED, h.rows(LISTED_GRAPHS), "GRAPH ?g with a free variable");
		Set<Node> graphsOfTheSearch = new HashSet<>();
		for (Iterator<Quad> it = d.find(Node.ANY, Node.ANY, Node.ANY, Node.ANY); it.hasNext();) {
			graphsOfTheSearch.add(it.next().getGraph());
		}
		for (Iterator<Quad> it = d.findNG(Node.ANY, Node.ANY, Node.ANY, Node.ANY); it.hasNext();) {
			graphsOfTheSearch.add(it.next().getGraph());
		}
		graphsOfTheSearch.forEach(g -> assertFalse(g != null && g.isURI() && g.getURI().startsWith(COUNTERPART_NAMESPACE), "a counterpart in a search over every graph: " + g));
		assertTrue(graphsOfTheSearch.contains(NodeFactory.createURI("urn:example:g1")), "the search does find the worlds");
		assertFalse(h.ask("ASK { GRAPH ?g { ?s ?p ?o } FILTER (STRSTARTS(STR(?g), '" + COUNTERPART_NAMESPACE + "')) }"), "no counterpart among the graphs of a free variable");
	}

	/** A GRAPH with the name of a counterpart answers, whether the name is written or bound by another pattern; an unknown name of that form does not. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "I0", "IO" })
	void aBoundNameAnswers(Profile profile) {
		Harness h = Harness.fresh(profile).load(data());
		DecDataset d = decDataset(h);
		for (String row : names(h)) {
			String name = row.substring(row.indexOf("?c=") + 3, row.indexOf(' '));
			assertTrue(d.containsGraph(NodeFactory.createURI(name)), "containsGraph " + name);
			assertTrue(h.ask("ASK { GRAPH <" + name + "> { ?s ?p ?o } }"), "GRAPH with the written name " + name);
			assertTrue(h.ask("ASK { GRAPH dec:counterparts { <" + name + "> dec:counterpartOf ?g } . GRAPH ?c { ?s ?p ?o } FILTER (?c = <" + name + ">) }"), "GRAPH with a bound variable " + name);
			assertFalse(d.getGraph(NodeFactory.createURI(name)).isEmpty(), "getGraph " + name);
		}
		String unknown = COUNTERPART_NAMESPACE + "0123456789abcdef";
		assertFalse(d.containsGraph(NodeFactory.createURI(unknown)), "a name that no counterpart has");
		assertFalse(h.ask("ASK { GRAPH <" + unknown + "> { ?s ?p ?o } }"));
	}

	/**
	 * The types of the worlds are the most specific ones, and each is in the graph of the context it is relative to: the default graph
	 * has the types of the worlds of the reality, a graph has the types of the worlds it cites, with the name it uses for them (the name of the counterpart, or the graph
	 * itself); no class is above them, and a graph that a predicate cites only inside a world is a doxastic world of the reality.
	 */
	@EachReasoner
	void theTypesAreTheMostSpecificOnesAndAreInTheGraphOfTheContext(BaseReasoner reasoner) {
		Harness h = reasoner.fresh().load(data() + t(":Carla :knows :g3"));
		assertFalse(h.ask("ASK { ?w a dec:cognitiveWorld }"), "no class above the most specific type");
		assertFalse(h.ask("ASK { GRAPH ?g { ?w a dec:cognitiveWorld } }"));
		assertEquals(Set.of("?w=urn:example:g1 ?t=dec:doxasticWorld", "?w=urn:example:g3 ?t=dec:epistemicWorld", "?w=urn:example:g2 ?t=dec:doxasticWorld",
			"?w=urn:example:sh ?t=dec:doxasticWorld", "?w=urn:example:sh2 ?t=dec:doxasticWorld"),
			h.rows("SELECT ?w ?t WHERE { ?w a ?t FILTER (?t IN (dec:doxasticWorld, dec:epistemicWorld, dec:conjecturalWorld, dec:sharedWorld, dec:verbatimWorld)) }")
				.stream().map(row -> row.replace("http://w3id.org/conjectures/", "dec:")).collect(java.util.stream.Collectors.toSet()),
			"the worlds of the reality: g3 is epistemic there because Carla knows it, the others are doxastic (cited by Alice or only inside a world)");
		String g2InG1 = reached(h, "GRAPH :g1 { :Bruno :believes ?w }", "w", ":g2");
		assertTrue(h.ask("ASK { GRAPH :g1 { " + "<" + g2InG1.substring(1, g2InG1.length() - 1) + "> a dec:doxasticWorld } }"), "g2 in g1 is a doxastic world there, written in g1 with the name of its counterpart");
		assertTrue(h.ask("ASK { GRAPH :g1 { :sh a dec:sharedWorld } }"), "sh in g1 is shared there, and it is sh itself");
		assertFalse(h.askRoot(":sh a dec:sharedWorld"), "and not in the reality, which does not cite it");
		assertFalse(h.askRoot("dec:reality a dec:cognitiveWorld"));
		for (String row : names(h)) {
			String name = row.substring(row.indexOf("?c=") + 3, row.indexOf(' '));
			assertFalse(h.ask("ASK { <" + name + "> a ?t }"), "the type of a counterpart is in the graph of the world that cites it, not in the default graph: " + name);
		}
	}

	/** Every predicate of a cognitive kind is a dec:cognitivePredicate, with a base reasoner that has no RDFS as well; the others are not. */
	@EachReasoner
	void everyCognitivePredicateIsMarked(BaseReasoner reasoner) {
		Harness h = reasoner.fresh().load(data() + t(":thinks a dec:doxasticPredicate") + t(":Dino :thinks :g3"));
		assertEquals(Set.of("?p=urn:example:believes", "?p=urn:example:knows", "?p=urn:example:supposes", "?p=urn:example:quotes",
			"?p=urn:example:thinks"), h.rows("SELECT DISTINCT ?p WHERE { ?p a dec:cognitivePredicate }"));
		assertFalse(h.askRoot(":v a dec:cognitivePredicate"), "an ordinary predicate is not");
	}

	/** The same with a base reasoner that has no inference at all. */
	@Test
	void theVocabularyDoesNotNeedAnyInference() {
		Harness h = Harness.fresh(Profile.I0).load(data());
		assertEquals(4, h.rows("SELECT DISTINCT ?p WHERE { ?p a dec:cognitivePredicate }").size());
		assertTrue(h.askRoot(":g1 a dec:doxasticWorld"), "the types need no inference");
		assertFalse(h.askRoot(":believes a rdf:Property"), "no inference is at work");
	}

	/** Neither the counterparts nor the vocabulary are in the storage: it holds the declared data only. */
	@EachReasoner
	void nothingIsInTheStorage(BaseReasoner reasoner) {
		Harness h = reasoner.fresh().load(data());
		assertFalse(names(h).isEmpty(), "the answer has the counterparts");
		assertTrue(h.askRoot("?s a dec:doxasticWorld"));
		Set<String> objects = Set.of("http://w3id.org/conjectures/cognitiveWorld", "http://w3id.org/conjectures/cognitivePredicate");
		int quads = 0;
		for (Iterator<Quad> it = decDataset(h).getDatasetGraph().find(); it.hasNext(); quads++) {
			Quad q = it.next();
			String text = q.toString();
			assertFalse(text.contains(COUNTERPART_NAMESPACE), "a counterpart name in the storage: " + q);
			assertNotEquals("http://w3id.org/conjectures/counterpartOf", q.getPredicate().getURI(), "dec:counterpartOf in the storage: " + q);
			assertFalse(q.getObject().isURI() && objects.contains(q.getObject().getURI()), "the vocabulary in the storage: " + q);
		}
		assertTrue(quads > 0, "the storage is not empty");
		h.assertNoInternalIdentifiers();
	}

	/**
	 * One deletion and the data that must be equivalent to it.
	 *
	 * @param id the name of the case
	 * @param deletion what is done to the loaded data
	 * @param omitted the parts of the example that the remaining data lacks
	 */
	private record Deletion(String id, Consumer<Harness> deletion, String... omitted) {
		@Override
		public String toString() {
			return id;
		}
	}

	/**
	 * The deletions to compare with a dataset that never had what they delete.
	 *
	 * @return the arguments of the case: a deletion and a profile
	 */
	private static Stream<Arguments> deletions() {
		List<Deletion> all = List.of(
			new Deletion("the attribution of g2 in g1", h -> h.remove(world(":g1", t(":Bruno :believes :g2"))), "g1.bruno"),
			new Deletion("the attribution of g3 in g2", h -> h.remove(world(":g2", t(":Dora :believes :g3"))), "g2.dora"),
			new Deletion("the citation of the shared world in g1", h -> h.remove(world(":g1", t(":sh a dec:sharedWorld"))), "g1.shares"),
			new Deletion("the content of the shared world in g2", h -> h.remove(world(":sh2", t(":rule2 :v :shared2"))), "sh2.own"),
			new Deletion("Alice's attribution", h -> h.remove(t(":Alice :believes :g1")), "alice"),
			new Deletion("clear g3", h -> h.update("CLEAR GRAPH :g3"), "g3.own"),
			new Deletion("drop g2", h -> h.update("DROP GRAPH :g2"), "g2.dora", "g2.shares", "g2.own"));
		return all.stream().flatMap(d -> Stream.of(Profile.I0, Profile.IO).map(p -> Arguments.of(d, p)));
	}

	/**
	 * A DELETE WHERE that matches an attribution inside a world binds the name of the counterpart, so it asks to delete
	 * a statement that is not the declared one: the declared attribution stays. Found by E03-T008b, reported to the PM;
	 * enable it when the update resolves the counterpart name back to the graph name.
	 */
	@Test
	void deleteWhereOverTheAttributionsOfAWorldDeletesTheDeclaredOnes() {
		Harness deleted = Harness.fresh(Profile.I0).load(data());
		deleted.update("DELETE WHERE { GRAPH :g1 { ?a :believes ?w } }");
		assertEquals(picture(Harness.fresh(Profile.I0).load(data("g1.bruno"))), picture(deleted));
	}

	/** Deleting is the same as never having loaded: the names, the default graph and the content of every counterpart are those of a dataset loaded without it. */
	@ParameterizedTest(name = "{0} [{1}]")
	@MethodSource("deletions")
	void deletingIsLikeNeverHavingLoaded(Deletion deletion, Profile profile) {
		Harness deleted = Harness.fresh(profile).load(data());
		picture(deleted);
		deletion.deletion().accept(deleted);
		Harness never = Harness.fresh(profile).load(data(deletion.omitted()));
		assertEquals(picture(never), picture(deleted), deletion.id());
		Harness warm = Harness.fresh(profile).load(data());
		deletion.deletion().accept(warm);
		assertEquals(picture(never), picture(warm), deletion.id() + ", without a query between the load and the deletion");
	}
}
