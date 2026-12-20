/*
 * SPDX-License-Identifier: MIT
 * DeletionScenarios.java - catalog of the deletion scenarios of the differential test.
 */
package org.w3id.conjectures.batteria;

import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.P;
import static org.w3id.conjectures.batteria.Data.Q;
import static org.w3id.conjectures.batteria.Data.f2;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Profile.I0;
import static org.w3id.conjectures.batteria.Profile.IO;
import static org.w3id.conjectures.batteria.Profile.IR;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.Rule;

/**
 * Each scenario is: the data, one or more ways of deleting X (DELETE DATA, DELETE WHERE, CLEAR, DROP), and the
 * profiles where it applies. {@link #runs()} multiplies them by profile and by "query between load and deletion"
 * (category 4 of the task). The oracle is differential and lives in {@code DeletionBatteryTest}.
 *
 * <p>Categories: 1 ordinary triples, 2 DEC triples, 3 DEC worlds. Codes are
 * {@code DEL-<category>-<nn>-<name>.<form>.<q|noq>}.
 */
final class DeletionScenarios {
	/** Every profile of the battery without validation. */
	private static final List<Profile> ALL = List.of(I0, IR, IO);
	/** The profiles with RDFS inference. */
	private static final List<Profile> RDFS = List.of(IR, IO);
	/** Opens a dataset with the reasoner of the profile. */
	private static final Function<Profile, Harness> STANDARD = Harness::fresh;

	/**
	 * One scenario: data, deletion forms by name (an update each), profiles, how to open a dataset.
	 *
	 * @param id the identifier
	 * @param data the TriG data
	 * @param deletions the deletion forms
	 * @param profiles the profiles the scenario runs in
	 * @param opener how a dataset is opened
	 */
	record Scenario(String id, String data, Map<String, String> deletions, List<Profile> profiles,
			Function<Profile, Harness> opener) {
	}

	/**
	 * One execution of the differential test.
	 *
	 * @param scenario the scenario
	 * @param on the profile the run uses
	 * @param form the deletion form
	 * @param queryBetween whether a query separates load and deletion
	 */
	record Run(Scenario scenario, Profile on, String form, boolean queryBetween) implements CaseKey {
		@Override
		public String code() {
			return "DEL-" + scenario.id() + "." + form + "." + (queryBetween ? "q" : "noq");
		}

		@Override
		public String profile() {
			return on.name();
		}

		@Override
		public String toString() {
			return code() + " [" + on + "]";
		}
	}

	/** Static holder, not instantiable. */
	private DeletionScenarios() {
	}

	/**
	 * DELETE DATA of the quads written in TriG.
	 *
	 * @param trig TriG text; the default prefixes are available
	 * @return the resulting text
	 */
	private static String data(String trig) {
		return "DELETE DATA {\n" + String.join("", Fixtures.quadBlocks(trig)) + "}";
	}

	/**
	 * The deletion forms of a scenario, by name.
	 *
	 * @param nameAndUpdate alternating form names and SPARQL updates
	 * @return the forms in order
	 */
	private static Map<String, String> forms(String... nameAndUpdate) {
		Map<String, String> forms = new LinkedHashMap<>();
		for (int i = 0; i < nameAndUpdate.length; i += 2) {
			forms.put(nameAndUpdate[i], nameAndUpdate[i + 1]);
		}
		return forms;
	}

	/**
	 * A scenario that opens the standard dataset.
	 *
	 * @param id the identifier
	 * @param data the TriG data
	 * @param deletions the deletion forms
	 * @param profiles the profiles it runs in
	 * @return the scenario
	 */
	private static Scenario scenario(String id, String data, Map<String, String> deletions, List<Profile> profiles) {
		return new Scenario(id, data, deletions, profiles, STANDARD);
	}

	/**
	 * A classic reification of p with a governing triple.
	 *
	 * @param node the reification node name
	 * @param governing the governing triple
	 * @return the TriG text
	 */
	private static String reified(String node, String governing) {
		return t(":" + node + " a rdf:Statement") + t(":" + node + " rdf:subject :item") + t(":" + node + " rdf:predicate :p")
			+ t(":" + node + " rdf:object :v") + t(governing);
	}

