/*
 * SPDX-License-Identifier: MIT
 * WorldRegistry.java - builds the worlds of every context from the declared data.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.graph.GraphFactory;

import org.w3id.conjectures.Citations.Citation;

/**
 * The registry of the worlds, per context. Starting from the declared reality it reads the governing statements
 * (their type and direction are the global {@link Declarations}) and the direct type declarations
 * ({@code :g a dec:epistemicWorld}, local to the context where they are found), and creates the worlds they cite.
 * The same is done inside every world created, at any depth, so a governing statement inside a world creates a world
 * in that context. The rules, from the decisions of docs/architettura.md:
 *
 * <ul>
 * <li>identity of a named world is content plus context: in one context a content is one world however many attributions cite it
 * (its types are all the types its attributions give it); in another context it is another, independent
 * occurrence (a counterpart) built again from the declared content;</li>
 * <li>the worlds without a name are the exception: all the contents cited with the same actor
 * and the same predicate in one context, as triple terms or as reifications, form one world ("Alice's beliefs in
 * the reality"), and the inference goes across them; its types are all the types of its citations;</li>
 * <li>a named graph exists in the reality even if nobody cites it (it then has the default type, verbatim);
 * a world without a name (a triple term, a complete reification) exists as long as a governing statement cites it
 * (it disappears with the last statement that cites a content of it);</li>
 * <li>circles are recognised before any counterpart is built, on the graph of the citations between the named graphs (an
 * arc from A to B when A cites B, either in the content it declares or in the content it receives by permeation, which
 * depends on the types: a conjectural world receives the reality, so it cites what the reality cites; the reality is
 * only the root): the groups of worlds that cite each other are the strongly connected components of more than one
 * world, and the worlds that cite themselves. Along
 * a chain of contexts, a citation of a world of the same group as the citing world is expanded as usual once (Harald
 * cites Gazette: GazetteFromHarald is an ordinary counterpart); the next citation inside the group (in
 * GazetteFromHarald, the citation of Harald) gives a circular counterpart: it is shown as declared, with no
 * inference and no permeation either way, and nothing below it is built. The named graphs of the reality's context
 * are never circular: they are evaluated as usual, wherever they are in a group;</li>
 * <li>a world receives attributions by permeation as well as declaring them, and a received attribution is read exactly as a declared one
 * (decision of the user of 2026-12-05, PM-7-388-1, which supersedes PM-60-1 and PM-68-3 where they made a received citation not give): it gives a counterpart in
 * the context of the world that receives it, with the same types, which make the world give as those of a written one, and a circle that the received citations close
 * is a circle as if they were written. A conjectural world that receives {@code :Alice :supposes :c1} from the reality has a counterpart of c1 (its own
 * c1FromC1, an ordinary counterpart: a world speaks of a counterpart of itself, never of itself), and inside it the same
 * citation is circular. The reality reads what it receives from the epistemic and shared worlds as written ({@code ReceivedCitations#applyReceivedByReality}, in the same pass),
 * except what leads back into a circle the donor is in ({@link #closesCircle}); {@link Discovery} writes only what the inference derived.</li>
 * </ul>
 *
 * <p>Triple terms and reifications are recognised in every context, at any depth. What a statement cites is read by
 * {@link Citations}, the groups of worlds that cite each other are found by {@link CitationCircles}; this class builds the
 * tree of the worlds and links the permeation between them.
 *
 * <p>State: the declarations, the named graphs, the reader of the citations, the circles found and their messages, and the
 * union of the epistemic worlds when the default graph is not epistemic; one
 * instance per evaluation pass, created by {@link Evaluation}. Nothing static. Realises the decisions "identità dei mondi",
 * "precedenza dei tipi", "annidamento senza limite" and "esistenza dei mondi" of docs/architettura.md.
 */
final class WorldRegistry {
	private static final DecLog log = DecLog.of(DecLog.DATASET);
	private static final Node DEC_REALITY = NodeFactory.createURI(DecUtils.realityGraph);
	private static final Node DEC_DEFAULT_GRAPH = NodeFactory.createURI(DecUtils.defaultGraph);

	private final Declarations declarations;
	/** The declared named graphs, by name; read by {@link ReceivedCitations}. */
	final Map<Node, Graph> named;
	/** The citations derived in the occurrences of the worlds, which the occurrence holds as declared and no other does. */
	private final DerivedCitations derived;
	/** The time cap of the request; read by {@link ReceivedCitations}. */
	final Deadline deadline;
	/** One message per distinct citation that gives a circular counterpart (the world cited and the statement that cites it), sorted. */
	private final Set<String> circles = new TreeSet<>();
	/** The type of the default graph: epistemic, doxastic or verbatim. */
	private final String defaultGraphType;
	/** The union of the epistemic worlds, when the default graph is not epistemic (else null: the default graph is the reality); read by {@link ReceivedCitations}. */
	DecWorld epistemicUnion;
	/** {@code dec:useCounterparts} of this evaluation: whether and how the worlds are closed to identity. */
	private final UseCounterparts useCounterparts;
	/** The occurrences that every context shares ({@link SharedOccurrences}). */
	private final SharedOccurrences sharing;
	/** The names of worlds that the reality says are one world (transparency only), never changed during a pass; read by {@link ReceivedCitations}. */
	final WorldAliases aliases;
	/** What the declared data cite and the declared content of a world by name, built by {@link #build}; read by {@link ReceivedCitations}. */
	Citations citations;
	/** The statements the reality reads as declared from what it receives ({@link ReceivedCitations}); {@link Discovery} does not write them again. */
	final Set<Triple> readByReality = new HashSet<>();
	/** The groups of worlds that cite each other, found by {@link #build} before any counterpart is built. */
	private CitationCircles groups;
	/**
	 * What a named graph cites, read once for every occurrence of it: the statements of a graph and the owner that reads them give the same citations in
	 * every context that cites the graph (the reading is a function of the statement and the owner), and a declared graph is never written. The
	 * occurrences of a graph are many (a counterpart for each context that cites it) and the graphs are few.
	 */
	private final Map<Graph, Map<Node, List<Found>>> citedByGraph = new IdentityHashMap<>();
	/** What happened to the tree since {@link ReceivedCitations#apply} last looked: worlds created, contexts whose children or types changed, worlds that hold more statements to give. */
	final List<DecWorld> pendingNew = new ArrayList<>();
	final Set<DecWorld> pendingLink = new LinkedHashSet<>();
	final Set<DecWorld> pendingOwn = new LinkedHashSet<>();
	/** The reading of what the worlds receive, which finishes the tree. */
	private final ReceivedCitations received;
	/** What {@link #reuse} took the tree from. */
	/** What the answer says about the counterparts in the tree this one copied (not the tree: the registry of an evaluation must not hold the evaluation before it, which holds the one before). */
	private Graph reusedCounterpartView;
	private boolean reused;
	/** Whether the occurrences that several contexts share are still alike once the tree is built ({@link SharedOccurrences#holds}). */
	private boolean sharingHolds = true;
	/** Whether the levels of the conjectural worlds that are only what the reality cites are made when asked for ({@link #lazyLevelOf}). */
	private boolean lazyNested;
	/** The reality of the tree, for the levels that are made later. */
	private DecWorld lazyRoot;
	private final Object levelLock = new Object();
	private boolean building;
	/** The levels deferred in this tree, built or not. */
	private final List<LazyLevel> levels = new ArrayList<>();
	/** Who is told of the occurrences a level makes: the permeation, which has to know them before it can compute them. */
	private java.util.function.BiConsumer<DecWorld, List<DecWorld>> onLevelBuilt = (container, made) -> { };
	/** Who is told that a level is built and its world is an ordinary context again: the controls that kept something to do for it ({@link NestedQualifications#whenBuilt}). */
	private java.util.function.Consumer<DecWorld> afterLevel = container -> { };
	/** What the statements a world receives are, once for the round of the fixed point: the ones that are plain ({@link #lazyPart}). */
	private final Map<Set<Triple>, Map<Set<String>, Set<Triple>>> plain = new IdentityHashMap<>();
	private final Map<Graph, Boolean> clean = new IdentityHashMap<>();
	private final Map<Node, Boolean> reaches = new HashMap<>();
	private final Map<Graph, Boolean> allowed = new IdentityHashMap<>();
	private Boolean contextsFree;

