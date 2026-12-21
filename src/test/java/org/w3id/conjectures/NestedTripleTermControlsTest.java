/*
 * SPDX-License-Identifier: MIT
 * NestedTripleTermControlsTest.java - the controls see the triples that have a triple term as subject or object, as they see the same contents in named graphs.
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
 * Requirement: a quoted triple (RDF-star), a classic reification and a named graph with the same contents give the same qualifications ({@code dec:delusionalWorld},
 * {@code dec:disagreesWith}, {@code dec:inconsistentWorld}) and the same results in {@code dec:validationReport}, but for the names of the worlds; inference and permeation do not change.
 * The defect it guards: in a world that is not epistemic, a triple that has a triple term as subject or object was not seen by the SHACL and closedFor controls.
 * The three syntaxes of a nested world are {@link Form#QUOTED} (the world is a triple term, no name), {@link Form#NAMED} (the world is a graph, the triple term of its content is the
 * name of another graph) and {@link Form#GRAPH_TT} (the world is a graph that holds the triple with the triple term). Plain tests through SPARQL on the public interface.
 */
class NestedTripleTermControlsTest {
	/** How a world and the triple term in its content are written. */
	private enum Form {
		QUOTED, NAMED, GRAPH_TT
	}

	/** Where the triple term sits in the triple that the controls must see. */
	private enum Position {
		OBJECT, SUBJECT
	}

	private static final String REALITY_INCONSISTENT = "dec:reality a dec:inconsistentWorld";
	private static final String CHECK = t("[] dec:checkInconsistencies true");
	private static final String GOV = t(":believes a dec:doxasticPredicate") + t(":knows a dec:epistemicPredicate") + t(":supposes a dec:conjecturalPredicate")
		+ t(":quotes a dec:verbatimPredicate");
	/** The qualifications of the answers, in the default graph and in every graph. */
	private static final String QUALIFICATION = "{ { ?a ?p ?b } UNION { GRAPH ?g { ?a ?p ?b } } "
		+ "FILTER (?p = dec:disagreesWith || (?p = rdf:type && ?b IN (dec:delusionalWorld, dec:inconsistentWorld))) }";
	/** The results of the report that SHACL and closedFor write: a world has no name that is the same in every syntax, a focus node has. */
	private static final String REPORT_RESULT = "GRAPH dec:validationReport { ?r a sh:ValidationResult ; sh:sourceConstraintComponent ?c . OPTIONAL { ?r sh:focusNode ?f } "
		+ "FILTER (!STRSTARTS(STR(?c), STR(dec:)) || ?c = dec:ClosedForViolation) }";

	// ---- the data

	private static String t(String triple) {
		return triple + " .\n";
	}

	private static String world(String name, String... lines) {
		return name + " {\n" + String.join("\n", lines) + "\n}\n";
	}

	private static Harness load(Profile profile, String data) {
		return Harness.fresh(profile).load(data);
	}

	/** The painting of the paper: Picasso painted Guernica in 1937; the shape says that nobody can explain a painting created after their death. */
	private static final String GUERNICA_FACTS = t(":explains a dec:epistemicPredicate") + t(":shows a dec:epistemicPredicate") + t(":believes a dec:doxasticPredicate")
		+ t(":Guernica a :OilPainting") + t(":Maar :diedIn 1997") + t(":Guernica :createdIn 1937");
	private static final String VASARI_DEATH = t(":Vasari :diedIn 1574");
	private static final String AUTHOR_SHAPE = t(":AuthorShape a sh:NodeShape ; sh:targetSubjectsOf :explains ; sh:sparql :AuthorRule")
		+ t(":AuthorRule a sh:SPARQLConstraint ; sh:message \"Nobody can explain a painting created after their death\" ; sh:select \"\"\"\n"
			+ "SELECT $this WHERE { $this <urn:example:diedIn> ?death . ?painter <urn:example:paints> ?work . ?work <urn:example:createdIn> ?creation . FILTER (?death < ?creation) }\"\"\"");
	private static final String PAINTS = ":Picasso :paints :Guernica";

