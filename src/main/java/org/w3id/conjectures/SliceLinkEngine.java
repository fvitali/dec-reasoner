/*
 * SPDX-License-Identifier: MIT
 * SliceLinkEngine.java - the pool of statements, the virtual ones and the ties that the rules of the backend make between the statements of a graph.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.SliceLinks.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;

import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;

import org.w3id.conjectures.SliceIdentities.Dropped;

/**
 * The matching of the rules of the backend, in their environments, against the statements of the data and the virtual statements that they derive, and the ties that come of it: the part of
 * {@link SliceLinks} that works on one graph, split from it to keep each file short. State: the pool of statements and the ties of one graph; an instance is made for one call of
 * {@link SliceLinks#link}. Not thread safe.
 */
final class SliceLinkEngine {
	/** A statement of the pool: the nodes (null: not known), and the statements of the data that it comes from (all of them: a statement derived from two groups has sources in both). */
	private static final class Entry {
		final Node[] n;
		final int[] srcs;
		final int id;

		Entry(Node[] n, int[] srcs, int id) {
			this.n = n;
			this.srcs = srcs;
			this.id = id;
		}
	}

	private final List<Triple> data;
	private final BiPredicate<Triple, Triple> tie;
	/** The vertex of the subject of each statement of the data, and the sets of vertices that the instances tie, when they are recorded and not made (null: made at once). */
	private final int[] vertexOf;
	final Map<List<Integer>, Edge> edges;
	private final List<Entry> pool = new ArrayList<>();
	@SuppressWarnings("unchecked")
	private final Map<Node, List<Entry>>[] index = new Map[] { new HashMap<>(), new HashMap<>(), new HashMap<>() };
	@SuppressWarnings("unchecked")
	private final List<Entry>[] unknown = new List[] { new ArrayList<>(), new ArrayList<>(), new ArrayList<>() };
	private final Set<List<Node>> seenVirtual = new HashSet<>();
	private int virtual;

	SliceLinkEngine(List<Triple> data, BiPredicate<Triple, Triple> tie, int[] vertexOf) {
		this.data = data;
		this.tie = tie;
		this.vertexOf = vertexOf;
		this.edges = vertexOf == null ? null : new LinkedHashMap<>();
	}

	// ---- the pool of statements, the virtual ones, the ties ----

	private void add(Node[] nodes, int[] srcs) {
		Entry entry = new Entry(nodes, srcs, pool.size());
		pool.add(entry);
		for (int r = 0; r < 3; r++) {
			if (nodes[r] == null) {
				unknown[r].add(entry);
			} else {
				index[r].computeIfAbsent(nodes[r], k -> new ArrayList<>()).add(entry);
			}
		}
	}

	/**
	 * The entries that may match a pattern, in the order of the pool: of the places of the pattern that are known, the one whose list is the shortest (the entries that have the node there, and the ones
	 * that do not know that place); a literal is looked for by its value only when it is all that is known; all the pool when nothing is. Every list has all the entries that match the pattern, so what
	 * the choice changes is how many are looked at ({@link #matches} is the filter), not which ones match; and the entries are always in the order of the pool (an entry that does not know the
	 * place is put where it was added), so the order in which the instances of a rule are visited does not depend on the place that was chosen. The list may be the index itself: the callers read the entries that
	 * it has when they ask (the ones that they add while they read are for the next time).
	 */
	private List<Entry> candidates(Pat atom) {
		if (!shortestCandidates) {
			return firstKnownCandidates(atom);
		}
		int best = -1;
		long cost = Long.MAX_VALUE;
		for (int r : new int[] { 1, 0, 2 }) {
			Node known = atom.pos()[r];
			if (known != null && !known.isLiteral()) {
				List<Entry> found = index[r].get(known);
				long size = (found == null ? 0 : found.size()) + (long) unknown[r].size();
				if (size < cost) {
					cost = size;
					best = r;
				}
			}
		}
		if (best < 0) {
			List<Entry> list = firstKnownCandidates(atom);
			if (list != pool) {
				// a literal known: the entries of the same value too, which the index has under other forms; in the order of the pool
				list.sort(java.util.Comparator.comparingInt(e -> e.id));
			}
			return list;
		}
		List<Entry> found = index[best].getOrDefault(atom.pos()[best], List.of());
		List<Entry> blind = unknown[best];
		if (blind.isEmpty()) {
			return found;
		}
		Map<String, int[]> watching = stats;
		if (watching != null) {
			watching.computeIfAbsent(MERGED, k -> new int[1])[0]++;
		}
		List<Entry> merged = new ArrayList<>(found.size() + blind.size());
		int i = 0;
		int j = 0;
		while (i < found.size() || j < blind.size()) {
			merged.add(j >= blind.size() || i < found.size() && found.get(i).id < blind.get(j).id ? found.get(i++) : blind.get(j++));
		}
		return merged;
	}

