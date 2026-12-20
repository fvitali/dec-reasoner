/*
 * SPDX-License-Identifier: MIT
 * SliceMemo.java - the slices of a world that were closed once, kept by content for the closures of the same evaluation (P2 of diagnosi-casi20-mini-full.md).
 */
package org.w3id.conjectures;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Supplier;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;

/**
 * What the backend adds to a slice is a function of the content that it is run on, and the worlds of a dataset hold the same slices again and again: a mundane evaluation closes
 * the reality a hundred times with a few statements more or less (the worlds that receive it, and their descendants), and with the slices of a stable size ({@link Slicing}, packing by
 * the group) all but the slices that those statements fall in are the same. This memory keeps the answer of a run on a slice by content: the key is the schema of the plan, the
 * statements of the slice and the number of the run, each by exact content ({@link Content}: the statements and the names of the blank nodes, never a hash alone, never "alike"). Equal
 * keys are equal graphs, so the run on them is the run on the same graph.
 *
 * <p>Why the answer of a run after the first is a function of the key too: the slices are run in lock step ({@link SlicedRounds}), and run <i>n</i> of a slice is made on the slice and
 * on what the runs 1 to <i>n</i>-1 of the same slice added, which are themselves the answers that this memory gave (or kept) for the keys of the runs before; two closures that hold the same
 * key for run <i>n</i> held the same for runs 1 to <i>n</i>-1, and so ran on the same content (up to the names of the blank nodes the backend invented, as follows).
 *
 * <p>The blank nodes that the backend invents (the witnesses of OWL Mini and Full, the prototypes of the classes) are not shared by name: a closure that is given an answer with invented
 * blank nodes is given a copy of it where each of them is a new blank node of its own, as the run would have made them, and the same new node in every later run of the slice in that closure
 * (a {@link Session} keeps the map). So two worlds never hold one blank node of the backend, which the validation of their union would read as one witness where there are two. The backend
 * is equivariant under the renaming of blank nodes (its rules do not read the name of a blank node), so the run of the copy is the copy of the run; the answer is stored under the names of
 * the first closure that made it, and a closure that made an answer on renamed nodes stores it after translating the names back ({@link Session#run}).
 *
 * <p>The limit ({@value #LIMIT_PROPERTY}) stops the keeping, and keeping a run needs the runs before it of the same slice to be kept or taken from the memory by the same closure: the names of the blank nodes that
 * the backend invented in a run that this closure made and the memory did not keep are known to no other closure, and a later run found in the memory speaks of other nodes (the run of the memory says something
 * about a node that this closure's run 1 did not make). So a closure that made a run of a slice and did not keep it is <i>detached</i> from that slice ({@code Session#detached}): the later runs of the slice are made and
 * neither looked for nor kept. Only what is kept is held: the contents that are keys are kept ({@link #intern}), the others are not, and they count against the limit.
 *
 * <p>The memory does not change what the answer of a closure is, only how many runs of the backend it takes: with {@value #PROPERTY} set to {@code false} no slice is kept; with
 * {@code verify} a slice found in the memory is run again as well and the statements without invented blank nodes are compared. State: the answers kept, shared by the threads that run the
 * slices (a concurrent map; two threads that run the same key at once both run it and the first to store wins, the other takes the stored one); one instance per {@link BackendClosure},
 * which lives as long as the evaluation. Used by {@link SlicedRounds}.
 */
final class SliceMemo {
	/** The system property of the memory of the slices: {@code true} (default), {@code false} (no memory, no stable packing: as before E08-T149a), {@code verify}. Read at each evaluation. */
	static final String PROPERTY = "dec.opt.sliceMemo";
	/**
	 * The system property with the most statements that the memory keeps (the answers and the contents of the keys that are kept; default {@value #DEFAULT_LIMIT}); beyond it the runs are made and not kept, and the
	 * closure that did not keep a run of a slice neither looks for nor keeps the later runs of that slice.
	 */
	static final String LIMIT_PROPERTY = "dec.opt.sliceMemo.limit";
	/** The system property with the size, in statements of data, that a slice has when the packing is stable ({@link Slicing}; default {@value #DEFAULT_SIZE}). */
	static final String SIZE_PROPERTY = "dec.opt.sliceMemo.size";
	private static final long DEFAULT_LIMIT = 40_000_000L;
	private static final int DEFAULT_SIZE = 150;

