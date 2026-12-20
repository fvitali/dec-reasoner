/*
 * SPDX-License-Identifier: MIT
 * WorldIndex.java - the pairs of worlds of a level that can give something to the controls, found from the terms and not by listing them all.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.RDFS_NS;
import static org.w3id.conjectures.DecUtils.RDF_TYPE;
import static org.w3id.conjectures.DecUtils.SHACL_NS;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.shacl.Shapes;
import org.apache.jena.util.iterator.ExtendedIterator;

/**
 * The world index of a level: an inverse index from the terms to the worlds that mention them, so that {@link WorldControls} compares only the pairs that can write something instead of all the pairs
 * of the level (the cycle of today has a cost of n squared in the worlds). A pair that is not listed is proved to write nothing, for each of the three controls that can be on; a pair is left out only when
 * all of them agree. The proofs are in {@code docs/paper/progetto-world-index.md}; in short:
 * <ul>
 * <li><b>The pairs with the context</b> (the reality, for the root level) are always listed: they are as many as the worlds.</li>
 * <li><b>{@code dec:closedFor}</b>: two worlds can clash only on a subject (or an object) that both give a value to for a closed predicate, so the key is (closed predicate, direction, node) over what each world is compared by.
 * An identity of {@code owl:sameAs} only decides whether two values correspond, never whether two keys are the same, so it does not enter the key.</li>
 * <li><b>SHACL</b>, only when every shape of the level is of the list ({@link #parseShapes}: a target {@code sh:targetSubjectsOf} and property shapes with one predicate as path and constraints on the set of
 * values of the focus node) and the backend is the plain RDFS reasoner: what a shape says of a focus node depends on the statements at that node with the predicates it reads, so a pair has a result that neither
 * world has only at a node where each world has statements that the other has not; the key is (shape, node) over what a world has of its own (for a world that receives the context: what it holds of its own, which is
 * everything it adds to the context, as RDFS has one premise that is not schema in every rule). A world that contradicts what the context says at a node it reads is listed with every world that receives the
 * context. The validation of a pair looks at the touched nodes only ({@link Slicing}). Any shape that is not of the list, or a world with statements of schema of its own, turns the index off for the level
 * (the first) or lists the world with every other (the second).</li>
 * <li><b>OWL</b>, only with the plain RDFS reasoner: when no world has anything of its own that the backend can find invalid (schema, OWL, a literal that is not well formed) and all of them receive the same
 * shared worlds, the union of two worlds that are valid by themselves is valid, so the control of such a pair writes nothing; a world that has such a statement is listed with every other. With the OWL reasoners
 * the level is not indexed (the cut of {@link PairCut} is read from closures, which for a world that contains the reality is read in full): the cycle of today runs.</li>
 * </ul>
 * <p><b>The levels below the root</b> ({@code reasoner/ARCHITETTURA.md}) are indexed as the root is, with the container as the context ({@link Inputs#nested}); and three refinements, each with its
 * proof in the architecture and a differential test ({@code WorldIndexNestedDifferentialTest}): two worlds that both receive the context, or neither does, are paired at a node only if what each has of its own
 * there is not contained in what the other has (rule S1: a world that repeats the context is not paired with one that holds it, but is with one that says something else); a circular counterpart, which holds only
 * what it declares, is a clean world if it is valid with the schema of its level (rule C1) and has no result of its own with the shapes (rule C2), and a pair of two of them has no shapes, so SHACL says nothing of it.
 * The pairs are listed in the order of the cycle of today (first world, then second), so the qualifications are written in the same order.
 *
 * <p>The switch {@code -Ddec.opt.worldIndex}: true (the default), false (the cycle of today) or verify (every pair is made as today, and an exception is thrown if a pair that is not listed writes
 * anything). Levels with fewer worlds than {@code -Ddec.opt.worldIndex.min} (64) are not indexed.
 *
 * <p>State: none; {@link Plan} is made for one level of one evaluation, used by the thread of the controls.
 */
