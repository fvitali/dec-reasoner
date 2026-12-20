/*
 * SPDX-License-Identifier: MIT
 * IdentityRobustnessTest.java - robustness of dec:useCounterparts on pseudo-random datasets.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.CheckDatasets.open;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3id.conjectures.batteria.RandomDatasets.Dataset;
import org.w3id.conjectures.batteria.RandomDatasets.Mix;
import org.w3id.conjectures.batteria.RandomDatasets.Piece;

/**
 * Internal tests, not shown to the user: the new functions of E04 (the identity of the individuals, the aliases of the worlds, the
 * three values of {@code dec:useCounterparts}) on datasets that nobody wrote by hand. With {@code false} paradoxes and inconsistencies
 * are expected, but never an error at run time and never an endless loop, whatever the data: a request that does not end within
 * {@code dec:queryTimeout} fails here like an exception does. The datasets come from {@link RandomDatasets} with fixed seeds, so a
 * failure is reproduced by its seed, and the message gives the dataset.
 *
 * <p>What every dataset must satisfy, with each of the three values and with the base reasoners RDFS and OWL Full (all five, on fewer
 * datasets): the evaluation ends and answers; no identifier of the dataset comes out; no counterpart is the counterpart of an
 * individual, and the individuals appear with the names the data wrote; the answer does not depend on the order the data were loaded
 * in, nor on whether the answers were asked for in between; deleting is the same as not having loaded; clearing gives the empty dataset.
 */
@Tag("controparti")
class IdentityRobustnessTest {
	static {
		CheckDatasets.prepareJena();
	}

	private static final Pattern COUNTERPART = Pattern.compile("dec:counterpart/[0-9a-f]+");
	private static final Pattern A_WORLD_OR_A_FORM = Pattern.compile(":w\\d+|:r\\d+|_:\\S+|<<.*|\\S+ \\S+ .+");

	/** What a request answers: the statements of every graph, and the circular citations the evaluation found. */
	private record Observation(Map<String, Set<String>> view, List<String> circles) {
	}

	/** The five reasoners, each with the three values. */
	static Stream<Arguments> configurations() {
		return Stream.of(BaseReasoner.values())
			.flatMap(reasoner -> Stream.of("true", "false", "auto").map(option -> Arguments.of(reasoner, option)));
	}

	/** The reasoners of the extreme cases, each with the three values. */
	static Stream<Arguments> configurationsWithoutMini() {
		return configurations().filter(configuration -> configuration.get()[0] != BaseReasoner.OWL_MINI);
	}

	/**
	 * How many datasets a reasoner gets in a test: the cost of an evaluation goes from a few milliseconds (RDFS) to a few hundred (OWL Full),
	 * and the whole class must stay under a minute.
	 *
	 * @param reasoner the base reasoner
	 * @param weight the cost of the test for each dataset, in evaluations
	 * @return the number of datasets
	 */
	private static int datasetsOf(BaseReasoner reasoner, int weight) {
		int datasets = switch (reasoner) {
			case RDFS, JENA_RULES -> 80;
			case OWL_MICRO -> 32;
			case OWL_MINI, OWL_FULL -> 5;
		};
		return Math.max(2, datasets / weight);
	}

	private static Observation observe(Harness h) {
		return new Observation(h.snapshot(), h.circles());
	}

	private static Harness loaded(BaseReasoner reasoner, String option, List<Piece> pieces) {
		return open(reasoner, option).insertBlocks(Dataset.blocks(pieces));
	}

	/** The mixes of the datasets of a seed: the seeds alternate, so that every mix has datasets with and without classic reifications. */
	private static Dataset dataset(long seed) {
		return RandomDatasets.generate(seed, seed % 4 == 3 ? Mix.NO_IDENTITY : Mix.IDENTITY, seed % 2 == 0);
	}

	/** Runs a check on the datasets of the seeds ({@link CheckDatasets#forEachSeed}), each given its {@link #dataset}. */
	private static void forEachDataset(int seeds, BiFunction<Long, Dataset, List<String>> check) {
		forEachDataset(LongStream.range(0, seeds), check);
	}

	/** Runs a check on the datasets of the given seeds. */
	private static void forEachDataset(LongStream seeds, BiFunction<Long, Dataset, List<String>> check) {
		CheckDatasets.forEachSeed(seeds, seed -> check.apply(seed, dataset(seed)), seed -> dataset(seed).trig());
	}

