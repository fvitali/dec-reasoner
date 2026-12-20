/*
 * SPDX-License-Identifier: MIT
 * SchemaBinding.java - the schema of a world compiled once for the rule reasoners of Jena.
 */
package org.w3id.conjectures;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.InfGraph;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.TriplePattern;
import org.apache.jena.reasoner.rulesys.ClauseEntry;
import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasoner;
import org.apache.jena.reasoner.rulesys.OWLMicroReasoner;
import org.apache.jena.reasoner.rulesys.OWLMiniReasoner;
import org.apache.jena.reasoner.rulesys.Rule;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * The closure of a world by a rule reasoner of Jena (RDFS, OWL Micro, Mini, Full, the rules of the user), with the schema of the world compiled once
 * and not at every closure. A world is made of a schema (the statements about classes and properties: sub-classes, domains, ranges, the OWL
 * constructors) and of the rest, and the worlds that have the same schema (the schema of the reality, which the worlds that receive it have as it is)
 * share it: the Jena reasoner is asked for its schema once ({@link Reasoner#bindSchema}, which closes the schema and keeps the rules that remain to be
 * applied to the data) and each world is bound to the data only.
 *
 * <p>Two worlds share a schema only if the sets of the statements of their schemas are equal (statement by statement, blank nodes by label), so the
 * schema compiled for a world is the schema that the world has. The closure is the same as the one of the reasoner without the binding: the schema
 * is only the part of the statements that the reasoner reads first; that this holds for the rules of Jena is a property of the reasoners and the
 * proof it has is a test (a differential test of the closure bound against the closure not bound, described in {@code INVALIDAZIONE.md}). It is not
 * used where it cannot be told: the rules of the user are served only if every rule is made of statement patterns (no built-in: a built-in can
 * be non-monotonic or can invent nodes), a schema from which the reasoner derives a blank node that the schema does not have (the nodes would be
 * shared by the worlds) is closed as before, and the system property {@code dec.schemaBinding=false} turns the service off.
 *
 * <p>State: the schemas compiled (the most recent ones), shared by the evaluations of the dataset; safe for several threads (the map is locked, a
 * compiled schema is read by the worlds and never changes). Used by {@link Permeation} through {@link ClosureMemo}.
 */
final class SchemaBinding {
	/** The system property that, set to false, turns the service off (read at each closure, so a test can change it). */
	static final String PROPERTY = "dec.schemaBinding";
	/**
	 * The system property that, set to false, turns off the fourth optimization of the cost of the exact fixed point: the pretyping of the top class is read as part of the
	 * schema, which turns the binding off for every world of the OWL reasoners. On by default, read at each binding; the closure is the same either way.
	 */
	static final String PRETYPING_AS_DATA_PROPERTY = "dec.opt.bindPretyping";
	private static final int MAX_SCHEMAS = 16;
	/** The predicates of OWL that are about individuals and not about the schema. */
	private static final Set<String> INDIVIDUALS = Set.of(DecUtils.OWL_NS + "sameAs", DecUtils.OWL_NS + "differentFrom", DecUtils.OWL_NS + "distinctMembers",
		DecUtils.OWL_NS + "members", DecUtils.OWL_NS + "targetIndividual", DecUtils.OWL_NS + "assertionProperty", DecUtils.OWL_NS + "sourceIndividual",
		DecUtils.OWL_NS + "targetValue", DecUtils.OWL_NS + "annotatedSource", DecUtils.OWL_NS + "annotatedProperty", DecUtils.OWL_NS + "annotatedTarget");
	private static final Set<String> ANNOTATIONS = Set.of(DecUtils.RDFS_NS + "label", DecUtils.RDFS_NS + "comment", DecUtils.RDFS_NS + "seeAlso",
		DecUtils.RDFS_NS + "isDefinedBy", DecUtils.RDFS_NS + "member");

	/** The predicates of the lattices of classes and properties. */
	private static final Set<String> LATTICE = Set.of(DecUtils.RDFS_NS + "subClassOf", DecUtils.RDFS_NS + "subPropertyOf", DecUtils.OWL_NS + "equivalentClass",
		DecUtils.OWL_NS + "equivalentProperty");
	/** The statements of a schema that the OWL reasoners were found to close in the same way bound and not bound: sub-classes, sub-properties, domains, ranges, inverses, equivalences and the kinds of properties and classes. */
	private static final Set<String> PLAIN_PREDICATES = Set.of(DecUtils.RDFS_NS + "subClassOf", DecUtils.RDFS_NS + "subPropertyOf", DecUtils.RDFS_NS + "domain",
		DecUtils.RDFS_NS + "range", DecUtils.OWL_NS + "inverseOf", DecUtils.OWL_NS + "equivalentClass", DecUtils.OWL_NS + "equivalentProperty");
	private static final Set<String> PLAIN_TYPES = Set.of(DecUtils.RDFS_NS + "Class", DecUtils.RDF_NS + "Property", DecUtils.OWL_NS + "Class",
		DecUtils.OWL_NS + "ObjectProperty", DecUtils.OWL_NS + "DatatypeProperty", DecUtils.OWL_NS + "TransitiveProperty", DecUtils.OWL_NS + "SymmetricProperty",
		DecUtils.OWL_NS + "FunctionalProperty", DecUtils.OWL_NS + "InverseFunctionalProperty");

	private final Reasoner backend;
	/** Whether the reasoner is one of the OWL reasoners of Jena (its rules are not ours to read) and not the rules of the user. */
	private final boolean builtIn;
	/** The schemas compiled, by the set of their statements, most recently used last: empty if the reasoner cannot be bound to that schema. */
	private final Map<Set<Triple>, Optional<Reasoner>> compiled = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<Set<Triple>, Optional<Reasoner>> eldest) {
			return size() > MAX_SCHEMAS;
		}
	});

	private SchemaBinding(Reasoner backend) {
		this.backend = backend;
		this.builtIn = backend.getClass() != GenericRuleReasoner.class;
	}

	/** Whether a statement of a schema is of the kinds that the OWL reasoners close in the same way bound and not bound. */
	private static boolean isPlain(Triple t) {
		String uri = t.getPredicate().getURI();
		if (uri.equals(DecUtils.RDF_NS + "type")) {
			return t.getObject().isURI() && PLAIN_TYPES.contains(t.getObject().getURI());
		}
		return PLAIN_PREDICATES.contains(uri);
	}

	/**
	 * The service for a reasoner.
	 *
	 * @param backend the base reasoner of the evaluation
	 * @return the service, or null if the reasoner is not one that the binding is known to leave as it is
	 */
	static SchemaBinding of(Reasoner backend) {
		if (backend instanceof OWLFBRuleReasoner || backend instanceof OWLMicroReasoner || backend instanceof OWLMiniReasoner || usesPatternRulesOnly(backend)) {
			return new SchemaBinding(backend);
		}
		return null;
	}

	/** Whether a reasoner is the rule reasoner of the user and its rules are only statement patterns (positive, so the order in which they are applied does not matter). */
	private static boolean usesPatternRulesOnly(Reasoner backend) {
		if (backend == null || backend.getClass() != GenericRuleReasoner.class) {
			return false;
		}
		GenericRuleReasoner generic = (GenericRuleReasoner) backend;
		for (Rule rule : generic.getRules()) {
			for (ClauseEntry clause : rule.getBody()) {
				if (!(clause instanceof TriplePattern)) {
					return false;
				}
			}
			for (ClauseEntry clause : rule.getHead()) {
				if (!(clause instanceof TriplePattern)) {
					return false;
				}
			}
		}
		return true;
	}

	/** Whether a statement is the schema: it is about classes and properties, whatever the world. */
	static boolean isSchema(Triple t) {
		Node predicate = t.getPredicate();
		if (!predicate.isURI()) {
			return false;
		}
		String uri = predicate.getURI();
		if (uri.startsWith(DecUtils.RDFS_NS)) {
			return !ANNOTATIONS.contains(uri);
		}
		if (uri.startsWith(DecUtils.OWL_NS)) {
			return !INDIVIDUALS.contains(uri);
		}
		if (uri.equals(DecUtils.RDF_NS + "first") || uri.equals(DecUtils.RDF_NS + "rest")) {
			return true;
		}
		if (!predicate.equals(DecUtils.RDF_TYPE) || !t.getObject().isURI()) {
			return false;
		}
		// a statement that something is a class, a property or a kind of them; a typing with another term of the vocabularies (rdf:Statement, owl:Thing) is data
		String type = t.getObject().getURI();
		return type.equals(DecUtils.RDFS_NS + "Class") || type.equals(DecUtils.RDF_NS + "Property")
			|| type.startsWith(DecUtils.OWL_NS) && !type.equals(DecUtils.OWL_NS + "Thing") && !type.equals(DecUtils.OWL_NS + "Nothing");
	}

	/**
	 * Whether a statement is of the pretyping that every run of the backend is given ({@link BackendAxioms#typing}): it is data, not the schema of the world. It says that
	 * {@code owl:Thing} and {@code rdfs:Resource} are one class, a cycle that would turn the binding off for every world. Only a statement about one of the two classes is looked up.
	 */
	private boolean isPretyping(Triple t) {
		if ("false".equalsIgnoreCase(System.getProperty(PRETYPING_AS_DATA_PROPERTY))) {
			return false;
		}
		Node object = t.getObject();
		return object.isURI() && (object.getURI().equals(DecUtils.OWL_NS + "Thing") || object.getURI().equals(DecUtils.RDFS_NS + "Resource")) && BackendAxioms.typing(backend).contains(t);
	}

	/** Whether the sub-class and sub-property statements of a schema (the equivalences count both ways) have a cycle of two or more nodes. */
	private static boolean hasCycle(Set<Triple> schema) {
		Map<Node, Set<Node>> up = new HashMap<>();
		for (Triple t : schema) {
			String uri = t.getPredicate().getURI();
			if (LATTICE.contains(uri) && !t.getSubject().equals(t.getObject())) {
				up.computeIfAbsent(t.getSubject(), k -> new HashSet<>()).add(t.getObject());
				if (uri.endsWith("equivalentClass") || uri.endsWith("equivalentProperty")) {
					up.computeIfAbsent(t.getObject(), k -> new HashSet<>()).add(t.getSubject());
				}
			}
		}
		Set<Node> done = new HashSet<>();
		Set<Node> path = new HashSet<>();
		for (Node start : up.keySet()) {
			if (cycleFrom(start, up, done, path)) {
				return true;
			}
		}
		return false;
	}

	private static boolean cycleFrom(Node node, Map<Node, Set<Node>> up, Set<Node> done, Set<Node> path) {
		if (path.contains(node)) {
			return true;
		}
		if (!done.add(node)) {
			return false;
		}
		path.add(node);
		for (Node next : up.getOrDefault(node, Set.of())) {
			if (cycleFrom(next, up, done, path)) {
				return true;
			}
		}
		path.remove(node);
		return false;
	}

	/**
	 * The inference graph of a world with the schema of the world bound once.
	 *
	 * @param input the statements of the world, not written
	 * @return the inference graph, which has the statements of the world and what the reasoner derives from them, or null if the closure has to be
	 *         asked of the reasoner without the binding (the world has no schema, or the reasoner cannot be bound to it)
	 */
	InfGraph bind(Graph input) {
		if ("false".equalsIgnoreCase(System.getProperty(PROPERTY))) {
			return null;
		}
		Set<Triple> schema = new HashSet<>();
		Graph data = new SetGraph();
		var triples = input.find();
		try {
			while (triples.hasNext()) {
				Triple t = triples.next();
				if (isSchema(t) && !isPretyping(t)) {
					if (builtIn && !isPlain(t)) {
						// the OWL rules are not independent of the order in which the schema and the data are met, for the constructors that are not in PLAIN: not served
						return null;
					}
					schema.add(t);
				} else {
					data.add(t);
				}
			}
		} finally {
			triples.close();
		}
		if (schema.isEmpty() || hasCycle(schema)) {
			// Jena's cache of the lattices of classes and properties does not give the same closure when the schema is bound if the lattice has a cycle (two
			// classes that are each other's sub-class, two equivalent properties; a node that is its own sub-class is no cycle): the reasoner is asked as before
			return null;
		}
		Optional<Reasoner> bound;
		synchronized (compiled) {
			bound = compiled.get(schema);
			if (bound == null) {
				bound = compile(schema);
				compiled.put(schema, bound);
			}
		}
		return bound.isPresent() ? bound.get().bind(data) : null;
	}

	/** The reasoner bound to a schema, or nothing if the binding fails or the reasoner derives a blank node from the schema alone. */
	private Optional<Reasoner> compile(Set<Triple> schema) {
		try {
			Graph tbox = GraphFactory.createDefaultGraph();
			Set<Node> blanks = new HashSet<>();
			for (Triple t : schema) {
				tbox.add(t);
				for (Node node : new Node[] { t.getSubject(), t.getObject() }) {
					if (node.isBlank()) {
						blanks.add(node);
					}
				}
			}
			Reasoner bound = backend.bindSchema(tbox);
			// the schema alone must close in the same way bound and not bound (Jena's cache of the lattices of classes and properties does not, when
			// the lattice has a cycle or a class is its own sub-class and the schema is not already closed): such a schema is closed as before
			Model plain = ModelFactory.createDefaultModel();
			ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(tbox)).getGraph().find().forEachRemaining(plain.getGraph()::add);
			Model kept = ModelFactory.createDefaultModel();
			bound.bind(GraphFactory.createDefaultGraph()).find().forEachRemaining(kept.getGraph()::add);
			if (!plain.isIsomorphicWith(kept)) {
				return Optional.empty();
			}
			// a blank node that the reasoner invents from the schema would be the same in every world that is bound to it
			var closed = bound.bind(GraphFactory.createDefaultGraph()).find();
			try {
				while (closed.hasNext()) {
					Triple t = closed.next();
					if ((t.getSubject().isBlank() && !blanks.contains(t.getSubject())) || (t.getObject().isBlank() && !blanks.contains(t.getObject()))) {
						return Optional.empty();
					}
				}
			} finally {
				closed.close();
			}
			return Optional.of(bound);
		} catch (RuntimeException e) {
			return Optional.empty();
		}
	}
}
