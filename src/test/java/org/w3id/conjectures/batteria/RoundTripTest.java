/*
 * SPDX-License-Identifier: MIT
 * RoundTripTest.java - an answer read back and loaded again gives the same answer.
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Decision of the user: the same data always give the same names to the counterparts, and the answer that a client
 * reads (the default graph and the graphs that are published, as a dump) and loads again gives the same answer. What does not come
 * back, by the contract, is left out of the comparison: the version statements (they only exist in the answers; the one the second
 * answer adds is the same node and the same values, with another label), the labels of the blank nodes of the data (the parser
 * gives new ones at every load), and what the backend says of its own vocabulary (it depends on the size of the input). For the data that
 * have counterparts the name of a counterpart is not a graph, so it is not in the dump, and loaded again it is the name of an empty graph that
 * has counterparts of its own: the statements that name one are compared with the name replaced by the graph (or the form) it is a counterpart of,
 * so an attribution or a type that is lost or corrupted is a difference. Plain tests through SPARQL and the public
 * interface, one for each shape of data that has a form of its own in the answers.
 */
class RoundTripTest {
	private static final String CANE = ":x a :Cane";
	private static final String RULE = ":Cane rdfs:subClassOf :Animale";
	private static final Set<String> SELF_DESCRIBING = Set.of("rdf:type", "rdfs:subClassOf", "rdfs:subPropertyOf", "owl:sameAs", "owl:equivalentClass",
		"owl:equivalentProperty");

	/** The shapes of data: the name, the data, and whether the answers hold counterparts (and so names that do not come back). */
	static Stream<Object[]> data() {
		return Stream.of(
			new Object[] { "named worlds with inference", GOV + t(":Alice :believes :g") + t(":Bob :knows :k") + world(":g", t(CANE), t(RULE))
				+ world(":k", t(":y a :Cane")), false },
			new Object[] { "triple terms", GOV + t(":Alice :believes << " + CANE + " >>") + t(":Alice :believes << " + RULE + " >>"), false },
			new Object[] { "reification", GOV + t(":Alice :believes _:r") + t("_:r a rdf:Statement") + t("_:r rdf:subject :x")
				+ t("_:r rdf:predicate rdf:type") + t("_:r rdf:object :Cane") + t(RULE), false },
			new Object[] { "declarations in an epistemic world", GOV + t(":Alice :knows :W") + t(":Bob :trusts :V")
				+ world(":W", t(":trusts a dec:epistemicPredicate")) + world(":V", t(":v1 :a :b")), false },
			new Object[] { "a world cited by a reverse predicate", GOV + t(":wasBelievedBy a dec:doxasticReversePredicate") + t(":g :wasBelievedBy :Alice")
				+ world(":g", t(CANE), t(RULE)), false },
			new Object[] { "nested counterparts", GOV + t(":Alice :believes :W") + t(":Bruno :believes :V")
				+ world(":W", t(":Carla :believes << " + CANE + " >>"), t(":S a dec:sharedWorld")) + world(":V", t(":Carla :believes << " + CANE + " >>"))
				+ world(":S", t(RULE)), true },
			new Object[] { "reverse predicates with worlds without a name inside a world", GOV + t(":isBelievedBy a dec:doxasticReversePredicate")
				+ t(":Alice :knows :W") + world(":W", t("<< " + CANE + " >> :isBelievedBy :Carla"), t("<< " + RULE + " >> :isBelievedBy :Carla")), true },
			new Object[] { "a reification inside a world", GOV + t(":Alice :knows :W") + world(":W", t(":Carla :believes :r"), t(":r rdf:subject :x"),
				t(":r rdf:predicate rdf:type"), t(":r rdf:object :Cane")), true },
			new Object[] { "a circle of citations", GOV + t(":Alice :believes :A") + world(":A", t(":Bob :believes :B"), t(":a1 :p :v"))
				+ world(":B", t(":Alice :believes :A"), t(":b1 :p :v")), true });
	}

