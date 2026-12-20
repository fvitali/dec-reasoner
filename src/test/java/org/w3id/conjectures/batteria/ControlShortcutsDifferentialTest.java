/*
 * SPDX-License-Identifier: MIT
 * ControlShortcutsDifferentialTest.java - the shortcuts of the controls do not change the answers.
 */
package org.w3id.conjectures.batteria;

import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.CHECK;
import static org.w3id.conjectures.batteria.Diagnoses.CLOSED_WINGS;
import static org.w3id.conjectures.batteria.Diagnoses.DISJOINT;
import static org.w3id.conjectures.batteria.Diagnoses.view;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3id.conjectures.batteria.RandomDatasets.Dataset;
import org.w3id.conjectures.batteria.RandomDatasets.Mix;

/**
 * The controls ask the backend and SHACL about the closure of a world and about the union of two, and do it with three shortcuts: a world whose content has
 * nothing that the backend could find invalid is not asked about; what is asked of a graph, or of two, is asked once for every content; and the backend reads a graph
 * without the axioms that it says from nothing. The system property {@code dec.controlShortcuts=false} turns all three off, and is the reference: for data with
 * controls, nested worlds, circles, declared delusion, shapes, clashes of every kind and random datasets with the identities, the default graph, every named graph, every
 * counterpart, the report and the circles are the same with the shortcuts and without them, for each of the five base reasoners.
 * The property is read when an evaluation begins, so it is false for the whole time the reference dataset works; the datasets run one after the other, as the property is global.
 */
@Tag("incrementale")
class ControlShortcutsDifferentialTest {
	static {
		CheckDatasets.prepareJena();
	}

	private static final int SEEDS = Integer.getInteger("shortcuts.seeds", 6);
	/** The shapes name their property shape: a blank node would have a new label at every load, and the reference and the dataset under test are loaded one after the other. */
	private static final String SINGLE_AUTHOR = ":PaintingShape a sh:NodeShape ; sh:targetClass :Painting ; sh:property :AuthorProperty .\n:AuthorProperty sh:path :author ; sh:maxCount 1 .\n";
	private static final String AT_LEAST_ONE = ":PaintingShape a sh:NodeShape ; sh:targetClass :Painting ; sh:property :AuthorProperty .\n:AuthorProperty sh:path :author ; sh:minCount 1 .\n";
	private static final String TWO_AUTHORS = t(":Guernica a :Painting") + t(":Guernica :author :Picasso") + t(":Guernica :author :Dali");
	private static final String BIRD_AND_FISH = DISJOINT + t(":flipper a :Bird") + t(":flipper a :Fish");

