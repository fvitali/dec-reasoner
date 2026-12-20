/*
 * SPDX-License-Identifier: MIT
 * ShaclRun.java - the SHACL validation of the worlds of one evaluation: each world by itself and each pair of worlds.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.compose.Union;
import org.apache.jena.shacl.Shapes;
import org.apache.jena.shacl.validation.ReportEntry;

/**
 * What the SHACL validation says about the worlds of one evaluation, for {@link WorldControls}. The shapes of a world are the ones it
 * has or receives ({@link WorldFragments#shapesOf}), plus the global ones for the reality. {@link #alone} validates the closure of a world
 * against its shapes. {@link #introduced} validates the union of two worlds against the shapes of both, and gives the results that neither
 * world has by itself: the contradictions among them are the disagreement of the two (a missing value of the open world is in the report and no disagreement, {@link Validation#hasContradiction}), and a world that is inconsistent by itself is not for that in
 * disagreement with the others. {@link #reportAlone} puts the results of a world by itself into the report.
 *
 * <p><b>What a world holds by itself</b>: a world that receives its context (a conjectural one) is validated by itself on what it holds of its own, without what it receives from its context
 * (the forms it receives apply to it all the same), so that it is not inconsistent for the reality it receives; and in the pair it makes with the context what it has by itself is that too, so that the
 * results that the union has and it does not are those it brings about with the context: a conjectural world whose own content, with the reality, violates a shape that the reality alone does not violate
 * is in disagreement with the reality, and so is delusional. For a world that does not receive its context what it holds by itself is its closure, as it always was.
 *
 * <p>State: the shapes and the results of each world, computed when first asked for, and the problems with the shapes written in the data;
 * one instance per evaluation, made by {@link Validation#start} and finished by {@link #finish}. Not shared between threads.
 */
final class ShaclRun {
	private final Validation validation;
	private final DecWorld reality;
	private final WorldFragments fragments;
	private final ValidationReport report;
	private final Set<String> problems = new LinkedHashSet<>();
	private final Map<DecWorld, Shapes> shapes = new HashMap<>();
	private final Map<DecWorld, List<ReportEntry>> alone = new HashMap<>();
	private final Set<DecWorld> reported = new HashSet<>();
	/** Whether what was validated is shared among the worlds with the same content ({@code -Ddec.controlShortcuts=false} turns it off). */
	private final boolean shortcuts = !"false".equals(System.getProperty(OwlControl.PROPERTY));
	/** What a world holds by itself: its own content when it receives its context, else its closure ({@link WorldControls}). */
	private final Function<DecWorld, Graph> content;
	private final ContentKey.Keys keys = new ContentKey.Keys();
	/** The shapes, the results by itself and the results of a union, by the content of the closures and by whether the global shapes hold (the reality is in it). */
	private final Map<List<Object>, Shapes> shapesOfContent = new HashMap<>();
	private final Map<List<Object>, List<ReportEntry>> aloneOfContent = new HashMap<>();
	/** The results of the closure of a world that receives its context: what the others take away from the union of a pair with it. */
	private final Map<DecWorld, List<ReportEntry>> ofClosure = new HashMap<>();
	private final Map<List<Object>, List<ReportEntry>> unionOfContent = new HashMap<>();

	/** The cut of the validation of the pairs of a level ({@link WorldIndex}), or null: the worlds it covers share one set of shapes and are validated on the touched nodes. */
	private WorldIndex.Slicing slicing;
	private Shapes uniformShapes;
	private final Map<ContentKey, Shapes> uniformOfContent = new HashMap<>();
	private boolean uniformKnown;
	private final Map<DecWorld, Shapes> shapesWithContext = new HashMap<>();

	ShaclRun(Validation validation, DecWorld reality, WorldFragments fragments, ValidationReport report, Function<DecWorld, Graph> content) {
		this.content = content;
		this.validation = validation;
		this.reality = reality;
		this.fragments = fragments;
		this.report = report;
	}

	/**
	 * Sets or takes away the cut of the validation of the pairs ({@link WorldIndex.Slicing}).
	 *
	 * @param cut the cut, or null for the validation on the whole closures
	 */
	void slice(WorldIndex.Slicing cut) {
		if (cut != this.slicing) {
			// the shapes that every world of a level has are those of the shared worlds that reach its context: each level has its own (the levels below the root)
			uniformKnown = false;
			uniformShapes = null;
		}
		this.slicing = cut;
	}

