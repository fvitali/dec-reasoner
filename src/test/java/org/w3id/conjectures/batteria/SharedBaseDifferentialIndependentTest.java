/*
 * SPDX-License-Identifier: MIT
 * SharedBaseDifferentialIndependentTest.java - the local confirmation of the violations in the cut validation does not change any answer of the controls.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.CHECK;
import static org.w3id.conjectures.batteria.Diagnoses.CLOSED_WINGS;
import static org.w3id.conjectures.batteria.ParallelControlsIndependentTest.Answers;
import static org.w3id.conjectures.batteria.ParallelControlsIndependentTest.REFERENCE;
import static org.w3id.conjectures.batteria.ParallelControlsIndependentTest.Scenario;
import static org.w3id.conjectures.batteria.ParallelControlsIndependentTest.Setting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The switches of {@code dec.opt.slicing.sharedBase} (the memory of the validated pieces, the errors of the pieces taken as the errors of the union, the check that compares them with the whole
 * union) change how the controls validate a union of two worlds, not what they answer: the answers, the qualifications and the report with its
 * diagnoses of every world (content and, where it is a thing to ask, order) are those of the controls with nothing cut. Run on the four reasoners that validate (RDFS, OWL Micro, Mini and Full),
 * on every scenario of {@link ParallelControlsIndependentTest} (the batteries of the controls: global request, single worlds, {@code dec:closedFor}, nested, shared, declared delusion, the
 * reality, SHACL, random datasets), and on worlds written here with a plain schema (sub-classes, sub-properties, domains, ranges, disjointnesses, inverses, typings of properties) or with
 * restrictions and enumerations, in the reality, in a shared world or in every world, with many violations in different pieces of the same union. Each is repeated with the names permuted and the
 * statements shuffled ({@code -Dindependent.reps=N}, 1 by default; {@code -Dindependent.reasoners=RDFS,OWL_MINI}). Every property of the cut is set here for each run.
 */
class SharedBaseDifferentialIndependentTest {
	static {
		CheckDatasets.prepareJena();
	}

	private static final int REPS = Integer.getInteger("independent.reps", 1);
	private static final List<String> SHARED = List.of("dec.opt.slicing.sharedBase", "dec.opt.slicing.sharedBase.memo", "dec.opt.slicing.sharedBase.confirm", "dec.opt.slicing.sharedBase.verify",
		"dec.opt.slicing.validation.full", "dec.opt.slicing.module");

	/** The settings under test, always with the cut at every size, one group a piece; the properties that the other class sets for each setting are set the same way here. */
	static final List<Setting> SETTINGS = List.of(
		cutting("sharedBase off, 1 thread", "1", "dec.opt.slicing.sharedBase", "false"),
		cutting("sharedBase on, 1 thread", "1", "dec.opt.slicing.sharedBase", "true"),
		cutting("sharedBase on, 8 threads", "8", "dec.opt.slicing.sharedBase", "true"),
		cutting("sharedBase on with the check against the whole union, 2 threads", "2", "dec.opt.slicing.sharedBase", "true", "dec.opt.slicing.sharedBase.verify", "true"),
		cutting("sharedBase on, no memory, 1 thread", "1", "dec.opt.slicing.sharedBase", "true", "dec.opt.slicing.sharedBase.memo", "false"),
		cutting("sharedBase on, no local confirmation, 1 thread", "1", "dec.opt.slicing.sharedBase", "true", "dec.opt.slicing.sharedBase.confirm", "false"),
		cutting("sharedBase on, no cost gates, 8 threads", "8", "dec.opt.slicing.sharedBase", "true", "dec.opt.slicing.auto", "false", "dec.opt.slicing.costGate", "false"),
		Setting.of("sharedBase on, slicing as it is, 8 threads", "dec.opt.parallelUnions", "true", "dec.opt.parallelUnions.threads", "8", "dec.opt.slicing", "true", "dec.opt.slicing.sharedBase", "true"));