final class WorldIndex {
	/** The system property of the switch: true (the default), false or verify; read when a level is compared. */
	static final String PROPERTY = "dec.opt.worldIndex";
	/** The system property with the number of worlds of a level below which the index is not made (64 by default). */
	static final String MINIMUM_PROPERTY = "dec.opt.worldIndex.min";
	private static final int MINIMUM = 64;
	private static final int NESTED_MINIMUM = 2;
	/** The system property that turns the index of the levels below the root off (false); true by default. */
	static final String NESTED_PROPERTY = "dec.opt.worldIndex.nested";
	private static final Node SUB_PROPERTY_OF = NodeFactory.createURI(RDFS_NS + "subPropertyOf");

	/** What the switch says. */
	enum Mode {
		ON, OFF, VERIFY
	}

	private WorldIndex() {
	}

	/** @return the mode of the switch */
	static Mode mode() {
		String value = System.getProperty(PROPERTY);
		if (value == null) {
			return Mode.ON;
		}
		return "false".equalsIgnoreCase(value) ? Mode.OFF : "verify".equalsIgnoreCase(value) ? Mode.VERIFY : Mode.ON;
	}

	/** @return whether the levels below the root are indexed too (the default) */
	static boolean nestedOn() {
		return !"false".equalsIgnoreCase(System.getProperty(NESTED_PROPERTY));
	}

	/**
	 * @param nested whether the level is below the root
	 * @return the least number of worlds of a level for which the index is made: the property, else 64 for the root and 2 below it (the closure of a world that receives its context holds the whole of the
	 *         context, so that even a few worlds are expensive to compare one by one)
	 */
	static int minimum(boolean nested) {
		try {
			return Integer.parseInt(System.getProperty(MINIMUM_PROPERTY, "").trim());
		} catch (NumberFormatException absent) {
			return nested ? NESTED_MINIMUM : MINIMUM;
		}
	}

	/**
	 * What {@link #build} needs of the controls of a level.
	 *
	 * @param members the worlds of the level, the context first
	 * @param context the reality, the context of the root level
	 * @param takesPart whether a world takes part in the comparisons
	 * @param comparedContent what the comparison of closed values reads of a world ({@code null} when no {@code dec:closedFor} is declared)
	 * @param ownContent what a world holds of its own (what the world adds to its context when it receives it, else its closure)
	 * @param declarations the declarations (the closed predicates)
	 * @param everyWorld whether {@code [] dec:checkInconsistencies true}: the OWL control and the SHACL validation of every pair
	 * @param onRequest whether some worlds are asked for by name only (those levels are not indexed)
	 * @param owl the OWL control
	 * @param fragments the shapes of the worlds
	 * @param validation the SHACL validation, or null when SHACL is off
	 * @param shaclOn whether there is a SHACL run
	 * @param nested whether the level is below the root
	 */
	record Inputs(List<DecWorld> members, DecWorld context, Predicate<DecWorld> takesPart, Function<DecWorld, Graph> comparedContent, Function<DecWorld, Graph> ownContent, Declarations declarations,
		boolean everyWorld, boolean onRequest, OwlControl owl, WorldFragments fragments, Validation validation, boolean shaclOn, boolean nested) {
	}

	/** The pairs of a level that the controls compare, and what the controls may take from the index. */
	static final class Plan {
		private final long[] pairs;
		private final long possible;
		private final Map<DecWorld, Boolean> clean;
		private final Slicing slicing;
		private final DecWorld context;

		private Plan(long[] pairs, long possible, Map<DecWorld, Boolean> clean, Slicing slicing, DecWorld context) {
			this.pairs = pairs;
			this.possible = possible;
			this.clean = clean;
			this.slicing = slicing;
			this.context = context;
		}

		/** @return how many pairs the cycle of today makes in this level */
		long possible() {
			return possible;
		}

		/** @return how many pairs are listed */
		int size() {
			return pairs.length;
		}

		/**
		 * @param k the position in the list
		 * @return the first position of the k-th pair
		 */
		int first(int k) {
			return (int) (pairs[k] >>> 32);
		}