	/** Alice explains that Maar shows that Picasso paints Guernica (epistemic, epistemic); Bruce believes that {@code who} explains the same. */
	private static String guernica(Form form, String who) {
		return switch (form) {
			case QUOTED -> t(":Alice :explains << :Maar :shows << " + PAINTS + " >> >>") + t(":Bruce :believes << :" + who + " :explains << " + PAINTS + " >> >>");
			case NAMED -> t(":Alice :explains :aliceView") + t(":Bruce :believes :bruceView") + world(":aliceView", t(":Maar :shows :maarView")) + world(":maarView", t(PAINTS))
				+ world(":bruceView", t(":" + who + " :explains :vasariView")) + world(":vasariView", t(PAINTS));
			case GRAPH_TT -> t(":Alice :explains :aliceView") + t(":Bruce :believes :bruceView") + world(":aliceView", t(":Maar :shows << " + PAINTS + " >>"))
				+ world(":bruceView", t(":" + who + " :explains << " + PAINTS + " >>"));
		};
	}

	/** The same story in classic reification, with the reification nodes named (the nodes of the contents are not published). */
	private static String guernicaReified(String who) {
		return t(":Alice :explains :aliceClaim") + t(":aliceClaim a rdf:Statement ; rdf:subject :Maar ; rdf:predicate :shows ; rdf:object :maarClaim")
			+ t(":maarClaim a rdf:Statement ; rdf:subject :Picasso ; rdf:predicate :paints ; rdf:object :Guernica") + t(":Bruce :believes :bruceClaim")
			+ t(":bruceClaim a rdf:Statement ; rdf:subject :" + who + " ; rdf:predicate :explains ; rdf:object :vasariClaim")
			+ t(":vasariClaim a rdf:Statement ; rdf:subject :Picasso ; rdf:predicate :paints ; rdf:object :Guernica");
	}

	private static String guernicaData(String syntax, String who, boolean death, boolean shape, boolean check) {
		String story = syntax.equals("REIFIED") ? guernicaReified(who) : guernica(Form.valueOf(syntax), who);
		return GUERNICA_FACTS + (death ? VASARI_DEATH : "") + story + (shape ? AUTHOR_SHAPE : "") + (check ? CHECK : "");
	}

	private static final String[] SYNTAXES = { "QUOTED", "REIFIED", "NAMED", "GRAPH_TT" };

	/** An object that is a triple term: its form per syntax, and the graph that stands for it where the syntax has no triple term. */
	private static String term(String id) {
		return "<< :a :p :" + id + " >>";
	}

	/**
	 * A world of {@code actor} with the predicate {@code cognitive}, whose content is one triple that has a triple term for subject or object: {@code :other :property T}
	 * or {@code T :property :other}, with {@code T} the triple term of {@code id}.
	 */
	private static String holds(Form form, String actor, String cognitive, String world, Position position, String other, String property, String id) {
		String tt = term(id);
		String graph = ":g" + id;
		return switch (form) {
			case QUOTED -> t(":" + actor + " :" + cognitive + " << " + triple(position, other, property, tt) + " >>");
			case NAMED -> t(":" + actor + " :" + cognitive + " :" + world) + world(":" + world, t(triple(position, other, property, graph))) + world(graph, t(":a :p :" + id));
			case GRAPH_TT -> t(":" + actor + " :" + cognitive + " :" + world) + world(":" + world, t(triple(position, other, property, tt)));
		};
	}

	private static String triple(Position position, String other, String property, String term) {
		return position == Position.OBJECT ? ":" + other + " :" + property + " " + term : term + " :" + property + " :" + other;
	}

	/** Nobody sees anything: a node that is a seen thing has nothing to be seen. The shape forbids {@code :seen} on its subjects. */
	private static final String SEEN_SHAPE = t(":SeenShape a sh:NodeShape ; sh:targetSubjectsOf :seen ; sh:property :SeenProperty") + t(":SeenProperty sh:path :seen ; sh:maxCount 0");
	/** The same for the triples that have the triple term as subject: nothing may cite {@code :y}. */
	private static final String CITES_SHAPE = t(":CitesShape a sh:NodeShape ; sh:targetObjectsOf :cites ; sh:property :CitesProperty")
		+ t(":CitesProperty sh:path [ sh:inversePath :cites ] ; sh:maxCount 0");

