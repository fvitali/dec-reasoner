/*
 * SPDX-License-Identifier: MIT
 * ClosureMemo.java - what the occurrences computed, kept from one evaluation to the next (level 1 of INVALIDAZIONE.md).
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.FBRuleReasoner;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * The reuse of the occurrences that an update did not touch. What an occurrence holds (its closure and what it hands on) is a pure function of
 * its input: the statements it declares that are not kept apart, the content its donors hand on, the backend, and whether its types make it
 * infer. When a new evaluation finds exactly the same input for the same occurrence the answer is the one it already has and neither the input
 * is built nor the backend run: that is the reuse, and the cut (a donor that was computed again but hands on the same content leaves its
 * receivers as they were). Sameness is checked on the statements themselves, never on a hash, so the reuse does not depend on luck; references
 * to the same immutable graph or set are only a shortcut to the answer "same".
 *
 * <p>An evaluation works in a {@link Scope}: it looks the occurrence up first among what it stored itself (an earlier pass of the discovery) and
 * then among what the last published evaluation stored; what it stored is published when it ends well and replaces the memo whole, so the memo
 * holds the occurrences of one evaluation only (a world that no longer exists is forgotten) and an evaluation that ran out of time leaves the
 * memo as it was. Nothing stored is written afterwards, so it is shared with the evaluation that made it.
 *
 * <p>State: the last published state, replaced as a whole; a scope is used by the thread that evaluates. Owned by the
 * {@link Evaluation.Settings} of a {@link DecDataset}; used by {@link Permeation}, {@link WorldRegistry} and {@link Evaluation}.
 */
final class ClosureMemo {
	/**
	 * The declared statements of an occurrence told apart: the ones given to the backend, the ones kept apart, and the blank nodes written in any of them.
	 *
	 * @param input the statements that are given to the backend and permeate
	 * @param extras the statements kept apart
	 * @param blanks the blank nodes of every declared statement
	 * @param declarations the global declarations it was made under: which statement is a citation of a world without a name, and so is not kept apart, depends on them
	 * @param citesNameless whether a statement is a citation of a world without a name below the reality: whether it is kept apart depends on the occurrence ({@link Permeation#givesToContext})
	 * @param gives whether the occurrence it was made for gives its content to its context
	 * @param candidates the statements of {@code input} that a world that receives them may keep apart ({@link Permeation#mayBeKeptApart}): a world keeps apart what it
	 *        receives as it keeps apart what it writes, and this is where {@link ReceivedStatements} looks
	 */
	record Partition(Graph input, Graph extras, Set<Node> blanks, Declarations declarations, boolean citesNameless, boolean gives, List<Triple> candidates) {
	}

	/**
	 * What an occurrence computed, with the input it was computed from.
	 *
	 * @param backend the backend the closure was made with
	 * @param inferred whether the types of the occurrence made it infer
	 * @param toFixedPoint whether the backend was run to its fixed point (dec was called by the data) or once: an input closed in one mode is not the input closed in the other
	 *        (a statement with a term of dec added or taken away between two evaluations changes the mode)
	 * @param sliced whether the worlds could be cut in slices ({@link BackendClosure#sliced}): with one run of the backend the closure of a world cut is not always the statements of the run on the whole world
	 * @param base the declared statements that were given to the backend
	 * @param given what each donor handed on, in the order of the donors ({@code null} for a donor not computed yet); a graph of its own, or
	 *        two graphs read as one ({@link LayeredGraph}): the statements it was given and the ones the backend added
	 * @param blanks the blank nodes declared anywhere, which decide what is handed on
	 * @param core the closure
	 * @param handedOn what the occurrence hands on
	 */
	record Entry(Reasoner backend, boolean inferred, boolean toFixedPoint, boolean sliced, Graph base, List<Graph> given, Set<Node> blanks, Graph core, Graph handedOn) {
		/** Whether the occurrence would be computed from exactly the input this entry was computed from, and in the same mode of closure. */
		boolean sameInput(Reasoner otherBackend, boolean otherInferred, boolean otherToFixedPoint, boolean otherSliced, Graph otherBase, List<Graph> otherGiven, Set<Node> otherBlanks,
			BiPredicate<Graph, Graph> same) {
			if (backend != otherBackend || inferred != otherInferred || toFixedPoint != otherToFixedPoint || sliced != otherSliced || given.size() != otherGiven.size()) {
				return false;
			}
			if (blanks != otherBlanks && !blanks.equals(otherBlanks)) {
				return false;
			}
			for (int i = 0; i < given.size(); i++) {
				if (!same.test(given.get(i), otherGiven.get(i))) {
					return false;
				}
			}
			return base == otherBase || sameStatements(base, otherBase);
		}
	}

