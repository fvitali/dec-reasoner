/*
 * SPDX-License-Identifier: MIT
 * ConjectureChainTest.java - chains of conjectures: each world is judged on what it says of its own against its container.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.w3id.conjectures.batteria.Harness;
import org.w3id.conjectures.batteria.Profile;

/**
 * Rule: every world is judged on what it says of its own against its container (the reality at the root, the world that cites it when it is nested). The reality says
 * {@code x p a}; the conjecture C1 says {@code x p b}, which contradicts the reality, so C1 is {@code dec:delusionalWorld} and disagrees with the reality; the conjecture C2 that C1 cites is judged
 * against C1: with a content of its own that contradicts nothing it has no qualification inside C1, and with {@code x p b} it agrees with C1, so it is not delusional there. C2 is neither delusional
 * nor inconsistent because of what C1 contradicts of the reality, and nobody is {@code dec:inconsistentWorld}. For {@code dec:closedFor}, OWL and SHACL, with C2 as a named graph and as a quoted
 * triple, and for a chain of three.
 */
class ConjectureChainTest {
	private static final String GOV = t(":believes a dec:doxasticPredicate") + t(":supposes a dec:conjecturalPredicate");
	private static final String CHECK = t("[] dec:checkInconsistencies true");
	private static final String CARVED_SHAPE = t(":CarvedShape a sh:NodeShape ; sh:targetSubjectsOf :carvedBy ; sh:property :CarvedProperty") + t(":CarvedProperty sh:path :carvedBy ; sh:maxCount 1");
	private static final String UNRELATED = ":Other :unrelated :thing";

	private enum Control {
		CLOSED_FOR(Profile.IR, t("rdf:subject dec:closedFor :carvedBy"), "", ":heads :carvedBy :Pranksters", ":heads :carvedBy :Modigliani"),
		OWL(Profile.IO, t(":Reporter owl:disjointWith :Superhero"), CHECK, ":ClarkKent a :Reporter", ":ClarkKent a :Superhero"),
		SHACL(Profile.IR, CARVED_SHAPE, CHECK, ":heads :carvedBy :Pranksters", ":heads :carvedBy :Modigliani");

		final Profile profile;
		final String schema;
		final String check;
		final String real;
		final String other;

		Control(Profile profile, String schema, String check, String real, String other) {
			this.profile = profile;
			this.schema = schema;
			this.check = check;
			this.real = real;
			this.other = other;
		}

		Harness load(String data) {
			return Harness.fresh(profile).load(GOV + schema + check + data);
		}
	}

	private static String t(String triple) {
		return triple + " .\n";
	}

	private static String world(String name, String... triples) {
		StringBuilder body = new StringBuilder();
		for (String triple : triples) {
			body.append(t(triple));
		}
		return name + " {\n" + body + "}\n";
	}

	/** What the graph (the default graph when null) says as {@code a delusional}, {@code a inconsistent}, {@code a disagrees b}, with the short names of the worlds ({@code W} for one without a name). */
	private static Set<String> qualifications(Harness h, String graph) {
		String a = "IF(isIRI(?a), REPLACE(STR(?a), \"^.*[/:#]\", \"\"), \"W\")";
		String b = "IF(isIRI(?b), REPLACE(STR(?b), \"^.*[/:#]\", \"\"), \"W\")";
		String kind = "IF(?p = dec:disagreesWith, \"disagrees\", IF(?b = dec:delusionalWorld, \"delusional\", \"inconsistent\"))";
		String body = "?a ?p ?b FILTER (?p = dec:disagreesWith || (?p = rdf:type && ?b IN (dec:delusionalWorld, dec:inconsistentWorld)))";
		String where = graph == null ? body : "GRAPH " + graph + " { " + body + " }";
		Set<String> found = new TreeSet<>();
		for (String row : h.rows("SELECT DISTINCT (CONCAT(" + a + ", \" \", " + kind + ", IF(?p = dec:disagreesWith, CONCAT(\" \", " + b + "), \"\")) AS ?q) WHERE { " + where + " }")) {
			found.add(row.substring("?q=".length()));
		}
		return found;
	}

