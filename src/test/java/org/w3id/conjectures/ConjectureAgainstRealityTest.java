/*
 * SPDX-License-Identifier: MIT
 * ConjectureAgainstRealityTest.java - a conjectural world is judged on what it says by itself, against the relative reality.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.w3id.conjectures.batteria.Harness;
import org.w3id.conjectures.batteria.Profile;

/**
 * Rule: "La congettura deve diventare delusional dopo che si scopre che le teste non sono di Modigliani". A conjectural world is judged on what it says
 * by itself, without what it receives from its context: if that content conflicts with the relative reality (the reality at the root, the container when it is nested) the world is
 * {@code dec:delusionalWorld} and {@code dec:disagreesWith} that context; two siblings disagree only when their own contents conflict. It holds for {@code dec:closedFor}, for the
 * OWL control ({@code dec:checkInconsistencies}) and for SHACL. {@code dec:inconsistentWorld} is left to the world that contradicts itself. Doxastic worlds do not change.
 * Plain tests through SPARQL on the public interface; the expectations come from the rule, {@code docs/invarianti.md} and {@code docs/contratto-api.md}.
 */
class ConjectureAgainstRealityTest {
	private static final String GOV = t(":believes a dec:doxasticPredicate") + t(":knows a dec:epistemicPredicate") + t(":supposes a dec:conjecturalPredicate");
	private static final String CHECK = t("[] dec:checkInconsistencies true");
	private static final String CARVED_SHAPE = t(":CarvedShape a sh:NodeShape ; sh:targetSubjectsOf :carvedBy ; sh:property :CarvedProperty")
		+ t(":CarvedProperty sh:path :carvedBy ; sh:maxCount 1");
	private static final String KIND = "IF(?p = dec:disagreesWith, \"disagrees\", IF(?b = dec:delusionalWorld, \"delusional\", \"inconsistent\"))";
	private static final String QUALIFIED = "FILTER (?p = dec:disagreesWith || (?p = rdf:type && ?b IN (dec:delusionalWorld, dec:inconsistentWorld)))";
	private static final String UNRELATED = ":Other :unrelated :thing";

	/** The three controls, each with the schema that makes two values clash, the profile that runs it and the two values of the clash. */
	private enum Control {
		CLOSED_FOR(Profile.IR, t("rdf:subject dec:closedFor :carvedBy"), "", ":heads", ":carvedBy", "Pranksters", "Modigliani"),
		OWL(Profile.IO, t(":Reporter owl:disjointWith :Superhero"), CHECK, ":ClarkKent", "rdf:type", "Reporter", "Superhero"),
		SHACL(Profile.IR, CARVED_SHAPE, CHECK, ":heads", ":carvedBy", "Pranksters", "Modigliani");

		final Profile profile;
		final String schema;
		final String check;
		final String subject;
		final String predicate;
		/** The value that the reality gives, and the value that clashes with it. */
		final String real;
		final String other;

		Control(Profile profile, String schema, String check, String subject, String predicate, String real, String other) {
			this.profile = profile;
			this.schema = schema;
			this.check = check;
			this.subject = subject;
			this.predicate = predicate;
			this.real = real;
			this.other = other;
		}

		String fact(String value) {
			return subject + " " + predicate + " :" + value;
		}

		/** The data: governing predicates, schema and requests of the control, then the given text. */
		Harness load(String data) {
			return Harness.fresh(profile).load(GOV + schema + check + data);
		}
	}

	// ---- the data

	private static String t(String triple) {
		return triple + " .\n";
	}

	private static String world(String name, String... lines) {
		return name + " {\n" + String.join("\n", lines) + "\n}\n";
	}

	/** A world of the given nature written as a graph: {@code :actor :predicate :name} and the graph. */
	private static String graph(String actor, String predicate, String name, String... content) {
		return t(":" + actor + " :" + predicate + " :" + name) + world(":" + name, content.length == 0 ? new String[] { "" } : contentLines(content));
	}

	private static String[] contentLines(String[] triples) {
		String[] lines = new String[triples.length];
		for (int i = 0; i < triples.length; i++) {
			lines[i] = t(triples[i]);
		}
		return lines;
	}

	private static String conjecture(String actor, String name, String... content) {
		return graph(actor, "supposes", name, content);
	}

	private static String belief(String actor, String name, String... content) {
		return graph(actor, "believes", name, content);
	}

	// ---- the readings

