/*
 * SPDX-License-Identifier: MIT
 * AcceptanceData.java - data and readings shared by the acceptance tests of E06-T007 (delusion, disagreement, forms in the worlds).
 */
package org.w3id.conjectures.batteria;

import static org.w3id.conjectures.batteria.Data.t;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * What the three acceptance classes of the delusion share: the form that says a painting has one author, the readings of the
 * answers that the existing helpers of {@link Diagnoses} do not give, and the way a counterpart is named from the data.
 */
final class AcceptanceData {
	static final Map<String, String> NO_LABELS = Map.of();
	/** The qualification of the reality that the tests ask for most. */
	static final String REALITY_INCONSISTENT = "dec:reality a dec:inconsistentWorld";
	/** A form written in the data: a painting has at most one author (the open-world way to say that two attributions contend). */
	static final String SINGLE_AUTHOR = """
		:SingleAuthorShape a sh:NodeShape ;
		  sh:targetSubjectsOf :attributedTo ;
		  sh:property :SingleAuthorPath .
		:SingleAuthorPath a sh:PropertyShape ; sh:path :attributedTo ; sh:maxCount 1 .
		""";
	/** The same form as a shapes file, which needs its prefixes. */
	static final String SINGLE_AUTHOR_FILE = "@prefix : <urn:example:> .\n@prefix sh: <http://www.w3.org/ns/shacl#> .\n" + SINGLE_AUTHOR;
	/** Salvator Mundi given to Leonardo. */
	static final String LEONARDO = t(":SalvatorMundi :attributedTo :Leonardo");
	/** Salvator Mundi given to Boltraffio. */
	static final String BOLTRAFFIO = t(":SalvatorMundi :attributedTo :Boltraffio");
	/** The query that lists the results of the report that tell a contradiction of a declared delusion. */
	private static final String CONTRADICTIONS = "SELECT (CONCAT(REPLACE(STR(?w), \"^.*[/:#]\", \"\"), \" -> \", REPLACE(STR(?other), \"^.*[/:#]\", \"\"), "
		+ "\" (DelusionContradiction)\") AS ?d) WHERE { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent dec:DelusionContradiction ; "
		+ "dec:validatedWorld ?w ; dec:comparedWith ?other } }";

	private AcceptanceData() {
	}

	/**
	 * The results of the report that tell that a world declared delusional is contradicted: {@code validated -> compared (DelusionContradiction)}.
	 *
	 * @param h the dataset
	 * @param labels the label of a counterpart, by the short name the answer gives it
	 * @return the rows, sorted
	 */
	static Set<String> contradictions(Harness h, Map<String, String> labels) {
		Set<String> shown = new TreeSet<>();
		for (String row : h.rows(CONTRADICTIONS)) {
			String text = row.substring("?d=".length());
			for (Map.Entry<String, String> label : labels.entrySet()) {
				text = text.replace(label.getKey(), label.getValue());
			}
			shown.add(text);
		}
		return shown;
	}

	/**
	 * Whether the report has a result of the DelusionContradiction component, whoever it is about.
	 *
	 * @param h the dataset
	 * @return whether there is one
	 */
	static boolean hasContradiction(Harness h) {
		return h.ask("ASK { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent dec:DelusionContradiction } }");
	}

	/**
	 * The rows that speak of a world, in any position.
	 *
	 * @param rows the rows of {@link Diagnoses#qualifications}
	 * @param name the short name or the label
	 * @return the rows that contain it as a word
	 */
	static Set<String> mentioning(Set<String> rows, String name) {
		Set<String> kept = new TreeSet<>();
		for (String row : rows) {
			for (String word : row.split(" ")) {
				if (word.equals(name)) {
					kept.add(row);
				}
			}
		}
		return kept;
	}

	/**
	 * The name that the answers give to the counterpart cited by an attribution, taken from a dataset loaded with the data.
	 *
	 * @param data the TriG text
	 * @param world the graph that holds the attribution, as written in a query: {@code :Outer} or {@code <counterpart>}
	 * @param lead the subject and predicate of the attribution
	 * @return the full IRI of the counterpart
	 */
	static String counterpart(String data, String world, String lead) {
		return Harness.fresh(Profile.IO).load(data).citedIn(world, lead);
	}

	/**
	 * The declaration that a world is delusional.
	 *
	 * @param world the name as written in TriG ({@code :Outer} or {@code <counterpart>})
	 * @return the triple
	 */
	static String declaredDelusional(String world) {
		return t(world + " a dec:delusionalWorld");
	}
}