	/** What {@link #candidates} was earlier: by the predicate, else the subject, else the object, else all; the entries of the place first, then the ones that do not know it. */
	private List<Entry> firstKnownCandidates(Pat atom) {
		for (int r : new int[] { 1, 0, 2 }) {
			Node known = atom.pos()[r];
			if (known != null) {
				List<Entry> out = new ArrayList<>(index[r].getOrDefault(known, List.of()));
				out.addAll(unknown[r]);
				if (known.isLiteral()) {
					// a literal is indexed by its lexical form: the ones that are the same value may have another
					for (Map.Entry<Node, List<Entry>> e : index[r].entrySet()) {
						if (e.getKey().isLiteral() && !e.getKey().equals(known) && e.getKey().sameValueAs(known)) {
							out.addAll(e.getValue());
						}
					}
				}
				return out;
			}
		}
		return pool;
	}

	private static boolean matches(Pat atom, Entry entry) {
		for (int r = 0; r < 3; r++) {
			Node known = atom.pos()[r];
			if (known != null && entry.n[r] != null && !same(known, entry.n[r])) {
				return false;
			}
		}
		return true;
	}

	/** Matches the rules against the statements of the graph, over and over until nothing new is derived, and records the ties that result. */
	void run(List<Prep> preps, Set<Node> schemaTerms) {
		for (int i = 0; i < data.size(); i++) {
			Triple t = data.get(i);
			add(new Node[] { t.getSubject(), t.getPredicate(), t.getObject() }, new int[] { i });
		}
		// the rules in each environment, over and over until nothing is derived: the statements that their heads give are read by the next time
		List<Prep> connected = new ArrayList<>();
		List<Prep> apart = new ArrayList<>();
		for (Prep prep : preps) {
			if (components(prep.atoms()) > 1) {
				apart.add(prep);
			} else {
				connected.add(prep);
			}
		}
		// recorded ties: the instances of the disjointness of two classes are read one by one when they are not too many, so that the rules that read what they derive (the difference of two
		// nodes) have the sources of the difference, and a bridge can be copied instead of tied; else, and when the ties are made at once, it is one tie of all (see cartesian)
		List<Prep> instanced = new ArrayList<>();
		List<Prep> whole = new ArrayList<>();
		for (Prep prep : apart) {
			// instance by instance whenever the pairs are not too many, whether the ties are recorded or not, so that the statement of difference that an instance has is read by the rules that read it
			(edges != null || instancesAlways ? instanced : whole).add(prep);
		}
		for (int pass = 0;; pass++) {
			if (pass > MAX_PASSES) {
				throw new TooWide("the rules still derive new statements after " + MAX_PASSES + " passes");
			}
			int before = virtual;
			for (Prep prep : connected) {
				matched = 0;
				enumerate(prep, new ArrayList<>(prep.atoms()), new HashMap<>(), new ArrayList<>());
			}
			for (Prep prep : instanced) {
				if (product(prep) <= MAX_PAIRS) {
					matched = 0;
					enumerate(prep, new ArrayList<>(prep.atoms()), new HashMap<>(), new ArrayList<>());
				}
			}
			if (virtual == before) {
				break;
			}
		}
		// the atoms that share nothing read the statements that the others derived too (the instances of a class by an equivalence)
		for (Prep prep : whole) {
			cartesian(prep);
		}
		for (Prep prep : instanced) {
			if (product(prep) > MAX_PAIRS) {
				cartesian(prep);
			}
		}
	}

