/*
 * SPDX-License-Identifier: MIT
 * PairMemoDifferentialTest.java - the memory of the pair verdicts does not change the answers.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.CHECK;
import static org.w3id.conjectures.batteria.Diagnoses.CLOSED_WINGS;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3id.conjectures.batteria.RandomDatasets.Dataset;
import org.w3id.conjectures.batteria.RandomDatasets.Mix;

/**
 * {@code PairMemo} remembers, by the content of the cores of two worlds, the verdict of the cut ({@code PairCut}) and the clashes of the closed values. The system property
 * {@code dec.opt.pairMemo=false} turns it off and is the reference: for every base reasoner, the default graph, every named graph, every counterpart, the report and the circles are the
 * same with the memory and without it, on the datasets of {@code PairCutDifferentialTest} (hubs that carry a clash and hubs that do not, random worlds), of
 * {@code ControlShortcutsDifferentialTest} (every kind of control, nested worlds, circles), the random datasets of the batteries, and cases made for the memory: many worlds of the same content
 * under different names, worlds that receive the reality (conjectures) so that the same pair of contents turns up in several levels, and levels of different schema that hold the same pair.
 * The property is read when the controls of an evaluation are made; the datasets run one after the other, as the property is global.
 */
@Tag("incrementale")
class PairMemoDifferentialTest {
	static {
		CheckDatasets.prepareJena();
	}

	private static final int SEEDS = Integer.getInteger("pairmemo.seeds", 12);

	/** One run of OWL Micro is not the same from one load to the next (see {@code PairCutDifferentialTest}): the fixed point is, so it is on for the class. */
	@BeforeAll
	static void fixedPointOn() {
		System.setProperty("dec.opt.fixedPoint", "true");
	}

	@AfterAll
	static void fixedPointOff() {
		System.clearProperty("dec.opt.fixedPoint");
	}

	/** Cases for the memory: the same contents under many names, conjectures that receive the reality, the same pair in levels of different schema, closed values repeated. */
	static Map<String, String> ofTheMemory() {
		Map<String, String> data = new LinkedHashMap<>();
		StringBuilder copies = new StringBuilder(GOV + CHECK + CLOSED_WINGS + t(":Bird owl:disjointWith :Fish"));
		for (int i = 1; i <= 6; i++) {
			copies.append(t(":P" + i + " :believes :C" + i)).append(world(":C" + i, i % 3 == 0 ? t(":Superman :wings 0") : t(":Superman :wings 2"), i % 2 == 0 ? t(":flipper a :Bird") : t(":flipper a :Fish")));
		}
		data.put("six worlds of three contents", copies.toString());
		StringBuilder received = new StringBuilder(GOV + CHECK + CLOSED_WINGS + t(":Bird owl:disjointWith :Fish") + t(":Superman :wings 2") + t(":flipper a :Bird"));
		for (int i = 1; i <= 4; i++) {
			received.append(t(":Q :supposes :W" + i));
			received.append(world(":W" + i, t(":Lois :believes :B" + (i % 2 + 1)), t(":Perry :believes :B3")));
		}
		received.append(world(":B1", t(":flipper a :Fish"), t(":Superman :wings 2"))).append(world(":B2", t(":flipper a :Bird"), t(":Superman :wings 0"))).append(world(":B3", t(":flipper a :Fish")));
		data.put("conjectures that receive the reality", received.toString());
		String functional = t(":wings a owl:FunctionalProperty");
		data.put("the same pair in a level of schema and in one without", GOV + CHECK + t(":Alice :believes :Outer") + t(":Bob :believes :Other")
			+ world(":Outer", t(":Carl :believes :X1"), t(":Carl :believes :X2"), t(":Carl :believes :X3")) + world(":Other", t(":Carl :believes :X1"), t(":Carl :believes :X2"), functional)
			+ world(":X1", t(":Superman :wings 2")) + world(":X2", t(":Superman :wings 0")) + world(":X3", t(":flipper a :Fish")));
		data.put("closed values, a nested level and a shared world", GOV + CHECK + CLOSED_WINGS + t(":rules a dec:sharedWorld") + world(":rules", t(":Superman :wings 2"))
			+ t(":Lois :believes :L1") + world(":L1", t(":Clark :believes :M1"), t(":Clark :believes :M2"), t(":Clark :believes :M3")) + t(":Jimmy :believes :L2")
			+ world(":L2", t(":Clark :believes :M1"), t(":Clark :believes :M2")) + world(":M1", t(":Superman :wings 2")) + world(":M2", t(":Superman :wings 0")) + world(":M3", t(":Superman :wings 2")));
		return data;
	}

