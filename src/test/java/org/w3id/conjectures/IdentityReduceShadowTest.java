/*
 * SPDX-License-Identifier: MIT
 * IdentityReduceShadowTest.java - Lemma 1 of the reduction of the identities as an assertion: every environment of the rules that the reduction loses has a shadow among the ones it keeps (T3).
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The environments of the rules ({@link SliceLinks#environmentsOf}) for the worlds of {@link IdentityReduceWorlds}, which have components of identities with one term (a member of an enumeration and
 * nodes that no statement of the schema names), with the reduction off and on: the environments that the reduction loses (the ones that the closure with the identities has and the one without the reduced
 * ones has not) each have a <i>shadow</i> among the ones that it keeps, with the same atoms of data, the same tests and the same {@code notEqual} (the text of the environment up to its first head), and with
 * the heads that are the ones of the shadow with the term in the place of the nodes of the component. The nodes of the component are put back to the term in the text of the lost environment, and the text must be
 * one of the kept (Lemma 1 of {@code docs/paper/progetto-identita-ridotte.md}); the environments that the reduction does not lose are the same.
 */
class IdentityReduceShadowTest {
	private static final String OWL_SAME = "http://www.w3.org/2002/07/owl#sameAs";

	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	@AfterEach
	void restore() {
		SliceLinks.identityReduce = true;
		SliceLinks.reduceMutant = 0;
	}

	/** The nodes that a guard may read: the ones that the schema mentions, the properties of the data and the classes of its typings (and the vocabularies). */
	private static Set<String> termsOf(List<Triple> schema, List<Triple> data) {
		Set<String> terms = new java.util.HashSet<>();
		schema.forEach(t -> {
			terms.add(t.getSubject().toString());
			terms.add(t.getObject().toString());
		});
		for (Triple t : data) {
			terms.add(t.getPredicate().toString());
			if (t.getPredicate().getURI().equals("http://www.w3.org/1999/02/22-rdf-syntax-ns#type")) {
				terms.add(t.getObject().toString());
			}
		}
		return terms;
	}

	/** The nodes that the data say are the same as a node that is a term, when the component of {@code owl:sameAs} has exactly one: node to term (the oracle of the test, from the definition of the document). */
	static Map<String, String> toTerms(List<Triple> schema, List<Triple> data) {
		Set<String> terms = termsOf(schema, data);
		Map<String, String> parent = new HashMap<>();
		for (Triple t : data) {
			if (t.getPredicate().isURI() && t.getPredicate().getURI().equals(OWL_SAME)) {
				String a = root(parent, t.getSubject().toString());
				String b = root(parent, t.getObject().toString());
				if (!a.equals(b)) {
					parent.put(a, b);
				}
			}
		}
		Map<String, List<String>> components = new HashMap<>();
		for (String node : new ArrayList<>(parent.keySet())) {
			components.computeIfAbsent(root(parent, node), k -> new ArrayList<>()).add(node);
		}
		Map<String, String> map = new HashMap<>();
		for (List<String> component : components.values()) {
			List<String> members = component.stream().filter(n -> terms.contains(n) || n.startsWith("http://www.w3.org/")).toList();
			if (members.size() == 1) {
				component.stream().filter(n -> !n.equals(members.get(0))).forEach(n -> map.put(n, members.get(0)));
			}
		}
		return map;
	}

	private static String root(Map<String, String> parent, String node) {
		String at = node;
		while (parent.containsKey(at) && !parent.get(at).equals(at)) {
			at = parent.get(at);
		}
		parent.putIfAbsent(at, at);
		return at;
	}

	/** The text of an environment with each node of the map put back to its term. */
	static String shadowText(String text, Map<String, String> toTerm) {
		String out = text;
		for (Map.Entry<String, String> e : toTerm.entrySet()) {
			out = out.replaceAll("(?<![\\w:/#.\\-])" + Pattern.quote(e.getKey()) + "(?![\\w:/#.\\-])", Matcher.quoteReplacement(e.getValue()));
		}
		return out;
	}

	/** What the first head begins with: the atoms, the tests and the {@code notEqual}, which the shadow has the same. */
	static String atomsOf(String environment) {
		int head = environment.indexOf('>');
		return head < 0 ? environment : environment.substring(0, head);
	}

