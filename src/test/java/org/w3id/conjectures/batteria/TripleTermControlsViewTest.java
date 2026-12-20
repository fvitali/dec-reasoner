/*
 * SPDX-License-Identifier: MIT
 * TripleTermControlsViewTest.java - the controls read the statements with a triple term that a world keeps apart.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.w3id.conjectures.batteria.Data.GOV;
import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;
import static org.w3id.conjectures.batteria.Diagnoses.CHECK;
import static org.w3id.conjectures.batteria.Diagnoses.qualifications;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/**
 * A statement with a triple term as subject or object, in a world below the reality, never reaches the backend and never permeates, but the controls (SHACL by itself and
 * of the union, {@code dec:closedFor} of the pairs and of a world with the shared ones) must read it: a quoted triple, a reification and a named graph with the same content
 * give the same qualifications and the same results, but for the names. Plain tests through SPARQL.
 */
class TripleTermControlsViewTest {
	private static final String EXPLAINS = t(":explains a dec:cognitivePredicate") + t(":likes a dec:cognitivePredicate") + t(":Vasari :diedIn 1574");
	/** Whoever is the subject of the predicate must not have a death date (Vasari has one in the reality). */
	private static final String NO_DEATH = ":S a sh:NodeShape ; sh:targetSubjectsOf %s ; sh:property [ sh:path :diedIn ; sh:maxCount 0 ; sh:message \"no death\" ] .\n";
	private static final String CLOSED = t("rdf:subject dec:closedFor :theory");
	private static final String DELUSION = "type delusionalWorld, disagreesWith reality";
	private static final String MESSAGES = "SELECT ?m WHERE { GRAPH dec:validationReport { ?r sh:resultMessage ?m } }";

	private static Harness load(String data) {
		return Harness.fresh(Profile.IO).load(GOV + CHECK + data);
	}

	/** The qualifications without the names of the worlds: what the controls said, not about whom. */
	private static Set<String> said(Harness h) {
		Set<String> kinds = new TreeSet<>();
		qualifications(h, Map.of()).forEach(row -> kinds.add(row.replaceAll("^.*? (type|disagreesWith) ", "$1 ").replaceAll("(disagreesWith) .*$", "$1")));
		return kinds;
	}

	private static void sameAsNamed(String shape, String named, String... others) {
		Harness reference = load(EXPLAINS + shape + named);
		Set<String> expected = said(reference);
		Set<String> messages = reference.rows(MESSAGES);
		assertEquals(Set.of("type delusionalWorld", "disagreesWith"), expected, "the named graph: the world is delusional and disagrees with the reality");
		for (String other : others) {
			Harness h = load(EXPLAINS + shape + other);
			assertEquals(expected, said(h), other);
			assertEquals(messages, h.rows(MESSAGES), other);
		}
	}

	/** One level: the quoted triple has no triple term as subject or object, so it already worked; kept as the reference of the others. */
	@Test
	void shacl_oneLevelIsTheSameInEveryForm() {
		sameAsNamed(NO_DEATH.formatted(":explains"), t(":Bruce :believes :w") + world(":w", t(":Vasari :explains :x")),
			t(":Bruce :believes << :Vasari :explains :x >>"),
			t(":Bruce :believes [ a rdf:Statement ; rdf:subject :Vasari ; rdf:predicate :explains ; rdf:object :x ]"));
	}

	/** Two levels: the statement of the world has a triple term as object, and a shape on its predicate must see it (the shape of the original defect). */
	@Test
	void shacl_aTripleTermAsObjectIsSeen() {
		sameAsNamed(NO_DEATH.formatted(":explains"), t(":Bruce :believes :w") + world(":w", t(":Vasari :explains :v")) + world(":v", t(":Picasso :paints :Guernica")),
			t(":Bruce :believes << :Vasari :explains << :Picasso :paints :Guernica >> >>"),
			t(":Bruce :believes [ a rdf:Statement ; rdf:subject :Vasari ; rdf:predicate :explains ; rdf:object << :Picasso :paints :Guernica >> ]"));
	}

	/** A predicate that is not governing, in a named graph: the statement stays in the world as declared and is read by the shape. */
	@Test
	void shacl_aTripleTermInANamedGraphIsSeen() {
		sameAsNamed(NO_DEATH.formatted(":likes"), t(":Bruce :believes :w") + world(":w", t(":Vasari :likes :v")) + world(":v", t(":Picasso :paints :Guernica")),
			t(":Bruce :believes :w") + world(":w", t(":Vasari :likes << :Picasso :paints :Guernica >>")),
			t(":Bruce :believes << :Vasari :likes << :Picasso :paints :Guernica >> >>"));
	}