	private static Setting cutting(String name, String threads, String... more) {
		List<String> pairs = new ArrayList<>(List.of("dec.opt.parallelUnions", "true", "dec.opt.parallelUnions.threads", threads, "dec.opt.slicing", "true", "dec.opt.slicing.validation", "true",
			"dec.opt.slicing.min", "1", "dec.opt.slicing.maxSlice", "1"));
		pairs.addAll(List.of(more));
		return Setting.of(name, pairs.toArray(String[]::new));
	}

	// ---- worlds with a schema

	private static final List<String> PLAIN = List.of(":C1 a owl:Class", ":C2 a owl:Class", ":C1 owl:disjointWith :C2", ":C3 rdfs:subClassOf :C1", ":f a owl:ObjectProperty", ":f a owl:FunctionalProperty",
		":d a owl:DatatypeProperty", ":d rdfs:range xsd:integer", ":p a owl:ObjectProperty", ":p rdfs:domain :C1", ":p rdfs:range :C3", ":q rdfs:subPropertyOf :p", ":inv owl:inverseOf :p",
		":g a owl:ObjectProperty", ":g a owl:InverseFunctionalProperty", ":sy a owl:ObjectProperty", ":sy a owl:SymmetricProperty", ":sy rdfs:domain :C1", ":tr a owl:TransitiveProperty",
		":E1 owl:equivalentClass :C3");
	private static final List<String> RESTRICTION = List.of(":C4 rdfs:subClassOf :R1", ":R1 a owl:Restriction", ":R1 owl:onProperty :q1", ":R1 owl:hasValue :v1", ":C4 owl:disjointWith :C2",
		":O a owl:Class", ":O owl:oneOf :l1", ":l1 rdf:first :e1", ":l1 rdf:rest :l2", ":l2 rdf:first :e2", ":l2 rdf:rest :l3", ":l3 rdf:first :e3", ":l3 rdf:rest rdf:nil", ":O owl:disjointWith :C2",
		":C5 rdfs:subClassOf :R2", ":R2 a owl:Restriction", ":R2 owl:onProperty :r1", ":R2 owl:someValuesFrom :C1", ":C6 rdfs:subClassOf :R3", ":R3 a owl:Restriction", ":R3 owl:onProperty :r2",
		":R3 owl:maxCardinality 1", ":r2 a owl:ObjectProperty");

	/** What a world says about the individuals that all the worlds share: each a clash with what another may say, or nothing. */
	private static void facts(Random random, int[] names, int index, boolean restricted, List<String> lines) {
		int count = 4 + random.nextInt(5);
		for (int k = 0; k < count; k++) {
			int a = random.nextInt(7);
			int kind = random.nextInt(restricted ? 15 : 11);
			switch (kind) {
				case 0, 1 -> lines.add(t(":a" + a + " a :C1").trim());
				case 2, 3 -> lines.add(t(":a" + a + " a :C2").trim());
				case 4 -> lines.add(t(":a" + a + " :f :m" + (random.nextInt(2))).trim());
				case 5 -> lines.add(t(":m0 owl:differentFrom :m1").trim());
				case 6 -> lines.add(t(":a" + a + " :d \"bad" + random.nextInt(2) + "\"").trim());
				case 7 -> lines.add(t(":a" + a + " :p :a" + random.nextInt(7)).trim());
				case 8 -> lines.add(t(":a" + a + " :sy :a" + random.nextInt(7)).trim());
				case 9 -> lines.add(t(":a" + a + " :g :t" + random.nextInt(2)).trim());
				case 10 -> lines.add(t(":a" + a + " :d " + random.nextInt(9)).trim());
				case 11 -> lines.add(t(":a" + a + " a :C4").trim());
				case 12 -> lines.add(t(":e" + (1 + random.nextInt(3)) + " a :C" + (1 + random.nextInt(2))).trim());
				case 13 -> lines.add(t(":a" + a + " a :O").trim());
				default -> lines.add(t(":a" + a + " :r2 :y" + random.nextInt(2)).trim());
			}
		}
		for (int j = 0; j < 4 + random.nextInt(4); j++) {
			lines.add(t(":item" + names[index] + "_" + j + " :label \"v" + j + "\"").trim());
		}
	}

