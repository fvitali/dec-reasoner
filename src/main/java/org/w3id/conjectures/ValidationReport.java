/*
 * SPDX-License-Identifier: MIT
 * ValidationReport.java - the one diagnostic report of an evaluation: SHACL, OWL and closedFor.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.RDF_TYPE;
import static org.w3id.conjectures.DecUtils.SHACL_NS;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdf.model.AnonId;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.shacl.validation.ReportEntry;

/**
 * The diagnostic report of one evaluation, the graph {@code dec:validationReport} of the answers: a single
 * standard {@code sh:ValidationReport} whose results come from three sources. The SHACL validation gives its results as
 * the engine writes them. The controls {@code dec:checkInconsistencies} and {@code dec:closedFor} give a
 * {@code sh:ValidationResult} of severity {@code sh:Violation} for each diagnosis, with a message in English, the world
 * it is about ({@code dec:validatedWorld}) and, for a disagreement, the world it was compared with
 * ({@code dec:comparedWith}); {@code sh:sourceConstraintComponent} is {@link #OWL_INCONSISTENCY},
 * {@link #CLOSED_FOR_VIOLATION} or {@link #DELUSION_CONTRADICTION} (a world declared delusional); the warning of an ignored axiom ({@link #IGNORED_AXIOM}) has severity {@code sh:Warning}; and {@code sh:focusNode} and {@code sh:resultPath} are there when the control can tell them.
 * {@code sh:conforms} is true exactly when no result has been added.
 *
 * <p>The report is built from the results at the end of the controls and lives only in the answers, never in the store.
 * Its nodes are blank nodes whose label derives from the result, so the report is the same in every evaluation of the same
 * data (except for the blank nodes of complex SHACL paths, which Jena generates). Equal results are written once.
 *
 * <p>State: the results added so far, in order; one instance per evaluation, filled by {@link Validation} and
 * {@link WorldControls}.
 */
final class ValidationReport {
	/** The component of a diagnosis of OWL: a world, or the union of two worlds, that is not valid for the reasoner. */
	static final Node OWL_INCONSISTENCY = NodeFactory.createURI(DecUtils.decPrefix + "OwlInconsistency");
	/** The component of a diagnosis of {@code dec:closedFor}: two worlds with values that do not correspond. */
	static final Node CLOSED_FOR_VIOLATION = NodeFactory.createURI(DecUtils.decPrefix + "ClosedForViolation");
	/** The component of a diagnosis of a world declared delusional that the reality contradicts, or that cannot be delusional (reality, epistemic, shared). */
	static final Node DELUSION_CONTRADICTION = NodeFactory.createURI(DecUtils.decPrefix + "DelusionContradiction");
	/** The component of a warning about an axiom of the schema that would give the nature of a world or a predicate indirectly and is ignored ({@link IgnoredAxioms}). */
	static final Node IGNORED_AXIOM = NodeFactory.createURI(DecUtils.decPrefix + "IgnoredAxiom");
	private static final Node VALIDATED_WORLD = NodeFactory.createURI(DecUtils.decPrefix + "validatedWorld");
	private static final Node COMPARED_WITH = NodeFactory.createURI(DecUtils.decPrefix + "comparedWith");

	/**
	 * A result of the SHACL validation and the world it is reported for.
	 *
	 * @param world the name of the world ({@code dec:validatedWorld}): {@code dec:reality} or a name the world is known by
	 * @param comparedWith the other world of the pair whose union gave the result ({@code dec:comparedWith}), or null for a result of the world by itself
	 * @param entry the result, as the engine gives it
	 */
	private record Shacl(Node world, Node comparedWith, ReportEntry entry) {
	}

	/**
	 * A diagnosis of a control between worlds.
	 *
	 * @param world the world the diagnosis is about ({@code dec:validatedWorld})
	 * @param comparedWith the other world of a disagreement ({@code dec:comparedWith}), or null for a world alone
	 * @param component {@link #OWL_INCONSISTENCY}, {@link #CLOSED_FOR_VIOLATION}, {@link #DELUSION_CONTRADICTION} or {@link #IGNORED_AXIOM}
	 * @param message the explanation, in English
	 * @param focus the node the diagnosis is about ({@code sh:focusNode}), or null if the control cannot tell
	 * @param path the predicate involved ({@code sh:resultPath}), or null
	 * @param inverse whether the path is the inverse of {@code path} ({@code [ sh:inversePath p ]})
	 */
	record Diagnosis(Node world, Node comparedWith, Node component, String message, Node focus, Node path, boolean inverse) {
	}

	private final List<Shacl> shacl = new ArrayList<>();
	private final List<Diagnosis> diagnoses = new ArrayList<>();

	/**
	 * Adds a result of the SHACL validation.
	 *
	 * @param world the name of the world it is reported for
	 * @param entry the result
	 */
	void add(Node world, ReportEntry entry) {
		shacl.add(new Shacl(world, null, entry));
	}

	/**
	 * Adds a result of the SHACL validation that the union of two worlds has and neither has by itself: it is reported for one of them
	 * and says which is the other ({@code dec:comparedWith}), as every result of a comparison does.
	 *
	 * @param world the name of the world it is reported for
	 * @param comparedWith the name of the other world of the pair
	 * @param entry the result
	 */
	void add(Node world, Node comparedWith, ReportEntry entry) {
		shacl.add(new Shacl(world, comparedWith, entry));
	}

