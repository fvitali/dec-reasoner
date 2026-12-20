/*
 * SPDX-License-Identifier: MIT
 * StrongComponents.java - the strongly connected components of a directed graph, without recursion.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Tarjan's algorithm with an explicit stack, so a long chain of worlds cannot exhaust the thread stack. {@link Permeation} uses it to visit the
 * worlds in the order of the donors: a world is computed once, when everything it receives is final, unless it is part of a cycle of donors.
 * Stateless: a function of the nodes and the arcs.
 */
final class StrongComponents {
	private StrongComponents() {
	}

	/**
	 * The strongly connected components, ordered so that every component comes before the components it has arcs to (a topological order of
	 * the condensation), and each component in the order of {@code nodes}.
	 *
	 * @param nodes every node, in the order the members of a component and the roots of the search take
	 * @param successors the nodes each node has an arc to; a node with no entry has none
	 * @param <N> the type of a node, with value or identity equality
	 * @return the components, sources first
	 */
	static <N> List<List<N>> of(List<N> nodes, Map<N, List<N>> successors) {
		Map<N, Integer> number = new HashMap<>(nodes.size() * 2);
		List<N> all = new ArrayList<>(nodes.size());
		for (N node : nodes) {
			if (number.putIfAbsent(node, all.size()) == null) {
				all.add(node);
			}
		}
		// a node that is only the successor of another is a node as well, after the others
		for (List<N> out : successors.values()) {
			for (N to : out) {
				if (number.putIfAbsent(to, all.size()) == null) {
					all.add(to);
				}
			}
		}
		return components(all, number, node -> successors.getOrDefault(node, List.of()));
	}

	/**
	 * The same, for the nodes of a list only: an arc to a node that is not in it is ignored, and the arcs are asked for node by node, so a caller
	 * that has them already in lists gives those lists and builds nothing.
	 *
	 * @param nodes every node, in the order the members of a component and the roots of the search take
	 * @param successors the nodes a node has an arc to; the lists are not changed
	 * @param <N> the type of a node, with value or identity equality
	 * @return the components, sources first
	 */
	static <N> List<List<N>> within(List<N> nodes, Function<N, List<N>> successors) {
		Map<N, Integer> number = new HashMap<>(nodes.size() * 2);
		List<N> all = new ArrayList<>(nodes.size());
		for (N node : nodes) {
			if (number.putIfAbsent(node, all.size()) == null) {
				all.add(node);
			}
		}
		return components(all, number, successors);
	}

	private static <N> List<List<N>> components(List<N> all, Map<N, Integer> number, Function<N, List<N>> successors) {
		int count = all.size();
		int[] index = new int[count];
		int[] low = new int[count];
		boolean[] onStack = new boolean[count];
		int[] stack = new int[count];
		int[] path = new int[count];
		int[] next = new int[count];
		// the successors of the node on each level of the path, looked up once
		List<List<N>> outs = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			outs.add(null);
		}
		Arrays.fill(index, -1);
		int visited = 0;
		int stackSize = 0;
		List<List<N>> components = new ArrayList<>();
		for (int start = 0; start < count; start++) {
			if (index[start] >= 0) {
				continue;
			}
			int depth = 0;
			path[0] = start;
			next[0] = 0;
			outs.set(0, successors.apply(all.get(start)));
			index[start] = low[start] = visited++;
			stack[stackSize++] = start;
			onStack[start] = true;
			while (depth >= 0) {
				int node = path[depth];
				List<N> out = outs.get(depth);
				if (next[depth] < out.size()) {
					Integer target = number.get(out.get(next[depth]++));
					if (target == null) {
						continue;
					}
					int to = target;
					if (index[to] < 0) {
						index[to] = low[to] = visited++;
						stack[stackSize++] = to;
						onStack[to] = true;
						depth++;
						path[depth] = to;
						next[depth] = 0;
						outs.set(depth, successors.apply(all.get(to)));
					} else if (onStack[to]) {
						low[node] = Math.min(low[node], index[to]);
					}
					continue;
				}
				if (low[node] == index[node]) {
					int size = 1;
					while (stack[stackSize - size] != node) {
						size++;
					}
					int[] members = Arrays.copyOfRange(stack, stackSize - size, stackSize);
					stackSize -= size;
					for (int member : members) {
						onStack[member] = false;
					}
					Arrays.sort(members);
					List<N> component = new ArrayList<>(size);
					for (int member : members) {
						component.add(all.get(member));
					}
					components.add(component);
				}
				depth--;
				if (depth >= 0) {
					int parent = path[depth];
					low[parent] = Math.min(low[parent], low[node]);
				}
			}
		}
		// a component is complete only after every component it has arcs to: the sources come last
		Collections.reverse(components);
		return components;
	}
}
