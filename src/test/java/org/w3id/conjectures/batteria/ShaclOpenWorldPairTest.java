/*
 * SPDX-License-Identifier: MIT
 * ShaclOpenWorldPairTest.java - a missing value of the open world, found only in the union of two worlds, is no disagreement (invariant "the shapes follow the permeation").
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.CHECK;
import static org.w3id.conjectures.batteria.Diagnoses.qualifications;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The user's invariant: "the shapes follow the permeation; open-world incompleteness does not make a world inconsistent". A world that is by itself only incomplete (a
 * {@code sh:minCount}, {@code sh:qualifiedMinCount} or {@code sh:hasValue} that its data do not satisfy yet) is not inconsistent; the same holds for two worlds: when the form
 * is in one of them (or in the reality) and the data that miss the value are in the other, the union has a result that neither has by itself, but it is a missing value, and a
 * missing value is no contradiction: it stays in the report as incompleteness, about the world compared with the other, and qualifies nobody. A contradiction found only in the
 * union ({@code sh:maxCount}) is still a disagreement, whatever else the union misses. Run on the four OWL/RDFS backends, with the slicing on and off and with the shortcuts of the
 * controls on and off. The data are the paintings of the other tests; nothing here is annotated for dec beyond the worlds.
 */
class ShaclOpenWorldPairTest {
	/** The properties that every configuration sets, cleared after each test. */
	private static final List<String> PROPERTIES = List.of("dec.opt.slicing", "dec.opt.slicing.min", "dec.opt.slicing.slices", "dec.controlShortcuts", "dec.opt.pairMemo",
		"dec.opt.sharedCounterparts", "dec.opt.projectUnions", "dec.noPairCut");
	private static final String BY_COMPONENT = "SELECT (CONCAT(REPLACE(STR(?w), \"^.*[/:#]\", \"\"), \" \", COALESCE(REPLACE(STR(?o), \"^.*[/:#]\", \"\"), \"-\"), \" \", REPLACE(STR(?c), \"^.*#\", \"\")) AS ?x) "
		+ "WHERE { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent ?c ; dec:validatedWorld ?w . OPTIONAL { ?r dec:comparedWith ?o } FILTER (!STRSTARTS(STR(?c), STR(dec:))) } }";
	private static final String INCONSISTENT = "SELECT ?w WHERE { ?w a dec:inconsistentWorld }";

	static {
		CheckDatasets.prepareJena();
	}

	@AfterEach
	void restore() {
		PROPERTIES.forEach(System::clearProperty);
		CheckDatasets.closeAll();
	}

	/** How the evaluation is run: the properties that differ from the defaults, and why they are here. */
	enum Run {
		/** The default of the code: the slicing of the worlds is on (the worlds hold enough statements to be cut). */
		SLICED(Map.of("dec.opt.slicing", "true", "dec.opt.slicing.min", "6", "dec.opt.slicing.slices", "4")),
		/** The whole worlds. */
		WHOLE(Map.of("dec.opt.slicing", "false")),
		/** The slicing on and the shortcuts that share what was validated among the worlds with the same content off. */
		NO_SHORTCUTS(Map.of("dec.opt.slicing", "true", "dec.opt.slicing.min", "6", "dec.opt.slicing.slices", "4", "dec.controlShortcuts", "false")),
		/** Every memory and projection of the comparison of the pairs off: each pair is compared as it was before them. */
		NO_MEMORIES(Map.of("dec.opt.slicing", "false", "dec.controlShortcuts", "false", "dec.opt.pairMemo", "false", "dec.opt.sharedCounterparts", "false", "dec.opt.projectUnions", "false",
			"dec.noPairCut", "true"));

		private final Map<String, String> properties;

		Run(Map<String, String> properties) {
			this.properties = properties;
		}
	}

	/** The three missing values of the open world: the form, written in a world or in the default graph, and the data of another world that lack what it asks. */
	enum Missing {
		MIN_COUNT("sh:minCount 1", "sh:MinCountConstraintComponent", t(":Guernica a :Painting")),
		QUALIFIED_MIN_COUNT("sh:qualifiedValueShape [ sh:class :Person ] ; sh:qualifiedMinCount 1", "sh:QualifiedMinCountConstraintComponent", t(":Guernica a :Painting") + t(":Guernica :author :Dali")),
		HAS_VALUE("sh:hasValue :Picasso", "sh:HasValueConstraintComponent", t(":Guernica a :Painting") + t(":Guernica :author :Dali"));

		private final String constraint;
		private final String component;
		private final String data;

		Missing(String constraint, String component, String data) {
			this.constraint = constraint;
			this.component = component;
			this.data = data;
		}

		/** The form: a painting has an author, as this constraint says it. */
		String form() {
			return ":PaintingShape a sh:NodeShape ; sh:targetClass :Painting ; sh:property [ sh:path :author ; " + constraint + " ] .\n";
		}
	}

	private static Stream<BaseReasoner> reasoners() {
		return Stream.of(BaseReasoner.RDFS, BaseReasoner.OWL_MICRO, BaseReasoner.OWL_MINI, BaseReasoner.OWL_FULL);
	}

	/** Every backend with every way of running, for every missing value. */
	static Stream<Arguments> cases() {
		return reasoners().flatMap(reasoner -> Stream.of(Run.values()).flatMap(run -> Stream.of(Missing.values()).map(missing -> Arguments.of(reasoner, run, missing))));
	}

	/** Every backend with every way of running, for the control. */
	static Stream<Arguments> backends() {
		return reasoners().flatMap(reasoner -> Stream.of(Run.values()).map(run -> Arguments.of(reasoner, run)));
	}