	/** Every {@code dec:inconsistentWorld} anywhere, in any graph. */
	private static Set<String> inconsistent(Harness h) {
		Set<String> found = new TreeSet<>();
		h.rows("SELECT DISTINCT ?a WHERE { { ?a a dec:inconsistentWorld } UNION { GRAPH ?g { ?a a dec:inconsistentWorld } } }").forEach(found::add);
		return found;
	}

	/** C1 holds what it says and cites C2 (named or quoted) with the given content; C1 and C2 are conjectures. */
	private static String chain(Control c, boolean quoted, String c2Content) {
		return t(c.real) + t(":Gianni :supposes :C1") + world(":C1", c.other, ":Perry :supposes " + (quoted ? "<< " + c2Content + " >>" : ":C2"))
			+ (quoted ? "" : world(":C2", c2Content));
	}

	/** C2 says something of its own that contradicts nothing: it has no qualification inside C1, and C1 alone is delusional against the reality; nobody is inconsistent. */
	@ParameterizedTest
	@EnumSource(Control.class)
	void aCitedConjectureThatContradictsNothingIsNotQualifiedInsideTheDelusionalOne(Control c) {
		for (boolean quoted : new boolean[] { false, true }) {
			Harness h = c.load(chain(c, quoted, UNRELATED));
			String where = c + " quoted=" + quoted;
			assertEquals(Set.of("C1 delusional", "C1 disagrees reality"), qualifications(h, null), where);
			assertEquals(Set.of(), qualifications(h, ":C1"), where);
			assertEquals(Set.of(), inconsistent(h), where);
		}
	}

	/** C2 says {@code x p b} like C1: it agrees with its container, so there is no delusion inside C1 (it is the reality that C1 contradicts, not C2 that contradicts C1). */
	@ParameterizedTest
	@EnumSource(Control.class)
	void aCitedConjectureThatSaysWhatItsContainerSaysAgreesWithIt(Control c) {
		for (boolean quoted : new boolean[] { false, true }) {
			Harness h = c.load(chain(c, quoted, c.other));
			String where = c + " quoted=" + quoted;
			assertTrue(qualifications(h, null).containsAll(Set.of("C1 delusional", "C1 disagrees reality")), where);
			assertEquals(Set.of(), qualifications(h, ":C1"), where);
			assertEquals(Set.of(), inconsistent(h), where);
		}
	}

	/** A chain of three, named graphs: reality {@code x p a}, C1 says {@code x p b} and cites C2, which says something unrelated and cites C3, which says {@code x p b}: only C1 is qualified, only against the reality. */
	@ParameterizedTest
	@EnumSource(Control.class)
	void aChainOfThreeIsJudgedLinkByLink(Control c) {
		Harness h = c.load(t(c.real) + t(":Gianni :supposes :C1") + world(":C1", c.other, ":Perry :supposes :C2") + world(":C2", UNRELATED, ":Quinn :supposes :C3") + world(":C3", c.other));
		// a named graph is also a world of the root, where C3 says x p b against the reality: what is said there is its own business, not asserted here
		assertEquals(Set.of("C1 delusional", "C1 disagrees reality"), qualifications(h, null).stream().filter(q -> !q.startsWith("C3 ")).collect(java.util.stream.Collectors.toSet()), c.toString());
		assertEquals(Set.of(), qualifications(h, ":C2"), c.toString());
		assertEquals(Set.of(), qualifications(h, ":C1"), c.toString());
		assertEquals(Set.of(), inconsistent(h), c.toString());
	}

	// ---- concurrency: a fan of conjectures judged with the unions on several threads, as they are judged one at a time