	/** How the memory is used. */
	enum Mode {
		/** Slices are kept and taken from the memory. */
		ON,
		/** No memory and no stable packing. */
		OFF,
		/** As {@link #ON}, and a slice taken from the memory is also run, and the statements without invented blank nodes are compared. */
		VERIFY
	}

	/** @return the mode set by the property (read at each use) */
	static Mode mode() {
		String value = System.getProperty(PROPERTY);
		if (value == null || value.isBlank() || "true".equalsIgnoreCase(value)) {
			return Mode.ON;
		}
		return "verify".equalsIgnoreCase(value) ? Mode.VERIFY : "false".equalsIgnoreCase(value) ? Mode.OFF : Mode.ON;
	}

	/** @return how many statements of data a slice has when the packing is stable */
	static int stableSize() {
		return Math.max(2, Integer.getInteger(SIZE_PROPERTY, DEFAULT_SIZE));
	}

	/** A graph by its exact content, one instance for every content (so two keys with the same content compare by identity). Not written after it is a key. */
	private static final class Content {
		private final Graph graph;
		private final long hash;

		private Content(Graph graph, long hash) {
			this.graph = graph;
			this.hash = hash;
		}

		@Override
		public int hashCode() {
			return Long.hashCode(hash);
		}

		@Override
		public boolean equals(Object other) {
			return other == this || other instanceof Content content && content.hash == hash && Contents.same(graph, content.graph);
		}
	}

	/** The key of a run: the schema, the slice and the number of the run. */
	private record Key(Content schema, Content slice, int round) {
	}

	/** What a run gave: the statements it added, in the names of the first closure that made it, and whether it has blank nodes that the backend invented; what the caller keeps beside it. */
	private record Stored(Graph added, boolean blanks, Object side) {
	}

	/** What the caller of {@link Session#run} keeps beside what the backend added for the first run of a slice (the facets of the certificate), and takes back when the run is not made. */
	interface Side {
		/**
		 * @param given the graph that the backend was run on
		 * @return what is kept, or null
		 */
		Object take(Graph given);

		/**
		 * @param given the graph that the backend would have been run on
		 * @param kept what {@link #take} gave, when the run was made
		 */
		void restore(Graph given, Object kept);
	}

	private final Map<Content, Content> canonical = new ConcurrentHashMap<>();
	private final Map<Key, Stored> kept = new ConcurrentHashMap<>();
	private final AtomicLong keptStatements = new AtomicLong();
	private final Mode mode;
	private final long limit;

	/** @param mode how the memory is used (not {@link Mode#OFF}) */
	SliceMemo(Mode mode) {
		this.mode = mode;
		this.limit = Long.getLong(LIMIT_PROPERTY, DEFAULT_LIMIT);
	}

	/** @return how many contents (schemas and slices) the memory holds, for the tests of the limit */
	int heldContents() {
		return canonical.size();
	}

	/** @return how many statements the memory holds (runs and contents of the keys), for the tests of the limit */
	long heldStatements() {
		return keptStatements.get();
	}

	/** The content of a graph, the instance that is kept if there is one (so that equal keys compare by identity), else a new one that is not kept: only what is stored is kept ({@link #intern}). */
	private Content contentOf(Graph graph) {
		long sum = graph.size();
		var triples = graph.find();
		try {
			while (triples.hasNext()) {
				sum += triples.next().hashCode();
			}
		} finally {
			triples.close();
		}
		Content content = new Content(graph, sum);
		Content same = canonical.get(content);
		return same == null ? content : same;
	}

	/** The instance for this content, which is kept from now on: called for the keys of what is stored, so that the contents that are never a key are not held. */
	private Content intern(Content content) {
		Content same = canonical.putIfAbsent(content, content);
		if (same == null) {
			keptStatements.addAndGet(content.graph.size());
			return content;
		}
		return same;
	}

	/** What storing a run adds to what the memory holds: the statements of the run and of the contents of its key that are not kept yet. */
	private long cost(Content schema, Content slice, Graph made) {
		return made.size() + (canonical.containsKey(schema) ? 0 : schema.graph.size()) + (canonical.containsKey(slice) ? 0 : slice.graph.size());
	}

	/**
	 * The view of the memory for the runs of one {@link SlicedRounds}.
	 *
	 * @param schema the schema of the plan
	 * @param slices the graphs that are run with the schema, one for each run of a round (the last is empty when the plan runs the schema alone)
	 * @return the session
	 */
	Session open(Graph schema, List<Graph> slices) {
		Content[] contents = new Content[slices.size()];
		return new Session(contentOf(schema), slices, contents);
	}