	/** Independent works that make the worlds big enough to be cut, with nothing that any form of these tests targets. */
	private static String works(String prefix) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < 10; i++) {
			text.append(t(":" + prefix + i + " a :Work")).append(t(":" + prefix + i + " rdfs:label \"" + prefix + i + "\""));
		}
		return text.toString();
	}

	private static Harness open(BaseReasoner reasoner, Run run, String data) {
		run.properties.forEach(System::setProperty);
		return CheckDatasets.open(reasoner, "auto").load(data);
	}

	private static Set<String> qualified(Harness h) {
		return qualifications(h, Map.of());
	}

	private static String shortComponent(Missing missing) {
		return missing.component.substring("sh:".length());
	}

	/** The form is in one world and the data that miss the value are in another: the union has the missing value, and no one is qualified. */
	@ParameterizedTest(name = "{0} {1} {2}")
	@MethodSource("cases")
	void aMissingValueOnlyInTheUnionOfTwoWorldsIsNoDisagreement(BaseReasoner reasoner, Run run, Missing missing) {
		Harness h = open(reasoner, run, GOV + CHECK + t(":Lois :believes :LoisView") + t(":Clark :believes :ClarkView")
			+ world(":LoisView", missing.form(), works("l")) + world(":ClarkView", missing.data, works("c")));
		assertEquals(Set.of(), qualified(h), "an incompleteness qualifies no world");
		assertEquals(Set.of(), h.rows(INCONSISTENT));
		Set<String> rows = h.rows(BY_COMPONENT);
		assertTrue(rows.stream().anyMatch(row -> row.endsWith(" " + shortComponent(missing)) && !row.contains(" - ")), "the missing value stays in the report, about the pair: " + new TreeSet<>(rows));
	}

	/** The form is in the default graph, which holds for the reality, and a doxastic world has the data that miss the value: the world is not delusional for it. */
	@ParameterizedTest(name = "{0} {1} {2}")
	@MethodSource("cases")
	void aMissingValueBetweenTheRealityAndAWorldIsNoDelusion(BaseReasoner reasoner, Run run, Missing missing) {
		Harness h = open(reasoner, run, GOV + CHECK + missing.form() + works("r") + t(":Clark :believes :ClarkView") + world(":ClarkView", missing.data, works("c")));
		assertEquals(Set.of(), qualified(h), "an incompleteness qualifies no world, and the world is not delusional");
		assertEquals(Set.of(), h.rows(INCONSISTENT));
		Set<String> rows = h.rows(BY_COMPONENT);
		assertTrue(rows.contains("?x=ClarkView reality " + shortComponent(missing)), "the missing value stays in the report, about the world compared with the reality: " + new TreeSet<>(rows));
	}

	/** The same form and data in one world are already incompleteness of the world by itself: the reference the pair must agree with. */
	@ParameterizedTest(name = "{0} {1} {2}")
	@MethodSource("cases")
	void theSameMissingValueInOneWorldIsIncompletenessOfTheWorld(BaseReasoner reasoner, Run run, Missing missing) {
		Harness h = open(reasoner, run, GOV + CHECK + t(":Lois :believes :LoisView") + world(":LoisView", missing.form(), missing.data, works("l")));
		assertEquals(Set.of(), qualified(h));
		Set<String> rows = h.rows(BY_COMPONENT);
		assertTrue(rows.contains("?x=LoisView - " + shortComponent(missing)), "by itself: " + new TreeSet<>(rows));
	}

	/** What the union contradicts is still a disagreement: two authors for a painting that may have one, found only by uniting the worlds. */
	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("backends")
	void aContradictionOnlyInTheUnionIsStillADisagreement(BaseReasoner reasoner, Run run) {
		String form = ":PaintingShape a sh:NodeShape ; sh:targetClass :Painting ; sh:property [ sh:path :author ; sh:maxCount 1 ] .\n";
		Harness h = open(reasoner, run, GOV + CHECK + t(":Lois :believes :LoisView") + t(":Clark :believes :ClarkView")
			+ world(":LoisView", form, t(":Guernica a :Painting"), t(":Guernica :author :Picasso"), works("l")) + world(":ClarkView", t(":Guernica :author :Dali"), works("c")));
		assertEquals(Set.of("LoisView disagreesWith ClarkView", "ClarkView disagreesWith LoisView"), qualified(h));
	}

	/** The union has a contradiction and a missing value: the contradiction qualifies, and the missing value is in the report all the same. */
	@ParameterizedTest(name = "{0} {1} {2}")
	@MethodSource("cases")
	void aMissingValueNextToAContradictionStaysInTheReport(BaseReasoner reasoner, Run run, Missing missing) {
		String contradiction = ":AuthorShape a sh:NodeShape ; sh:targetClass :Painting ; sh:property [ sh:path :author ; sh:maxCount 1 ] .\n";
		// the missing value is about :title, which the painting of the other world does not have
		String asksForATitle = missing.form().replace(":PaintingShape", ":TitleShape").replace(":author", ":title");
		Harness h = open(reasoner, run, GOV + CHECK + t(":Lois :believes :LoisView") + t(":Clark :believes :ClarkView")
			+ world(":LoisView", asksForATitle, contradiction, works("l"))
			+ world(":ClarkView", t(":Guernica a :Painting"), t(":Guernica :author :Picasso"), t(":Guernica :author :Dali"), works("c")));
		assertEquals(Set.of("LoisView disagreesWith ClarkView", "ClarkView disagreesWith LoisView"), qualified(h), "the maxCount of the union qualifies");
		Set<String> rows = h.rows(BY_COMPONENT);
		assertTrue(rows.stream().anyMatch(row -> row.endsWith(" " + shortComponent(missing)) && !row.contains(" - ")), "the missing value stays in the report, about the pair: " + new TreeSet<>(rows));
	}
}
