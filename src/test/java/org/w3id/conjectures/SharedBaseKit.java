/*
 * SPDX-License-Identifier: MIT
 * SharedBaseKit.java - support of the independent tests of the local confirmation of the violations in the cut validation.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ValidityReport;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMicroReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * What the independent tests of E08-T104a share: how a union of two graphs is validated by the cut validation ({@link SlicedValidation}) with the switches of {@code dec.opt.slicing.sharedBase}
 * set explicitly, how it is validated whole by Jena (the reference), and what the validation counted. Written from the contract ({@code docs/paper/studio-base-comune.md} §9; the switches and the
 * counters of {@link EvaluationStats}), not from the tests of the worker of the code. Every property that the cut reads is set here, always all of them, so that what another test or another
 * worker leaves in the system properties does not decide anything.
 */
final class SharedBaseKit {
	static final String[] PROFILES = { RDFSRuleReasonerFactory.URI, OWLMicroReasonerFactory.URI, OWLMiniReasonerFactory.URI, OWLFBRuleReasonerFactory.URI };
	static final String[] NAMES = { "RDFS", "Micro", "Mini", "Full" };

	/** Every property that the cut of the validations reads: they are all set and cleared by {@link #apply}. */
	static final List<String> PROPERTIES = List.of("dec.opt.slicing", "dec.opt.slicing.min", "dec.opt.slicing.maxSlice", "dec.opt.slicing.auto", "dec.opt.slicing.costGate", "dec.opt.slicing.validation",
		"dec.opt.slicing.validation.full", "dec.opt.slicing.module", "dec.opt.slicing.sharedBase", "dec.opt.slicing.sharedBase.memo", "dec.opt.slicing.sharedBase.confirm",
		"dec.opt.slicing.sharedBase.verify", "dec.opt.slicing.sharedBase.localConfirm");

	static {
		org.apache.jena.sys.JenaSystem.init();
	}

	private SharedBaseKit() {
	}

	/**
	 * What one validation of a union did.
	 *
	 * @param declined why the cut declined (the caller validates whole), or null when it was cut
	 * @param valid the verdict of the cut validation (meaningful if not declined)
	 * @param blamed the nodes that its report blames
	 * @param errors the errors of its report, as text (type and description), without blank nodes
	 * @param confirm how many whole-graph confirmations it made ({@link EvaluationStats.Validation#CONFIRM})
	 * @param union how many whole unions it validated ({@link EvaluationStats.Validation#UNION})
	 * @param pieces how many pieces it validated
	 * @param local how many validations of kind {@link EvaluationStats.Validation#LOCAL}
	 */
	record Cut(String declined, boolean valid, Set<Node> blamed, Set<String> errors, long confirm, long union, long pieces, long local) {
	}

	/** What Jena says of the whole union. */
	record Whole(boolean valid, Set<Node> blamed, Set<String> errors) {
	}

	/** Sets every property, from the map; a property that is not in the map is cleared. Returns what was there, for {@link #restore}. */
	static Map<String, String> apply(Map<String, String> values) {
		Map<String, String> before = new LinkedHashMap<>();
		for (String property : PROPERTIES) {
			before.put(property, System.getProperty(property));
			String value = values.get(property);
			if (value == null) {
				System.clearProperty(property);
			} else {
				System.setProperty(property, value);
			}
		}
		return before;
	}

	static void restore(Map<String, String> before) {
		before.forEach((property, value) -> {
			if (value == null) {
				System.clearProperty(property);
			} else {
				System.setProperty(property, value);
			}
		});
		SlicedValidation.declined = null;
		SlicedValidation.observer = null;
		SlicedValidation.vocabulary = null;
	}

	/** The properties of a cut at every size, one group a piece, both cost gates off, with {@code dec.opt.slicing.sharedBase} as given and the other three switches of it as given. */
	static Map<String, String> cutting(boolean sharedBase, String... more) {
		Map<String, String> values = new LinkedHashMap<>();
		values.put("dec.opt.slicing", "true");
		values.put("dec.opt.slicing.min", "1");
		values.put("dec.opt.slicing.maxSlice", "1");
		values.put("dec.opt.slicing.auto", "false");
		values.put("dec.opt.slicing.costGate", "false");
		values.put("dec.opt.slicing.validation", "true");
		values.put("dec.opt.slicing.validation.full", "true");
		values.put("dec.opt.slicing.sharedBase", String.valueOf(sharedBase));
		// the local confirmation is on by default since E08-T125a (sixth part); the tests of this kit that say what the confirmation does without it ask for it off, the ones of the option give their own value
		values.put("dec.opt.slicing.sharedBase.localConfirm", "false");
		for (int i = 0; i < more.length; i += 2) {
			values.put(more[i], more[i + 1]);
		}
		return values;
	}

