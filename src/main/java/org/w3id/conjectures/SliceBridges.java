/*
 * SPDX-License-Identifier: MIT
 * SliceBridges.java - the nodes that join groups that would be apart, copied into every group that needs them instead of tying the groups.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The groups of a graph when some of its nodes are <i>bridges</i>: a node that the instances of the rules tie to many others that have nothing else to do with one another (the
 * sculpture that a world adds to a reality of paintings, which the disjointness of the two classes ties to every painting; the member of an enumeration, which the rule of the
 * enumeration ties to every instance). Tying them all makes one group of everything; the idea of the user is to <i>copy</i> the bridge into the pieces that need it.
 *
 * <p>The safety argument is the one of {@code docs/paper/progetto-slicing-completo.md} §14.5, and it is checked, not assumed. {@link SliceLinks} gives the instances of the rules as sets of
 * nodes ({@link SliceLinks.Edge}), each with all the statements it derives from, so a statement derived in one group from another's is in the set of the instance that reads it. A set of
 * bridges {@code B} is safe when, with the nodes of {@code B} taken out of every set, the nodes that are left in each set are in one group: so every instance of every rule has all its
 * sources in one group and the copies of {@code B} that the group needs, and the lemma of locality gives the closure and the validation of the whole graph from the pieces. The groups
 * are made so: they are the components of the sets without {@code B} (what is left of a set that is not in one group is tied: the check), and a node of {@code B} is a group by itself
 * (with the other nodes of {@code B} that an instance with no other node ties), copied into every group that has an instance with it. Which nodes are the bridges is a choice, and cannot
 * make the result wrong, only coarse: the nodes of the biggest group with the most instances, one after the other, while the group is bigger than {@value #TARGET_DEFAULT} statements
 * and the copies are no more than {@value #LIMIT_DEFAULT} statements; the ones that do not help are put back.
 *
 * <p>State: none. Used by {@link Slicing}.
 */
final class SliceBridges {
	/** The system property that turns the replication of the bridges on, when the slicing is (true by default). */
	static final String PROPERTY = "dec.opt.slicing.replicate";
	/** The system property with the size of a group (in statements of data) that the bridges are looked for above. */
	static final String TARGET_PROPERTY = "dec.opt.slicing.replicate.target";
	/** The system property with the most statements of data that the bridges copied have, all together. */
	static final String LIMIT_PROPERTY = "dec.opt.slicing.replicate.limit";
	private static final int TARGET_DEFAULT = 150;
	private static final int LIMIT_DEFAULT = 200;
	/** The system property with the fewest instances of the rules that a node must be in to be a bridge (3 by default; a test lowers it to copy bridges in small graphs). */
	static final String INSTANCES_PROPERTY = "dec.opt.slicing.replicate.instances";
	private static final int MIN_INSTANCES = 3;
	private static final int MAX_BRIDGES = 40;
	/** What a test may set to false to see that the check is needed: the instances that have a bridge among their nodes then tie nothing, as a copy of the bridge were enough. */
	static volatile boolean check = !"false".equalsIgnoreCase(System.getProperty("dec.opt.slicing.replicate.check"));
	/** What a test may set to false to see that the copies are needed: the groups that have an instance with a bridge do not get it. */
	static volatile boolean copies = true;
	/** What a test or the bench may watch: for each graph that is grouped, how many bridges were copied and how the biggest group came out (null: nothing watches). */
	static volatile java.util.function.Consumer<String> observer;

	/**
	 * The groups of a graph.
	 *
	 * @param group the group of each vertex: the groups of the nodes that are not bridges, and the groups of the bridges (a bridge alone, or together with the ones that an instance with no
	 *        other node ties)
	 * @param replicated whether each vertex is a bridge
	 * @param copies for each group, the groups of bridges that are copied into it (the keys are the groups that are not bridges)
	 */
	record Partition(int[] group, boolean[] replicated, Map<Integer, Set<Integer>> copies) {
	}

	private SliceBridges() {
	}

	/** Whether the bridges are copied, by the switch (true when unset). */
	static boolean enabled() {
		return !"false".equalsIgnoreCase(System.getProperty(PROPERTY));
	}

	/**
	 * Groups the vertices, copying the bridges if that makes the biggest group smaller.
	 *
	 * @param links the vertices and the sets of vertices that the instances tie
	 * @param statements how many statements of data each vertex is the subject of
	 * @param replicate whether bridges may be copied
	 * @param copyAll whether every instance needs the copies of the bridges that it has (the closure does: it gives all that the rules derive); else only the instances that give a violation
	 *        do (the validation: what the others derive is in the sources of the ones that read it)
	 * @return the groups
	 */
	static Partition partition(SliceLinks.Result links, int[] statements, boolean replicate, boolean copyAll) {
		int n = links.vertices();
		boolean[] bridge = new boolean[n];
		int[] roots = components(links, bridge);
		long biggest = biggest(roots, statements, bridge);
		int target = Integer.getInteger(TARGET_PROPERTY, TARGET_DEFAULT);
		if (replicate && biggest > target) {
			int limit = Integer.getInteger(LIMIT_PROPERTY, LIMIT_DEFAULT);
			List<Integer> chosen = new ArrayList<>();
			int used = 0;
			long now = biggest;
			while (now > target && chosen.size() < MAX_BRIDGES) {
				int hub = hub(links, roots, statements, bridge, now, limit - used);
				if (hub < 0) {
					break;
				}
				bridge[hub] = true;
				chosen.add(hub);
				used += statements[hub];
				roots = components(links, bridge);
				now = biggest(roots, statements, bridge);
			}
			if (now * 2 > biggest) {
				// the bridges did not make the groups much smaller: nothing is copied
				Arrays.fill(bridge, false);
				chosen.clear();
			}
			long bound = Math.max(target, now);
			for (int i = chosen.size() - 1; i >= 0; i--) {
				int hub = chosen.get(i);
				bridge[hub] = false;
				int[] without = components(links, bridge);
				if (biggest(without, statements, bridge) <= bound) {
					roots = without;
				} else {
					bridge[hub] = true;
				}
			}
			roots = components(links, bridge);
		}
		java.util.function.Consumer<String> watching = observer;
		if (watching != null) {
			int count = 0;
			for (boolean b : bridge) {
				count += b ? 1 : 0;
			}
			watching.accept(count + " bridges, the biggest group has " + (count == 0 ? biggest : biggest(roots, statements, bridge)) + " of " + biggest + " statements");
		}
		return build(links, roots, bridge, copyAll);
	}

