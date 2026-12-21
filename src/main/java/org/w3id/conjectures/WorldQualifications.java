/*
 * SPDX-License-Identifier: MIT
 * WorldQualifications.java - the qualifications and the diagnoses that the controls between worlds write: disagreement, delusion, inconsistency.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.RDF_TYPE;

import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;

import org.w3id.conjectures.WorldControls.Level;

/**
 * What {@link WorldControls} writes when a control finds something: the qualifications {@code dec:disagreesWith}, {@code dec:delusionalWorld} and {@code dec:inconsistentWorld} in the output
 * (or in the graph of the container, for a world inside another one) and the diagnoses in the report, and the worlds that an inconsistency is carried up to. Working part of
 * {@link WorldControls}, split from it to keep each file short. State: the containers of the occurrences that several containers cite, read when first needed; one instance per evaluation.
 */
final class WorldQualifications {
	private static final Node DISAGREES_WITH = NodeFactory.createURI(DecUtils.disagreesWith);
	private static final Node DELUSIONAL = NodeFactory.createURI(DecUtils.delusionalWorld);
	/** Qualification of a world whose own content is incoherent (decision of 2026-11-26, "SHACL shapes and OWL fragments inside the worlds"). */
	private static final Node INCONSISTENT = NodeFactory.createURI(DecUtils.inconsistentWorld);

	private final DecWorld reality;
	private final DecWorld root;
	private final Graph out;
	private final ValidationReport report;
	private final NestedQualifications nested;
	private final Function<DecWorld, Collection<Node>> namesOf;
	/** Counts what the controls have written: every diagnosis, settlement and inconsistency. */
	private final Runnable written;
	/** The containers of each occurrence that several containers share ({@link #containersOf}), read when first needed. */
	private Map<DecWorld, Set<DecWorld>> containersOfShared;

	/**
	 * Creates the writer of one evaluation.
	 *
	 * @param reality the evaluated reality
	 * @param root the default graph
	 * @param out where the qualifications of the root level are written
	 * @param report the report that the diagnoses go to
	 * @param nested receives the qualifications of the worlds inside other worlds
	 * @param namesOf the names the answers give a world, for the qualifications and the report
	 * @param written called for every diagnosis, settlement and inconsistency written
	 */
	WorldQualifications(DecWorld reality, DecWorld root, Graph out, ValidationReport report, NestedQualifications nested, Function<DecWorld, Collection<Node>> namesOf, Runnable written) {
		this.reality = reality;
		this.root = root;
		this.out = out;
		this.report = report;
		this.nested = nested;
		this.namesOf = namesOf;
		this.written = written;
	}

	/**
	 * Writes that a world is inconsistent by itself, whatever it disagrees with: {@code :g a dec:inconsistentWorld}
	 * (the reality is {@code dec:reality}, which appears here as a subject; a world inside another one is qualified in the graph of its container). It is independent of the disagreement and of the delusion, and lives with them. The inconsistency of a world that gives
	 * to its context goes up to the context, and so on while the chain gives: an inconsistent epistemic world is a reason for the reality to be.
	 *
	 * @param world the world
	 */
	void inconsistent(DecWorld world) {
		written.run();
		carryInconsistency(world);
	}

	/**
	 * Marks a world inconsistent and carries it up to every world it gives to, as the containers that are made now have it: what {@link #inconsistent} does, without counting a new diagnosis.
	 *
	 * @param world the world
	 */
	void carryInconsistency(DecWorld world) {
		Set<DecWorld> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		java.util.ArrayDeque<DecWorld> work = new java.util.ArrayDeque<>();
		work.add(world);
		while (!work.isEmpty()) {
			DecWorld now = work.poll();
			if (!seen.add(now)) {
				continue;
			}
			if (NestedQualifications.isNested(now)) {
				nested.inconsistent(now);
			} else {
				now.origins().forEach(name -> out.add(Triple.create(name, RDF_TYPE, INCONSISTENT)));
			}
			work.addAll(givesTo(now));
		}
	}

	/**
	 * The worlds a world gives to: the context that receives it (the reality for a world of the root level), none if it gives to none. An occurrence that several containers cite ({@link SharedOccurrences})
	 * gives to each of them that receives it, as the occurrence of each container does.
	 */
	private List<DecWorld> givesTo(DecWorld world) {
		if (world.isReality()) {
			return List.of();
		}
		if (world.isInterned()) {
			List<DecWorld> up = new ArrayList<>();
			for (DecWorld container : containersOf(world)) {
				if (container.donors().contains(world)) {
					up.add(container);
				}
			}
			return up;
		}
		DecWorld context = world.context() == root ? reality : world.context();
		return context.donors().contains(world) ? List.of(context) : List.of();
	}

