/*
 * SPDX-License-Identifier: MIT
 * KeptTree.java - the tree of worlds that an evaluation leaves for the next one, and the copy of it that the next evaluation takes when it would build the same.
 */
package org.w3id.conjectures;

import java.util.IdentityHashMap;
import java.util.Map;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;

/**
 * What an evaluation leaves of its tree of worlds for the next one: the registry that built it (the reader of the citations and the circles
 * found, which depend on the citing statements only), the tree with the data it was built from, and what the tree is a function of besides
 * the citing statements.
 *
 * <p>The tree is a function of the citing statements of the data (a declared type of a world, a statement with a governing predicate, the components of a reification), of
 * the declarations, of the names of the graphs and of the options; when the update left every one of them as it was (a change of content: statements of the worlds that
 * cite nothing) there is nothing to find again, and the evaluation takes the previous tree with the new graphs in the places of the old ones, and without results
 * ({@link #copyFor}). Everything that can differ is checked statement by statement, so the answer is the one a new tree would give.
 *
 * @param registry the registry that built the tree, not changed afterwards
 * @param root the tree, not changed afterwards (the results of the permeation are written in it, and nothing else)
 * @param epistemicUnion the union of the epistemic worlds, or null
 * @param reality the declared default graph the tree was built from
 * @param named the declared named graphs it was built from
 * @param declarations the declarations it was built with
 * @param defaultGraphType the type of the default graph
 * @param useCounterparts the effective {@code dec:useCounterparts}
 * @param counterpartView what the answer says about the counterparts of the tree (whose they are, their types), a function of the tree alone
 */
record KeptTree(WorldRegistry registry, DecWorld root, DecWorld epistemicUnion, Graph reality, Map<Node, Graph> named, Declarations declarations,
		String defaultGraphType, UseCounterparts useCounterparts, Graph counterpartView) {

	/**
	 * The copy of a tree: its root and the union of the epistemic worlds (null when the tree has none).
	 *
	 * @param root the root of the copy, with the donors linked
	 * @param epistemicUnion the union of the epistemic worlds in the copy, or null
	 */
	record Copy(DecWorld root, DecWorld epistemicUnion) {
	}

	/**
	 * The tree copied, when an evaluation with these data would build the same one.
	 *
	 * @param declarations the declarations of the evaluation
	 * @param named the declared named graphs of the evaluation
	 * @param defaultGraphType the type of the default graph of the evaluation
	 * @param useCounterparts the effective {@code dec:useCounterparts} of the evaluation
	 * @param newReality the declared default graph of the evaluation
	 * @return the copy, with the new graphs in the places of the old ones, or null when the tree has to be built
	 */
	Copy copyFor(Declarations declarations, Map<Node, Graph> named, String defaultGraphType, UseCounterparts useCounterparts, Graph newReality) {
		if (!this.defaultGraphType.equals(defaultGraphType) || this.useCounterparts != useCounterparts || !this.declarations.sameAs(declarations)
			|| !this.named.keySet().equals(named.keySet())) {
			return null;
		}
		Citations before = registry.citations;
		Map<Graph, Graph> replaced = new IdentityHashMap<>();
		if (!TreeShapes.same(before, reality, newReality)) {
			return null;
		}
		for (Map.Entry<Node, Graph> graph : named.entrySet()) {
			Graph old = this.named.get(graph.getKey());
			if (old != graph.getValue()) {
				if (!TreeShapes.same(before, old, graph.getValue())) {
					return null;
				}
				replaced.put(old, graph.getValue());
			}
		}
		Map<DecWorld, DecWorld> copies = new IdentityHashMap<>();
		DecWorld newRoot = root.copyTree(replaced, null, newReality, copies);
		DecWorld newUnion = epistemicUnion == null ? null : epistemicUnion.copyTree(replaced, null, epistemicUnion.declared(), copies);
		for (Map.Entry<DecWorld, DecWorld> copy : copies.entrySet()) {
			copy.getValue().copyDonors(copy.getKey(), copies);
		}
		return new Copy(newRoot, newUnion);
	}
}
