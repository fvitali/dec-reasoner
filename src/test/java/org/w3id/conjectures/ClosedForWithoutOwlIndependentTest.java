/*
 * SPDX-License-Identifier: MIT
 * ClosedForWithoutOwlIndependentTest.java - dec:closedFor alone never asks the backend for a validation; with a request for one world the OWL control is that world's only.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.QuerySolution;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * What the contract says of {@code dec:closedFor}: it is a kind of control of its own, global, that compares the values of the closed predicates on the closures
 * the chosen reasoner infers, and makes the report exist; it does not ask the backend for unions or validations of OWL. When there is also {@code dec:checkInconsistencies}, global or for one world, both
 * controls apply, the OWL one where it is asked and closedFor everywhere. The data have a clash for OWL and one for closedFor at every level, nested worlds and a shared world, and an incoherent world;
 * the reasoners are the four that validate; the controls are one at a time and on 8 threads, the slicing on and off, because the validations that must not be made could be made by any of those paths.
 * The properties are always set here. The counters are those of the evaluation ({@link EvaluationStats}); the others are the answers, which a validation that is made and not counted would show.
 */
class ClosedForWithoutOwlIndependentTest {
	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private static final String PREFIXES = "PREFIX : <urn:example:>\nPREFIX dec: <http://w3id.org/conjectures/>\nPREFIX owl: <http://www.w3.org/2002/07/owl#>\nPREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>\n"
		+ "PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\nPREFIX sh: <http://www.w3.org/ns/shacl#>\n";
	private static final Pattern UUID = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
	private static final String CLOSED = "rdf:subject dec:closedFor :wings .\n";
	private static final String GLOBAL = "[] dec:checkInconsistencies true .\n";
	private static final String ACTORS = ":believes a dec:doxasticPredicate .\n:supposes a dec:conjecturalPredicate .\n";
	private static final List<String> PROPERTIES = List.of("dec.opt.parallelUnions", "dec.opt.parallelUnions.threads", "dec.opt.slicing", "dec.opt.slicing.min", "dec.opt.slicing.maxSlice",
		"dec.opt.slicing.costGate", "dec.opt.slicing.auto", "dec.opt.slicing.validation");

	/** Data with the clashes at the root: Bird against Fish (OWL), wings 2 against 0 (closedFor), a world incoherent by itself, and a shared world that a world contradicts on the wings. */
	private static final String ROOT = ACTORS + """
		:sh a dec:sharedWorld .
		GRAPH :sh { :Bird owl:disjointWith :Fish . :Superman :wings 2 . }
		:P1 :believes :R1 . GRAPH :R1 { :Bird owl:disjointWith :Fish . :flipper a :Bird . }
		:P2 :believes :R2 . GRAPH :R2 { :flipper a :Fish . }
		:P3 :believes :R3 . GRAPH :R3 { :Clark :wings 2 . }
		:P4 :believes :R4 . GRAPH :R4 { :Clark :wings 0 . }
		:P5 :believes :R5 . GRAPH :R5 { :Bird owl:disjointWith :Fish . :duck a :Bird , :Fish . }
		:P6 :believes :R6 . GRAPH :R6 { :Superman :wings 0 . }
		:P7 :believes :R7 . GRAPH :R7 { :Dog owl:disjointWith :Cat . :rex a :Dog . }
		:P8 :believes :R8 . GRAPH :R8 { :rex a :Cat . }
		""";
	/** Data with the same clashes inside two outer worlds. */
	private static final String NESTED = ACTORS + """
		:P1 :believes :O1 .
		GRAPH :O1 { :Bird owl:disjointWith :Fish . :Q1 :believes :N1 . :Q2 :believes :N2 . :Q3 :believes :N3 . :Q4 :believes :N4 . :Q5 :believes :N5 . }
		GRAPH :N1 { :flipper a :Bird . }
		GRAPH :N2 { :flipper a :Fish . }
		GRAPH :N3 { :Clark :wings 2 . }
		GRAPH :N4 { :Clark :wings 0 . }
		GRAPH :N5 { :Bird owl:disjointWith :Fish . :duck a :Bird , :Fish . }
		:P2 :supposes :O2 .
		GRAPH :O2 { :Dog owl:disjointWith :Cat . :Q6 :believes :M1 . :Q7 :believes :M2 . }
		GRAPH :M1 { :rex a :Dog . :Lois :wings 2 . }
		GRAPH :M2 { :rex a :Cat . :Lois :wings 0 . }
		""";

