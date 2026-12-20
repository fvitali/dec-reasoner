/*
 * SPDX-License-Identifier: MIT
 * RdfsClosure.java - the RDFS closure of a world by statement: the schema once, each kind of statement once (level 2 of INVALIDAZIONE.md).
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasoner;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * The closure of the standard RDFS reasoner computed without running it on every world. Every rule of RDFS has at most one premise that is not about the
 * schema (the domain and the range of a property, the sub-classes and the sub-properties are the schema, and a statement meets them through its
 * predicate or, for a typing, through its class), so the closure of a set of statements is the closure of its schema plus, for each statement that is
 * not schema, what that statement derives together with the schema, and what a statement derives depends on the schema, on its predicate (on its class
 * for a typing) and on whether its object is a literal, and not on the nodes it is about. A world of the data has the schema of the data (few, and the
 * same for most worlds) and some hundreds of statements; the Jena reasoner is run once for each schema and for each kind of statement, with
 * placeholders for the two nodes, and every world takes the answer and puts its own nodes in.
 *
 * <p>That is a property of the rules and the proof it has is a test: the closure computed here is compared with the one of the Jena reasoner on random
 * schemas and data (the check made when this was written, more than 150,000 worlds and a copy of the differential test, with its limits, is described
 * in {@code INVALIDAZIONE.md}, "Terzo blocco"). It is used only for the RDFS reasoner as
 * created by {@link BaseReasoners}, and a world that has anything unusual (a node of a form the placeholders cannot stand for, a blank node that the
 * reasoner would invent) is closed by the reasoner as before: {@link #deductions} then answers {@code null}. The OWL reasoners have rules with more
 * than one premise on the data (an inverse property, a transitive one, {@code owl:sameAs}), and the rules of the user may have any: they are not served.
 *
 * <p>State: the schemas seen (the most recent ones), each with what each kind of statement derives under it; shared by the evaluations of a dataset, so
 * what an update leaves alone is not computed again. Safe for several threads: the maps are concurrent and an entry never changes once made. Used by
 * {@link Permeation} through {@link ClosureMemo}.
 */
final class RdfsClosure {
	private static final String PLACEHOLDERS = "urn:x-dec:placeholder:";
	private static final Node SUBJECT = NodeFactory.createURI(PLACEHOLDERS + "subject");
	private static final Node OBJECT = NodeFactory.createURI(PLACEHOLDERS + "object");
	private static final Node LITERAL = NodeFactory.createLiteralString(PLACEHOLDERS + "object");
	private static final Node RDF_TYPE = DecUtils.RDF_TYPE;
	private static final Set<String> SCHEMA_PREDICATES = Set.of(DecUtils.RDFS_NS + "subClassOf", DecUtils.RDFS_NS + "subPropertyOf",
		DecUtils.RDFS_NS + "domain", DecUtils.RDFS_NS + "range");
	/** The schemas kept: more than this is a dataset that changes its schema all the time, and the oldest are forgotten. */
	private static final int MAX_SCHEMAS = 16;