	/** The qualifications of a graph (the default graph when null) as {@code a delusional}, {@code a inconsistent}, {@code a disagrees b}, with the short names of the worlds ({@code W} for a world without a name). */
	private static Set<String> qualifications(Harness h, String graph) {
		String short_a = "IF(isIRI(?a), REPLACE(STR(?a), \"^.*[/:#]\", \"\"), \"W\")";
		String short_b = "IF(isIRI(?b), REPLACE(STR(?b), \"^.*[/:#]\", \"\"), \"W\")";
		String body = "?a ?p ?b " + QUALIFIED;
		String where = graph == null ? body : "GRAPH " + graph + " { " + body + " }";
		Set<String> found = new TreeSet<>();
		for (String row : h.rows("SELECT DISTINCT (CONCAT(" + short_a + ", \" \", " + KIND + ", IF(?p = dec:disagreesWith, CONCAT(\" \", " + short_b + "), \"\")) AS ?q) WHERE { " + where + " }")) {
			found.add(row.substring("?q=".length()));
		}
		return found;
	}

	private static Set<String> root(Harness h) {
		return qualifications(h, null);
	}

	/** The qualifications in any graph, with the worlds that have no name as {@code W}: the same text for a graph, a quoted triple and a reification. */
	private static Set<String> kinds(Harness h) {
		Set<String> found = new TreeSet<>();
		for (String row : h.rows("SELECT DISTINCT (CONCAT(IF(?a = dec:reality, \"reality\", \"W\"), \" \", " + KIND + ", IF(?p = dec:disagreesWith, CONCAT(\" \", IF(?b = dec:reality, \"reality\", \"W\")), \"\")) AS ?q) "
			+ "WHERE { { ?a ?p ?b } UNION { GRAPH ?g { ?a ?p ?b } } " + QUALIFIED + " }")) {
			found.add(row.substring("?q=".length()));
		}
		return found;
	}

	/** Everything that the dataset answers, without the blank node of the global request for the controls. */
	private static Map<String, Set<String>> answers(Harness h) {
		Map<String, Set<String>> kept = new TreeMap<>();
		h.snapshot().forEach((graph, rows) -> {
			Set<String> shown = new TreeSet<>(rows);
			shown.removeIf(row -> row.startsWith("_:") && row.contains(" dec:checkInconsistencies "));
			kept.put(graph, shown);
		});
		return kept;
	}

	/** Runs the check for every item and fails once with the failures of all. */
	private static <T> void each(List<T> items, Consumer<T> check) {
		List<String> failures = new ArrayList<>();
		for (T item : items) {
			try {
				check.accept(item);
			} catch (AssertionError e) {
				failures.add(item + ": " + e.getMessage());
			}
		}
		if (!failures.isEmpty()) {
			throw new AssertionError(String.join("\n", failures));
		}
	}

	// ---- 1. the Modigliani heads (viewer/public/examples.html, dec2-m1)

	private static final String MODIGLIANI_VOCABULARY = t(":believes a dec:doxasticPredicate") + t(":supposes a dec:conjecturalPredicate") + t(":rejects a dec:delusionalPredicate")
		+ t(":establishes a dec:epistemicPredicate");
	private static final String MODIGLIANI_INVESTIGATION = t(":Durbe :believes :attribution") + t(":Zeri :believes :zeriView") + t(":Durbe :supposes :durbeDoubts")
		+ t(":Giannini :supposes :gianniniView") + world(":attribution", t(":heads :carvedBy :Modigliani")) + world(":zeriView", t(":Zeri :rejects :attribution"))
		+ world(":durbeDoubts", t(":heads :carvedBy :Modigliani"), t(":zeriView :motivatedBy :ulteriorMotives"))
		+ world(":gianniniView", t(":heads :carvedBy :Modigliani"), t(":heads :demonstrate :sculptingTechnique")) + t("rdf:subject dec:closedFor :carvedBy");
	private static final String MODIGLIANI_FINDINGS = t(":investigation :establishes :findings") + world(":findings", t(":heads :carvedBy :pranksters"));