		/**
		 * @param k the position in the list
		 * @return the second position of the k-th pair
		 */
		int second(int k) {
			return (int) pairs[k];
		}

		/**
		 * @param i the position of a world in the level
		 * @param j the position of another, greater
		 * @return true if the pair is listed
		 */
		boolean listed(int i, int j) {
			return java.util.Arrays.binarySearch(pairs, ((long) i << 32) | j) >= 0;
		}

		/**
		 * Whether the OWL control of a pair is known to write nothing: both worlds have nothing of their own that the backend could find invalid, and have the same schema (the context counts as one of them).
		 *
		 * @param a a world of the level
		 * @param b another
		 * @return true if the union of the two is valid when each is
		 */
		boolean cleanPair(DecWorld a, DecWorld b) {
			return clean != null && clean.getOrDefault(a, false) && clean.getOrDefault(b, false);
		}

		/** @return the slicing of the SHACL validation, or null when the validation of the pairs is made on the whole closures */
		Slicing slicing() {
			return slicing;
		}

		/** @return whether the OWL control has been taken in hand */
		boolean owlIndexed() {
			return clean != null;
		}

		/** @return the context of the level */
		DecWorld context() {
			return context;
		}
	}

	/** What a world has of its own at a node, for one shape: the unit of the key of the index. */
	private record Key(Object what, Object node) {
	}

	/** What the world at a position of the level has of its own at a node, for one shape. */
	private record Held(int world, boolean receives, Set<Triple> statements) {
	}

	/** A shape of the list: the predicates it reads, and whether it is a global one. */
	private record Spec(Set<Node> predicates, boolean global) {
	}

	/**
	 * The SHACL validation of the pairs of a level, cut to the nodes that the worlds of the pair touch ({@link ShaclRun}): the shapes of the list read, at a focus node, the statements of the node with some
	 * predicates, so the results at the nodes that neither world touches are those that the context has, which the two worlds have in their closures and the comparison leaves out.
	 */
	static final class Slicing {
		private final DecWorld context;
		private final Graph shapes;
		private final Set<Node> predicates;
		private final Map<DecWorld, Set<Node>> touched;
		private final Set<DecWorld> bare;

		private Slicing(DecWorld context, Graph shapes, Set<Node> predicates, Map<DecWorld, Set<Node>> touched, Set<DecWorld> bare) {
			this.context = context;
			this.shapes = shapes;
			this.predicates = predicates;
			this.touched = touched;
			this.bare = bare;
		}

		/**
		 * @param world a world of the level
		 * @return true if it is a circular counterpart taken for a clean world: it has no shapes of its own, so a pair of two of them has no shapes at all and the SHACL validation says nothing of it
		 */
		boolean bare(DecWorld world) {
			return bare.contains(world);
		}

		/**
		 * @param world a world of the level
		 * @return true if the world has the shapes that every world of the level has, and nothing of its own that changes them
		 */
		boolean uniform(DecWorld world) {
			return world != context && touched.containsKey(world);
		}

		/**
		 * @param a a world of the level
		 * @param b another
		 * @return true if the validation of the pair can be cut
		 */
		boolean sliceable(DecWorld a, DecWorld b) {
			return (a == context || uniform(a)) && (b == context || uniform(b)) && (a != context || b != context);
		}

		/** @return the context of the level, whose shapes are the global ones only when it is the reality */
		DecWorld context() {
			return context;
		}

		/** @return the shapes that every world of the level has, or null when none holds a shape */
		Graph shapes() {
			return shapes;
		}

		/**
		 * @param world a world of the level
		 * @return the nodes where it has statements of its own that a shape reads (none for the context)
		 */
		Set<Node> touched(DecWorld world) {
			return touched.getOrDefault(world, Set.of());
		}