	/** How many ways there are to match all the atoms of a body that share nothing, one after the other, in the pool as it is. */
	private long product(Prep prep) {
		long product = 1;
		for (Pat atom : prep.atoms()) {
			long count = 0;
			for (Entry e : candidates(atom)) {
				if (matches(atom, e)) {
					count++;
				}
			}
			product = Math.min(product * count, Long.MAX_VALUE / 2);
		}
		return product;
	}

	private int matched;

	/**
	 * An identity that the rules derive between two terms that are used as classes or properties (or are terms of the schema) is a guard that the schema alone does not give (the guards are read in
	 * the schema closed with the identities that are stated): the graph is not cut.
	 *
	 * <p>Unless the guards read it already (for a validation: {@code read} is the facts, the schema closed with the identities of the data) and the data do not use its ends as a
	 * predicate or a class. The rules derive it again as a virtual statement (the virtual statements are not told from the stated ones), but the graph states it, or the schema closed with the
	 * identities that it states gives it (symmetry, transitivity), so a guard that reads it reads it in the cut as in the whole, with everything that the backend derives from it and the schema.
	 * The closed core of a world has the identities that Full makes for the members of its enumerations ({@code _:b owl:sameAs CharlesV}), and every union of such cores was refused for them (the
	 * section 11 of {@code docs/paper/diagnosi-costo-slice.md}). What the closure of the schema does not have is what the data add to a node by the way they use it: a term used as a predicate is a
	 * property, and equality3 reads it as a guard ({@link #withUsage}, which adds the typing after the closure), so an identity of two predicates stays refused whatever the facts say
	 * ({@code SlicedValidationCounterexamplesTest}, C22), and so does one of a class that the data type with. An identity that the union derives and no part has is not in the facts: refused as before.
	 *
	 * @param schemaTerms the nodes that the statements of the schema have as subject or object
	 * @param read the facts that the guards read, or null when the identities that they have are not told from the new ones
	 * @param dropped the identities of the components that were reduced ({@link #reduce}), which the closure of the schema was not given and would have: read as the facts are
	 */
	void refuseDerivedIdentities(Set<Node> schemaTerms, Facts read, Dropped dropped) {
		if (!refuseDerived) {
			return;
		}
		Set<Triple> readIdentities = new HashSet<>();
		if (read != null) {
			readIdentities.addAll(read.byPredicate.getOrDefault(NodeFactory.createURI(DecUtils.OWL_NS + "sameAs"), List.of()));
		}
		Set<Node> used = new HashSet<>();
		for (Entry e : pool) {
			if (e.id < data.size()) {
				Triple t = data.get(e.srcs[0]);
				used.add(t.getPredicate());
				if (t.getPredicate().isURI() && t.getPredicate().getURI().equals(RDF_TYPE)) {
					used.add(t.getObject());
				}
			}
		}
		Set<Node> terms = new HashSet<>(schemaTerms);
		terms.addAll(used);
		for (int i = data.size(); i < pool.size(); i++) {
			Entry e = pool.get(i);
			if (e.n[1] != null && e.n[1].isURI() && e.n[1].getURI().equals(DecUtils.OWL_NS + "sameAs") && !(e.n[0] != null && e.n[0].equals(e.n[2]))) {
				if (e.n[0] != null && e.n[2] != null && !used.contains(e.n[0]) && !used.contains(e.n[2]) && (readIdentities.contains(Triple.create(e.n[0], e.n[1], e.n[2])) || read != null && dropped.has(e.n[0], e.n[2], readIdentities))) {
					continue;
				}
				for (Node end : new Node[] { e.n[0], e.n[2] }) {
					// the terms of the vocabularies are the language of the rules, which the closed cores say things of (the property owl:inverseOf is symmetric): not the ones the data use
					if (end != null && terms.contains(end) && !(end.isURI() && (end.getURI().startsWith(DecUtils.RDF_NS) || end.getURI().startsWith(DecUtils.RDFS_NS) || end.getURI().startsWith(DecUtils.OWL_NS)))) {
						throw new TooWide("the rules derive an identity of " + end + ", a term used as a class or a property");
					}
				}
			}
		}
	}