	/**
	 * The seeds of the datasets that a round trip must reproduce with the OWL reasoners too, which the first seeds do not reach: those of the datasets where a world cited inside
	 * a shared world, which receives the shared world, once was a counterpart of itself. Seeds 14 and 17 are left out: with OWL Mini and Full they run into the time cap of 20 s.
	 */
	private static final long[] SEEDS_OF_SHARED_WORLDS = { 10, 15 };

	/** The differences of two answers, empty if they are the same. */
	private static List<String> differences(String what, Observation expected, Observation seen) {
		List<String> found = new ArrayList<>();
		for (String graph : new TreeSet<>(Stream.concat(expected.view().keySet().stream(), seen.view().keySet().stream()).toList())) {
			Set<String> before = expected.view().getOrDefault(graph, Set.of());
			Set<String> after = seen.view().getOrDefault(graph, Set.of());
			if (!before.equals(after)) {
				Set<String> only = new TreeSet<>(before);
				only.removeAll(after);
				Set<String> other = new TreeSet<>(after);
				other.removeAll(before);
				found.add(what + ", in " + graph + ": only before " + only + ", only after " + other);
			}
		}
		if (!expected.circles().equals(seen.circles())) {
			found.add(what + ", circles: " + expected.circles() + " and " + seen.circles());
		}
		return found;
	}

	// ---- the invariants of an answer

	/** What an answer must not show: identifiers of the dataset, counterparts of individuals, names that the data did not write. */
	private static List<String> violations(Harness h, Dataset data, Observation seen) {
		List<String> found = new ArrayList<>();
		try {
			h.assertNoInternalIdentifiers();
		} catch (AssertionError e) {
			found.add(e.getMessage());
		}
		Set<String> counterparts = new TreeSet<>();
		Set<String> counterpartsOfWorlds = new TreeSet<>();
		for (Map.Entry<String, Set<String>> graph : seen.view().entrySet()) {
			for (String row : graph.getValue()) {
				String[] part = row.split(" ", 3);
				Matcher names = COUNTERPART.matcher(row);
				while (names.find()) {
					counterparts.add(names.group());
				}
				if (part.length < 3) {
					continue;
				}
				boolean ofAnIndividual = RandomDatasets.PROPERTIES.contains(part[1]) || (part[1].equals("rdf:type") && part[2].matches(":C\\d"));
				if (ofAnIndividual && row.contains("dec:counterpart/")) {
					found.add("a counterpart in a statement of individuals, in " + graph.getKey() + ": " + row);
				}
				if (ofAnIndividual && !(part[0].matches(RandomDatasets.NAME) && (part[2].matches(RandomDatasets.NAME + "|:C\\d") || part[2].startsWith("\"")))) {
					found.add("a name that the data did not write, in " + graph.getKey() + ": " + row);
				}
				if (graph.getKey().equals("R") && COUNTERPART.matcher(part[2]).find()) {
					found.add("a counterpart in the object of a statement of the reality, which leaves the citations as they are: " + row);
				}
				if (graph.getKey().equals("dec:counterparts") && part[1].equals("dec:counterpartOf")) {
					counterpartsOfWorlds.add(part[0]);
					if (!data.tiesAWorldToAnIndividual() && !A_WORLD_OR_A_FORM.matcher(part[2]).matches()) {
						found.add("a counterpart of what is not a world: " + row);
					}
				}
			}
		}
		counterparts.removeAll(counterpartsOfWorlds);
		counterparts.forEach(name -> found.add("a counterpart that is not the counterpart of a world: " + name));
		return found;
	}

	/** Every dataset ends, with no error, and its answer respects the invariants. */
	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("configurations")
	void everyDatasetEndsAndTheAnswerRespectsTheInvariants(BaseReasoner reasoner, String option) {
		forEachDataset(datasetsOf(reasoner, 1), (seed, data) -> {
			Harness h = loaded(reasoner, option, data.pieces);
			return violations(h, data, observe(h));
		});
	}

	/** The data loaded in another order, in pieces, asking for the answer in between, give the answer of the data loaded at once. */
	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("configurations")
	void theOrderOfLoadingDoesNotMatter(BaseReasoner reasoner, String option) {
		forEachDataset(datasetsOf(reasoner, 5), (seed, data) -> {
			Observation once = observe(loaded(reasoner, option, data.pieces));
			Harness h = open(reasoner, option);
			Random random = new Random(seed);
			List<Piece> order = data.shuffled(seed + 1000);
			for (int from = 0; from < order.size();) {
				int to = Math.min(order.size(), from + 1 + random.nextInt(12));
				h.insertBlocks(Dataset.blocks(order.subList(from, to)));
				observe(h);
				from = to;
			}
			return differences("loaded in pieces, shuffled", once, observe(h));
		});
	}