	/**
	 * Creates the registry for one evaluation.
	 *
	 * @param declarations the global declarations, read from the reality
	 * @param named the declared named graphs, by name
	 * @param defaultGraphType the type of the default graph: {@code epistemic}, {@code doxastic} or {@code verbatim}
	 * @param useCounterparts the effective {@code dec:useCounterparts}
	 * @param derived what the earlier passes derived in each occurrence, read as declared there
	 * @param aliases the names of worlds that the earlier passes found to be one world
	 * @param share whether the worlds that receive nothing and cite the same in every context are one occurrence for all of them ({@link SharedOccurrences#mayShare})
	 * @param deadline the time cap of the request, checked at every context expanded
	 */
	WorldRegistry(Declarations declarations, Map<Node, Graph> named, String defaultGraphType, UseCounterparts useCounterparts,
			DerivedCitations derived, WorldAliases aliases, boolean share, Deadline deadline) {
		this(declarations, named, defaultGraphType, useCounterparts, derived, aliases, share ? SharedOccurrences.Sharing.on() : SharedOccurrences.Sharing.off(), deadline);
	}

	/**
	 * Creates the registry for one evaluation, with the sharing of occurrences an evaluation decided ({@link SharedOccurrences.Sharing#of}).
	 *
	 * @param sharing which occurrences several contexts share
	 */
	WorldRegistry(Declarations declarations, Map<Node, Graph> named, String defaultGraphType, UseCounterparts useCounterparts,
			DerivedCitations derived, WorldAliases aliases, SharedOccurrences.Sharing sharing, Deadline deadline) {
		this.sharing = new SharedOccurrences(this, sharing);
		this.derived = derived;
		this.aliases = aliases;
		this.useCounterparts = useCounterparts;
		this.deadline = deadline;
		this.defaultGraphType = defaultGraphType;
		this.declarations = declarations;
		this.named = named;
		this.received = new ReceivedCitations(this, declarations);
	}

	/**
	 * The citations that give a circular counterpart, one message for each distinct citation; the dataset exposes them through
	 * {@link DecDataset#getCircles()}.
	 *
	 * @return the messages, empty when there was no circle
	 */
	List<String> circles() {
		// the circular counterparts that the levels not built would make are part of the answer: they are made now
		if (levels.stream().anyMatch(level -> !level.isBuilt()) && lazyRoot != null) {
			lazyRoot.allDescendants();
		}
		return List.copyOf(circles);
	}

	/**
	 * Builds the reality and, below it, every world of every context, with the permeation links between them.
	 * Called once per evaluation, first thing after the declarations are read.
	 *
	 * @param reality the declared default graph
	 * @return the reality occurrence, the root of the tree of worlds
	 */
	DecWorld build(Graph reality) {
		citations = new Citations(declarations, named, aliases, reality);
		boolean mentionsShared = SharedOccurrences.mentionsShared(reality, named);
		sharing.sharedDeclared(mentionsShared);
		groups = new CitationCircles(declarations, named, derived, aliases, citations, defaultGraphType, deadline);
		long circlesStart = EvaluationStats.start();
		EvaluationStats.mark("begin circles");
		groups.find(reality);
		EvaluationStats.current().add(EvaluationStats.Phase.CIRCLES, circlesStart);
		boolean epistemicDefault = "epistemic".equals(defaultGraphType);
		// the root is the default graph, a world of the configured type; when that type is epistemic the default graph is
		// also dec:reality; otherwise it is named dec:defaultGraph in the diagnoses, and dec:reality is the separate union
		// of the epistemic worlds
		DecWorld root = new DecWorld("R", DecWorld.Kind.REALITY, null, epistemicDefault ? DEC_REALITY : DEC_DEFAULT_GRAPH, reality);
		root.attribute(defaultGraphType, false, null);
		if (!epistemicDefault) {
			epistemicUnion = new DecWorld("U", DecWorld.Kind.REALITY, null, DEC_REALITY, GraphFactory.createDefaultGraph());
			epistemicUnion.attribute("epistemic", false, null);
		}
		Diagnostics.current().watch(root);
		lazyRoot = root;
		EvaluationStats.mark("begin expand");
		expand(root);
		// existence of the worlds: a named graph is a world even if no statement cites it (default type: verbatim)
		for (Map.Entry<Node, Graph> graph : named.entrySet()) {
			Node rep = aliases.canon(graph.getKey());
			DecWorld world = root.children().get(Citations.key(rep));
			if (world == null) {
				world = addChild(root, new Citation(Citations.key(rep), rep, null, graph.getKey(), "verbatim", false, null, null));
				world.attribute("verbatim", false, null);
				world.markUncited();
				expand(world);
			} else {
				// another name of a world that is one with it: the world answers to both
				world.addOrigin(graph.getKey());
			}
		}
		EvaluationStats.mark("begin received");
		received.apply(root);
		EvaluationStats.mark("end first apply");
		while (typeWhatIsCitedBelow(root)) {
			// the new type changes who gives to whom (a doxastic world receives the shared ones), and what it receives can cite more worlds
			received.apply(root);
			EvaluationStats.mark("end another apply");
		}
		received.forgetUnions();
		EvaluationStats.mark("begin holds");
		sharingHolds = sharing.holds(root, mentionsShared, !circles.isEmpty());
		EvaluationStats.mark("end holds");
		circles.forEach(log::info);
		return root;
	}