	/**
	 * What the backend says about its own vocabulary (the rule of {@code Evaluation}: a statement about a term of RDF, RDFS, OWL or XSD, a typing or
	 * a subsumption against them, a tautology). It depends on the size of the input, so it is not content: closing the closure again adds some.
	 */
	private static boolean isBackendNoise(String row) {
		String[] term = row.split(" ", 3);
		boolean standardSubject = Stream.of("rdf", "rdfs", "owl", "xsd").anyMatch(prefix -> term[0].startsWith(prefix));
		boolean standardObject = Stream.of("rdf:", "rdfs:", "owl:", "xsd:").anyMatch(prefix -> term[2].startsWith(prefix));
		return standardSubject || (SELF_DESCRIBING.contains(term[1]) && (standardObject || term[0].equals(term[2])));
	}

	/** A row with the labels of the blank nodes of the data replaced by one: the parser gives a new label at every load. */
	private static String unlabelled(String row) {
		return row.replaceAll("_:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", "_:data");
	}

	/** The prefix that the names of the counterparts have in the answers (see {@link Harness#COUNTERPART_NAMESPACE}). */
	private static final String COUNTERPART = "dec:counterpart/";

	/** What each counterpart is a counterpart of, as the graph of the counterparts says it: the name (shortened) and the form of origin. */
	private static Map<String, String> originsOf(Harness h) {
		Map<String, String> origins = new TreeMap<>();
		h.snapshot().getOrDefault("dec:counterparts", Set.of()).forEach(row -> {
			String[] term = row.split(" ", 3);
			if (term.length == 3 && term[0].startsWith(COUNTERPART) && term[1].equals("dec:counterpartOf")) {
				origins.merge(term[0], term[2], (a, b) -> a.compareTo(b) <= 0 ? a : b);
			}
		});
		return origins;
	}

	/** Marks around an origin that replaced the name of a counterpart; they only tell the filter below where a name was, and are removed before the comparison. */
	private static final String MARK_OPEN = "\u0001";
	private static final String MARK_CLOSE = "\u0002";

	/**
	 * A term with the name of a counterpart replaced by the graph (or the form) it is a counterpart of: the name does not come back by contract, what the
	 * statement says of the world does. After a reload the name that was a counterpart is the name of a graph that has counterparts of its own, so the origin
	 * is followed until it is not the name of a counterpart.
	 */
	private static String normalized(String term, Map<String, String> origins) {
		String origin = term;
		for (int depth = 0; origin.startsWith(COUNTERPART) && origins.containsKey(origin) && depth < 20; depth++) {
			origin = origins.get(origin);
		}
		return origin.startsWith(COUNTERPART) ? "counterpart(?)" : origin.equals(term) ? term : MARK_OPEN + origin + MARK_CLOSE;
	}

	/**
	 * Whether a statement of the reality is about a world cited from inside another world: an attribution (the vocabulary of the random datasets) or the type of a
	 * world, with the name of a counterpart. It is the one thing of the first answer that the reload adds: the epistemic world that holds the attribution
	 * gives it to the reality, and once the name of the counterpart is the name of a graph (the contract: it is not a graph in the dump) the reality reads it as
	 * the attribution of a world of its own. The statements of the other graphs, and every other statement of the reality, are compared.
	 */
	private static boolean attributionOfACounterpartInTheReality(String row) {
		// the origin of a world without a name is a triple term, which has spaces: the row is read by its shape, not split
		return row.contains(MARK_OPEN) && (row.matches(".* :(believes|knows|supposes|quotes|isBelievedBy|isKnownBy) .*")
			|| (row.matches(".* rdf:type dec:[a-z]+World") && !row.endsWith("dec:circularWorld")));
	}

	private static final Pattern ATTRIBUTION_OF_A_COUNTERPART = Pattern.compile("(\\S+) (:(?:believes|knows|supposes|quotes|isBelievedBy|isKnownBy)) (\u0001.*)");

	/** The identity classes of the reality of an answer: each term maps to the smallest term equal to it by {@code owl:sameAs} (a term alone is not a key). */
	private static Map<String, String> aliasesOf(Harness h) {
		Map<String, Set<String>> equal = new TreeMap<>();
		h.snapshot().getOrDefault("R", Set.of()).forEach(row -> {
			String[] term = row.split(" ", 3);
			if (term.length == 3 && term[1].equals("owl:sameAs") && !term[0].equals(term[2]) && !isBackendNoise(row) && !term[2].contains(" ")) {
				equal.computeIfAbsent(term[0], k -> new TreeSet<>(Set.of(k))).add(term[2]);
				equal.computeIfAbsent(term[2], k -> new TreeSet<>(Set.of(k))).add(term[0]);
			}
		});
		Map<String, String> smallest = new TreeMap<>();
		for (String start : equal.keySet()) {
			Set<String> seen = new TreeSet<>(Set.of(start));
			Set<String> todo = new TreeSet<>(Set.of(start));
			while (!todo.isEmpty()) {
				String next = todo.iterator().next();
				todo.remove(next);
				for (String other : equal.get(next)) {
					if (seen.add(other)) {
						todo.add(other);
					}
				}
			}
			smallest.put(start, seen.iterator().next());
		}
		return smallest;
	}

