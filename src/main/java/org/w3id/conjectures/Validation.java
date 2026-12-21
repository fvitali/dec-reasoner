/*
 * SPDX-License-Identifier: MIT
 * Validation.java - SHACL validation of the worlds: a phase separate from the inference.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.SHACL_NS;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.compose.Union;
import org.apache.jena.shacl.ShaclValidator;
import org.apache.jena.shacl.Shapes;
import org.apache.jena.shacl.validation.ReportEntry;
import org.apache.jena.shacl.validation.Severity;

/**
 * The SHACL validation of a dataset, after the inference and whatever backend produced it. It does not infer: SHACL here only
 * validates (decision of 2026-11-26, "SHACL is separate from inference"). The shapes declare the world closed for the
 * properties they constrain, so a missing value is a violation.
 *
 * <p>What a world is validated against follows the permeation (E06): the shapes of the file ({@code dec:shapesFile}) are global
 * and hold for the reality, as the default graph does; the shapes written in the data are content like any other and hold in a world when
 * they are in its closure ({@link WorldFragments}). The criterion of the delusion is the one of every disagreement: two worlds
 * disagree when the union of their content violates a shape that neither violates alone, the shapes of the union being those of the two.
 * Only results of severity {@code sh:Violation} count: a {@code sh:Warning} or {@code sh:Info} appears in the report and qualifies nobody.
 * The results that a world has by itself, the reality's too (a work without author, say), are not the union's: they stay in the report with
 * {@code dec:validatedWorld} the world; a violation that is not a missing value makes the world, the reality included, inconsistent when its control is asked for, and a union's result that is not a missing value is a disagreement ({@link #hasContradiction}, the same criterion for both). A result is the same result when focus
 * node, source shape, constraint component, path, value, severity and message coincide ({@link ValidationReport#key}). {@link ShaclRun} does it
 * for one evaluation, and {@link WorldControls} decides what the results of a pair mean.
 *
 * <p>The results go to the {@link ValidationReport}, which is also where the controls of {@link WorldControls} write their diagnoses (OWL and closedFor):
 * one report for the three. The report is a graph of standard SHACL ({@code sh:ValidationReport}, {@code sh:ValidationResult}), named
 * {@link #REPORT_GRAPH}, that SPARQL reads with {@code GRAPH dec:validationReport}. Each result also has
 * {@code dec:validatedWorld}. The nodes of the report are blank nodes with a label derived from the result, stable between evaluations
 * (except for the blank nodes of complex paths, which Jena generates).
 *
 * <p>A dataset has a validation only when SHACL is on ({@code dec:validate} not false): without it neither the shapes
 * of the file nor those written in the worlds apply. Shapes written in the data that are not valid are reported in the
 * log once for each state of the data, not at every evaluation.
 *
 * <p>State: the global shapes (possibly none), immutable and shared by every evaluation; the problems reported by the
 * last evaluation, to report only those that are new; one instance per dataset.
 */
final class Validation {
	/** The named graph that holds the report; it exists only when validation is active. */
	static final Node REPORT_GRAPH = NodeFactory.createURI(DecUtils.decPrefix + "validationReport");
	private static final DecLog log = DecLog.of(DecLog.DATASET);

	/** A query whose form, after the prologue, is SELECT. */
	private static final Pattern SELECT = Pattern.compile("\\A(\\s*(PREFIX\\s+\\S*\\s*<[^>]*>|BASE\\s*<[^>]*>|#[^\\n]*\\n))*\\s*SELECT\\b", Pattern.CASE_INSENSITIVE);

	private final Graph globalGraph;
	private final Shapes shapes;
	/** The problems with the shapes in the data that the last evaluation found; replaced by each evaluation. */
	private Set<String> reported = Set.of();

	/**
	 * Creates the validation with the given shapes.
	 *
	 * @param globalGraph the global shapes, as RDF, or null for none
	 * @param shapes the parsed global shapes, or null for none
	 */
	private Validation(Graph globalGraph, Shapes shapes) {
		this.globalGraph = globalGraph;
		this.shapes = shapes;
	}

	/**
	 * The global shapes, as RDF.
	 *
	 * @return the graph of the shapes file, or null when the dataset has none
	 */
	Graph globalShapes() {
		return globalGraph;
	}

	/**
	 * The validation that uses only the shapes written in the worlds, for a dataset with no shapes file.
	 *
	 * @return a new validation, with no global shapes
	 */
	static Validation dataOnly() {
		return new Validation(null, null);
	}

	/**
	 * Parses a shapes graph and checks it once, when the dataset opens: it must hold at least one shape; every shape
	 * that another refers to ({@code sh:node}, {@code sh:not}, {@code sh:and}, {@code sh:or}, {@code sh:xone}; Jena
	 * itself refuses a missing {@code sh:property}) must exist, because the engine would take a missing one for an
	 * empty shape that every node satisfies; and every {@code sh:select} must be a SELECT query (any SELECT: the
	 * engine ignores a query of another form, an ASK for instance, and would report conformity).
	 *
	 * @param graph the shapes, as RDF
	 * @return the shapes, ready to validate with
	 * @throws IllegalArgumentException if the graph is not a valid SHACL shapes graph, has no shape, refers to a shape
	 *         that does not exist, or has a {@code sh:select} that is not a SELECT
	 */
	static Validation of(Graph graph) {
		try {
			Shapes parsed = parseChecked(graph);
			if (parsed.isEmpty()) {
				throw new IllegalArgumentException("the shapes graph holds no shape");
			}
			return new Validation(graph, parsed);
		} catch (RuntimeException e) {
			throw new IllegalArgumentException("invalid SHACL shapes graph (dec:shapesFile): " + e.getMessage(), e);
		}
	}

