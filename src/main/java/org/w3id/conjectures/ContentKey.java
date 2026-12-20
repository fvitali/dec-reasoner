/*
 * SPDX-License-Identifier: MIT
 * ContentKey.java - a graph as a key by its exact content, or up to the names of its blank nodes: the validations of the controls are shared among the worlds that hold the same.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;

/**
 * The content of a graph as a key: two keys are equal when the graphs hold exactly the same statements (the same size and every statement of one in the
 * other, {@link Contents#same}), never when they are only alike. The controls ({@link OwlControl}, {@link ShaclRun}) validate the closure of a world, or the union of
 * the closures of two, and many occurrences of the worlds hold the same: the closure of a graph cited in different contexts is often the same graph (the
 * counterparts of the worlds that are not touched by the context), and what the validation says is a function of the content alone, so it is made once.
 * (A world that receives the names of other counterparts holds other statements, and gets its own key: nothing is taken for equal by being isomorphic.)
 *
 * <p><b>Up to the names of the blank nodes</b> (C2 of {@code docs/paper/diagnosi-full-annidati-10k.md} §11): the closures of the backends that invent blank nodes (the witnesses of OWL Full)
 * give every closure blank nodes of its own ({@link SliceMemo}: two worlds never hold one blank node of the backend), so two worlds that hold the same up to the names of those nodes have
 * different exact keys, and what the controls ask of one is asked again of the other. {@link Keys#ofIso} and {@link Keys#pairOf} give a key in which the blank nodes are renamed by what they are
 * in the graph ({@link #rename}): two graphs with this key are the same up to a one-to-one renaming of their blank nodes, because the renaming is injective by construction (nodes of the same
 * colour are told apart by an index) and the key is the set of statements as renamed, so a form that does not tell two isomorphic graphs apart only shares less, never wrongly. It is for the memories whose
 * value is a function of the content of the graph (or of the pair) that the backend reads by rules that do not read the names of the blank nodes, and whose value is read only for
 * its validity and its nodes with a name; for the union of two graphs it needs that they hold no blank node in common (a node in both identifies a node of one with a node of the other), else the exact key is used. Turned off by
 * {@code -Ddec.opt.isoKeys=false} (the reference of the measures).
 *
 * <p>The hash is the size and the sum of the hashes of the statements, read once for a graph of the evaluation ({@link Keys}); a graph is never written once the
 * world that holds it is computed. Immutable.
 */
final class ContentKey {
	/** The system property that, set to false, turns the keys up to the names of the blank nodes off (every key is exact); read when the controls are made. */
	static final String ISO_PROPERTY = "dec.opt.isoKeys";

	/** @return whether the keys up to the names of the blank nodes are on */
	static boolean isoOn() {
		return !"false".equalsIgnoreCase(System.getProperty(ISO_PROPERTY));
	}

	private final Graph graph;
	private final long hash;
	/** The statements with a blank node, renamed; null for an exact key (and for a graph without blank nodes, whose key is the same in both ways). */
	private final Set<Triple> renamed;

	private ContentKey(Graph graph, long hash, Set<Triple> renamed) {
		this.graph = graph;
		this.hash = hash;
		this.renamed = renamed;
	}

	@Override
	public int hashCode() {
		return Long.hashCode(hash);
	}

	@Override
	public boolean equals(Object other) {
		if (other == this) {
			return true;
		}
		if (!(other instanceof ContentKey key) || key.hash != hash || (renamed == null) != (key.renamed == null)) {
			return false;
		}
		return renamed == null ? Contents.same(graph, key.graph) : sameUpToBlanks(key);
	}

	/** The statements without a blank node of one are all in the other, the statements with one are the same as renamed, and the sizes are the same. */
	private boolean sameUpToBlanks(ContentKey key) {
		if (graph.size() != key.graph.size() || !renamed.equals(key.renamed)) {
			return false;
		}
		var triples = graph.find();
		try {
			while (triples.hasNext()) {
				Triple t = triples.next();
				if (!t.getSubject().isBlank() && !t.getObject().isBlank() && !key.graph.contains(t)) {
					return false;
				}
			}
		} finally {
			triples.close();
		}
		return true;
	}

