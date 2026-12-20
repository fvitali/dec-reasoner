/*
 * SPDX-License-Identifier: MIT
 * PairMemo.java - the verdicts of the pair controls that depend only on the content of the two worlds, made once.
 */
package org.w3id.conjectures;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * Two pure functions of the controls of a level, remembered by the content of the cores of the two worlds (step 1 of {@code docs/paper/progetto-controparti-condivise.md}): {@link PairCut#cuts}
 * and {@link ClosedForControl#clashes(DecWorld, DecWorld)}. A world that is a counterpart of another in a context holds the same closure as in every other (the contexts that do not touch it),
 * and the same pair of contents turns up in every level that has them: the contents are few (600 distinct cores at 10,000 graphs of the cases 2.0) and the pairs of the levels many (6.8 million),
 * so the same two cores were compared again and again. Nothing else changes: the comparisons are made in the same order, are counted by the same counters and write the same
 * qualifications; only the value of the two functions is taken from the memory when it was already computed for the same content.
 *
 * <p><b>Why the answers are the same.</b> {@code clashes(a, b)} reads {@code core(a)}, {@code core(b)}, the reality (for the identities, fixed in the evaluation) and the declarations
 * (fixed): two calls with cores of equal content give the same clashes (a clash is a predicate, a direction and a set of keys, so the order in which a graph lists its statements does not show).
 * {@code cuts(a, b)} reads the footprints of the two cores, which are a function of the core and of {@code everyone} and {@code assertedReflexive} of the level, and the sets of constraints
 * and properties of the level: those five sets are the {@link Signature} of the level, and the memory is by signature. The cut is also symmetric (every test of {@link PairCut#tie} is
 * symmetric in the two worlds), so the memory is by the unordered pair of contents.
 *
 * <p>The id of a content is an integer that two cores get when they hold exactly the same statements ({@link ContentKey}); it is given once for each graph of the evaluation, by identity,
 * so that no lookup compares two graphs. A core is never written once its world is computed. Turned off by {@code -Ddec.opt.pairMemo=false} (the reference of the differential test:
 * the counters of calls and of computations are still kept). State: the memories of one evaluation, used by the thread of the controls, as {@link WorldControls} is.
 */
final class PairMemo {
	/** The system property that, set to false, turns the memory off; read when the controls are made. */
	static final String PROPERTY = "dec.opt.pairMemo";

	/** What the verdict of the cut depends on besides the content of the two worlds, for one level (the quintuple of the javadoc of {@link PairMemo}); equal by content. */
	static final class Signature {
		private final Set<Triple> everyone;
		private final Set<Triple> assertedReflexive;
		private final Set<Object> constraints;
		private final Set<Object> sameSubject;
		private final Set<Object> otherPositions;
		private final int hash;

		Signature(Set<Triple> everyone, Set<Triple> assertedReflexive, Set<Object> constraints, Set<Object> sameSubject, Set<Object> otherPositions) {
			this.everyone = everyone;
			this.assertedReflexive = assertedReflexive;
			this.constraints = constraints;
			this.sameSubject = sameSubject;
			this.otherPositions = otherPositions;
			this.hash = List.of(everyone.hashCode(), assertedReflexive.hashCode(), constraints.hashCode(), sameSubject.hashCode(), otherPositions.hashCode()).hashCode();
		}

		/**
		 * The blank nodes that the signature names: the cut reads a blank node of a restriction of the level by its name, so a world that has one of them is not the same as another that has it under another name.
		 *
		 * @return the blank nodes of the five sets
		 */
		Set<Node> blanks() {
			Set<Node> found = new HashSet<>();
			Stream.of(everyone, assertedReflexive).flatMap(Set::stream).forEach(t -> {
				for (Node node : new Node[] { t.getSubject(), t.getPredicate(), t.getObject() }) {
					if (node.isBlank()) {
						found.add(node);
					}
				}
			});
			Stream.of(constraints, sameSubject, otherPositions).flatMap(Set::stream).forEach(o -> {
				if (o instanceof Node node && node.isBlank()) {
					found.add(node);
				}
			});
			return found;
		}

		@Override
		public int hashCode() {
			return hash;
		}

		@Override
		public boolean equals(Object other) {
			return other instanceof Signature s && s.hash == hash && s.everyone.equals(everyone) && s.assertedReflexive.equals(assertedReflexive) && s.constraints.equals(constraints)
				&& s.sameSubject.equals(sameSubject) && s.otherPositions.equals(otherPositions);
		}
	}

	private final boolean on;
	private final ContentKey.Keys keys = new ContentKey.Keys();
	private final Map<ContentKey, Integer> contentIds = new HashMap<>();
	private final Map<Graph, Integer> graphIds = new IdentityHashMap<>();
	private final Map<DecWorld, Integer> worldIds = new IdentityHashMap<>();
	/** The ids of the contents up to the names of the blank nodes (C2): the same id as the exact one for a graph without blank nodes. */
	private final Map<Graph, Integer> isoGraphIds = new IdentityHashMap<>();
	private final Map<DecWorld, Integer> isoWorldIds = new IdentityHashMap<>();
	/** The blank nodes of the signature of each level whose verdicts are kept, by the map of the verdicts. */
	private final Map<Map<Long, Boolean>, Set<Node>> signatureBlanks = new IdentityHashMap<>();
	/** Whether the keys up to the names of the blank nodes are on ({@link ContentKey#ISO_PROPERTY}), and whether the level whose kinds are being made uses them ({@link #beginShape}). */
	private final boolean iso = ContentKey.isoOn();
	private boolean shapeIso;
	private final Map<Signature, Map<Long, Boolean>> cutVerdicts = new HashMap<>();
	private final Map<Long, List<ClosedForControl.Clash>> clashVerdicts = new HashMap<>();

	PairMemo() {
		this(!"false".equalsIgnoreCase(System.getProperty(PROPERTY)));
	}

	PairMemo(boolean on) {
		this.on = on;
	}

	/** @return whether the memory is on */
	boolean isOn() {
		return on;
	}

	/**
	 * {@link PairCut#cuts} for two worlds of a level, from the memory when the same contents were asked in a level of the same signature.
	 *
	 * @param analysis the analysis of the level
	 * @param a one world of the level, evaluated
	 * @param b the other
	 * @param depth the level of the worlds, for the counters
	 * @return the same as {@code analysis.cuts(a, b)}
	 */
	boolean cuts(PairCut analysis, DecWorld a, DecWorld b, int depth) {
		EvaluationStats stats = EvaluationStats.current();
		if (!on) {
			stats.memo(EvaluationStats.Counter.CUTS_CALLS, EvaluationStats.Counter.CUTS_HITS, EvaluationStats.Counter.CUTS_COMPUTED, depth, false);
			return analysis.cuts(a, b);
		}
		Map<Long, Boolean> verdicts = analysis.sharedVerdicts();
		if (verdicts == null) {
			Signature signature = analysis.signature();
			verdicts = cutVerdicts.computeIfAbsent(signature, s -> new HashMap<>());
			signatureBlanks.computeIfAbsent(verdicts, v -> signature.blanks());
			analysis.shareVerdicts(verdicts);
		}
		// C2: two cores that hold the same up to the names of their blank nodes give the same verdict when they share no blank node and none of them is a node that the signature names
		boolean up = iso && keys.disjoint(a.controlled(), b.controlled()) && avoids(signatureBlanks.get(verdicts), a.controlled(), b.controlled());
		int ia = up ? isoIdOf(a) : exactIdOf(a);
		int ib = up ? isoIdOf(b) : exactIdOf(b);
		long key = ia <= ib ? ((long) ia << 32) | ib : ((long) ib << 32) | ia;
		Boolean known = verdicts.get(key);
		stats.memo(EvaluationStats.Counter.CUTS_CALLS, EvaluationStats.Counter.CUTS_HITS, EvaluationStats.Counter.CUTS_COMPUTED, depth, known != null);
		if (known != null) {
			return known;
		}
		boolean cut = analysis.cuts(a, b);
		verdicts.put(key, cut);
		return cut;
	}

	/**
	 * {@link ClosedForControl#clashes(DecWorld, DecWorld)}, from the memory when the same two contents were asked in the same order.
	 *
	 * @param control the control of the evaluation
	 * @param a one world, evaluated
	 * @param b the other
	 * @param depth the level of the worlds, for the counters
	 * @return the same as {@code control.clashes(a, b)}; the list is shared and must not be written
	 */
	List<ClosedForControl.Clash> clashes(ClosedForControl control, DecWorld a, DecWorld b, int depth) {
		return clashes(control, a.controlled(), b.controlled(), depth);
	}

	/**
	 * {@link ClosedForControl#clashes(Graph, Graph)} for the content that the controls compare of two worlds, which is the closure of a world or what it holds of its own ({@link WorldControls},
	 * E09-T026b): the key is the content of the two graphs, so two worlds with the same closure and different content of their own are not mixed.
	 *
	 * @param control the control of the evaluation
	 * @param a the content of one world
	 * @param b the content of the other
	 * @param depth the level of the worlds, for the counters
	 * @return the same as {@code control.clashes(a, b)}; the list is shared and must not be written
	 */
	List<ClosedForControl.Clash> clashes(ClosedForControl control, Graph a, Graph b, int depth) {
		EvaluationStats stats = EvaluationStats.current();
		if (!on) {
			stats.memo(EvaluationStats.Counter.CLOSEDFOR_CALLS, EvaluationStats.Counter.CLOSEDFOR_HITS, EvaluationStats.Counter.CLOSEDFOR_COMPUTED, depth, false);
			return control.clashes(a, b);
		}
		boolean up = iso && keys.disjoint(a, b);
		long key = up ? ((long) isoGraphId(a) << 32) | isoGraphId(b) : ((long) exactGraphId(a) << 32) | exactGraphId(b);
		List<ClosedForControl.Clash> known = clashVerdicts.get(key);
		stats.memo(EvaluationStats.Counter.CLOSEDFOR_CALLS, EvaluationStats.Counter.CLOSEDFOR_HITS, EvaluationStats.Counter.CLOSEDFOR_COMPUTED, depth, known != null);
		if (known == null) {
			known = control.clashes(a, b);
			clashVerdicts.put(key, known);
		}
		return known;
	}

	/**
	 * The id of the content of any graph that nobody writes: equal for equal content, given once per graph (by identity); up to the names of the blank nodes while the kinds of a level that has
	 * none in common are being made ({@link #beginShape}).
	 *
	 * @param graph the graph
	 * @return its id
	 */
	int graphId(Graph graph) {
		return shapeIso ? isoGraphId(graph) : exactGraphId(graph);
	}

	private int exactGraphId(Graph graph) {
		Integer id = graphIds.get(graph);
		if (id == null) {
			id = contentIds.computeIfAbsent(keys.of(graph), k -> contentIds.size());
			graphIds.put(graph, id);
		}
		return id;
	}

	private int isoGraphId(Graph graph) {
		Integer id = isoGraphIds.get(graph);
		if (id == null) {
			id = contentIds.computeIfAbsent(keys.ofIso(graph), k -> contentIds.size());
			isoGraphIds.put(graph, id);
		}
		return id;
	}

	/**
	 * The id of the content of the core of a world.
	 *
	 * @param world a world, evaluated
	 * @return equal for worlds whose cores hold the same statements (up to the names of the blank nodes while the kinds of a level that has none in common are being made)
	 */
	int coreId(DecWorld world) {
		return shapeIso ? isoIdOf(world) : exactIdOf(world);
	}

	/**
	 * Begins the kinds of the worlds of a level (C2): their ids are up to the names of the blank nodes if the graphs that the kinds read share no blank node, else exact. Called by the thread of the
	 * controls, and ended by {@link #endShape}.
	 *
	 * @param graphs every graph whose id the kinds of the level use
	 * @return whether the ids are up to the names of the blank nodes
	 */
	boolean beginShape(Collection<Graph> graphs) {
		shapeIso = iso && keys.disjoint(graphs.toArray(new Graph[0]));
		return shapeIso;
	}

	/** Ends {@link #beginShape}: the ids are exact again. */
	void endShape() {
		shapeIso = false;
	}

	/**
	 * Whether some graph that is given has a blank node (a level whose graphs have none is the same with the two kinds of ids).
	 *
	 * @param graphs graphs that nobody writes
	 * @return true if one has a blank node
	 */
	boolean hasBlanks(Collection<Graph> graphs) {
		for (Graph graph : graphs) {
			if (!keys.blanksOf(graph).isEmpty()) {
				return true;
			}
		}
		return false;
	}

	private boolean avoids(Set<Node> named, Graph a, Graph b) {
		if (named == null || named.isEmpty()) {
			return true;
		}
		for (Node node : keys.blanksOf(a)) {
			if (named.contains(node)) {
				return false;
			}
		}
		for (Node node : keys.blanksOf(b)) {
			if (named.contains(node)) {
				return false;
			}
		}
		return true;
	}

	/** The id of the content of the core of a world: equal for equal content, given once per graph. */
	private int exactIdOf(DecWorld world) {
		Integer id = worldIds.get(world);
		if (id == null) {
			id = exactGraphId(world.controlled());
			worldIds.put(world, id);
		}
		return id;
	}

	private int isoIdOf(DecWorld world) {
		Integer id = isoWorldIds.get(world);
		if (id == null) {
			id = isoGraphId(world.controlled());
			isoWorldIds.put(world, id);
		}
		return id;
	}
}
