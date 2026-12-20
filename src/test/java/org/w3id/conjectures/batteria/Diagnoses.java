/*
 * SPDX-License-Identifier: MIT
 * Diagnoses.java - reads the diagnoses of the controls in the answers: the qualifications and the report.
 */
package org.w3id.conjectures.batteria;

import static org.w3id.conjectures.batteria.Data.t;
import static org.w3id.conjectures.batteria.Data.world;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Helpers shared by the tests of the diagnoses: the data of the examples (worlds of Lois, Clark and the others that
 * disagree about the same {@code :flipper}) and the readings of the answers, as short sorted rows. A name is shown
 * without its namespace, and a counterpart by the label the test gives it.
 */
final class Diagnoses {
	/** The axiom that makes a bird and a fish incompatible: written in the worlds, because a doxastic world does not receive the reality. */
	static final String DISJOINT = t(":Bird owl:disjointWith :Fish");
	/** Two worlds that disagree on {@code :wings} when {@code rdf:subject dec:closedFor :wings} is declared. */
	static final String CLOSED_WINGS = t("rdf:subject dec:closedFor :wings");
	static final String CHECK = t("[] dec:checkInconsistencies true");
	/** A short name: what follows the last slash or colon. */
	private static final String SHORT = "REPLACE(STR(%s), \"^.*[/:#]\", \"\")";

	private Diagnoses() {
	}

	/**
	 * A doxastic world with the axiom and one fact about the flipper.
	 *
	 * @param name the name of the graph, e.g. {@code :LoisView}
	 * @param animal the class the flipper belongs to there, {@code Bird} or {@code Fish}
	 * @return the TriG of the world
	 */
	static String view(String name, String animal) {
		return world(name, DISJOINT, t(":flipper a :" + animal));
	}

	/**
	 * The qualifications in the default graph of the answer: {@code A disagreesWith B}, {@code A a delusionalWorld} and
	 * {@code A a inconsistentWorld}, one row each.
	 *
	 * @param h the dataset
	 * @param labels the label of a counterpart, by the short name the answer gives it
	 * @return the rows, sorted
	 */
	static Set<String> qualifications(Harness h, Map<String, String> labels) {
		Set<String> rows = h.rows("SELECT (CONCAT(" + SHORT.formatted("?a") + ", \" \", " + SHORT.formatted("?p") + ", \" \", " + SHORT.formatted("?b") + ") AS ?q) WHERE { ?a ?p ?b "
			+ "FILTER (?p = dec:disagreesWith || (?p = rdf:type && ?b IN (dec:delusionalWorld, dec:inconsistentWorld))) }");
		return relabel(rows, labels, "?q=");
	}

	/**
	 * The qualifications in the graph of a world, about the worlds it contains (the principle of one level: the default graph holds only those about the reality):
	 * {@code A disagreesWith B}, {@code A a delusionalWorld} and {@code A a inconsistentWorld}, one row each.
	 *
	 * @param h the dataset
	 * @param labels the label of a counterpart, by the short name the answer gives it
	 * @param graph the graph as a query writes it: a prefixed name, or an IRI between angle brackets (the name of a counterpart)
	 * @return the rows, sorted
	 */
	static Set<String> qualificationsIn(Harness h, Map<String, String> labels, String graph) {
		Set<String> rows = h.rows("SELECT (CONCAT(" + SHORT.formatted("?a") + ", \" \", " + SHORT.formatted("?p") + ", \" \", " + SHORT.formatted("?b") + ") AS ?q) WHERE { GRAPH " + graph
			+ " { ?a ?p ?b FILTER (?p = dec:disagreesWith || (?p = rdf:type && ?b IN (dec:delusionalWorld, dec:inconsistentWorld))) } }");
		return relabel(rows, labels, "?q=");
	}

	/**
	 * The results of the report that the controls of the datasets write, as {@code world -> compared @ focus on path (component)}.
	 * A part that is missing is a dash.
	 *
	 * @param h the dataset
	 * @param labels the label of a counterpart, by the short name the answer gives it
	 * @return the rows, sorted
	 */
	static Set<String> diagnoses(Harness h, Map<String, String> labels) {
		Set<String> rows = h.rows("SELECT (CONCAT(" + SHORT.formatted("?w") + ", \" -> \", COALESCE(" + SHORT.formatted("?other") + ", \"-\"), \" @ \", COALESCE(" + SHORT.formatted("?focus")
			+ ", \"-\"), \" on \", COALESCE(CONCAT(\"^\", " + SHORT.formatted("?inverse") + "), " + SHORT.formatted("?path") + ", \"-\"), \" (\", " + SHORT.formatted("?component") + ", \")\") AS ?d) WHERE { GRAPH dec:validationReport { "
			+ "?r a sh:ValidationResult ; sh:resultSeverity sh:Violation ; sh:resultMessage ?message ; sh:sourceConstraintComponent ?component ; dec:validatedWorld ?w "
			+ "FILTER (?component IN (dec:OwlInconsistency, dec:ClosedForViolation)) "
			+ "OPTIONAL { ?r dec:comparedWith ?other } OPTIONAL { ?r sh:focusNode ?focus } OPTIONAL { ?r sh:resultPath ?path OPTIONAL { ?path sh:inversePath ?inverse } } } }");
		return relabel(rows, labels, "?d=");
	}

	/**
	 * Everything the dataset answers, without the blank node that {@code [] dec:checkInconsistencies true} is: its label is new each time
	 * the data are loaded, so two loads of the same data are never equal with it.
	 *
	 * @param h the dataset
	 * @return the answers by graph
	 */
	static Map<String, Set<String>> answers(Harness h) {
		Map<String, Set<String>> kept = new java.util.TreeMap<>();
		h.snapshot().forEach((graph, rows) -> {
			Set<String> shown = new TreeSet<>(rows);
			shown.removeIf(row -> row.startsWith("_:") && row.contains(" dec:checkInconsistencies "));
			kept.put(graph, shown);
		});
		return kept;
	}

	/**
	 * The rows of a query on worlds, without the counterparts that are copies of a graph, whether or not there are any among them. A counterpart starts from the declared
	 * content of its graph, so a graph whose content is incoherent has incoherent counterparts in the worlds that cite it (E2); but an occurrence that holds what
	 * the graph holds is no counterpart, it has the name of the graph, and there may be none.
	 *
	 * @param h the dataset
	 * @param rows the rows of a query that returns worlds in {@code ?w}
	 * @param graph the graph whose copies are left out
	 * @return the rows that are not a copy of the graph
	 */
	static Set<String> withoutCopiesOf(Harness h, Set<String> rows, String graph) {
		Set<String> kept = new TreeSet<>(rows);
		kept.removeAll(h.rows("SELECT ?w WHERE { GRAPH dec:counterparts { ?w dec:counterpartOf " + graph + " } }"));
		return kept;
	}

	private static Set<String> relabel(Set<String> rows, Map<String, String> labels, String lead) {
		Set<String> shown = new TreeSet<>();
		for (String row : rows) {
			String text = row.substring(lead.length());
			for (Map.Entry<String, String> label : labels.entrySet()) {
				text = text.replace(label.getKey(), label.getValue());
			}
			shown.add(text);
		}
		return shown;
	}

	/**
	 * The short name that the answer gives a counterpart: the last part of its IRI.
	 *
	 * @param counterpart the full IRI
	 * @return the digest
	 */
	static String shortName(String counterpart) {
		return counterpart.substring(counterpart.lastIndexOf('/') + 1);
	}
}