	/** The shapes that every world covered by the cut has: those of the shared worlds that reach them, read once. */
	private Shapes uniform() {
		if (!uniformKnown) {
			Graph graph = slicing.shapes();
			// one set of shapes for the levels whose shared worlds hold the same shapes (the results by content are told apart by it)
			uniformShapes = graph == null ? validation.shapesWith(null, false, problems)
				: uniformOfContent.computeIfAbsent(keys.of(graph), k -> validation.shapesWith(graph, false, problems));
			uniformKnown = true;
		}
		return uniformShapes;
	}

	/** The shapes that hold for a world: those of its closure, and the global ones when it is the reality. */
	private Shapes shapesOf(DecWorld world) {
		if (slicing != null && slicing.bare(world)) {
			// a circular counterpart has no shapes of its own: in a pair with a world that has them the shapes are that world's, and with one that has none there are none (rule C3)
			return null;
		}
		if (slicing != null && slicing.uniform(world)) {
			return uniform();
		}
		if (!shapes.containsKey(world)) {
			Graph own = fragments.shapesOf(world);
			if (shortcuts && own != null) {
				shapes.put(world, shapesOfContent.computeIfAbsent(List.of(keys.of(own), world == reality), k -> validation.shapesWith(own, world == reality, problems)));
			} else {
				shapes.put(world, validation.shapesWith(own, world == reality, problems));
			}
		}
		return shapes.get(world);
	}

	/** The shapes of the union of two worlds: those of both, which are those of one when the other has none. */
	private Shapes shapesOf(DecWorld a, DecWorld b) {
		if (slicing != null && slicing.sliceable(a, b)) {
			if (slicing.bare(a) && slicing.bare(b)) {
				// two circular counterparts have no shapes of their own: the pair has none, as the shapes of a pair are those of its two worlds
				return null;
			}
			DecWorld other = slicing.uniform(a) ? b : a;
			if (slicing.uniform(a) && slicing.uniform(b)) {
				return uniform();
			}
			// the context and a world with the shapes of all the others: the shapes of the context with those of the shared worlds, which are in its closure, the global ones too
			return shapesWithContext.computeIfAbsent(other, o -> {
				Graph ga = fragments.shapesOf(other);
				Graph gb = slicing.shapes();
				Graph both = ga == null ? gb : gb == null ? ga : new Union(ga, gb);
				return validation.shapesWith(both, slicing.context() == reality, problems);
			});
		}
		Shapes sa = shapesOf(a);
		Shapes sb = shapesOf(b);
		if (sa == null || sb == null || sa == sb) {
			return sa == null ? sb : sa;
		}
		Graph ga = fragments.shapesOf(a);
		Graph gb = fragments.shapesOf(b);
		Graph both = ga == null ? gb : gb == null ? ga : new Union(ga, gb);
		return validation.shapesWith(both, a == reality || b == reality, problems);
	}

	/**
	 * The results of validating a world by itself, with the shapes it has or receives, on what it holds of its own.
	 *
	 * @param world a world, evaluated
	 * @return the results, none when no shape holds for the world
	 */
	List<ReportEntry> alone(DecWorld world) {
		return alone.computeIfAbsent(world, w -> validated(w, content.apply(w)));
	}

	/** The results of validating the closure of a world: those of {@link #alone} unless the world receives its context. */
	private List<ReportEntry> ofClosure(DecWorld world) {
		return content.apply(world) == world.controlled() ? alone(world) : ofClosure.computeIfAbsent(world, w -> validated(w, w.controlled()));
	}

	private List<ReportEntry> validated(DecWorld world, Graph data) {
		Shapes own = shapesOf(world);
		if (own == null) {
			return List.of();
		}
		if (world == reality && data.size() >= PERSISTED_MINIMUM) {
			return persisted(world, data, own);
		}
		if (slicing != null && slicing.uniform(world)) {
			// the same shapes for all: the content is what the result depends on
			return shortcuts ? aloneOfContent.computeIfAbsent(List.of(keys.of(data), "uniform", own, world == reality), k -> Validation.validate(own, data)) : Validation.validate(own, data);
		}
		return shortcuts ? aloneOfContent.computeIfAbsent(List.of(keys.of(data), keys.of(world.controlled()), world == reality), k -> Validation.validate(own, data)) : Validation.validate(own, data);
	}

