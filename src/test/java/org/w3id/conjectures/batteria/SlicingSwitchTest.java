/*
 * SPDX-License-Identifier: MIT
 * SlicingSwitchTest.java - the slicing of the content of a world, on and off, gives the same answers of a dataset.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The switch is {@code dec.opt.slicing} (on by default since E08-T146a; the "off" runs set it to false), with {@code dec.opt.slicing.min} (the fewest data statements of a world that are cut, here very few) and
 * {@code dec.opt.slicing.slices}. A dataset of worlds that cite each other, each with many independent works and with what the cut depends on (a functional property with two values in
 * two worlds, a disjointness with an instance on each side, an enumeration of one member with a restriction on it, a restriction on a value, a chain, an inverse), is evaluated with the switch off and on by
 * the base reasoners: the whole answer (every graph, every counterpart) and the disagreements must be the same. The closures themselves are compared with the closures of the whole
 * world by {@code SlicingDifferentialTest}; here the whole evaluation is, with the worlds that receive and the controls that read them.
 */
class SlicingSwitchTest {
	private static final String SWITCH = "dec.opt.slicing";
	private static final String MIN = "dec.opt.slicing.min";
	private static final String SLICES = "dec.opt.slicing.slices";

	static {
		CheckDatasets.prepareJena();
	}

	@AfterEach
	void restore() {
		System.clearProperty(SWITCH);
		System.clearProperty(MIN);
		System.clearProperty(SLICES);
		CheckDatasets.closeAll();
	}

	/** Independent works: each has a type, a label and a link, and every ninth is in a chain with the next. */
	private static String works(String prefix, int count) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < count; i++) {
			text.append(t(":" + prefix + i + " a :Work")).append(t(":" + prefix + i + " rdfs:label \"" + prefix + i + "\"")).append(t(":" + prefix + i + " :madeBy :Artist" + (i % 7)));
			text.append(t(":" + prefix + i + " :partOf :" + prefix + (i + 1)));
		}
		return text.toString();
	}

	private static String data() {
		String schema = t(":partOf a owl:TransitiveProperty") + t(":madeBy a owl:FunctionalProperty") + t(":Painting owl:disjointWith :Sculpture") + t(":owns owl:inverseOf :ownedBy")
			+ t(":Only a owl:Class") + t(":Only owl:oneOf ( :Verona )") + t(":Local a owl:Class") + t(":Local rdfs:subClassOf :LocalRestriction") + t(":LocalRestriction a owl:Restriction")
			+ t(":LocalRestriction owl:onProperty :madeIn") + t(":LocalRestriction owl:someValuesFrom :Only") + t(":Work rdfs:subClassOf :Item") + t(":heldBy a owl:FunctionalProperty")
			+ t(":Owned rdfs:subClassOf :OwnedRestriction") + t(":OwnedRestriction a owl:Restriction") + t(":OwnedRestriction owl:onProperty :heldBy") + t(":OwnedRestriction owl:hasValue :Museum");
		return GOV + t("[] dec:checkInconsistencies true") + t(":Ann :believes :W1") + t(":Bob :supposes :W2") + t(":Cid :believes :W3")
			+ world(":W1", schema, works("a", 30), t(":x1 a :Painting"), t(":x2 a :Sculpture"), t(":Artist1 owl:sameAs :Artist9"), t(":w0 :madeBy :Artist1"), t(":w0 :madeBy :Artist2"), t(":h1 a :Owned"), t(":Museum :city :Verona"))
			+ world(":W2", schema, works("b", 30), t(":y1 a :Local"), t(":y1 :madeIn :Verona"), t(":Verona rdfs:label \"Verona\""), t(":z1 :bornIn :Verona"), t(":Ann :owns :b0"), t(":h2 a :Owned"), t(":h2 :heldBy :Other"), t(":Other :city :Padua"))
			+ world(":W3", schema, works("c", 30), t(":c0 a :Painting"), t(":c0 a :Sculpture"), t(":c1 :madeBy :Artist3"), t(":c1 :madeBy :Artist4"), t(":h3 :heldBy :Museum"));
	}

	/** Everything the dataset answers, and the disagreements and the inconsistencies, with the switch as given. */
	private static Map<String, Set<String>> answer(BaseReasoner reasoner, boolean slicing) {
		System.setProperty(SWITCH, String.valueOf(slicing));
		if (slicing) {
			System.setProperty(MIN, "6");
			System.setProperty(SLICES, "4");
		}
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
	@EnumSource(value = BaseReasoner.class, names = { "RDFS", "OWL_MICRO", "OWL_MINI", "OWL_FULL" })
	void theAnswerIsTheSameWithTheSlicingOnAndOff(BaseReasoner reasoner) {
		Map<String, Set<String>> off = answer(reasoner, false);
		// the clashes of the dataset are flagged by the OWL reasoners (RDFS does not see a disjointness)
		assertFalse(reasoner != BaseReasoner.RDFS && off.get("#disagreements").isEmpty() && off.get("#inconsistent").isEmpty(),
			"the dataset has a clash that some world flags, or the comparison is between two silent answers");
		assertEquals("", difference(off, answer(reasoner, true)), "the answer with the slicing on, " + reasoner);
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
				text.append("\n ").append(graph).append(": off has and on lacks ").append(lacks).append("; on has more ").append(more);
			}
		}
		return text.toString();
	}
}
