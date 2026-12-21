/*
 * SPDX-License-Identifier: MIT
 * ProjectUnionsVocabularyTest.java - the counterexamples of the independent review of the extended sharing (the projection of the unions and the vocabulary of RDF, RDFS and OWL): the answers are those of every switch off.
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ProjectUnionsVocabularyTest {
	static {
		CheckDatasets.prepareJena();
	}

	@BeforeAll
	static void fixedPointOn() {
		System.setProperty("dec.opt.fixedPoint", "true");
	}

	@AfterAll
	static void fixedPointOff() {
		System.clearProperty("dec.opt.fixedPoint");
	}

	static Map<String, String> cases() {
		Map<String, String> data = new LinkedHashMap<>();
		String schema = GOV + CHECK + CLOSED_WINGS + t(":Bird owl:disjointWith :Fish");
		String delusional = t(":denies a dec:delusionalPredicate") + t(":deniedBy a dec:delusionalReversePredicate");
		// §8: rdf:type has a domain: the typing rdf:Property that rule rdf4 gives to an inert predicate puts it in the domain (no generic term named)
		data.put("P8 rdf:type domain", GOV + CHECK + t(":agent1 :believes :W1") + t(":agent2 :believes :W2")
			+ world(":W1", t("rdf:type rdfs:domain :C"), t(":C owl:disjointWith :D"), t(":friend1 :believes :Z1"))
			+ world(":W2", t("rdf:type rdfs:domain :D"), t(":friend2 :believes :Z2"))
			+ world(":Z1", t(":x :p :y")) + world(":Z2", t(":x :p :z")));
		// §8: the same with the predicate typed through rdfs:range of rdf:type (rdf:Property in a class) and a disjointness on rdf:Property's members by a restriction
		data.put("P8 rdf:type domain, conjectures", GOV + CHECK + t(":Q :supposes :W1") + t(":Q :supposes :W2")
			+ world(":W1", t("rdf:type rdfs:domain :C"), t(":C owl:disjointWith :D"), t(":friend1 :believes :Z1"))
			+ world(":W2", t("rdf:type rdfs:domain :D"), t(":friend2 :knows :Z2"))
			+ world(":Z1", t(":x :p :y")) + world(":Z2", t(":x :p :z")));
		// §8: a cognitive predicate of the RDFS vocabulary, which an axiom of the backend (not the data) makes a subproperty: rdfs:isDefinedBy subPropertyOf rdfs:seeAlso
		data.put("P8 axiom isDefinedBy", GOV + CHECK + t("rdfs:isDefinedBy a dec:doxasticPredicate") + t(":agent1 :believes :W1") + t(":agent2 :believes :W2")
			+ world(":W1", t("rdfs:seeAlso rdfs:domain :C"), t(":C owl:disjointWith :D"), t(":x a :D"))
			+ world(":W2", t(":x rdfs:isDefinedBy :Z")) + world(":Z", t(":a :p :b")));
		// the same with the other vocabulary a rule applies to the types it derives for the predicate (no generic term of the first four named)
		data.put("T145 rdf:type range", GOV + CHECK + t(":Q :supposes :W1") + t(":Q :supposes :W2")
			+ world(":W1", t("rdf:type rdfs:range :C"), t(":C owl:disjointWith :D"), t(":friend1 :believes :Z1"))
			+ world(":W2", t("rdf:type rdfs:range :D"), t(":friend2 :knows :Z2")) + world(":Z1", t(":x :p :y")) + world(":Z2", t(":x :p :z")));
		data.put("T145 rdf:type subPropertyOf", GOV + CHECK + t(":Q :supposes :W1") + t(":Q :supposes :W2")
			+ world(":W1", t("rdf:type rdfs:subPropertyOf :hasKind"), t(":hasKind rdfs:domain :C"), t(":C owl:disjointWith :D"), t(":friend1 :believes :Z1"))
			+ world(":W2", t(":hasKind rdfs:domain :D"), t("rdf:type rdfs:subPropertyOf :hasKind"), t(":friend2 :knows :Z2")) + world(":Z1", t(":x :p :y")) + world(":Z2", t(":x :p :z")));
		data.put("T145 owl:onProperty rdf:type", GOV + CHECK + t(":Q :supposes :W1") + t(":Q :supposes :W2")
			+ world(":W1", t(":r owl:onProperty rdf:type"), t(":r owl:maxCardinality 1"), t(":friend1 :believes :Z1"))
			+ world(":W2", t(":friend2 :knows :Z2")) + world(":Z1", t(":x :p :y")) + world(":Z2", t(":x :p :z")));
		data.put("T145 rdfs:Class domain", GOV + CHECK + t(":Q :supposes :W1") + t(":Q :supposes :W2")
			+ world(":W1", t(":friend1 :believes :Z1"), t("rdfs:Class rdfs:subClassOf :C"), t(":C owl:disjointWith :D"))
			+ world(":W2", t(":friend2 :knows :Z2"), t("owl:Class rdfs:subClassOf :D")) + world(":Z1", t(":x :p :y")) + world(":Z2", t(":x :p :z")));
		data.put("T145 owl:ObjectProperty as object", GOV + CHECK + t(":Q :supposes :W1") + t(":Q :supposes :W2")
			+ world(":W1", t(":friend1 :believes :Z1"), t(":C rdfs:subClassOf owl:ObjectProperty"), t(":C owl:disjointWith :D"))
			+ world(":W2", t(":friend2 :knows :Z2"), t(":D rdfs:subClassOf owl:ObjectProperty")) + world(":Z1", t(":x :p :y")) + world(":Z2", t(":x :p :z")));
		// §8: the focus only: two doxastic worlds whose union is invalid anyway, the inert predicate typed by the domain of rdf:type
		data.put("P8 focus only", GOV + CHECK + t(":agent1 :believes :W1") + t(":agent2 :believes :W2")
			+ world(":W1", t("rdf:type rdfs:domain :C"), t(":C owl:disjointWith :D"), t(":x a :D"), t(":friend1 :knows :Z1"))
			+ world(":W2", t(":y a :E")) + world(":Z1", t(":x :p :y")));
		// §9: a received doxastic citation and a written conjectural one of the same graph in a conjecture
		data.put("P9 type grows: written supposes + received believes", schema + t(":flipper a :Bird") + t(":Q :believes :B") + t(":Q :supposes :W")
			+ world(":W", t(":Lois :supposes :B")) + world(":B", t(":flipper a :Fish")));
		data.put("P9 type grows through an epistemic child", schema + t(":flipper a :Bird") + t(":Q :believes :B") + t(":Q :supposes :W")
			+ world(":W", t(":Lois :knows :E")) + world(":E", t(":Z :supposes :B")) + world(":B", t(":flipper a :Fish")));
		data.put("P9 type grows through a received epistemic of the reality", schema + t(":flipper a :Bird") + t(":Q :knows :E") + t(":Q :supposes :W")
			+ world(":W", t(":Lois :supposes :B")) + world(":E", t(":Z :believes :B")) + world(":B", t(":flipper a :Fish")));
		// §9: a shared world declared inside a doxastic world that the reality and a conjecture both cite
		data.put("P9 shared declared inside a shared occurrence", schema + t(":Q :believes :B") + t(":Q :supposes :W")
			+ world(":B", t(":R a dec:sharedWorld"), t(":Lois :believes :C1"), t(":Lois :believes :R")) + world(":R", t(":Superman :wings 2")) + world(":C1", t(":Superman :wings 0"))
			+ world(":W", t(":Perry :believes :C1")));
		// §9: an epistemic world cited by the reality and by a doxastic world the reality cites; delusions declared about it
		data.put("P9 epistemic in reality and in a doxastic, declared delusional", schema + delusional + t(":Superman :wings 2") + t(":Q :knows :E") + t(":Q :believes :D")
			+ t(":Q :supposes :W") + world(":D", t(":Lois :knows :E"), t(":Lois :denies :E"), t(":Superman :wings 0"))
			+ world(":E", t(":Superman :wings 3"), t(":Jimmy :believes :F")) + world(":F", t(":Superman :wings 2"))
			+ world(":W", t(":Perry :denies :E"), t(":Perry :believes :D")));
		// §9: the same graph epistemic and doxastic in one context, epistemic only in another
		data.put("P9 two types in one context", schema + t(":Q :knows :E") + t(":Q :believes :E") + t(":Q :believes :D") + t(":Q :supposes :W")
			+ world(":D", t(":Lois :knows :E"), t(":flipper a :Bird")) + world(":E", t(":flipper a :Fish")) + world(":W", t(":Perry :knows :E")));
		// §9: closedFor only, a shared world of the reality and a doxastic world cited by the reality and by a conjecture that clashes with it
		data.put("P9 closedFor with a shared world of the reality", GOV + CLOSED_WINGS + t(":rules a dec:sharedWorld") + world(":rules", t(":Superman :wings 2"))
			+ t(":Q :believes :B") + t(":Q :supposes :W") + world(":B", t(":Superman :wings 0"), t(":Lois :knows :K")) + world(":K", t(":Superman :wings 4"))
			+ world(":W", t(":Perry :believes :B"), t(":Superman :wings 5")));
		// §9: an epistemic world that is a sibling of the doxastic one that cites it (the identity case of §9.3 C), with closedFor
		data.put("P9 epistemic sibling and own child", GOV + CLOSED_WINGS + CHECK + t(":Bird owl:disjointWith :Fish") + t(":Q :knows :K") + t(":Q :knows :W2")
			+ world(":W2", t(":Lois :knows :K"), t(":Superman :wings 1")) + world(":K", t(":Superman :wings 2"), t(":flipper a :Fish")) + t(":flipper a :Bird"));
		// §9: an identity in a conjecture, with a doxastic world cited by the reality and by the conjecture
		data.put("P9 identity in a conjecture", schema + t(":Superman :wings 2") + t(":Q :believes :B") + t(":Q :supposes :W")
			+ world(":W", t(":Superman owl:sameAs :Clark"), t(":Lois :believes :B"), t(":Lois :knows :E")) + world(":B", t(":Clark :wings 0"))
			+ world(":E", t(":Clark :wings 3")));
		// §9: a world asked by name that is cited by the reality and by a conjecture
		data.put("P9 asked by name", GOV + t(":B dec:checkInconsistencies true") + t(":Bird owl:disjointWith :Fish") + t(":flipper a :Bird") + t(":Q :believes :B") + t(":Q :supposes :W")
			+ world(":W", t(":Lois :believes :B"), t(":flipper a :Fish")) + world(":B", t(":flipper a :Fish")));
		return data;
	}

	static Stream<Arguments> configurations() {
		List<Arguments> all = new ArrayList<>();
		for (String r : System.getProperty("projection.reasoners", "OWL_MICRO,RDFS").split(",")) {
			BaseReasoner reasoner = BaseReasoner.valueOf(r);
			for (String name : cases().keySet()) {
				if (!name.matches(System.getProperty("projection.cases", ".*"))) {
					continue;
				}
				all.add(Arguments.of(reasoner, name));
			}
		}
		return all.stream();
	}

	private record Modes(String levels, String tree, String projection, String memo) {
	}

	private static final Modes REFERENCE = new Modes("false", "none", "false", "false");
	private static final List<Modes> COMPARED = List.of(new Modes("true", "true", "true", "true"), new Modes("true", "none", "false", "true"), new Modes("false", "true", "false", "false"),
		new Modes("false", "none", "true", "false"), new Modes("verify", "true", "verify", "true"));

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("configurations")
	void sameAnswers(BaseReasoner reasoner, String name) {
		synchronized (ProjectUnionsVocabularyTest.class) {
			String data = cases().get(name);
			Map<String, Set<String>> reference = answers(reasoner, data, REFERENCE);
			List<String> problems = new ArrayList<>();
			if (Boolean.getBoolean("projection.dump")) {
				reference.forEach((g, rows) -> System.out.println("DUMP REF " + g + " " + rows));
				answers(reasoner, data, COMPARED.get(0)).forEach((g, rows) -> System.out.println("DUMP ON " + g + " " + rows));
			}
			for (Modes modes : COMPARED) {
				Map<String, Set<String>> other = answers(reasoner, data, modes);
				if (!reference.equals(other)) {
					problems.add(modes + ":" + IncrementalDifferentialTest.difference(reference, other));
				}
			}
			System.out.println("PROJECTION " + reasoner + " | " + name + " | " + (problems.isEmpty() ? "SAME" : "DIFF " + problems));
			assertTrue(problems.isEmpty(), problems.toString());
		}
	}

	private static Map<String, Set<String>> answers(BaseReasoner reasoner, String data, Modes modes) {
		System.setProperty("dec.opt.sharedCounterparts", modes.levels());
		System.setProperty("dec.opt.sharedTree", modes.tree());
		System.setProperty("dec.opt.projectUnions", modes.projection());
		System.setProperty("dec.opt.pairMemo", modes.memo());
		try {
			Harness h = CheckDatasets.open(reasoner, "auto");
			h.load(data);
			Map<String, Set<String>> kept = new TreeMap<>();
			IncrementalDifferentialTest.everything(h).forEach((graph, rows) -> {
				Set<String> shown = new TreeSet<>();
				rows.forEach(row -> shown.add(row.replaceAll("_:[0-9a-fA-F]{8}-[0-9a-fA-F-]{27}", "_:loaded")));
				kept.put(graph, shown);
			});
			return kept;
		} catch (RuntimeException e) {
			Map<String, Set<String>> failed = new TreeMap<>();
			failed.put("exception", Set.of(e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()).replaceAll("\\s+", " ")));
			return failed;
		} finally {
			System.clearProperty("dec.opt.sharedCounterparts");
			System.clearProperty("dec.opt.sharedTree");
			System.clearProperty("dec.opt.projectUnions");
			System.clearProperty("dec.opt.pairMemo");
			CheckDatasets.closeAll();
		}
	}
}