	/**
	 * Whether the tree that {@link #build} made can be used: the occurrences that several contexts share are still the same for every one of them. When not (the worlds
	 * that a context received declared a shared world above an occurrence that was already made), the evaluation builds the tree again with a registry that shares
	 * nothing.
	 *
	 * @return true unless the tree has to be built again without shared occurrences
	 */
	boolean sharingHolds() {
		return sharingHolds;
	}

	/**
	 * The graphs whose shared occurrence has a circular counterpart below it, which a new tree must make for every path ({@link SharedOccurrences#holds}).
	 *
	 * @return the keys of the graphs, empty when the tree holds or the occurrences are not shared for another reason
	 */
	Set<String> circularBelowShared() {
		return sharing.circularBelow();
	}

	/** @return the citations of this tree that found the occurrence they cite made already by another context ({@link SharedOccurrences#hits}) */
	int sharedCitations() {
		return sharing.hits();
	}

	/** @return the graphs whose occurrences are one for every path because a circular counterpart lies below them ({@link SharedOccurrences#unshared}) */
	int unsharedGraphs() {
		return sharing.unshared();
	}

	/**
	 * Gives a type to the graphs that a cognitive predicate cites only inside a world: they are cognitive
	 * worlds in the reality too, and doxastic at least; verbatim only if every citation of them says so (a verbatim predicate). A graph that no
	 * statement cites in any world stays untyped, as a plain graph.
	 *
	 * @param root the reality, with its tree built
	 * @return whether some graph got its type now
	 */
	private boolean typeWhatIsCitedBelow(DecWorld root) {
		Map<String, String> cited = new HashMap<>();
		Set<DecWorld> top = Collections.newSetFromMap(new IdentityHashMap<>());
		top.addAll(root.children().values());
		for (DecWorld below : root.descendants()) {
			if (!top.contains(below) && below.kind() == DecWorld.Kind.NAMED) {
				String key = Citations.key(aliases.canon(below.origins().iterator().next()));
				cited.merge(key, below.types().contains("verbatim") && below.types().size() == 1 ? "verbatim" : "doxastic", (a, b) -> "doxastic".equals(a) || "doxastic".equals(b) ? "doxastic" : "verbatim");
			}
		}
		boolean typed = false;
		for (Map.Entry<String, DecWorld> child : root.children().entrySet()) {
			DecWorld world = child.getValue();
			String type = cited.get(child.getKey());
			if (type != null && world.kind() == DecWorld.Kind.NAMED && !world.isCited()) {
				world.markCited();
				world.attribute(type, true, null);
				if (world.isHeld() && DecUtils.infers(world.types())) {
					expand(world);
				}
				typed = true;
			}
		}
		return typed;
	}

	/**
	 * What the tree to keep for the next evaluation is, or null when it is not worth keeping or could not be used: only a tree of the first pass
	 * is kept (the data of a later pass hold what the discovery derived, which the next evaluation does not know), and not with transparency of
	 * names (the aliases are found by the discovery and change what a citation cites).
	 *
	 * @param root the tree this registry built
	 * @param reality the declared default graph of the evaluation
	 * @param named the declared named graphs of the evaluation
	 * @param firstPass whether the evaluation ended at its first pass
	 * @param counterpartView what the answer says about the counterparts of this tree
	 * @return what to keep, or null
	 */
	KeptTree keep(DecWorld root, Graph reality, Map<Node, Graph> named, boolean firstPass, Graph counterpartView) {
		// a tree with levels that are not built cannot be copied: the levels read the state of this registry
		return firstPass && aliases == WorldAliases.none() && derived.isEmpty() && levels.stream().allMatch(LazyLevel::isBuilt)
			? new KeptTree(this, root, epistemicUnion, reality, named, declarations, defaultGraphType, useCounterparts, counterpartView) : null;
	}

	/**
	 * The evaluation whose tree this registry copied.
	 *
	 * @return what the evaluation whose tree {@link #reuse} copied said about the counterparts, or null if the tree was built
	 */
	Graph reusedCounterpartView() {
		return reused ? reusedCounterpartView : null;
	}

	/**
	 * The tree of the evaluation before, copied, when this evaluation would build the same one ({@link KeptTree}). The circles and the reader of the citations are the ones
	 * of the evaluation before.
	 *
	 * @param kept what the evaluation before left, or null
	 * @param reality the declared default graph of this evaluation
	 * @return the root of the copy, with the donors linked, or null when the tree has to be built (this registry is then not changed)
	 */
	DecWorld reuse(KeptTree kept, Graph reality) {
		if (kept == null || aliases != WorldAliases.none() || !derived.isEmpty()) {
			return null;
		}
		KeptTree.Copy copy = kept.copyFor(declarations, named, defaultGraphType, useCounterparts, reality);
		if (copy == null) {
			return null;
		}
		WorldRegistry before = kept.registry();
		citations = before.citations;
		groups = before.groups;
		circles.addAll(before.circles);
		readByReality.addAll(before.readByReality);
		epistemicUnion = copy.epistemicUnion();
		Diagnostics.current().watch(copy.root());
		EvaluationStats.current().treeReused();
		reusedCounterpartView = kept.counterpartView();
		reused = true;
		return copy.root();
	}

	/**
	 * The world that stands for dec:reality: the default graph when it is epistemic, otherwise the union of the epistemic
	 * worlds, which is never shown as a graph and only gives content to the conjectural worlds and a world to
	 * disagree with. Call after {@link #build}.
	 *
	 * @param root the default graph returned by {@link #build}
	 * @return the reality world
	 */
	DecWorld realityWorld(DecWorld root) {
		return epistemicUnion != null ? epistemicUnion : root;
	}

	/**
	 * The union of the epistemic worlds, which the permeation must evaluate together with the other worlds.
	 *
	 * @return the union when the default graph is not epistemic, else null
	 */
	DecWorld epistemicUnion() {
		return epistemicUnion;
	}

	/** The owner of the worlds a context cites: the reality for the reality, the graph name for a named world, for a world without a name the owner it was cited under (the owner of its context unless a received statement made it). */
	Node ownerOf(DecWorld context) {
		DecWorld owner = context;
		while (owner.kind() == DecWorld.Kind.ANONYMOUS) {
			if (owner.readUnder() != null) {
				return owner.readUnder();
			}
			owner = owner.context();
		}
		return owner.isReality() ? Citations.REALITY_OWNER : aliases.canon(owner.origins().iterator().next());
	}

