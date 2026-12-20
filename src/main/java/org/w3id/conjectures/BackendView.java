/*
 * SPDX-License-Identifier: MIT
 * BackendView.java - the part of the content of a world that the backend can use for the validity of a union: the unions that differ in nothing else are one.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.util.iterator.ExtendedIterator;

/**
 * The content of a world as the validity of the backend sees it (step 3 of {@code docs/paper/progetto-controparti-condivise.md}, section 8 of it for the proof): the closure of a world holds,
 * besides what the schema of the data can use, the statements that cite worlds ({@code :a :believes :W}), which differ from a world to the other, as the counterparts do, and which the
 * validation of a union never reads. Two unions whose contents differ only in those statements are one question to the backend, and its answer is the same: so the memories of the
 * validations ({@link OwlControl}) are by the content without them, and the backend is given the content without them.
 *
 * <p><b>What is left out.</b> The statements whose predicate is cognitive ({@link Declarations#isCognitive}) and <i>inert</i>, whose object is not a literal. A predicate is inert when it is not
 * a term of the vocabulary of RDF, RDFS, OWL or XSD (a cognitive predicate taken from them, as {@code rdfs:isDefinedBy}, has axioms of the backend that the data do not show) and, in the data
 * that reach the backend (every declared graph, the statements the worlds keep apart left out: {@link Permeation#isKeptApart}), it is neither the subject nor the object of a statement,
 * so no axiom, property characteristic or class restriction says anything about it. Besides, no statement of the data names the vocabulary that the rules apply to the types they derive for
 * the terms of a statement without naming the predicate: a statement of the schema (predicate of RDF, RDFS or OWL) or about a term of the vocabulary (subject) whose subject or object is a term of RDF, RDFS or OWL ({@code rdf:type}, {@code rdfs:Resource}, {@code rdf:Property},
 * {@code owl:Thing}, {@code rdfs:Class}, {@code owl:ObjectProperty}...) forbids the projection, for every engine alike (see {@link #namesVocabulary}). The reasoners of Jena that are standard
 * (RDFS, OWL Micro, Mini, Full) read a statement with an inert predicate only through the rules that have a variable for the predicate, which give nothing but typings of its terms and copies of
 * the statement for the names that are the same, so the validity of the union, and the nodes the report names, are those of the union without it; the check {@value #PROPERTY}{@code =verify}
 * makes both validations and fails when the two differ.
 *
 * <p>The switch is the system property {@value #PROPERTY}: {@code true} (the default), {@code false} (the content as it is, the reference of the differential tests), {@code verify}.
 * Without the shortcuts of {@link OwlControl} (a backend that is not standard) nothing is left out.
 *
 * <p>State: the inert predicates, and the view of each graph, made once (by identity); safe for threads, as the validations that use it are.
 */
final class BackendView {
	/** The system property of the switch: {@code true} (the default), {@code false} or {@code verify}. */
	static final String PROPERTY = "dec.opt.projectUnions";

	/** How the content is projected. */
	enum Mode {
		/** The content is validated as it is. */
		OFF,
		/** The inert statements are left out. */
		ON,
		/** The inert statements are left out, and each validation is also made on the content as it is and the two must agree. */
		VERIFY
	}

	private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	private static final String RDFS = "http://www.w3.org/2000/01/rdf-schema#";
	private static final String OWL = "http://www.w3.org/2002/07/owl#";
	private static final List<String> VOCABULARIES = List.of(RDF, RDFS, OWL, "http://www.w3.org/2001/XMLSchema#");
	private static final String RDF_TYPE = RDF + "type";
	private static final String RDF_NIL = RDF + "nil";
	/** The classes that a rule of the backend gives to the terms of every statement: even a declaration of a term of them is not projected. */
	private static final List<String> GENERIC_TERMS = List.of(RDFS + "Resource", RDF + "Property", OWL + "Thing", OWL + "Nothing");
	private static final BackendView NONE = new BackendView(Mode.OFF, Set.of());

	private final Mode mode;
	private final Set<Node> inert;
	private final Map<Graph, Graph> views = Collections.synchronizedMap(new IdentityHashMap<>());

	private BackendView(Mode mode, Set<Node> inert) {
		this.mode = mode;
		this.inert = inert;
	}

	/** @return the mode the property says: on unless it is {@code false}, or {@code verify} */
	static Mode modeFromProperty() {
		return modeOf(PROPERTY);
	}

	/**
	 * The mode that a switch of three values says ({@code true}, {@code false}, {@code verify}), on when unset.
	 *
	 * @param property the system property of the switch
	 * @return the mode: on unless the property is {@code false}, or {@code verify}
	 */
	static Mode modeOf(String property) {
		String value = System.getProperty(property, "true").trim();
		return "false".equalsIgnoreCase(value) ? Mode.OFF : "verify".equalsIgnoreCase(value) ? Mode.VERIFY : Mode.ON;
	}

	/** @return a view that leaves nothing out */
	static BackendView none() {
		return NONE;
	}

