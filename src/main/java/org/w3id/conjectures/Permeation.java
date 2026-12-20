/*
 * SPDX-License-Identifier: MIT
 * Permeation.java - computes what every world holds: declared content, permeated content, inferences, to a fixed point.
 */
package org.w3id.conjectures;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * Evaluates the worlds of a {@link WorldRegistry}. The content of a world is its declared statements plus the
 * non-trivial content of its donors ({@link DecWorld#donors()}, linked by the permeation matrix of {@link DecUtils},
 * where a world with several types follows the union of the rules of all of them), closed with the inference of the
 * domain backend when one of the types of the world has inference enabled. The declared graphs are only read: the
 * result is a new graph per world ({@link DecWorld#core()}), so the same declared content evaluated again gives the
 * same worlds, and what was deleted leaves no trace.
 *
 * <p>A circular counterpart ({@link DecWorld#isCircular()}) has no donors, is no donor, and is not inferred: its
 * content stays as declared.
 *
 * <p>The computation is repeated until nothing can be added: a world is computed from the
 * current content of its donors, and whenever the content of a world grows, the worlds that receive it are computed
 * again. Contents only grow (the backend is monotonic) and the statements are finite, so the loop ends, whatever
 * the order the worlds are visited in: the result is the least fixed point, the same for every order. Worlds that
 * receive each other (a conjectural world that is also epistemic and the reality it receives, two epistemic worlds that cite each other) end up with each other's content; a
 * conjectural world that is also epistemic receives the reality, gives back its inferences, and the reality has nothing
 * left to give it (the "modal collapse", wanted).
 *
 * <p>The DEC statements of the reality, the citations of worlds without a name (a triple term as the object of a governing
 * predicate) and, in the worlds below it, every triple term are not given to the backend: they stay in
 * {@link DecWorld#extras()} and never permeate. In the reality a triple term in any other statement is data like the
 * rest (a base reasoner with {@code :says rdfs:subPropertyOf :asserts} gives {@code :a :asserts << :b :p :c >>} from
 * {@code :a :says << :b :p :c >>}), as in a plain Fuseki.
 *
 * <p>What a world gives to the worlds that receive it is what it starts from, written and received, not its closure (decision of the user of 2026-12-05, PM-7-389-1: a received
 * statement gives what it would give if it were written, the permeation first and then the inference): the receiver reasons once on all of it, so nothing the backend produces
 * (its own vocabulary, a blank node it invented) is handed on, and a statement with a subject in the RDF, RDFS, OWL or XSD namespace that someone wrote passes like any other. What
 * the receiver keeps apart when it writes it, it keeps apart when it receives it ({@link ReceivedStatements}). The worlds closed under an identity or a classic reification still give
 * their closure, without the backend's noise ({@link HandedOn#of(Graph, Graph, Set)}).
 *
 * <p>The closure with the backend is {@link BackendClosure}, what a world keeps apart of what it receives is {@link ReceivedStatements}, the identity that a world reads from its
 * context is {@link ContextIdentity}, and the key that lets occurrences with the same input share a result is {@link SharedInput}; this class decides when a world is computed and from what.
 *
 * <p>State: the backend reasoner, the declarations and the deadline (the per-world state lives in {@link DecWorld}). Called once per evaluation by
 * {@link Evaluation}; {@link WorldControls} reuses {@link #isKeptApart}. Realises "permeazione per
 * contesto" with the matrix of {@link DecUtils} and the decision on the fixed point.
 */
final class Permeation {
	/**
	 * Safety net for a backend that is not monotonic and so might never settle: a world is recomputed at most this many
	 * times on average. It is not reached with the standard RDFS and OWL backends.
	 */
	private static final int MAX_RECOMPUTATIONS_PER_WORLD = 200;
	/** A world of no more statements than this is copied into one graph, which costs less than reading it in layers. */
	private static final int FLAT_LIMIT = 256;
	private static final DecLog log = DecLog.of(DecLog.DATASET);

	private final Reasoner backend;
	private final Declarations declarations;
	private final Deadline deadline;
	/** The counters of the evaluation the worlds belong to, also for the worlds that are computed after it ended. */
	private final EvaluationStats stats = EvaluationStats.current();
	/** The closures the earlier evaluations made, so that an occurrence whose input did not change is not closed again. */
	private final ClosureMemo.Scope memo;
	/** Whether the data can derive an identity at all ({@link Identity#mayDerive}); when not, no name is replaced and the cost is the usual one. */
	private final boolean identityLive;
	/** The identity that the worlds read from their contexts, and who reads whom. */
	private final ContextIdentity identities;
	private Set<Node> declaredBlanks;
	/** What a world keeps apart of what it receives. */
	private final ReceivedStatements receivedStatements;
	/** The closure of a world with the backend. */
	private final BackendClosure closures;
	/** The declared statements of every occurrence told apart, and who gives to whom, all fixed before the first world is computed. */
	private final Map<DecWorld, ClosureMemo.Partition> partitions = new HashMap<>();
	private final Map<DecWorld, List<DecWorld>> receivers = new HashMap<>();
	/** What each world computed hands on, the statements it starts from, written and received; a world is computed when it has an entry. */
	private final Map<DecWorld, Graph> content = new HashMap<>();
	/** The content of the closure of each world, made when {@link #handedOn} is asked. */
	private final Map<DecWorld, Graph> closed = new HashMap<>();
	/** What the occurrences computed in this evaluation, by input: an occurrence with the input of one computed already takes its result. */
	private final Map<SharedInput, ClosureMemo.Entry> computed = new HashMap<>();
	/** The comparisons of the graphs that donors handed on, made once for the evaluation. */
	private final Contents.Comparisons same = new Contents.Comparisons();
	/** What the backend derives from the content of each shared world alone, made when an answer reads the graph of that world ({@link #sharedConsequences}). */
	private final Map<DecWorld, Graph> consequences = new HashMap<>();
	/** The backend's closure of the empty graph, made when the first shared world is closed: what it says on its own vocabulary is not a consequence of a content. */
	private Graph ownVocabulary;

	/**
	 * Creates the permeation for one evaluation.
	 *
	 * @param backend the domain inference backend, applied to the worlds whose types have inference enabled
	 * @param declarations the global declarations, which say which statements cite a world without a name
	 * @param useCounterparts the effective {@code dec:useCounterparts}: with {@code false} the identity of a context holds in the worlds it
	 *        cites, with {@code auto} in the worlds cited by a classic reification
	 * @param identityLive whether the data can derive an identity at all; without it nothing is replaced
	 * @param toFixedPoint whether the backend is run to its fixed point (the data call dec and {@value BackendClosure#FIXED_POINT_PROPERTY} is on), else once, as Jena
	 * @param deadline the time cap of the request, checked at every world computed
	 * @param memo the closures kept from the earlier evaluations, and where this one keeps its own
	 */
	Permeation(Reasoner backend, Declarations declarations, UseCounterparts useCounterparts, boolean identityLive, boolean toFixedPoint, Deadline deadline, ClosureMemo.Scope memo) {
		this.memo = memo;
		this.receivedStatements = new ReceivedStatements(declarations);
		this.closures = new BackendClosure(backend, memo, stats, toFixedPoint);
		this.identities = new ContextIdentity(identityLive, useCounterparts);
		this.backend = backend;
		this.declarations = declarations;
		this.identityLive = identityLive;
		this.deadline = deadline;
	}

	/**
	 * The identity that holds in the reality once evaluated: the classes of names that its statements make one. Empty unless
	 * transparency is on and the data say something about identity.
	 *
	 * @return the identity of the reality, and of the union of the epistemic worlds when there is one
	 */
	Identity realityIdentity() {
		return identities.realityIdentity();
	}

	/**
	 * Prepares the evaluation of the reality and of every world below it and computes the worlds that are asked for; the others are computed
	 * when something asks for them ({@link #ensure}). The result for a world is the same whenever and in whatever order it is computed: it is the
	 * fixed point of the world and of the worlds it receives from, which are computed with it. Fills {@link DecWorld#core()} and {@link DecWorld#extras()}.
	 *
	 * @param root the default graph occurrence built by the registry, with its donors linked
	 * @param epistemicUnion the union of the epistemic worlds when the default graph is not epistemic, else null
	 * @param lazy whether only the worlds the answers need at once are computed: the reality, the worlds of its context, what they receive and, when
	 *        the data can derive citations ({@code mayDerive}), the worlds that carry an axiom; with false every world is computed
	 * @param mayDerive the result of {@link Discovery#mayDerive}: whether the inference can derive citations that the discovery must read
	 */
	void evaluate(DecWorld root, DecWorld epistemicUnion, boolean lazy, boolean mayDerive) {
		identities.setReality(root, epistemicUnion);
		List<DecWorld> all = new ArrayList<>();
		all.add(root);
		all.addAll(root.descendants());
		if (epistemicUnion != null) {
			all.add(epistemicUnion);
		}
		for (DecWorld world : all) {
			ClosureMemo.Partition partition = memo.partition(world, declarations);
			partitions.put(world, partition);
			receivedStatements.know(partition.input(), partition.candidates());
			world.setGraphs(null, partition.extras());
			for (DecWorld donor : world.donors()) {
				receivers.computeIfAbsent(donor, k -> new ArrayList<>()).add(world);
			}
			identities.register(world);
		}
		declaredBlanks = memo.declaredBlanks(partitions.values());
		// what the controls read beyond the core exists only where a statement has a triple term; the tree is the one of this evaluation, so the answer is for its current state
		boolean tripleTerms = all.stream().anyMatch(w -> w.declared().find().filterKeep(t -> t.getSubject().isNodeTriple() || t.getObject().isNodeTriple()).hasNext());
		tripleTermsSeen = tripleTerms;
		all.forEach(w -> w.tripleTermsPossible(tripleTerms));
		if (!lazy || identityLive) {
			compute(all, deadline);
			return;
		}
		List<DecWorld> targets = new ArrayList<>();
		targets.add(root);
		if (epistemicUnion != null) {
			targets.add(epistemicUnion);
		}
		targets.addAll(root.children().values());
		if (mayDerive) {
			targets.addAll(carryingAxioms(all));
		}
		compute(targets, deadline);
	}

	/** Whether the worlds of the tree may keep apart a statement with a triple term, as {@link #evaluate} found it. */
	private volatile boolean tripleTermsSeen = true;

	/**
	 * Makes known the occurrences that were made after {@link #evaluate} (the level of a conjectural world, built when asked for): what the evaluation did for each of
	 * the others, so that {@link #ensure} can compute them.
	 *
	 * @param late the occurrences made, with their donors linked
	 */
	synchronized void adopt(java.util.Collection<DecWorld> late) {
		for (DecWorld world : late) {
			ClosureMemo.Partition partition = memo.partition(world, declarations);
			partitions.put(world, partition);
			receivedStatements.know(partition.input(), partition.candidates());
			world.setGraphs(null, partition.extras());
			for (DecWorld donor : world.donors()) {
				receivers.computeIfAbsent(donor, k -> new ArrayList<>()).add(world);
			}
			identities.register(world);
			world.tripleTermsPossible(tripleTermsSeen);
		}
	}

	/**
	 * Computes a world, and the worlds it receives from, if that has not been done. Called when an answer reaches a world that was not needed at
	 * once (the counterpart of a world inside another one).
	 *
	 * @param world a world of the tree
	 */
	synchronized void ensure(DecWorld world) {
		if (content.containsKey(world)) {
			return;
		}
		// the request that built the evaluation is over, and so is its time cap; what the new one asks is capped by the engine that runs the query
		EvaluationStats before = EvaluationStats.adopt(stats);
		try {
			compute(List.of(world), Deadline.NONE);
		} finally {
			EvaluationStats.resume(before);
		}
	}

	/**
	 * What the base reasoner derives from the content of a shared world and from nothing else: the statements of the closure of that content that it does not have,
	 * without what the backend says on its own vocabulary, the statements with a blank node it invented and the DEC ones (a shared world is not evaluated as a context: what it
	 * cites is as written). The closure is made when this is asked for, once for the world, and is the one that a world holding only that content would have; the worlds that
	 * receive the shared world do not read it, they receive what it writes and reason once on that and on what else they have.
	 *
	 * @param world a shared world of the reality's context
	 * @return the statements the answer adds to the content as written; empty when the backend derives nothing from it
	 */
	synchronized Graph sharedConsequences(DecWorld world) {
		ensure(world);
		Graph known = consequences.get(world);
		if (known != null) {
			return known;
		}
		EvaluationStats before = EvaluationStats.adopt(stats);
		int level = EvaluationStats.enter(world.depth());
		try {
			Graph input = copyOf(List.of(world.core()));
			known = new SetGraph();
			if (!input.isEmpty() && !memo.inert(backend)) {
				stats.sharedClosure();
				Graph closed = closures.closureOf(input);
				if (ownVocabulary == null) {
					ownVocabulary = OriginForms.backendAxioms(backend, closures.toFixedPoint());
				}
				Graph added = known;
				closed.find().forEachRemaining(t -> {
					if (!input.contains(t) && !DecUtils.isTrivial(t) && !DecUtils.isDecStatement(t) && HandedOn.isHandedOn(t, declaredBlanks)
						&& !OriginForms.isBackendNoise(t, ownVocabulary)) {
						added.add(t);
					}
				});
			}
			consequences.put(world, known);
			return known;
		} finally {
			EvaluationStats.leave(level);
			EvaluationStats.resume(before);
		}
	}

	/**
	 * What a world holds of its own content that is not the backend's noise: its closed non-trivial statements without invented blank nodes. {@link Counterparts}
	 * compares it to tell whether an occurrence is the graph it is an occurrence of: two worlds that close to the same content are the same, whatever they started
	 * from. (What a world gives to the worlds that receive it is what it starts from, not this.)
	 *
	 * @param world a world of the tree
	 * @return the statements of its closure that are content
	 */
	synchronized Graph handedOn(DecWorld world) {
		ensure(world);
		return closed.computeIfAbsent(world, w -> HandedOn.of(w.core(), declaredBlanks));
	}

	/**
	 * Whether two worlds hold the same by construction: they receive nothing and close the same declared statements in the same way. Nothing is computed to
	 * know it, which keeps the worlds that nobody reads out of the evaluation; a world that receives something is compared by its content ({@link #handedOn}).
	 *
	 * @param a a world of the tree
	 * @param b another one
	 * @return true if the two are the same world with the same input and no donor
	 */
	synchronized boolean holdTheSameByConstruction(DecWorld a, DecWorld b) {
		if (identities.active() || !a.donors().isEmpty() || !b.donors().isEmpty() || a.isCircular() || b.isCircular()) {
			return false;
		}
		ClosureMemo.Partition partition = partitions.get(a);
		return partition != null && partition == partitions.get(b) && DecUtils.infers(a.types()) == DecUtils.infers(b.types());
	}

	/**
	 * The named worlds that can derive a citation: the ones that hold an axiom of the schema, declared or received. The standard backends derive
	 * nothing but typings against their own vocabulary without one, so a world with none has nothing for the discovery to read.
	 */
	private List<DecWorld> carryingAxioms(List<DecWorld> all) {
		Set<DecWorld> carrying = new LinkedHashSet<>();
		Deque<DecWorld> work = new ArrayDeque<>();
		Map<ClosureMemo.Partition, Boolean> hasAxiom = new IdentityHashMap<>();
		for (DecWorld world : all) {
			if (hasAxiom.computeIfAbsent(partitions.get(world), partition -> Discovery.hasAxiom(partition.input())) && carrying.add(world)) {
				work.add(world);
			}
		}
		while (!work.isEmpty()) {
			for (DecWorld receiver : receivers.getOrDefault(work.poll(), List.of())) {
				if (carrying.add(receiver)) {
					work.add(receiver);
				}
			}
		}
		return carrying.stream().filter(world -> world.kind() == DecWorld.Kind.NAMED && !world.isCircular()).toList();
	}

	// ---- the fixed point: the worklist, and what one visit of a world does ----

	/** What a world receives: the graphs its donors handed on, and what it keeps apart of them with the statements it declares to keep apart. */
	private record Received(List<Graph> given, Graph extras) {
	}

	/** What a world computed from scratch: what it hands on, and the graph holding what the backend invented for it (null when nothing was invented). */
	private record Fresh(Graph after, Graph invented) {
	}

	/** Computes the worlds asked for and, first, what they receive from that has not been computed yet, to the fixed point. */
	private void compute(Collection<DecWorld> targets, Deadline cap) {
		Set<DecWorld> scope = scopeOf(targets);
		// worklist: every world once, in the order of the donors, then the receivers of every world whose content grew
		Deque<DecWorld> pending = new ArrayDeque<>(inOrderOfDonors(new ArrayList<>(scope)));
		Set<DecWorld> queued = new HashSet<>(scope);
		int budget = MAX_RECOMPUTATIONS_PER_WORLD * Math.max(1, scope.size());
		while (!pending.isEmpty() && budget-- > 0) {
			cap.check();
			DecWorld world = pending.poll();
			stats.visit(world.depth());
			queued.remove(world);
			Graph before = content.get(world);
			Identity inherited = identities.inheritedBy(world);
			Graph after = visit(world, receive(world), inherited);
			content.put(world, after);
			boolean grew = before == null || (after != before && !Contents.containsAll(before, after));
			if (grew) {
				wakeAll(receivers.getOrDefault(world, List.of()), scope, pending, queued);
			}
			// transparency reads the identity of the context only; the classic reification of auto reads its content
			boolean identityChanged = identities.update(world, inherited, declaredBlanks);
			if (identities.readsIdentity() ? identityChanged : grew) {
				wakeAll(identities.readersOf(world), scope, pending, queued);
			}
		}
		if (!pending.isEmpty()) {
			log.warn("the permeation did not settle after " + MAX_RECOMPUTATIONS_PER_WORLD + " recomputations per world: the backend is probably not monotonic");
		}
	}

	/** What the worlds depend on: the donors, and the worlds whose identity they read; the worlds already computed are not in it. */
	private Set<DecWorld> scopeOf(Collection<DecWorld> targets) {
		Set<DecWorld> scope = new LinkedHashSet<>();
		Deque<DecWorld> reach = new ArrayDeque<>(targets);
		while (!reach.isEmpty()) {
			DecWorld world = reach.poll();
			if (content.containsKey(world) || !scope.add(world)) {
				continue;
			}
			reach.addAll(world.donors());
			reach.addAll(identities.sourcesOf(world));
		}
		return scope;
	}

	/**
	 * What a world is given by its donors, as it reads what it writes: a statement that it keeps apart when it writes it is kept apart when it receives it.
	 * A donor not computed yet gives null.
	 */
	private Received receive(DecWorld world) {
		List<Graph> given = new ArrayList<>(world.donors().size());
		Graph apart = null;
		for (DecWorld donor : world.donors()) {
			Graph handedByDonor = content.get(donor);
			if (handedByDonor == null) {
				given.add(null);
				continue;
			}
			ReceivedStatements.Split split = receivedStatements.split(world, handedByDonor);
			given.add(split.rest());
			if (split.apart() != null) {
				apart = apart == null ? split.apart() : UnionGraph.of(List.of(apart, split.apart()));
			}
		}
		Graph declaredApart = partitions.get(world).extras();
		return new Received(given, apart == null ? declaredApart : UnionGraph.of(List.of(declaredApart, apart)));
	}

	/**
	 * One visit of a world: it takes the result of an occurrence with the same input when there is one (from an earlier evaluation or from this one), else computes it.
	 * Sets the graphs of the world and gives what it hands on.
	 */
	private Graph visit(DecWorld world, Received received, Identity inherited) {
		// what the backend does for this world is counted at its level of nesting
		int level = EvaluationStats.enter(world.depth());
		try {
			return visitAtLevel(world, received, inherited);
		} finally {
			EvaluationStats.leave(level);
		}
	}

	private Graph visitAtLevel(DecWorld world, Received received, Identity inherited) {
		ClosureMemo.Partition partition = partitions.get(world);
		boolean readsContext = identities.reads(world);
		boolean inferred = !world.isCircular() && DecUtils.infers(world.types());
		List<ClosureMemo.Entry> earlier = readsContext ? List.of() : memo.find(world.id());
		ClosureMemo.Entry known = earlier.stream()
			.filter(e -> e.sameInput(backend, inferred, closures.toFixedPoint(), closures.sliced(), partition.input(), received.given(), declaredBlanks, same)).findFirst().orElse(null);
		SharedInput shared = readsContext ? null : new SharedInput(inferred, partition.input(), received.given(), same);
		if (known == null && shared != null) {
			// another occurrence of the same graph, in another context, that got the same from its donors: what it computed is right here too
			known = computed.get(shared);
		}
		if (known != null) {
			// the same input as the last time: what it computed is still right, and nothing is built or closed
			world.setGraphs(known.core(), received.extras());
			tellLayers(world, received.extras());
			if (world.isReality() && earlier.contains(known)) {
				// the same input as the evaluation before: nothing was added
				world.setAdditions(List.of());
			}
			memo.keep(world.id(), known);
			stats.reuse(world.depth());
			return sameAsEarlier(earlier, known, known.handedOn());
		}
		Fresh fresh = fresh(world, partition, received, inferred, inherited);
		// what it hands on is the very graph an earlier visit handed on when it is the same: its receivers then see "the same" without reading it
		Graph after = sameAsEarlier(earlier, null, fresh.after());
		if (!readsContext) {
			ClosureMemo.Entry entry = new ClosureMemo.Entry(backend, inferred, closures.toFixedPoint(), closures.sliced(), partition.input(), received.given(), declaredBlanks, world.core(), after);
			memo.keep(world.id(), entry);
			if (fresh.invented() == null || !HandedOn.inventsBlanks(fresh.invented(), declaredBlanks)) {
				// a result with a blank node the backend invented stays with its occurrence: two graphs would hold the same node
				computed.put(shared, entry);
			}
		}
		return after;
	}

	/** The graph that an earlier entry handed on, other than {@code skip}, when it is the same as {@code after}: receivers then compare by reference. */
	private Graph sameAsEarlier(List<ClosureMemo.Entry> earlier, ClosureMemo.Entry skip, Graph after) {
		for (ClosureMemo.Entry e : earlier) {
			if (e != skip && same.test(e.handedOn(), after)) {
				return e.handedOn();
			}
		}
		return after;
	}

	/** A world computed from scratch: under an identity or as a classic reification its content is built and closed whole, else it is the graphs it is made of. */
	private Fresh fresh(DecWorld world, ClosureMemo.Partition partition, Received received, boolean inferred, Identity inherited) {
		Identity identity = identities.appliedTo(world, inherited);
		boolean reifiedHere = identities.isReifiedHere(world);
		if (identity.isEmpty() && !reifiedHere) {
			return plain(world, partition, received, inferred);
		}
		Graph input = GraphFactory.createDefaultGraph();
		partition.input().find().forEachRemaining(input::add);
		for (Graph handedByDonor : received.given()) {
			if (handedByDonor != null) {
				handedByDonor.find().forEachRemaining(input::add);
			}
		}
		Diagnostics.current().copy(input.size());
		if (reifiedHere) {
			ContextIdentity.addReifiedContents(world, input);
		}
		world.setGraphs(identity.isEmpty() ? closures.infer(world, input) : closures.inferClosed(world, input, identity, declaredBlanks), received.extras());
		return new Fresh(HandedOn.of(world.core(), input, declaredBlanks), world.core());
	}

	/**
	 * The content of a world is the graphs it is made of (what the graph declares and what the donors handed on), read where they are, plus what the backend added; a
	 * world that the backend closes by statement ({@link RdfsClosure}) is a list of shared graphs and nothing is copied. What the world hands on is what it starts from,
	 * written and received, and not what it closes to: the receiver reasons once on all of it, as a world that wrote the statements does, the permeation first and then
	 * the inference.
	 */
	private Fresh plain(DecWorld world, ClosureMemo.Partition partition, Received received, boolean inferred) {
		List<Graph> parts = new ArrayList<>(received.given().size() + 1);
		parts.add(partition.input());
		parts.addAll(received.given());
		Graph handed = UnionGraph.of(parts);
		List<Graph> graphs = layersToRead(handed);
		RdfsClosure byStatement = inferred && !memo.inert(backend) ? closures.byStatement() : null;
		RdfsClosure.Added added = byStatement == null ? null : byStatement.deductions(graphs);
		if (!inferred || added != null || memo.inert(backend)) {
			List<Graph> core = new ArrayList<>(graphs.size() + 4);
			core.addAll(graphs);
			if (added != null) {
				core.addAll(added.layers());
			}
			Graph layered = UnionGraph.of(core);
			if (added != null && SharedReality.mode() == SharedReality.Mode.VERIFY) {
				verifyAgainstBackend(world, graphs, layered);
			}
			world.setGraphs(layered, received.extras());
			tellLayers(world, received.extras());
			if (world.isReality() && byStatement != null) {
				world.setAdditions(byStatement.additionsOf(partition.input()));
			}
			return new Fresh(handed, null);
		}
		// the backend is run on the world: it needs the statements in a graph of its own, and gives what it adds in another
		Graph input = copyOf(graphs);
		Diagnostics.current().copy(input.size());
		Graph extra = closures.deducedByBackend(input);
		if (extra == null) {
			// the backend does not keep every statement it was given (a hidden one): the closure is read as it is
			world.setGraphs(closures.close(input), received.extras());
			return new Fresh(handed, world.core());
		}
		world.setGraphs(extra.isEmpty() ? input : new LayeredGraph(input, extra), received.extras());
		return new Fresh(handed, extra);
	}

	/**
	 * Tells a world which layers of its core are the closed reality, that it reads by reference with every other world that receives the reality, and which are its own (E09-T062,
	 * {@link DecWorld#base()}, {@link DecWorld#delta()}): when the core is made of the layers of the core of the reality, among others, the reality's core is the base and the other layers are the
	 * delta. Nothing is read, only compared by reference. A world that is not made so (it writes schema, it does not receive the reality, its content was copied) has no base.
	 */
	private void tellLayers(DecWorld world, Graph extras) {
		Graph core = world.core();
		if (core == null || world.isReality() || SharedReality.mode() == SharedReality.Mode.OFF) {
			return;
		}
		for (DecWorld donor : world.donors()) {
			Graph base = donor.isReality() ? donor.core() : null;
			if (base == null) {
				continue;
			}
			List<Graph> shared = UnionGraph.layersOf(base);
			List<Graph> mine = UnionGraph.layersOf(core);
			Set<Graph> sharedLayers = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
			sharedLayers.addAll(shared);
			Set<Graph> found = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
			List<Graph> own = new ArrayList<>(mine.size());
			for (Graph layer : mine) {
				if (sharedLayers.contains(layer)) {
					found.add(layer);
				} else {
					own.add(layer);
				}
			}
			if (shared.size() < 2 || found.size() != sharedLayers.size()) {
				// the layers are compared by reference: a world that is not made of all the layers of the reality's core has no base
				return;
			}
			world.setLayers(core, base, UnionGraph.of(own), extras);
			SharedReality.LAYERED_WORLDS.incrementAndGet();
			return;
		}
	}

	/** The mode {@code verify} of {@link SharedReality}: the closure by statement is compared with the one the backend makes of the world as before; a difference is an error. */
	private void verifyAgainstBackend(DecWorld world, List<Graph> graphs, Graph layered) {
		Graph input = copyOf(graphs);
		Graph extra = closures.deducedByBackend(input);
		Graph old = extra == null ? closures.close(input) : UnionGraph.of(List.of(input, extra));
		List<Triple> missing = new ArrayList<>();
		List<Triple> more = new ArrayList<>();
		old.find().forEachRemaining(t -> {
			if (!layered.contains(t)) {
				missing.add(t);
			}
		});
		layered.find().forEachRemaining(t -> {
			if (!old.contains(t)) {
				more.add(t);
			}
		});
		if (!missing.isEmpty() || !more.isEmpty()) {
			throw new IllegalStateException("dec.opt.sharedReality=verify: the layered closure of " + world + " differs from the backend's: " + missing.size() + " missing (for example "
				+ missing.subList(0, Math.min(3, missing.size())) + "), " + more.size() + " more (for example " + more.subList(0, Math.min(3, more.size())) + ")");
		}
	}

	/** The graphs a world is read from: the layers of its content, or one copy of them when they are few statements, which costs less than reading them in layers. */
	private static List<Graph> layersToRead(Graph content) {
		List<Graph> graphs = UnionGraph.layersOf(content);
		if (graphs.size() > 1) {
			int total = 0;
			for (Graph graph : graphs) {
				total += graph.size();
			}
			if (total <= FLAT_LIMIT) {
				return List.of(copyOf(graphs));
			}
		}
		return graphs;
	}

	private static Graph copyOf(List<Graph> graphs) {
		Graph copy = new SetGraph();
		for (Graph graph : graphs) {
			graph.find().forEachRemaining(copy::add);
		}
		return copy;
	}

	/**
	 * The worlds in the order the first visit should take them: the ones that give before the ones that receive, so a world is computed
	 * once, with everything it receives already final. The result does not depend on the order (it is the fixed point), only the number of
	 * computations does: a cycle of donors is visited in the order of {@code all} and settles as before.
	 */
	private List<DecWorld> inOrderOfDonors(List<DecWorld> worlds) {
		List<DecWorld> ordered = new ArrayList<>(worlds.size());
		// the receivers and the readers of a world that are not among the worlds to compute are left out by the search itself
		StrongComponents.within(worlds, world -> {
			List<DecWorld> receiving = receivers.getOrDefault(world, List.of());
			List<DecWorld> reading = identities.readersOf(world);
			if (reading.isEmpty()) {
				return receiving;
			}
			List<DecWorld> both = new ArrayList<>(receiving);
			both.addAll(reading);
			return both;
		}).forEach(ordered::addAll);
		return ordered;
	}

	private static void wakeAll(List<DecWorld> worlds, Set<DecWorld> scope, Deque<DecWorld> pending, Set<DecWorld> queued) {
		for (DecWorld world : worlds) {
			if (scope.contains(world) && queued.add(world)) {
				pending.add(world);
			}
		}
	}

	// ---- what stays apart ----

	/** Adds the blank nodes of a statement to the set. */
	static void collectBlanks(Triple t, Set<Node> blanks) {
		if (t.getSubject().isBlank()) {
			blanks.add(t.getSubject());
		}
		if (t.getObject().isBlank()) {
			blanks.add(t.getObject());
		}
	}

	/**
	 * Whether a declared statement stays out of the inference and of the permeation. The DEC statements of the reality are
	 * never given to the backend. In the reality a triple term is kept apart only when the statement is a citation of a
	 * world without a name ({@link Declarations#citesTripleTerm}): any other statement with a triple term is data and is
	 * given to the backend like the rest. In the worlds below the reality every triple term is kept apart: it is not given to
	 * the backend and does not permeate, while the other statements of the world, DEC ones included, are content like the rest; an axiom that would give the nature of
	 * a world or a predicate indirectly ({@link IgnoredAxioms}) is kept apart in every world, as in the reality, so that nothing it would derive reaches the answers.
	 *
	 * @param t a declared statement of the world
	 * @param world the world that declares it
	 * @param declarations the global declarations
	 * @return true if the statement stays as declared, in {@link DecWorld#extras()}
	 */
	static boolean isKeptApart(Triple t, DecWorld world, Declarations declarations) {
		if (world.isReality()) {
			return isKeptApart(t, true, declarations) || world.isOpaqueReificationPart(t);
		}
		boolean triple = t.getSubject().isNodeTriple() || t.getObject().isNodeTriple();
		return triple && !(declarations.citesTripleTerm(t) && givesToContext(world)) || world.isOpaqueReificationPart(t) || IgnoredAxioms.isIgnored(t);
	}

	/**
	 * Whether a world gives its content to the world that contains it: it is epistemic or shared by what the context declares of it. The citation of a world without a
	 * name that such a world holds goes to the context with the rest of its content, as the citation of a named world does, and goes on to the reality when the context gives
	 * to it in turn.
	 */
	static boolean givesToContext(DecWorld world) {
		return world.types().contains("epistemic") || world.types().contains("shared");
	}

	/**
	 * Whether some world may keep a statement apart when it receives it: it has a triple term, a term of the DEC namespace or is a component of a reification (what
	 * {@link #isKeptApart(Triple, DecWorld, Declarations)} looks at). A statement that is none of these is content for every world.
	 *
	 * @param t a statement
	 * @return true if {@link ReceivedStatements} has to ask the world that receives it
	 */
	static boolean mayBeKeptApart(Triple t) {
		Node p = t.getPredicate();
		return t.getSubject().isNodeTriple() || t.getObject().isNodeTriple() || DecUtils.isDecStatement(t)
			|| p.equals(DecUtils.RDF_SUBJECT) || p.equals(DecUtils.RDF_PREDICATE) || p.equals(DecUtils.RDF_OBJECT);
	}

	/**
	 * The same rule for a statement that is not yet in a world, as the registry needs it to follow the citations that a world
	 * receives.
	 *
	 * @param t a declared statement
	 * @param inReality whether the statement is declared by the reality
	 * @param declarations the global declarations
	 * @return true if the statement stays as declared and never permeates
	 */
	static boolean isKeptApart(Triple t, boolean inReality, Declarations declarations) {
		if (inReality) {
			return DecUtils.isDecStatement(t) || declarations.citesTripleTerm(t);
		}
		return (t.getSubject().isNodeTriple() || t.getObject().isNodeTriple()) && !declarations.citesTripleTerm(t) || IgnoredAxioms.isIgnored(t);
	}
}