	/** What an evaluation leaves for the next one. */
	private record State(Map<String, List<Entry>> entries, Map<Graph, Partition> partitions, Map<Node, Graph> named, Set<Node> blanks, KeptTree tree) {
		static final State EMPTY = new State(Map.of(), Map.of(), Map.of(), Set.of(), null);
	}

	private volatile State published = State.EMPTY;
	/** The system property that, set to false, turns the closure by statement off (read at each evaluation, so a test can change it). */
	static final String RDFS_CLOSURE_PROPERTY = "dec.rdfsClosure";
	/** What the RDFS closures of the dataset have computed, which does not depend on the evaluation; made again when the backend is another one. */
	private volatile RdfsClosure rdfs;
	private volatile Reasoner rdfsBackend;
	/** The same for the evaluations that close a world with one run of the backend. */
	private volatile RdfsClosure rdfsOnePass;
	private volatile Reasoner rdfsOnePassBackend;
	private boolean inert;
	private Reasoner inertBackend;
	/** What the rule reasoners have compiled of the schemas, which does not depend on the evaluation; made again when the backend is another one. */
	private volatile SchemaBinding binding;
	private volatile Reasoner bindingBackend;

	/**
	 * Opens the scope of an evaluation.
	 *
	 * @return the scope
	 */
	Scope begin() {
		return new Scope(published);
	}

	/**
	 * Whether a backend derives nothing: a rule reasoner with no rule and nothing bound, whose closure of a graph is the graph. A world is then
	 * the statements it is given, and nothing is closed (the evaluation says so with the same answer it would give by closing).
	 *
	 * @param backend the base reasoner of the evaluation
	 * @return true if the closure of any graph is the graph
	 */
	synchronized boolean inert(Reasoner backend) {
		if (inertBackend != backend) {
			inert = backend instanceof FBRuleReasoner rules && rules.getRules().isEmpty() && BackendClosure.close(backend, GraphFactory.createDefaultGraph()).isEmpty();
			inertBackend = backend;
		}
		return inert;
	}

	/**
	 * The RDFS closure of a backend.
	 *
	 * @param backend the base reasoner of the evaluation
	 * @return the service that closes the worlds by statement, or null if the backend is not the standard RDFS reasoner or the property {@code dec.rdfsClosure} is false
	 */
	synchronized RdfsClosure rdfs(Reasoner backend) {
		if ("false".equalsIgnoreCase(System.getProperty(RDFS_CLOSURE_PROPERTY))) {
			// the switch for comparisons: the Jena engine closes every world, as before the closure by statement
			return null;
		}
		if (rdfsBackend != backend) {
			rdfs = RdfsClosure.of(backend);
			rdfsBackend = backend;
		}
		return rdfs;
	}

	/**
	 * The RDFS closure of a backend for the evaluations that close a world with one run of the backend: what the schemas and the kinds of statement derive is what one run
	 * gives, so the closure of a world is what Jena's single pass gives.
	 *
	 * @param backend the base reasoner of the evaluation
	 * @return the service, or null if the backend is not the standard RDFS reasoner or the property {@code dec.rdfsClosure} is false
	 */
	synchronized RdfsClosure rdfsOnePass(Reasoner backend) {
		if ("false".equalsIgnoreCase(System.getProperty(RDFS_CLOSURE_PROPERTY))) {
			return null;
		}
		if (rdfsOnePassBackend != backend) {
			rdfsOnePass = RdfsClosure.of(backend, true);
			rdfsOnePassBackend = backend;
		}
		return rdfsOnePass;
	}