	private record Run(Map<String, Set<String>> everything, Set<String> report, int pairsToUnite, int unionRuns, int unionsAhead, long validations, long groupings, long choices, int gates,
		long partitions) {
	}

	private record Setting(String name, boolean parallel, String threads, boolean slicing) {
	}

	private static final List<Setting> SETTINGS = List.of(new Setting("one at a time, no slicing", false, "", false), new Setting("1 thread, slicing", true, "1", true),
		new Setting("8 threads, slicing cut at every size", true, "8", true), new Setting("8 threads, no slicing", true, "8", false));

	private static void apply(Setting setting) {
		clearProperties();
		System.setProperty("dec.opt.parallelUnions", String.valueOf(setting.parallel()));
		if (!setting.threads().isEmpty()) {
			System.setProperty("dec.opt.parallelUnions.threads", setting.threads());
		}
		System.setProperty("dec.opt.slicing", String.valueOf(setting.slicing()));
		if (setting.slicing()) {
			System.setProperty("dec.opt.slicing.min", "1");
			System.setProperty("dec.opt.slicing.maxSlice", "1");
			System.setProperty("dec.opt.slicing.validation", "true");
		}
	}

	@AfterEach
	void clear() {
		clearProperties();
	}

	private static void clearProperties() {
		PROPERTIES.forEach(System::clearProperty);
	}

	private static Reasoner reasoner(String name) {
		return switch (name) {
			case "RDFS" -> ReasonerRegistry.getRDFSReasoner();
			case "Micro" -> ReasonerRegistry.getOWLMicroReasoner();
			case "Mini" -> ReasonerRegistry.getOWLMiniReasoner();
			default -> ReasonerRegistry.getOWLReasoner();
		};
	}

	private static String masked(String text) {
		return UUID.matcher(text).replaceAll("_:uuid");
	}

	private static Set<String> select(DecDataset dataset, String query, String... variables) {
		Set<String> rows = new TreeSet<>();
		try (QueryExecution execution = QueryExecutionFactory.create(QueryFactory.create(PREFIXES + query), DatasetFactory.wrap(dataset))) {
			execution.execSelect().forEachRemaining((QuerySolution row) -> {
				StringBuilder text = new StringBuilder();
				for (String variable : variables) {
					text.append(variable).append('=').append(row.get(variable) == null ? "-" : masked(row.get(variable).toString().replace("urn:example:", ":").replace("http://w3id.org/conjectures/", "dec:"))).append(' ');
				}
				rows.add(text.toString().trim());
			});
		}
		return rows;
	}