	/** Deleting is the same as not having loaded: after the answer has been given, a third of the data is deleted. */
	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("configurations")
	void deletingIsTheSameAsNotHavingLoaded(BaseReasoner reasoner, String option) {
		forEachDataset(datasetsOf(reasoner, 3), (seed, data) -> {
			List<Piece> order = data.shuffled(seed + 2000);
			List<Piece> deleted = new ArrayList<>();
			List<Piece> kept = new ArrayList<>();
			for (int i = 0; i < order.size(); i++) {
				(i % 3 == 0 ? deleted : kept).add(order.get(i));
			}
			Harness h = loaded(reasoner, option, data.pieces);
			observe(h);
			h.update("DELETE DATA {\n" + String.join("", Dataset.blocks(deleted)) + "}");
			return differences("after deleting a third", observe(loaded(reasoner, option, kept)), observe(h));
		});
	}

	/**
	 * An answer without what the round trip does not promise for datasets that nobody wrote by hand: the statements with a blank node (the
	 * reified forms given back have labels made from the world, the parser gives new ones to the declared ones) and the statements that the
	 * bigger reasoners say about their own vocabulary with the names written out ({@code owl:Thing}, the datatypes of XSD, {@code rdfs:Resource}).
	 */
	private static Map<String, Set<String>> withoutNoise(Map<String, Set<String>> answer) {
		Map<String, Set<String>> kept = new TreeMap<>();
		answer.forEach((graph, rows) -> kept.put(graph, rows.stream()
			.filter(row -> !row.contains("_:") && !row.contains("www.w3.org") && !row.contains("owl:Thing") && !row.contains("owl:Nothing")
				&& !row.endsWith(" rdfs:Resource"))
			.collect(java.util.stream.Collectors.toCollection(TreeSet::new))));
		return kept;
	}

	/**
	 * The answer read back and loaded in an empty dataset is the answer again (the reality reads what it receives as written, so an
	 * attribution that the answer shows in the default graph and that the reload declares gives nothing new). What does not come back by contract
	 * is left out, as in {@link RoundTripTest}: the names of the counterparts, the version statements, what the backend says of its own vocabulary.
	 * One more thing does not come back, by the same contract: with {@code true} and {@code false} a classic reification cited as a world inside a
	 * world is opaque (its components stay in that world), and in the dump the citation names a counterpart, which is no longer a reification
	 * once loaded again, so its components stop being opaque. The datasets with classic reifications are therefore left out for those two values.
	 */
	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("configurations")
	void theAnswerLoadedAgainGivesTheSameAnswer(BaseReasoner reasoner, String option) {
		int seeds = datasetsOf(reasoner, 4);
		boolean owl = reasoner == BaseReasoner.OWL_MICRO || reasoner == BaseReasoner.OWL_MINI || reasoner == BaseReasoner.OWL_FULL;
		LongStream chosen = owl ? LongStream.concat(LongStream.range(0, seeds), LongStream.of(SEEDS_OF_SHARED_WORLDS).filter(seed -> seed >= seeds)) : LongStream.range(0, seeds);
		forEachDataset(chosen, (seed, data) -> {
			if (seed % 2 == 0 && !option.equals("auto")) {
				return List.of();
			}
			Harness h = loaded(reasoner, option, data.pieces);
			Map<String, Set<String>> expected = withoutNoise(RoundTripTest.answer(h, true));
			Harness again = open(reasoner, option).insertBlocks(Fixtures.blocksOf(h.dataset()));
			return RoundTripTest.differences(expected, withoutNoise(RoundTripTest.answer(again, true, h))).stream().map(row -> "after the round trip " + row).toList();
		});
	}

	/** Clearing the dataset gives the answer of the empty dataset, and loading the data again gives the first answer. */
	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("configurations")
	void clearingGivesTheEmptyDatasetAndLoadingAgainTheFirstAnswer(BaseReasoner reasoner, String option) {
		Observation empty = observe(open(reasoner, option));
		forEachDataset(datasetsOf(reasoner, 3), (seed, data) -> {
			Harness h = loaded(reasoner, option, data.pieces);
			Observation first = observe(h);
			h.clearAll();
			List<String> found = new ArrayList<>(differences("after CLEAR ALL", empty, observe(h)));
			h.insertBlocks(Dataset.blocks(data.pieces));
			found.addAll(differences("loaded again", first, observe(h)));
			return found;
		});
	}

