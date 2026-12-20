/*
 * SPDX-License-Identifier: MIT
 * NestedQualifications.java - what the controls say about a world inside another one, kept for the graph of the world that contains it.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.RDF_TYPE;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;

/**
 * The qualifications {@code dec:delusionalWorld}, {@code dec:inconsistentWorld} and {@code dec:disagreesWith} of the worlds that are inside
 * another world. By the principle of one level a world inside another one is qualified only with respect to the world
 * that contains it, so what the controls find about it is written in the graph of that world, as its types are ({@code GRAPH <container> { <world> a dec:delusionalWorld }},
 * {@code GRAPH <container> { <a> dec:disagreesWith <b> }} for two worlds of the same container), and the default graph holds only what is about the reality.
 *
 * <p>The controls record here the occurrences, not the names: the name of an occurrence (its graph, or its counterpart) is told apart after them, and
 * {@link #writeIn} gives each occurrence the name it has in the answers. State: the qualifications found so far, by the container they are about;
 * written by {@link WorldControls} and {@link DeclaredDelusions} while an evaluation runs, read afterwards by {@link Counterparts}.
 */
final class NestedQualifications {
	private static final Node DISAGREES_WITH = NodeFactory.createURI(DecUtils.disagreesWith);
	private static final Node CIRCULAR = NodeFactory.createURI(DecUtils.circularWorld);
	private static final Node DELUSIONAL = NodeFactory.createURI(DecUtils.delusionalWorld);
	private static final Node INCONSISTENT = NodeFactory.createURI(DecUtils.inconsistentWorld);

	/** A statement {@code subject dec:disagreesWith object} about two occurrences. */
	private record Disagreement(DecWorld subject, DecWorld object) {
	}

	private final Map<DecWorld, Set<DecWorld>> delusional = new IdentityHashMap<>();
	/** The worlds a container cites that declare themselves delusional: circles of one world ({@link DeclaredDelusions}). */
	private final Map<DecWorld, Set<DecWorld>> circular = new IdentityHashMap<>();
	private final Map<DecWorld, Set<Disagreement>> disagreements = new IdentityHashMap<>();
	/** The worlds inconsistent by themselves: the same in every container that cites them. */
	private final Set<DecWorld> inconsistent = Collections.newSetFromMap(new IdentityHashMap<>());
	/** What the controls do for the level of a container when it is made, for the containers whose level was not made when they went through. */
	private final Map<DecWorld, List<Runnable>> toDo = new java.util.LinkedHashMap<>();
	/** The controls of the levels that were built to tell a name and not to answer for them: they are made when somebody reads what they write ({@link #postpone}). */
	private final Map<DecWorld, Runnable> postponed = new java.util.LinkedHashMap<>();
	private final Object postponedLock = new Object();
	private volatile boolean reportSettles;
	/** The counters of the evaluation that made this object: the controls that wait for a level, made later by the thread that reads it, count there and not nowhere. */
	private final EvaluationStats stats = EvaluationStats.current();

	/** Runs what the controls kept for a level counting in the evaluation they belong to, as the thread of the evaluation does ({@link EvaluationStats#adopt}). */
	private void counting(Runnable control) {
		EvaluationStats before = EvaluationStats.adopt(stats);
		try {
			control.run();
		} finally {
			EvaluationStats.resume(before);
		}
	}

	/**
	 * Tells whether a world is inside another world: the qualifications about it belong to the graph of its container.
	 *
	 * @param world a world
	 * @return false for the reality and for the worlds of its context, true for every other occurrence
	 */
	static boolean isNested(DecWorld world) {
		return world.context() != null && !world.context().isReality();
	}

	/** The containers whose level was built after the controls began, in the order they were (what the controls know of who cites an occurrence grows with them). */
	private final List<DecWorld> builtLevels = new java.util.ArrayList<>();
	/** The same containers, to tell in constant time whether one was built ({@link #whenBuilt}). */
	private final Set<DecWorld> builtSet = Collections.newSetFromMap(new IdentityHashMap<>());

	/**
	 * The containers whose level was built, from the n-th on.
	 *
	 * @param from how many the caller already knows
	 * @return the others, in the order they were built
	 */
	synchronized List<DecWorld> builtLevelsFrom(int from) {
		return new java.util.ArrayList<>(builtLevels.subList(from, builtLevels.size()));
	}

	/**
	 * Keeps what the controls do for the level of a container until the level is made: the level of a conjectural world that is only what the reality cites is made when an answer asks for
	 * its children ({@link LazyLevel}), and the declarations of delusion its worlds hold are read then, in the order they were read in a tree made at once.
	 *
	 * <p>The level may be built between the moment the caller saw it was not and this call (what the caller does on the way can ask a name, which makes every level): nobody would tell
	 * the control then, and {@link #settle} would wait for it for ever. A level that was built is not waited for: the control is made at once.
	 *
	 * @param container a world whose level was not built when the caller looked
	 * @param control what to do when it is built
	 */
	void whenBuilt(DecWorld container, Runnable control) {
		synchronized (this) {
			if (!builtSet.contains(container)) {
				toDo.computeIfAbsent(container, k -> new java.util.ArrayList<>()).add(control);
				return;
			}
		}
		counting(control);
	}

	/**
	 * Does what was kept for a container whose level was just built ({@link #whenBuilt}).
	 *
	 * @param container the world whose level was built
	 */
	void levelBuilt(DecWorld container) {
		List<Runnable> controls;
		synchronized (this) {
			builtLevels.add(container);
			builtSet.add(container);
			controls = toDo.remove(container);
		}
		if (controls != null) {
			controls.forEach(this::counting);
		}
	}

