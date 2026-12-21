/*
 * SPDX-License-Identifier: MIT
 * SharedCounterpartsDifferentialTest.java - what is the same is made once: the levels and the pairs of the controls, the occurrences of the tree, the unions to the backend; the answers do not change.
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
 * {@code SharedLevels} compares the pairs of a level of controls once for each kind of pair, and for the levels that are the same once for each level; the system property
 * {@code dec.opt.sharedCounterparts=false} compares every pair of every level and is the reference. For every base reasoner, the default graph, every named graph, every counterpart, the report
 * and the circles are the same with the sharing ({@code true}, the default) and without it, and with {@code verify}, which compares every pair and fails when what a level or a kind of pair
 * wrote is not what the first of its key wrote (that failure is an answer too, and differs from the reference). The datasets are those of the differential tests of the cut and of the controls,
 * the random ones, those of the memory of the pair verdicts (levels that repeat the same pairs), and cases made for the sharing: many conjectural worlds that receive the reality and so repeat
 * the same worlds in as many containers, with clashes among the worlds and between them and the reality, epistemic chains, a circle entered from outside, a shared world, and levels of different
 * schema that hold the same pair. The property is read when the controls of an evaluation are made; the datasets run one after the other, as the property is global.
 *
 * <p>The extended sharing adds two switches, and the reference is now the evaluation with all three off ({@code dec.opt.sharedCounterparts=false}, {@code dec.opt.sharedTree=none}: one occurrence for every path,
 * {@code dec.opt.projectUnions=false}: the unions to the backend as they are). The modes compared with it: all on (the default), all on with the checks ({@code verify} for the levels and for the
 * projection), the sharing of the tree as it was before ({@code false}), the levels and the projection without the sharing of the tree, and the sharing of the tree alone. The datasets of the tree are
 * graphs cited by many conjectural worlds that receive the reality (so that the received citations make occurrences that are shared), epistemic ones that give to every container and are inconsistent,
 * bases that lead to a circle (not shared: the name of a circular counterpart is the chain), shared worlds of the reality and of a conjecture, declared delusions and closed values.
 */
@Tag("incrementale")
class SharedCounterpartsDifferentialTest {
	static {
		CheckDatasets.prepareJena();
	}

	private static final int SEEDS = Integer.getInteger("sharedcounterparts.seeds", 12);
	private static final String LEVELS = "dec.opt.sharedCounterparts";
	private static final String TREE = "dec.opt.sharedTree";
	private static final String PROJECTION = "dec.opt.projectUnions";

	/** One run of OWL Micro is not the same from one load to the next (see {@code PairCutDifferentialTest}): the fixed point is, so it is on for the class. */
	@BeforeAll
	static void fixedPointOn() {
		System.setProperty("dec.opt.fixedPoint", "true");
	}

	@AfterAll
	static void fixedPointOff() {
		System.clearProperty("dec.opt.fixedPoint");
	}

	/** Cases for the sharing: the same worlds in many containers, with and without a clash. */
	private static Map<String, String> ofTheSharing() {
		Map<String, String> data = new LinkedHashMap<>();
		String schema = GOV + CHECK + CLOSED_WINGS + t(":Bird owl:disjointWith :Fish");
		StringBuilder group = new StringBuilder(schema + t(":Superman :wings 2") + t(":flipper a :Bird"));
		for (int i = 1; i <= 5; i++) {
			group.append(t(":Q :supposes :W" + i)).append(world(":W" + i, t(":Lois :believes :B" + (i % 3 + 1)), t(":Perry :believes :B4"), t(":Clark :knows :K" + (i % 2 + 1))));
		}
		group.append(world(":B1", t(":flipper a :Fish"))).append(world(":B2", t(":Superman :wings 0"))).append(world(":B3", t(":Superman :wings 2"))).append(world(":B4", t(":flipper a :Bird")));
		group.append(world(":K1", t(":Jimmy :believes :B1"), t(":Superman :wings 2"))).append(world(":K2", t(":Superman :wings 0")));
		data.put("five conjectures that receive the reality, clashes between bases and with the reality", group.toString());
		StringBuilder chain = new StringBuilder(schema + t(":a :knows :E1"));
		chain.append(world(":E1", t(":b :knows :E2"), t(":Superman :wings 2"), t(":c :believes :D1"))).append(world(":E2", t(":d :knows :E3"), t(":Superman :wings 0")))
			.append(world(":E3", t(":flipper a :Fish"), t(":e :believes :D1"))).append(world(":D1", t(":flipper a :Bird"), t(":Superman :wings 2")));
		data.put("an epistemic chain with clashes and a doxastic world below", chain.toString());
		data.put("a circle entered from outside and a conjecture, with the controls",
			schema + t(":A1 :believes :w0") + world(":w0", t(":A2 :believes :g1"), t(":Superman :wings 2")) + world(":g1", t(":A3 :believes :g2"), t(":flipper a :Bird"))
				+ world(":g2", t(":A4 :believes :g1"), t(":flipper a :Fish")) + t(":X :supposes :CJ") + world(":CJ", t(":Superman :wings 0")));
		data.put("a shared world, conjectures and closed values", schema + t(":rules a dec:sharedWorld") + world(":rules", t(":Superman :wings 2")) + t(":Q :supposes :W1") + t(":Q :supposes :W2")
			+ world(":W1", t(":Lois :believes :M1"), t(":Lois :believes :M2")) + world(":W2", t(":Lois :believes :M1"), t(":Lois :believes :M2"), t(":Lois :believes :M3"))
			+ world(":M1", t(":Superman :wings 0")) + world(":M2", t(":flipper a :Fish")) + world(":M3", t(":flipper a :Bird")));
		data.put("two conjectures that cite each other and clash", schema + t(":Q :supposes :W1") + world(":W1", t(":Lois :supposes :W2"), t(":flipper a :Fish")) + world(":W2", t(":Lois :supposes :W1"), t(":flipper a :Bird")));
		return data;
	}