		/**
		 * The statements of a graph at some nodes with the predicates the shapes read.
		 *
		 * @param graph a graph
		 * @param nodes the subjects
		 * @return a new graph
		 */
		Graph slice(Graph graph, Set<Node> nodes) {
			Graph slice = new SetGraph();
			for (Node node : nodes) {
				for (Node predicate : predicates) {
					ExtendedIterator<Triple> found = graph.find(node, predicate, Node.ANY);
					try {
						found.forEachRemaining(slice::add);
					} finally {
						found.close();
					}
				}
			}
			return slice;
		}
	}

	/**
	 * Lists the pairs of a level.
	 *
	 * @param in what the controls say of the level
	 * @return the plan, or null when the pairs of the level cannot be left out for some control: the level is then compared as it always was
	 */
	static Plan build(Inputs in) {
		List<DecWorld> members = in.members();
		int n = members.size();
		DecWorld context = in.context();
		if (in.onRequest() || n < 2 || members.get(0) != context) {
			return null;
		}
		boolean[] part = new boolean[n];
		boolean[] shared = new boolean[n];
		for (int i = 1; i < n; i++) {
			DecWorld world = members.get(i);
			shared[i] = world.hasType("shared");
			part[i] = in.takesPart().test(world);
		}
		Set<Long> found = new HashSet<>();
		// the pairs with the context
		for (int j = 1; j < n; j++) {
			if (part[j]) {
				found.add(code(0, j));
			}
		}
		// two shared worlds are checked for closed values, whatever else
		if (in.comparedContent() != null) {
			List<Integer> sharedAt = new ArrayList<>();
			for (int i = 1; i < n; i++) {
				if (shared[i]) {
					sharedAt.add(i);
				}
			}
			for (int a = 0; a < sharedAt.size(); a++) {
				for (int b = a + 1; b < sharedAt.size(); b++) {
					found.add(code(sharedAt.get(a), sharedAt.get(b)));
				}
			}
		}
		List<Integer> worlds = new ArrayList<>();
		for (int i = 1; i < n; i++) {
			if (part[i]) {
				worlds.add(i);
			}
		}
		Map<DecWorld, Boolean> clean = null;
		boolean[] wild = new boolean[n];
		boolean[] bare = new boolean[n];
		boolean needsClean = in.everyWorld() || in.shaclOn();
		if (needsClean && in.owl().isPlainRdfs()) {
			clean = cleanWorlds(in, worlds, wild, bare);
		}
		if (in.everyWorld()) {
			// the OWL control of every pair, and the SHACL validation of every pair
			if (clean == null) {
					return null;
			}
		}
		Slicing slicing = null;
		if (in.shaclOn()) {
			if (clean != null) {
				slicing = slicingOf(in, worlds, part, found, wild, bare, clean);
			}
			if (in.everyWorld() && slicing == null) {
					return null;
			}
		}
		// the worlds with statements of schema of their own are compared with every other (the OWL control of the pair is not known to write nothing)
		if (in.everyWorld()) {
			for (int j : worlds) {
				if (wild[j]) {
					for (int k : worlds) {
						if (k != j) {
							found.add(code(Math.min(j, k), Math.max(j, k)));
						}
					}
				}
			}
		}
		if (in.comparedContent() != null) {
			addClosedFor(in, worlds, found);
		}
		long possible = (long) n * (n - 1) / 2;
		// the root level is left to the cycle of today when the index lists most of its pairs; a level below it never is, because the closure of a world that receives its context is the whole of the context and
		// the controls that the index takes away (the validation of the union for two clean worlds, the SHACL validation of the whole closures) are the cost of a pair, however few the pairs are
		if (!in.nested() && found.size() * 2L > possible) {
			return null;
		}
		long[] pairs = new long[found.size()];
		int k = 0;
		for (long code : found) {
			pairs[k++] = code;
		}
		java.util.Arrays.sort(pairs);
		return new Plan(pairs, possible, in.everyWorld() ? clean : null, slicing, context);
	}

	private static long code(int i, int j) {
		return ((long) i << 32) | j;
	}

	// ------------------------------------------------------------------ closed values