	/**
	 * Creates the worlds cited by the statements that {@code context} declares, then expands each of them in turn, so a
	 * governing statement is recognised at any depth. Inside a world that is itself the first step into its own group of
	 * circular citations ({@link CitationCircles#find}), a citation of a world of the group gives a circular counterpart, which is
	 * not expanded. Neither is a verbatim world: it is the triples as written and its citations are not followed ({@link DecWorld#isHeld}).
	 * The statements that a world receives are read afterwards, by {@link ReceivedCitations#apply}.
	 */
	void expand(DecWorld context) {
		cap().check();
		// a verbatim world is the triples as written and the citations in it are not followed: it is built again if it gets a type that infers
		context.hold(!context.isReality() && !context.types().isEmpty() && !DecUtils.infers(context.types()));
		if (context.isHeld()) {
			return;
		}
		List<DecWorld> created = new ArrayList<>();
		Node owner = ownerOf(context);
		List<Found> found = context.kind() == DecWorld.Kind.NAMED ? citedByGraph.computeIfAbsent(context.declared(), g -> new HashMap<>())
			.computeIfAbsent(owner, o -> citedBy(context, o)) : citedBy(context, owner);
		cite(context, found, false, created);
		// expansion is deferred until the types of this context are final, and goes one context deeper per world
		for (DecWorld world : created) {
			expand(world);
		}
	}

	/** The citations of the statements a context declares, read under an owner. */
	private List<Found> citedBy(DecWorld context, Node owner) {
		List<Found> found = new ArrayList<>();
		for (Triple t : context.declared().find().toList()) {
			for (Citation citation : citations.of(t, owner)) {
				found.add(new Found(t, citation));
			}
		}
		return found;
	}

	/** A citation with the statement it was found in. */
	record Found(Triple statement, Citation citation) {
	}

	/**
	 * Applies the citations found in the statements of {@code context}, declared or received: creates the worlds they cite in
	 * this context (circular if it is the second step into their group) or finds them, and gives each the type of its
	 * citations. Whether a world is circular is decided on all the citations of the call that cite it together, so it does not
	 * depend on the order the statements are read in.
	 *
	 * @param context the world whose content holds the statements
	 * @param found the citations and their statements
	 * @param received whether the statements are ones the context receives, not ones it declares
	 * @param created receives the worlds that are new, or that have new content, and have to be expanded
	 * @return whether the tree grew: a new world, a new type for a world already there, or new content for one without a name
	 */
	boolean cite(DecWorld context, List<Found> found, boolean received, List<DecWorld> created) {
		// the circles are the ones the data write for what the world declares, and the ones the data write with what the world receives for what it receives: a statement
		// that a world receives closes a circle exactly as the same statement written in the world does
		Node owner = ownerOf(context);
		found = withoutWrittenCircles(context, owner, found);
		Integer circle = circleOf(context, received);
		// the context is a world of a group cited inside a world of the same group: a second step would be a circular counterpart
		boolean secondStep = circle != null && circle.equals(circleOf(context.context(), received));
		Set<String> circular = new HashSet<>();
		if (secondStep) {
			for (Found f : found) {
				if (circle.equals(groupOf(Citations.modelNode(owner, f.citation()), received))) {
					circular.add(f.citation().key());
				}
			}
		}
		SharedOccurrences.Batch batch = sharing.batch(context, found, received);
		boolean grew = false;
		for (Found f : found) {
			Citation citation = f.citation();
			if (context.isReality() && citation.name() == null && groups.closesForReality(f.statement())) {
				circles.add("circular attribution dropped: " + citation.origin() + " cited by " + f.statement()
					+ " is a circular counterpart in the reality, which reads it through the world of the circle that gives it: shown as declared");
				continue;
			}
			// the guard of the chain of names is for what the model of the circles cannot see (a world without a name, a citation written in the chain above)
			boolean isCircular = circular.contains(citation.key()) || reenters(context, citation);
			DecWorld world = context.builtChildren().get(citation.key());
			if (world == null) {
				if (!isCircular && sharing.applies(batch, citation, owner)) {
					world = sharing.intern(context, citation, batch, created);
				} else {
					world = addChild(context, citation);
					if (isCircular) {
						world.markCircular();
					} else {
						created.add(world);
					}
				}
				grew = true;
			} else if (world.isInterned() && !world.types().contains(citation.type())) {
				// a type that the other contexts do not give to the world: this context has an occurrence of its own
				world = sharing.fork(context, citation, world);
				created.add(world);
				grew = true;
			}
			if (isCircular) {
				String cited = citation.name() != null ? citation.name().toString() : citation.origin().toString();
				// a graph that cites itself is the graph itself citing itself: there is no circular counterpart, the citation is only not followed again; the same for a
				// world without a name that cites its own form
				boolean itself = citation.name() != null && context.kind() == DecWorld.Kind.NAMED && context.origins().contains(citation.name())
					|| citation.name() == null && context.kind() == DecWorld.Kind.ANONYMOUS && context.origins().contains(citation.origin());
				circles.add("circular attribution dropped: " + cited + " cited by " + f.statement()
					+ (itself ? " is the graph itself, not followed again" : " is a circular counterpart, shown as declared"));
			}
			world.addOrigin(citation.origin());
			if (useCounterparts != UseCounterparts.AUTO && citation.content() != null && !citation.origin().isNodeTriple()) {
				// the classic reification is opaque, as the triple term is, with true and with false: its components stay as declared in the context
				// that cites it (with false the identity of the context is applied to the world it cites, not to the components)
				context.keepReificationApart(citation.origin());
				pendingOwn.add(context);
			}
			if (citation.content() != null && !world.declared().contains(citation.content())) {
				// a world without a name grows with every content cited under its actor and predicate; the registry
				// builds the graph before any evaluation, and nothing writes to it afterwards. New content can cite new worlds
				world.declared().add(citation.content());
				pendingOwn.add(world);
				grew = true;
				if (!world.isCircular() && !created.contains(world)) {
					created.add(world);
				}
			}
			int known = world.types().size();
			world.attribute(citation.type(), citation.governing(), citation.statement());
			grew |= world.types().size() != known;
			if (world.isHeld() && DecUtils.infers(world.types()) && !created.contains(world)) {
				created.add(world);
			}
		}
		if (grew) {
			pendingLink.add(context);
		}
		return grew;
	}