	/** Worlds that cite the individuals of the other worlds; the schema is in the reality (0), in a shared world (1) or in every world (2). */
	private static List<String> withSchema(Random random, int[] names, int worlds, boolean restricted, int where, String... preamble) {
		List<String> blocks = new ArrayList<>(List.of(GOV));
		blocks.addAll(List.of(preamble));
		List<String> schema = new ArrayList<>(PLAIN);
		if (restricted) {
			schema.addAll(RESTRICTION);
		}
		switch (where) {
			case 0 -> schema.forEach(line -> blocks.add(t(line)));
			case 1 -> {
				blocks.add(t(":rules a dec:sharedWorld"));
				blocks.add(world(":rules", schema.stream().map(line -> t(line).trim()).toArray(String[]::new)));
			}
			default -> {
			}
		}
		for (int i = 0; i < worlds; i++) {
			List<String> lines = new ArrayList<>();
			if (where == 2) {
				schema.forEach(line -> lines.add(t(line).trim()));
			}
			facts(random, names, i, restricted, lines);
			blocks.add(t(":P" + names[i] + " " + (random.nextInt(3) == 0 ? ":supposes" : ":believes") + " :W" + names[i]));
			blocks.add(world(":W" + names[i], lines.toArray(String[]::new)));
		}
		return blocks;
	}

	static List<Scenario> scenarios() {
		List<Scenario> all = new ArrayList<>(ParallelControlsIndependentTest.scenarios());
		String[] places = { "in the reality", "in a shared world", "in every world" };
		for (boolean restricted : new boolean[] { false, true }) {
			for (int where = 0; where < 3; where++) {
				int place = where;
				String schema = restricted ? "restrictions and enumerations " : "plain schema ";
				all.add(new Scenario(schema + places[where] + ", global request", "auto", (r, n, w) -> withSchema(r, n, w, restricted, place, CHECK)));
				if (where != 1) {
					all.add(new Scenario(schema + places[where] + ", closedFor and one world asked", "auto", (r, n, w) -> withSchema(r, n, w, restricted, place, CLOSED_WINGS,
						t(":W" + n[0] + " dec:checkInconsistencies true"))));
				}
			}
		}
		all.add(new Scenario("plain schema in every world, counterparts", "true", (r, n, w) -> withSchema(r, n, w, false, 2, CHECK)));
		return all;
	}

	private static List<BaseReasoner> reasoners() {
		String only = System.getProperty("independent.reasoners", "");
		return Stream.of(BaseReasoner.RDFS, BaseReasoner.OWL_MICRO, BaseReasoner.OWL_MINI, BaseReasoner.OWL_FULL).filter(reasoner -> only.isEmpty() || only.contains(reasoner.name())).toList();
	}

	static Stream<Arguments> cases() {
		List<Arguments> all = new ArrayList<>();
		for (BaseReasoner reasoner : reasoners()) {
			for (Scenario scenario : scenarios()) {
				all.add(Arguments.of(reasoner, scenario));
			}
		}
		return all.stream();
	}

	/** The data of a repetition: the names permuted and, in the odd ones, the blocks shuffled, from the seed of the repetition. */
	private static List<String> data(Scenario scenario, BaseReasoner reasoner, int repetition) {
		Random random = new Random(104_729L * (repetition + 1) + scenario.name().hashCode());
		int worlds = reasoner == BaseReasoner.OWL_FULL ? 5 : 8;
		List<Integer> shuffled = new ArrayList<>();
		for (int i = 0; i < 64; i++) {
			shuffled.add(i);
		}
		Collections.shuffle(shuffled, random);
		int[] names = shuffled.stream().mapToInt(Integer::intValue).toArray();
		List<String> blocks = new ArrayList<>(scenario.build().blocks(new Random(random.nextLong()), names, worlds));
		blocks.removeIf(String::isEmpty);
		if (repetition % 2 == 1) {
			Collections.shuffle(blocks, random);
		}
		return blocks;
	}

