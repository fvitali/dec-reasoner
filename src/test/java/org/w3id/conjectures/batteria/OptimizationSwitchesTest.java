/*
 * SPDX-License-Identifier: MIT
 * OptimizationSwitchesTest.java - the five optimizations of the cost of the exact fixed point, on and off in every combination of one, give the same answers.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The switches are {@code dec.opt.pretype}, {@code dec.opt.sharedLayer}, {@code dec.opt.thinUnion}, {@code dec.opt.bindPretyping} and {@code dec.opt.fewerRuns}, each on by default. A dataset with worlds that cite
 * each other, a clash of OWL between two of them, a sub-class chain, a sub-property and a restriction is evaluated with all on, with each off alone and with all off, by OWL Micro,
 * Mini and Full; the whole answer (every graph) and the disagreements must be the same. The closures themselves are compared with Jena repeated by {@code OwlFixedPointTest}; the
 * control that reads them (the switch {@code dec.opt.thinUnion}) is checked here and by {@code ControlShortcutsDifferentialTest} and {@code PairCutDifferentialTest}.
 */
class OptimizationSwitchesTest {
	private static final List<String> SWITCHES = List.of("dec.opt.pretype", "dec.opt.sharedLayer", "dec.opt.thinUnion", "dec.opt.bindPretyping", "dec.opt.fewerRuns");

	static {
		CheckDatasets.prepareJena();
	}

	/** The optimizations of the fixed point have an effect only in it, which is the option {@code dec.opt.fixedPoint} and not the default: it is switched on for the class. */
	@BeforeAll
	static void fixedPointOn() {
		System.setProperty("dec.opt.fixedPoint", "true");
	}

	@AfterAll
	static void fixedPointOff() {
		System.clearProperty("dec.opt.fixedPoint");
	}

	@AfterEach
	void restore() {
		SWITCHES.forEach(System::clearProperty);
		CheckDatasets.closeAll();
	}

	private static String data() {
		return GOV + t("[] dec:checkInconsistencies true") + t(":Ann :believes :W1") + t(":Bob :supposes :W2") + t(":Cid :believes :W3")
			+ t(":Dog rdfs:subClassOf :Animal") + t(":rex a :Dog")
			+ world(":W1", t(":Reporter owl:disjointWith :Superhero"), t(":ann a :Reporter"), t(":p rdfs:subPropertyOf :q"), t(":x :p :y"))
			+ world(":W2", t(":ann a :Superhero"), t(":Doc rdfs:subClassOf :Reporter"), t(":bea a :Doc"))
			+ world(":W3", t(":hasPet a owl:ObjectProperty"), t(":Owner owl:equivalentClass [ a owl:Restriction ; owl:onProperty :hasPet ; owl:someValuesFrom :Dog ]"),
				t(":dan :hasPet :rex"), t(":rex a :Dog"));
	}

	/** Everything the dataset answers, and the disagreements and the inconsistencies, with the given switches off. */
	private static Map<String, Set<String>> answer(BaseReasoner reasoner, List<String> off) {
		SWITCHES.forEach(System::clearProperty);
		off.forEach(name -> System.setProperty(name, "false"));
		try {
			Harness h = CheckDatasets.open(reasoner, "auto").load(data());
			Map<String, Set<String>> all = new TreeMap<>();
			h.snapshot().forEach((graph, rows) -> all.put(graph, withoutBlankLabels(rows)));
			all.put("#disagreements", withoutBlankLabels(h.rows("SELECT ?a ?b WHERE { ?a dec:disagreesWith ?b }")));
			all.put("#inconsistent", new TreeSet<>(h.rows("SELECT ?a WHERE { ?a a dec:inconsistentWorld }")));
			return all;
		} finally {
			CheckDatasets.closeAll();
		}
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(value = BaseReasoner.class, names = { "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void everyCombinationGivesTheSameAnswers(BaseReasoner reasoner) {
		Map<String, Set<String>> allOn = answer(reasoner, List.of());
		assertFalse(allOn.get("#disagreements").isEmpty() && allOn.get("#inconsistent").isEmpty(), "the dataset has a clash that some world flags, or the comparison is between two silent answers");
		for (String name : SWITCHES) {
			assertEquals("", difference(allOn, answer(reasoner, List.of(name))), "the answer with only " + name + " off, " + reasoner);
		}
		assertEquals("", difference(allOn, answer(reasoner, SWITCHES)), "the answer with all off, " + reasoner);
	}

	/** The rows with the labels of the blank nodes replaced by one: a load gives new labels, which are not part of the answer. */
	private static Set<String> withoutBlankLabels(Set<String> rows) {
		Set<String> kept = new TreeSet<>();
		rows.forEach(row -> kept.add(row.replaceAll("_:[0-9a-zA-Z-]+", "_:b")));
		return kept;
	}

	/** What one answer has that the other lacks, graph by graph; empty if they are equal. */
	private static String difference(Map<String, Set<String>> expected, Map<String, Set<String>> actual) {
		StringBuilder text = new StringBuilder();
		for (String graph : new TreeSet<>(new java.util.HashSet<>(java.util.stream.Stream.concat(expected.keySet().stream(), actual.keySet().stream()).toList()))) {
			Set<String> before = expected.getOrDefault(graph, Set.of());
			Set<String> after = actual.getOrDefault(graph, Set.of());
			Set<String> lacks = new TreeSet<>(before);
			lacks.removeAll(after);
			Set<String> more = new TreeSet<>(after);
			more.removeAll(before);
			if (!lacks.isEmpty() || !more.isEmpty()) {
				text.append("\n ").append(graph).append(": all on has and this lacks ").append(lacks).append("; this has more ").append(more);
			}
		}
		return text.toString();
	}
}