	/**
	 * The citations of a context without the ones that close a circle with a negation written in the worlds (decision of the user of 2026-12-15 on the liar of two
	 * worlds, PM-9-554-1; a delusional citation inside a group of citations that the worlds write, the barber):
	 * such a citation is not evaluated, so the world it cites gets no type, no counterpart and no controls from it, and what that world contains does not rise through it. The
	 * statement stays in the graph of the context as it is written, and the worlds of the circle are told circular by {@link WrittenCircles}. The messages of the circles say it.
	 * What a world receives from a donor of the circle is not read either, whoever receives it (the reality included). Costs nothing when no circle is suspended
	 * ({@link CitationCircles#hasWrittenCircles}).
	 */
	private List<Found> withoutWrittenCircles(DecWorld context, Node owner, List<Found> found) {
		if (!groups.hasWrittenCircles()) {
			return found;
		}
		Node from = nodeOf(context);
		List<Found> evaluated = new ArrayList<>(found.size());
		for (Found f : found) {
			Citation citation = f.citation();
			Node to = Citations.modelNode(owner, citation);
			// what a world receives from a world of the circle is not read either: the reality that knows a world of the circle would otherwise read its citation as its own
			if (!(from != null && groups.isWrittenArc(from, f.statement(), to)) && !(!context.declared().contains(f.statement()) && groups.isSuspendedStatement(f.statement(), to))) {
				evaluated.add(f);
				continue;
			}
			String cited = citation.name() != null ? citation.name().toString() : citation.origin().toString();
			boolean itself = citation.name() != null && context.kind() == DecWorld.Kind.NAMED && context.origins().contains(citation.name())
				|| citation.name() == null && context.kind() == DecWorld.Kind.ANONYMOUS && context.origins().contains(citation.origin());
			circles.add("circular attribution dropped: " + cited + " cited by " + f.statement()
				+ (itself ? " is the graph itself, not followed again" : " is part of a circle with a negation written in the worlds, not evaluated"));
		}
		return evaluated;
	}

	/**
	 * Whether an occurrence is a world of a suspended circle: a graph with a name in a group of written citations that holds a negation, wherever it is cited.
	 *
	 * @param world an occurrence
	 * @return true if its graph is a member of a suspended circle
	 */
	boolean onWrittenCircle(DecWorld world) {
		return world.kind() == DecWorld.Kind.NAMED && groups.isSuspended(aliases.canon(world.origins().iterator().next()));
	}

	/** Whether some circle is suspended: when not, the answer has no circular mark to add ({@link WrittenCircles}). */
	boolean hasWrittenCircles() {
		return groups.hasWrittenCircles();
	}

	/** The model node of an occurrence: the name of its graph, or the node of the form of a world without a name that is in a group; null for the reality and for a world outside the groups. */
	private Node nodeOf(DecWorld world) {
		if (world.isReality()) {
			return null;
		}
		if (world.kind() == DecWorld.Kind.NAMED) {
			return aliases.canon(world.origins().iterator().next());
		}
		Node owner = world.readUnder() != null ? world.readUnder() : ownerOf(world.context());
		for (Node form : world.origins()) {
			Node node = Citations.modelNode(owner, form);
			if (groups.isSuspended(node)) {
				return node;
			}
		}
		return null;
	}

	/** Whether the world a citation cites is in no group of circular citations, declared or received: the occurrences of the groups depend on the chain they are in. */
	boolean outsideTheCircles(Node owner, Citation citation) {
		Node node = Citations.modelNode(owner, citation);
		return groups.groupOf(node) == null && groups.declaredGroupOf(node) == null;
	}

	/**
	 * Whether a citation would make the world that is already twice in the chain of contexts (the context included) appear a third time: the second
	 * step into a circle, the same stop as {@link CitationCircles}, which the model of the circles cannot give for what the reality reads from the
	 * worlds that give to it and then hands down to a conjecture, when the form of a world without a name is read under another owner than the one the
	 * model has for it. It only closes what the model did not see: a world that the model has in a group is already circular here.
	 */
	private boolean reenters(DecWorld context, Citation citation) {
		boolean anonymous = citation.name() == null;
		int seen = 0;
		for (DecWorld world = context; world != null && !world.isReality(); world = world.context()) {
			if (anonymous == (world.kind() == DecWorld.Kind.ANONYMOUS) && world.origins().contains(citation.origin())
				&& (!anonymous || Objects.equals(world.readUnder(), citation.owner()))) {
				seen++;
			}
		}
		return seen >= 2;
	}

	/**
	 * Whether the reality already read a statement as declared, from what it receives, while the registry was built.
	 *
	 * @param t a citing statement
	 * @return true if the worlds it cites are already worlds of the reality
	 */
	boolean readByReality(Triple t) {
		return readByReality.contains(t);
	}

	/**
	 * Whether the reality gets no world from a citing statement because it would be the second step inside a circle (decision of the
	 * user of 2026-11-27): see {@link CitationCircles#closesForReality}.
	 *
	 * @param t a citing statement
	 * @return true if it makes no world in the reality
	 */
	boolean closesCircle(Triple t) {
		return groups.closesForReality(t);
	}

	/**
	 * Whether a statement, read in the context of a world, makes something new there: a world that is not there yet, or a type the
	 * world does not have ({@link Discovery} asks it of the statements that the inference derived).
	 *
	 * @param context the world whose context reads the statement
	 * @param t a statement with the shape of a citation
	 * @return true if some citation of the statement is new in the context
	 */
	boolean makesSomethingNew(DecWorld context, Triple t) {
		boolean adds = false;
		Node owner = ownerOf(context);
		Node from = groups.hasWrittenCircles() ? nodeOf(context) : null;
		for (Citation citation : citations.of(t, owner)) {
			if (from != null && groups.isWrittenArc(from, t, Citations.modelNode(owner, citation))) {
				// a citation of a circle written in the worlds is not evaluated, so it never makes anything new
				continue;
			}
			DecWorld child = context.builtChildren().get(citation.key());
			adds |= child == null || !child.types().contains(citation.type());
		}
		return adds;
	}

	/**
	 * The group of citations a world belongs to, or null (the reality, a world outside any group, no world). A world without a name
	 * belongs to the group of any of the forms it is cited with.
	 */
	private Integer circleOf(DecWorld world, boolean received) {
		if (world == null || world.isReality()) {
			return null;
		}
		if (world.kind() == DecWorld.Kind.NAMED) {
			return groupOf(aliases.canon(world.origins().iterator().next()), received);
		}
		Node owner = world.readUnder() != null ? world.readUnder() : ownerOf(world.context());
		for (Node form : world.origins()) {
			Integer group = groupOf(Citations.modelNode(owner, form), received);
			if (group != null) {
				return group;
			}
		}
		return null;
	}


	/** The group of a node of the model: with the received citations when they are what is being read, else on the statements that are declared only. */
	private Integer groupOf(Node node, boolean received) {
		return received ? groups.groupOf(node) : groups.declaredGroupOf(node);
	}

	/**
	 * Creates the occurrence of a cited world in a context. The id is the id of the context plus the key of the
	 * content, which is what makes the same graph cited in another context another, independent world; the content is
	 * the declared graph (shared, read-only) or the single triple of a world without a name.
	 */
	DecWorld addChild(DecWorld context, Citation citation) {
		DecWorld world = createChild(context, citation, context.id() + "/" + citation.key());
		context.builtChildren().put(citation.key(), world);
		pendingNew.add(world);
		return world;
	}