	/** The result of a world that is the subject of a triple term is read as the focus in the form of origin, never under a name of the reasoner. */
	@Test
	void shacl_theFocusIsATripleTermInItsOriginalForm() {
		String shape = ":S a sh:NodeShape ; sh:targetObjectsOf :explains ; sh:nodeKind sh:IRI .\n";
		Harness h = load(EXPLAINS + shape + t(":Bruce :believes << :Vasari :explains << :Picasso :paints :Guernica >> >>"));
		Set<String> focus = h.rows("SELECT ?f WHERE { GRAPH dec:validationReport { ?r sh:focusNode ?f } }");
		assertEquals(Set.of("?f=urn:example:Picasso urn:example:paints urn:example:Guernica"), focus);
	}

	/** A triple term in a world that gives to its context (epistemic): the statement is read and the reality is inconsistent, as with a named graph. */
	@Test
	void shacl_anEpistemicWorldIsInconsistentByATripleTerm() {
		String shape = ":S a sh:NodeShape ; sh:targetSubjectsOf :likes ; sh:property [ sh:path :diedIn ; sh:maxCount 0 ] .\n";
		Set<String> named = said(load(EXPLAINS + shape + t(":Alice :knows :w") + world(":w", t(":Vasari :likes :v")) + world(":v", t(":P :paints :G"))));
		Set<String> quoted = said(load(EXPLAINS + shape + t(":Alice :knows << :Vasari :likes << :P :paints :G >> >>")));
		assertEquals(Set.of("type inconsistentWorld"), named);
		// the statement does not permeate to the reality, so the reality does not hold it by itself: the epistemic world is seen in conflict with it, and the reality is inconsistent as with the named graph
		assertEquals(true, quoted.contains("type inconsistentWorld"), quoted.toString());
	}

	/** The union of two worlds is validated with what they keep apart: neither violates the shape alone, their union does, and they disagree. */
	@Test
	void shacl_theUnionReadsTheTripleTerms() {
		String shape = t(":rules a dec:sharedWorld") + world(":rules", ":S a sh:NodeShape ; sh:targetClass :Painting ; sh:property [ sh:path :admires ; sh:maxCount 1 ] .\n");
		String data = t(":Alice :believes :a") + t(":Alice :believes :b") + world(":a", t(":Guernica a :Painting"), ":Guernica :admires << :P :paints :G >> .") + world(":b", t(":Guernica a :Painting"), ":Guernica :admires << :P :paints :H >> .");
		String named = t(":Alice :believes :a") + t(":Alice :believes :b") + world(":a", t(":Guernica a :Painting"), ":Guernica :admires :g .") + world(":b", t(":Guernica a :Painting"), ":Guernica :admires :h .");
		assertEquals(Set.of("disagreesWith"), said(load(EXPLAINS + shape + named)));
		assertEquals(Set.of("disagreesWith"), said(load(EXPLAINS + shape + data)));
	}

	/** closedFor: values that are triple terms are compared like any other, in every form. */
	@Test
	void closedFor_tripleTermValuesAreCompared() {
		Set<String> named = said(load(CLOSED + t(":Alice :believes :w1") + t(":Bruce :believes :w2") + world(":w1", t(":V :theory :c")) + world(":w2", t(":V :theory :d"))));
		assertEquals(Set.of("disagreesWith"), named);
		assertEquals(named, said(load(CLOSED + t(":Alice :believes :w1") + t(":Bruce :believes :w2") + world(":w1", t(":V :theory << :a :b :c >>")) + world(":w2", t(":V :theory << :a :b :d >>")))));
		assertEquals(named, said(load(CLOSED + t(":Alice :believes << :V :theory << :a :b :c >> >>") + t(":Bruce :believes << :V :theory << :a :b :d >> >>"))));
		assertEquals(Set.of(), said(load(CLOSED + t(":Alice :believes << :V :theory << :a :b :c >> >>") + t(":Bruce :believes << :V :theory << :a :b :c >> >>"))));
	}

	/** The same triple term in the two worlds is no clash, and a blank node still matches any value. */
	@Test
	void closedFor_sameValuesAndBlanksAreCompatible() {
		assertEquals(Set.of(), said(load(CLOSED + t(":Alice :believes :w1") + t(":Bruce :believes :w2") + world(":w1", t(":V :theory << :a :b :c >>")) + world(":w2", t(":V :theory _:z")))));
		assertEquals(Set.of(), said(load(CLOSED + t(":Alice :believes :w1") + t(":Bruce :believes :w2") + world(":w1", t(":V :theory << :a :b :c >>")) + world(":w2", t(":V :theory << :a :b :c >>")))));
	}

	/** A world and the shared world it receives: values that are triple terms and do not correspond make the world inconsistent by itself, as named values do. */
	@Test
	void closedFor_aSharedWorldIsComparedWithTripleTermValues() {
		Set<String> named = said(load(CLOSED + t(":S a dec:sharedWorld") + world(":S", t(":V :theory :c")) + t(":Bruce :believes :w2") + world(":w2", t(":V :theory :d"))));
		assertEquals(Set.of("type inconsistentWorld"), named);
		assertEquals(named, said(load(CLOSED + t(":S a dec:sharedWorld") + world(":S", t(":V :theory << :a :b :c >>")) + t(":Bruce :believes :w2") + world(":w2", t(":V :theory << :a :b :d >>")))));
	}
}