	/**
	 * Rule of 15/12/2026: a world is judged on what it says by itself; the findings are not delusional or inconsistent, but may disagree with the other worlds whose own contents conflict with
	 * theirs: attribution-findings, durbeDoubts-findings and gianniniView-findings are real conflicts between own contents; Zeri's world has none.
	 * The findings become reality: the attribution and the two conjectures say that the heads are by Modigliani, so each is delusional and disagrees with the reality; they say the same,
	 * so they do not disagree with one another; Zeri's world and the findings are not delusional; the motives and the technique, which exist only in the conjectures, never reach the reality.
	 */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void theConjecturesOfTheHeadsAreDelusionalOnceTheFindingsAreKnown(Profile profile) {
		Harness h = Harness.fresh(profile).load(MODIGLIANI_VOCABULARY + MODIGLIANI_INVESTIGATION + MODIGLIANI_FINDINGS);
		Set<String> found = root(h);
		for (String world : List.of("attribution", "durbeDoubts", "gianniniView")) {
			assertTrue(found.contains(world + " delusional"), profile + " " + world + " is delusional: " + found);
			assertTrue(found.contains(world + " disagrees reality"), profile + " " + world + " disagrees with the reality: " + found);
		}
		Set<String> three = Set.of("attribution", "durbeDoubts", "gianniniView");
		assertTrue(found.stream().noneMatch(q -> three.contains(q.split(" ")[0]) && q.contains(" disagrees ") && three.contains(q.substring(q.lastIndexOf(' ') + 1))),
			profile + ": the attribution and the two conjectures say the same, they do not disagree: " + found);
		assertTrue(found.stream().noneMatch(q -> q.startsWith("zeriView ")), profile + ": Zeri's world has no qualification: " + found);
		assertTrue(found.stream().noneMatch(q -> q.equals("findings delusional") || q.equals("findings inconsistent")), profile + ": the findings are neither delusional nor inconsistent: " + found);
		for (String disagreement : List.of("attribution disagrees findings", "durbeDoubts disagrees findings", "gianniniView disagrees findings")) {
			assertTrue(found.contains(disagreement), profile + ": " + disagreement + ": " + found);
		}
		assertFalse(found.contains("reality inconsistent"), profile + ": the reality is coherent: " + found);
		assertTrue(h.inRoot(":heads :carvedBy :pranksters"), profile + ": the findings are the reality");
		assertFalse(h.askRoot(":heads :demonstrate ?o"), profile + ": the technique is not in the reality");
		assertFalse(h.askRoot(":zeriView :motivatedBy ?o"), profile + ": the motives are not in the reality");
	}

	/** Without the investigation and the findings the reality says nothing about the heads: neither conjecture is delusional or in disagreement with the reality, nor with the other. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void withoutTheFindingsNoConjectureIsDelusional(Profile profile) {
		Harness h = Harness.fresh(profile).load(MODIGLIANI_VOCABULARY + MODIGLIANI_INVESTIGATION);
		Set<String> found = root(h);
		assertTrue(found.stream().noneMatch(q -> q.startsWith("durbeDoubts ") || q.startsWith("gianniniView ")), profile + ": the conjectures have no qualification: " + found);
		assertTrue(found.stream().noneMatch(q -> q.contains("disagrees") && (q.contains("Doubts") || q.contains("gianniniView"))), profile + ": " + found);
		assertFalse(found.contains("reality inconsistent"), profile + ": " + found);
	}

	// ---- 2. the three controls

	/** A conjecture that conflicts with the reality is delusional and disagrees with it; the reality is coherent. */
	@ParameterizedTest
	@EnumSource(Control.class)
	void aConjectureThatConflictsWithTheRealityIsDelusional(Control c) {
		Harness h = c.load(t(c.fact(c.real)) + conjecture("Gianni", "c", c.fact(c.other)));
		assertEquals(Set.of("c delusional", "c disagrees reality"), root(h), c.toString());
	}

	/** A conjecture that says what the reality says has no qualification. */
	@ParameterizedTest
	@EnumSource(Control.class)
	void aConjectureThatAgreesWithTheRealityHasNothing(Control c) {
		Harness h = c.load(t(c.fact(c.real)) + conjecture("Gianni", "c", c.fact(c.real)));
		assertEquals(Set.of(), root(h), c.toString());
	}

	/** The reality says nothing about the matter: the conjecture is free. */
	@ParameterizedTest
	@EnumSource(Control.class)
	void aSilentRealityLeavesTheConjectureAlone(Control c) {
		Harness h = c.load(conjecture("Gianni", "c", c.fact(c.other)));
		assertEquals(Set.of(), root(h), c.toString());
	}