	static Reasoner backend(String profile) {
		return BaseReasoners.create(profile, null, false);
	}

	static Graph closure(Reasoner backend, Graph graph) {
		Graph out = GraphFactory.createDefaultGraph();
		ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(graph)).getGraph().find().forEachRemaining(out::add);
		return out;
	}

	/** The statements that the backend has with no data at all: they are not part of what a control validates. */
	static Graph axioms(Reasoner backend) {
		Graph out = GraphFactory.createDefaultGraph();
		ModelFactory.createInfModel(backend, ModelFactory.createDefaultModel()).getGraph().find().forEachRemaining(out::add);
		return out;
	}

	static Graph union(Graph... parts) {
		Graph out = GraphFactory.createDefaultGraph();
		for (Graph part : parts) {
			part.find().forEachRemaining(out::add);
		}
		return out;
	}

	/** The union of the parts without the axioms of the backend: what the controls give to the validation. */
	static Graph thin(Reasoner backend, Graph... parts) {
		Graph axioms = axioms(backend);
		Graph out = GraphFactory.createDefaultGraph();
		for (Graph part : parts) {
			part.find().filterDrop(axioms::contains).forEachRemaining(out::add);
		}
		return out;
	}

	/**
	 * The errors of a report as the controls read them: the kind of error, what it says in its first line, and the node it blames (the culprit), not the order of the nodes it implicates and not how
	 * many times the same error is said (a bridge copied into two pieces says it twice).
	 */
	static Set<String> errors(ValidityReport report) {
		Set<String> errors = new TreeSet<>();
		report.getReports().forEachRemaining(found -> {
			if (found.isError()) {
				String description = String.valueOf(found.getDescription());
				String first = description.lines().findFirst().orElse("");
				String culprit = description.lines().filter(line -> line.startsWith("Culprit")).findFirst().orElse("");
				errors.add((found.getType() + "|" + first + "|" + culprit).replaceAll("Datatype\\[[^\\]]*\\]", "Datatype[_]").replaceAll("_:[^ ,)\\]>]+", "_:b").replaceAll("\\b[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\b", "uuid"));
			}
		});
		return errors;
	}

	static Whole whole(Reasoner backend, Graph thin) {
		ValidityReport report = ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(thin)).validate();
		return new Whole(report.isValid(), report.isValid() ? Set.of() : OwlControl.focuses(report), errors(report));
	}

	/** Whether a graph is valid by itself, for the groups that the cut may leave out: as the controls ask (the part with the axioms of the backend). */
	static Predicate<Graph> validAlone(Reasoner backend) {
		return part -> ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(part)).validate().isValid();
	}

	/**
	 * Validates the union of the parts by a new {@link SlicedValidation}, counting what it does. The properties must be in place ({@link #apply}).
	 *
	 * @param withParts whether the parts are asked to be valid by themselves (the controls do ask)
	 */
	static Cut cut(Reasoner backend, List<Graph> parts, boolean withParts) {
		Graph thin = thin(backend, parts.toArray(Graph[]::new));
		List<String> why = new ArrayList<>();
		SlicedValidation.declined = why::add;
		EvaluationStats stats = EvaluationStats.begin();
		try {
			ValidityReport report = new SlicedValidation().validate(backend, thin, parts, withParts ? validAlone(backend) : null);
			if (report == null) {
				return new Cut(why.isEmpty() ? "declined" : why.get(0), false, Set.of(), Set.of(), 0, 0, 0, 0);
			}
			return new Cut(null, report.isValid(), report.isValid() ? Set.of() : OwlControl.focuses(report), errors(report), stats.validations(EvaluationStats.Validation.CONFIRM),
				stats.validations(EvaluationStats.Validation.UNION), stats.validations(EvaluationStats.Validation.PIECE), stats.validations(EvaluationStats.Validation.LOCAL));
		} finally {
			EvaluationStats.end();
			SlicedValidation.declined = null;
		}
	}
}