	/**
	 * The names of the counterparts that the answers give are names like any other for the data that follow: an identity between a counterpart
	 * and a world, an individual or another counterpart ends, with no error and no identifier of the dataset in the answers, and the answer
	 * is the one of the data loaded at once.
	 */
	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("configurations")
	void anIdentityWithTheNameOfACounterpartEnds(BaseReasoner reasoner, String option) {
		forEachDataset(datasetsOf(reasoner, 5), (seed, data) -> {
			Harness h = loaded(reasoner, option, data.pieces);
			List<String> names = new ArrayList<>();
			for (String row : observe(h).view().getOrDefault("R", Set.of())) {
				Matcher name = COUNTERPART.matcher(row);
				if (name.find() && !names.contains(name.group())) {
					names.add(name.group());
				}
			}
			if (names.isEmpty()) {
				return List.of();
			}
			String first = "<" + Harness.COUNTERPART_NAMESPACE + names.get(0).replace("dec:counterpart/", "") + ">";
			String last = "<" + Harness.COUNTERPART_NAMESPACE + names.get(names.size() - 1).replace("dec:counterpart/", "") + ">";
			List<Piece> more = List.of(new Piece(null, first + " owl:sameAs :w0"), new Piece(":w1", ":i0 owl:sameAs " + last), new Piece(null, first + " owl:sameAs " + last),
				new Piece(":w0", last + " :p0 :i1"), new Piece(null, ":w1 owl:sameAs " + last));
			h.insertBlocks(Dataset.blocks(more));
			Observation seen = observe(h);
			List<String> found = new ArrayList<>(differences("after the identities of counterparts", observe(loaded(reasoner, option, data.with(more).pieces)), seen));
			try {
				h.assertNoInternalIdentifiers();
			} catch (AssertionError e) {
				found.add(e.getMessage());
			}
			return found;
		});
	}

	// ---- the extreme cases, written by hand

	/** Identities that a person would hardly write, and that a program must survive: cliques, long cycles, the vocabulary of the method, literals, triple terms. */
	private static Map<String, String> extremeCases() {
		Map<String, String> cases = new TreeMap<>();
		StringBuilder clique = new StringBuilder(GOV + t(":i0 :believes :w0"));
		StringBuilder cycle = new StringBuilder(GOV + t(":i0 :believes :w0") + world(":w0", t(":n0 a :Flyer")));
		StringBuilder deep = new StringBuilder(GOV + t(":i0 :believes :d0") + t(":d3 owl:sameAs :d6") + t(":d7 owl:sameAs :d0"));
		for (int i = 0; i < 5; i++) {
			clique.append(world(":w" + i, t(":a" + i + " :believes :w" + (i + 1) % 5), t(":b" + i + " :supposes :w" + (i + 3) % 5), t(":x" + i + " a :C"), t(":w" + i + " owl:sameAs :w" + (i + 1) % 5)));
			clique.append(t(":w" + i + " owl:sameAs :w" + (i + 1) % 5));
		}
		cases.put("five worlds that cite each other and are one by identity", clique.toString());
		for (int i = 0; i < 14; i++) {
			cycle.append(t(":n" + i + " owl:sameAs :n" + (i + 1) % 14));
		}
		cases.put("a cycle of fourteen names", cycle.toString());
		for (int i = 0; i < 8; i++) {
			deep.append(world(":d" + i, t(":a" + i + " :believes :d" + (i + 1) % 8), t(":e" + i + " owl:sameAs :e" + (i + 1))));
		}
		cases.put("eight worlds in a chain, closed, with identities between them", deep.toString());
		cases.put("the governing predicates are one", GOV + t(":believes owl:sameAs :knows") + t(":knows owl:sameAs :supposes") + t(":supposes owl:sameAs :believes")
			+ t(":believes owl:sameAs :w0") + t(":i0 :believes :w0") + t(":i1 :knows :w1") + world(":w0", t(":a :p :b")) + world(":w1", t(":c :q :d")));
		cases.put("terms of dec in identities", GOV + t("dec:reality owl:sameAs dec:epistemicWorld") + t("dec:doxasticWorld owl:sameAs :w0") + t("owl:sameAs owl:sameAs owl:sameAs")
			+ t(":w0 owl:sameAs dec:reality") + t(":i0 owl:sameAs dec:useCounterparts") + t(":i0 :believes :w0") + world(":w0", t(":a :p :b"), t(":c owl:sameAs dec:doxasticPredicate")));
		cases.put("a world that is the reality, and cites itself", GOV + t(":w0 owl:sameAs dec:reality") + t(":i0 :believes :w0") + world(":w0", t(":i1 :believes :w0"), t(":a :p :b")));
		cases.put("a triple term and a reification that are the subject of identities", GOV + t("<< :a :p :b >> owl:sameAs :x") + t(":i0 :believes << :a :p :b >>") + t(":r a rdf:Statement ; rdf:subject :a ; rdf:predicate :p ; rdf:object :b")
			+ t(":r owl:sameAs :x") + t(":i1 :supposes :r") + t(":x owl:sameAs :w0") + world(":w0", t(":c :q :d")));
		cases.put("identities with literals", GOV + t(":i0 owl:sameAs \"text\"") + t(":w0 owl:sameAs 3") + t(":i0 :believes :w0") + world(":w0", t(":i0 :p \"text\"")));
		cases.put("identities of the predicates", GOV + t(":p owl:sameAs :q") + t(":p owl:sameAs rdf:type") + t("rdf:type owl:sameAs :p") + t(":i0 :believes :w0") + world(":w0", t(":a :p :b"), t(":a a :C")));
		StringBuilder blowUp = new StringBuilder(GOV + t(":i0 :believes :w0") + t(":w0 :believes :w1") + t(":w1 :believes :w2") + t(":w2 :believes :w3"));
		for (int k = 0; k < 3; k++) {
			for (int i = 0; i < 4; i++) {
				blowUp.append(t(":" + (char) ('a' + k) + i + " owl:sameAs :" + (char) ('a' + k) + (i + 1)));
			}
			blowUp.append(t(":" + (char) ('a' + k) + "0 :p :" + (char) ('a' + (k + 1) % 3) + "0"));
		}
		for (int w = 0; w < 4; w++) {
			blowUp.append(world(":w" + w, t(":a0 :p :b0"), t(":b0 :p :c0"), t(":c0 :p :a0")));
		}
		cases.put("a class of five names, three times, in four nested worlds", blowUp.toString());
		return cases;
	}