	/**
	 * A dataset whose backend is the test rule that makes p promote {@code Zed knows Gnew}.
	 *
	 * @param profile ignored: the backend is the rule
	 * @return the harness
	 */
	private static Harness withPromotionRule(Profile profile) {
		GenericRuleReasoner rule = new GenericRuleReasoner(Rule.parseRules(
			"[promote: (?x <urn:example:p> <urn:example:v>) -> (<urn:example:Zed> <urn:example:knows> <urn:example:Gnew>)]"));
		rule.setMode(GenericRuleReasoner.FORWARD_RETE);
		return Harness.withReasoner(IR, rule, "test rule: p promotes Zed knows Gnew (forward rule, no RDFS)");
	}

	/** The closedFor declaration on {@code :value}. */
	private static final String CLOSED_FOR = "rdf:subject dec:closedFor :value";
	/** Two independent worlds holding different values of the closed predicate. */
	private static final String TWO_VALUES = GOV + t(CLOSED_FOR) + t(":X :believes :G1") + t(":Y :believes :G2")
		+ world(":G1", t(":item :value :a")) + world(":G2", t(":item :value :b"));
	/** A world whose value differs from the one in R, so that the control derives a delusion. */
	private static final String DERIVED = GOV + t(CLOSED_FOR) + t(":item :value :a") + t(":Alice :believes :Gb")
		+ world(":Gb", t(":item :value :b"));

