/*
 * SPDX-License-Identifier: MIT
 * DiagnosisSupport.java - what the acceptance tests of the diagnosis report and of the checks per world read from the answers.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.TreeSet;

import org.apache.jena.graph.Node;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.Quad;
import org.w3id.conjectures.DecDataset;

/**
 * The questions the tests of E06-T006b ask the dataset, all through SPARQL on the public interface, and the names they use.
 * A diagnosis is a {@code sh:ValidationResult} of {@code dec:validationReport} whose {@code sh:sourceConstraintComponent} is
 * {@code dec:OwlInconsistency} or {@code dec:ClosedForViolation}; the results of SHACL are not diagnoses here.
 */
final class DiagnosisSupport {
	/** Full IRI of the reality, the name a diagnosis gives it. */
	static final String REALITY = "http://w3id.org/conjectures/reality";
	/** The component of an OWL inconsistency of a world or of a disagreement found by OWL. */
	static final String OWL = "OwlInconsistency";
	/** The component of a violation of {@code dec:closedFor}. */
	static final String CLOSED_FOR = "ClosedForViolation";
	/** The global request of the checks, as the data write it. */
	static final String CHECK = Data.t("[] dec:checkInconsistencies true");
	/** A reporter cannot be a superhero: the schema that makes the examples of the Daily Planet clash. */
	static final String EXCLUSION = Data.t(":Reporter owl:disjointWith :Superhero");
	/** The results that the control of a pair of worlds writes, one text per result: {@code world|compared world or -|component}. */
	private static final String DIAGNOSES = """
		SELECT ?d WHERE {
		  GRAPH dec:validationReport {
		    ?r a sh:ValidationResult ; dec:validatedWorld ?w ; sh:sourceConstraintComponent ?c .
		    FILTER (?c IN (dec:OwlInconsistency, dec:ClosedForViolation))
		    OPTIONAL { ?r dec:comparedWith ?o }
		  }
		  BIND (CONCAT(STR(?w), "|", COALESCE(STR(?o), "-"), "|", STRAFTER(STR(?c), "http://w3id.org/conjectures/")) AS ?d)
		}""";
	/** The qualifications of the default graph that the controls write, one text per qualification. */
	private static final String QUALIFICATIONS = """
		SELECT ?q WHERE {
		  { ?a dec:disagreesWith ?b BIND (CONCAT("disagrees ", STR(?a), " ", STR(?b)) AS ?q) }
		  UNION { ?a a dec:delusionalWorld BIND (CONCAT("delusional ", STR(?a)) AS ?q) }
		  UNION { ?a a dec:inconsistentWorld BIND (CONCAT("inconsistent ", STR(?a)) AS ?q) }
		}""";
	/** The qualifications of the graph of a world, one text per qualification: what the controls say about the worlds that world contains (the principle of one level). */
	private static final String QUALIFICATIONS_IN = QUALIFICATIONS.replace("WHERE {", "WHERE { GRAPH <%s> {").replaceAll("\\}$", "} }");
	/** The predicates and the graph that belong to the answers only: the storage never holds them. */
	private static final Set<String> ANSWER_ONLY = Set.of("http://w3id.org/conjectures/validatedWorld", "http://w3id.org/conjectures/comparedWith",
		"http://w3id.org/conjectures/disagreesWith", "http://w3id.org/conjectures/inconsistentWorld", "http://www.w3.org/ns/shacl#conforms",
		"http://www.w3.org/ns/shacl#result", "http://www.w3.org/ns/shacl#resultSeverity");

	/** Static holder, not instantiable. */
	private DiagnosisSupport() {
	}

	/**
	 * The full IRI of a world of the examples.
	 *
	 * @param name the local name, or {@code reality}
	 * @return the IRI
	 */
	static String ex(String name) {
		return "reality".equals(name) ? REALITY : "urn:example:" + name;
	}

