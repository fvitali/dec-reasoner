/*
 * SPDX-License-Identifier: MIT
 * LazyView.java - the graph of a world that is made the first time something reads it.
 */
package org.w3id.conjectures;

import java.util.function.Supplier;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.util.iterator.ExtendedIterator;

/**
 * A graph of an answer whose content is computed when it is first read: the view of a conjectural world says the types and the qualifications of the worlds of its level, which are
 * not made until something asks ({@link LazyLevel}), so the evaluation does not make the views of all the worlds it answers for. Read-only: the answers are never written.
 *
 * <p>State: the function that makes the graph and, once made, the graph; safe from many threads (the graph is made once).
 */
final class LazyView extends GraphBase {
	private final Supplier<Graph> maker;
	private volatile Graph made;
	/** Serves a pattern straight from the evaluated world, without making the view (which makes the level of the world), or says null when the view is needed. */
	private final java.util.function.Function<Triple, ExtendedIterator<Triple>> direct;

	LazyView(Supplier<Graph> maker) {
		this(maker, null);
	}

	LazyView(Supplier<Graph> maker, java.util.function.Function<Triple, ExtendedIterator<Triple>> direct) {
		this(maker, direct, null);
	}

	/**
	 * A view that serves some patterns from what the world holds.
	 *
	 * @param maker makes the graph
	 * @param direct serves a pattern from the world, or says null when the graph is needed
	 * @param held what the world holds (the graph {@code direct} reads), which the mode {@code verify} of {@code -Ddec.opt.heldRows} reads for the subjects to check, or null
	 */
	LazyView(Supplier<Graph> maker, java.util.function.Function<Triple, ExtendedIterator<Triple>> direct, Supplier<Graph> held) {
		this.maker = maker;
		this.direct = direct;
		this.held = held;
	}

	/** What the world holds, for the mode {@code verify}. */
	private final Supplier<Graph> held;

	/** The mode {@code verify} of {@code -Ddec.opt.heldRows}: every pattern the world serves is compared with the graph that is made, for each subject, predicate, object and type the world holds, and for each pair of them of a statement. */
	static boolean verifying() {
		return "verify".equalsIgnoreCase(System.getProperty("dec.opt.heldRows", "true").trim());
	}

	private void verifyDirect(Graph graph) {
		if (direct == null || held == null) {
			return;
		}
		Graph content = held.get();
		java.util.Set<org.apache.jena.graph.Node> subjects = new java.util.HashSet<>();
		java.util.Set<org.apache.jena.graph.Node> predicates = new java.util.HashSet<>();
		java.util.Set<org.apache.jena.graph.Node> types = new java.util.HashSet<>();
		java.util.Set<org.apache.jena.graph.Node> objects = new java.util.HashSet<>();
		graph.find().forEachRemaining(t -> {
			subjects.add(t.getSubject());
			predicates.add(t.getPredicate());
			objects.add(t.getObject());
		});
		content.find().forEachRemaining(t -> {
			subjects.add(t.getSubject());
			predicates.add(t.getPredicate());
			objects.add(t.getObject());
			if (t.getPredicate().equals(DecUtils.RDF_TYPE)) {
				types.add(t.getObject());
			}
		});
		java.util.List<Triple> patterns = new java.util.ArrayList<>();
		// the patterns of two terms, from every statement of the graph that is made and of what the world holds: a pattern with a concrete subject and object, or predicate and object, or subject and predicate
		java.util.function.Consumer<Triple> pairs = t -> {
			patterns.add(Triple.create(t.getSubject(), t.getPredicate(), org.apache.jena.graph.Node.ANY));
			patterns.add(Triple.create(t.getSubject(), org.apache.jena.graph.Node.ANY, t.getObject()));
			patterns.add(Triple.create(org.apache.jena.graph.Node.ANY, t.getPredicate(), t.getObject()));
			patterns.add(t);
		};
		graph.find().forEachRemaining(pairs);
		content.find().forEachRemaining(pairs);
		subjects.forEach(s -> patterns.add(Triple.create(s, org.apache.jena.graph.Node.ANY, org.apache.jena.graph.Node.ANY)));
		predicates.forEach(p -> patterns.add(Triple.create(org.apache.jena.graph.Node.ANY, p, org.apache.jena.graph.Node.ANY)));
		types.forEach(o -> patterns.add(Triple.create(org.apache.jena.graph.Node.ANY, DecUtils.RDF_TYPE, o)));
		objects.forEach(o -> patterns.add(Triple.create(org.apache.jena.graph.Node.ANY, org.apache.jena.graph.Node.ANY, o)));
		for (Triple pattern : patterns) {
			ExtendedIterator<Triple> served = direct.apply(pattern);
			if (served != null) {
				java.util.Set<Triple> said = served.toSet();
				java.util.Set<Triple> made = graph.find(pattern).toSet();
				if (!said.equals(made)) {
					throw new IllegalStateException("what the world holds for " + pattern + " is not what its view says: " + said.size() + " against " + made.size());
				}
			}
		}
	}

	/**
	 * A graph that is made after the levels that are not built have been, which may add to it (the report of the controls).
	 *
	 * @param nested what the controls keep for the levels that are not built
	 * @param maker makes the graph, once the levels are built
	 * @return the graph, made when it is first read
	 */
	static LazyView settling(NestedQualifications nested, Supplier<Graph> maker) {
		nested.reportSettlesLevels();
		return new LazyView(() -> {
			nested.settle();
			return maker.get();
		});
	}

	private Graph graph() {
		Graph known = made;
		if (known == null) {
			synchronized (this) {
				known = made;
				if (known == null) {
					known = maker.get();
					if (verifying()) {
						verifyDirect(known);
					}
					made = known;
				}
			}
		}
		return known;
	}

	@Override
	protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
		if (made == null && direct != null) {
			ExtendedIterator<Triple> served = direct.apply(pattern);
			if (served != null) {
				return served;
			}
		}
		return graph().find(pattern);
	}

	@Override
	protected boolean graphBaseContains(Triple t) {
		return graph().contains(t);
	}

	@Override
	protected int graphBaseSize() {
		return graph().size();
	}
}