	/**
	 * The view for the data of an evaluation.
	 *
	 * @param mode how to project
	 * @param declarations the global declarations, which say which predicates are cognitive
	 * @param reality the declared graph of the reality (the default graph)
	 * @param declared the declared graphs of the worlds, each as the worlds hold it
	 * @return the view, which leaves nothing out when the mode is off or no predicate is inert
	 */
	static BackendView of(Mode mode, Declarations declarations, Graph reality, Iterable<Graph> declared) {
		if (mode == Mode.OFF) {
			return NONE;
		}
		Set<Node> candidates = new LinkedHashSet<>();
		for (Node predicate : declarations.cognitivePredicates()) {
			if (!isStandardVocabulary(predicate)) {
				candidates.add(predicate);
			}
		}
		if (candidates.isEmpty()) {
			return NONE;
		}
		Set<Graph> graphs = Collections.newSetFromMap(new IdentityHashMap<>());
		graphs.add(reality);
		declared.forEach(graphs::add);
		for (Graph graph : graphs) {
			boolean inReality = graph == reality;
			for (Triple t : new ArrayList<>(graph.find().toList())) {
				if (Permeation.isKeptApart(t, inReality, declarations)) {
					continue;
				}
				if (namesVocabulary(t)) {
					return NONE;
				}
				candidates.remove(t.getSubject());
				candidates.remove(t.getObject());
			}
			if (candidates.isEmpty()) {
				return NONE;
			}
		}
		return new BackendView(mode, Set.copyOf(candidates));
	}

	/** Whether a term is of the vocabulary of RDF, RDFS, OWL or XSD. */
	private static boolean isStandardVocabulary(Node term) {
		if (!term.isURI()) {
			return false;
		}
		String uri = term.getURI();
		return VOCABULARIES.stream().anyMatch(uri::startsWith);
	}

	/**
	 * Whether a statement of the data says something about the vocabulary that the rules apply to the types they derive: it is a statement of the schema (its predicate is a term of RDF, RDFS or OWL)
	 * or is about a term of the vocabulary (its subject is one), and the vocabulary is named by it. Forbidding are: a subject that is a term of RDF, RDFS or OWL ({@code rdf:type rdfs:domain :C},
	 * {@code owl:Class rdfs:subClassOf :C}); an object that is one of {@link #GENERIC_TERMS}, in any statement; an object that is a term of RDF, RDFS or OWL in a statement of the schema
	 * ({@code :C rdfs:subClassOf owl:ObjectProperty}, {@code [ owl:onProperty rdf:type ]}). Not forbidding: the predicate, whatever it is (the structural use); the declaration {@code (s rdf:type K)}
	 * of a term that is not of the vocabulary ({@code :C a owl:Class}, {@code _:r a owl:Restriction}), which says something only about {@code s}; the end of a list ({@code rdf:nil}); and a term of the
	 * vocabulary as the value of a property of the data ({@code :claim :aboutProperty owl:differentFrom}), which is an individual for the rules: an axiom that makes it more than that is a statement
	 * of the schema, and forbids.
	 */
	private static boolean namesVocabulary(Triple t) {
		Node object = t.getObject();
		if (isCoreVocabulary(t.getSubject())) {
			return true;
		}
		if (!isCoreVocabulary(object) || RDF_NIL.equals(object.getURI())) {
			return false;
		}
		if (GENERIC_TERMS.contains(object.getURI())) {
			return true;
		}
		return !RDF_TYPE.equals(t.getPredicate().getURI()) && isCoreVocabulary(t.getPredicate());
	}

	/** Whether a term is of the vocabulary of RDF, RDFS or OWL (the namespaces the rule sets of the backend are written in). */
	private static boolean isCoreVocabulary(Node term) {
		if (!term.isURI()) {
			return false;
		}
		String uri = term.getURI();
		return uri.startsWith(RDF) || uri.startsWith(RDFS) || uri.startsWith(OWL);
	}

	/** @return how the content is projected */
	Mode mode() {
		return mode;
	}

	/** @return whether some statement is left out of the validations */
	boolean active() {
		return !inert.isEmpty();
	}

	/** @return the predicates whose statements are left out */
	Set<Node> inertPredicates() {
		return inert;
	}

	/**
	 * Whether a statement is left out: a statement of an inert predicate that does not have a literal as its object.
	 *
	 * @param t a statement
	 * @return true if the backend does not read it
	 */
	boolean leavesOut(Triple t) {
		return !inert.isEmpty() && !t.getObject().isLiteral() && inert.contains(t.getPredicate());
	}

	/**
	 * The content of a graph without the statements the backend does not read: the graph itself when it has none of them.
	 *
	 * @param graph a graph that nobody writes any more
	 * @return the graph, or a read-only view of it
	 */
	Graph of(Graph graph) {
		if (inert.isEmpty() || graph instanceof Projected) {
			return graph;
		}
		Graph known = views.get(graph);
		if (known == null) {
			int left = 0;
			for (Node predicate : inert) {
				var triples = graph.find(Node.ANY, predicate, Node.ANY);
				try {
					while (triples.hasNext()) {
						if (!triples.next().getObject().isLiteral()) {
							left++;
						}
					}
				} finally {
					triples.close();
				}
			}
			known = left == 0 ? graph : new Projected(graph, this, graph.size() - left);
			Graph before = views.putIfAbsent(graph, known);
			if (before != null) {
				known = before;
			} else if (left > 0) {
				EvaluationStats.current().addOutside(EvaluationStats.Counter.PROJECTED_GRAPHS, 1);
				EvaluationStats.current().addOutside(EvaluationStats.Counter.PROJECTED_TRIPLES, left);
			}
		}
		return known;
	}

	/** A graph without the statements of a view; read only. */
	private static final class Projected extends GraphBase {
		private final Graph base;
		private final BackendView view;
		private final int size;

		Projected(Graph base, BackendView view, int size) {
			this.base = base;
			this.view = view;
			this.size = size;
		}

		@Override
		protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
			return base.find(pattern).filterDrop(view::leavesOut);
		}

		@Override
		protected int graphBaseSize() {
			return size;
		}
	}
}