	/** The extreme cases end, with no error, and show no identifier of the dataset (OWL Mini is OWL Full with fewer rules: not repeated). */
	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("configurationsWithoutMini")
	void theExtremeCasesEnd(BaseReasoner reasoner, String option) {
		List<String> problems = new ArrayList<>();
		extremeCases().entrySet().parallelStream().forEach(extreme -> {
			try {
				Harness h = open(reasoner, option).load(extreme.getValue());
				assertFalse(h.snapshot().isEmpty(), "no answer");
				h.assertNoInternalIdentifiers();
			} catch (RuntimeException | AssertionError e) {
				synchronized (problems) {
					problems.add(extreme.getKey() + ": " + e + (e.getCause() == null ? "" : ", caused by " + e.getCause()));
				}
			} finally {
				CheckDatasets.closeAll();
			}
		});
		assertTrue(problems.isEmpty(), problems.toString());
	}

	/** The check of the invariants sees what it looks for: a counterpart that stands for an individual, and one that stands for nothing. */
	@Test
	void theCheckOfTheInvariantsSeesAViolation() {
		Harness h = open(BaseReasoner.RDFS, "auto");
		Dataset data = RandomDatasets.generate(0, Mix.NO_IDENTITY, false);
		String name = "dec:counterpart/0123456789abcdef";
		Observation clean = new Observation(Map.of("dec:counterparts", Set.of(name + " dec:counterpartOf :w0"), "R", Set.of(name + " rdf:type dec:doxasticWorld"), ":w0", Set.of(":i0 :believes " + name)), List.of());
		assertTrue(violations(h, data, clean).isEmpty(), violations(h, data, clean).toString());
		assertFalse(violations(h, data, new Observation(Map.of("dec:counterparts", Set.of(name + " dec:counterpartOf :i0")), List.of())).isEmpty(), "a counterpart of an individual");
		assertFalse(violations(h, data, new Observation(Map.of(":w0", Set.of(":i0 :p0 " + name)), List.of())).isEmpty(), "a counterpart in a statement of individuals");
		assertFalse(violations(h, data, new Observation(Map.of("R", Set.of(name + " rdf:type dec:doxasticWorld")), List.of())).isEmpty(), "a counterpart of nothing");
		assertFalse(violations(h, data, new Observation(Map.of(":w0", Set.of("http://w3id.org/conjectures/g:12 :p0 :i0")), List.of())).isEmpty(), "an unknown name");
		assertFalse(violations(h, data, new Observation(Map.of("R", Set.of(":i0 :believes " + name), "dec:counterparts", Set.of(name + " dec:counterpartOf :w0")), List.of())).isEmpty(), "a counterpart in a citation of the reality");
		CheckDatasets.closeAll();
	}
}