	/**
	 * The service that closes a world with its schema compiled once, shared by all the evaluations of the dataset.
	 *
	 * @param backend the base reasoner of the evaluation
	 * @return the service, or null if the backend is not one that it serves
	 */
	synchronized SchemaBinding binding(Reasoner backend) {
		if (bindingBackend != backend) {
			binding = SchemaBinding.of(backend);
			bindingBackend = backend;
		}
		return binding;
	}

	/** The memo as one evaluation uses it. */
	final class Scope {
		private final State previous;
		/** Written by the evaluation and, afterwards, by the worlds that are computed on demand: concurrently with the next evaluation, which reads it. */
		private final Map<String, List<Entry>> entries = new ConcurrentHashMap<>();
		/** Keyed by identity; read by the next evaluation after {@link #publish} while the worlds computed on demand may still write, so every access is synchronized on the map. */
		private final Map<Graph, Partition> partitions = Collections.synchronizedMap(new IdentityHashMap<>());
		private Map<Node, Graph> named = Map.of();
		private final Set<Graph> namedGraphs = Collections.newSetFromMap(new IdentityHashMap<>());
		private Set<Node> blanks = Set.of();
		private KeptTree tree;

		private Scope(State previous) {
			this.previous = previous;
		}

		/**
		 * Gives the snapshot the graphs of the previous evaluation where a named graph did not change, so that "the same graph" is a reference
		 * and everything computed from it is recognised without reading it. The reality is not touched: the discovery writes into it.
		 *
		 * @param snapshot the declared data of this evaluation
		 * @return the same data, with the earlier instance of every named graph with the same statements
		 */
		Evaluation.Snapshot canonical(Evaluation.Snapshot snapshot) {
			Map<Node, Graph> same = new LinkedHashMap<>();
			snapshot.named().forEach((name, graph) -> {
				Graph earlier = previous.named().get(name);
				same.put(name, earlier != null && (earlier == graph || sameStatements(earlier, graph)) ? earlier : graph);
			});
			named = same;
			namedGraphs.addAll(same.values());
			return new Evaluation.Snapshot(snapshot.reality(), same, snapshot.prefixes());
		}

		/**
		 * The declared statements of an occurrence told apart. A named graph of the snapshot is read once, whatever the number of occurrences it has
		 * and the number of evaluations, since it is never written; the other graphs (the reality, which the discovery writes into, a world without
		 * a name, the union of what an occurrence derived) are read each time, and are small or one.
		 *
		 * @param world the occurrence
		 * @param declarations the global declarations
		 * @return the partition of its declared statements
		 */
		Partition partition(DecWorld world, Declarations declarations) {
			boolean shared = world.kind() == DecWorld.Kind.NAMED && !world.hasOpaqueReifications() && namedGraphs.contains(world.declared());
			if (!shared) {
				return partitionOf(world, declarations);
			}
			Partition known = partitions.get(world.declared());
			if (known == null || !known.declarations().sameAs(declarations)) {
				known = previous.partitions().get(world.declared());
				if (known == null || !known.declarations().sameAs(declarations)) {
					known = partitionOf(world, declarations);
				}
				partitions.put(world.declared(), known);
			}
			// a citation of a world without a name is kept apart or not by what the occurrence is in its context: the occurrences that are not like the one that was told apart are told apart again
			return known.citesNameless() && known.gives() != Permeation.givesToContext(world) ? partitionOf(world, declarations) : known;
		}

		private Partition partitionOf(DecWorld world, Declarations declarations) {
			Graph input = GraphFactory.createDefaultGraph();
			Graph extras = GraphFactory.createDefaultGraph();
			Set<Node> blanksHere = new HashSet<>();
			List<Triple> candidates = new ArrayList<>();
			boolean[] citesNameless = new boolean[1];
			world.declared().find().forEachRemaining(t -> {
				Permeation.collectBlanks(t, blanksHere);
				citesNameless[0] |= !world.isReality() && declarations.citesTripleTerm(t);
				if (Permeation.isKeptApart(t, world, declarations)) {
					extras.add(t);
				} else {
					input.add(t);
					if (Permeation.mayBeKeptApart(t)) {
						candidates.add(t);
					}
				}
			});
			return new Partition(input, extras, blanksHere, declarations, citesNameless[0], Permeation.givesToContext(world), candidates);
		}

