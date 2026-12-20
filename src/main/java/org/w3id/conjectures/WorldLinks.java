/*
 * SPDX-License-Identifier: MIT
 * WorldLinks.java - who gives to whom among the worlds of a context: the edges of the permeation.
 */
package org.w3id.conjectures;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * The permeation links between the worlds of the tree: the matrix of {@link DecUtils#DecPermeations} read among the worlds of one context, where the context itself plays
 * the reality of its children. A world with several types receives and gives according to the union of the rules of all of them ({@link DecUtils#receives}). A context
 * receives the content of the epistemic and shared children ({@link DecUtils#contextReceives}), a child receives the content of the siblings its types admit, and of the
 * context when one of its types is conjectural ({@link DecUtils#receivesContext}). The shared worlds of the contexts above reach every child that is not verbatim.
 * A shared world is no cognitive world: it receives nothing and, being held ({@link DecWorld#isHeld}), has no children, so no link goes from a shared context
 * to a child. A world gives with all its types, whether the statement that gave it a type is written or received. The links are the edges that {@link Permeation} follows until nothing changes. A circular counterpart is linked to nothing. An occurrence that
 * several contexts share ({@link SharedOccurrences}) receives from the context that made it only (the shared worlds that reach it are the same from every context that cites it), and gives to every
 * context that cites it, when it is a world that a context receives (an epistemic one).
 *
 * <p>State: none, the methods are static. Used by {@link WorldRegistry} and {@link ReceivedCitations} while the tree is built.
 */
final class WorldLinks {
	private WorldLinks() {
	}

	/**
	 * Links every context of the tree below a root, each context once: an occurrence that several contexts share is linked the first time it is reached.
	 *
	 * @param root the default graph occurrence
	 * @param epistemicUnion the union of the epistemic worlds when the default graph is not epistemic, else null
	 * @param deadline the time cap of the request
	 */
	static void link(DecWorld root, DecWorld epistemicUnion, Deadline deadline) {
		link(root, true, epistemicUnion, deadline, Collections.newSetFromMap(new IdentityHashMap<>()), new IdentityHashMap<>());
	}

	private static void link(DecWorld context, boolean isRoot, DecWorld epistemicUnion, Deadline deadline, Set<DecWorld> done, Map<DecWorld, List<DecWorld>> sharedChildren) {
		deadline.check();
		linkLevel(context, isRoot, epistemicUnion, (donor, receiver) -> receiver.addDonor(donor), sharedChildren);
		for (DecWorld child : context.builtChildren().values()) {
			if (!child.isCircular() && done.add(child)) {
				link(child, false, epistemicUnion, deadline, done, sharedChildren);
			}
		}
	}

	/**
	 * Links the occurrences that the building of a level made: what the context gives to them and each of them gives and receives, each once. The occurrences that were made before,
	 * the context among them, are not touched: the new children give nothing to the context (the plain ones are not epistemic) and the old ones receive what they received.
	 *
	 * @param context the world whose level was built
	 * @param made the occurrences the build made below it
	 * @param epistemicUnion the union of the epistemic worlds when the default graph is not epistemic, else null
	 * @param deadline the time cap of the request
	 */
	static void linkBelow(DecWorld context, Set<DecWorld> made, DecWorld epistemicUnion, Deadline deadline) {
		Set<DecWorld> done = Collections.newSetFromMap(new IdentityHashMap<>());
		Map<DecWorld, List<DecWorld>> sharedChildren = new IdentityHashMap<>();
		deadline.check();
		// what the context receives from the children it already had is linked, and in the order a linking from nothing gives: the level only adds children that give it nothing
		linkLevel(context, false, epistemicUnion, (donor, receiver) -> {
			if (made.contains(receiver)) {
				receiver.addDonor(donor);
			}
		}, sharedChildren);
		for (DecWorld child : context.builtChildren().values()) {
			if (!child.isCircular() && made.contains(child) && done.add(child)) {
				linkMade(child, made, epistemicUnion, deadline, done, sharedChildren);
			}
		}
	}

	private static void linkMade(DecWorld context, Set<DecWorld> made, DecWorld epistemicUnion, Deadline deadline, Set<DecWorld> done, Map<DecWorld, List<DecWorld>> sharedChildren) {
		deadline.check();
		linkLevel(context, false, epistemicUnion, (donor, receiver) -> receiver.addDonor(donor), sharedChildren);
		for (DecWorld child : context.builtChildren().values()) {
			if (!child.isCircular() && made.contains(child) && done.add(child)) {
				linkMade(child, made, epistemicUnion, deadline, done, sharedChildren);
			}
		}
	}

	/**
	 * The links of one context: what it receives from its children, and what each child receives from the context and from its siblings.
	 *
	 * @param context the context
	 * @param isRoot whether it is the default graph
	 * @param epistemicUnion the union of the epistemic worlds when the default graph is not epistemic, else null
	 * @param edge takes a donor and a receiver
	 */
	static void linkLevel(DecWorld context, boolean isRoot, DecWorld epistemicUnion, BiConsumer<DecWorld, DecWorld> edge) {
		linkLevel(context, isRoot, epistemicUnion, edge, new IdentityHashMap<>());
	}

	/**
	 * The links of one context, as {@link #linkLevel(DecWorld, boolean, DecWorld, BiConsumer)}, for many contexts of a tree that does not change meanwhile: what the shared children of a world are is read
	 * once for the world and not for each of the contexts below it.
	 *
	 * @param sharedChildren the shared children that are not circular of each world already asked about, filled as the worlds are asked about; only valid while the tree does not change
	 */
	static void linkLevel(DecWorld context, boolean isRoot, DecWorld epistemicUnion, BiConsumer<DecWorld, DecWorld> edge, Map<DecWorld, List<DecWorld>> sharedChildren) {
		// a circular counterpart takes no part in the permeation: it receives nothing and gives nothing
		List<DecWorld> children = new java.util.ArrayList<>(context.builtChildren().size());
		for (DecWorld child : context.builtChildren().values()) {
			if (!child.isCircular()) {
				children.add(child);
			}
		}
		// for the default graph that is not epistemic, the worlds that receive "the reality" receive the union of the
		// epistemic worlds, and the default graph receives like a world of its own type
		boolean separateReality = isRoot && epistemicUnion != null;
		DecWorld realityOfChildren = separateReality ? epistemicUnion : context;
		// what no child depends on, found once for the level and not for every child (a context with hundreds of worlds is a level whose worlds all see the same): the
		// shared worlds of the contexts above, in the order the loop over the contexts and their children gives them, and the siblings that can give to a sibling at all
		List<DecWorld> sharedAbove = null;
		for (DecWorld above = context.context(); above != null; above = above.context()) {
			List<DecWorld> here = sharedChildren.get(above);
			if (here == null) {
				here = new java.util.ArrayList<>();
				for (DecWorld shared : above.builtChildren().values()) {
					if (!shared.isCircular() && DecUtils.isShared(shared.types())) {
						here.add(shared);
					}
				}
				sharedChildren.put(above, here);
			}
			if (!here.isEmpty()) {
				if (sharedAbove == null) {
					sharedAbove = new java.util.ArrayList<>();
				}
				sharedAbove.addAll(here);
			}
		}
		List<DecWorld> donors = new java.util.ArrayList<>();
		for (DecWorld other : children) {
			if (DecUtils.canGive(other.types())) {
				donors.add(other);
			}
		}
		for (DecWorld child : children) {
			if (child.isInterned() && child.context() != context) {
				// an occurrence that several contexts share receives what its first context gives it: the others give it the same (the shared worlds that reach it are part of
				// its identity, see SharedOccurrences#batch), and counting them again would make it receive twice what each path gives; but it gives to every context that cites it
				if (DecUtils.contextReceives(child.types())) {
					edge.accept(child, context);
				}
				continue;
			}
			if (separateReality) {
				if (child.types().contains("epistemic")) {
					edge.accept(child, epistemicUnion);
				}
				if (DecUtils.receives(context.types(), child.types())) {
					edge.accept(child, context);
				}
			} else if (DecUtils.contextReceives(child.types())) {
				edge.accept(child, context);
			}
			if (DecUtils.receivesContext(child.types())) {
				edge.accept(realityOfChildren, child);
			}
			if (sharedAbove != null && DecUtils.receives(child.types(), DecUtils.SHARED_TYPE)) {
				// the shared worlds of the contexts above are valid in every world below them: they are only a compact way to write what every world holds
				for (DecWorld shared : sharedAbove) {
					if (shared != child && shared != context) {
						edge.accept(shared, child);
					}
				}
			}
			for (DecWorld other : donors) {
				if (other != child && DecUtils.receives(child.types(), other.types())) {
					edge.accept(other, child);
				}
			}
		}
	}
}