	/** The datasets that are written by hand, by what they are about. */
	static Map<String, String> handwritten() {
		Map<String, String> data = new LinkedHashMap<>();
		data.put("clashes of two views and closedFor", GOV + CHECK + CLOSED_WINGS + t(":Lois :believes :LoisView") + t(":Clark :believes :ClarkView") + t(":Dora :supposes :DoraView")
			+ world(":LoisView", DISJOINT, t(":flipper a :Bird"), t(":Superman :wings 2")) + world(":ClarkView", DISJOINT, t(":flipper a :Fish"), t(":Superman :wings 0"))
			+ view(":DoraView", "Bird"));
		data.put("worlds without anything for the backend", GOV + CHECK + t(":Lois :believes :LoisView") + t(":Clark :believes :ClarkView") + t(":Dora :supposes :DoraView")
			+ world(":LoisView", t(":Metropolis a :City")) + world(":ClarkView", t(":Smallville a :Town")) + world(":DoraView", t(":Gotham a :City")));
		data.put("a world incoherent by itself", GOV + CHECK + t(":Lois :believes :LoisView") + t(":Perry :believes :PerryView") + t(":Clark :believes :ClarkView")
			+ world(":LoisView", BIRD_AND_FISH) + view(":PerryView", "Fish") + view(":ClarkView", "Bird"));
		data.put("two epistemic worlds that clash", GOV + CHECK + t(":Alice :knows :E1") + t(":Bruno :knows :E2") + t(":Perry :supposes :Guess")
			+ world(":E1", DISJOINT, t(":flipper a :Bird")) + world(":E2", t(":flipper a :Fish")) + world(":Guess", t(":rex a :Dog")));
		data.put("a conjecture against the reality", GOV + CHECK + DISJOINT + t(":flipper a :Bird") + t(":Perry :supposes :guess") + world(":guess", t(":flipper a :Fish")));
		data.put("worlds inside worlds", GOV + CHECK + t(":Lois :believes :Outer")
			+ world(":Outer", DISJOINT, t(":flipper a :Bird"), t(":Clark :believes :Inner1"), t(":Dora :believes :Inner2"), t(":Eve :supposes :Inner3"))
			+ view(":Inner1", "Bird") + view(":Inner2", "Fish") + view(":Inner3", "Fish"));
		data.put("circles with a schema in each world", GOV + CHECK + t(":P1 :believes :W1") + t(":P2 :supposes :W2") + t(":P3 :believes :W3")
			+ world(":W1", DISJOINT, t(":a1 a :Bird"), t(":Q :supposes :W2"), t(":Q :believes :W3")) + world(":W2", DISJOINT, t(":a2 a :Fish"), t(":Q :believes :W1"), t(":Q :believes :W3"))
			+ world(":W3", t(":a3 a :Bird"), t(":Q :believes :W1"), t(":Q :supposes :W2")));
		data.put("circles with nothing for the backend", GOV + CHECK + t(":P1 :believes :W1") + t(":P2 :supposes :W2") + t(":P3 :believes :W3")
			+ world(":W1", t(":a1 a :Bird"), t(":Q :supposes :W2"), t(":Q :believes :W3")) + world(":W2", t(":a2 a :Fish"), t(":Q :believes :W1"), t(":Q :believes :W3"))
			+ world(":W3", t(":a3 a :Bird"), t(":Q :believes :W1"), t(":Q :supposes :W2")));
		data.put("declared delusion and delusional predicates", GOV + CHECK + t(":Superman :canFly true") + t(":denies a dec:delusionalPredicate") + t(":deniedBy a dec:delusionalReversePredicate")
			+ t(":Lois :believes :denied") + t(":denied a dec:delusionalWorld") + world(":denied", t(":Superman :canFly true"))
			+ t(":LoisLane :denies :refused") + world(":refused", t(":Superman :canFly true")) + t(":rumor :deniedBy :Jimmy") + world(":rumor", t(":Superman :canFly false"))
			+ t(":Alice :knows :archive") + t(":archive a dec:delusionalWorld") + world(":archive", t(":Clark :worksAt :Planet")));
		data.put("shapes in worlds, in the default graph and in a shared world", GOV + CHECK + SINGLE_AUTHOR + t(":rules a dec:sharedWorld") + world(":rules", AT_LEAST_ONE)
			+ t(":Lois :believes :LoisView") + t(":Perry :supposes :PerryView") + t(":Alice :knows :archive") + world(":LoisView", TWO_AUTHORS) + world(":PerryView", t(":Guernica :author :Dali"))
			+ world(":archive", t(":Guernica a :Painting"), t(":Guernica :author :Picasso")));
		data.put("a shape violated by the reality", GOV + CHECK + SINGLE_AUTHOR + TWO_AUTHORS + t(":Lois :believes :LoisView") + world(":LoisView", t(":Guernica :author :Velazquez")));
		data.put("what only a datatype or a range finds", GOV + CHECK + t(":year rdfs:range xsd:integer") + t(":Lois :believes :LoisView") + t(":Clark :believes :ClarkView")
			+ world(":LoisView", t(":Guernica :year \"1937\"^^xsd:integer")) + world(":ClarkView", t(":Guernica :year \"unknown\"")));
		data.put("a literal that is not well formed", GOV + CHECK + t(":Lois :believes :LoisView") + t(":Clark :believes :ClarkView")
			+ world(":LoisView", t(":Guernica :year \"abc\"^^xsd:integer")) + world(":ClarkView", t(":Guernica :year \"1937\"^^xsd:integer")));
		data.put("a functional property, identities and cardinality", GOV + CHECK + t(":Lois :believes :LoisView") + t(":Clark :believes :ClarkView") + t(":Perry :supposes :PerryView")
			+ world(":LoisView", t(":wings a owl:FunctionalProperty"), t(":wings a owl:DatatypeProperty"), t(":Superman :wings 2"))
			+ world(":ClarkView", t(":Superman :wings 0"), t(":Kal owl:sameAs :Superman")) + world(":PerryView", t(":Kal owl:differentFrom :Superman")));
		data.put("a verbatim and a shared world", GOV + CHECK + CLOSED_WINGS + t(":archive a dec:sharedWorld") + world(":archive", t(":Superman :wings 2")) + world(":rumor", t(":Superman :wings 0"))
			+ t(":Lois :quotes :quote") + world(":quote", BIRD_AND_FISH) + t(":quote dec:checkInconsistencies true"));
		data.put("one world asked", GOV + t(":Lois :believes :LoisView") + t(":Clark :believes :ClarkView") + view(":LoisView", "Bird") + view(":ClarkView", "Fish") + t(":LoisView dec:checkInconsistencies true"));
		return data;
	}