	/** The pairs of worlds that give a value to the same closed predicate of the same node, by what the comparison reads. */
	private static void addClosedFor(Inputs in, List<Integer> worlds, Set<Long> found) {
		Map<Object, List<Integer>> postings = new HashMap<>();
		Declarations declarations = in.declarations();
		for (int j : worlds) {
			if (in.members().get(j).hasType("shared")) {
				continue;
			}
			Graph graph = in.comparedContent().apply(in.members().get(j));
			Set<Object> mine = new HashSet<>();
			for (Node predicate : declarations.closedForSubjects()) {
				collect(graph, predicate, true, mine);
			}
			for (Node predicate : declarations.closedForObjects()) {
				collect(graph, predicate, false, mine);
			}
			for (Object key : mine) {
				postings.computeIfAbsent(key, k -> new ArrayList<>()).add(j);
			}
		}
		for (List<Integer> list : postings.values()) {
			for (int a = 0; a < list.size(); a++) {
				for (int b = a + 1; b < list.size(); b++) {
					found.add(code(list.get(a), list.get(b)));
				}
			}
		}
	}

	private static void collect(Graph graph, Node predicate, boolean bySubject, Set<Object> into) {
		ExtendedIterator<Triple> found = graph.find(Node.ANY, predicate, Node.ANY);
		try {
			found.forEachRemaining(triple -> {
				Node node = bySubject ? triple.getSubject() : triple.getObject();
				into.add(new Key(List.of(predicate, bySubject), node.isLiteral() ? node.getLiteral().getIndexingValue() : node));
			});
		} finally {
			found.close();
		}
	}

	// ------------------------------------------------------------------ OWL with the RDFS reasoner

	/**
	 * The worlds whose OWL control against the others is known to write nothing: those that have, of their own and in what gives to them but for the shared worlds, nothing that the backend can find invalid;
	 * provided the context is one of them and all receive the same shared worlds. The others are marked in {@code wild}.
	 *
	 * @return the map, the context included; null when the context is not clean (nothing is known)
	 */
	private static Map<DecWorld, Boolean> cleanWorlds(Inputs in, List<Integer> worlds, boolean[] wild, boolean[] bare) {
		Map<Graph, Boolean> memo = new IdentityHashMap<>();
		DecWorld context = in.context();
		Set<DecWorld> sharedOfContext = in.context().sharedDonors();
		if (!declaredClean(context, in, memo)) {
			return null;
		}
		Map<DecWorld, Boolean> clean = new IdentityHashMap<>();
		clean.put(context, true);
		for (int j : worlds) {
			DecWorld world = in.members().get(j);
			boolean ok = !world.hasType("shared") && declaredClean(world, in, memo) && sameShared(world.sharedDonors(), sharedOfContext);
			if (!ok && isBare(world) && declaredClean(world, in, memo) && in.owl().validWithShared(world, sharedOfContext)) {
				// a circular counterpart holds what it declares and nothing else (no donors, no shared worlds): with the schema of its level it is the world that every other is, and only that is not valid
				// with it when the closure is: the union with another world of the level is then a part of the union of two clean worlds (rule C1)
				ok = true;
				bare[j] = true;
				EvaluationStats.current().addCounter(EvaluationStats.Counter.INDEX_BARE, 1);
			}
			clean.put(world, ok);
			wild[j] = !ok;
		}
		return clean;
	}

	/** A world that holds what it declares and nothing else: the circular counterparts ({@link DecWorld#isCircular}), which have no donors and are not inferred. */
	private static boolean isBare(DecWorld world) {
		return world.isCircular() && world.donors().isEmpty() && world.sharedDonors().isEmpty() && !world.hasType("shared");
	}

	private static boolean sameShared(Set<DecWorld> a, Set<DecWorld> b) {
		if (a.size() != b.size()) {
			return false;
		}
		Set<DecWorld> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		seen.addAll(a);
		return b.stream().allMatch(seen::contains);
	}

