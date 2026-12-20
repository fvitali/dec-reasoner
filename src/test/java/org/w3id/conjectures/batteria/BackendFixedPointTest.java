/*
 * SPDX-License-Identifier: MIT
 * BackendFixedPointTest.java - the answer holds the final consequences of the backend, whatever the profile, and loaded again gives the same answer.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.io.StringReader;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Statement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * One run of OWL Mini and Full does not chain the sub-classes of classes that are not typed yet, and one run of OWL Micro does not chain every equivalence: the
 * backend is run again on its own result until a run adds nothing (decision of the user, 2026-12-05: the answer is always what follows after all the
 * permeations and all the inferences, there is no first and second answer). The data are a chain of sub-classes and a chain of sub-properties, with the
 * property used in the data, and the classes not typed, as a client writes them; they are in the reality and in a world, for every profile. The answer holds the
 * final consequences, and the answer loaded again as data is the same answer.
 *
 * <p>The repetition is only for the data that call dec (decision of the user, 2026-12-05, PM-7-401-1: the transparency of the reasoner when it is not involved
 * is more important than the formal correctness). The data in the reality have an inert dec statement, the declaration of a shared world; the data in a world
 * have the governing predicates. The same data in the reality without a dec statement ({@link Place#PLAIN}) are answered as Jena does with one run, as Fuseki does
 * ({@link PlainJenaDifferentialTest}).
 */
class BackendFixedPointTest {
	static {
		CheckDatasets.prepareJena();
	}

	/** The test is about the fixed point of the backend, which is the option {@code dec.opt.fixedPoint} and not the default: it is switched on for the class. */
	@BeforeAll
	static void fixedPointOn() {
		System.setProperty("dec.opt.fixedPoint", "true");
	}

	@AfterAll
	static void fixedPointOff() {
		System.clearProperty("dec.opt.fixedPoint");
	}

	/** Where the data are written. */
	enum Place {
		/** The default graph, with an inert dec statement (the declaration of a shared world), so that dec is called. */
		REALITY,
		/** The default graph, without any dec statement: the backend runs once, as in Jena. */
		PLAIN,
		/** A world cited by an attribution of the reality. */
		WORLD
	}

	/** A chain: the data and the consequences that the answer must hold. */
	private record Chain(String name, String[] data, String[] consequences) {
		@Override
		public String toString() {
			return name;
		}
	}

	private static final Chain SUBCLASSES = new Chain("sub-classes", new String[] { ":Cane rdfs:subClassOf :Mammifero", ":Mammifero rdfs:subClassOf :Animale",
		":Animale rdfs:subClassOf :Vivente", ":x a :Cane" }, new String[] { ":Cane rdfs:subClassOf :Animale", ":Cane rdfs:subClassOf :Vivente",
		":Mammifero rdfs:subClassOf :Vivente", ":x rdf:type :Mammifero", ":x rdf:type :Animale", ":x rdf:type :Vivente" });
	private static final Chain SUBPROPERTIES = new Chain("sub-properties", new String[] { ":p rdfs:subPropertyOf :q", ":q rdfs:subPropertyOf :r",
		":r rdfs:subPropertyOf :s", ":a :p :b" }, new String[] { ":p rdfs:subPropertyOf :r", ":p rdfs:subPropertyOf :s", ":q rdfs:subPropertyOf :s", ":a :q :b",
		":a :r :b", ":a :s :b" });

	private static final BaseReasoner[] PROFILES = { BaseReasoner.RDFS, BaseReasoner.OWL_MICRO, BaseReasoner.OWL_MINI, BaseReasoner.OWL_FULL };

	static Stream<Arguments> cases() {
		return Stream.of(SUBCLASSES, SUBPROPERTIES).flatMap(chain -> Stream.of(PROFILES).flatMap(profile -> Stream.of(Place.values()).filter(place -> place != Place.PLAIN)
			.map(place -> Arguments.of(chain, profile, place))));
	}

	/** The chains and the profiles, for the data without dec. */
	static Stream<Arguments> plainCases() {
		return Stream.of(SUBCLASSES, SUBPROPERTIES).flatMap(chain -> Stream.of(PROFILES).map(profile -> Arguments.of(chain, profile)));
	}

	@AfterEach
	void closeDatasets() {
		CheckDatasets.closeAll();
	}

	private static String written(Chain chain, Place place) {
		String[] lines = java.util.Arrays.stream(chain.data()).map(Data::t).toArray(String[]::new);
		return switch (place) {
			case PLAIN -> String.join("", lines);
			case REALITY -> t(":Comune a dec:sharedWorld") + String.join("", lines);
			case WORLD -> GOV + t(":Alice :believes :W") + world(":W", lines);
		};
	}

	/**
	 * The rows of the answer that are about the names of the user: the backend says other things of its own vocabulary, which the reload may say again in another way, and
	 * tautologies ({@code :Cane owl:sameAs :Cane}), which depend on what the data already say about the term and are not content ({@link RoundTripTest} leaves them out too).
	 */
	private static Set<String> userRows(Harness h, Place place) {
		return h.snapshot().getOrDefault(place == Place.WORLD ? ":W" : "R", Set.of()).stream().filter(BackendFixedPointTest::isUserRow)
			.collect(Collectors.toCollection(TreeSet::new));
	}