	// ---- the readings

	/** Runs the check for every item and fails once, with the failures of all: the syntaxes that hold are not hidden by the first that does not. */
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

	private static int count(Harness h, String where) {
		String row = h.rows("SELECT (COUNT(*) AS ?n) WHERE { " + where + " }").iterator().next();
		return Integer.parseInt(row.replaceAll("^\\?n=\"?(\\d+).*$", "$1"));
	}

	/** The kinds of qualification, without the names of the worlds: {@code W type delusionalWorld}, {@code W disagreesWith reality}, {@code reality type inconsistentWorld}. */
	private static Set<String> qualifications(Harness h) {
		Set<String> kinds = new TreeSet<>();
		for (String row : h.rows("SELECT DISTINCT (CONCAT(IF(?a = dec:reality, \"reality\", \"W\"), \" \", REPLACE(STR(?p), \"^.*[/#]\", \"\"), \" \", "
			+ "IF(?b = dec:reality, \"reality\", IF(?p = rdf:type, REPLACE(STR(?b), \"^.*[/#]\", \"\"), \"W\"))) AS ?q) WHERE " + QUALIFICATION)) {
			kinds.add(row.substring("?q=".length()));
		}
		return kinds;
	}

	private static int qualificationCount(Harness h) {
		return count(h, "{ SELECT * WHERE " + QUALIFICATION + " }");
	}

	/** The results of the report as {@code component @ focus}. */
	private static Set<String> report(Harness h) {
		Set<String> results = new TreeSet<>();
		for (String row : h.rows("SELECT DISTINCT (CONCAT(REPLACE(STR(?c), \"^.*[/#]\", \"\"), \" @ \", COALESCE(REPLACE(STR(?f), \"^.*[/:#]\", \"\"), \"-\")) AS ?s) WHERE { " + REPORT_RESULT + " }")) {
			results.add(row.substring("?s=".length()));
		}
		return results;
	}

	private static int reportCount(Harness h) {
		return count(h, REPORT_RESULT);
	}

	/** Everything that the dataset answers in the default graph and in the graphs, without the blank node that the global request for the controls is. */
	private static Map<String, Set<String>> answers(Harness h) {
		Map<String, Set<String>> kept = new TreeMap<>();
		h.snapshot().forEach((graph, rows) -> {
			Set<String> shown = new TreeSet<>(rows);
			shown.removeIf(row -> row.startsWith("_:") && row.contains(" dec:checkInconsistencies "));
			kept.put(graph, shown);
		});
		return kept;
	}

	// ---- 1. Guernica, in the three syntaxes

	/**
	 * Bruce is delusional and disagrees with the reality, Alice has nothing, the reality is coherent, there is one result of the report and its focus is Vasari; Picasso paints Guernica
	 * is in the reality (Alice's world is epistemic), Vasari explains is not (Bruce's is doxastic). The same in quoted triples, in classic reification and in named graphs.
	 */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void guernicaGivesTheSameDiagnosesInEverySyntax(Profile profile) {
		each(List.of(SYNTAXES), syntax -> {
			Harness h = load(profile, guernicaData(syntax, "Vasari", true, true, true));
			String where = profile + " " + syntax;
			assertEquals(Set.of("W type delusionalWorld", "W disagreesWith reality"), qualifications(h), where);
			assertEquals(2, qualificationCount(h), where + ": Bruce's two qualifications, and none for Alice");
			assertTrue(h.askRoot(":Bruce :believes ?w . ?w a dec:delusionalWorld ; dec:disagreesWith dec:reality"), where + ": Bruce's world is the one");
			assertFalse(h.askRoot(":Alice :explains ?w . ?w ?q ?o FILTER (?q = dec:disagreesWith || (?q = rdf:type && ?o IN (dec:delusionalWorld, dec:inconsistentWorld)))"), where + ": Alice has none");
			assertFalse(h.askRoot(REALITY_INCONSISTENT), where + ": the reality is coherent");
			assertEquals(Set.of("SPARQLConstraintComponent @ Vasari"), report(h), where);
			assertEquals(1, reportCount(h), where + ": one result only");
			assertTrue(h.inRoot(PAINTS), where + ": Picasso paints Guernica reaches the reality");
			assertFalse(h.askRoot(":Vasari :explains ?o"), where + ": Vasari explains stays in Bruce's world");
		});
	}