	/**
	 * Whether no result has been added yet.
	 *
	 * @return true while the report holds no result of any source
	 */
	boolean isEmpty() {
		return shacl.isEmpty() && diagnoses.isEmpty();
	}

	/**
	 * Adds a diagnosis of a control between worlds.
	 *
	 * @param diagnosis the diagnosis
	 */
	void add(Diagnosis diagnosis) {
		diagnoses.add(diagnosis);
	}

	/**
	 * The identity of a SHACL result, independent of the world it was found in.
	 *
	 * @param entry a result
	 * @return a text that two equal results share
	 */
	static String key(ReportEntry entry) {
		return String.join("|", text(entry.focusNode()), text(entry.source()), text(entry.sourceConstraintComponent()),
			text(entry.resultPath()), text(entry.value()), text(entry.severity() == null ? null : entry.severity().level()), text(entry.message()));
	}

	/** The text of a part of a result's identity, or a dash for a part the result does not have. */
	private static String text(Object part) {
		return part == null ? "-" : part.toString();
	}

	/**
	 * Builds the report: a standard report with {@code dec:validatedWorld} on every result; a report with no result conforms.
	 *
	 * @return the report as a graph
	 */
	Graph build() {
		Model model = ModelFactory.createDefaultModel();
		Resource report = model.createResource(new AnonId("decReport"));
		report.addProperty(model.createProperty(RDF_TYPE.getURI()), model.createResource(SHACL_NS + "ValidationReport"));
		report.addLiteral(model.createProperty(SHACL_NS + "conforms"), shacl.isEmpty() && diagnoses.isEmpty());
		Set<String> seen = new LinkedHashSet<>();
		for (Shacl result : shacl) {
			String identity = result.world() + "|" + text(result.comparedWith()) + "|" + key(result.entry());
			if (seen.add(identity)) {
				report.addProperty(model.createProperty(SHACL_NS + "result"), shaclResult(model, result, identity));
			}
		}
		for (Diagnosis diagnosis : diagnoses) {
			String identity = String.join("|", text(diagnosis.world()), text(diagnosis.comparedWith()), text(diagnosis.component()), text(diagnosis.message()),
				text(diagnosis.focus()), text(diagnosis.path()), String.valueOf(diagnosis.inverse()));
			if (seen.add(identity)) {
				report.addProperty(model.createProperty(SHACL_NS + "result"), diagnosisResult(model, diagnosis, identity));
			}
		}
		return model.getGraph();
	}

	/**
	 * A SHACL result: the engine writes it under a report resource it is given, and it is copied under a label that
	 * derives from its identity, so the report is the same in every evaluation of the same data.
	 */
	private static Resource shaclResult(Model model, Shacl result, String identity) {
		Model made = ModelFactory.createDefaultModel();
		Resource madeReport = made.createResource();
		result.entry().generate(made, madeReport);
		Resource generated = madeReport.getPropertyResourceValue(made.createProperty(SHACL_NS + "result"));
		Resource node = model.createResource(new AnonId("dec" + DecUtils.digest(identity)));
		made.getGraph().find().forEachRemaining(t -> {
			if (!t.getSubject().equals(madeReport.asNode())) {
				model.getGraph().add(Triple.create(t.getSubject().equals(generated.asNode()) ? node.asNode() : t.getSubject(), t.getPredicate(), t.getObject()));
			}
		});
		node.addProperty(model.createProperty(VALIDATED_WORLD.getURI()), model.asRDFNode(result.world()));
		if (result.comparedWith() != null) {
			node.addProperty(model.createProperty(COMPARED_WITH.getURI()), model.asRDFNode(result.comparedWith()));
		}
		return node;
	}

	/** The result of a diagnosis: a violation of the component (a warning for an ignored axiom), about a world and possibly compared with another. */
	private static Resource diagnosisResult(Model model, Diagnosis diagnosis, String identity) {
		Resource node = model.createResource(new AnonId("dec" + DecUtils.digest(identity)));
		node.addProperty(model.createProperty(RDF_TYPE.getURI()), model.createResource(SHACL_NS + "ValidationResult"));
		node.addProperty(model.createProperty(SHACL_NS + "resultSeverity"), model.createResource(SHACL_NS + (diagnosis.component().equals(IGNORED_AXIOM) ? "Warning" : "Violation")));
		node.addProperty(model.createProperty(SHACL_NS + "resultMessage"), diagnosis.message());
		node.addProperty(model.createProperty(SHACL_NS + "sourceConstraintComponent"), model.asRDFNode(diagnosis.component()));
		node.addProperty(model.createProperty(VALIDATED_WORLD.getURI()), model.asRDFNode(diagnosis.world()));
		if (diagnosis.comparedWith() != null) {
			node.addProperty(model.createProperty(COMPARED_WITH.getURI()), model.asRDFNode(diagnosis.comparedWith()));
		}
		if (diagnosis.focus() != null) {
			node.addProperty(model.createProperty(SHACL_NS + "focusNode"), model.asRDFNode(diagnosis.focus()));
		}
		if (diagnosis.path() != null) {
			Resource path = model.asRDFNode(diagnosis.path()).asResource();
			if (diagnosis.inverse()) {
				Resource inverse = model.createResource(new AnonId("dec" + DecUtils.digest(identity + "|inverse")));
				inverse.addProperty(model.createProperty(SHACL_NS + "inversePath"), path);
				path = inverse;
			}
			node.addProperty(model.createProperty(SHACL_NS + "resultPath"), path);
		}
		return node;
	}
}