	/** The graphs of this size or more are validated once for all the evaluations that read the same graphs ({@link #persisted}). */
	private static final int PERSISTED_MINIMUM = 5000;

	/** What the validation of a large graph said, kept while the graph lives: the graph is the key (by identity: nobody writes it any more), and the shapes it was validated against are told apart by identity too. */
	private record Persisted(java.lang.ref.WeakReference<Graph> shapes, Graph global, List<ReportEntry> results) {
	}

	private static final Map<Graph, Persisted> PERSISTED = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

	/**
	 * The results of the reality by itself, from the evaluation before when the same graph was validated against the same shapes: a function of the two graphs, which are never written after the world is
	 * computed (the persistence between evaluations; the reality of an evaluation with nothing changed is the same graph).
	 */
	private List<ReportEntry> persisted(DecWorld world, Graph data, Shapes own) {
		Graph source = fragments.shapesOf(world);
		Graph global = validation.globalShapes();
		Persisted known = PERSISTED.get(data);
		if (known != null && known.shapes().get() == source && known.global() == global) {
			EvaluationStats.current().addCounter(EvaluationStats.Counter.INDEX_PERSISTED, 1);
			return known.results();
		}
		List<ReportEntry> results = Validation.validate(own, data);
		PERSISTED.put(data, new Persisted(new java.lang.ref.WeakReference<>(source), global, results));
		return results;
	}

	/**
	 * The results that the union of two worlds has and neither of them has by itself: what the two bring about together. The union is of the two closures, and what neither has by itself is, for
	 * a world, what its closure has, except for a world that receives the context in a pair with it: what it holds of its own ({@link #alone}), so that what it brings about with the context
	 * is what the pair has. Two siblings are compared as ever, on the results of the union of their closures that neither closure has, and, when one of them receives the context, also on the results of the union of what each holds of its own that neither has by itself.
	 *
	 * @param a one world, evaluated
	 * @param b the other world, evaluated
	 * @param context the context of the level the two are compared in
	 * @return the results, none when no shape holds for the pair
	 */
	List<ReportEntry> introduced(DecWorld a, DecWorld b, DecWorld context) {
		if (slicing != null && slicing.sliceable(a, b)) {
			return introducedSliced(a, b, context);
		}
		Shapes both = shapesOf(a, b);
		if (both == null) {
			return List.of();
		}
		boolean withContext = a == context || b == context;
		List<ReportEntry> byClosures;
		if (!shortcuts) {
			byClosures = introducedBy(both, a, b, context);
		} else {
			List<Object> key = List.of(new ContentKey.Pair(keys.of(a.controlled()), keys.of(b.controlled())), new ContentKey.Pair(keys.of(content.apply(a)), keys.of(content.apply(b))),
				a == reality || b == reality, withContext);
			byClosures = unionOfContent.computeIfAbsent(key, k -> introducedBy(both, a, b, context));
		}
		if (withContext || content.apply(a) == a.controlled() && content.apply(b) == b.controlled()) {
			return byClosures;
		}
		// two siblings of which one receives the context: what each holds of its own can clash with the other even when the closures already violate what the context says
		List<ReportEntry> byOwn = shortcuts ? unionOfContent.computeIfAbsent(List.of("own", new ContentKey.Pair(keys.of(content.apply(a)), keys.of(content.apply(b))),
			new ContentKey.Pair(keys.of(a.controlled()), keys.of(b.controlled())), a == reality || b == reality), k -> introducedByOwn(both, a, b)) : introducedByOwn(both, a, b);
		if (byOwn.isEmpty()) {
			return byClosures;
		}
		List<ReportEntry> all = new ArrayList<>(byClosures);
		all.addAll(byOwn);
		return all;
	}