	/** Makes the occurrence of a cited world with the given id, which no context holds yet. */
	DecWorld createChild(DecWorld context, Citation citation, String id) {
		boolean anonymous = citation.name() == null;
		Graph content;
		if (anonymous) {
			content = GraphFactory.createDefaultGraph();
			content.add(citation.content());
			Diagnostics.current().copy(1);
		} else {
			Graph declared = citations.graphOf(citation.name());
			content = declared != null ? declared : GraphFactory.createDefaultGraph();
			Graph own = derived.of(id);
			if (own != null) {
				// what the inference derived in this occurrence is declared here and in no other occurrence of the graph
				Graph union = GraphFactory.createDefaultGraph();
				content.find().forEachRemaining(union::add);
				own.find().forEachRemaining(union::add);
				content = union;
				Diagnostics.current().copy(union.size());
			}
		}
		DecWorld world = new DecWorld(id, anonymous ? DecWorld.Kind.ANONYMOUS : DecWorld.Kind.NAMED, context, citation.origin(), content);
		world.readUnder(citation.owner());
		return world;
	}
	// ---- the levels that are made when asked for ----

	/**
	 * Says whether the levels of the conjectural worlds that are only what the reality cites are made when asked for; {@link Evaluation} sets it before the tree is built, from the
	 * option {@code dec.opt.lazyNested} and from what the data allow ({@link LazyLevel}).
	 *
	 * @param on true to defer the levels
	 */
	void lazyNested(boolean on) {
		this.lazyNested = on;
	}

	/**
	 * Says who has to know the occurrences a level makes when it is built (the permeation).
	 *
	 * @param listener receives the world whose level was built and the occurrences made, with their donors linked
	 */
	void onLevelBuilt(java.util.function.BiConsumer<DecWorld, List<DecWorld>> listener) {
		this.onLevelBuilt = listener;
	}

	/**
	 * Says who has to be told when the level of a world has been built, and the world is an ordinary context.
	 *
	 * @param listener receives the world
	 */
	void afterLevel(java.util.function.Consumer<DecWorld> listener) {
		this.afterLevel = listener;
	}

	/** Tells that a level is built; called by {@link LazyLevel#build}. */
	void levelDone(DecWorld world) {
		afterLevel.accept(world);
	}

	/** @return the levels that were deferred in this tree, built or not */
	int levelCount() {
		return levels.size();
	}

	/** @return whether the tree has levels that nobody asked for */
	boolean hasPendingLevels() {
		return levels.stream().anyMatch(level -> !level.isBuilt());
	}

	/** The time cap of the construction: the one of the request, and none for a level built when an answer asks for it (the request that built the tree is over). */
	Deadline cap() {
		return building ? Deadline.NONE : deadline;
	}

	/** The lock of the construction of the levels: one level is built at a time. */
	Object levelLock() {
		return levelLock;
	}

	/**
	 * The statements a world receives whose worlds can be made when asked for. A conjectural world (the only type that receives its context) that is a named graph, not circular, not
	 * held, whose declared content cites nothing and holds nothing of DEC, receives citing statements, and some of them are <em>plain</em>: each cites only named worlds, as doxastic,
	 * conjectural or verbatim, that are worlds of the reality cited by a statement (no new world, no new type there, nothing that rises to the world, no world without a name), is
	 * not a delusional predicate, and leads to no circle that a world every context shares would have below it. What the plain statements make is the level of the world that does not need
	 * to be there: the worlds they cite cite nothing the reality does not cite, so what the tree and the answers say about the others does not depend on it (no declaration read by the
	 * discovery: {@link LazyLevel#schemaCannotDeriveCitations}; the circles it would make are made when asked for, {@link #circles}; what the worlds below declare delusional is read when
	 * the level is built, {@link NestedQualifications#whenBuilt}). The other statements (a world the conjecture writes or receives from a world it depends on) make their worlds as ever,
	 * and a plain statement that cites a world that one of them cites is not plain, so the worlds of the two parts are never the same.
	 *
	 * @param world a world of the tree
	 * @param receivedStatements what it receives of the citing statements
	 * @return the plain statements, which the level is made of when it is built; empty when the level is not deferred
	 */
	Set<Triple> lazyPart(DecWorld world, Set<Triple> receivedStatements) {
		if (!lazyNested || world.isReality() || world.kind() != DecWorld.Kind.NAMED || world.isCircular() || world.isHeld() || world.isInterned() || world.hasOpaqueReifications()
			|| world.types().size() != 1 || !world.hasType("conjectural") || receivedStatements == null || receivedStatements.isEmpty()) {
			return Set.of();
		}
		if (!remainderAllowed(world.declared()) || groups.hasWrittenCircles() || !derived.isEmpty() || aliases != WorldAliases.none() || useCounterparts == UseCounterparts.FALSE) {
			return Set.of();
		}
		if (world.context().isReality() && !delusionFreeContexts()) {
			// what a world of the reality's context declares delusional about itself goes to the default graph: it is read when the controls run
			return Set.of();
		}
		Set<String> declaredKeys = declaredKeys(world);
		Map<Set<String>, Set<Triple>> byDeclared = plain.computeIfAbsent(receivedStatements, k -> new IdentityHashMap<>());
		Set<Triple> part = byDeclared.get(declaredKeys);
		if (part == null) {
			part = plainStatements(receivedStatements, world, declaredKeys);
			byDeclared.put(declaredKeys, part);
		}
		return part;
	}

	/** The keys of the worlds that the declared content of a world cites, which the world has made at once: no received statement that cites one of them is plain (it would give an old child a type). */
	private Set<String> declaredKeys(DecWorld world) {
		Graph graph = world.declared();
		Set<String> known = declaredKeysOf.get(graph);
		if (known == null) {
			known = new HashSet<>();
			Node owner = ownerOf(world);
			for (Triple t : graph.find().toList()) {
				if (citations.isCitingShape(t)) {
					for (Citation citation : citations.of(t, owner)) {
						known.add(citation.key());
					}
				}
			}
			known = known.isEmpty() ? NO_KEYS : known;
			declaredKeysOf.put(graph, known);
		}
		return known;
	}

	private static final Set<String> NO_KEYS = Set.of();
	private final Map<Graph, Set<String>> declaredKeysOf = new IdentityHashMap<>();

	/** @return how many occurrences the contexts share have been made, which tells a context that made one ({@link SharedOccurrences#intern}) */
	int sharedMade() {
		return sharing.made();
	}

	/** Forgets what was found about the citations the worlds receive: the tree has grown. */
	void levelsRoundOver() {
		plain.clear();
		contextsFree = null;
	}

	/**
	 * Whether the world a graph is the content of can have the worlds it receives made later, whatever it cites itself (which is made at once): it holds no statement of DEC that is not a
	 * type declaration of a world (a declaration of delusion names a world of its level), no component of a reification and no triple term.
	 */
	private boolean remainderAllowed(Graph graph) {
		Boolean known = allowed.get(graph);
		if (known == null) {
			known = !graph.find().filterKeep(t -> DecUtils.isDecStatement(t) && !citations.isCitingShape(t) || t.getSubject().isNodeTriple() || t.getObject().isNodeTriple()
				|| t.getPredicate().equals(DecUtils.RDF_SUBJECT) || t.getPredicate().equals(DecUtils.RDF_PREDICATE) || t.getPredicate().equals(DecUtils.RDF_OBJECT)).hasNext();
			allowed.put(graph, known);
		}
		return known;
	}