	/** Whether the world, and the worlds that give to it but the shared ones, declare nothing that the backend could find invalid. */
	private static boolean declaredClean(DecWorld world, Inputs in, Map<Graph, Boolean> memo) {
		Set<DecWorld> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		java.util.ArrayDeque<DecWorld> queue = new java.util.ArrayDeque<>();
		queue.add(world);
		while (!queue.isEmpty()) {
			DecWorld now = queue.poll();
			if (!seen.add(now) || now.hasType("shared")) {
				continue;
			}
			Boolean known = memo.get(now.declared());
			if (known == null) {
				known = in.owl().declaresVocabularyOfClashes(now.declared());
				memo.put(now.declared(), known);
			}
			if (known) {
				return false;
			}
			if (now.hasOpaqueReifications()) {
				return false;
			}
			queue.addAll(now.donors());
		}
		return true;
	}

	// ------------------------------------------------------------------ SHACL

	private static final Set<String> NODE_SHAPE_PREDICATES = Set.of("targetSubjectsOf", "property", "name", "description", "message", "severity", "deactivated");
	private static final Set<String> PROPERTY_SHAPE_PREDICATES = Set.of("targetSubjectsOf", "path", "maxCount", "minCount", "datatype", "nodeKind", "hasValue", "in", "minLength", "maxLength", "pattern",
		"flags", "minInclusive", "maxInclusive", "minExclusive", "maxExclusive", "languageIn", "uniqueLang", "name", "description", "message", "severity", "deactivated", "order", "group");
	private static final Set<String> SHAPE_TYPES = Set.of(SHACL_NS + "NodeShape", SHACL_NS + "PropertyShape", RDFS_NS + "Resource");

	private static boolean isShapeTriple(Triple t) {
		Node p = t.getPredicate();
		return p.isURI() && p.getURI().startsWith(SHACL_NS) || p.equals(RDF_TYPE) && t.getObject().isURI() && t.getObject().getURI().startsWith(SHACL_NS);
	}

	/**
	 * Reads the shapes of a graph when they are all of the list.
	 *
	 * @param graph a graph that holds shapes
	 * @param global whether they are the global shapes
	 * @return the shapes with a target, or null if some shape or constraint is not of the list (no other shape is understood)
	 */
	private static List<Spec> parseShapes(Graph graph, boolean global) {
		Map<Node, Map<String, List<Node>>> byNode = new HashMap<>();
		graph.find().forEachRemaining(t -> {
			if (isShapeTriple(t)) {
				String p = t.getPredicate().equals(RDF_TYPE) ? "type" : t.getPredicate().getURI().substring(SHACL_NS.length());
				byNode.computeIfAbsent(t.getSubject(), k -> new HashMap<>()).computeIfAbsent(p, k -> new ArrayList<>()).add(t.getObject());
			}
		});
		List<Spec> specs = new ArrayList<>();
		for (Map.Entry<Node, Map<String, List<Node>>> entry : byNode.entrySet()) {
			Node shape = entry.getKey();
			Map<String, List<Node>> has = entry.getValue();
			boolean isProperty = has.containsKey("path");
			if (!shape.isURI() && !shape.isBlank()) {
				return null;
			}
			Set<String> allowed = isProperty ? PROPERTY_SHAPE_PREDICATES : NODE_SHAPE_PREDICATES;
			for (String p : has.keySet()) {
				if (!p.equals("type") && !allowed.contains(p)) {
					return null;
				}
			}
			ExtendedIterator<Triple> types = graph.find(shape, RDF_TYPE, Node.ANY);
			try {
				while (types.hasNext()) {
					Node type = types.next().getObject();
					if (!type.isURI() || !SHAPE_TYPES.contains(type.getURI())) {
						return null;
					}
				}
			} finally {
				types.close();
			}
			if (isProperty && (has.containsKey("property") || has.get("path").size() != 1 || !has.get("path").get(0).isURI())) {
				return null;
			}
			Set<Node> predicates = new LinkedHashSet<>();
			List<Node> targets = has.getOrDefault("targetSubjectsOf", List.of());
			for (Node target : targets) {
				if (!target.isURI()) {
					return null;
				}
				predicates.add(target);
			}
			if (isProperty) {
				predicates.add(has.get("path").get(0));
			}
			for (Node child : has.getOrDefault("property", List.of())) {
				Map<String, List<Node>> childHas = byNode.get(child);
				if (childHas == null || !childHas.containsKey("path") || childHas.get("path").size() != 1 || !childHas.get("path").get(0).isURI()) {
					return null;
				}
				predicates.add(childHas.get("path").get(0));
			}
			if (predicates.contains(RDF_TYPE)) {
				// the types of a node are also derived from statements at other nodes (a domain, a range): what a shape reads there is not a function of the statements at the node (Lemma L)
				return null;
			}
			if (!targets.isEmpty()) {
				specs.add(new Spec(predicates, global));
			}
		}
		return specs;
	}