	/**
	 * The same results, found on the nodes that the two worlds touch ({@link WorldIndex.Slicing}): at the other nodes each closure holds what the context holds there, so the results of the union are
	 * results of the closure of one of them, which the comparison leaves out. The statements of the closures at the touched nodes, with the predicates the shapes read, are all the validation needs.
	 */
	private List<ReportEntry> introducedSliced(DecWorld a, DecWorld b, DecWorld context) {
		Shapes both = shapesOf(a, b);
		if (both == null) {
			return List.of();
		}
		EvaluationStats.current().addCounter(EvaluationStats.Counter.INDEX_SHACL_SLICED, 1);
		boolean withContext = a == context || b == context;
		Set<Node> touched = new HashSet<>(slicing.touched(a));
		touched.addAll(slicing.touched(b));
		Graph sa = slicing.slice(a.controlled(), touched);
		Graph sb = slicing.slice(b.controlled(), touched);
		Set<String> known = new HashSet<>();
		knownOf(a, sa, withContext, context).forEach(entry -> known.add(ValidationReport.key(entry)));
		knownOf(b, sb, withContext, context).forEach(entry -> known.add(ValidationReport.key(entry)));
		List<ReportEntry> byClosures = Validation.validate(both, new Union(sa, sb)).stream().filter(entry -> !known.contains(ValidationReport.key(entry))).toList();
		if (withContext || content.apply(a) == a.controlled() && content.apply(b) == b.controlled()) {
			return byClosures;
		}
		List<ReportEntry> byOwn = shortcuts ? unionOfContent.computeIfAbsent(List.of("own-sliced", new ContentKey.Pair(keys.of(content.apply(a)), keys.of(content.apply(b)))),
			k -> introducedByOwn(both, a, b)) : introducedByOwn(both, a, b);
		if (byOwn.isEmpty()) {
			return byClosures;
		}
		List<ReportEntry> all = new ArrayList<>(byClosures);
		all.addAll(byOwn);
		return all;
	}

	/** What {@link #introducedBy} takes away for a world, on the cut: its results by itself, or those of its closure. */
	private List<ReportEntry> knownOf(DecWorld world, Graph slice, boolean withContext, DecWorld context) {
		if (world == context) {
			return ofClosure(world);
		}
		if (withContext || content.apply(world) == world.controlled()) {
			return alone(world);
		}
		Shapes own = shapesOf(world);
		return own == null ? List.of() : Validation.validate(own, slice);
	}

	/** The results of the union of what two worlds hold of their own that neither has by itself. */
	private List<ReportEntry> introducedByOwn(Shapes both, DecWorld a, DecWorld b) {
		Set<String> known = new HashSet<>();
		alone(a).forEach(entry -> known.add(ValidationReport.key(entry)));
		alone(b).forEach(entry -> known.add(ValidationReport.key(entry)));
		return Validation.validate(both, new Union(content.apply(a), content.apply(b))).stream().filter(entry -> !known.contains(ValidationReport.key(entry))).toList();
	}

	/** The results of the union with the shapes of both that neither world has by itself. */
	private List<ReportEntry> introducedBy(Shapes both, DecWorld a, DecWorld b, DecWorld context) {
		boolean withContext = a == context || b == context;
		Set<String> known = new HashSet<>();
		(withContext && a != context ? alone(a) : ofClosure(a)).forEach(entry -> known.add(ValidationReport.key(entry)));
		(withContext && b != context ? alone(b) : ofClosure(b)).forEach(entry -> known.add(ValidationReport.key(entry)));
		return Validation.validate(both, new Union(a.controlled(), b.controlled())).stream().filter(entry -> !known.contains(ValidationReport.key(entry))).toList();
	}

	/**
	 * Puts the results of a world by itself into the report, once.
	 *
	 * @param world a world, evaluated
	 * @param names the names the answers give it, read only when the world has results
	 */
	void reportAlone(DecWorld world, java.util.function.Supplier<Collection<Node>> names) {
		if (reported.add(world)) {
			List<ReportEntry> entries = alone(world);
			if (!entries.isEmpty()) {
				// the names of a world inside another one need the index of the counterparts, which makes every level: they are read only for a world that has something to report
				Collection<Node> named = names.get();
				entries.forEach(entry -> named.forEach(name -> report.add(name, entry)));
			}
		}
	}

	/** Reports the problems with the shapes written in the data, once for each state of the data. */
	void finish() {
		validation.reportProblems(problems);
	}
}
