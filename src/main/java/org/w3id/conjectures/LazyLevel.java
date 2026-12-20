/*
 * SPDX-License-Identifier: MIT
 * LazyLevel.java - the children of a conjectural world that are only what the reality cites, made when something asks for them.
 */
package org.w3id.conjectures;

/**
 * The level of a world that is not built: the worlds a conjectural occurrence cites only because it receives the citations of the reality (an occurrence for each world the reality cites,
 * and below each of them, and so on). A level of this kind is the same for every conjecture up to what the conjecture writes, so the tree does not make it until an answer needs the
 * children of that occurrence by name ({@link DecWorld#children()}), the view of a counterpart, the graph of the conjecture with the types and the disagreements of the worlds it
 * receives, the control of its level. What a level costs is then paid for that conjecture only; the others stay a world with no children.
 *
 * <p>Which worlds have such a level, and why what the tree and the answers say about the others does not depend on it, is {@link WorldRegistry#lazyLevelOf}. A world that has not that
 * form is built as it always was.
 *
 * <p>State: the world and the registry that builds it; built at most once, by the first thread that asks (the others wait). Created by {@link WorldRegistry#deferLevel}.
 */
final class LazyLevel {
	/** The system property of the switch: {@code true} (the default) defers the levels, {@code false} makes them all as it was before, {@code verify} defers them and compares the tree with the one made all at once. */
	static final String PROPERTY = "dec.opt.lazyNested";

	/** What the property says. */
	enum Mode { ON, OFF, VERIFY }

	/** @return the mode of the property {@value #PROPERTY} */
	static Mode mode() {
		String value = System.getProperty(PROPERTY, "true").trim();
		return "false".equalsIgnoreCase(value) ? Mode.OFF : "verify".equalsIgnoreCase(value) ? Mode.VERIFY : Mode.ON;
	}

	/** The system property of the circles of the levels that are not built: {@code true} (the default) tells them from the model, {@code false} makes the levels, {@code verify} tells them and compares with the levels made. */
	static final String SHAPE_PROPERTY = "dec.opt.lazyShape";

	/** @return the mode of the property {@value #SHAPE_PROPERTY} */
	static Mode shapeMode() {
		String value = System.getProperty(SHAPE_PROPERTY, "true").trim();
		return "false".equalsIgnoreCase(value) ? Mode.OFF : "verify".equalsIgnoreCase(value) ? Mode.VERIFY : Mode.ON;
	}

	private final WorldRegistry registry;
	private final DecWorld world;
	private Thread builder;
	private boolean built;

	LazyLevel(WorldRegistry registry, DecWorld world) {
		this.registry = registry;
		this.world = world;
	}

	/** @return the world whose children these are */
	DecWorld world() {
		return world;
	}

	/** @return whether the children are made */
	boolean isBuilt() {
		return built;
	}

	/**
	 * Makes the children of the world and what lies below them that cannot wait, as the tree would have made them; does nothing when they are made or being made by the calling thread
	 * (the construction reads the world on the way). Safe from many threads: one builds, the others wait for it.
	 */
	void build() {
		if (builder == Thread.currentThread()) {
			return;
		}
		synchronized (registry.levelLock()) {
			if (built) {
				return;
			}
			builder = Thread.currentThread();
			try {
				registry.buildLevel(this);
				built = true;
				world.lazyLevel(null);
				registry.levelDone(world);
			} finally {
				built = true;
				builder = null;
				world.lazyLevel(null);
			}
		}
	}

	/**
	 * Whether the data hold nothing that could derive a citation that nobody wrote inside a world that is not built: the discovery reads the derived citations of the worlds the
	 * permeation computed, and a level that is not built has none computed. It is so when no rule of the user runs, and no axiom of the schema mentions a cognitive predicate or a
	 * term of DEC, none states an identity ({@code owl:sameAs}), and no property that can make two names one (functional, inverse functional, a restriction on it) has a value
	 * among the terms of the citing statements.
	 *
	 * @param backend the base reasoner
	 * @param declarations the global declarations
	 * @param snapshot the declared data
	 * @return true if the levels may wait
	 */
	static boolean schemaCannotDeriveCitations(org.apache.jena.reasoner.Reasoner backend, Declarations declarations, Evaluation.Snapshot snapshot) {
		if (backend.getClass() == org.apache.jena.reasoner.rulesys.GenericRuleReasoner.class) {
			return false;
		}
		java.util.List<org.apache.jena.graph.Graph> graphs = new java.util.ArrayList<>();
		graphs.add(snapshot.reality());
		graphs.addAll(snapshot.named().values());
		java.util.Set<org.apache.jena.graph.Node> cognitive = declarations.cognitivePredicates();
		java.util.Set<org.apache.jena.graph.Node> mayEquate = new java.util.HashSet<>();
		org.apache.jena.graph.Node sameAs = DecUtils.OWL_SAME_AS;
		for (org.apache.jena.graph.Graph graph : graphs) {
			java.util.List<org.apache.jena.graph.Triple> axioms = graph.find().filterKeep(Discovery::isAxiom).toList();
			for (org.apache.jena.graph.Triple t : axioms) {
				if (mentions(t.getSubject(), cognitive) || mentions(t.getObject(), cognitive) || t.getPredicate().equals(sameAs)
					|| t.getPredicate().getURI().equals(DecUtils.OWL_NS + "differentFrom")) {
					return false;
				}
				String predicate = t.getPredicate().getURI();
				if (t.getPredicate().equals(DecUtils.RDF_TYPE) && (t.getObject().getURI().equals(DecUtils.OWL_NS + "FunctionalProperty")
					|| t.getObject().getURI().equals(DecUtils.OWL_NS + "InverseFunctionalProperty"))) {
					mayEquate.add(t.getSubject());
				} else if (predicate.equals(DecUtils.OWL_NS + "onProperty")) {
					mayEquate.add(t.getObject());
				}
			}
		}
		if (mayEquate.isEmpty()) {
			return true;
		}
		java.util.Set<org.apache.jena.graph.Node> cited = new java.util.HashSet<>();
		for (org.apache.jena.graph.Graph graph : graphs) {
			for (org.apache.jena.graph.Node p : cognitive) {
				graph.find(org.apache.jena.graph.Node.ANY, p, org.apache.jena.graph.Node.ANY).forEachRemaining(t -> {
					cited.add(t.getSubject());
					cited.add(t.getObject());
				});
			}
		}
		for (org.apache.jena.graph.Graph graph : graphs) {
			for (org.apache.jena.graph.Node p : mayEquate) {
				if (graph.find(org.apache.jena.graph.Node.ANY, p, org.apache.jena.graph.Node.ANY).filterKeep(t -> cited.contains(t.getSubject()) || cited.contains(t.getObject())).hasNext()) {
					return false;
				}
			}
		}
		return true;
	}

	private static boolean mentions(org.apache.jena.graph.Node node, java.util.Set<org.apache.jena.graph.Node> cognitive) {
		return cognitive.contains(node) || node.isURI() && node.getURI().startsWith(DecUtils.decPrefix);
	}
}