	/**
	 * Prepares the SHACL side of the level: the shapes, the nodes each world touches and the pairs that the nodes list. Adds the pairs to {@code found}.
	 *
	 * @return the slicing, or null when the shapes are not of the list, or the shared worlds do not agree
	 */
	private static Slicing slicingOf(Inputs in, List<Integer> worlds, boolean[] part, Set<Long> found, boolean[] wild, boolean[] bare, Map<DecWorld, Boolean> clean) {
		DecWorld context = in.context();
		// the shapes of the level: those of the shared worlds that reach the context, which every world that is not wild receives
		// (the whole content of the shared worlds, so that the lists and the nodes that a shape reaches come along)
		Graph shapes = new SetGraph();
		boolean any = false;
		for (DecWorld shared : context.sharedDonors()) {
			shared.core().find().forEachRemaining(shapes::add);
		}
		any = shapes.find().filterKeep(WorldIndex::isShapeTriple).hasNext();
		List<Spec> specs = new ArrayList<>();
		if (any) {
			List<Spec> read = parseShapes(shapes, false);
			if (read == null) {
				return null;
			}
			specs.addAll(read);
		}
		Graph globalShapes = in.validation() == null ? null : in.validation().globalShapes();
		if (globalShapes != null) {
			List<Spec> read = parseShapes(globalShapes, true);
			if (read == null) {
				return null;
			}
			specs.addAll(read);
		}
		// no shape written in the data of the context or of any world: the shapes are those of the shared worlds and the global ones (the check of the clean worlds covers the shape triples: they are schema)
		Graph reality = context.controlled();
		Map<Node, Set<Node>> below = subProperties(reality, shapes);
		List<Set<Node>> reads = new ArrayList<>();
		Set<Node> predicates = new LinkedHashSet<>();
		for (Spec spec : specs) {
			Set<Node> q = new LinkedHashSet<>(spec.predicates());
			java.util.ArrayDeque<Node> queue = new java.util.ArrayDeque<>(spec.predicates());
			while (!queue.isEmpty()) {
				for (Node sub : below.getOrDefault(queue.poll(), Set.of())) {
					if (q.add(sub)) {
						queue.add(sub);
					}
				}
			}
			reads.add(q);
			predicates.addAll(spec.predicates());
		}
		Map<DecWorld, Set<Node>> touched = new IdentityHashMap<>();
		Set<DecWorld> bareWorlds = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		// for each (shape, node): the worlds that have statements of their own at the node, with what they have there (rule S1: two of them are paired only if neither has a subset of what the other has)
		Map<Object, List<Held>> postings = new HashMap<>();
		List<Integer> againstContext = new ArrayList<>();
		List<Integer> receivers = new ArrayList<>();
		Shapes uniformShapes = null;
		boolean uniformRead = false;
		for (int j : worlds) {
			DecWorld world = in.members().get(j);
			if (wild[j] || world.hasType("shared")) {
				continue;
			}
			if (bare[j] && any) {
				// a bare world has no shapes of its own, so the shapes of a pair with it are those of the other: that is the uniform ones only if it has no result of its own with them (rule C2)
				if (!uniformRead) {
					uniformShapes = in.validation() == null ? null : in.validation().shapesWith(shapes, false, new HashSet<>());
					uniformRead = true;
				}
				if (uniformShapes != null && !Validation.validate(uniformShapes, world.controlled()).isEmpty()) {
					wild[j] = true;
					clean.put(world, false);
					continue;
				}
			}
			boolean receives = world.donors().contains(context);
			Graph graph = receives ? in.ownContent().apply(world) : world.controlled();
			Set<Node> mine = new LinkedHashSet<>();
			boolean contradicts = false;
			for (int s = 0; s < specs.size(); s++) {
				Spec spec = specs.get(s);
				Map<Node, Set<Triple>> keyed = new HashMap<>();
				for (Node q : reads.get(s)) {
					ExtendedIterator<Triple> it = graph.find(Node.ANY, q, Node.ANY);
					try {
						while (it.hasNext()) {
							Triple t = it.next();
							if (shapes.contains(t)) {
								// what the shared worlds hold every world has, in its closure and in what it holds of its own
								continue;
							}
							mine.add(t.getSubject());
							if (!spec.global()) {
								keyed.computeIfAbsent(t.getSubject(), k -> new HashSet<>()).add(t);
							}
							if (!receives && !contradicts && !spec.global() && spec.predicates().contains(t.getPredicate()) && !reality.contains(t)) {
								contradicts = readsAt(reality, t.getSubject(), spec.predicates());
							}
						}
					} finally {
						it.close();
					}
				}
				for (Map.Entry<Node, Set<Triple>> entry : keyed.entrySet()) {
					postings.computeIfAbsent(new Key(s, entry.getKey()), k -> new ArrayList<>()).add(new Held(j, receives, entry.getValue()));
				}
			}
			touched.put(world, mine);
			if (bare[j]) {
				bareWorlds.add(world);
			}
			if (receives) {
				receivers.add(j);
			} else if (contradicts) {
				againstContext.add(j);
			}
			in.fragments().seed(world, bare[j] ? false : any);
		}
		for (List<Held> list : postings.values()) {
			for (int a = 0; a < list.size(); a++) {
				for (int b = a + 1; b < list.size(); b++) {
					Held x = list.get(a);
					Held y = list.get(b);
					if (bare[x.world()] && bare[y.world()]) {
						// two worlds that have no shapes of their own have none together (rule C2)
						continue;
					}
					// two worlds of the same kind (both receive the context, or neither does) are not paired where one holds all that the other holds; a world that receives it and one that does not are, as ever, where both have something
					if (x.receives() != y.receives() || !x.statements().containsAll(y.statements()) && !y.statements().containsAll(x.statements())) {
						found.add(code(Math.min(x.world(), y.world()), Math.max(x.world(), y.world())));
					}
				}
			}
		}
		for (int j : againstContext) {
			for (int k : receivers) {
				found.add(code(Math.min(j, k), Math.max(j, k)));
			}
		}
		return new Slicing(context, any ? shapes : null, predicates, touched, bareWorlds);
	}

	private static boolean readsAt(Graph reality, Node subject, Set<Node> predicates) {
		for (Node p : predicates) {
			ExtendedIterator<Triple> it = reality.find(subject, p, Node.ANY);
			try {
				if (it.hasNext()) {
					return true;
				}
			} finally {
				it.close();
			}
		}
		return false;
	}

	/** The properties below each property, by the statements of sub-property of the closure of the reality and of the shapes' graph, closed under transitivity by the caller's walk. */
	private static Map<Node, Set<Node>> subProperties(Graph reality, Graph shapes) {
		Map<Node, Set<Node>> below = new HashMap<>();
		for (Graph graph : List.of(reality, shapes)) {
			ExtendedIterator<Triple> it = graph.find(Node.ANY, SUB_PROPERTY_OF, Node.ANY);
			try {
				it.forEachRemaining(t -> {
					if (!t.getSubject().equals(t.getObject())) {
						below.computeIfAbsent(t.getObject(), k -> new LinkedHashSet<>()).add(t.getSubject());
					}
				});
			} finally {
				it.close();
			}
		}
		return below;
	}
}