	static Stream<Arguments> configurations() {
		List<Arguments> all = new ArrayList<>();
		for (BaseReasoner reasoner : BaseReasoner.values()) {
			for (String name : handwritten().keySet()) {
				all.add(Arguments.of(reasoner, name));
			}
			for (Mix mix : Mix.values()) {
				all.add(Arguments.of(reasoner, "random " + mix));
			}
		}
		return all.stream();
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("configurations")
	void theShortcutsDoNotChangeTheAnswers(BaseReasoner reasoner, String name) {
		synchronized (ControlShortcutsDifferentialTest.class) {
			List<String> problems = new ArrayList<>();
			if (name.startsWith("random ")) {
				Mix mix = Mix.valueOf(name.substring("random ".length()));
				for (long seed = 0; seed < SEEDS; seed++) {
					Dataset random = IncrementalDifferentialTest.dataOf(mix, true, seed);
					String data = GOV + CHECK + t(":C0 owl:disjointWith :C1") + t(":i0 a :C0") + IncrementalDifferentialTest.trig(random.pieces);
					compare(reasoner, "seed " + seed, data, problems);
				}
			} else {
				compare(reasoner, name, handwritten().get(name), problems);
			}
			org.junit.jupiter.api.Assertions.assertTrue(problems.isEmpty(), problems.size() + " difference(s): " + problems.stream().limit(3).toList());
		}
	}

	private static void compare(BaseReasoner reasoner, String name, String data, List<String> problems) {
		Map<String, Set<String>> normal = answers(reasoner, data, true);
		Map<String, Set<String>> reference = answers(reasoner, data, false);
		if (!reference.equals(normal)) {
			problems.add(name + ":" + IncrementalDifferentialTest.difference(reference, normal));
		}
	}

	/** The label of the blank node that a load makes of {@code [] dec:checkInconsistencies true} is new at every load: two loads of the same data are never equal with it. */
	private static Map<String, Set<String>> withoutLoadLabels(Map<String, Set<String>> answers) {
		Map<String, Set<String>> kept = new TreeMap<>();
		answers.forEach((graph, rows) -> {
			Set<String> shown = new java.util.TreeSet<>();
			rows.forEach(row -> shown.add(row.replaceAll("_:[0-9a-fA-F]{8}-[0-9a-fA-F-]{27}", "_:loaded")));
			kept.put(graph, shown);
		});
		return kept;
	}

	/** Everything the dataset answers, with the shortcuts as they are by default or off; an exception is an answer too. */
	private static Map<String, Set<String>> answers(BaseReasoner reasoner, String data, boolean shortcuts) {
		if (!shortcuts) {
			System.setProperty("dec.controlShortcuts", "false");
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
			System.clearProperty("dec.controlShortcuts");
			CheckDatasets.closeAll();
		}
	}
}