	/**
	 * The diagnoses of the report, one text per result: the world, the world it was compared with ({@code -} when there is none) and the
	 * local name of the component, separated by a vertical bar.
	 *
	 * @param h the dataset
	 * @return the texts
	 */
	static Set<String> diagnoses(Harness h) {
		Set<String> texts = new TreeSet<>();
		for (String row : h.rows(DIAGNOSES)) {
			texts.add(row.substring("?d=".length()));
		}
		return texts;
	}

	/**
	 * The worlds a component diagnosed by themselves, with no other world compared.
	 *
	 * @param h the dataset
	 * @param component the local name of the component
	 * @return the full IRIs of the worlds
	 */
	static Set<String> alone(Harness h, String component) {
		Set<String> worlds = new TreeSet<>();
		for (String text : diagnoses(h)) {
			String[] part = text.split("\\|");
			if ("-".equals(part[1]) && component.equals(part[2])) {
				worlds.add(part[0]);
			}
		}
		return worlds;
	}

	/**
	 * The pairs of worlds a component diagnosed as in disagreement, each pair once whatever the order of its two worlds.
	 *
	 * @param h the dataset
	 * @param component the local name of the component
	 * @return the pairs, as {@code first~second} with the two full IRIs in alphabetical order
	 */
	static Set<String> pairs(Harness h, String component) {
		Set<String> found = new TreeSet<>();
		for (String text : diagnoses(h)) {
			String[] part = text.split("\\|");
			if (!"-".equals(part[1]) && component.equals(part[2])) {
				found.add(pair(part[0], part[1]));
			}
		}
		return found;
	}

	/**
	 * A pair of worlds as the tests compare them.
	 *
	 * @param first the full IRI of a world
	 * @param second the full IRI of the other
	 * @return the two names in alphabetical order, joined by a tilde
	 */
	static String pair(String first, String second) {
		return first.compareTo(second) <= 0 ? first + "~" + second : second + "~" + first;
	}

	/**
	 * The qualifications that the controls wrote in the default graph, as {@code disagrees a b}, {@code delusional a}, {@code inconsistent a}.
	 *
	 * @param h the dataset
	 * @return the texts
	 */
	static Set<String> qualifications(Harness h) {
		Set<String> texts = new TreeSet<>();
		for (String row : h.rows(QUALIFICATIONS)) {
			texts.add(row.substring("?q=".length()));
		}
		return texts;
	}

	/**
	 * The qualifications that the controls wrote in the graph of a world, about the worlds it contains: they are not in the default graph, which holds only
	 * those about the reality (the principle of one level).
	 *
	 * @param h the dataset
	 * @param container the full IRI of the graph: a named world, or a counterpart
	 * @return the texts, as {@link #qualifications}
	 */
	static Set<String> qualificationsIn(Harness h, String container) {
		Set<String> texts = new TreeSet<>();
		for (String row : h.rows(QUALIFICATIONS_IN.formatted(container))) {
			texts.add(row.substring("?q=".length()));
		}
		return texts;
	}

	/**
	 * The qualifications that name a world.
	 *
	 * @param all the qualifications
	 * @param world the full IRI of the world
	 * @return the qualifications whose subject or object is the world
	 */
	static Set<String> about(Set<String> all, String world) {
		Set<String> kept = new TreeSet<>();
		for (String text : all) {
			if (Set.of(text.split(" ")).contains(world)) {
				kept.add(text);
			}
		}
		return kept;
	}