	/**
	 * Keeps the controls of a level that was built to tell the name of a world, which makes every level of the evaluation: what they write is read in the graph of the container
	 * ({@link #writeIn}) and in the report ({@link #settle}), so they are made when one of the two is read, and not for the levels nobody reads.
	 *
	 * @param container the world whose level was built
	 * @param control the controls of its level
	 */
	void postpone(DecWorld container, Runnable control) {
		synchronized (postponed) {
			postponed.put(container, control);
		}
		reportSettles = true;
	}

	/** Makes the controls that {@link #postpone} kept for a container, if there are. */
	private void runPostponed(DecWorld container) {
		Runnable control;
		synchronized (postponed) {
			control = postponed.remove(container);
		}
		if (control != null) {
			synchronized (postponedLock) {
				counting(control);
			}
		}
	}

	/** Whether some level kept something to do and has not been built, or was built and has its controls to make. */
	synchronized boolean hasDeferred() {
		synchronized (postponed) {
			return !toDo.isEmpty() || !postponed.isEmpty();
		}
	}

	/**
	 * Says that the report of the controls is made when somebody reads it, after {@link #settle}, so that what the levels built later add to it is in it ({@link LazyView#settling}); until
	 * the controls do, the declarations of delusion below are read before the report is made.
	 */
	void reportSettlesLevels() {
		reportSettles = true;
	}

	/** @return whether the report of the controls waits for the levels that are not built */
	boolean settlesReport() {
		return reportSettles;
	}

	/** Builds the levels that kept something to do, so that every qualification is recorded (the report of the controls reads them all). */
	void settle() {
		while (hasDeferred()) {
			List<DecWorld> containers;
			synchronized (this) {
				containers = new java.util.ArrayList<>(toDo.keySet());
			}
			containers.forEach(container -> container.children());
			List<DecWorld> made;
			synchronized (postponed) {
				made = new java.util.ArrayList<>(postponed.keySet());
			}
			made.forEach(this::runPostponed);
		}
	}

	/**
	 * Records that a world is delusional with respect to the container that cites it.
	 *
	 * @param container the world that contains it
	 * @param world the delusional world
	 */
	void delusional(DecWorld container, DecWorld world) {
		delusional.computeIfAbsent(container, k -> new LinkedHashSet<>()).add(world);
	}

	/**
	 * Records that a world a container cites declares itself delusional: it is circular in the graph of that container.
	 *
	 * @param container the world that contains it
	 * @param world the world that speaks about itself
	 */
	void circular(DecWorld container, DecWorld world) {
		circular.computeIfAbsent(container, k -> new LinkedHashSet<>()).add(world);
	}

	/**
	 * Records that a world disagrees with another one of the same container, or with the container itself.
	 *
	 * @param container the world the two are in, or the world the object is
	 * @param subject the world that disagrees
	 * @param object the world it disagrees with
	 */
	void disagrees(DecWorld container, DecWorld subject, DecWorld object) {
		disagreements.computeIfAbsent(container, k -> new LinkedHashSet<>()).add(new Disagreement(subject, object));
	}

	/**
	 * Records that a world is inconsistent by itself.
	 *
	 * @param world a world inside another one
	 */
	void inconsistent(DecWorld world) {
		inconsistent.add(world);
	}

	/**
	 * Tells whether a world inside another one was recorded inconsistent by itself or through what gives to it.
	 *
	 * @param world an occurrence
	 * @return true if {@link #inconsistent} recorded it
	 */
	boolean isInconsistent(DecWorld world) {
		return inconsistent.contains(world);
	}

	/**
	 * Makes the controls of the level of a cited world that can make it inconsistent: a world is inconsistent when what gives to it is (an epistemic world of its level that is inconsistent, or two that disagree),
	 * and that is told by the controls of its level, which for a level that is not built are made when it is. The names that the controls ask used to build every level (the index of the counterparts), so
	 * these were made before the qualifications were written; the names are now told without the index when they can be, and the level is built here, for the worlds that have an epistemic world
	 * among the worlds that are made at once (the others have nothing to carry up: the shared worlds are consistent by themselves).
	 *
	 * @param cited a world a container cites
	 */
	private void settleWhatGivesTo(DecWorld cited) {
		runPostponed(cited);
		boolean pending;
		synchronized (this) {
			pending = toDo.containsKey(cited);
		}
		if (pending && cited.builtChildren().values().stream().anyMatch(child -> child.hasType("epistemic"))) {
			cited.children();
		}
	}

	/**
	 * Writes into the graph of a container the qualifications of the worlds it cites.
	 *
	 * @param containers the occurrences of the container (more than one when they are the same counterpart)
	 * @param target the graph of the container
	 * @param names the names an occurrence has in the answers
	 */
	void writeIn(Iterable<DecWorld> containers, Graph target, Function<DecWorld, Iterable<Node>> names) {
		for (DecWorld container : containers) {
			runPostponed(container);
			for (DecWorld world : delusional.getOrDefault(container, Set.of())) {
				names.apply(world).forEach(name -> target.add(Triple.create(name, RDF_TYPE, DELUSIONAL)));
			}
			for (DecWorld world : circular.getOrDefault(container, Set.of())) {
				names.apply(world).forEach(name -> target.add(Triple.create(name, RDF_TYPE, CIRCULAR)));
			}
			for (Disagreement found : disagreements.getOrDefault(container, Set.of())) {
				for (Node subject : names.apply(found.subject())) {
					names.apply(found.object()).forEach(object -> target.add(Triple.create(subject, DISAGREES_WITH, object)));
				}
			}
			for (DecWorld cited : container.children().values()) {
				settleWhatGivesTo(cited);
				if (inconsistent.contains(cited)) {
					names.apply(cited).forEach(name -> target.add(Triple.create(name, RDF_TYPE, INCONSISTENT)));
				}
			}
		}
	}
}