	/**
	 * Second rule of the comparison (the paradox already accepted in docs/stato.md, entry E04): an attribution whose object is a
	 * counterpart is compared up to the identity aliases of its subject (terms equal by {@code owl:sameAs} in the reality of the same dataset). Loaded again the
	 * name of the counterpart is a graph, and the identity between a world and an individual hands the attribution to both (seed 17: {@code :w3 owl:sameAs :i2}).
	 * An attribution to a world with a name, or whose subject is not an alias, is compared exactly.
	 */
	private static String withAliasedSubject(String row, Map<String, String> aliases) {
		Matcher attribution = ATTRIBUTION_OF_A_COUNTERPART.matcher(row);
		return attribution.matches() && aliases.containsKey(attribution.group(1))
			? aliases.get(attribution.group(1)) + " " + attribution.group(2) + " " + attribution.group(3) : row;
	}

	/** A name of a counterpart wherever it stands in a row, also inside a quoted triple or a triple term. */
	private static final Pattern COUNTERPART_NAME = Pattern.compile(Pattern.quote(COUNTERPART) + "[\\w.-]+");

	/** A row with every name of a counterpart normalized, in the subject, the object and inside the nested forms, so that a lost or corrupted attribution is a difference. */
	private static String withOrigins(String row, Map<String, String> origins) {
		return COUNTERPART_NAME.matcher(row).replaceAll(found -> Matcher.quoteReplacement(normalized(found.group(), origins)));
	}

	/**
	 * Rule of the comparison (from PM-7-294 "the counterparts do not exist outside the reasoner" and PM-7-389-1 "received as native"): the answer
	 * is compared up to the counterparts. {@code counterpart(:x)} is compared as {@code :x}, so the type and qualification rows of a counterpart are the
	 * rows of the world it stands for, merged with them (a set: no doubles); the graphs of the counterparts and {@code dec:counterparts} stay out. The reason:
	 * loaded again, the name of a counterpart is any graph with a name, and in seed 15 that
	 * closes a circle that the original data did not have; an occurrence that leads to a circle stays a counterpart. It follows from the
	 * rules, it is not a defect. Everything else (triples of individuals, types and qualifications of the named worlds, citations among named worlds, the
	 * diagnosis report) must be the same, exactly.
	 * <p>
	 * The statements of an answer by graph, without what does not come back; with {@code counterparts} the names of the counterparts become the graph they
	 * stand for.
	 *
	 * @param h the dataset whose answer is read
	 * @param counterparts whether the data have counterparts
	 * @param earlier the datasets this one was loaded from, whose counterparts the names of this one may refer to
	 */
	static Map<String, Set<String>> answer(Harness h, boolean counterparts, Harness... earlier) {
		Map<String, Set<String>> view = new TreeMap<>();
		Map<String, String> origins = new TreeMap<>();
		Map<String, String> aliases = counterparts ? aliasesOf(h) : Map.of();
		if (counterparts) {
			// a name that the answer loaded again takes from the first one is followed back through the answers it came from
			for (Harness before : earlier) {
				originsOf(before).forEach(origins::putIfAbsent);
			}
			origins.putAll(originsOf(h));
		}
		h.snapshot().forEach((graph, rows) -> {
			if (counterparts && graph.contains("counterpart")) {
				return;
			}
			Set<String> kept = new TreeSet<>();
			rows.stream().filter(row -> !row.contains("dec:buildTime") && !row.contains("dec:buildVersion") && !isBackendNoise(row))
				.map(RoundTripTest::unlabelled).map(row -> withOrigins(row, origins))
				.filter(row -> !(counterparts && graph.equals("R") && attributionOfACounterpartInTheReality(row)))
				.map(row -> withAliasedSubject(row, aliases)).map(row -> row.replace(MARK_OPEN, "").replace(MARK_CLOSE, "")).forEach(kept::add);
			view.put(graph, kept);
		});
		return view;
	}