	/**
	 * The statements with blank nodes of a graph under a renaming of its blank nodes that depends only on what they are in the graph: the colour of a node starts the same for all and is
	 * refined three times by the statements it is in (the position, the predicate and the colour, or the term, of the other end); nodes of one colour are told apart by an index in the order of
	 * their labels, so the renaming is one-to-one whatever the graph.
	 *
	 * @param withBlanks the statements of the graph that have a blank node
	 * @return the same statements, renamed
	 */
	static Set<Triple> rename(List<Triple> withBlanks) {
		Map<Node, Long> colour = new HashMap<>();
		for (Triple t : withBlanks) {
			if (t.getSubject().isBlank()) {
				colour.put(t.getSubject(), 1L);
			}
			if (t.getObject().isBlank()) {
				colour.put(t.getObject(), 1L);
			}
		}
		for (int round = 0; round < 3; round++) {
			Map<Node, Long> sums = new HashMap<>();
			for (Triple t : withBlanks) {
				long p = t.getPredicate().hashCode();
				long s = end(t.getSubject(), colour);
				long o = end(t.getObject(), colour);
				if (t.getSubject().isBlank()) {
					sums.merge(t.getSubject(), mix(1, p, o), Long::sum);
				}
				if (t.getObject().isBlank()) {
					sums.merge(t.getObject(), mix(2, p, s), Long::sum);
				}
			}
			Map<Node, Long> next = new HashMap<>();
			for (Map.Entry<Node, Long> entry : colour.entrySet()) {
				next.put(entry.getKey(), mix(entry.getValue(), sums.getOrDefault(entry.getKey(), 0L), round));
			}
			colour = next;
		}
		Map<Long, List<Node>> byColour = new HashMap<>();
		colour.forEach((node, c) -> byColour.computeIfAbsent(c, k -> new ArrayList<>()).add(node));
		Map<Node, Node> names = new HashMap<>();
		byColour.forEach((c, nodes) -> {
			nodes.sort((x, y) -> x.getBlankNodeLabel().compareTo(y.getBlankNodeLabel()));
			for (int i = 0; i < nodes.size(); i++) {
				names.put(nodes.get(i), NodeFactory.createBlankNode("iso-" + Long.toHexString(c) + "-" + i));
			}
		});
		Set<Triple> out = new HashSet<>();
		for (Triple t : withBlanks) {
			out.add(Triple.create(names.getOrDefault(t.getSubject(), t.getSubject()), t.getPredicate(), names.getOrDefault(t.getObject(), t.getObject())));
		}
		return out;
	}

	private static long end(Node node, Map<Node, Long> colour) {
		return node.isBlank() ? colour.get(node) : node.hashCode();
	}

	private static long mix(long a, long b, long c) {
		long h = (a * 0x9E3779B97F4A7C15L + b) * 0xBF58476D1CE4E5B9L + c;
		h ^= h >>> 31;
		return h * 0x94D049BB133111EBL;
	}

	/**
	 * The keys of the graphs of one evaluation, each graph read once; safe for threads (two threads that ask for the key of the same graph at once may both read it, and get equal keys).
	 */
	static final class Keys {
		private final Map<Graph, ContentKey> known = Collections.synchronizedMap(new IdentityHashMap<>());
		private final Map<Graph, ContentKey> knownIso = Collections.synchronizedMap(new IdentityHashMap<>());
		private final Map<Graph, Set<Node>> blanks = Collections.synchronizedMap(new IdentityHashMap<>());
		private final boolean iso = isoOn();
		/**
		 * One key for every content: the graphs that hold the same statements get the same key, found when the second of them is first asked for, so that the memories by
		 * content compare two keys by identity and not statement by statement every time one is looked up (a copy of a world that holds what the others hold is the usual case).
		 */
		private final Map<ContentKey, ContentKey> canonical = new java.util.concurrent.ConcurrentHashMap<>();

		/**
		 * The key of a graph.
		 *
		 * @param graph a graph that nobody writes any more
		 * @return its key
		 */
		ContentKey of(Graph graph) {
			ContentKey key = known.get(graph);
			if (key == null) {
				// read outside the lock of the map, which would make the threads wait for each other while they read
				long sum = graph.size();
				var triples = graph.find();
				try {
					while (triples.hasNext()) {
						sum += triples.next().hashCode();
					}
				} finally {
					triples.close();
				}
				key = new ContentKey(graph, sum, null);
				ContentKey same = canonical.putIfAbsent(key, key);
				key = same == null ? key : same;
				ContentKey first = known.putIfAbsent(graph, key);
				key = first == null ? key : first;
			}
			return key;
		}