	private static Run run(String data, String reasonerName, Setting setting) {
		apply(setting);
		long partitionsBefore = SlicedValidation.PARTITIONS.sum();
		DecDataset dataset = new DecDataset(null, false, false, 60000, reasoner(reasonerName), "0");
		try {
			dataset.begin(ReadWrite.WRITE);
			UpdateExec.dataset(dataset).update(UpdateFactory.create(PREFIXES + "INSERT DATA {\n" + data + "\n}")).execute();
			dataset.commit();
			dataset.end();
			dataset.begin(ReadWrite.READ);
			try {
				Map<String, Set<String>> everything = new TreeMap<>();
				everything.put("default", select(dataset, "SELECT ?s ?p ?o WHERE { ?s ?p ?o }", "s", "p", "o"));
				everything.put("named", select(dataset, "SELECT ?g ?s ?p ?o WHERE { GRAPH ?g { ?s ?p ?o } }", "g", "s", "p", "o"));
				everything.put("counterparts", select(dataset, "SELECT ?g ?s ?p ?o WHERE { BIND (dec:counterparts AS ?g) GRAPH dec:counterparts { ?s ?p ?o } }", "g", "s", "p", "o"));
				Set<String> report = select(dataset, "SELECT ?w ?c ?o ?f WHERE { GRAPH dec:validationReport { ?r a sh:ValidationResult ; sh:sourceConstraintComponent ?c ; dec:validatedWorld ?w "
					+ "OPTIONAL { ?r dec:comparedWith ?o } OPTIONAL { ?r sh:focusNode ?f } } }", "w", "c", "o", "f");
				EvaluationStats stats = dataset.evaluation().stats();
				long validations = 0;
				for (EvaluationStats.Validation kind : EvaluationStats.Validation.values()) {
					validations += stats.validations(kind);
				}
				return new Run(everything, report, stats.pairsToUnite(), stats.unionRuns(), stats.unionsAhead(), validations, stats.identifications(EvaluationStats.Identification.GROUPING),
					stats.identifications(EvaluationStats.Identification.CHOICE), stats.gateCuts() + stats.gateWholes() + stats.gateProbes(), SlicedValidation.PARTITIONS.sum() - partitionsBefore);
			} finally {
				dataset.end();
			}
		} finally {
			dataset.close();
			clearProperties();
		}
	}

	private static Set<String> component(Run run, String component) {
		Set<String> rows = new TreeSet<>();
		run.report().stream().filter(row -> row.contains("c=dec:" + component + " ")).forEach(rows::add);
		return rows;
	}

	private static Map<String, String> datas() {
		Map<String, String> datas = new LinkedHashMap<>();
		datas.put("root worlds and a shared one", ROOT);
		datas.put("nested worlds", NESTED);
		datas.put("both", ROOT + NESTED.replace(ACTORS, ""));
		return datas;
	}

	static Stream<Arguments> cases() {
		List<Arguments> all = new ArrayList<>();
		for (String reasoner : List.of("RDFS", "Micro", "Mini", "Full")) {
			for (String data : datas().keySet()) {
				all.add(Arguments.of(reasoner, data));
			}
		}
		return all.stream();
	}

	private static void assertNoBackendWork(Run run, String what) {
		assertEquals(0, run.pairsToUnite(), what + ": pairs asked to unite");
		assertEquals(0, run.unionRuns(), what + ": unions run");
		assertEquals(0, run.unionsAhead(), what + ": unions made ahead on other threads");
		assertEquals(0, run.validations(), what + ": validations of the backend");
		assertEquals(0, run.groupings(), what + ": groups of a validation computed");
		assertEquals(0, run.choices(), what + ": pieces of a validation chosen");
		assertEquals(0, run.gates(), what + ": cost gate asked");
		assertEquals(0, run.partitions(), what + ": graphs partitioned for a validation");
	}

	/** With the declaration alone no validation and no union is made, on any thread, cut or whole; and what OWL alone finds is not in the answers. */
	@ParameterizedTest(name = "{0}: {1}")
	@MethodSource("cases")
	void closedForAloneMakesNoValidationAndFindsNothingOfOwl(String reasoner, String data) {
		Run first = null;
		for (Setting setting : SETTINGS) {
			Run run = run(CLOSED + datas().get(data), reasoner, setting);
			String what = reasoner + ", " + data + ", " + setting.name();
			assertNoBackendWork(run, what);
			assertTrue(component(run, "OwlInconsistency").isEmpty(), what + ": no OWL diagnosis " + component(run, "OwlInconsistency"));
			assertFalse(run.report().isEmpty(), what + ": the report exists (the declaration makes it exist)");
			assertTrue(run.report().stream().allMatch(row -> row.contains("c=dec:ClosedForViolation ")), what + ": only closedFor diagnoses " + run.report());
			// the clashes of OWL and the incoherence of R5 are not looked for: no world is qualified inconsistent for OWL reasons
			Set<String> inconsistent = new TreeSet<>(run.everything().get("default"));
			inconsistent.addAll(run.everything().get("named"));
			assertTrue(inconsistent.stream().noneMatch(row -> row.contains("p=rdf:type") && row.contains("o=dec:inconsistentWorld") && (row.contains("s=:R5") || row.contains("s=:R1") || row.contains("s=:R2"))),
				what + ": no world is incoherent for OWL");
			if (first == null) {
				first = run;
			} else {
				assertEquals(first.everything(), run.everything(), what + ": the answers do not depend on the threads or the slicing");
			}
		}
	}

