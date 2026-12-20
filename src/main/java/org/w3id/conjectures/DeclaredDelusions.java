/*
 * SPDX-License-Identifier: MIT
 * DeclaredDelusions.java - the worlds the data declare delusional, and what that does to the context that holds them.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.RDF_TYPE;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;

/**
 * The delusion that the data declare, as opposed to the one the controls deduce from a disagreement. A world is declared
 * delusional by {@code :W a dec:delusionalWorld}, or by a statement with a delusional predicate ({@code :LoisLane :denies :W},
 * {@code :W :deniedBy :LoisLane}, see {@link Declarations#delusionalForward()}), in the content of the context that cites it: the
 * reality for a world of the root level, the container for a world inside another one (principle of one level). No check
 * has to be asked for: the declaration is the ingress, and what it does is this.
 *
 * <ul>
 * <li>Delusional is a qualification of the doxastic and conjectural worlds. The reality, an epistemic world and a shared one cannot be
 * delusional: if one is, declared or deduced, the dataset (the context) is inconsistent, and the world has no qualification of its own.
 * A verbatim world asserts nothing and is never delusional: the declaration is ignored and a warning goes to the log.</li>
 * <li>A world declared delusional says something false as a whole. If the context contains all that is written in the world, except
 * its statements of schema, the context is inconsistent, and the report holds a result about the context compared with the world, of
 * component {@code dec:DelusionContradiction}. A world of one statement is then the negation, under the open world, of that statement.
 * A world with nothing but schema contradicts nothing.</li>
 * </ul>
 *
 * <p>The context that is inconsistent is marked through the callback, which carries the inconsistency up while the context gives to its
 * own context (the epistemic chain). Where the declaration stands in the answer is not changed: it is a statement of the data and the answers
 * keep it; what is added is only the diagnosis. State: the worlds and the callbacks; one instance per evaluation, created by {@link WorldControls}.
 */
final class DeclaredDelusions {
	private static final DecLog log = DecLog.of(DecLog.DATASET);
	private static final Node DELUSIONAL = NodeFactory.createURI(DecUtils.delusionalWorld);
	private static final Node CIRCULAR = NodeFactory.createURI(DecUtils.circularWorld);

	private final Declarations declarations;
	private final DecWorld reality;
	private final DecWorld root;
	private final ValidationReport report;
	private final Graph out;
	private final NestedQualifications nested;
	private final Function<DecWorld, Collection<Node>> namesOf;
	private final Consumer<DecWorld> ensure;
	private final Consumer<DecWorld> inconsistent;
	private final Deadline deadline;
	private final boolean mayDerive;

	/**
	 * Creates the control of one evaluation.
	 *
	 * @param declarations the global declarations, which say which predicates declare a delusion
	 * @param reality dec:reality, the context of the worlds of the root level
	 * @param root the default graph, which holds what the data declare for the root level
	 * @param out where the qualification of a world of the root level declared delusional is written, in the answer only
	 * @param nested where that of a world inside another one goes, for the graph of its container
	 * @param namesOf the names the answers give a world ({@link Counterparts#namesOf})
	 * @param report receives the diagnoses
	 * @param ensure computes a world inside another one that the permeation did not compute ({@link Permeation#ensure})
	 * @param inconsistent marks a world inconsistent and carries it up as far as it gives
	 * @param deadline the time cap of the request
	 * @param mayDerive whether the inference of the data can add statements that nobody wrote ({@link Discovery#mayDerive})
	 */
	DeclaredDelusions(Declarations declarations, DecWorld reality, DecWorld root, Graph out, NestedQualifications nested, Function<DecWorld, Collection<Node>> namesOf,
			ValidationReport report, Consumer<DecWorld> ensure, Consumer<DecWorld> inconsistent, Deadline deadline, boolean mayDerive) {
		this.mayDerive = mayDerive;
		this.out = out;
		this.nested = nested;
		this.namesOf = namesOf;
		this.declarations = declarations;
		this.reality = reality;
		this.root = root;
		this.report = report;
		this.ensure = ensure;
		this.inconsistent = inconsistent;
		this.deadline = deadline;
	}