	// ---- 2. a shape without SPARQL, on a predicate that is not cognitive

	/**
	 * A shape that forbids {@code :seen} (sh:maxCount 0) and a doxastic world whose content has a triple term as object, or the shape that forbids citing {@code :y} and a world with
	 * the triple term as subject: the world is delusional, in disagreement with the reality, and the report has one result for the focus node. In a nameless world, in a graph that
	 * holds the triple term, in a graph that holds its name.
	 */
	@ParameterizedTest
	@EnumSource(Position.class)
	void aShapeWithoutSparqlSeesTheTripleTerm(Position position) {
		boolean object = position == Position.OBJECT;
		String shape = object ? SEEN_SHAPE : CITES_SHAPE;
		String focus = object ? "x" : "y";
		each(List.of(Form.values()), form -> {
			Harness h = load(Profile.IR, GOV + CHECK + shape + holds(form, "Bruce", "believes", "bruceView", position, object ? "x" : "y", object ? "seen" : "cites", "b"));
			String where = position + " " + form;
			assertEquals(Set.of("W type delusionalWorld", "W disagreesWith reality"), qualifications(h), where);
			assertEquals(Set.of("MaxCountConstraintComponent @ " + focus), report(h), where);
			assertFalse(h.askRoot(REALITY_INCONSISTENT), where);
		});
	}

	// ---- 3. closedFor with values that are triple terms

	/** Two doxastic worlds close {@code :saw} with values that are triple terms: equal values are no disagreement, different values are, in the two orders. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void closedForComparesTheTripleTermsAsValues(Profile profile) {
		each(List.of(Form.values()), form -> {
			Harness equal = load(profile, GOV + t("rdf:subject dec:closedFor :saw") + holds(form, "P1", "believes", "W1", Position.OBJECT, "Superman", "saw", "b")
				+ holds(form, "P2", "believes", "W2", Position.OBJECT, "Superman", "saw", "b"));
			assertEquals(Set.of(), qualifications(equal), profile + " " + form + ": equal values");
			assertEquals(0, reportCount(equal), profile + " " + form + ": equal values, no result");
			for (boolean swapped : new boolean[] { false, true }) {
				String first = swapped ? "c" : "b";
				String second = swapped ? "b" : "c";
				Harness different = load(profile, GOV + t("rdf:subject dec:closedFor :saw") + holds(form, "P1", "believes", "W1", Position.OBJECT, "Superman", "saw", first)
					+ holds(form, "P2", "believes", "W2", Position.OBJECT, "Superman", "saw", second));
				String where = profile + " " + form + (swapped ? " swapped" : "");
				assertEquals(Set.of("W disagreesWith W"), qualifications(different), where);
				assertEquals(2, qualificationCount(different), where + ": one for each direction");
				assertEquals(Set.of("ClosedForViolation @ Superman"), report(different), where);
				assertEquals(2, reportCount(different), where + ": one result for each direction");
			}
		});
	}

	// ---- 4. conjectural, epistemic and verbatim worlds

	/** A conjectural world receives the reality and its shapes: it is inconsistent by itself, in no disagreement, and the reality is coherent. */
	@Test
	void aConjecturalWorldWithATripleTermIsInconsistent() {
		each(List.of(Form.values()), form -> {
			Harness h = load(Profile.IR, GOV + CHECK + SEEN_SHAPE + holds(form, "Perry", "supposes", "guess", Position.OBJECT, "x", "seen", "b"));
			assertEquals(Set.of("W type inconsistentWorld"), qualifications(h), form.toString());
			assertFalse(h.askRoot(REALITY_INCONSISTENT), form.toString());
			assertEquals(Set.of("MaxCountConstraintComponent @ x"), report(h), form.toString());
		});
	}