	/** Cases for the sharing of the occurrences of the tree: graphs cited by many conjectural worlds that receive the reality, with the controls on. */
	static Map<String, String> ofTheTree() {
		Map<String, String> data = new LinkedHashMap<>();
		String schema = GOV + CHECK + CLOSED_WINGS + t(":Bird owl:disjointWith :Fish");
		String delusional = t(":denies a dec:delusionalPredicate") + t(":deniedBy a dec:delusionalReversePredicate");
		StringBuilder cited = new StringBuilder(schema + t(":Superman :wings 2") + t(":flipper a :Bird"));
		for (int i = 1; i <= 4; i++) {
			cited.append(t(":Q :supposes :W" + i)).append(world(":W" + i, t(":Lois :believes :B" + (i % 3 + 1)), t(":Perry :knows :E" + (i % 2 + 1))));
		}
		cited.append(t(":Q :believes :B1")).append(t(":Q :believes :B2")).append(t(":Q :believes :B3")).append(t(":Q :knows :E1"));
		cited.append(world(":B1", t(":flipper a :Fish"))).append(world(":B2", t(":Superman :wings 0"))).append(world(":B3", t(":flipper a :Bird"), t(":Jimmy :believes :B1")));
		cited.append(world(":E1", t(":Superman :wings 2"), t(":Jimmy :believes :B2"))).append(world(":E2", t(":Superman :wings 0")));
		data.put("bases cited by the reality and received by four conjectures, with clashes", cited.toString());
		StringBuilder inconsistent = new StringBuilder(schema + t(":Q :supposes :W1") + t(":Q :supposes :W2") + t(":Q :supposes :W3"));
		for (int i = 1; i <= 3; i++) {
			inconsistent.append(world(":W" + i, t(":Lois :knows :Bad"), t(":Lois :believes :Fine" + (i % 2))));
		}
		inconsistent.append(world(":Bad", t(":flipper a :Bird"), t(":flipper a :Fish"))).append(world(":Fine0", t(":flipper a :Fish"))).append(world(":Fine1", t(":flipper a :Bird")));
		data.put("an inconsistent epistemic world cited inside three conjectures: each one is inconsistent", inconsistent.toString());
		StringBuilder circle = new StringBuilder(schema + t(":A1 :believes :b0") + t(":Q :believes :c0") + t(":Q :supposes :W1") + t(":Q :supposes :W2"));
		circle.append(world(":b0", t(":A2 :believes :g1"), t(":Superman :wings 2"))).append(world(":c0", t(":Superman :wings 0")))
			.append(world(":g1", t(":A3 :believes :g2"), t(":flipper a :Bird"))).append(world(":g2", t(":A4 :believes :g1"), t(":flipper a :Fish")));
		circle.append(world(":W1", t(":Lois :believes :c0"))).append(world(":W2", t(":Lois :believes :b0")));
		data.put("a base that leads to a circle, and one that does not, below two conjectures", circle.toString());
		StringBuilder rules = new StringBuilder(schema + t(":rules a dec:sharedWorld") + world(":rules", t(":Superman :wings 2")) + t(":Q :believes :B1") + t(":Q :believes :B2"));
		for (int i = 1; i <= 3; i++) {
			rules.append(t(":Q :supposes :W" + i)).append(world(":W" + i, t(":Lois :believes :B" + (i % 2 + 1)), t(":Perry :knows :E1")));
		}
		rules.append(world(":B1", t(":Superman :wings 0"))).append(world(":B2", t(":flipper a :Fish"))).append(world(":E1", t(":flipper a :Bird")));
		data.put("a shared world of the reality and bases below three conjectures", rules.toString());
		data.put("a shared world declared inside a conjecture", schema + t(":Q :believes :B1") + t(":Q :supposes :W1") + t(":Q :supposes :W2") + world(":W1", t(":rulesW a dec:sharedWorld"), t(":Lois :believes :B1"))
			+ world(":rulesW", t(":Superman :wings 2")) + world(":W2", t(":Lois :believes :B1")) + world(":B1", t(":Superman :wings 0")));
		StringBuilder delusions = new StringBuilder(schema + delusional + t(":Superman :wings 2") + t(":Lois :denies :B2") + t(":Q :believes :B1") + t(":Q :believes :B2"));
		for (int i = 1; i <= 3; i++) {
			delusions.append(t(":Q :supposes :W" + i)).append(world(":W" + i, t(":Perry :denies :B" + (i % 2 + 1)), t(":Jimmy :believes :B3")));
		}
		delusions.append(world(":B1", t(":Superman :wings 2"))).append(world(":B2", t(":Superman :wings 0"))).append(world(":B3", t(":flipper a :Fish"))).append(t(":B3 a dec:delusionalWorld"));
		data.put("declared delusions in the reality and in three conjectures, with bases cited by all", delusions.toString());
		data.put("the same graph cited as doxastic by one conjecture and as epistemic by another", schema + t(":Q :supposes :W1") + t(":Q :supposes :W2") + t(":Q :believes :B1")
			+ world(":W1", t(":Lois :believes :B1")) + world(":W2", t(":Lois :knows :B1")) + world(":B1", t(":flipper a :Fish"), t(":Superman :wings 0")));
		StringBuilder closedFor = new StringBuilder(GOV + CLOSED_WINGS + t(":Superman :wings 2"));
		for (int i = 1; i <= 4; i++) {
			closedFor.append(t(":Q :supposes :W" + i)).append(world(":W" + i, t(":Lois :believes :B" + (i % 3 + 1)), t(":Perry :knows :K" + (i % 2 + 1))));
		}
		closedFor.append(t(":Q :believes :B1")).append(t(":Q :believes :B2")).append(world(":B1", t(":Superman :wings 0"))).append(world(":B2", t(":Superman :wings 2")))
			.append(world(":B3", t(":Superman :wings 3"))).append(world(":K1", t(":Superman :wings 0"))).append(world(":K2", t(":Superman :wings 2")));
		data.put("closed values only, bases and epistemic worlds below four conjectures", closedFor.toString());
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
			for (String name : PairMemoDifferentialTest.ofTheMemory().keySet()) {
				all.add(Arguments.of(reasoner, "memory: " + name));
			}
			for (String name : ofTheSharing().keySet()) {
				all.add(Arguments.of(reasoner, "sharing: " + name));
			}
			for (String name : ofTheTree().keySet()) {
				all.add(Arguments.of(reasoner, "tree: " + name));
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
	void theSharingDoesNotChangeTheAnswers(BaseReasoner reasoner, String name) {
		synchronized (SharedCounterpartsDifferentialTest.class) {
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
			} else if (name.startsWith("memory: ")) {
				compare(reasoner, name, PairMemoDifferentialTest.ofTheMemory().get(name.substring("memory: ".length())), problems);
			} else if (name.startsWith("tree: ")) {
				compare(reasoner, name, ofTheTree().get(name.substring("tree: ".length())), problems);
			} else {
				compare(reasoner, name, ofTheSharing().get(name.substring("sharing: ".length())), problems);
			}
			assertTrue(problems.isEmpty(), problems.size() + " difference(s): " + problems.stream().limit(3).toList());
		}
	}

	/** The three switches of one run: the sharing of the levels, of the occurrences of the tree, and the projection of the unions to the backend. */
	private record Modes(String levels, String tree, String projection) {
		@Override
		public String toString() {
			return "levels " + levels + ", tree " + tree + ", projection " + projection;
		}
	}

	private static final Modes REFERENCE = new Modes("false", "none", "false");
	private static final List<Modes> COMPARED = List.of(new Modes("true", "true", "true"), new Modes("verify", "true", "verify"), new Modes("true", "false", "true"), new Modes("true", "none", "true"),
		new Modes("false", "true", "false"));

	private static void compare(BaseReasoner reasoner, String name, String data, List<String> problems) {
		Map<String, Set<String>> reference = answers(reasoner, data, REFERENCE);
		for (Modes modes : COMPARED) {
			Map<String, Set<String>> shared = answers(reasoner, data, modes);
			if (!reference.equals(shared)) {
				problems.add(name + " (" + modes + "):" + IncrementalDifferentialTest.difference(reference, shared));
			}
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

	/** Everything the dataset answers with the sharing as the modes say; an exception is an answer too. */
	private static Map<String, Set<String>> answers(BaseReasoner reasoner, String data, Modes modes) {
		System.setProperty(LEVELS, modes.levels());
		System.setProperty(TREE, modes.tree());
		System.setProperty(PROJECTION, modes.projection());
		try {
			Harness h = CheckDatasets.open(reasoner, "auto");
			h.load(data);
			return withoutLoadLabels(IncrementalDifferentialTest.everything(h));
		} catch (RuntimeException e) {
			Map<String, Set<String>> failed = new TreeMap<>();
			failed.put("exception", Set.of(e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()).replaceAll("\\s+", " ")));
			return failed;
		} finally {
			System.clearProperty(LEVELS);
			System.clearProperty(TREE);
			System.clearProperty(PROJECTION);
			CheckDatasets.closeAll();
		}
	}
}