		/**
		 * The key of a graph up to the names of its blank nodes, for what is a function of the graph alone (the validity of a graph by itself); the exact key when the switch is off, and the same key
		 * as {@link #of} for a graph without blank nodes.
		 *
		 * @param graph a graph that nobody writes any more
		 * @return its key
		 */
		ContentKey ofIso(Graph graph) {
			if (!iso) {
				return of(graph);
			}
			ContentKey key = knownIso.get(graph);
			if (key == null) {
				long sum = graph.size();
				List<Triple> withBlanks = new ArrayList<>();
				Set<Node> own = new HashSet<>();
				var triples = graph.find();
				try {
					while (triples.hasNext()) {
						Triple t = triples.next();
						if (t.getSubject().isBlank() || t.getObject().isBlank()) {
							withBlanks.add(t);
							if (t.getSubject().isBlank()) {
								own.add(t.getSubject());
							}
							if (t.getObject().isBlank()) {
								own.add(t.getObject());
							}
						} else {
							sum += t.hashCode();
						}
					}
				} finally {
					triples.close();
				}
				blanks.putIfAbsent(graph, own);
				Set<Triple> renamed = null;
				if (!withBlanks.isEmpty()) {
					renamed = rename(withBlanks);
					for (Triple t : renamed) {
						sum += t.hashCode();
					}
				}
				key = new ContentKey(graph, sum, renamed);
				ContentKey same = canonical.putIfAbsent(key, key);
				key = same == null ? key : same;
				ContentKey first = knownIso.putIfAbsent(graph, key);
				key = first == null ? key : first;
			}
			return key;
		}

		/**
		 * The blank nodes of a graph (the subjects and the objects of its statements), read once.
		 *
		 * @param graph a graph that nobody writes any more
		 * @return the nodes, not to be written
		 */
		Set<Node> blanksOf(Graph graph) {
			Set<Node> own = blanks.get(graph);
			if (own == null) {
				own = new HashSet<>();
				var triples = graph.find();
				try {
					while (triples.hasNext()) {
						Triple t = triples.next();
						if (t.getSubject().isBlank()) {
							own.add(t.getSubject());
						}
						if (t.getObject().isBlank()) {
							own.add(t.getObject());
						}
					}
				} finally {
					triples.close();
				}
				Set<Node> first = blanks.putIfAbsent(graph, own);
				own = first == null ? own : first;
			}
			return own;
		}

		/**
		 * Whether no blank node is in two of the graphs (the same graph twice does not count). Without them the union of the graphs is the disjoint union of the graphs up to the names of the nodes of each.
		 *
		 * @param graphs graphs that nobody writes any more
		 * @return true if they share no blank node
		 */
		boolean disjoint(Graph... graphs) {
			Set<Node> seen = null;
			Set<Graph> done = Collections.newSetFromMap(new IdentityHashMap<>());
			for (Graph graph : graphs) {
				if (!done.add(graph)) {
					continue;
				}
				Set<Node> own = blanksOf(graph);
				if (own.isEmpty()) {
					continue;
				}
				if (seen == null) {
					seen = new HashSet<>(own);
					continue;
				}
				for (Node node : own) {
					if (!seen.add(node)) {
						return false;
					}
				}
			}
			return true;
		}

		/**
		 * The keys of the graphs of a union that is asked about, in the order given: up to the names of the blank nodes when the graphs share none, else exact.
		 *
		 * @param graphs the graphs of the union
		 * @return a key for each
		 */
		List<ContentKey> unionOf(Graph... graphs) {
			boolean up = iso && disjoint(graphs);
			List<ContentKey> keys = new ArrayList<>(graphs.length);
			for (Graph graph : graphs) {
				keys.add(up ? ofIso(graph) : of(graph));
			}
			return keys;
		}

		/**
		 * The key of the union of two graphs, with no order.
		 *
		 * @param a one graph
		 * @param b the other
		 * @return the pair of their keys ({@link #unionOf})
		 */
		Pair pairOf(Graph a, Graph b) {
			List<ContentKey> keys = unionOf(a, b);
			return new Pair(keys.get(0), keys.get(1));
		}
	}

	/**
	 * Two keys with no order: the key of a pair of graphs whose union is asked about.
	 *
	 * @param first one key
	 * @param second the other
	 */
	record Pair(ContentKey first, ContentKey second) {
		@Override
		public int hashCode() {
			return first.hashCode() + second.hashCode();
		}

		@Override
		public boolean equals(Object other) {
			return other instanceof Pair pair && ((first.equals(pair.first) && second.equals(pair.second)) || (first.equals(pair.second) && second.equals(pair.first)));
		}
	}
}