	/** Whether the declared content of a world cites nothing, holds no statement of DEC, no component of a reification and no triple term. */
	private boolean cleanContent(Graph graph) {
		Boolean known = clean.get(graph);
		if (known == null) {
			known = !graph.find().filterKeep(t -> citations.isCitingShape(t) || DecUtils.isDecStatement(t) || t.getSubject().isNodeTriple() || t.getObject().isNodeTriple()
				|| t.getPredicate().equals(DecUtils.RDF_SUBJECT) || t.getPredicate().equals(DecUtils.RDF_PREDICATE) || t.getPredicate().equals(DecUtils.RDF_OBJECT)).hasNext();
			clean.put(graph, known);
		}
		return known;
	}

	/**
	 * The plain statements among the ones a world receives ({@link #lazyPart}): the ones whose worlds are not also cited by a statement that is not plain, to the fixed point.
	 */
	private Set<Triple> plainStatements(Set<Triple> statements, DecWorld world, Set<String> declaredKeys) {
		Node owner = ownerOf(world);
		Map<Triple, List<String>> keys = new java.util.LinkedHashMap<>();
		Set<String> special = new HashSet<>(declaredKeys);
		for (Triple t : statements) {
			List<String> cited = new ArrayList<>();
			boolean plainHere = !declarations.delusionalForward().contains(t.getPredicate()) && !declarations.delusionalReverse().contains(t.getPredicate());
			for (Citation citation : citations.of(t, owner)) {
				cited.add(citation.key());
				plainHere &= isPlain(citation);
			}
			keys.put(t, cited);
			if (!plainHere) {
				special.addAll(cited);
				keys.put(t, null);
			}
		}
		// the occurrences that the contexts share are made by the first context that cites them, as in a tree made at once (the one that makes an occurrence links its donors, so which it is
		// cannot depend on the order the answers are asked in): the statements that would make one are made now
		List<Found> candidates = new ArrayList<>();
		for (Map.Entry<Triple, List<String>> entry : keys.entrySet()) {
			if (entry.getValue() != null) {
				for (Citation citation : citations.of(entry.getKey(), owner)) {
					candidates.add(new Found(entry.getKey(), citation));
				}
			}
		}
		SharedOccurrences.Batch batch = sharing.batch(world, candidates, true);
		for (Found f : candidates) {
			if (!sharing.madeAlready(batch, f.citation(), owner)) {
				special.add(f.citation().key());
				keys.put(f.statement(), null);
			}
		}
		boolean moved = true;
		while (moved) {
			moved = false;
			for (Map.Entry<Triple, List<String>> entry : keys.entrySet()) {
				if (entry.getValue() != null && entry.getValue().stream().anyMatch(special::contains)) {
					special.addAll(entry.getValue());
					entry.setValue(null);
					moved = true;
				}
			}
		}
		Set<Triple> part = new java.util.LinkedHashSet<>();
		keys.forEach((t, cited) -> {
			if (cited != null) {
				part.add(t);
			}
		});
		return part;
	}

	/** Whether a citation is plain: a named world, doxastic, conjectural or verbatim, a world of the reality that a statement cites, that leads to no circle that a world every context shares would have below it. */
	private boolean isPlain(Citation citation) {
		if (citation.name() == null || !(citation.type().equals("doxastic") || citation.type().equals("conjectural") || citation.type().equals("verbatim"))) {
			return false;
		}
		DecWorld top = lazyRoot.builtChildren().get(citation.key());
		if (top == null || !top.isCited() || top.kind() != DecWorld.Kind.NAMED) {
			return false;
		}
		// a world that every context shares, made by the first context that cites it, which would have a circular counterpart below it: whether the tree can share it is told when the
		// tree is built, and the context that makes it first may be one whose level is not built ({@link SharedOccurrences#holds})
		return citation.type().equals("conjectural") || !reachesCircle(citation.name());
	}

	/**
	 * Whether the graphs a conjectural world receives its content from (the reality, and the worlds that give to it: epistemic and shared) declare no delusion: no delusional
	 * predicate and no {@code dec:delusionalWorld} type.
	 */
	private boolean delusionFreeContexts() {
		if (contextsFree == null) {
			Node delusional = NodeFactory.createURI(DecUtils.delusionalWorld);
			List<Graph> graphs = new ArrayList<>();
			graphs.add(lazyRoot.declared());
			for (DecWorld top : lazyRoot.builtChildren().values()) {
				if (top.hasType("epistemic") || top.hasType("shared")) {
					graphs.add(top.declared());
				}
			}
			boolean free = true;
			for (Graph graph : graphs) {
				free &= !graph.contains(Node.ANY, DecUtils.RDF_TYPE, delusional);
				for (Node p : declarations.delusionalForward()) {
					free &= !graph.contains(Node.ANY, p, Node.ANY);
				}
				for (Node p : declarations.delusionalReverse()) {
					free &= !graph.contains(Node.ANY, p, Node.ANY);
				}
			}
			contextsFree = free;
		}
		return contextsFree;
	}

	/** Whether the citations a graph writes lead, at any distance, to a world that is in a circle of citations (a conservative reading: anything that is not plainly a named graph does). */
	private boolean reachesCircle(Node name) {
		Boolean known = reaches.get(name);
		if (known != null) {
			return known;
		}
		boolean found = false;
		Set<Node> seen = new HashSet<>();
		java.util.ArrayDeque<Node> work = new java.util.ArrayDeque<>();
		work.add(name);
		seen.add(name);
		while (!work.isEmpty() && !found) {
			Node at = work.poll();
			found = groups.groupOf(at) != null || groups.declaredGroupOf(at) != null;
			Graph graph = found ? null : citations.graphOf(at);
			if (graph == null) {
				continue;
			}
			for (Triple t : graph.find().toList()) {
				if (!citations.isCitingShape(t)) {
					continue;
				}
				for (Citation citation : citations.of(t, at)) {
					if (citation.name() == null) {
						found = true;
					} else if (seen.add(citation.name())) {
						work.add(citation.name());
					}
				}
			}
		}
		reaches.put(name, found);
		return found;
	}

	/**
	 * What the circles say about the children of a world whose level is not built, told without making the level: the keys of the children that are circular counterparts, in
	 * the order of the keys, without the one that is the world re-entering itself, and the form the world has with them ({@link Counterparts#circularForm}).
	 *
	 * @param keys the keys of the circular children of the level, in order, as the world would have them when built
	 * @param form the keys of {@code keys}, each followed by {@code !}, joined by commas
	 */
	record LazyCircles(List<String> keys, String form) {
	}