		/**
		 * The blank nodes written in the declared statements of all the occurrences.
		 *
		 * @param all the partitions of the occurrences
		 * @return the set, the one of the previous evaluation when it is the same
		 */
		Set<Node> declaredBlanks(Iterable<Partition> all) {
			Set<Node> union = new HashSet<>();
			for (Partition partition : all) {
				if (!partition.blanks().isEmpty()) {
					union.addAll(partition.blanks());
				}
			}
			blanks = union.equals(previous.blanks()) ? previous.blanks() : union;
			return blanks;
		}

		/**
		 * What the occurrence computed, in this evaluation and in the one before. An occurrence in a cycle of donors is visited more than once,
		 * with an input that grows, and keeps one entry for each, so that the next evaluation recognises every visit.
		 *
		 * @param id the id of the occurrence
		 * @return the entries, the ones of this evaluation first; empty if there are none
		 */
		List<Entry> find(String id) {
			List<Entry> mine = entries.get(id);
			List<Entry> before = previous.entries().get(id);
			if (before == null) {
				return mine == null ? List.of() : mine;
			}
			if (mine == null) {
				return before;
			}
			List<Entry> both = new ArrayList<>(mine);
			both.addAll(before);
			return both;
		}

		/**
		 * Keeps what an occurrence computed, or took from the memo, for the next evaluation.
		 *
		 * @param id the id of the occurrence
		 * @param entry what it computed
		 */
		void keep(String id, Entry entry) {
			entries.merge(id, List.of(entry), (mine, one) -> {
				if (mine.contains(entry)) {
					return mine;
				}
				List<Entry> more = new ArrayList<>(mine);
				more.add(entry);
				return List.copyOf(more);
			});
		}

		/**
		 * The RDFS closure of a backend, shared by all the evaluations of the dataset.
		 *
		 * @param backend the base reasoner of the evaluation
		 * @return the service, or null if the backend is not the standard RDFS reasoner
		 */
		RdfsClosure rdfs(Reasoner backend) {
			return ClosureMemo.this.rdfs(backend);
		}

		/**
		 * The RDFS closure of a backend for the evaluations that close with one run.
		 *
		 * @param backend the base reasoner of the evaluation
		 * @return the service, or null
		 */
		RdfsClosure rdfsOnePass(Reasoner backend) {
			return ClosureMemo.this.rdfsOnePass(backend);
		}

		/**
		 * The compiled schemas of a backend, shared by all the evaluations of the dataset.
		 *
		 * @param backend the base reasoner of the evaluation
		 * @return the service, or null if the backend is not one that it serves
		 */
		SchemaBinding binding(Reasoner backend) {
			return ClosureMemo.this.binding(backend);
		}

		/**
		 * Whether a backend derives nothing.
		 *
		 * @param backend the base reasoner of the evaluation
		 * @return true if the closure of any graph is the graph
		 */
		boolean inert(Reasoner backend) {
			return ClosureMemo.this.inert(backend);
		}

		/**
		 * The tree of worlds of the evaluation before, for {@link WorldRegistry#reuse}.
		 *
		 * @return what that evaluation kept of its tree, or null
		 */
		KeptTree previousTree() {
			return previous.tree();
		}

		/**
		 * Keeps the tree of worlds of this evaluation for the next one.
		 *
		 * @param kept what {@link WorldRegistry#keep} returned, or null (then the next evaluation builds its tree)
		 */
		void keepTree(KeptTree kept) {
			tree = kept;
		}

		/** The evaluation ended well: what it used or made is the memo from now on. */
		void publish() {
			published = new State(entries, partitions, named, blanks, tree);
		}
	}

	/** Whether two graphs hold the same statements. */
	static boolean sameStatements(Graph a, Graph b) {
		if (a.size() != b.size()) {
			return false;
		}
		var triples = a.find();
		try {
			while (triples.hasNext()) {
				if (!b.contains(triples.next())) {
					return false;
				}
			}
			return true;
		} finally {
			triples.close();
		}
	}
}