	private final Reasoner backend;
	/** Whether the closures of the schemas and of the kinds of statement are one run of the backend, as Jena gives in a single pass, and not its fixed point. */
	private final boolean onePass;
	/** The graphs told into schema and others, by the graph; forgotten with the graph. */
	private final Map<Graph, Split> splits = Collections.synchronizedMap(new WeakHashMap<>());
	/** The schemas by the parts they were made of: the lists of the splits. */
	private final Map<PartsKey, Schema> schemaByParts = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<PartsKey, Schema> eldest) {
			return size() > MAX_SCHEMAS * 8;
		}
	});
	private final Map<Set<Triple>, Schema> schemas = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<Set<Triple>, Schema> eldest) {
			return size() > MAX_SCHEMAS;
		}
	});

	/**
	 * What the closure adds to the statements of a world, in graphs that can overlap with each other and with the world: whoever reads them reads the
	 * union as a set ({@link UnionGraph}).
	 *
	 * @param layers the graphs the closure adds, the first the one that is shared by all the worlds of the schema (it can be empty)
	 */
	record Added(List<Graph> layers) {
	}

	/** What a kind of statement derives under a schema: the statements, with the placeholders, or null if the reasoner invented a blank node. */
	private record Kind(Node predicate, Node type, boolean literal) {
	}

	/**
	 * A schema and what follows from it alone.
	 *
	 * @param statements the schema
	 * @param derived what follows from the schema and is not in it: the axioms of the reasoner and the consequences of the statements
	 * @param kinds what each kind of statement derives, once asked
	 * @param byLayer what the data of a graph derive under the schema, by the graph (forgotten with the graph), {@link #UNUSABLE} if they cannot be shared
	 * @param facts what each statement that is not schema derives, once asked, with its own nodes and without what the schema derives alone
	 * @param usable false if the reasoner derived a blank node: the schema is not served
	 */
	private record Schema(Set<Triple> statements, Graph derived, Map<Kind, List<Triple>> kinds, Map<Triple, Triple[]> facts,
		Map<Graph, Graph> byLayer, boolean usable) {
	}

	/** What a kind of statement derives when the reasoner invented a blank node for it (compared by reference). */
	private static final List<Triple> INVENTS = new ArrayList<>();
	/** What a statement derives when the reasoner invented a blank node for its kind (compared by reference). */
	private static final Triple[] INVENTED = new Triple[0];
	/** What the data of a graph derive when it cannot be shared with the worlds that are made of the graph (compared by reference). */
	private static final Graph UNUSABLE = new SetGraph();
	/** The statements a schema remembers the consequences of: more than this are asked again, so that a dataset of many statements does not keep them all. */
	private static final int MAX_FACTS_PER_SCHEMA = 200_000;

	private RdfsClosure(Reasoner backend, boolean onePass) {
		this.backend = backend;
		this.onePass = onePass;
	}

	/** The closure of a graph under the backend, as a new graph: to the fixed point, or one run of the backend when this service closes as a single pass does. */
	private Graph closeUnder(Graph graph) {
		return onePass ? BackendClosure.run(backend, graph) : BackendClosure.close(backend, graph);
	}

	/**
	 * The service for a reasoner.
	 *
	 * @param backend the base reasoner of the evaluation
	 * @return the closure of that reasoner, or null if it is not the standard RDFS reasoner
	 */
	static RdfsClosure of(Reasoner backend) {
		return of(backend, false);
	}

	/**
	 * The service for a reasoner, in the mode of the closure of the evaluation.
	 *
	 * @param backend the base reasoner of the evaluation
	 * @param onePass true if the evaluation closes a world with one run of the backend (Jena's answer), false for the fixed point
	 * @return the closure of that reasoner, or null if it is not the standard RDFS reasoner
	 */
	static RdfsClosure of(Reasoner backend, boolean onePass) {
		return backend instanceof RDFSRuleReasoner ? new RdfsClosure(backend, onePass) : null;
	}

	/** Whether a node is a term of the vocabularies of the standards the reasoners know. */
	private static boolean isVocabulary(Node node) {
		return node.isURI() && DecUtils.isStandardVocabulary(node.getURI());
	}

	/** Whether a statement is the schema: it says something about classes and properties, or about a term of the vocabularies. */
	private static boolean isSchema(Triple t) {
		return SCHEMA_PREDICATES.contains(t.getPredicate().getURI()) || isVocabulary(t.getSubject()) || isVocabulary(t.getObject());
	}

	/**
	 * What the backend adds to the statements of a world, or null when it cannot be told without running the backend. The statements are the schema
	 * and the others, the others are looked up by kind, and the closure is the same as the one the backend would give. The world is given as the graphs
	 * it is made of, each read (and told into schema and others) once, whatever the number of worlds that are made of it, and what each graph derives
	 * under the schema is kept with the graph and the schema and shared by the worlds that are made of it: a world pays for the graphs it is made of
	 * and not for their statements. What the graphs derive may overlap and may repeat what the world has: the caller reads the layers as a set
	 * ({@link UnionGraph}).
	 *
	 * @param graphs the graphs the world is made of, each one a plain graph nobody writes
	 * @return what the closure has and the input has not, as graphs that can overlap, or null
	 */
	Added deductions(List<Graph> graphs) {
		List<Split> splits = new ArrayList<>(graphs.size());
		List<Increment> increments = new ArrayList<>(graphs.size());
		List<List<Triple>> parts = new ArrayList<>(2);
		for (Graph graph : graphs) {
			Split known = this.splits.get(graph);
			Increment increment = null;
			if (known == null) {
				increment = incrementOf(graph);
				known = increment != null ? increment.split() : splitOf(graph);
				this.splits.put(graph, known);
				remember(graph);
			}
			if (!known.usable()) {
				return null;
			}
			splits.add(known);
			increments.add(increment);
			if (!known.schema().isEmpty()) {
				parts.add(known.schema());
			}
		}
		Schema schema = schemaOf(parts);
		if (!schema.usable()) {
			return null;
		}
		List<Graph> layers = new ArrayList<>(graphs.size() + 1);
		layers.add(schema.derived());
		for (int i = 0; i < graphs.size(); i++) {
			Graph graph = graphs.get(i);
			Graph facts = schema.byLayer().get(graph);
			if (facts == null) {
				facts = increments.get(i) == null ? null : factsOfIncrement(schema, graph, increments.get(i));
				if (facts == null) {
					facts = factsOfLayer(schema, graph);
				}
				schema.byLayer().put(graph, facts);
			}
			if (facts == UNUSABLE) {
				return null;
			}
			if (!facts.isEmpty()) {
				layers.add(facts);
			}
		}
		return new Added(layers);
	}

	/** What the data of a graph derive under a schema, without what the graph or the schema alone have, or {@link #UNUSABLE}. */
	private Graph factsOfLayer(Schema schema, Graph layer) {
		Graph facts = new SetGraph();
		var triples = layer.find();
		try {
			while (triples.hasNext()) {
				Triple t = triples.next();
				if (isSchema(t)) {
					continue;
				}
				Triple[] consequences = factsOf(schema, t);
				if (consequences == INVENTED) {
					return UNUSABLE;
				}
				for (Triple fact : consequences) {
					if (!layer.contains(fact)) {
						facts.add(fact);
					}
				}
			}
		} finally {
			triples.close();
		}
		return facts;
	}

	/**
	 * What the data of a graph derive when the graph is another one with some statements more: what the other derived, which is shared by reference, and what the added statements derive,
	 * in a small graph. The closure of a union is the union of the closures under the same schema, so nothing else changes. Null when the facts of the other graph under this schema are not known,
	 * or the part added since it grew past a tenth of what it adds to: the caller then derives them all.
	 */
	private Graph factsOfIncrement(Schema schema, Graph layer, Increment increment) {
		Graph before = schema.byLayer().get(increment.previous());
		if (before == null || before == UNUSABLE) {
			return null;
		}
		Graph shared = before;
		Graph tail = null;
		if (before instanceof LayeredGraph layered) {
			shared = layered.first();
			tail = layered.second();
		}
		Graph fresh = new SetGraph();
		if (tail != null) {
			tail.find().forEachRemaining(fresh::add);
		}
		for (Triple t : increment.added()) {
			if (isSchema(t)) {
				return null;
			}
			Triple[] consequences = factsOf(schema, t);
			if (consequences == INVENTED) {
				return UNUSABLE;
			}
			for (Triple fact : consequences) {
				if (!shared.contains(fact) && !layer.contains(fact)) {
					fresh.add(fact);
				}
			}
		}
		if (fresh.size() * 10L > shared.size() + 1000) {
			return null;
		}
		INCREMENTS.incrementAndGet();
		return fresh.isEmpty() ? shared : new LayeredGraph(shared, fresh);
	}

	/** What a statement that is not schema derives under a schema, with its own nodes in, asked once for each statement and schema. */
	private Triple[] factsOf(Schema schema, Triple t) {
		Triple[] facts = schema.facts().get(t);
		if (facts == null) {
			facts = computeFacts(schema, t);
			if (schema.facts().size() < MAX_FACTS_PER_SCHEMA) {
				schema.facts().put(t, facts);
			}
		}
		return facts;
	}

	/** The graphs of some thousand statements or more that were told, most recent first, to find the one that a graph with some statements more grew from. */
	private final List<java.lang.ref.WeakReference<Graph>> recent = new ArrayList<>();
	/** A graph is looked for a graph it grew from only if it has this many statements: smaller ones are derived whole, which costs less than the comparison. */
	private static final int BIG = 5_000;
	/** The most statements that a graph can have more than the one it grew from, for the facts to be derived from the ones of that one. */
	private static final int MAX_ADDED = 20_000;
	/** How many graphs were derived from the facts of the graph they grew from, for the tests and the measures. */
	static final java.util.concurrent.atomic.AtomicLong INCREMENTS = new java.util.concurrent.atomic.AtomicLong();

	/** The graph that a graph of the same data grew from, and the statements it has more: what {@link #incrementOf} found. */
	/** The statements that each graph recognised as grown has more than the graph it grew from, forgotten with the graph ({@link #additionsOf}). */
	private final Map<Graph, List<Triple>> grownBy = Collections.synchronizedMap(new WeakHashMap<>());

	/**
	 * What a graph has more than the graph it grew from, when {@link #deductions} read it as that (a new read of the declared reality after an insertion): the added statements, for the
	 * controls that only need to look at what is new. Null when it was not read so: the first reading, a deletion, schema among the additions, or too many additions.
	 *
	 * @param layer a graph given to {@link #deductions}
	 * @return the statements the graph has and the one it grew from has not, or null when that is not known
	 */
	List<Triple> additionsOf(Graph layer) {
		return grownBy.get(layer);
	}

	private record Increment(Graph previous, List<Triple> added, Split split) {
	}

	private synchronized void remember(Graph layer) {
		if (layer.size() >= BIG) {
			recent.removeIf(ref -> ref.get() == null);
			recent.add(0, new java.lang.ref.WeakReference<>(layer));
			while (recent.size() > 4) {
				recent.remove(recent.size() - 1);
			}
		}
	}

	/**
	 * Finds the graph that this one grew from: a graph told before that has every statement of this one but the few more it has (a new read of the declared data after an insertion). One pass over
	 * the graph, looking each statement up in the other; null if there is none, if the graph has more than {@value #MAX_ADDED} statements more, if it lacks some statement of the other one, or if
	 * a statement added is schema or of a form that the closure does not serve (then the whole graph is told again).
	 */
	private Increment incrementOf(Graph layer) {
		int size = layer.size();
		if (size < BIG) {
			return null;
		}
		List<Graph> candidates = new ArrayList<>(4);
		synchronized (this) {
			for (java.lang.ref.WeakReference<Graph> ref : recent) {
				Graph graph = ref.get();
				if (graph != null && graph != layer) {
					candidates.add(graph);
				}
			}
		}
		for (Graph previous : candidates) {
			Split before = splits.get(previous);
			int grown = size - previous.size();
			if (before == null || !before.usable() || grown < 0 || grown > MAX_ADDED) {
				continue;
			}
			List<Triple> added = new ArrayList<>();
			boolean fit = true;
			var triples = layer.find();
			try {
				while (fit && triples.hasNext()) {
					Triple t = triples.next();
					if (!previous.contains(t)) {
						added.add(t);
						fit = added.size() <= grown;
					}
				}
			} finally {
				triples.close();
			}
			// the graph has `grown` statements more and every one of them that is not in the other is in `added`: the other has none that this lacks exactly when the counts agree
			if (!fit || added.size() != grown) {
				continue;
			}
			boolean serves = true;
			for (Triple t : added) {
				serves &= !(t.getSubject().isNodeTriple() || t.getObject().isNodeTriple() || t.getSubject().isLiteral() || !t.getPredicate().isURI() || mentionsPlaceholder(t) || isSchema(t));
			}
			if (serves) {
				grownBy.put(layer, new ArrayList<>(added));
				return new Increment(previous, added, before);
			}
		}
		return null;
	}

	/** A graph told into the statements of the schema and the others, or unusable when a statement is of a form the placeholders cannot stand for. */
	private Split splitOf(Graph layer) {
		List<Triple> schema = new ArrayList<>();
		boolean usable = true;
		var triples = layer.find();
		try {
			while (usable && triples.hasNext()) {
				Triple t = triples.next();
				if (t.getSubject().isNodeTriple() || t.getObject().isNodeTriple() || t.getSubject().isLiteral() || !t.getPredicate().isURI() || mentionsPlaceholder(t)) {
					usable = false;
				} else if (isSchema(t)) {
					schema.add(t);
				}
			}
		} finally {
			triples.close();
		}
		return new Split(schema, usable);
	}

	/** The schema that the statements of the parts make; the parts are lists that the splits keep, so the same parts are the same schema without reading them. */
	private Schema schemaOf(List<List<Triple>> parts) {
		PartsKey key = new PartsKey(parts);
		Schema known = schemaByParts.get(key);
		if (known == null) {
			Set<Triple> statements = new HashSet<>();
			parts.forEach(statements::addAll);
			known = schemas.get(statements);
			if (known == null) {
				known = schemaOf(statements);
				schemas.put(statements, known);
			}
			schemaByParts.put(key, known);
		}
		return known;
	}

	/** What a statement that is not schema derives under a schema, with its own nodes in; {@link #INVENTED} if the backend invented a blank node. */
	private Triple[] computeFacts(Schema schema, Triple t) {
		List<Triple> derived = schema.kinds().computeIfAbsent(kindOf(t), kind -> deriveKind(schema, kind));
		if (derived == INVENTS) {
			return INVENTED;
		}
		List<Triple> facts = new ArrayList<>(derived.size());
		for (Triple template : derived) {
			Triple fact = instance(template, t.getSubject(), t.getObject());
			if (!schema.derived().contains(fact)) {
				facts.add(fact);
			}
		}
		return facts.toArray(new Triple[0]);
	}

	/** The statements of a graph told into the schema and the others. */
	private record Split(List<Triple> schema, boolean usable) {
	}

	/** A list of lists of statements, compared by reference: the same lists, in the same order, make the same schema. */
	private static final class PartsKey {
		private final List<List<Triple>> parts;
		private final int hash;

		PartsKey(List<List<Triple>> parts) {
			this.parts = parts;
			int h = 1;
			for (List<Triple> part : parts) {
				h = h * 31 + System.identityHashCode(part);
			}
			this.hash = h;
		}

		@Override
		public int hashCode() {
			return hash;
		}

		@Override
		public boolean equals(Object other) {
			if (!(other instanceof PartsKey that) || that.parts.size() != parts.size()) {
				return false;
			}
			for (int i = 0; i < parts.size(); i++) {
				if (parts.get(i) != that.parts.get(i)) {
					return false;
				}
			}
			return true;
		}
	}

	private static boolean mentionsPlaceholder(Triple t) {
		return isPlaceholder(t.getSubject()) || isPlaceholder(t.getPredicate()) || isPlaceholder(t.getObject());
	}

	private static boolean isPlaceholder(Node node) {
		return node.equals(SUBJECT) || node.equals(OBJECT) || node.equals(LITERAL);
	}

	private static Kind kindOf(Triple t) {
		boolean typing = t.getPredicate().equals(RDF_TYPE);
		return new Kind(t.getPredicate(), typing ? t.getObject() : null, !typing && t.getObject().isLiteral());
	}

	/** The statement of a kind, with the placeholders where the nodes go. */
	private static Triple statementOf(Kind kind) {
		return Triple.create(SUBJECT, kind.predicate(), kind.type() != null ? kind.type() : kind.literal() ? LITERAL : OBJECT);
	}

	/** The statement that a template gives for a statement of its kind: the nodes of the statement where the placeholders are. */
	private static Triple instance(Triple template, Node subject, Node object) {
		return Triple.create(replace(template.getSubject(), subject, object), template.getPredicate(), replace(template.getObject(), subject, object));
	}

	private static Node replace(Node node, Node subject, Node object) {
		if (node.equals(SUBJECT)) {
			return subject;
		}
		return node.equals(OBJECT) || node.equals(LITERAL) ? object : node;
	}

	private Schema schemaOf(Set<Triple> statements) {
		Graph graph = GraphFactory.createDefaultGraph();
		statements.forEach(graph::add);
		Graph closed = closeUnder(graph);
		Graph derived = GraphFactory.createDefaultGraph();
		boolean usable = true;
		var triples = closed.find();
		try {
			while (triples.hasNext()) {
				Triple t = triples.next();
				if (graph.contains(t)) {
					continue;
				}
				derived.add(t);
				usable &= !t.getSubject().isBlank() && !t.getObject().isBlank();
			}
		} finally {
			triples.close();
		}
		// the schema in the closure must be the schema: a statement that the reasoner does not give back is not a closure we can add to
		usable &= graph.size() == closed.size() - derived.size();
		return new Schema(Set.copyOf(statements), derived, new ConcurrentHashMap<>(), new ConcurrentHashMap<>(), Collections.synchronizedMap(new WeakHashMap<>()), usable);
	}

	private List<Triple> deriveKind(Schema schema, Kind kind) {
		Graph graph = GraphFactory.createDefaultGraph();
		schema.statements().forEach(graph::add);
		Triple statement = statementOf(kind);
		graph.add(statement);
		Graph closed = closeUnder(graph);
		List<Triple> derived = new ArrayList<>();
		var triples = closed.find();
		try {
			while (triples.hasNext()) {
				Triple t = triples.next();
				if (t.equals(statement) || schema.statements().contains(t) || schema.derived().contains(t)) {
					continue;
				}
				if (t.getSubject().isBlank() || t.getObject().isBlank()) {
					return INVENTS;
				}
				derived.add(t);
			}
		} finally {
			triples.close();
		}
		return List.copyOf(derived);
	}
}