	/**
	 * A conjecture that contradicts itself is inconsistent and nothing else. OWL and SHACL: two clashing values in the world. closedFor: the contract says that a world is compared by
	 * itself only against the shared worlds it receives (contratto-api, Incoerenza), so the clash is with a shared world; the reality is coherent and nobody disagrees. The schema (axiom
	 * or shape) is written in the world: a schema that the world receives from the reality is context, and a world is judged without it.
	 */
	@ParameterizedTest
	@EnumSource(Control.class)
	void aConjectureThatContradictsItselfIsInconsistent(Control c) {
		String data = c == Control.CLOSED_FOR
			? t(":archive a dec:sharedWorld") + world(":archive", t(c.fact(c.real))) + conjecture("Gianni", "c", c.fact(c.other))
			: t(":Gianni :supposes :c") + world(":c", c.schema, t(c.fact(c.real)), t(c.fact(c.other)));
		assertEquals(Set.of("c inconsistent"), root(c.load(data)), c.toString());
	}

	/** Two conjectures with different values, and a reality that says nothing: they disagree with one another, nobody is delusional. */
	@ParameterizedTest
	@EnumSource(Control.class)
	void twoConjecturesThatDifferDisagreeWhenTheRealityIsSilent(Control c) {
		Harness h = c.load(conjecture("Lois", "c1", c.fact(c.real)) + conjecture("Jimmy", "c2", c.fact(c.other)));
		assertEquals(Set.of("c1 disagrees c2", "c2 disagrees c1"), root(h), c.toString());
	}

	/** A conjecture and a belief that say the same against the reality: both are delusional and disagree with it, and they do not disagree with each other. */
	@ParameterizedTest
	@EnumSource(Control.class)
	void aConjectureAndABeliefThatSayTheSameAgainstTheRealityAreBothDelusional(Control c) {
		Harness h = c.load(t(c.fact(c.real)) + conjecture("Gianni", "c", c.fact(c.other)) + belief("Bruce", "b", c.fact(c.other)));
		assertEquals(Set.of("c delusional", "c disagrees reality", "b delusional", "b disagrees reality"), root(h), c.toString());
	}

	/** Two conjectures that clash, and a reality that agrees with one: their disagreement stays (their own contents clash), and the other one is delusional. */
	@ParameterizedTest
	@EnumSource(Control.class)
	void aRealityThatAgreesWithOneConjectureKeepsTheirDisagreement(Control c) {
		Harness h = c.load(t(c.fact(c.real)) + conjecture("Lois", "c1", c.fact(c.real)) + conjecture("Jimmy", "c2", c.fact(c.other)));
		assertEquals(Set.of("c1 disagrees c2", "c2 disagrees c1", "c2 disagrees reality", "c2 delusional"), root(h), c.toString());
	}

	/** A conjecture against the reality and a sibling that says nothing about it: the sibling is not in disagreement with the first, whatever the reality it receives. */
	@ParameterizedTest
	@EnumSource(Control.class)
	void aSiblingThatSaysSomethingElseDoesNotDisagree(Control c) {
		Harness h = c.load(t(c.fact(c.real)) + conjecture("Gianni", "c1", c.fact(c.other)) + conjecture("Perry", "c2", UNRELATED));
		assertEquals(Set.of("c1 delusional", "c1 disagrees reality"), root(h), c.toString());
	}

	// ---- 3. nested

	/**
	 * The reality is silent and the conjecture inside a belief clashes with the belief: it is delusional in the graph of the container. A quoted conjecture has no name at the root, so
	 * nothing is qualified there; a conjecture that is a named graph is also a world of the root, where its siblings are the other graphs, and what is said there is not asserted.
	 */
	@ParameterizedTest
	@EnumSource(Control.class)
	void aNestedConjectureThatClashesWithItsContainerIsDelusionalThere(Control c) {
		each(List.of(true, false), quoted -> {
			String inner = quoted ? t(":Perry :supposes << " + c.fact(c.other) + " >>") : t(":Perry :supposes :Inner");
			// a doxastic container does not receive the reality: the axiom or the shape is written in it
			Harness h = c.load(t(":Lois :believes :Outer") + world(":Outer", c == Control.CLOSED_FOR ? "" : c.schema, t(c.fact(c.real)), inner)
				+ (quoted ? "" : world(":Inner", t(c.fact(c.other)))));
			if (quoted) {
				assertEquals(Set.of(), root(h), "quoted: the reality is silent, nothing at the root");
			}
			Set<String> inside = qualifications(h, ":Outer");
			String where = (quoted ? "quoted: " : "named: ") + inside;
			assertEquals(2, inside.size(), where);
			assertTrue(inside.stream().anyMatch(q -> q.endsWith(" delusional")), where);
			assertTrue(inside.stream().anyMatch(q -> q.endsWith(" disagrees Outer")), where);
		});
	}