	private static Set<String> environments(Graph input, Reasoner backend, boolean reduce) {
		List<Triple> schema = new ArrayList<>();
		List<Triple> data = new ArrayList<>();
		input.find().forEachRemaining(t -> (Slicing.isSchema(t) ? schema : data).add(t));
		SliceLinks.identityReduce = reduce;
		try {
			return SliceLinks.environmentsOf(data, schema, backend);
		} catch (SliceLinks.TooWide e) {
			return Set.of("too wide");
		}
	}

	/** T3: the lost environments have a shadow, with the atoms the same and the nodes of the component put back, on random worlds, for the four backends, raw and closed. */
	@ParameterizedTest(name = "{0}")
	@ValueSource(ints = { 0, 1, 2, 3 })
	void everyEnvironmentThatTheReductionLosesHasAShadowAmongTheOnesItKeeps(int profile) {
		Reasoner backend = BaseReasoners.create(IdentityReduceWorlds.PROFILES[profile], null, false);
		int worlds = 0;
		int lost = 0;
		for (long seed = 9_400_000L; seed < 9_400_000L + 120; seed++) {
			for (boolean closed : new boolean[] { false, true }) {
				Graph input;
				try {
					input = IdentityReduceWorlds.input(backend, IdentityReduceWorlds.parts(seed), closed);
				} catch (RuntimeException | StackOverflowError e) {
					continue; // Jena does not settle on a part
				}
				Set<String> without = environments(input, backend, false);
				Set<String> with = environments(input, backend, true);
				if (without.contains("too wide") || with.contains("too wide")) {
					continue;
				}
				worlds++;
				Set<String> lose = new TreeSet<>(without);
				lose.removeAll(with);
				Set<String> gained = new TreeSet<>(with);
				gained.removeAll(without);
				assertTrue(gained.isEmpty(), "seed " + seed + ": the reduction adds environments: " + gained);
				List<Triple> schema = new ArrayList<>();
				List<Triple> data = new ArrayList<>();
				input.find().forEachRemaining(t -> (Slicing.isSchema(t) ? schema : data).add(t));
				Map<String, String> toTerm = toTerms(schema, data);
				Set<String> keptAtoms = new TreeSet<>();
				with.forEach(e -> keptAtoms.add(atomsOf(e)));
				for (String environment : lose) {
					lost++;
					assertTrue(keptAtoms.contains(atomsOf(environment)), "seed " + seed + " " + IdentityReduceWorlds.NAMES[profile] + (closed ? " closed" : " raw") + ": no kept environment has the atoms of " + environment);
					assertTrue(with.contains(shadowText(environment, toTerm)), "seed " + seed + " " + IdentityReduceWorlds.NAMES[profile] + (closed ? " closed" : " raw") + ": no shadow for " + environment + " (put back: " + shadowText(environment, toTerm) + ")");
				}
			}
		}
		assertTrue(worlds >= 100, IdentityReduceWorlds.NAMES[profile] + ": too few worlds compared: " + worlds);
		System.out.println("IDENTITY-REDUCE-SHADOW " + IdentityReduceWorlds.NAMES[profile] + ": worlds " + worlds + ", environments lost with a shadow " + lost);
		if (profile == 3) {
			assertTrue(lost > 0, "Full: the reduction lost no environment, the lemma was not tried");
		}
	}

	/** The nodes of a world that are said to be the same as a member of an enumeration, put back to it, are not a node that the text of a lost environment would keep: an environment of a world with no component is not lost. */
	@Test
	void aWorldWithNoComponentOfIdentitiesLosesNoEnvironment() {
		Reasoner backend = BaseReasoners.create(IdentityReduceWorlds.PROFILES[3], null, false);
		Graph input = IdentityReduceWorlds.union(SlicingKit.parse("ex:E owl:oneOf ( ex:m0 ) . ex:p rdfs:range ex:E ."), SlicingKit.parse("ex:i ex:p ex:m0 . ex:i owl:sameAs ex:j ."));
		assertTrue(environments(input, backend, false).equals(environments(input, backend, true)), "identities of nodes of no term are not given to the closure with or without the reduction");
	}
}