	/** The properties of the switches of sharedBase that the setting does not name are cleared, so that nothing left by another test decides; the others are the business of {@link ParallelControlsIndependentTest#answers}. */
	private static Answers answers(BaseReasoner reasoner, Scenario scenario, List<String> blocks, Setting setting) {
		Map<String, String> before = new LinkedHashMap<>();
		for (String property : SHARED) {
			before.put(property, System.getProperty(property));
			String value = setting.values().get(property);
			if (value == null) {
				System.clearProperty(property);
			} else {
				System.setProperty(property, value);
			}
		}
		try {
			return ParallelControlsIndependentTest.answers(reasoner, scenario, blocks, setting);
		} finally {
			before.forEach((property, value) -> {
				if (value == null) {
					System.clearProperty(property);
				} else {
					System.setProperty(property, value);
				}
			});
		}
	}

	private static boolean same(Answers reference, Answers actual) {
		return java.util.Objects.equals(reference.error(), actual.error()) && reference.content().equals(actual.content())
			&& (!ParallelControlsIndependentTest.orderIsAsked(reference) || reference.reportOrder().equals(actual.reportOrder()));
	}

	/** Every setting answers as the controls with nothing cut: the answers of every graph, the qualifications, the report with its diagnoses of every world, the counterparts and the circles. */
	@ParameterizedTest(name = "{0}: {1}")
	@MethodSource("cases")
	void everySettingOfTheSwitchesAnswersAsTheControlsWithNothingCut(BaseReasoner reasoner, Scenario scenario) {
		synchronized (ParallelControlsIndependentTest.class) {
			List<String> problems = new ArrayList<>();
			for (int repetition = 0; repetition < REPS; repetition++) {
				List<String> blocks = data(scenario, reasoner, repetition);
				Answers reference = answers(reasoner, scenario, blocks, REFERENCE);
				for (Setting setting : SETTINGS) {
					Answers actual = answers(reasoner, scenario, blocks, setting);
					if (!same(reference, actual)) {
						problems.add("repetition " + repetition + ", " + setting.name() + ": " + ParallelControlsIndependentTest.describe(reference, actual) + "\n  data: " + String.join("", blocks).replace("\n", " "));
					}
				}
			}
			assertTrue(problems.isEmpty(), () -> problems.size() + " difference(s) from the reference, the first:\n" + problems.get(0).substring(0, Math.min(problems.get(0).length(), 6000)));
		}
	}

	/** The worlds written here do have violations in them: the diagnoses are a thing that the comparison above compares, not empty answers. */
	@ParameterizedTest(name = "{0}")
	@MethodSource("markedReasoners")
	void theWorldsWithASchemaHaveViolationsToFind(BaseReasoner reasoner) {
		synchronized (ParallelControlsIndependentTest.class) {
			int disagreements = 0;
			int total = 0;
			for (Scenario scenario : scenarios()) {
				if (!scenario.name().contains("schema") && !scenario.name().contains("restrictions")) {
					continue;
				}
				for (int repetition = 0; repetition < 2; repetition++) {
					Answers reference = answers(reasoner, scenario, data(scenario, reasoner, repetition), REFERENCE);
					assertEquals(null, reference.error(), scenario.name());
					total++;
					Set<String> rows = new java.util.TreeSet<>();
					reference.content().values().forEach(rows::addAll);
					disagreements += rows.stream().anyMatch(row -> row.contains("dec:disagreesWith") || row.contains("dec:inconsistentWorld") || row.contains("validationReport")) ? 1 : 0;
				}
			}
			assertTrue(total >= 14, "scenarios: " + total);
			assertTrue(disagreements >= total / 2, "datasets with a disagreement, an incoherent world or a report: " + disagreements + " of " + total);
		}
	}

	static Stream<Arguments> markedReasoners() {
		return Stream.of(BaseReasoner.OWL_MICRO, BaseReasoner.OWL_MINI).map(Arguments::of);
	}

	/** The test is built so that the settings are not all the same one: the list of them covers the switch off and on, the three partial switches, the check, one and several threads. */
	@Test
	void theSettingsAreDifferentFromEachOther() {
		assertEquals(SETTINGS.size(), SETTINGS.stream().map(Setting::values).distinct().count());
		assertTrue(SETTINGS.stream().anyMatch(s -> "false".equals(s.values().get("dec.opt.slicing.sharedBase"))));
		assertTrue(SETTINGS.stream().anyMatch(s -> "true".equals(s.values().get("dec.opt.slicing.sharedBase.verify"))));
	}
}