	/** Whether a row is about the names of the user: names in the subject and in the object, and different. */
	private static boolean isUserRow(String row) {
		String[] term = row.split(" ", 3);
		return row.startsWith(":") && term[2].startsWith(":") && !term[0].equals(term[2]);
	}

	/** The rows about the names of the user of a model of Jena that runs the reasoner of the profile on the data of the chain a given number of times, each time on the result of the one before. */
	private static Set<String> jenaRows(Chain chain, BaseReasoner profile, int runs) {
		Model current = ModelFactory.createDefaultModel();
		current.read(new StringReader(Harness.PREFIXES.replace("PREFIX ", "@prefix ").replace(">\n", "> .\n") + String.join(" .\n", chain.data()) + " .\n"), null, "TTL");
		for (int run = 0; run < runs; run++) {
			current = ModelFactory.createDefaultModel().add(ModelFactory.createInfModel(profile.direct(), current));
		}
		Set<String> rows = new TreeSet<>();
		for (Statement statement : current.listStatements().toList()) {
			String row = Harness.shorten(statement.getSubject() + " " + statement.getPredicate() + " " + statement.getObject());
			if (isUserRow(row)) {
				rows.add(row);
			}
		}
		return rows;
	}

	/** The answer holds the final consequences, and loaded again it is the same. */
	@ParameterizedTest(name = "{0}, {1}, {2}")
	@MethodSource("cases")
	void theAnswerHoldsTheFinalConsequencesAndLoadedAgainIsTheSame(Chain chain, BaseReasoner profile, Place place) {
		Harness first = CheckDatasets.open(profile, "auto").load(written(chain, place));
		Set<String> answer = userRows(first, place);
		for (String consequence : chain.consequences()) {
			assertTrue(answer.contains(consequence.replaceAll("\\s+", " ")), consequence + " is missing in " + place + " with " + profile + ": " + answer);
		}
		Harness again = CheckDatasets.open(profile, "auto").insertBlocks(Fixtures.blocksOf(first.dataset()));
		assertEquals(answer, userRows(again, place), "the answer loaded again, in " + place + " with " + profile);
	}

	/**
	 * Without a dec statement the backend runs once, as in Jena: the answer about the names of the user is what one run of the reasoner of the profile finds,
	 * the same as {@code ModelFactory.createInfModel} on the data, even where a second run would find more.
	 */
	@ParameterizedTest(name = "{0}, {1}")
	@MethodSource("plainCases")
	void withoutDecTheBackendRunsOnceAsJenaDoes(Chain chain, BaseReasoner profile) {
		Harness h = CheckDatasets.open(profile, "auto").load(written(chain, Place.PLAIN));
		assertEquals(jenaRows(chain, profile, 1), userRows(h, Place.PLAIN), "the answer without dec against one run of Jena, " + chain + " with " + profile);
	}

	/**
	 * At the cap of runs the closure fails with an error that says so; no partial answer is given (the data call dec). With the cap at two the closed axioms of OWL Mini, which the
	 * closure holds, do not settle, so the error is about them; it names the cap and the property that sets it like the one for the data.
	 */
	@Test
	void aCapOfRunsThatIsReachedIsAnError() {
		withCap("2", () -> {
			Harness h = CheckDatasets.open(BaseReasoner.OWL_MINI, "auto").load(written(SUBCLASSES, Place.REALITY));
			Throwable error = assertThrows(Throwable.class, () -> h.snapshot());
			Throwable cause = error;
			while (cause.getCause() != null && !String.valueOf(cause.getMessage()).contains("did not settle")) {
				cause = cause.getCause();
			}
			assertTrue(String.valueOf(cause.getMessage()).contains("did not settle") && cause.getMessage().contains("dec.backendRuns"), "the error says what happened: " + error);
		});
	}

	/** Without a dec statement the cap of runs is not reached: the backend runs once, and the answer is the one of Jena. */
	@Test
	void aCapOfRunsIsNotReachedWithoutDec() {
		withCap("2", () -> {
			Harness h = CheckDatasets.open(BaseReasoner.OWL_MINI, "auto").load(written(SUBCLASSES, Place.PLAIN));
			assertEquals(jenaRows(SUBCLASSES, BaseReasoner.OWL_MINI, 1), userRows(h, Place.PLAIN), "one run, so no error and the answer of Jena");
		});
	}

	/** Runs a check with the cap of runs set to a value, and the property as it was afterwards. */
	private static void withCap(String value, Runnable check) {
		String key = "dec.backendRuns";
		String before = System.getProperty(key);
		System.setProperty(key, value);
		try {
			check.run();
		} finally {
			if (before == null) {
				System.clearProperty(key);
			} else {
				System.setProperty(key, before);
			}
		}
	}
}
