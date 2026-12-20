/*
 * SPDX-License-Identifier: MIT
 * StrongComponentsTest.java - the components of a directed graph come sources first, and a cycle is one component.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class StrongComponentsTest {
	@Test
	void aChainComesSourceFirst() {
		List<String> nodes = List.of("c", "b", "a");
		List<List<String>> components = StrongComponents.of(nodes, Map.of("a", List.of("b"), "b", List.of("c")));
		assertEquals(List.of(List.of("a"), List.of("b"), List.of("c")), components);
	}

	@Test
	void aCycleIsOneComponentInTheOrderOfTheNodes() {
		List<String> nodes = List.of("x", "s1", "s2", "y");
		Map<String, List<String>> arcs = Map.of("s1", List.of("s2", "y"), "s2", List.of("s1"), "x", List.of("s1"));
		List<List<String>> components = StrongComponents.of(nodes, arcs);
		assertEquals(List.of(List.of("x"), List.of("s1", "s2"), List.of("y")), components);
	}

	@Test
	void aLongChainDoesNotExhaustTheStack() {
		int size = 200_000;
		List<Integer> nodes = new java.util.ArrayList<>();
		Map<Integer, List<Integer>> arcs = new java.util.HashMap<>();
		for (int i = 0; i < size; i++) {
			nodes.add(i);
			if (i + 1 < size) {
				arcs.put(i, List.of(i + 1));
			}
		}
		assertEquals(size, StrongComponents.of(nodes, arcs).size());
	}
}