	private static final String PARALLEL = OwlControl.PARALLEL_UNIONS_PROPERTY;
	private static final String THREADS = OwlControl.PARALLEL_UNIONS_THREADS_PROPERTY;

	/** Every qualification in any graph, with the graph it is written in, for the worlds that have a name. */
	private static Set<String> everyQualification(Harness h) {
		String short_ = "REPLACE(STR(?%s), \"^.*[/:#]\", \"\")";
		String kind = "IF(?p = dec:disagreesWith, CONCAT(\" disagrees \", " + short_.formatted("b") + "), IF(?b = dec:delusionalWorld, \" delusional\", \" inconsistent\"))";
		String q = "SELECT DISTINCT (CONCAT(IF(BOUND(?g), " + short_.formatted("g") + ", \"root\"), \": \", " + short_.formatted("a") + ", " + kind + ") AS ?q) WHERE { "
			+ "{ ?a ?p ?b } UNION { GRAPH ?g { ?a ?p ?b } } FILTER (isIRI(?a) && (?p = dec:disagreesWith || (?p = rdf:type && ?b IN (dec:delusionalWorld, dec:inconsistentWorld)))) }";
		Set<String> found = new TreeSet<>();
		h.rows(q).forEach(row -> found.add(row.substring("?q=".length())));
		return found;
	}

	/** Sixteen conjectures against a reality with a disjointness: some contradict it, some agree, some cite a conjecture of their own, some are silent and clash with each other. */
	private static String fan() {
		StringBuilder data = new StringBuilder(t(":Reporter owl:disjointWith :Superhero")).append(CHECK);
		for (int k = 0; k < 16; k++) {
			String person = ":p" + k;
			boolean real = k < 10;
			if (real) {
				data.append(t(person + " a :Reporter"));
			}
			// 0..9: against the reality (a Superhero when k is not a multiple of three, a Reporter otherwise); 10..15: silent reality, the pairs clash with their neighbour
			String says = real ? (k % 3 == 0 ? ":Reporter" : ":Superhero") : (k % 2 == 0 ? ":Reporter" : ":Superhero");
			String subject = real ? person : ":q" + (k / 2);
			String[] own = k % 4 == 0 ? new String[] { subject + " a " + says, ":C" + k + " :supposes :D" + k } : new String[] { subject + " a " + says };
			data.append(t(":Actor :supposes :C" + k)).append(world(":C" + k, own));
			if (k % 4 == 0) {
				data.append(world(":D" + k, person + " a :Superhero"));
			}
		}
		return data.toString();
	}

	private Set<String> evaluate(String data, boolean parallel) {
		String[] before = { System.getProperty(PARALLEL), System.getProperty(THREADS) };
		System.setProperty(PARALLEL, Boolean.toString(parallel));
		System.setProperty(THREADS, "4");
		try {
			return everyQualification(Harness.fresh(Profile.IO).load(GOV + data));
		} finally {
			restore(PARALLEL, before[0]);
			restore(THREADS, before[1]);
		}
	}

	private static void restore(String key, String value) {
		if (value == null) {
			System.clearProperty(key);
		} else {
			System.setProperty(key, value);
		}
	}

	/** The answer of the fan with the unions on four threads is the one of the unions one at a time, in every repetition (a race in what the threads share would show as a different or a lost qualification). */
	@org.junit.jupiter.api.Test
	void aFanOfConjecturesHasTheSameAnswerOnSeveralThreads() {
		String data = fan();
		Set<String> sequential = evaluate(data, false);
		assertTrue(sequential.stream().anyMatch(q -> q.endsWith(" delusional")), "the fan has delusional worlds: " + sequential);
		assertTrue(sequential.stream().anyMatch(q -> q.contains(" disagrees ")), "the fan has disagreements: " + sequential);
		for (int round = 0; round < 6; round++) {
			assertEquals(sequential, evaluate(data, true), "round " + round);
		}
	}
}