	/**
	 * The conjecture clashes with the reality of the root, not with its container: a doxastic container does not receive the reality and says nothing of the matter, and its reality is the
	 * container. Nothing is qualified, at the root (one level) or in the container.
	 */
	@ParameterizedTest
	@EnumSource(Control.class)
	void aNestedConjectureThatClashesOnlyWithTheRootRealityIsNotDelusional(Control c) {
		Harness h = c.load(t(c.fact(c.real)) + t(":Lois :believes :Outer") + world(":Outer", t(":Perry :supposes << " + c.fact(c.other) + " >>")));
		assertEquals(Set.of(), root(h), c.toString());
		assertEquals(Set.of(), qualifications(h, ":Outer"), c.toString());
	}

	/**
	 * The contrary: the belief is the one that clashes with the reality, and the conjecture inside it says the same as the belief. At the root only the belief is qualified, and nothing is
	 * qualified at the root about the nested world (one level). What the graph of the container says about its conjecture is not asserted: the container holds what the belief says
	 * and what it receives, and the contract does not say which of the two a conjecture inside it is judged against (see the report of E09-T026c).
	 */
	@ParameterizedTest
	@EnumSource(Control.class)
	void aBeliefAgainstTheRealityIsTheOnlyOneQualifiedAtTheRoot(Control c) {
		Harness h = c.load(t(c.fact(c.real)) + t(":Lois :believes :Outer") + world(":Outer", t(c.fact(c.other)), t(":Perry :supposes << " + c.fact(c.other) + " >>")));
		assertEquals(Set.of("Outer delusional", "Outer disagrees reality"), root(h), c.toString());
	}

	// ---- 4. update

	/** The fact that the heads are not Modigliani's is added and deleted: the qualification comes and goes, and every state is the one of a load from scratch. */
	@ParameterizedTest
	@EnumSource(Control.class)
	void addingAndDeletingTheFactAddsAndRemovesTheQualification(Control c) {
		String conjecture = conjecture("Gianni", "c", c.fact(c.other));
		String fact = t(c.fact(c.real));
		Harness h = c.load(conjecture);
		assertEquals(Set.of(), root(h), c + ": silent reality");
		h.load(fact);
		assertEquals(Set.of("c delusional", "c disagrees reality"), root(h), c + ": the fact is added");
		assertEquals(answers(c.load(conjecture + fact)), answers(h), c + ": adding equals loading from scratch");
		h.remove(fact);
		assertEquals(Set.of(), root(h), c + ": the fact is deleted");
		assertEquals(answers(c.load(conjecture)), answers(h), c + ": deleting equals never having loaded");
		h.load(fact);
		assertEquals(Set.of("c delusional", "c disagrees reality"), root(h), c + ": back");
	}

	/**
	 * A conjecture that is declared epistemic keeps what it says in the reality: it cannot be delusional, and the fact that refutes it clashes with it, which makes the reality inconsistent
	 * (two epistemic worlds that clash, contratto-api, Incoerenza) with no disagreement. Deleting the refutation, and then the declaration, brings back the earlier states, each equal to a load from scratch.
	 */
	@ParameterizedTest
	@EnumSource(Control.class)
	void aConjectureThatBecomesEpistemicAndIsThenRefutedMakesTheRealityInconsistent(Control c) {
		String conjecture = conjecture("Gianni", "c", c.fact(c.other));
		String settle = t(":Bruno :knows :c");
		String refutation = t(c.fact(c.real));
		Harness h = c.load(conjecture);
		h.load(settle);
		assertEquals(Set.of(), root(h), c + ": epistemic and alone");
		assertTrue(h.inRoot(c.fact(c.other)), c + ": its content is in the reality");
		assertEquals(answers(c.load(conjecture + settle)), answers(h), c + ": settled equals loading from scratch");
		h.load(refutation);
		Set<String> refuted = root(h);
		assertTrue(refuted.contains("reality inconsistent"), c + ": refuted: the reality is inconsistent: " + refuted);
		assertTrue(refuted.stream().noneMatch(q -> q.contains("delusional") || q.contains("disagrees")), c + ": nobody is delusional or in disagreement: " + refuted);
		assertEquals(answers(c.load(conjecture + settle + refutation)), answers(h), c + ": refuted equals loading from scratch");
		h.remove(refutation);
		assertEquals(Set.of(), root(h), c + ": the refutation is deleted");
		assertEquals(answers(c.load(conjecture + settle)), answers(h), c + ": back to settled");
		h.load(refutation);
		h.remove(settle);
		assertEquals(Set.of("c delusional", "c disagrees reality"), root(h), c + ": no longer epistemic: delusional again");
		assertEquals(answers(c.load(conjecture + refutation)), answers(h), c + ": the declaration deleted equals loading from scratch");
	}