	/** The runs of the slices of one plan (one closure), made by several threads, a slice by one thread at a time. Counts what it did, to be told to the counters of the evaluation. */
	final class Session {
		private volatile Content schema;
		private final List<Graph> slices;
		private final Content[] contents;
		private final Map<Node, Node>[] toLocal;
		private final Map<Node, Node>[] toStored;
		private final Set<Node>[] given;
		/** The slices that have a run that is neither from the memory nor kept: the later runs of such a slice are made on content that the memory does not know the names of, and are neither looked for nor kept. */
		private final boolean[] detached;
		private final AtomicLong closed = new AtomicLong();
		private final AtomicLong reused = new AtomicLong();
		private final AtomicLong renamed = new AtomicLong();

		@SuppressWarnings("unchecked")
		private Session(Content schema, List<Graph> slices, Content[] contents) {
			this.schema = schema;
			this.slices = slices;
			this.contents = contents;
			this.toLocal = new Map[slices.size()];
			this.toStored = new Map[slices.size()];
			this.given = new Set[slices.size()];
			this.detached = new boolean[slices.size()];
		}

		/** @return the runs made and the runs taken from the memory, since the last call, and how many of those taken were given invented blank nodes of their own: {closed, reused, renamed} */
		long[] drain() {
			return new long[] { closed.getAndSet(0), reused.getAndSet(0), renamed.getAndSet(0) };
		}

		/**
		 * The statements that the run {@code round} adds to a slice: from the memory if a closure of this evaluation made the same run on the same content, else from {@code compute}.
		 *
		 * @param slice the index of the slice
		 * @param round the number of the run (1 for the first)
		 * @param input the graph of the slice with the schema, whose blank nodes are not the backend's
		 * @param givenGraph the graph that the backend is run on (read when the run is made, or to give back what the caller kept)
		 * @param compute the run of the backend on that graph, null if it lacks a statement of the graph
		 * @param side what is kept beside the first run, or null
		 * @return what the run adds, in the names of this closure, or null when the run lacks a statement
		 */
		Graph run(int slice, int round, Graph input, Supplier<Graph> givenGraph, Function<Graph, Graph> compute, Side side) {
			if (detached[slice]) {
				// an earlier run of this slice was made here and not kept: this closure holds names for it that nobody else has, so what the memory has for the next run is about other names
				Graph made = compute.apply(givenGraph.get());
				if (made != null) {
					closed.incrementAndGet();
				}
				return made;
			}
			if (contents[slice] == null) {
				contents[slice] = contentOf(slices.get(slice));
			}
			Key key = new Key(schema, contents[slice], round);
			Stored found = kept.get(key);
			if (found != null) {
				if (mode == Mode.VERIFY) {
					verify(slice, round, input, found, givenGraph, compute);
				}
				return take(slice, round, input, found, givenGraph, side);
			}
			Graph in = givenGraph.get();
			Graph made = compute.apply(in);
			if (made == null) {
				return null;
			}
			closed.incrementAndGet();
			Object beside = round == 1 && side != null ? side.take(in) : null;
			if (keptStatements.get() + cost(schema, contents[slice], made) > limit) {
				detached[slice] = true;
				return made;
			}
			Stored mine = store(slice, input, made, beside);
			schema = intern(schema);
			contents[slice] = intern(contents[slice]);
			key = new Key(schema, contents[slice], round);
			Stored first = kept.putIfAbsent(key, mine);
			if (first == null) {
				keptStatements.addAndGet(made.size());
				return made;
			}
			// another thread made the same run first: its answer is the one that every closure of the evaluation holds from now on, so that the next runs of this slice are on the same content
			return take(slice, round, input, first, givenGraph, side);
		}

		/** What the run gave for this closure from what is stored: the same statements if the backend invented no blank node, else a copy with a blank node of this closure for each. */
		private Graph take(int slice, int round, Graph input, Stored stored, Supplier<Graph> givenGraph, Side side) {
			reused.incrementAndGet();
			if (round == 1 && side != null && stored.side() != null) {
				side.restore(givenGraph.get(), stored.side());
			}
			if (!stored.blanks()) {
				return stored.added();
			}
			renamed.incrementAndGet();
			Set<Node> own = ownBlanks(slice, input);
			Map<Node, Node> local = toLocal[slice] == null ? (toLocal[slice] = new HashMap<>()) : toLocal[slice];
			Map<Node, Node> back = toStored[slice] == null ? (toStored[slice] = new HashMap<>()) : toStored[slice];
			Graph copy = new SetGraph();
			stored.added().find().forEachRemaining(t -> copy.add(Triple.create(rename(t.getSubject(), own, local, back, true), t.getPredicate(), rename(t.getObject(), own, local, back, true))));
			return copy;
		}

