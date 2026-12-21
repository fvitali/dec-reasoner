/*
 * SPDX-License-Identifier: MIT
 * WorldLevels.java - the levels of worlds that the controls between worlds compare: the root level and the level of every world that contains other worlds.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import org.w3id.conjectures.WorldControls.Level;

/**
 * The levels of the worlds to compare, one for the root and one for every world below it that contains other worlds; the levels that are not built yet are deferred until they are
 * ({@link NestedQualifications#whenBuilt}). Working part of {@link WorldControls}, split from it to keep each file short. State: the containers whose level was listed; one instance per evaluation.
 */
final class WorldLevels {
	private final DecWorld root;
	private final List<DecWorld> compared;
	private final NestedQualifications nested;
	private final Consumer<DecWorld> whenBuilt;

	/**
	 * Creates the listing of the levels of one evaluation.
	 *
	 * @param root the default graph, whose children are the worlds below the root level
	 * @param compared the worlds of the root level
	 * @param nested where the controls of a level that is not built wait for it
	 * @param whenBuilt the controls of the level of a container that was not built and has just been
	 */
	WorldLevels(DecWorld root, List<DecWorld> compared, NestedQualifications nested, Consumer<DecWorld> whenBuilt) {
		this.root = root;
		this.compared = compared;
		this.nested = nested;
		this.whenBuilt = whenBuilt;
	}

	/** The levels to compare: the root level, then the level of every world below it that contains other worlds. */
	List<Level> all() {
		List<Level> levels = new ArrayList<>();
		levels.add(new Level(null, compared));
		root.children().values().forEach(world -> below(world, levels));
		return levels;
	}

	/** Whether some level was not built when the controls went through: the report waits for the controls of those levels. */
	boolean hasDeferred() {
		return !deferredLevels.isEmpty();
	}

	/**
	 * Forgets that the level of a container was listed, so that {@link #below} lists it again once it is built.
	 *
	 * @param container the container whose level has just been built
	 */
	void forget(DecWorld container) {
		levelled.remove(container);
	}

	/** The containers whose level is made: an occurrence that several containers cite ({@link SharedOccurrences}) has one level, whoever cites it. */
	private final Set<DecWorld> levelled = java.util.Collections.newSetFromMap(new IdentityHashMap<>());

	/** The containers whose level is not built: their controls are made when it is ({@link NestedQualifications#whenBuilt}), and the worlds of the level are not listed. */
	private final List<DecWorld> deferredLevels = new ArrayList<>();

	/**
	 * Lists the level of a container and, for the containers that they hold, the levels below it.
	 *
	 * @param container a world that may contain other worlds
	 * @param levels where the levels are added
	 */
	void below(DecWorld container, List<Level> levels) {
		if (container.lazyLevel() != null) {
			if (levelled.add(container)) {
				deferredLevels.add(container);
				nested.whenBuilt(container, () -> whenBuilt.accept(container));
				List<DecWorld> donors = donorsMade(container);
				if (!donors.isEmpty()) {
					// the worlds that give to the container are made, and what the pairs of them write about the container itself ({@code dec:inconsistentWorld}, up to the reality) is in a graph that may
					// be read before the level is: those pairs are made now, and only those; the rest of the level is made when it is
					List<DecWorld> members = new ArrayList<>();
					members.add(container);
					members.addAll(donors);
					levels.add(new Level(container, members));
				}
			}
			return;
		}
		if (container.children().isEmpty() || !levelled.add(container)) {
			return;
		}
		List<DecWorld> members = new ArrayList<>();
		members.add(container);
		members.addAll(container.children().values());
		levels.add(new Level(container, members));
		container.children().values().forEach(world -> below(world, levels));
	}

	/**
	 * The worlds of a container whose level is not built that give to it already made (an epistemic or a shared one, which the deferred part, made of doxastic, conjectural and verbatim worlds,
	 * never is). The pair of two of them, or of one with the container, or one of them inconsistent, writes about the container itself ({@code dec:inconsistentWorld}) in the graph of its context,
	 * which may have been read by the time the level is built.
	 */
	private static List<DecWorld> donorsMade(DecWorld container) {
		List<DecWorld> donors = null;
		for (DecWorld child : container.builtChildren().values()) {
			if (child.hasType("epistemic") || child.hasType("shared")) {
				if (donors == null) {
					donors = new ArrayList<>();
				}
				donors.add(child);
			}
		}
		return donors == null ? List.of() : donors;
	}
}