	/**
	 * Parses a shapes graph and checks that every shape another refers to exists and every {@code sh:select} is a SELECT
	 * (see {@link #of}); an empty result is not an error here.
	 *
	 * @param graph the shapes, as RDF
	 * @return the shapes, possibly none
	 * @throws RuntimeException if the graph is not valid
	 */
	private static Shapes parseChecked(Graph graph) {
		Shapes parsed = Shapes.parse(graph);
		// the parser makes an empty shape for a name it does not find: a shape with no statement in the graph is a dangling reference
		parsed.getShapeMap().keySet().forEach(shape -> {
			if (!graph.contains(shape, Node.ANY, Node.ANY)) {
				throw new IllegalArgumentException("a shape refers to " + shape + ", which is not a shape of the shapes graph");
			}
		});
		graph.find(Node.ANY, NodeFactory.createURI(SHACL_NS + "select"), Node.ANY).forEachRemaining(t -> {
			// the engine ignores a constraint that is not a SELECT and would report conformity: refuse it instead
			if (!t.getObject().isLiteral() || !SELECT.matcher(t.getObject().getLiteralLexicalForm()).find()) {
				throw new IllegalArgumentException("unsupported SPARQL constraint, only SELECT is supported: " + t.getObject());
			}
		});
		return parsed;
	}

	/**
	 * The global shapes together with the ones a world holds in its data. Shapes in the data that are not valid are
	 * not applied and the problem is written to the log: an evaluation does not fail on data (unlike the shapes file, which
	 * is configuration and refuses to open).
	 *
	 * @param worldShapes the graph to read shapes from, or null
	 * @param withGlobal whether the global shapes are added (the reality's) or only the world's own are used
	 * @param problems where the problem is added when the shapes in the data are not valid
	 * @return the shapes to validate with, or null when there are none
	 */
	Shapes shapesWith(Graph worldShapes, boolean withGlobal, Set<String> problems) {
		Shapes fallback = withGlobal ? shapes : null;
		if (worldShapes == null) {
			return fallback;
		}
		try {
			Shapes parsed = parseChecked(withGlobal && globalGraph != null ? new Union(globalGraph, worldShapes) : worldShapes);
			return parsed.isEmpty() ? fallback : parsed;
		} catch (RuntimeException e) {
			problems.add("the shapes written in the worlds are not applied: " + e.getMessage());
			return fallback;
		}
	}

	/**
	 * Starts the validation of one evaluation.
	 *
	 * @param reality dec:reality, as {@link WorldControls} evaluates it: the world the global shapes hold for
	 * @param fragments the shapes written in the worlds
	 * @param report receives the results
	 * @param content what a world holds by itself, for the validation of a world and of its pairs ({@link ShaclRun})
	 * @return the run, or null when there is nothing to validate with (no global shape and none in the data), so no report exists for SHACL
	 */
	ShaclRun start(DecWorld reality, WorldFragments fragments, ValidationReport report, java.util.function.Function<DecWorld, Graph> content) {
		if (shapes == null && !fragments.anyShapes()) {
			reportProblems(Set.of());
			return null;
		}
		return new ShaclRun(this, reality, fragments, report, content);
	}

	/**
	 * Logs the problems with the shapes in the data that the previous evaluation did not have, and remembers these
	 * for the next one: an evaluation of unchanged data repeats the same problems and says nothing.
	 */
	synchronized void reportProblems(Set<String> found) {
		for (String problem : found) {
			if (!reported.contains(problem)) {
				log.warn(problem);
			}
		}
		reported = found;
	}

	/** The components of SHACL whose violation is incompleteness under the open world, not a contradiction: a value that is not there yet. */
	private static final Set<Node> INCOMPLETENESS = Set.of(NodeFactory.createURI(SHACL_NS + "MinCountConstraintComponent"),
		NodeFactory.createURI(SHACL_NS + "QualifiedMinCountConstraintComponent"), NodeFactory.createURI(SHACL_NS + "HasValueConstraintComponent"));

	/**
	 * Whether any result is a violation of a constraint that the data contradict: a missing value ({@code sh:minCount}, {@code sh:qualifiedMinCount},
	 * {@code sh:hasValue}) is incompleteness and stays in the report only (F6). The only criterion for both uses: the results of a world by itself
	 * ({@link WorldControls}, its inconsistency) and the results that the union of two worlds has and neither has by itself ({@link ShaclRun#introduced}, their disagreement).
	 *
	 * @param entries the results of a world by itself, or those of a union that neither world has
	 * @return true if one has severity {@code sh:Violation} and is not a missing value
	 */
	static boolean hasContradiction(List<ReportEntry> entries) {
		return entries.stream().anyMatch(entry -> Severity.Violation.equals(entry.severity()) && !INCOMPLETENESS.contains(entry.sourceConstraintComponent()));
	}

	/** The results of validating a data graph, in the order the engine gives them. */
	static List<ReportEntry> validate(Shapes toApply, Graph data) {
		return new ArrayList<>(ShaclValidator.get().validate(toApply, data).getEntries());
	}
}