	/** The vertex of the biggest group that is in the most sets, if it is not too big to copy; -1 if there is none that enough sets have ({@value #MIN_INSTANCES} by default). */
	private static int hub(SliceLinks.Result links, int[] roots, int[] statements, boolean[] bridge, long biggest, int room) {
		int[] size = new int[roots.length];
		for (int v = 0; v < roots.length; v++) {
			if (!bridge[v]) {
				size[roots[v]] += statements[v];
			}
		}
		int giant = -1;
		for (int v = 0; v < roots.length && giant < 0; v++) {
			if (!bridge[v] && size[roots[v]] == biggest) {
				giant = roots[v];
			}
		}
		int[] degree = new int[roots.length];
		for (SliceLinks.Edge edge : links.edges()) {
			for (int v : edge.vertices()) {
				if (!bridge[v] && roots[v] == giant) {
					degree[v]++;
				}
			}
		}
		int best = -1;
		for (int v = 0; v < roots.length; v++) {
			if (!bridge[v] && roots[v] == giant && degree[v] >= Integer.getInteger(INSTANCES_PROPERTY, MIN_INSTANCES) && statements[v] <= room
				&& (best < 0 || degree[v] > degree[best] || degree[v] == degree[best] && statements[v] < statements[best])) {
				best = v;
			}
		}
		return best;
	}

	private static long biggest(int[] roots, int[] statements, boolean[] bridge) {
		long[] size = new long[roots.length];
		long biggest = 0;
		for (int v = 0; v < roots.length; v++) {
			if (!bridge[v]) {
				size[roots[v]] += statements[v];
				biggest = Math.max(biggest, size[roots[v]]);
			}
		}
		return biggest;
	}

	/** The groups of the vertices that are not bridges: what is left of every set, tied (the check; with {@link #check} off, the sets that have a bridge tie nothing). */
	private static int[] components(SliceLinks.Result links, boolean[] bridge) {
		int[] parent = new int[links.vertices()];
		Arrays.setAll(parent, i -> i);
		Map<String, int[]> watching = SliceLinks.stats;
		for (SliceLinks.Edge edge : links.edges()) {
			int first = -1;
			boolean any = false;
			for (int v : edge.vertices()) {
				any |= bridge[v];
			}
			if (any && !check) {
				continue;
			}
			int merged = 0;
			for (int v : edge.vertices()) {
				if (bridge[v]) {
					continue;
				}
				if (first < 0) {
					first = v;
				} else if (union(parent, first, v)) {
					merged++;
				}
			}
			if (watching != null && merged > 0) {
				watching.computeIfAbsent(edge.label(), k -> new int[1])[0] += merged;
			}
		}
		int[] roots = new int[parent.length];
		for (int v = 0; v < roots.length; v++) {
			roots[v] = find(parent, v);
		}
		return roots;
	}

	/** The groups: the ones of {@code roots} and, for the bridges, the groups that the sets with no other node make; and the copies. */
	private static Partition build(SliceLinks.Result links, int[] roots, boolean[] bridge, boolean copyAll) {
		int n = roots.length;
		int[] parent = roots.clone();
		for (int v = 0; v < n; v++) {
			if (bridge[v]) {
				parent[v] = v;
			}
		}
		Map<Integer, Set<Integer>> bridgesOf = new HashMap<>();
		List<SliceLinks.Edge> mixed = new ArrayList<>();
		for (SliceLinks.Edge edge : links.edges()) {
			int first = -1;
			boolean other = false;
			for (int v : edge.vertices()) {
				if (bridge[v]) {
					first = first < 0 ? v : first;
				} else {
					other = true;
				}
			}
			if (first >= 0 && other) {
				mixed.add(edge);
			} else if (first >= 0) {
				for (int v : edge.vertices()) {
					union(parent, first, v);
				}
			}
		}
		// a set with bridges and nodes that are not: its group has the copies of the bridges
		for (SliceLinks.Edge edge : mixed) {
			if (!copies || !edge.root() && !copyAll) {
				continue;
			}
			int group = -1;
			Set<Integer> needed = new TreeSet<>();
			for (int v : edge.vertices()) {
				if (bridge[v]) {
					needed.add(find(parent, v));
				} else if (group < 0) {
					group = roots[v];
				}
			}
			bridgesOf.computeIfAbsent(group, k -> new TreeSet<>()).addAll(needed);
		}
		int[] group = new int[n];
		for (int v = 0; v < n; v++) {
			group[v] = find(parent, v);
		}
		return new Partition(group, bridge, bridgesOf);
	}

	private static int find(int[] parent, int v) {
		int at = v;
		while (parent[at] != at) {
			parent[at] = parent[parent[at]];
			at = parent[at];
		}
		return at;
	}

	private static boolean union(int[] parent, int a, int b) {
		int x = find(parent, a);
		int y = find(parent, b);
		if (x == y) {
			return false;
		}
		parent[x] = y;
		return true;
	}
}