	/** What differs between two answers, by graph: the statements only in the first (-) and only in the second (+); empty when they are the same. */
	static Set<String> differences(Map<String, Set<String>> first, Map<String, Set<String>> second) {
		Set<String> diff = new TreeSet<>();
		Set<String> graphs = new TreeSet<>(first.keySet());
		graphs.addAll(second.keySet());
		for (String graph : graphs) {
			Set<String> a = first.getOrDefault(graph, Set.of());
			Set<String> b = second.getOrDefault(graph, Set.of());
			a.stream().filter(row -> !b.contains(row)).forEach(row -> diff.add("- " + graph + " | " + row));
			b.stream().filter(row -> !a.contains(row)).forEach(row -> diff.add("+ " + graph + " | " + row));
		}
		return diff;
	}

	/** The answer read back from a dataset and loaded in an empty one. */
	private static Harness reloaded(Harness h) {
		return Harness.fresh(Profile.IR).insertBlocks(Fixtures.blocksOf(h.dataset()));
	}

	/** The names of the counterparts of an answer, as the default graph gives them. */
	private static Set<String> counterpartNames(Harness h) {
		return h.rows("SELECT DISTINCT ?c ?form WHERE { GRAPH dec:counterparts { ?c dec:counterpartOf ?form } }");
	}

	/** The same data give the same names and the same answer, whatever the order of loading and however many times they are evaluated. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("data")
	void theSameDataGiveTheSameAnswer(String name, String trig, boolean counterparts) {
		Harness first = Harness.fresh(Profile.IR).load(trig);
		Map<String, Set<String>> expected = answer(first, false);
		assertEquals(Set.of(), differences(expected, answer(first, false)), "the same dataset evaluated again");
		assertEquals(Set.of(), differences(expected, answer(Harness.fresh(Profile.IR).load(trig), false)), "the same data in another dataset");
		assertEquals(counterpartNames(first), counterpartNames(Harness.fresh(Profile.IR).load(trig)));
		assertEquals(counterparts, !counterpartNames(first).isEmpty(), name);
	}

	/** The answer read back and loaded in an empty dataset gives the answer again, and that one gives it again: the round trip is a fixed point. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("data")
	void theAnswerLoadedAgainGivesTheSameAnswer(String name, String trig, boolean counterparts) {
		Harness original = Harness.fresh(Profile.IR).load(trig);
		Map<String, Set<String>> expected = answer(original, counterparts);
		assertFalse(expected.isEmpty());
		Harness again = reloaded(original);
		assertEquals(Set.of(), differences(expected, answer(again, counterparts, original)), name);
		assertEquals(Set.of(), differences(expected, answer(reloaded(again), counterparts, again, original)), name + ", a third time");
	}

	/** The names of the counterparts are not graphs: a dump of the published graphs holds none of them. */
	@Test
	void theCounterpartNamesAreNotGraphsOfTheDump() {
		Harness h = Harness.fresh(Profile.IR).load(GOV + t(":Alice :believes :W") + world(":W", t(":Carla :believes << " + CANE + " >>")));
		assertFalse(counterpartNames(h).isEmpty());
		assertFalse(h.snapshot().keySet().stream().anyMatch(graph -> graph.contains("counterpart") && !graph.equals("dec:counterparts")),
			"the reserved graph of the counterparts is the only one, and it is in no list");
		assertEquals(Set.of("?g=urn:example:W"), h.rows("SELECT DISTINCT ?g WHERE { GRAPH ?g { ?s ?p ?o } }"));
	}

	/** A world that no one cites is published as a graph of its own with what it declares, and it does not infer (it is verbatim). */
	@Test
	void anUncitedGraphIsPublishedWithItsContent() {
		Harness h = Harness.fresh(Profile.IR).load(world(":lone", t(CANE), t(RULE)));
		assertTrue(h.snapshot().get(":lone").contains(":x rdf:type :Cane"));
		assertFalse(h.snapshot().get(":lone").contains(":x rdf:type :Animale"));
	}