	/** A citation of the plain statements of a level, once for each key: what tells whether the child is circular. */
	private record ShapeEntry(Citation citation, boolean inGroup) {
	}

	/** The citations of one set of plain statements, read once for the worlds that share it and the circle they are in. */
	private static final class Shape {
		final Set<String> allKeys = new HashSet<>();
		/** The keys of the entries in the circle of the world, in order, with their forms joined and where each is in the joined text. */
		final List<String> groupKeys = new ArrayList<>();
		final Map<String, int[]> placeOf = new HashMap<>();
		final Map<Node, List<ShapeEntry>> byOrigin = new HashMap<>();
		String joined = "";
		/** Whether every child outside the circle is doxastic or verbatim, which lead nowhere. */
		boolean outsideIsPlain = true;
		/** Whether every child is doxastic or verbatim. */
		boolean allPlain = true;
		boolean ambiguous;
	}

	/** The shape of each set of plain statements, for each circle: the worlds that share the set ({@link #lazyPart}) cite the same named worlds whoever they are. */
	private final Map<Set<Triple>, Map<Integer, Shape>> shapes = new IdentityHashMap<>();

	/**
	 * Tells which children of a world whose level is not built are circular counterparts, from the model of the circles and the plain statements the level is made of, as
	 * {@link #cite} would decide when the level is built: a child is circular when the world is the second step into its circle and the child is in the circle, or when it re-enters
	 * the chain of contexts. It is told only when the other children are doxastic or verbatim worlds (they lead to no circle, {@link #isPlain}); when a conjectural child is not circular, what
	 * lies below it depends on the level of that child, and the answer is that it cannot be told.
	 *
	 * @param world a world of the tree
	 * @return the circular children of its level, or null when the level is built, or the answer cannot be told without making it
	 */
	LazyCircles lazyCircles(DecWorld world) {
		if (LazyLevel.shapeMode() == LazyLevel.Mode.OFF || world.lazyLevel() == null) {
			return null;
		}
		synchronized (levelLock) {
			Set<Triple> part = world.lazyLevel() == null ? null : received.lazyPlainOf(world);
			if (part == null || part.isEmpty() || world.kind() != DecWorld.Kind.NAMED || groups.hasWrittenCircles()) {
				return null;
			}
			Node owner = ownerOf(world);
			Integer circle = circleOf(world, true);
			boolean secondStep = circle != null && circle.equals(circleOf(world.context(), true));
			Shape shape = shapes.computeIfAbsent(part, k -> new HashMap<>()).computeIfAbsent(circle, k -> shapeOf(part, owner, circle));
			if (shape.ambiguous || !(secondStep ? shape.outsideIsPlain : shape.allPlain)) {
				return null;
			}
			// the children the chain of contexts makes circular by itself: none is expected, and when one is the level is made
			Set<Node> chain = new HashSet<>();
			for (DecWorld at = world; at != null && !at.isReality(); at = at.context()) {
				chain.addAll(at.origins());
			}
			for (Node origin : chain) {
				for (ShapeEntry entry : shape.byOrigin.getOrDefault(origin, List.of())) {
					if (reenters(world, entry.citation())) {
						return null;
					}
				}
			}
			for (String made : world.builtChildren().keySet()) {
				if (shape.allKeys.contains(made)) {
					return null;
				}
			}
			if (!secondStep) {
				return new LazyCircles(List.of(), "");
			}
			// the child that is the world itself is no circular counterpart to tell: the chain only re-enters it
			String self = null;
			if (world.origins().size() == 1) {
				List<ShapeEntry> same = shape.byOrigin.get(world.origins().iterator().next());
				if (same != null && (same.size() != 1 || !same.get(0).inGroup())) {
					return null;
				}
				if (same != null) {
					self = same.get(0).citation().key();
				}
			} else if (world.origins().stream().anyMatch(shape.byOrigin::containsKey)) {
				return null;
			}
			if (self == null || !shape.placeOf.containsKey(self)) {
				return new LazyCircles(shape.groupKeys, shape.joined);
			}
			List<String> keys = new ArrayList<>(shape.groupKeys);
			keys.remove(self);
			int[] at = shape.placeOf.get(self);
			String form = keys.isEmpty() ? "" : at[0] == 0 ? shape.joined.substring(at[1] + 1) : shape.joined.substring(0, at[0] - 1) + shape.joined.substring(at[1]);
			return new LazyCircles(keys, form);
		}
	}

	private Shape shapeOf(Set<Triple> part, Node owner, Integer circle) {
		Shape shape = new Shape();
		Map<String, ShapeEntry> byKey = new java.util.TreeMap<>();
		for (Triple t : part) {
			for (Citation citation : citations.of(t, owner)) {
				boolean inGroup = circle != null && circle.equals(groupOf(Citations.modelNode(owner, citation), true));
				ShapeEntry known = byKey.get(citation.key());
				if (known == null) {
					byKey.put(citation.key(), new ShapeEntry(citation, inGroup));
				} else if (known.inGroup() != inGroup || !known.citation().origin().equals(citation.origin()) || !known.citation().type().equals(citation.type())) {
					shape.ambiguous = true;
				}
			}
		}
		StringBuilder joined = new StringBuilder();
		for (ShapeEntry entry : byKey.values()) {
			shape.allKeys.add(entry.citation().key());
			String type = entry.citation().type();
			boolean plainType = entry.citation().name() != null && (type.equals("doxastic") || type.equals("verbatim"));
			shape.allPlain &= plainType;
			shape.byOrigin.computeIfAbsent(entry.citation().origin(), k -> new ArrayList<>()).add(entry);
			if (entry.inGroup()) {
				String key = entry.citation().key();
				if (!joined.isEmpty()) {
					joined.append(',');
				}
				int start = joined.length();
				joined.append(key).append('!');
				shape.groupKeys.add(key);
				shape.placeOf.put(key, new int[] { start, joined.length() });
			} else {
				shape.outsideIsPlain &= plainType;
			}
		}
		shape.joined = joined.toString();
		return shape;
	}

	/** Defers the level of a world: its children are made when asked for. */
	void deferLevel(DecWorld world) {
		if (world.lazyLevel() == null) {
			LazyLevel level = new LazyLevel(this, world);
			world.lazyLevel(level);
			levels.add(level);
		}
	}

	/** Makes the children of a world whose level was deferred; called by {@link LazyLevel#build} with the lock held. */
	void buildLevel(LazyLevel level) {
		if (building) {
			throw new IllegalStateException("a level is asked for while another one is built: " + level.world().id());
		}
		building = true;
		try {
			List<DecWorld> made = received.buildLevel(level.world());
			onLevelBuilt.accept(level.world(), made);
		} finally {
			building = false;
		}
	}
}