	/** An epistemic world gives its content to the reality: the shape of the reality is violated, and the reality is inconsistent; nobody is delusional. */
	@Test
	void anEpistemicWorldWithATripleTermMakesTheRealityInconsistent() {
		Set<String> expected = qualifications(load(Profile.IR, GOV + CHECK + SEEN_SHAPE + holds(Form.NAMED, "Perry", "knows", "fact", Position.OBJECT, "x", "seen", "b")));
		each(List.of(Form.values()), form -> {
			Harness h = load(Profile.IR, GOV + CHECK + SEEN_SHAPE + holds(form, "Perry", "knows", "fact", Position.OBJECT, "x", "seen", "b"));
			assertTrue(h.askRoot(REALITY_INCONSISTENT), form.toString());
			assertTrue(qualifications(h).stream().noneMatch(kind -> kind.contains("delusional") || kind.contains("disagrees")), form + ": " + qualifications(h));
			assertEquals(Set.of("MaxCountConstraintComponent @ x"), report(h), form.toString());
			assertEquals(expected, qualifications(h), form + ": the same qualifications in every syntax");
		});
	}

	/** A verbatim world is outside the controls: no qualification and no result, whatever the syntax. */
	@Test
	void aVerbatimWorldIsOutsideTheControls() {
		each(List.of(Form.values()), form -> {
			Harness h = load(Profile.IR, GOV + CHECK + SEEN_SHAPE + holds(form, "Perry", "quotes", "said", Position.OBJECT, "x", "seen", "b"));
			assertEquals(Set.of(), qualifications(h), form.toString());
			assertEquals(0, reportCount(h), form.toString());
			assertFalse(h.askRoot(REALITY_INCONSISTENT), form.toString());
		});
	}

	// ---- 5. three levels

	/**
	 * Alice believes that Bob believes that Carl believes a content with a triple term. Rule: "Relative reality" and the principle of one level:
	 * a nested world without a name is compared only with the world that contains it, while a named graph is also a world of the root, and for that it receives more qualifications.
	 * So the named graphs and the graphs that hold the triple term give the same answers (the innermost world is delusional and disagrees with the reality), the nested quoted worlds give no
	 * qualification to the innermost world with respect to the reality; the report follows: the results come from that comparison, so the innermost quoted world has none.
	 */
	@Test
	void threeLevelsOfNestingFollowTheOneLevelPrinciple() {
		Map<Form, Harness> loaded = new TreeMap<>();
		each(List.of(Form.values()), form -> {
			String nest = switch (form) {
				case QUOTED -> t(":Alice :believes << :Bob :believes << :Carl :believes << :x :seen " + term("b") + " >> >> >>");
				case NAMED -> t(":Alice :believes :W1") + world(":W1", t(":Bob :believes :W2")) + world(":W2", t(":Carl :believes :W3")) + world(":W3", t(":x :seen :gb")) + world(":gb", t(":a :p :b"));
				case GRAPH_TT -> t(":Alice :believes :W1") + world(":W1", t(":Bob :believes :W2")) + world(":W2", t(":Carl :believes :W3")) + world(":W3", t(":x :seen " + term("b")));
			};
			loaded.put(form, load(Profile.IR, GOV + CHECK + SEEN_SHAPE + nest));
		});
		Harness named = loaded.get(Form.NAMED);
		assertFalse(qualifications(named).isEmpty(), "the named graphs give a qualification: the case is not empty");
		each(List.of(Form.values()), form -> {
			Set<String> expected = form == Form.QUOTED ? Set.of() : qualifications(named);
			assertEquals(expected, qualifications(loaded.get(form)), form + ": qualifications");
			assertEquals(form == Form.QUOTED ? Set.of() : report(named), report(loaded.get(form)), form + ": report, a result comes from the comparison with the reality");
		});
	}

	// ---- 6. negatives