	/** The clashes of the closed predicate are found everywhere, at the root and inside, and against the shared world; the clashes of OWL are not (here they are the Bird and the Fish). */
	@ParameterizedTest(name = "{0}: {1}")
	@MethodSource("cases")
	void closedForAloneComparesTheClosedValuesAtEveryLevel(String reasoner, String data) {
		Run run = run(CLOSED + datas().get(data), reasoner, SETTINGS.get(2));
		boolean root = !data.equals("nested worlds");
		boolean nested = !data.equals("root worlds and a shared one");
		String all = String.join("\n", run.report());
		if (root) {
			assertTrue(run.report().stream().anyMatch(row -> row.contains("w=:R3 ") && row.contains("o=:R4 ")), "R3 against R4 on the wings: " + all);
			assertTrue(run.report().stream().anyMatch(row -> row.contains("w=:R4 ") && row.contains("o=:R3 ")), "and the other way: " + all);
			assertTrue(run.report().stream().anyMatch(row -> row.contains("w=:R6 ")), "R6 against the shared world, on the wings: " + all);
			assertFalse(run.report().stream().anyMatch(row -> row.contains("w=:R1 ") || row.contains("w=:R2 ") || row.contains("w=:R5 ")), "Bird and Fish are not a clash of closedFor: " + all);
		}
		if (nested) {
			List<String> inside = run.everything().get("named").stream().filter(row -> row.contains("p=dec:disagreesWith") && (row.contains("s=:N") || row.contains("s=:M"))).toList();
			assertEquals(4, inside.size(), "inside the two outer worlds, the pairs that differ on the wings (both ways), no more: " + inside);
		}
	}

	/** With the global request too, the backend is asked and OWL finds its clashes; the closedFor diagnoses are those of the declaration alone. */
	@ParameterizedTest(name = "{0}: {1}")
	@MethodSource("cases")
	void withTheGlobalRequestBothControlsApplyAndClosedForFindsWhatItFoundAlone(String reasoner, String data) {
		for (Setting setting : List.of(SETTINGS.get(0), SETTINGS.get(2))) {
			Run alone = run(CLOSED + datas().get(data), reasoner, setting);
			Run both = run(CLOSED + GLOBAL + datas().get(data), reasoner, setting);
			String what = reasoner + ", " + data + ", " + setting.name();
			assertTrue(both.pairsToUnite() > 0 && both.unionRuns() > 0 && both.validations() > 0, what + ": the backend is asked");
			assertEquals(component(alone, "ClosedForViolation"), component(both, "ClosedForViolation"), what + ": closedFor diagnoses are the same with the request");
			if (reasoner.equals("RDFS")) {
				continue;
			}
			assertFalse(component(both, "OwlInconsistency").isEmpty(), what + ": OWL finds its clashes " + both.report());
			if (!data.equals("nested worlds")) {
				assertTrue(component(both, "OwlInconsistency").stream().anyMatch(row -> row.contains("w=:R5 ")), what + ": R5 is incoherent by itself");
				assertTrue(component(both, "OwlInconsistency").stream().anyMatch(row -> row.contains("w=:R1 ") && row.contains("o=:R2 ")), what + ": R1 against R2");
			}
		}
	}