	/** Reads the declarations of the root level and, when the data declare a delusion anywhere below, those of the levels below. */
	void run() {
		List<DecWorld> members = new ArrayList<>();
		members.add(reality);
		if (root != reality) {
			members.add(root);
		}
		members.addAll(root.children().values());
		scan(root, reality, members);
		markSelfDeclarations(reality, root.children().values());
		if (declaredBelow()) {
			root.children().values().forEach(this::below);
		}
		if (nested.hasDeferred() && !nested.settlesReport() && mayDiagnoseBelow()) {
			// the report is made right after: the declarations of the levels that are not built can add to it, so they are read now unless the report waits for them
			nested.settle();
		}
		late = true;
	}

	/** Whether some world below the root level declares a delusion in its own content, or the reality does (the worlds below receive it); the levels below are not computed for nothing. */
	private boolean declaredBelow() {
		Set<Graph> graphs = Collections.newSetFromMap(new IdentityHashMap<>());
		// a declaration is received like any other content: the closed content of the reality counts as written
		graphs.add(reality.core());
		graphs.add(reality.extras());
		for (DecWorld world : root.descendants()) {
			graphs.add(world.declared());
		}
		for (Graph graph : graphs) {
			if (graph.contains(Node.ANY, RDF_TYPE, DELUSIONAL)
				|| declarations.delusionalForward().stream().anyMatch(p -> graph.contains(Node.ANY, p, Node.ANY))
				|| declarations.delusionalReverse().stream().anyMatch(p -> graph.contains(Node.ANY, p, Node.ANY))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether a declaration of delusion in the level of a world that is not built can make a diagnosis, which goes into the report ({@link #declare}): the world it names is epistemic or shared
	 * (or is the reality), or everything it writes is held by the container. A conservative answer, which does not depend on where the level is or what is declared where.
	 *
	 * <p>What a container holds is made of the reality and of the content that the worlds of the tree declare: a level that is not built is made of occurrences of worlds that are
	 * built (a named graph is one content wherever it is cited), and no content comes from elsewhere. So the sources are the closed content of the reality and the declared content of every
	 * world below it; the names declared delusional are those that some source declares, and the reality's declarations are in them (they are received by every conjectural world, at every
	 * depth). A name is a risk when a world of the tree has it and is epistemic or shared, or writes something and every statement it writes may be in a container: it is in a source other than
	 * its own graph (a world is not compared with itself, {@link #reentersChain}), or the inference of the data may add it (the closure of a container is more than the sources it is made
	 * from, {@link Inference}). Without axioms in the data, the closure adds only typings against the vocabulary of the reasoner, which the statements that count leave out.
	 */
	private boolean mayDiagnoseBelow() {
		List<DecWorld> built = root.descendants();
		List<Graph> sources = new ArrayList<>();
		Set<Graph> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Graph graph : List.of(reality.core(), reality.extras())) {
			if (seen.add(graph)) {
				sources.add(graph);
			}
		}
		if (root != reality && seen.add(root.declared())) {
			sources.add(root.declared());
		}
		// what the data say, as written (the closed content of the reality has the noise of the reasoner: axioms of the vocabulary about every term): the axioms are read from these
		List<Graph> rawGraphs = new ArrayList<>();
		Set<Graph> rawSeen = Collections.newSetFromMap(new IdentityHashMap<>());
		for (DecWorld world : built) {
			if (seen.add(world.declared())) {
				sources.add(world.declared());
			}
			if (rawSeen.add(world.declared())) {
				rawGraphs.add(world.declared());
			}
		}
		for (DecWorld world : root == reality ? List.of(reality) : List.of(reality, root)) {
			if (rawSeen.add(world.declared())) {
				rawGraphs.add(world.declared());
			}
		}
		Set<Node> named = new java.util.HashSet<>();
		sources.forEach(graph -> declaredIn(graph, named));
		if (named.isEmpty()) {
			return false;
		}
		Inference inference = null;
		for (DecWorld target : built) {
			if (target.origins().stream().noneMatch(named::contains)) {
				continue;
			}
			if (target.hasType("epistemic") || target.hasType("shared") || target.isReality()) {
				return true;
			}
			List<Triple> written = target.declared().find().filterDrop(t -> DecUtils.isSchemaTriple(t) || Permeation.isKeptApart(t, target, declarations)).toList();
			if (written.isEmpty()) {
				continue;
			}
			boolean everything = true;
			for (Triple t : written) {
				boolean inContext = false;
				for (Graph source : sources) {
					inContext = source != target.declared() && source.contains(t);
					if (inContext) {
						break;
					}
				}
				if (!inContext && mayDerive) {
					inference = inference == null ? Inference.of(rawGraphs) : inference;
					inContext = inference.mayAdd(t, target.declared());
				}
				everything &= inContext;
				if (!everything) {
					break;
				}
			}
			if (everything) {
				return true;
			}
		}
		return false;
	}

	/**
	 * What the inference of the data can add to a content that holds the sources, besides the vocabulary of the reasoner (an over-approximation, for the statements the answers of a context
	 * count, {@link #mayDiagnoseBelow}). Nothing without axioms. With axioms of the simple forms, a statement is derived only (a) with a predicate that an axiom names (a sub-property, an inverse, a
	 * symmetric or transitive property: all name the predicate they derive), (b) as a typing, when an axiom of classes or of domain and range exists, (c) about a node that can be made one with
	 * another: a node that is a value of a functional property, a subject of an inverse functional one, or an end of an {@code owl:sameAs} (the substitution of equals rewrites only those), or
	 * (d) as an {@code owl:sameAs} itself. Any other axiom (a restriction, a list, a blank node, the rest of OWL) leaves it open: everything may be derived.
	 */
	private static final class Inference {
		private static final Set<Node> PROPERTY_AXIOMS = Set.of(NodeFactory.createURI(DecUtils.RDFS_NS + "subPropertyOf"), NodeFactory.createURI(DecUtils.OWL_NS + "inverseOf"),
			NodeFactory.createURI(DecUtils.OWL_NS + "equivalentProperty"));
		private static final Set<Node> TYPING_AXIOMS = Set.of(NodeFactory.createURI(DecUtils.RDFS_NS + "subClassOf"), NodeFactory.createURI(DecUtils.RDFS_NS + "domain"),
			NodeFactory.createURI(DecUtils.RDFS_NS + "range"), NodeFactory.createURI(DecUtils.OWL_NS + "equivalentClass"));
		private static final String SYMMETRIC = DecUtils.OWL_NS + "SymmetricProperty";
		private static final String TRANSITIVE = DecUtils.OWL_NS + "TransitiveProperty";
		private static final String FUNCTIONAL = DecUtils.OWL_NS + "FunctionalProperty";
		private static final String INVERSE_FUNCTIONAL = DecUtils.OWL_NS + "InverseFunctionalProperty";
		private final Set<Node> predicates = new java.util.HashSet<>();
		private final Set<Node> functional = new java.util.HashSet<>();
		private final Set<Node> inverseFunctional = new java.util.HashSet<>();
		/** The nodes that can be made one with another, with the graph that says so; and those that more than one graph says. */
		private final Map<Node, Graph> equatable = new java.util.HashMap<>();
		private final Set<Node> equatableTwice = new java.util.HashSet<>();
		private boolean any;
		private boolean typing;
		private boolean open;

		static Inference of(List<Graph> sources) {
			Inference found = new Inference();
			for (Graph source : sources) {
				source.find().filterKeep(Discovery::isAxiom).forEachRemaining(axiom -> found.read(axiom, source));
			}
			for (Graph source : sources) {
				for (Node p : found.functional) {
					source.find(Node.ANY, p, Node.ANY).forEachRemaining(t -> found.equate(t.getObject(), source));
				}
				for (Node p : found.inverseFunctional) {
					source.find(Node.ANY, p, Node.ANY).forEachRemaining(t -> found.equate(t.getSubject(), source));
				}
			}
			if (!found.predicates.isEmpty() && !(found.functional.isEmpty() && found.inverseFunctional.isEmpty())) {
				// a sub-property, an inverse, a symmetric or transitive property can give a functional property values that nobody wrote: which nodes become one is not told by the written values
				found.open = true;
			}
			return found;
		}

		private void equate(Node node, Graph source) {
			Graph known = equatable.putIfAbsent(node, source);
			if (known != null && known != source) {
				equatableTwice.add(node);
			}
		}

		/** Whether a content that does not hold the graph of a world can make a node one with another: some other graph says so. */
		private boolean equatableWithout(Node node, Graph own) {
			Graph said = equatable.get(node);
			return said != null && (said != own || equatableTwice.contains(node));
		}

		private void read(Triple axiom, Graph source) {
			any = true;
			Node p = axiom.getPredicate();
			Node s = axiom.getSubject();
			Node o = axiom.getObject();
			if (p.equals(RDF_TYPE) && o.isURI() && s.isURI()) {
				String type = o.getURI();
				if (type.equals(SYMMETRIC) || type.equals(TRANSITIVE)) {
					predicates.add(s);
					return;
				} else if (type.equals(FUNCTIONAL)) {
					functional.add(s);
					return;
				} else if (type.equals(INVERSE_FUNCTIONAL)) {
					inverseFunctional.add(s);
					return;
				}
			} else if (p.equals(DecUtils.OWL_SAME_AS)) {
				equate(s, source);
				equate(o, source);
				return;
			} else if (s.isURI() && o.isURI() && PROPERTY_AXIOMS.contains(p)) {
				predicates.add(s);
				predicates.add(o);
				return;
			} else if (s.isURI() && o.isURI() && TYPING_AXIOMS.contains(p)) {
				typing = true;
				return;
			}
			open = true;
		}

		/**
		 * Whether the inference may add a statement of a world to a content that holds other statements and not the graph of the world (a content holds the world only as a world it does not
		 * hold: it is not compared with itself).
		 *
		 * @param t a statement the world writes
		 * @param own the graph of the world
		 * @return true if it may be derived
		 */
		boolean mayAdd(Triple t, Graph own) {
			return any && (open || t.getPredicate().equals(DecUtils.OWL_SAME_AS) || typing && t.getPredicate().equals(RDF_TYPE) || predicates.contains(t.getPredicate())
				|| equatableWithout(t.getSubject(), own) || equatableWithout(t.getObject(), own));
		}
	}

	/** Adds to a set the names that a graph declares delusional, by type or by a delusional predicate. */
	private void declaredIn(Graph graph, Set<Node> names) {
		graph.find(Node.ANY, RDF_TYPE, DELUSIONAL).forEachRemaining(t -> names.add(t.getSubject()));
		for (Node p : declarations.delusionalForward()) {
			graph.find(Node.ANY, p, Node.ANY).forEachRemaining(t -> names.add(t.getObject()));
		}
		for (Node p : declarations.delusionalReverse()) {
			graph.find(Node.ANY, p, Node.ANY).forEachRemaining(t -> names.add(t.getSubject()));
		}
	}

	/** The containers whose level was read: an occurrence that several containers cite is one container, whoever cites it. */
	private final Set<DecWorld> read = Collections.newSetFromMap(new IdentityHashMap<>());
	/** Whether the evaluation is over: a level built after it is read with no time cap, the request is over. */
	private volatile boolean late;

	private void below(DecWorld container) {
		if (container.lazyLevel() != null) {
			if (container.context() != null && container.context().isReality()) {
				// a world of the reality's context: what it declares delusional about the worlds it already has is read now (what is inconsistent about it goes to the default graph), and what its
				// other worlds declare when they are made
				if (!read.add(container)) {
					return;
				}
				List<DecWorld> made = List.copyOf(container.builtChildren().values());
				if (!made.isEmpty()) {
					if (!late) {
						deadline.check();
					}
					ensure.accept(container);
					scan(container, container, made);
					markSelfDeclarations(container, made);
					made.forEach(this::below);
				}
				nested.whenBuilt(container, () -> belowRest(container, made));
			} else {
				// the level is not built: what its worlds declare is read when it is
				nested.whenBuilt(container, () -> below(container));
			}
			return;
		}
		if (container.children().isEmpty() || !read.add(container)) {
			return;
		}
		if (!late) {
			deadline.check();
		}
		ensure.accept(container);
		scan(container, container, List.copyOf(container.children().values()));
		markSelfDeclarations(container, container.children().values());
		container.children().values().forEach(this::below);
	}

	/** The worlds of a level that was not built when the controls ran, made now: the declarations they make about themselves, and what lies below them. */
	private void belowRest(DecWorld container, List<DecWorld> before) {
		Set<DecWorld> had = Collections.newSetFromMap(new IdentityHashMap<>());
		had.addAll(before);
		List<DecWorld> rest = container.children().values().stream().filter(world -> !had.contains(world)).toList();
		markSelfDeclarations(container, rest);
		rest.forEach(this::below);
	}

	/**
	 * Applies what the content of a context declares to the worlds of its level.
	 *
	 * @param declaring the world whose content holds the declarations
	 * @param context the world the declared ones are compared with: the reality, or the container
	 * @param members the worlds the declarations can name
	 */
	private void scan(DecWorld declaring, DecWorld context, List<DecWorld> members) {
		Set<Node> names = declaredNames(declaring);
		if (names.isEmpty()) {
			return;
		}
		for (DecWorld member : members) {
			if (member.origins().stream().anyMatch(names::contains)) {
				if (declares(member.declared(), member) && !declares(declaring.declared(), member)) {
					// the declaration that names the world is the one the world writes about itself (the context only receives it): not evaluated, marked by markSelfDeclarations
					continue;
				}
				if (reentersChain(member, context)) {
					// a declaration that names the world that holds it, or one that contains it in its chain, is a circle: the world speaks about itself (R2 of the circles),
					// so it is signalled (the registry has it in getCircles) and not evaluated, the same whether it is written in the world or received (a shared one included)
					log.info("circular delusion declaration not evaluated: " + member.origins() + " is declared delusional in a context that is, or is held by, that world");
					continue;
				}
				declare(member, context);
			}
		}
	}

	/**
	 * Marks {@code dec:circularWorld} the named worlds of a level that declare themselves delusional in their own content: {@code GRAPH:w {:w a dec:delusionalWorld }},
	 * or a delusional predicate that names {@code :w} inside {@code :w}. Only the direct case: the world speaks about itself, so the declaration is not evaluated (no delusion, no disagreement,
	 * no inconsistency for it) and what it says stays in its content as written. The mark is in the graph of the context, as for the other circles: the default graph for the root level
	 * (the one exception to "never for an absolute world"), the graph of the container below.
	 */
	private void markSelfDeclarations(DecWorld container, Collection<DecWorld> members) {
		for (DecWorld member : members) {
			if (member.kind() == DecWorld.Kind.NAMED && declaresItself(member)) {
				log.info("circular delusion declaration not evaluated: " + member.origins() + " declares itself delusional in its own content");
				if (container == reality) {
					member.origins().forEach(name -> out.add(Triple.create(name, RDF_TYPE, CIRCULAR)));
				} else {
					nested.circular(container, member);
				}
			}
		}
	}

	/** Whether the written content of a world names the world itself as delusional, by type or by a delusional predicate. */
	private boolean declaresItself(DecWorld world) {
		return declares(world.declared(), world);
	}

	/** Whether the written statements of a graph declare the world delusional, by type or by a delusional predicate. */
	private boolean declares(Graph written, DecWorld world) {
		return written != null && world.origins().stream().anyMatch(name -> written.contains(name, RDF_TYPE, DELUSIONAL)
			|| declarations.delusionalForward().stream().anyMatch(p -> written.contains(Node.ANY, p, name))
			|| declarations.delusionalReverse().stream().anyMatch(p -> written.contains(name, p, Node.ANY)));
	}

	/** Whether a world is the context that declares it, or one of the worlds that contain the context (same kind, same name or form): the chain of contexts comes back to it. */
	private static boolean reentersChain(DecWorld member, DecWorld context) {
		for (DecWorld world = context; world != null && !world.isReality(); world = world.context()) {
			if (world.kind() == member.kind() && world.origins().stream().anyMatch(member.origins()::contains)) {
				return true;
			}
		}
		return false;
	}

	/** The names that the content of a world (and the statements of the reality it keeps apart) declare delusional. */
	private Set<Node> declaredNames(DecWorld declaring) {
		Set<Node> names = new LinkedHashSet<>();
		for (Graph graph : List.of(declaring.core(), declaring.extras())) {
			graph.find(Node.ANY, RDF_TYPE, DELUSIONAL).forEachRemaining(t -> names.add(t.getSubject()));
			for (Node p : declarations.delusionalForward()) {
				graph.find(Node.ANY, p, Node.ANY).forEachRemaining(t -> names.add(t.getObject()));
			}
			for (Node p : declarations.delusionalReverse()) {
				graph.find(Node.ANY, p, Node.ANY).forEachRemaining(t -> names.add(t.getSubject()));
			}
		}
		return names;
	}

	/** What the declaration of a world as delusional does, by what the world is. */
	private void declare(DecWorld world, DecWorld context) {
		deadline.check();
		if (!(world.types().size() == 1 && world.hasType("verbatim"))) {
			// a world declared by a predicate is delusional in the answers as the one declared by :W a dec:delusionalWorld is, as its types are there: in the graph of its context
			if (context == reality) {
				world.origins().forEach(name -> out.add(Triple.create(name, RDF_TYPE, DELUSIONAL)));
			} else {
				nested.delusional(context, world);
			}
		}
		if (world == reality || world.hasType("epistemic") || world.hasType("shared")) {
			String what = world == reality ? "the reality" : world.hasType("epistemic") ? "an epistemic world" : "a shared world";
			diagnose(world == reality ? reality : context, world == reality ? null : world,
				"The world is declared delusional, but " + what + " cannot be delusional: the context is inconsistent");
			inconsistent.accept(world == reality ? reality : context);
		} else if (world.types().size() == 1 && world.hasType("verbatim")) {
			log.warn("a verbatim world asserts nothing and is never delusional: the declaration on " + world.origins() + " has no effect");
		} else if (contradicted(world, context)) {
			diagnose(context, world, "The world is declared delusional, and the " + (context == reality ? "reality" : "container")
				+ " contains everything that is written in it: the context is inconsistent");
			inconsistent.accept(context);
		}
	}

	/** Whether the context holds everything the world writes besides its schema, and the world writes something. */
	private boolean contradicted(DecWorld world, DecWorld context) {
		List<Triple> written = world.declared().find().filterDrop(t -> DecUtils.isSchemaTriple(t) || Permeation.isKeptApart(t, world, declarations)).toList();
		return !written.isEmpty() && written.stream().allMatch(t -> context.core().contains(t) || context.extras().contains(t));
	}

	private void diagnose(DecWorld context, DecWorld world, String message) {
		for (Node name : namesOf.apply(context)) {
			if (world == null) {
				report.add(new ValidationReport.Diagnosis(name, null, ValidationReport.DELUSION_CONTRADICTION, message, null, null, false));
			} else {
				namesOf.apply(world).forEach(other -> report.add(new ValidationReport.Diagnosis(name, other, ValidationReport.DELUSION_CONTRADICTION, message, null, null, false)));
			}
		}
	}
}