	/**
	 * The principle of the user (2026-11-27): the attributions are not ordered in time, so what the reality holds at the fixed point counts
	 * as written, received ones included. The epistemic world W holds {@code :Dora :knows :K}: the reality receives that statement and reads
	 * it as one of its own, so {@code :K} is an epistemic world in the first answer (it was only after the reload before). The answer loaded
	 * again is the first answer, the names of the counterparts aside, and so is the one loaded again after it.
	 */
	@Test
	void aReceivedAttributionIsReadInTheRealityAndSurvivesTheRoundTrip() {
		Harness original = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + world(":W", t(":Dora :knows :K")) + world(":K", t(RULE)));
		assertTrue(original.inRoot(":Dora :knows :K"), "the reality receives the attribution of its epistemic world");
		assertTrue(original.askRoot(":K a dec:epistemicWorld"), "and reads it as written: K is a world of the reality");
		Harness again = reloaded(original);
		assertTrue(again.askRoot(":K a dec:epistemicWorld"));
		assertEquals(Set.of(), differences(answer(original, true), answer(again, true, original)), "the same answer");
		assertEquals(Set.of(), differences(answer(original, true), answer(reloaded(again), true, again, original)), "and a third time");
	}

	/** What the reality received is read the same way whether the attribution is written there, received from a world, or received through a chain of worlds. */
	@Test
	void aReceivedAttributionIsTheSameAsAWrittenOne() {
		Harness received = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + world(":W", t(":Dora :knows :K")) + world(":K", t(CANE), t(RULE)));
		Harness written = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + t(":Dora :knows :K") + world(":W", t(":Dora :knows :K")) + world(":K", t(CANE), t(RULE)));
		assertEquals(Set.of(), differences(answer(written, true), answer(received, true)));
		Harness chain = Harness.fresh(Profile.IR).load(GOV + t(":Alice :knows :W") + world(":W", t(":Dora :knows :V")) + world(":V", t(":Eve :knows :K"))
			+ world(":K", t(CANE), t(RULE)));
		assertTrue(chain.askRoot(":V a dec:epistemicWorld"));
		assertTrue(chain.askRoot(":K a dec:epistemicWorld"), "a chain of worlds that cite each other: the reality reads the attributions of all of them");
		assertTrue(chain.askRoot(":x a :Animale"), "K is epistemic in the reality, so it infers there and gives its content");
	}

	/**
	 * A world found by inference, with the same rules on both sides, gives the same answer when the answer is loaded again: the
	 * derived citation is in the answer, and written it makes the same world that the inference had found.
	 */
	@Test
	void aDiscoveredWorldSurvivesTheRoundTrip() {
		String rules = "[promote: (?x <urn:example:p> <urn:example:v>) -> (<urn:example:Zed> <urn:example:knows> <urn:example:Gnew>)]";
		Harness original = withRules(rules).load(GOV + t(":item :p :v") + world(":Gnew", t(":g1 :a :b")));
		assertTrue(original.askRoot(":Gnew a dec:epistemicWorld"));
		Harness again = withRules(rules).insertBlocks(Fixtures.blocksOf(original.dataset()));
		assertEquals(Set.of(), differences(answer(original, false), answer(again, false)));
		assertTrue(again.askRoot(":Gnew a dec:epistemicWorld"));
	}

	/** The same answer is given by the data loaded again with no rules at all: what the inference found is written in the answer. */
	@Test
	void aDiscoveredWorldIsInTheAnswerWhoseReloadNeedsNoRules() {
		String rules = "[promote: (?x <urn:example:p> <urn:example:v>) -> (<urn:example:Zed> <urn:example:knows> <urn:example:Gnew>)]";
		Harness original = withRules(rules).load(GOV + t(":item :p :v") + world(":Gnew", t(":g1 :a :b")));
		Harness plain = Harness.fresh(Profile.IR).insertBlocks(Fixtures.blocksOf(original.dataset()));
		assertTrue(plain.askRoot(":Gnew a dec:epistemicWorld"));
		assertTrue(plain.inRoot(":g1 :a :b"));
	}

	private static Harness withRules(String rules) {
		org.apache.jena.reasoner.rulesys.GenericRuleReasoner reasoner = new org.apache.jena.reasoner.rulesys.GenericRuleReasoner(
			org.apache.jena.reasoner.rulesys.Rule.parseRules(rules));
		reasoner.setMode(org.apache.jena.reasoner.rulesys.GenericRuleReasoner.FORWARD_RETE);
		return Harness.withReasoner(Profile.IR, reasoner, "round trip rules");
	}
}