	/** The number of parts that the atoms of a body fall in when the ones that share a variable are put together. */
	private static int components(List<Pat> atoms) {
		int n = atoms.size();
		int[] component = new int[n];
		Arrays.setAll(component, i -> i);
		for (int i = 0; i < n; i++) {
			for (int j = i + 1; j < n; j++) {
				if (shares(atoms.get(i), atoms.get(j))) {
					component[find(component, i)] = find(component, j);
				}
			}
		}
		Set<Integer> roots = new HashSet<>();
		for (int i = 0; i < n; i++) {
			roots.add(find(component, i));
		}
		return roots.size();
	}

	private static boolean shares(Pat a, Pat b) {
		for (String origin : a.origin()) {
			if (origin != null && Arrays.asList(b.origin()).contains(origin)) {
				return true;
			}
		}
		return false;
	}

	/** Atoms that share nothing, as the two typings of the disjointness of two classes: every statement of one is tied to every statement of the other. */
	private void cartesian(Prep prep) {
		String key = "cartesian" + prep.rule() + prep.atoms().stream().map(Pat::key).toList();
		if (!seenItems.add(key)) {
			return;
		}
		Set<Integer> sources = new LinkedHashSet<>();
		boolean every = true;
		for (Pat atom : prep.atoms()) {
			boolean mine = false;
			boolean typing = atom.pos()[1] != null && atom.pos()[1].isURI() && atom.pos()[1].getURI().equals(RDF_TYPE);
			for (Entry e : candidates(atom)) {
				if (matches(atom, e)) {
					mine = true;
					for (int src : e.srcs) {
						sources.add(src);
					}
					if (tieNodes) {
						// the node that an entry is about has statements of its own in the group of its subject, which may not be the group of the statements that give it the typing (a type by derivation, from a
						// statement of another group): tied too, so that the rules that read what the instances of the two atoms derive (a difference) find all the statements of the nodes
						for (int place = 0; place < 3; place += 2) {
							Node node = e.n[place];
							if (node != null && !node.isLiteral() && (place == 0 || !typing)) {
								int own = ownStatement(node);
								if (own >= 0) {
									sources.add(own);
								}
							}
						}
					}
				}
			}
			every &= mine;
		}
		if (every) {
			tieAll(sources.stream().mapToInt(Integer::intValue).toArray(), prep.rule() + "|disjoint classes", prep.violation());
		}
	}

	/** The first statement of the data that has the node as subject, or -1: the statements of one subject are one group, so one of them stands for all. */
	private int ownStatement(Node node) {
		if (firstOfSubject == null) {
			firstOfSubject = new HashMap<>();
			for (int i = 0; i < data.size(); i++) {
				firstOfSubject.putIfAbsent(Slicing.key(data.get(i).getSubject()), i);
			}
		}
		return firstOfSubject.getOrDefault(Slicing.key(node), -1);
	}

	private Map<Object, Integer> firstOfSubject;

	private final Set<String> seenItems = new HashSet<>();