	/** How many of the levels built after the controls began are in {@link #containersOfShared}. */
	private int containersNoted;

	/**
	 * The containers that cite an occurrence that several containers share, in the order of the tree. The tree is read once, when the first is asked, without building the levels that are not (the
	 * worlds that give to a container are made with it, so they are known); the levels that are built afterwards add theirs (the controls of a level that is not built do not wait for the
	 * others to be, and what they ask of the containers is the same).
	 */
	Set<DecWorld> containersOf(DecWorld shared) {
		synchronized (containersOfLock) {
			if (containersOfShared == null) {
				containersOfShared = new IdentityHashMap<>();
				containersNoted = nested.builtLevelsFrom(0).size();
				for (DecWorld container : root.descendants()) {
					noteContainers(container, null);
				}
			}
			List<DecWorld> built = nested.builtLevelsFrom(containersNoted);
			for (DecWorld container : built) {
				noteContainers(container, java.util.Collections.newSetFromMap(new IdentityHashMap<>()));
			}
			containersNoted += built.size();
			return containersOfShared.getOrDefault(shared, Set.of());
		}
	}

	/** Records the shared occurrences that a container cites and, when {@code seen} is not null, those cited by the occurrences below it, made so far. */
	private void noteContainers(DecWorld container, Set<DecWorld> seen) {
		if (seen != null && !seen.add(container)) {
			return;
		}
		for (DecWorld child : new ArrayList<>(container.builtChildren().values())) {
			if (child.isInterned()) {
				containersOfShared.computeIfAbsent(child, k -> new LinkedHashSet<>()).add(container);
			}
			if (seen != null && !child.builtChildren().isEmpty()) {
				noteContainers(child, seen);
			}
		}
	}

	private final Object containersOfLock = new Object();

	/** Writes the diagnosis of a pair into the report, in the direction the qualification has: about the world that disagrees with the context, or both ways. */
	void diagnose(Level level, DecWorld a, DecWorld b, Node component, String message, Node focus, Node path, boolean inverse) {
		written.run();
		DecWorld context = level.container() == null ? reality : level.container();
		for (Node na : namesOf.apply(a)) {
			for (Node nb : namesOf.apply(b)) {
				if (a == context) {
					report.add(new ValidationReport.Diagnosis(nb, na, component, message, focus, path, inverse));
				} else if (b == context) {
					report.add(new ValidationReport.Diagnosis(na, nb, component, message, focus, path, inverse));
				} else if (bothGive(context, a, b)) {
					// the union of the two is in the context: the diagnosis is about the context
					for (Node nc : namesOf.apply(context)) {
						report.add(new ValidationReport.Diagnosis(nc, na, component, message, focus, path, inverse));
						report.add(new ValidationReport.Diagnosis(nc, nb, component, message, focus, path, inverse));
					}
				} else {
					report.add(new ValidationReport.Diagnosis(na, nb, component, message, focus, path, inverse));
					report.add(new ValidationReport.Diagnosis(nb, na, component, message, focus, path, inverse));
				}
			}
		}
	}

	/** Whether two worlds both give to the context, so that their union is in it. */
	private static boolean bothGive(DecWorld context, DecWorld a, DecWorld b) {
		return context.donors().contains(a) && context.donors().contains(b);
	}

	/**
	 * Writes what a disagreement means. With the context, only the other world disagrees with it and is delusional (a verbatim one is not, and
	 * an epistemic one that is makes the context inconsistent, as it cannot be); two worlds that both give to the context make it inconsistent;
	 * else the two disagree with each other.
	 */
	void settle(Level level, DecWorld a, DecWorld b) {
		written.run();
		DecWorld context = level.container() == null ? reality : level.container();
		boolean inside = level.container() != null;
		if (a == context || b == context) {
			DecWorld other = a == context ? b : a;
			if (inside) {
				nested.disagrees(context, other, context);
				if (!WorldControls.isVerbatim(other)) {
					nested.delusional(context, other);
				}
			} else {
				for (Node name : other.origins()) {
					context.origins().forEach(c -> out.add(Triple.create(name, DISAGREES_WITH, c)));
					if (!WorldControls.isVerbatim(other)) {
						out.add(Triple.create(name, RDF_TYPE, DELUSIONAL));
					}
				}
			}
			if (other.hasType("epistemic") || other.hasType("shared")) {
				inconsistent(context);
			}
		} else if (bothGive(context, a, b)) {
			inconsistent(context);
		} else if (inside) {
			nested.disagrees(context, a, b);
			nested.disagrees(context, b, a);
		} else {
			for (Node na : a.origins()) {
				for (Node nb : b.origins()) {
					out.add(Triple.create(na, DISAGREES_WITH, nb));
					out.add(Triple.create(nb, DISAGREES_WITH, na));
				}
			}
		}
	}
}