	/** Data that conform: Maar died in 1997, after Guernica: no qualification, no result, in every syntax. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void dataThatConformGiveNoDiagnosis(Profile profile) {
		each(List.of(SYNTAXES), syntax -> {
			Harness h = load(profile, guernicaData(syntax, "Maar", true, true, true));
			assertEquals(Set.of(), qualifications(h), profile + " " + syntax);
			assertEquals(0, reportCount(h), profile + " " + syntax);
			assertFalse(h.askRoot(REALITY_INCONSISTENT), profile + " " + syntax);
		});
	}

	/** Without a shape and without closedFor nothing qualifies, though the data are those that violate the shape. */
	@ParameterizedTest
	@EnumSource(value = Profile.class, names = { "IR", "IO" })
	void withoutShapesNorClosedForThereIsNoQualification(Profile profile) {
		each(List.of(SYNTAXES), syntax -> {
			Harness h = load(profile, guernicaData(syntax, "Vasari", true, false, true));
			assertEquals(Set.of(), qualifications(h), profile + " " + syntax);
			assertEquals(0, reportCount(h), profile + " " + syntax);
		});
	}

	// ---- 7. deletion

	/** The date of Vasari goes: the result goes, and the answer is that of a load from scratch; it comes back with the date. */
	@Test
	void deletingTheTripleThatViolatesRemovesTheResultAndAddingItBringsItBack() {
		each(List.of(SYNTAXES), syntax -> {
			Harness h = load(Profile.IR, guernicaData(syntax, "Vasari", true, true, true));
			Map<String, Set<String>> before = answers(h);
			h.remove(VASARI_DEATH);
			Harness scratch = load(Profile.IR, guernicaData(syntax, "Vasari", false, true, true));
			assertEquals(Set.of(), qualifications(h), syntax);
			assertEquals(0, reportCount(h), syntax);
			assertEquals(answers(scratch), answers(h), syntax + ": deleting equals never having loaded");
			assertEquals(report(scratch), report(h), syntax);
			h.load(VASARI_DEATH);
			assertEquals(Set.of("W type delusionalWorld", "W disagreesWith reality"), qualifications(h), syntax + ": back");
			assertEquals(Set.of("SPARQLConstraintComponent @ Vasari"), report(h), syntax);
			assertEquals(before, answers(h), syntax + ": the same as the first time");
		});
	}

	/** The world with the triple term goes: the same, with the shape without SPARQL. */
	@Test
	void deletingTheWorldWithTheTripleTermRemovesTheResult() {
		each(List.of(Form.values()), form -> {
			String world = holds(form, "Bruce", "believes", "bruceView", Position.OBJECT, "x", "seen", "b");
			Harness h = load(Profile.IR, GOV + CHECK + SEEN_SHAPE + world);
			Map<String, Set<String>> before = answers(h);
			assertEquals(Set.of("MaxCountConstraintComponent @ x"), report(h), form.toString());
			h.remove(world);
			Harness scratch = load(Profile.IR, GOV + CHECK + SEEN_SHAPE);
			assertEquals(Set.of(), qualifications(h), form.toString());
			assertEquals(0, reportCount(h), form.toString());
			assertEquals(answers(scratch), answers(h), form + ": deleting equals never having loaded");
			h.load(world);
			assertEquals(before, answers(h), form + ": the same as the first time");
		});
	}

	// ---- 8. no internal name

	/** No internal identifier in the answers or in the report, whatever the syntax. */
	@Test
	void theAnswersAndTheReportShowNoInternalName() {
		each(List.of(SYNTAXES), syntax -> {
			Harness h = load(Profile.IR, guernicaData(syntax, "Vasari", true, true, true));
			h.assertNoInternalIdentifiers();
			for (String row : h.rows("SELECT DISTINCT ?x WHERE { GRAPH dec:validationReport { { ?s ?p ?x } UNION { ?x ?p ?o } } FILTER (isIRI(?x)) }")) {
				assertFalse(row.contains("/g:") || row.contains("/t:") || row.contains("rdfstar") || row.contains("reification/"), syntax + ": internal name in the report: " + row);
			}
			assertEquals(0, count(h, "GRAPH dec:validationReport { ?r sh:focusNode ?f FILTER (isBlank(?f)) }"), syntax + ": a focus node is never blank");
		});
	}
}