	/**
	 * Matches the atoms of a body one after the other against the pool, the atom with the most nodes known first; each way to match all of them is an instance of the rule: its statements are
	 * tied, and its head gives a virtual statement. A statement whose node is not known matches any node.
	 */
	private void enumerate(Prep prep, List<Pat> remaining, Map<String, Node> bind, List<Entry> chosen) {
		if (remaining.isEmpty()) {
			complete(prep, bind, chosen);
			return;
		}
		if (++matched > MAX_MATCHES) {
			throw new TooWide("more than " + MAX_MATCHES + " ways to match the body of the rule " + prep.rule());
		}
		int best = 0;
		int bestKnown = -1;
		for (int k = 0; k < remaining.size(); k++) {
			int known = 0;
			Pat atom = remaining.get(k);
			for (int r = 0; r < 3; r++) {
				if (atom.pos()[r] != null || atom.origin()[r] != null && bind.containsKey(atom.origin()[r])) {
					known += r == 1 ? 3 : 2;
				}
			}
			if (known > bestKnown) {
				bestKnown = known;
				best = k;
			}
		}
		Pat atom = remaining.get(best);
		List<Pat> rest = new ArrayList<>(remaining);
		rest.remove(best);
		Node[] now = new Node[3];
		for (int r = 0; r < 3; r++) {
			now[r] = atom.pos()[r] != null ? atom.pos()[r] : atom.origin()[r] != null ? bind.get(atom.origin()[r]) : null;
		}
		Pat effective = new Pat(now, atom.origin());
		List<Entry> list = candidates(effective);
		for (int i = 0, size = list.size(); i < size; i++) {
			Entry e = list.get(i);
			if (!matches(effective, e)) {
				continue;
			}
			Map<String, Node> next = bind;
			boolean copied = false;
			boolean consistent = true;
			for (int r = 0; r < 3 && consistent; r++) {
				String origin = atom.origin()[r];
				if (origin != null && now[r] == null && e.n[r] != null) {
					Node before = next.get(origin);
					if (before == null) {
						if (!copied) {
							next = new HashMap<>(bind);
							copied = true;
						}
						next.put(origin, e.n[r]);
					} else {
						consistent = same(before, e.n[r]);
					}
				}
			}
			if (consistent) {
				chosen.add(e);
				enumerate(prep, rest, next, chosen);
				chosen.remove(chosen.size() - 1);
			}
		}
	}

	private static boolean passes(Prep prep, Map<String, Node> bind) {
		for (Object[] check : prep.checks()) {
			Node arg = (Node) check[1];
			Node node = SliceRules.isVariable(arg) ? bind.getOrDefault(arg.toString(), prep.env().get(arg.toString())) : arg;
			if (node == null) {
				continue;
			}
			boolean ok = switch ((String) check[0]) {
				case "isLiteral" -> node.isLiteral();
				case "notLiteral" -> !node.isLiteral();
				case "isBNode" -> node.isBlank();
				default -> !node.isBlank();
			};
			if (!ok) {
				return false;
			}
		}
		return true;
	}

	private void complete(Prep prep, Map<String, Node> bind, List<Entry> chosen) {
		if (!passes(prep, bind)) {
			return;
		}
		for (Object[] pair : prep.notEqual()) {
			Node a = SliceRules.isVariable((Node) pair[0]) ? bind.getOrDefault(pair[0].toString(), prep.env().get(pair[0].toString())) : (Node) pair[0];
			Node b = SliceRules.isVariable((Node) pair[1]) ? bind.getOrDefault(pair[1].toString(), prep.env().get(pair[1].toString())) : (Node) pair[1];
			if (a != null && b != null && same(a, b)) {
				return;
			}
		}
		int[] sources = sourcesOf(chosen);
		if (sources.length > 1) {
			tieAll(sources, prep.rule() + "|" + kinds(prep), prep.violation());
		}
		for (Pat head : prep.heads()) {
			Node[] instance = new Node[3];
			boolean known = false;
			for (int r = 0; r < 3; r++) {
				Node node = head.pos()[r] != null ? head.pos()[r] : head.origin()[r] != null ? bind.get(head.origin()[r]) : null;
				instance[r] = node;
				known |= node != null;
			}
			boolean novel = known;
			for (Entry e : chosen) {
				boolean sameKnown = true;
				for (int r = 0; r < 3 && sameKnown; r++) {
					sameKnown = instance[r] == null || e.n[r] != null && same(instance[r], e.n[r]);
				}
				if (sameKnown) {
					novel = false;
					break;
				}
			}
			if (novel && seenVirtual.add(Arrays.asList(instance))) {
				if (++virtual > MAX_VIRTUAL) {
					throw new TooWide("more than " + MAX_VIRTUAL + " statements derived by the heads of the rules");
				}
				Map<String, int[]> watching = stats;
				if (watching != null) {
					watching.computeIfAbsent("virtual " + prep.rule() + " " + (instance[1] == null ? "?" : instance[1].getLocalName()), k -> new int[1])[0]++;
				}
				add(instance, sources);
			}
		}
	}