	/** With the request for one world, OWL is asked for that world only (alone and against the others); closedFor stays everywhere, as with the declaration alone. */
	@ParameterizedTest(name = "{0}: {1}")
	@MethodSource("cases")
	void withTheRequestForOneWorldOwlIsThatWorldsOnlyAndClosedForIsEverywhere(String reasoner, String data) {
		if (data.equals("nested worlds")) {
			return;
		}
		for (Setting setting : List.of(SETTINGS.get(0), SETTINGS.get(1), SETTINGS.get(2))) {
			Run alone = run(CLOSED + datas().get(data), reasoner, setting);
			Run one = run(CLOSED + ":R1 dec:checkInconsistencies true .\n" + datas().get(data), reasoner, setting);
			String what = reasoner + ", " + data + ", " + setting.name();
			assertEquals(component(alone, "ClosedForViolation"), component(one, "ClosedForViolation"), what + ": closedFor everywhere");
			Set<String> owl = component(one, "OwlInconsistency");
			if (!reasoner.equals("RDFS")) {
				assertTrue(owl.stream().anyMatch(row -> row.contains("w=:R1 ") && row.contains("o=:R2 ")), what + ": R1 against R2 is found " + owl);
			}
			assertTrue(owl.stream().allMatch(row -> row.contains("w=:R1 ") || row.contains("o=:R1 ")), what + ": every OWL diagnosis is about R1 " + owl);
			assertFalse(run(CLOSED + ":R1 dec:checkInconsistencies true .\n" + datas().get(data), reasoner, setting).everything().get("default").stream().anyMatch(row -> row.contains(":R5 ") && row.contains("inconsistentWorld")),
				what + ": R5 is incoherent, but it was not asked for");
			assertTrue(one.unionRuns() > 0, what + ": R1 has unions to run");
			// R1 can be unite with fewer worlds than all of them: the pairs are only those that have R1
			Run global = run(CLOSED + GLOBAL + datas().get(data), reasoner, setting);
			assertTrue(reasoner.equals("RDFS") || one.unionRuns() < global.unionRuns(), what + ": fewer unions than with the global request: " + one.unionRuns() + " and " + global.unionRuns());
		}
	}

	/** The request for one nested world asks for that world and not for the same clash in its siblings. */
	@Test
	void aRequestForAnOuterWorldDoesNotAskForTheOwlClashesOfAnotherOuterWorld() {
		for (String reasoner : List.of("Mini", "Full")) {
			Run run = run(CLOSED + ":O2 dec:checkInconsistencies true .\n" + NESTED, reasoner, SETTINGS.get(2));
			String named = String.join("\n", run.everything().get("named"));
			assertFalse(run.report().stream().anyMatch(row -> row.contains("w=:O1 ") && row.contains("OwlInconsistency")), reasoner + ": O1 was not asked for " + run.report());
			assertTrue(named.contains("disagreesWith") || run.report().size() > 0, reasoner);
		}
	}

	/** The other side of the same counters: with the request the unions run ahead on threads when threads are asked for, and not otherwise; and the cost gate is consulted when the validations are cut. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("owlReasoners")
	void withTheRequestTheUnionsRunAheadOnThreadsOnlyWhenThreadsAreAsked(String reasoner) {
		Run oneAtATime = run(GLOBAL + ROOT, reasoner, SETTINGS.get(0));
		Run oneThread = run(GLOBAL + ROOT, reasoner, SETTINGS.get(1));
		Run eight = run(GLOBAL + ROOT, reasoner, SETTINGS.get(2));
		assertEquals(0, oneAtATime.unionsAhead(), reasoner + ": one at a time");
		assertEquals(0, oneThread.unionsAhead(), reasoner + ": one thread is one at a time");
		assertTrue(eight.unionsAhead() > 0, reasoner + ": the unions are made ahead on threads " + eight);
		assertEquals(oneAtATime.everything(), eight.everything(), reasoner + ": and the answers are the same");
		assertTrue(eight.gates() > 0, reasoner + ": the cost gate is consulted when the validations may be cut " + eight);
		assertEquals(0, oneAtATime.gates(), reasoner + ": and not when nothing is cut");
	}

	static Stream<String> owlReasoners() {
		return Stream.of("Micro", "Mini", "Full");
	}

	/** Without the declaration and without a request there is nothing to compare and no backend work: the baseline of the counters. */
	@Test
	void withNeitherTheCountersAreZeroToo() {
		for (Setting setting : SETTINGS) {
			Run run = run(ROOT + NESTED.replace(ACTORS, ""), "Mini", setting);
			assertNoBackendWork(run, setting.name());
		}
	}
}