	// ---- 5. doxastic worlds do not change, blank nodes, syntaxes

	/** A belief against the reality is delusional, as before. */
	@ParameterizedTest
	@EnumSource(Control.class)
	void aBeliefAgainstTheRealityIsDelusionalAsBefore(Control c) {
		assertEquals(Set.of("b delusional", "b disagrees reality"), root(c.load(t(c.fact(c.real)) + belief("Bruce", "b", c.fact(c.other)))), c.toString());
		assertEquals(Set.of(), root(c.load(t(c.fact(c.real)) + belief("Bruce", "b", c.fact(c.real)))), c + ": agreeing");
		assertEquals(Set.of(), root(c.load(belief("Bruce", "b", c.fact(c.other)))), c + ": silent reality");
	}

	/** Two beliefs that differ disagree, and nobody is delusional when the reality is silent; when the reality agrees with one, the other is delusional and the pair stays. */
	@ParameterizedTest
	@EnumSource(Control.class)
	void twoBeliefsThatDifferAreCompared(Control c) {
		// a doxastic world does not receive the reality: the schema that makes the two clash is written in each of them
		String schema = c == Control.CLOSED_FOR ? "" : c.schema;
		String beliefs = t(":Bruce :believes :b1") + world(":b1", schema, t(c.fact(c.real))) + t(":Bob :believes :b2") + world(":b2", schema, t(c.fact(c.other)));
		assertEquals(Set.of("b1 disagrees b2", "b2 disagrees b1"), root(c.load(beliefs)), c + ": silent reality");
		assertEquals(Set.of("b1 disagrees b2", "b2 disagrees b1", "b2 disagrees reality", "b2 delusional"), root(c.load(t(c.fact(c.real)) + beliefs)), c + ": reality agrees with one");
	}

	/** A blank node is compatible with any value: against the reality, in both directions, and between two conjectures. */
	@Test
	void aBlankNodeIsCompatibleWithAnyValue() {
		Control c = Control.CLOSED_FOR;
		String blank = c.subject + " " + c.predicate + " [ ]";
		assertEquals(Set.of(), root(c.load(t(c.fact(c.real)) + conjecture("Gianni", "c", blank))), "the conjecture has a blank value, the reality a name");
		assertEquals(Set.of(), root(c.load(t(blank) + conjecture("Gianni", "c", c.fact(c.other)))), "the reality has a blank value, the conjecture a name");
		assertEquals(Set.of(), root(c.load(conjecture("Lois", "c1", blank) + conjecture("Jimmy", "c2", c.fact(c.other)))), "two siblings, one with a blank value");
	}

	private static String conjectureIn(String syntax, Control c, String value) {
		return switch (syntax) {
			case "NAMED" -> conjecture("Gianni", "c", c.fact(value));
			case "QUOTED" -> t(":Gianni :supposes << " + c.fact(value) + " >>");
			default -> t(":Gianni :supposes :claim") + t(":claim a rdf:Statement ; rdf:subject " + c.subject + " ; rdf:predicate " + c.predicate + " ; rdf:object :" + value);
		};
	}

	/** A graph, a quoted triple and a classic reification give the same qualifications, for the conflict and for the agreement. */
	@ParameterizedTest
	@EnumSource(Control.class)
	void theSyntaxOfTheConjectureDoesNotChangeTheOutcome(Control c) {
		each(List.of("NAMED", "QUOTED", "REIFIED"), syntax -> {
			assertEquals(Set.of("W delusional", "W disagrees reality"), kinds(c.load(t(c.fact(c.real)) + conjectureIn(syntax, c, c.other))), "conflict");
			assertEquals(Set.of(), kinds(c.load(t(c.fact(c.real)) + conjectureIn(syntax, c, c.real))), "agreement");
			assertEquals(Set.of(), kinds(c.load(conjectureIn(syntax, c, c.other))), "silent reality");
		});
	}
}