	/** The statements of the data that the statements of an instance come from, each once. */
	private static int[] sourcesOf(List<Entry> chosen) {
		if (chosen.size() == 1) {
			return chosen.get(0).srcs;
		}
		int[] all = new int[8];
		int n = 0;
		for (Entry e : chosen) {
			for (int src : e.srcs) {
				boolean seen = false;
				for (int i = 0; i < n && !seen; i++) {
					seen = all[i] == src;
				}
				if (!seen) {
					if (n == all.length) {
						all = Arrays.copyOf(all, n * 2);
					}
					all[n++] = src;
				}
			}
		}
		return Arrays.copyOf(all, n);
	}

	private final Map<Prep, String> kindOf = new HashMap<>();

	/** What the shared variables of a rule are: a place of a predicate, a class (the object of a typing), a term the environment fixed, an individual. */
	private String kinds(Prep prep) {
		return kindOf.computeIfAbsent(prep, p -> {
			Set<String> kinds = new java.util.TreeSet<>();
			List<Pat> atoms = p.atoms();
			for (int i = 0; i < atoms.size(); i++) {
				for (int j = i + 1; j < atoms.size(); j++) {
					for (int a = 0; a < 3; a++) {
						String origin = atoms.get(i).origin()[a];
						for (int b = 0; origin != null && b < 3; b++) {
							if (origin.equals(atoms.get(j).origin()[b])) {
								kinds.add(kindOfPlace(atoms.get(i), a));
								kinds.add(kindOfPlace(atoms.get(j), b));
							}
						}
					}
				}
			}
			return String.join("+", kinds);
		});
	}

	private static String kindOfPlace(Pat atom, int role) {
		boolean typing = atom.pos()[1] != null && atom.pos()[1].isURI() && atom.pos()[1].getURI().equals(RDF_TYPE);
		return role == 1 ? "predicate" : role == 2 && typing ? "class" : atom.pos()[role] != null ? "schema term" : "individual";
	}

	private static int find(int[] component, int i) {
		int at = i;
		while (component[at] != at) {
			component[at] = component[component[at]];
			at = component[at];
		}
		return at;
	}

	/**
	 * Ties the statements that an instance of a rule needs together: at once, or, when the ties are recorded, as the set of the vertices of their subjects.
	 *
	 * @param sources the statements of the data
	 * @param label what the tie is for (the statistics)
	 * @param root whether the instance gives a violation ({@link Edge#root})
	 */
	private void tieAll(int[] sources, String label, boolean root) {
		List<String> skipping = skip;
		if (skipping != null && skipping.stream().anyMatch(label::contains)) {
			return;
		}
		if (edges != null) {
			int[] vertices = new int[sources.length];
			int n = 0;
			for (int source : sources) {
				int vertex = vertexOf[source];
				boolean seen = false;
				for (int i = 0; i < n && !seen; i++) {
					seen = vertices[i] == vertex;
				}
				if (!seen) {
					vertices[n++] = vertex;
				}
			}
			if (n < 2) {
				return;
			}
			vertices = Arrays.copyOf(vertices, n);
			Arrays.sort(vertices);
			List<Integer> key = Arrays.stream(vertices).boxed().toList();
			Edge known = edges.get(key);
			if (known == null || !known.root() && root) {
				if (known == null && edges.size() >= MAX_EDGES) {
					throw new TooWide("more than " + MAX_EDGES + " sets of nodes that the rules tie");
				}
				edges.put(key, new Edge(vertices, label, root));
			}
			return;
		}
		Set<Integer> distinct = new LinkedHashSet<>();
		for (int source : sources) {
			distinct.add(source);
		}
		Integer first = null;
		int merged = 0;
		for (Integer source : distinct) {
			if (first == null) {
				first = source;
			} else if (tie.test(data.get(first), data.get(source))) {
				merged++;
			}
		}
		Map<String, int[]> watching = stats;
		if (watching != null && merged > 0) {
			watching.computeIfAbsent(label, k -> new int[1])[0] += merged;
		}
	}
}