	/**
	 * The scenarios, in category order.
	 *
	 * @return the resulting list
	 */
	static List<Scenario> scenarios() {
		List<Scenario> s = new ArrayList<>();
		// 1. ordinary triples
		s.add(scenario("1-01-realta-una-tripla", t(":a :p :b") + t(":c :p :d"),
			forms("data", data(t(":a :p :b")), "where", "DELETE WHERE { :a :p ?o }"), ALL));
		s.add(scenario("1-02-mondo-una-tripla", world(":g", t(":a :p :b"), t(":c :p :d")),
			forms("data", data(world(":g", t(":a :p :b"))), "where", "DELETE WHERE { GRAPH :g { :a :p ?o } }"), ALL));
		s.add(scenario("1-03-rdfs-realta-tolgo-lo-schema", t(P) + f2(),
			forms("data", data(t(":q rdfs:subPropertyOf :t")), "where", "DELETE WHERE { :q rdfs:subPropertyOf ?x }"), RDFS));
		s.add(scenario("1-04-rdfs-realta-supporto-alternativo", t(P) + t(":item :q2 :v") + f2() + t(":q2 rdfs:subPropertyOf :t"),
			forms("data", data(t(P)), "where", "DELETE WHERE { :item :p ?o }"), RDFS));
		s.add(scenario("1-05-rdfs-mondo-tolgo-il-dato", GOV + t(":A :believes :W") + world(":W", t(P), f2()),
			forms("data", data(world(":W", t(P))), "where", "DELETE WHERE { GRAPH :W { :item :p ?o } }"), RDFS));
		s.add(scenario("1-06-rdfs-mondo-tolgo-lo-schema", GOV + t(":A :believes :W") + world(":W", t(P), f2()),
			forms("data", data(world(":W", t(":p rdfs:subPropertyOf :q"))), "where", "DELETE WHERE { GRAPH :W { :p rdfs:subPropertyOf ?x } }"), RDFS));
		s.add(new Scenario("1-07-regola-di-test-realta", GOV + t(P) + world(":Gnew", t(":item :n :v")),
			forms("data", data(t(P)), "where", "DELETE WHERE { :item :p ?o }"), List.of(IR), DeletionScenarios::withPromotionRule));
		s.add(scenario("1-08-permeata-cancello-alla-fonte", GOV + t(":A :knows :G") + world(":G", t(P), t(Q)),
			forms("data", data(world(":G", t(P))), "where", "DELETE WHERE { GRAPH :G { :item :p ?o } }"), ALL));
		s.add(scenario("1-09-permeata-due-fonti-ne-cancello-una", GOV + t(":A :knows :G1") + t(":B :knows :G2") + world(":G1", t(P)) + world(":G2", t(P)),
			forms("data", data(world(":G1", t(P))), "where", "DELETE WHERE { GRAPH :G1 { :item :p ?o } }"), ALL));
		s.add(scenario("1-10-congettura-cancello-in-realta", GOV + t(P) + t(":A :supposes :C") + world(":C", t(Q)),
			forms("data", data(t(P)), "where", "DELETE WHERE { :item :p ?o }"), ALL));
		s.add(scenario("1-11-permeata-a-catena", GOV + t(":A :knows :W1") + world(":W1", GOV, t(":B :knows :W2")) + world(":W2", t(P)),
			forms("data", data(world(":W2", t(P))), "where", "DELETE WHERE { GRAPH :W2 { ?s ?p ?o } }"), ALL));
		// 2. DEC triples
		s.add(scenario("2-01-governante-epistemica", GOV + t(":Alice :knows :G") + world(":G", t(P)),
			forms("data", data(t(":Alice :knows :G")), "where", "DELETE WHERE { ?x :knows :G }"), ALL));
		s.add(scenario("2-02-governante-doxastica", GOV + t(":Alice :believes :G") + world(":G", t(P)),
			forms("data", data(t(":Alice :believes :G")), "where", "DELETE WHERE { ?x :believes :G }"), ALL));
		s.add(scenario("2-03-governante-congetturale", GOV + t(P) + t(":Alice :supposes :C") + world(":C", t(Q)),
			forms("data", data(t(":Alice :supposes :C")), "where", "DELETE WHERE { ?x :supposes :C }"), ALL));
		s.add(scenario("2-04-tipo-predicato-epistemico", GOV + t(":Alice :knows :G") + world(":G", t(P)),
			forms("data", data(t(":knows a dec:epistemicPredicate")), "where", "DELETE WHERE { :knows a ?t }"), ALL));
		s.add(scenario("2-05-tipo-predicato-doxastico", GOV + t(":Alice :believes :G") + t(":Bruno :knows :H") + world(":G", t(P)) + world(":H", t(Q)),
			forms("data", data(t(":believes a dec:doxasticPredicate")), "where", "DELETE WHERE { :believes a ?t }"), ALL));
		s.add(scenario("2-06-tipo-diretto-del-mondo", t(":G a dec:epistemicWorld") + world(":G", t(P)),
			forms("data", data(t(":G a dec:epistemicWorld")), "where", "DELETE WHERE { :G a ?t }"), ALL));
		s.add(scenario("2-07-closedfor-tolgo-la-dichiarazione", TWO_VALUES,
			forms("data", data(t(CLOSED_FOR)), "where", "DELETE WHERE { rdf:subject dec:closedFor ?v }"), List.of(I0, IR)));
		s.add(scenario("2-08-closedfor-tolgo-un-valore", TWO_VALUES,
			forms("data", data(world(":G2", t(":item :value :b"))), "where", "DELETE WHERE { GRAPH :G2 { :item :value ?v } }"), List.of(I0, IR)));
		s.add(scenario("2-09-delusion-derivata-tolgo-il-valore-in-realta", DERIVED,
			forms("data", data(t(":item :value :a")), "where", "DELETE WHERE { :item :value ?v }"), List.of(I0, IR)));
		s.add(scenario("2-10-delusion-derivata-tolgo-closedfor", DERIVED,
			forms("data", data(t(CLOSED_FOR)), "where", "DELETE WHERE { rdf:subject dec:closedFor ?v }"), List.of(I0, IR)));
		s.add(scenario("2-11-delusion-esplicita", GOV + t(":Bruno :believes :H") + world(":H", t(P)) + t(":H a dec:delusionalWorld"),
			forms("data", data(t(":H a dec:delusionalWorld")), "where", "DELETE WHERE { :H a ?t }"), ALL));
		s.add(scenario("2-12-delusion-esplicita-ne-tolgo-una", GOV + t(":Bruno :believes :H1") + t(":Carla :believes :H2")
			+ world(":H1", t(P)) + world(":H2", t(Q)) + t(":H1 a dec:delusionalWorld") + t(":H2 a dec:delusionalWorld"),
			forms("data", data(t(":H1 a dec:delusionalWorld")), "where", "DELETE WHERE { :H1 a ?t }"), ALL));
		// 3. DEC worlds
		String epistemicG = GOV + t(":A :knows :G") + world(":G", t(P), t(Q));
		s.add(scenario("3-01-mondo-epistemico-svuotato", epistemicG, forms("data", data(world(":G", t(P), t(Q))),
			"where", "DELETE WHERE { GRAPH :G { ?s ?p ?o } }", "clear", "CLEAR GRAPH :G", "drop", "DROP GRAPH :G"), ALL));
		s.add(scenario("3-02-mondo-doxastico-svuotato", GOV + t(":A :believes :G") + world(":G", t(P), t(Q)),
			forms("data", data(world(":G", t(P), t(Q))), "where", "DELETE WHERE { GRAPH :G { ?s ?p ?o } }", "clear", "CLEAR GRAPH :G", "drop", "DROP GRAPH :G"), ALL));
		s.add(scenario("3-03-mondo-congetturale-svuotato", GOV + t(P) + t(":A :supposes :C") + world(":C", t(Q)),
			forms("data", data(world(":C", t(Q))), "clear", "CLEAR GRAPH :C", "drop", "DROP GRAPH :C"), ALL));
		s.add(scenario("3-04-rdfstar-unica-tripla-citata", GOV + t(":Alice :believes << " + P + " >>"),
			forms("data", data(t(":Alice :believes << " + P + " >>")), "where", "DELETE WHERE { :Alice :believes ?x }"), ALL));
		s.add(scenario("3-05-rdfstar-due-contenuti-ne-cancello-uno", GOV + t(":Alice :believes << " + P + " >>") + t(":Alice :believes << " + Q + " >>"),
			forms("data", data(t(":Alice :believes << " + P + " >>")), "where", "DELETE WHERE { :Alice :believes << " + P + " >> }"), ALL));
		s.add(scenario("3-06-rdfstar-epistemica-tolta-dalla-realta", GOV + t(":Alice :knows << " + P + " >>"),
			forms("data", data(t(":Alice :knows << " + P + " >>")), "where", "DELETE WHERE { :Alice :knows ?x }"), ALL));
		s.add(scenario("3-07-reificazione-tolgo-un-componente", GOV + reified("r", ":Alice :believes :r"),
			forms("data", data(t(":r rdf:object :v")), "where", "DELETE WHERE { :r rdf:object ?o }"), ALL));
		s.add(scenario("3-08-reificazione-tolgo-la-governante", GOV + reified("r", ":Alice :believes :r"),
			forms("data", data(t(":Alice :believes :r")), "where", "DELETE WHERE { :Alice :believes :r }"), ALL));
		s.add(scenario("3-09-reificazione-epistemica-tolgo-i-componenti", GOV + reified("r", ":Alice :knows :r"),
			forms("data", data(t(":r a rdf:Statement") + t(":r rdf:subject :item") + t(":r rdf:predicate :p") + t(":r rdf:object :v")),
				"where", "DELETE WHERE { :r ?p ?o }"), ALL));
		s.add(scenario("3-10-due-attribuzioni-di-natura-diversa", GOV + t(":A :knows :G") + t(":B :believes :G") + world(":G", t(P)),
			forms("data", data(t(":A :knows :G")), "where", "DELETE WHERE { :A :knows :G }"), ALL));
		s.add(scenario("3-11-due-attribuzioni-stessa-natura", GOV + t(":A :knows :G") + t(":B :knows :G") + world(":G", t(P)),
			forms("data", data(t(":A :knows :G")), "where", "DELETE WHERE { :A :knows :G }"), ALL));
		return s;
	}

	/**
	 * Every execution: scenario x profile x deletion form x (query between load and deletion, or not).
	 *
	 * @return the resulting list
	 */
	static List<Run> runs() {
		List<Run> runs = new ArrayList<>();
		for (Scenario scenario : scenarios()) {
			for (Profile profile : scenario.profiles()) {
				for (String form : scenario.deletions().keySet()) {
					runs.add(new Run(scenario, profile, form, true));
					runs.add(new Run(scenario, profile, form, false));
				}
			}
		}
		return runs;
	}
}
