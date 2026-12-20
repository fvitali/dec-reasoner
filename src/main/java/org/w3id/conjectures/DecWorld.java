/*
 * SPDX-License-Identifier: MIT
 * DecWorld.java - a world as it occurs in one context.
 */
package org.w3id.conjectures;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * A world in a context (the "mondo-nel-contesto" of docs/architettura.md). Its identity is its content plus the chain
 * of contexts it is cited in, so a named graph cited inside another world is a different, independent occurrence
 * (a counterpart) that starts again from the declared content. {@link #declared()} is the content as declared and is
 * never written once the registry has built it; everything inferred or permeated lives in {@link #core()}, rebuilt from the declared data at every
 * evaluation. The {@link #id()} is internal and stable (content and context only): it never appears in answers,
 * which name the world through its {@link #origins()}, the forms it was cited with.
 *
 * <p>The reality, the root context, is the only occurrence of kind {@link Kind#REALITY}.
 *
 * <p>State: id, kind, context, declared graph (read-only), origins, children (by id, sorted so that evaluation is
 * deterministic), donors, DEC type, and the evaluation result (core, extras). Nothing is static. Built by
 * {@link WorldRegistry}, filled by {@link Permeation}, read by {@link Evaluation} and {@link WorldControls}.
 * Realises the decisions "identità dei mondi", "precedenza dei tipi" and "esistenza dei mondi" of
 * docs/architettura.md.
 */
final class DecWorld {
	/** How the world is named: the reality, a named graph, or a world without a name of its own (RDF-star, reification). */
	enum Kind {
		/** The root context: the declared default graph. */
		REALITY,
		/** A world with a graph name. */
		NAMED,
		/** A world cited as a triple term or a reification, with no name of its own. */
		ANONYMOUS
	}

	private final String id;
	private final Kind kind;
	private final DecWorld context;
	private final Graph declared;
	private final Set<Node> origins;
	private final Map<String, DecWorld> children = new TreeMap<>();
	/** The way the children of this occurrence are built when something asks for them, or null when they are built; see {@link LazyLevel}. */
	private volatile LazyLevel lazyLevel;
	private final List<DecWorld> donors = new ArrayList<>();
	private final List<Triple> citingStatements;
	/** The types of the world in its context, in the order of {@link DecUtils#decCategories}: a list, not an alternative. */
	private final SortedSet<String> types;
	private boolean governed;
	private boolean circular;
	private boolean held;
	private boolean interned;
	private boolean pathsTold;
	private boolean uncited;
	/** For a world without a name, the owner whose reifications its first citation was read under (a statement a world receives is read under the graph that declares it), or null. */
	private Node readUnder;
	/** The reification nodes this world cites as worlds, whose components stay as declared (opacity of the classic reification). */
	private final Set<Node> opaqueReifications;
	private Graph core;
	/** The shared layer of a layered core and the part owned by this world; null when the core is not layered. */
	private Graph base;
	private Graph delta;
	private java.util.List<Triple> additions;
	private Graph extras;
	/** What the controls read: the core and the triple-term statements kept apart, made when first asked for ({@link #controlled()}). */
	private Graph controlled;
	/** Whether a world of the tree may keep apart a statement with a triple term; true until {@link Permeation#evaluate} says otherwise. */
	private volatile boolean tripleTermsPossible = true;
	/** The triple-term statements the world keeps apart, read by the controls ({@link #tripleTerms()}). */
	private Graph tripleTerms;
	/** The name of the counterpart this occurrence is, computed when first asked for (a digest of the id) and kept by the copies of the occurrence. */
	private Node counterpartName;

	/**
	 * Creates a world occurrence with no type yet; the registry then attributes one.
	 *
	 * @param id internal identity: the id of the context plus the key of the content
	 * @param kind how the world is named
	 * @param context the context the world is cited in, null for the reality
	 * @param origin the form the world is first cited with (a graph name, a triple term, a reification node), or null
	 * @param declared the declared content; the registry may add the contents of a world without a name while it builds, nothing modifies it afterwards
	 */
	DecWorld(String id, Kind kind, DecWorld context, Node origin, Graph declared) {
		this.id = id;
		this.kind = kind;
		this.context = context;
		this.declared = declared;
		this.origins = new LinkedHashSet<>();
		this.citingStatements = new ArrayList<>();
		this.types = new TreeSet<>(Comparator.comparingInt(DecUtils::categoryIndex));
		this.opaqueReifications = new LinkedHashSet<>();
		if (origin != null) {
			origins.add(origin);
		}
	}

	/**
	 * The copy of an occurrence of a finished tree for the tree of the next evaluation ({@link WorldRegistry#reuse}): the same identity, types,
	 * origins and citations, which the registry no longer writes once the tree is built and which the copy therefore shares, and no result, no
	 * children and no donors yet. The part of the tree that the registry has to find again for every evaluation (existence, types, who gives to
	 * whom) is what the copy does not have to compute.
	 */
	private DecWorld(DecWorld source, DecWorld context, Graph declared) {
		this.id = source.id;
		this.kind = source.kind;
		this.context = context;
		this.declared = declared;
		this.origins = source.origins;
		this.citingStatements = source.citingStatements;
		this.types = source.types;
		this.opaqueReifications = source.opaqueReifications;
		this.governed = source.governed;
		this.circular = source.circular;
		this.held = source.held;
		this.interned = source.interned;
		this.pathsTold = source.pathsTold;
		this.uncited = source.uncited;
		this.readUnder = source.readUnder;
		this.counterpartName = source.counterpartName;
	}

	/**
	 * Records the owner a world without a name was cited under, so that what it cites is read under the same owner everywhere (the circles and the tree).
	 *
	 * @param owner the owner of the first citation, which reads the reifications
	 */
	void readUnder(Node owner) {
		this.readUnder = owner;
	}

	/**
	 * The owner a world without a name was cited under.
	 *
	 * @return the owner, or null when it was not recorded (the owner of its context applies)
	 */
	Node readUnder() {
		return readUnder;
	}

	/**
	 * The opaque name the answers give to this occurrence when it is a counterpart: the same for the same chain of contexts in every evaluation.
	 *
	 * @return the IRI, a digest of the id
	 */
	Node counterpartName() {
		Node name = counterpartName;
		if (name == null) {
			name = NodeFactory.createURI(DecUtils.counterpartPrefix + DecUtils.digest(id));
			counterpartName = name;
		}
		return name;
	}

	/**
	 * Copies this occurrence and every one below it, with the donors the same occurrences have in the copy (the donors of an occurrence are
	 * always in the tree or are the given extra occurrences). The copy has no result: {@link #core()} is null until the permeation sets it.
	 *
	 * @param replaced the graphs of the declared content that changed, to the graph that takes their place; an occurrence whose graph is not in it keeps its graph
	 * @param context the context of the copy of this occurrence, null for the root
	 * @param declared the declared content of the copy of this occurrence
	 * @param copies receives every occurrence copied, by the occurrence it is a copy of
	 * @return the copy of this occurrence
	 */
	DecWorld copyTree(Map<Graph, Graph> replaced, DecWorld context, Graph declared, Map<DecWorld, DecWorld> copies) {
		DecWorld known = copies.get(this);
		if (known != null) {
			// an occurrence that several contexts share is copied once
			return known;
		}
		DecWorld copy = new DecWorld(this, context, declared);
		copies.put(this, copy);
		for (Map.Entry<String, DecWorld> child : children.entrySet()) {
			Graph content = child.getValue().declared;
			copy.children.put(child.getKey(), child.getValue().copyTree(replaced, copy, replaced.getOrDefault(content, content), copies));
		}
		return copy;
	}

	/**
	 * Gives this copy the donors of the occurrence it is a copy of, in the same order.
	 *
	 * @param source the occurrence this one copies
	 * @param copies the copies, by original occurrence ({@link #copyTree})
	 */
	void copyDonors(DecWorld source, Map<DecWorld, DecWorld> copies) {
		for (DecWorld donor : source.donors) {
			donors.add(copies.get(donor));
		}
	}

	/**
	 * The internal identity of this occurrence, used as a key and never shown in answers.
	 *
	 * @return the id: the id of the context plus the key of the content
	 */
	String id() {
		return id;
	}

	/**
	 * Tells how this world is named.
	 *
	 * @return reality, named graph or anonymous
	 */
	Kind kind() {
		return kind;
	}

	/**
	 * Tells whether this occurrence is the root context.
	 *
	 * @return true for the reality only
	 */
	boolean isReality() {
		return kind == Kind.REALITY;
	}

	/**
	 * The context this occurrence was cited in.
	 *
	 * @return the enclosing world, or null for the reality
	 */
	DecWorld context() {
		return context;
	}

	/**
	 * The content of the world as declared; the evaluation only reads it.
	 *
	 * @return the declared graph, never modified after construction
	 */
	Graph declared() {
		return declared;
	}

	/**
	 * The forms this world is cited with; answers name the world through them.
	 *
	 * @return a graph name, a triple term or a reification node, one or more
	 */
	Set<Node> origins() {
		return origins;
	}

	/**
	 * Adds a form this world is cited with (another reification node of the same content, for instance). Called by
	 * the registry for every citation found.
	 *
	 * @param origin the form, or null (ignored)
	 */
	void addOrigin(Node origin) {
		if (origin != null) {
			origins.add(origin);
		}
	}

	/**
	 * The DEC types of this world in its context. A world can be born doxastic, found epistemic and promoted to
	 * reality without losing its earlier nature: every type attributed to it is in the list, none replaces another.
	 *
	 * @return the types, in the order of {@code DecUtils.decCategories}
	 */
	SortedSet<String> types() {
		return types;
	}

	/**
	 * Tells whether a type is in the list of this world.
	 *
	 * @param type a type name such as {@code epistemic}
	 * @return true if some attribution gave the world that type
	 */
	boolean hasType(String type) {
		return types.contains(type);
	}

	/**
	 * Tells whether a governing statement attributed this world, which makes its type visible in the reality.
	 *
	 * @return true if at least one attribution came from a governing predicate
	 */
	boolean isGoverned() {
		return governed;
	}

	/**
	 * Tells whether this occurrence is a circular counterpart: a world of a circle of citations cited, in one chain of
	 * contexts, for the second time inside its own circle. It is shown as declared and nothing more: no inference, no
	 * permeation in either direction, and the citations it contains are not followed.
	 *
	 * @return true for a circular counterpart
	 */
	boolean isCircular() {
		return circular;
	}

	/** Marks this occurrence as a circular counterpart; called only by {@code WorldRegistry#cite}, when it creates it. */
	void markCircular() {
		circular = true;
	}

	/**
	 * Tells whether the citations of this occurrence are held back: it has types and none of them infers, which is every type that does not infer, verbatim and shared (see
	 * {@link DecUtils#infers}). A verbatim world reports the triples as written and does not go on with the inference (decision of the user); a shared world is no
	 * cognitive world and its citations are read by the worlds that hold its content, not inside it. So the worlds it cites are not built, nothing is permeated or
	 * inferred below it, and what it cites is shown as declared. The types of a world only grow: when it gets one that infers, the registry builds what it cites.
	 *
	 * @return true if the registry has not built what this occurrence cites because it is verbatim or shared
	 */
	boolean isHeld() {
		return held;
	}

	/** Sets whether the citations of this occurrence are held back; called only by {@code WorldRegistry}. */
	void hold(boolean value) {
		held = value;
	}

	/**
	 * Tells whether this occurrence is the one that every context that cites the graph in the same way shares ({@link WorldRegistry}): a named world with one
	 * type, doxastic or verbatim, that receives nothing in any of them, so that what it holds and what it cites do not depend on the context.
	 *
	 * @return true for an occurrence shared by several contexts
	 */
	boolean isInterned() {
		return interned;
	}

	/** Marks this occurrence as shared by the contexts that cite its graph the same way; called only by {@code WorldRegistry#addInterned}, when it creates it. */
	void markInterned() {
		interned = true;
	}

	/**
	 * Marks this shared occurrence as standing for one occurrence of its own for every path that leads to it (data that declare shared worlds, E08-T007a; every shared occurrence of the sharing
	 * of E08-T144a), whose ways in the label of a counterpart are told for each container on its own ({@link CounterpartLabels}); called by {@link SharedOccurrences#intern} after {@link #markInterned}.
	 */
	void markPathsTold() {
		pathsTold = true;
	}

	/**
	 * Tells whether the ways that lead to this shared occurrence are told for each container on its own, as the paths of a tree without shared occurrences would tell them.
	 *
	 * @return true for an occurrence made where the data declare shared worlds
	 */
	boolean isPathsTold() {
		return pathsTold;
	}

	/**
	 * Tells whether some statement cites this world. A named graph that nobody cites exists in the reality as a verbatim
	 * world but is not a source of SHACL shapes (decision of 2026-11-27: the shapes written in the data apply only in the
	 * worlds).
	 *
	 * @return false only for a named graph of the reality that no statement cites
	 */
	boolean isCited() {
		return !uncited;
	}

	/**
	 * Makes a named graph that nobody cited a world that a statement cites, once the reality reads one it receives
	 * ({@code WorldRegistry#applyReceivedByReality}): it is not verbatim by default any more, the attributions give it its types, as if the
	 * statement had been there when the tree was built.
	 */
	void markCited() {
		if (uncited) {
			uncited = false;
			types.remove("verbatim");
		}
	}

	/** Marks this occurrence as a named graph that nobody cites; called only by {@code WorldRegistry#build}, when it adds it. */
	void markUncited() {
		uncited = true;
	}

	/**
	 * Makes the components of a reification node that this world cites as a world opaque: with {@code dec:useCounterparts true} or {@code false} they
	 * stay as declared, out of the inference and of the permeation, so the identity that holds in this world does not reach the
	 * statement that a world of another one believes.
	 *
	 * @param node the reification node cited by a governing statement of this world
	 */
	void keepReificationApart(Node node) {
		opaqueReifications.add(node);
	}

	/**
	 * Tells whether some reification this world cites as a world keeps its components apart ({@link #keepReificationApart}).
	 *
	 * @return true if {@link #isOpaqueReificationPart} can be true for some statement
	 */
	boolean hasOpaqueReifications() {
		return !opaqueReifications.isEmpty();
	}

	/**
	 * Tells whether a statement is a component ({@code rdf:subject}, {@code rdf:predicate}, {@code rdf:object}) of a reification that
	 * this world cites as a world and keeps opaque ({@link #keepReificationApart}).
	 *
	 * @param t a declared statement of this world
	 * @return true if it must stay as declared
	 */
	boolean isOpaqueReificationPart(Triple t) {
		if (opaqueReifications.isEmpty() || !opaqueReifications.contains(t.getSubject())) {
			return false;
		}
		Node p = t.getPredicate();
		return p.equals(DecUtils.RDF_SUBJECT) || p.equals(DecUtils.RDF_PREDICATE) || p.equals(DecUtils.RDF_OBJECT);
	}

	/**
	 * Records an attribution, written or received (a statement that a world receives gives its types exactly as one it declares):
	 * the type joins the list, so several attributions of the same content in the same context give one world with all their types, whatever their order.
	 *
	 * @param type the attributed DEC type
	 * @param byGoverning whether the attribution comes from a governing statement
	 * @param governing the governing statement when it cites the world as a triple term or a reification node, else null
	 */
	void attribute(String type, boolean byGoverning, Triple governing) {
		types.add(type);
		governed |= byGoverning;
		if (governing != null && !citingStatements.contains(governing)) {
			citingStatements.add(governing);
		}
	}

	/**
	 * The governing statements that cite this world as a triple term or through a reification node, so that answers
	 * can restore the form the world was cited with.
	 *
	 * @return the statements, in the order they were found; empty for a world cited only by a graph name
	 */
	List<Triple> citingStatements() {
		return citingStatements;
	}

	/**
	 * The worlds cited inside this one, one occurrence each.
	 *
	 * @return the children by key ({@code g:<name>} or {@code a:<actor>|<predicate>}), sorted so that evaluation is deterministic; the id of a child is the id of this world plus "/" plus its key
	 */
	Map<String, DecWorld> children() {
		LazyLevel pending = lazyLevel;
		if (pending != null) {
			pending.build();
		}
		return children;
	}

	/**
	 * The children made so far, without making those that are not: for the passes that must not cost what the levels of the conjectural worlds cost.
	 *
	 * @return the children by key; empty for an occurrence whose level is not built ({@link #lazyLevel()})
	 */
	Map<String, DecWorld> builtChildren() {
		return children;
	}

	/**
	 * The level of this occurrence that is not built yet.
	 *
	 * @return the pending level, or null when the children are built or are not lazy
	 */
	LazyLevel lazyLevel() {
		return lazyLevel;
	}

	/** Makes the children of this occurrence a level that is built when asked for ({@link LazyLevel}); called only by the registry. */
	void lazyLevel(LazyLevel level) {
		this.lazyLevel = level;
	}

	/**
	 * Every occurrence below this one, building the levels that are not: what {@link #descendants} was before the levels could be built when asked for.
	 *
	 * @return the descendants, depth first, in id order
	 */
	List<DecWorld> allDescendants() {
		List<DecWorld> all = new ArrayList<>();
		collectAll(all, Collections.newSetFromMap(new IdentityHashMap<>()));
		return Collections.unmodifiableList(all);
	}

	private void collectAll(List<DecWorld> all, Set<DecWorld> seen) {
		for (DecWorld child : children().values()) {
			if (seen.add(child)) {
				all.add(child);
				child.collectAll(all, seen);
			}
		}
	}

	/**
	 * The worlds whose content this one receives, in the context of this one.
	 *
	 * @return the donors, linked by the permeation matrix
	 */
	List<DecWorld> donors() {
		return donors;
	}

	/**
	 * The shared worlds that reach this one, directly or through the worlds it receives from (a world inside another one gets them through its container).
	 *
	 * @return the shared worlds, in the order they are found; evaluated worlds only
	 */
	Set<DecWorld> sharedDonors() {
		Set<DecWorld> visited = new LinkedHashSet<>();
		Set<DecWorld> shared = new LinkedHashSet<>();
		ArrayDeque<DecWorld> queue = new ArrayDeque<>(donors);
		while (!queue.isEmpty()) {
			DecWorld donor = queue.poll();
			if (donor != this && visited.add(donor)) {
				if (donor.hasType("shared")) {
					shared.add(donor);
				}
				queue.addAll(donor.donors());
			}
		}
		return shared;
	}

	/**
	 * Registers a donor; called only by {@link WorldLinks#link}, before the evaluation.
	 *
	 * @param donor a world whose content this one receives
	 */
	void addDonor(DecWorld donor) {
		donors.add(donor);
	}

	/** Forgets the donors, so that the registry can link the permeation again after the tree has grown. */
	void resetDonors() {
		donors.clear();
	}

	/**
	 * What this world holds once inferred and permeated.
	 *
	 * @return the evaluated graph without the kept-apart statements; null before the evaluation
	 */
	Graph core() {
		return core;
	}

	/**
	 * The declared statements that never reach the backend nor permeate.
	 *
	 * @return triple terms, and the DEC statements of the reality; an empty graph before the evaluation
	 */
	Graph extras() {
		return extras == null ? GraphFactory.createDefaultGraph() : extras;
	}

	/**
	 * Stores the result of the evaluation of this world; called once by {@link Permeation}.
	 *
	 * @param core the permeated and inferred content
	 * @param extras the declared statements kept apart
	 */
	void setGraphs(Graph core, Graph extras) {
		this.core = core;
		this.extras = extras;
		this.controlled = null;
		this.tripleTerms = null;
		this.base = null;
		this.delta = null;
	}

	/**
	 * Stores the result of the evaluation of a world whose core is layered: {@code core} reads {@code base} (the closed reality, shared by reference
	 * among the worlds and never copied) and {@code delta} (what this world adds). The extras are as in {@link #setGraphs}.
	 *
	 * @param core the layered graph, equal in content to the union of {@code base} and {@code delta}
	 * @param base the shared layer, never modified
	 * @param delta the part owned by this world
	 * @param extras the declared statements kept apart
	 */
	void setLayers(Graph core, Graph base, Graph delta, Graph extras) {
		setGraphs(core, extras);
		this.base = base;
		this.delta = delta;
	}

	/**
	 * What the reality has more than the reality of the evaluation before, when the permeation recognised it as that grown: the statements an insertion added, for the controls
	 * that only look at what is new. Null when it is not known (the first evaluation, a deletion, schema among the additions, another reasoner than RDFS), and then the
	 * controls read everything.
	 *
	 * @return the added statements of the declared content that the backend closes, or null
	 */
	java.util.List<Triple> additions() {
		return additions;
	}

	/**
	 * Records {@link #additions()}; called by {@link Permeation}.
	 *
	 * @param added the added statements, or null
	 */
	void setAdditions(java.util.List<Triple> added) {
		this.additions = added;
	}

	/**
	 * The layer of the core that several worlds share by reference (the closed reality), read-only.
	 *
	 * @return the shared layer, or null when the core is not layered (then {@link #delta()} is the whole core)
	 */
	Graph base() {
		return base;
	}

	/**
	 * The part of the core this world owns: with a shared {@link #base()}, the statements the base does not give; without one, the whole core.
	 *
	 * @return the owned part; null before the evaluation
	 */
	Graph delta() {
		return delta != null ? delta : core;
	}

	/**
	 * What the controls that read statements (SHACL, closedFor, the cut of the pairs) read of this world; the OWL control reads the core, as the backend never sees a triple term: its core plus the statements with a triple term as subject or object that the world
	 * and the worlds that give to it keep apart ({@link Permeation#isKeptApart}), so that a quoted triple, a reification and a named graph with the same content give the same results.
	 * Those statements never reach the backend and never permeate: only the controls look at them. The reality adds nothing of its own (what it keeps apart with a triple
	 * term is DEC statements, which the controls do not read in a named graph either), nor do the ignored axioms and the opaque components of a reification.
	 * Without such statements it is the core itself, the same graph.
	 *
	 * @return the graph the controls read; null before the evaluation
	 */
	Graph controlled() {
		Graph seen;
		synchronized (this) {
			if (controlled != null || core == null) {
				return controlled;
			}
			if (!tripleTermsPossible) {
				controlled = core;
				return controlled;
			}
			seen = core;
		}
		// the donors are visited with no lock held: the reality and its epistemic children give to one another, and a lock held while taking the other's could be waited for in a circle
		List<Graph> layers = new ArrayList<>();
		layers.add(seen);
		// what the worlds that give to this one keep apart is content for the controls as what they give is content for the backend: the statement of an epistemic or shared world
		// that never permeates is read where the permeation would have put it (the shape of the reality sees it, as it sees the named graph that holds it)
		Set<DecWorld> visited = new LinkedHashSet<>();
		ArrayDeque<DecWorld> queue = new ArrayDeque<>(List.of(this));
		while (!queue.isEmpty()) {
			DecWorld world = queue.poll();
			if (visited.add(world)) {
				CONTROLLED_VISITS.incrementAndGet();
				Graph apart = world.tripleTerms();
				if (!apart.isEmpty()) {
					layers.add(apart);
				}
				queue.addAll(world.donors());
			}
		}
		Graph built = layers.size() > 1 ? UnionGraph.of(layers) : seen;
		synchronized (this) {
			if (controlled == null && core == seen) {
				controlled = built;
			}
			return controlled == null ? built : controlled;
		}
	}

	/** The worlds visited by {@link #controlled()} to look for what the donors keep apart; only the test of its cost reads it. */
	static final java.util.concurrent.atomic.AtomicLong CONTROLLED_VISITS = new java.util.concurrent.atomic.AtomicLong();

	/**
	 * Tells the world whether any world of the tree it was evaluated in may keep apart a statement with a triple term; set by {@link Permeation#evaluate} for the state of
	 * the tree it evaluates. When none does, {@link #controlled()} is the core and visits no donor.
	 */
	void tripleTermsPossible(boolean possible) {
		this.tripleTermsPossible = possible;
		this.controlled = null;
	}

	/**
	 * The statements with a triple term that this world keeps apart and that the controls read ({@link #controlled()}): none for the reality, the ignored axioms and the opaque components of a reification.
	 *
	 * @return a graph nobody writes, empty when there are none
	 */
	synchronized Graph tripleTerms() {
		if (tripleTerms == null) {
			tripleTerms = GraphFactory.createDefaultGraph();
			if (!isReality() && extras != null) {
				extras.find().filterKeep(this::isTripleTermApart).forEachRemaining(tripleTerms::add);
			}
		}
		return tripleTerms;
	}

	/** Whether a statement of this world, in the world below the reality, is one of the triple-term statements that the controls read. */
	boolean isTripleTermApart(Triple t) {
		return (t.getSubject().isNodeTriple() || t.getObject().isNodeTriple()) && !isOpaqueReificationPart(t) && !IgnoredAxioms.isIgnored(t);
	}

	/**
	 * How deep the occurrence is in the tree it was built in.
	 *
	 * @return the contexts above it: 0 for the reality, 1 for a world cited in the reality, and so on
	 */
	int depth() {
		int depth = 0;
		for (DecWorld above = context; above != null; above = above.context) {
			depth++;
		}
		return depth;
	}

	/**
	 * Lists every occurrence below this one, at any depth, each once: an occurrence that several contexts share ({@link WorldRegistry}) is listed the first time it is reached.
	 * The levels that are not built ({@link #lazyLevel()}) are not built for it: {@link #allDescendants()} does.
	 *
	 * @return the descendants, depth first, in id order
	 */
	List<DecWorld> descendants() {
		List<DecWorld> all = new ArrayList<>();
		collectDescendants(all, Collections.newSetFromMap(new IdentityHashMap<>()));
		return Collections.unmodifiableList(all);
	}

	private void collectDescendants(List<DecWorld> all, Set<DecWorld> seen) {
		for (DecWorld child : new ArrayList<>(children.values())) {
			if (seen.add(child)) {
				all.add(child);
				child.collectDescendants(all, seen);
			}
		}
	}

	/**
	 * Describes the occurrence for the log.
	 *
	 * @return the internal id and the type; for logs only
	 */
	@Override
	public String toString() {
		return id + " " + types;
	}
}