	static Stream<Arguments> configurations() {
		List<Arguments> all = new ArrayList<>();
		for (BaseReasoner reasoner : BaseReasoner.values()) {
			for (String name : PairCutDifferentialTest.handwritten().keySet()) {
				all.add(Arguments.of(reasoner, "pair cut: " + name));
			}
			for (String name : ControlShortcutsDifferentialTest.handwritten().keySet()) {
				all.add(Arguments.of(reasoner, "controls: " + name));
			}
			for (String name : ofTheMemory().keySet()) {
				all.add(Arguments.of(reasoner, "memory: " + name));
			}
			all.add(Arguments.of(reasoner, "random worlds"));
			for (Mix mix : Mix.values()) {
				all.add(Arguments.of(reasoner, "random " + mix));
			}
		}
		return all.stream();
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("configurations")
	void theMemoryDoesNotChangeTheAnswers(BaseReasoner reasoner, String name) {
		synchronized (PairMemoDifferentialTest.class) {
			List<String> problems = new ArrayList<>();
			if (name.equals("random worlds")) {
				for (long seed = 0; seed < SEEDS; seed++) {
					compare(reasoner, "seed " + seed, PairCutDifferentialTest.random(seed), problems);
				}
			} else if (name.startsWith("random ")) {
				Mix mix = Mix.valueOf(name.substring("random ".length()));
				for (long seed = 0; seed < SEEDS / 2; seed++) {
					Dataset dataset = IncrementalDifferentialTest.dataOf(mix, true, seed);
					compare(reasoner, "seed " + seed, GOV + CHECK + t(":C0 owl:disjointWith :C1") + t(":i0 a :C0") + IncrementalDifferentialTest.trig(dataset.pieces), problems);
				}
			} else if (name.startsWith("pair cut: ")) {
				compare(reasoner, name, PairCutDifferentialTest.handwritten().get(name.substring("pair cut: ".length())).data(), problems);
			} else if (name.startsWith("controls: ")) {
				compare(reasoner, name, ControlShortcutsDifferentialTest.handwritten().get(name.substring("controls: ".length())), problems);
			} else {
				compare(reasoner, name, ofTheMemory().get(name.substring("memory: ".length())), problems);
			}
			assertTrue(problems.isEmpty(), problems.size() + " difference(s): " + problems.stream().limit(3).toList());
		}
	}

	private static void compare(BaseReasoner reasoner, String name, String data, List<String> problems) {
		Map<String, Set<String>> reference = answers(reasoner, data, false);
		Map<String, Set<String>> normal = answers(reasoner, data, true);
		if (!reference.equals(normal)) {
			problems.add(name + ":" + IncrementalDifferentialTest.difference(reference, normal));
		}
	}

	/** The label of the blank node that a load makes of {@code [] dec:checkInconsistencies true} is new at every load: two loads of the same data are never equal with it. */
	private static Map<String, Set<String>> withoutLoadLabels(Map<String, Set<String>> answers) {
		Map<String, Set<String>> kept = new TreeMap<>();
		answers.forEach((graph, rows) -> {
			Set<String> shown = new TreeSet<>();
			rows.forEach(row -> shown.add(row.replaceAll("_:[0-9a-fA-F]{8}-[0-9a-fA-F-]{27}", "_:loaded")));
			kept.put(graph, shown);
		});
		return kept;
	}

	/** Everything the dataset answers, with the memory as it is by default or off; an exception is an answer too. */
	private static Map<String, Set<String>> answers(BaseReasoner reasoner, String data, boolean memory) {
		if (!memory) {
			System.setProperty("dec.opt.pairMemo", "false");
		}
		try {
			Harness h = CheckDatasets.open(reasoner, "auto");
			h.load(data);
			return withoutLoadLabels(IncrementalDifferentialTest.everything(h));
		} catch (RuntimeException e) {
			Map<String, Set<String>> failed = new TreeMap<>();
			failed.put("exception", Set.of(e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()).replaceAll("\\s+", " ")));
			return failed;
		} finally {
			System.clearProperty("dec.opt.pairMemo");
			CheckDatasets.closeAll();
		}
	}
}