	/**
	 * The full IRIs of the counterparts that a text names.
	 *
	 * @param texts the texts, qualifications or diagnoses
	 * @return the names in the counterpart namespace, each once
	 */
	static Set<String> counterpartsNamedIn(Set<String> texts) {
		Set<String> names = new TreeSet<>();
		java.util.regex.Matcher found = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(Harness.COUNTERPART_NAMESPACE) + "[0-9a-f]+").matcher(String.join(" ", texts));
		while (found.find()) {
			names.add(found.group());
		}
		return names;
	}

	/**
	 * The nodes of type {@code sh:ValidationReport} in the report graph.
	 *
	 * @param h the dataset
	 * @return how many there are
	 */
	static int reports(Harness h) {
		return h.rows("SELECT ?r WHERE { GRAPH dec:validationReport { ?r a sh:ValidationReport } }").size();
	}

	/**
	 * Whether the report graph holds anything at all.
	 *
	 * @param h the dataset
	 * @return true when there is a report
	 */
	static boolean hasReport(Harness h) {
		return h.ask("ASK { GRAPH dec:validationReport { ?s ?p ?o } }");
	}

	/**
	 * Whether the graph lists the report graph among the graphs of the dataset.
	 *
	 * @param h the dataset
	 * @return true when {@code GRAPH ?g} finds it
	 */
	static boolean listsReport(Harness h) {
		return h.rows("SELECT DISTINCT ?g WHERE { GRAPH ?g { ?s ?p ?o } }").contains("?g=" + Harness.REPORT_GRAPH);
	}

	/**
	 * What {@code sh:conforms} says in the one report of the dataset.
	 *
	 * @param h the dataset, with exactly one report
	 * @return the value
	 */
	static boolean conforms(Harness h) {
		assertEquals(1, reports(h), "exactly one sh:ValidationReport");
		Set<String> values = h.rows("SELECT ?v WHERE { GRAPH dec:validationReport { ?r a sh:ValidationReport ; sh:conforms ?v } }");
		assertEquals(1, values.size(), "exactly one sh:conforms: " + values);
		return h.ask("ASK { GRAPH dec:validationReport { ?r a sh:ValidationReport ; sh:conforms true } }");
	}

	/**
	 * Checks that the one report holds every result and that the report agrees with them: it conforms exactly when there is none.
	 *
	 * @param h the dataset, with exactly one report
	 */
	static void assertCoherentReport(Harness h) {
		boolean conforms = conforms(h);
		Set<String> results = h.rows("SELECT ?r WHERE { GRAPH dec:validationReport { ?r a sh:ValidationResult } }");
		Set<String> listed = h.rows("SELECT ?r WHERE { GRAPH dec:validationReport { ?report a sh:ValidationReport ; sh:result ?r . ?r a sh:ValidationResult } }");
		assertEquals(results, listed, "every result hangs from the report");
		assertEquals(results.isEmpty(), conforms, "sh:conforms is true exactly when there is no result: " + results);
		assertEquals(0, h.rows("SELECT ?r WHERE { GRAPH dec:validationReport { ?r a sh:ValidationResult FILTER NOT EXISTS { ?r sh:resultSeverity ?s } } }").size(), "every result has a severity");
	}

	/**
	 * Checks that every diagnosis is a violation with a message in English, and that the text of the message says something.
	 *
	 * @param h the dataset
	 */
	static void assertViolationsWithEnglishMessages(Harness h) {
		Set<String> rows = h.rows("SELECT ?x WHERE { GRAPH dec:validationReport { ?r sh:sourceConstraintComponent ?c ; sh:resultSeverity ?s ; sh:resultMessage ?m ; dec:validatedWorld ?w "
			+ "OPTIONAL { ?r dec:comparedWith ?o } FILTER (?c IN (dec:OwlInconsistency, dec:ClosedForViolation)) "
			+ "BIND (CONCAT(STR(?w), \"|\", COALESCE(STR(?o), \"-\"), \"|\", STR(?c), \"|\", LANG(?m), \"|\", STR(?s), \"|\", STR(?m)) AS ?x) } }");
		// the same world compared with the same world can be found at two levels (a world and the occurrence of it inside another one have the name of the graph, when they hold what it holds), but the report has one result for both: ValidationReport.build drops the duplicates by their full identity (world, compared world, component, message, focus, path)
		Set<String> told = new TreeSet<>();
		for (String row : rows) {
			String[] part = row.substring("?x=".length()).split("\\|", 6);
			told.add(part[0] + "|" + part[1] + "|" + part[2].substring("http://w3id.org/conjectures/".length()));
		}
		assertEquals(diagnoses(h), told, "every diagnosis has a message and a severity: " + rows);
		for (String row : rows) {
			String[] part = row.substring("?x=".length()).split("\\|", 6);
			assertEquals("http://www.w3.org/ns/shacl#Violation", part[4], "a diagnosis is a violation: " + row);
			assertTrue(part[3].isEmpty() || part[3].startsWith("en"), "no language tag, or English: " + row);
			assertTrue(part[5].length() > 15 && part[5].contains(" "), "a sentence, not a code: " + part[5]);
			assertTrue(part[5].chars().allMatch(c -> c < 128), "English text: " + part[5]);
		}
	}

	/**
	 * What a check says about the worlds that have their own name, leaving out the occurrences nested in them: a world that cites another
	 * (a hypothesis cited from the reality, cited in turn inside the others) has nested counterparts, which the global check compares
	 * on their own account and which the tests of the nested check read.
	 *
	 * @param texts the diagnoses, the qualifications or the pairs
	 * @return the texts that name no counterpart
	 */
	static Set<String> named(Set<String> texts) {
		Set<String> kept = new TreeSet<>();
		for (String text : texts) {
			if (!text.contains(Harness.COUNTERPART_NAMESPACE)) {
				kept.add(text);
			}
		}
		return kept;
	}

	/**
	 * The results of the shapes, as {@code Harness.validationReport()} gives them, without the diagnoses of the checks.
	 *
	 * @param h the dataset
	 * @return the rows of the results whose component is not one of the two diagnoses
	 */
	static Set<String> shaclResults(Harness h) {
		return h.rows("SELECT ?focus ?world ?severity WHERE { GRAPH dec:validationReport { ?r a sh:ValidationResult ; sh:focusNode ?focus ; dec:validatedWorld ?world ; sh:resultSeverity ?severity "
			+ "FILTER NOT EXISTS { ?r sh:sourceConstraintComponent ?c FILTER (?c IN (dec:OwlInconsistency, dec:ClosedForViolation)) } } }");
	}

	/**
	 * What the storage of the dataset holds that belongs to the answers only: the report graph, the report vocabulary and the qualifications.
	 *
	 * @param dataset the dataset
	 * @return the offending quads, as text; empty when the storage holds the declared data only
	 */
	static Set<String> answerQuadsInStorage(DecDataset dataset) {
		DatasetGraph storage = dataset.getDatasetGraph();
		boolean transactional = storage.supportsTransactions();
		if (transactional) {
			storage.begin(ReadWrite.READ);
		}
		try {
			Set<String> found = new TreeSet<>();
			storage.find().forEachRemaining(quad -> {
				if (isAnswerOnly(quad)) {
					found.add(quad.toString());
				}
			});
			return found;
		} finally {
			if (transactional) {
				storage.end();
			}
		}
	}

	/**
	 * Whether a stored quad is something the reasoner writes in the answers.
	 *
	 * @param quad the quad
	 * @return true for the report graph, the report vocabulary and the qualifications
	 */
	private static boolean isAnswerOnly(Quad quad) {
		Node graph = quad.getGraph();
		Node predicate = quad.getPredicate();
		Node object = quad.getObject();
		return (graph != null && graph.isURI() && Harness.REPORT_GRAPH.equals(graph.getURI()))
			|| (predicate.isURI() && ANSWER_ONLY.contains(predicate.getURI()))
			|| (object.isURI() && (object.getURI().equals("http://www.w3.org/ns/shacl#ValidationReport") || object.getURI().equals("http://www.w3.org/ns/shacl#ValidationResult")
				|| object.getURI().equals("http://w3id.org/conjectures/delusionalWorld") || object.getURI().equals("http://w3id.org/conjectures/inconsistentWorld")));
	}
}