		/** What is stored for a run that was made here: the statements in the names that the closures that took the earlier runs of the slice from the memory would give them. */
		private Stored store(int slice, Graph input, Graph made, Object beside) {
			Set<Node> own = ownBlanks(slice, input);
			boolean[] blanks = { false };
			made.find().forEachRemaining(t -> {
				blanks[0] |= isInvented(t.getSubject(), own) || isInvented(t.getObject(), own);
			});
			if (!blanks[0]) {
				return new Stored(made, false, beside);
			}
			Map<Node, Node> local = toLocal[slice] == null ? (toLocal[slice] = new HashMap<>()) : toLocal[slice];
			Map<Node, Node> back = toStored[slice] == null ? (toStored[slice] = new HashMap<>()) : toStored[slice];
			Graph copy = new SetGraph();
			made.find().forEachRemaining(t -> copy.add(Triple.create(rename(t.getSubject(), own, back, local, false), t.getPredicate(), rename(t.getObject(), own, back, local, false))));
			return new Stored(copy, true, beside);
		}

		/**
		 * A node under a renaming of the invented blank nodes: a node that is not an invented blank node stays; a blank node that the map knows becomes what it maps to; another one
		 * becomes a new blank node (a copy that is given: {@code fresh}) or itself (the run was made here, and the node is the closure's own name for it).
		 */
		private Node rename(Node node, Set<Node> own, Map<Node, Node> map, Map<Node, Node> inverse, boolean fresh) {
			if (!isInvented(node, own)) {
				return node;
			}
			Node to = map.get(node);
			if (to == null) {
				to = fresh ? NodeFactory.createBlankNode() : node;
				map.put(node, to);
				inverse.put(to, node);
			}
			return to;
		}

		private static boolean isInvented(Node node, Set<Node> own) {
			return node.isBlank() && !own.contains(node);
		}

		/** The blank nodes of the graph of the slice with the schema: the ones the world wrote, which are kept as they are. */
		private Set<Node> ownBlanks(int slice, Graph input) {
			if (given[slice] == null) {
				Set<Node> blanks = new HashSet<>();
				input.find().forEachRemaining(t -> {
					if (t.getSubject().isBlank()) {
						blanks.add(t.getSubject());
					}
					if (t.getObject().isBlank()) {
						blanks.add(t.getObject());
					}
				});
				given[slice] = blanks;
			}
			return given[slice];
		}

		/** {@code verify}: the run is made again and the statements without invented blank nodes must be the stored ones; the others vary from run to run (OWL Full is not repeatable) and are not compared. */
		private void verify(int slice, int round, Graph input, Stored stored, Supplier<Graph> givenGraph, Function<Graph, Graph> compute) {
			Graph again = compute.apply(givenGraph.get());
			if (again == null) {
				throw new IllegalStateException("sliceMemo verify: a run that is stored (slice " + slice + ", run " + round + ") lacks a statement of its graph now");
			}
			Set<Node> own = ownBlanks(slice, input);
			Set<Triple> a = withoutInvented(stored.added(), own);
			Set<Triple> b = withoutInvented(again, own);
			// what the stored run named by the blank nodes of earlier runs is not compared: only the statements about the world's own nodes and terms
			if (!a.equals(b)) {
				Set<Triple> onlyStored = new HashSet<>(a);
				onlyStored.removeAll(b);
				Set<Triple> onlyAgain = new HashSet<>(b);
				onlyAgain.removeAll(a);
				throw new IllegalStateException("sliceMemo verify: the run " + round + " of slice " + slice + " differs from the stored one: " + onlyStored.size() + " only stored (e.g. "
					+ onlyStored.stream().findFirst().orElse(null) + "), " + onlyAgain.size() + " only now (e.g. " + onlyAgain.stream().findFirst().orElse(null) + ")");
			}
		}

		private Set<Triple> withoutInvented(Graph graph, Set<Node> own) {
			Set<Triple> out = new HashSet<>();
			graph.find().forEachRemaining(t -> {
				if (!isInvented(t.getSubject(), own) && !isInvented(t.getObject(), own)) {
					out.add(t);
				}
			});
			return out;
		}
	}
}
