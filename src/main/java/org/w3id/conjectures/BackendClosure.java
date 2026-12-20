/*
 * SPDX-License-Identifier: MIT
 * BackendClosure.java - closes the content of a world with the domain inference backend, as a new graph or as what the backend adds.
 */
package org.w3id.conjectures;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.InfGraph;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * The ways {@link Permeation} asks the domain inference backend for the closure of what a world holds: by statement when the
 * backend allows it ({@link RdfsClosure}), with the schema compiled once ({@link SchemaBinding}), or with the backend as it is; as a
 * new graph, or as the statements the backend adds to the input; under an identity, with the names replaced by the equal ones
 * before and after the inference, to a fixed number of rounds.
 *
 * <p>By default the answer is what one run of the backend gives, as in Jena and Fuseki; the fixed point described next is the option {@value #FIXED_POINT_PROPERTY}.
 *
 * <p>With the option, the answer is the fixed point of the backend: the OWL Mini and Full reasoners of Jena, and OWL Micro for the equivalences of a chain, do not close in one
 * run (their rules type a class {@code owl:Class} in the run that chains it, and {@code rdfs:subClassOf} is chained only from the classes typed before),
 * so the backend is run again on its own result until a run adds nothing new, whatever the profile. "Nothing new" is up to the blank nodes the backend invents ({@link RenamedBlanks}): a
 * run that adds only statements that a mapping of its new blank nodes onto nodes of the graph makes equal to statements the graph has adds nothing. The runs are
 * capped at {@value #DEFAULT_MAX_RUNS}, or at the system property {@value #RUNS_PROPERTY}; at the cap the closure fails with an error that says so, and no partial
 * answer is given. A run that adds statements only about blank nodes that the backend invented, which a mapping of those nodes onto other nodes makes equal to
 * statements the graph has, adds nothing either, even when the blank nodes were invented by an earlier run (OWL Full applies {@code owl:sameAs} to the nodes it
 * invents, and invents one more at every run for an existential restriction on a class given by {@code owl:oneOf}: E07-T032d).
 *
 * <p>What the fixed point holds. The answer is exactly Jena repeated on its own result, whole, until it adds nothing, for every profile: RDFS, OWL
 * Micro, Mini and Full ({@code BackendClosureAxiomsTest}, {@code RdfsClosureTest}, {@code OwlFixedPointTest}). What the runs give is added to what was known, never taken
 * instead of it, and the closure holds the closed axioms of the backend ({@link BackendAxioms#closed}: what the axioms derive among themselves, some thousand statements for
 * the OWL reasoners), which are the same for every graph and are added once, not run. A run on a graph with all of them costs ten times a run on the data alone, and the
 * checks of twelve worlds took more than sixty seconds instead of eight; so the runs after the first are given the graph without the closed axioms ({@link BackendAxioms#notGivenAgain}, E08-T018a:
 * without only the axioms that the backend adds by itself if {@value BackendAxioms#FEWER_RUNS_PROPERTY} is false), and every run is given the pretyping of the top class ({@link BackendAxioms#typing}: the few closed axioms the data need to be typed {@code owl:Thing}),
 * which makes the runs on the data alone give what the full repetition gives.
 *
 * <p>The fixed point is for the evaluations where dec is called, that is where the data hold a statement with a term in the DEC namespace, and the option is on. Otherwise the backend runs
 * once, as in Fuseki and Jena: what a later run would add is not an answer that Fuseki gives.
 *
 * <p>Place in the model: one instance per evaluation, created by {@link Permeation}, which decides when a world is closed; this
 * class decides how. {@link #close} is also what {@link Discovery} and the closures by statement use. State: the backend, the
 * memo of the closures and the counters of the evaluation.
 */
final class BackendClosure {
	private static final DecLog log = DecLog.of(DecLog.DATASET);
	/** The most times the identity is applied again to what the backend derived from the names it had replaced, in one world. */
	private static final int MAX_IDENTITY_ROUNDS = 8;
	/** The system property with the most runs of the backend on one graph, the last of them the one that finds nothing more to add (at least 2, read at each closure so a test can change it). */
	static final String RUNS_PROPERTY = "dec.backendRuns";
	/**
	 * The system property that, set to false, turns off the second optimization of the cost of the exact fixed point: the closed axioms as one graph shared by the worlds
	 * of a backend, and the reuse of what the backend deduced without copying it when it invented no blank node. On by default, read at each closure; the answers are the same either way.
	 */
	static final String SHARED_LAYER_PROPERTY = "dec.opt.sharedLayer";
	/**
	 * The system property that, set to true, runs the backend of the worlds to its fixed point (Jena repeated on its own result until a run adds nothing new) where the data call dec; off by
	 * default (decision of the user of 2026-12-09: the goal is efficiency, not completeness, and the constraint is to equal standard Jena in one run). Off, every world is closed with one
	 * run of the backend, as Jena and Fuseki do, whether the data call dec or not. On, the answer is what it was before the decision: the fixed point where dec is called, one run where it is not.
	 * Read at each evaluation. The optimizations that are built on the fixed point (the twin of {@code owl:sameAs}, {@code oneOfSameAs}, {@code seedCommon}, {@code pretype}, {@code fewerRuns}) act only in it: with one run they are not applied, since each one gives what Jena repeated gives and not what one run gives. The
	 * slicing is the exception: with one run it cuts the world too ({@link Slicing#ONE_PASS_PROPERTY}), and gives the stable part of what one run gives and nothing beyond the fixed point.
	 */
	static final String FIXED_POINT_PROPERTY = "dec.opt.fixedPoint";
	/** The most runs of the backend on one graph when {@value #RUNS_PROPERTY} is not set. */
	static final int DEFAULT_MAX_RUNS = 12;
	/** How many of the statements that a run added are told in the error of a closure that does not settle. */
	private static final int EXAMPLES = 3;

	/** What stands for a graph that the backend does not keep whole, in {@link #deducedBefore}. */
	private static final Graph HIDDEN = GraphFactory.createDefaultGraph();

	private final Reasoner backend;
	/** The graphs closed in this evaluation, by exact content, with what the backend added to each (or {@link #HIDDEN}). */
	private final ContentKey.Keys keys = new ContentKey.Keys();
	private final Map<ContentKey, Graph> deducedBefore = new HashMap<>();
	private final ClosureMemo.Scope memo;
	private final EvaluationStats stats;
	/** Whether the backend is run again until a run adds nothing new (dec is called), or once, as Jena does. */
	private final boolean toFixedPoint;
	/** The common parts of the worlds of this evaluation and their closures, for the fixed point of each world when {@value CommonSeed#PROPERTY} is on. */
	private final CommonSeed seeds;
	/** The slices closed in this evaluation, by content, for the closures of the worlds that hold them again, or null when {@value SliceMemo#PROPERTY} is false. */
	private final SliceMemo sliceMemo;

	/**
	 * Creates the closures of one evaluation, to the fixed point or once.
	 *
	 * @param backend the domain inference backend
	 * @param memo the closures kept from the earlier evaluations, which know the schema bindings and the closures by statement
	 * @param stats the counters of the evaluation the worlds belong to
	 * @param toFixedPoint true if dec is called by the data: the backend is run until a run adds nothing new; false: once, as Jena
	 */
	BackendClosure(Reasoner backend, ClosureMemo.Scope memo, EvaluationStats stats, boolean toFixedPoint) {
		this.toFixedPoint = toFixedPoint;
		// the twin with the forward substitution of owl:sameAs for the fixed point, when -Ddec.opt.forwardEquality is on; the controls keep the backend as it is
		this.backend = toFixedPoint ? ForwardEquality.forFixedPoint(backend) : backend;
		this.memo = memo;
		this.stats = stats;
		this.seeds = toFixedPoint ? new CommonSeed(this.backend) : null;
		SliceMemo.Mode mode = SliceMemo.mode();
		this.sliceMemo = mode == SliceMemo.Mode.OFF ? null : new SliceMemo(mode);
	}

	/**
	 * Whether the system property {@value #FIXED_POINT_PROPERTY} asks for the fixed point of the backend, for the evaluations where dec is called.
	 *
	 * @return true if the property is true
	 */
	static boolean fixedPoint() {
		return Boolean.getBoolean(FIXED_POINT_PROPERTY);
	}

	/**
	 * The mode of the closures of this evaluation, which what an evaluation keeps for the next one must be made in too ({@link ClosureMemo.Entry}): the memo by content of this
	 * class lives as long as the evaluation, so it never holds a closure made in the other mode.
	 *
	 * @return true if the backend is run to its fixed point, false if once
	 */
	boolean toFixedPoint() {
		return toFixedPoint;
	}

	/**
	 * Whether the worlds of this evaluation may be cut in slices: the switch is on, and, with one run of the backend, the switch for it. A closure that is cut gives the stable part of what Jena gives
	 * and nothing that the fixed point of the whole world does not have, not always the same statements as the whole world's run (what Jena gives or not by the order of the nodes is not stable): so an
	 * evaluation that kept a closure made with the switch on is not the one that would be made with it off ({@link ClosureMemo.Entry}).
	 *
	 * @return true if the slicing acts in this evaluation
	 */
	boolean sliced() {
		return Slicing.enabled() && (toFixedPoint || Slicing.onePassEnabled());
	}

	/**
	 * The closure by statement of the RDFS backend, or null when the backend is not the RDFS one or is run once: that closure gives the fixed point of the backend, which Jena's
	 * single run does not (without dec the answer is what Jena gives).
	 *
	 * @return the service that closes by statement, or null
	 */
	RdfsClosure byStatement() {
		return toFixedPoint ? memo.rdfs(backend) : SharedReality.enabled() ? memo.rdfsOnePass(backend) : null;
	}

	/**
	 * The closure of a graph as read from the backend, as a new graph, in the mode of this evaluation; for a graph that the backend does not keep whole.
	 *
	 * @param input the statements to close
	 * @return the input with what the backend derives from it
	 */
	Graph close(Graph input) {
		return closedBy(backend, input, toFixedPoint, graph -> run(backend, graph));
	}

	/**
	 * Closes the input with the backend if one of the world's types has inference enabled; otherwise the input is the
	 * content. A circular counterpart is never closed: it is shown as declared.
	 */
	Graph infer(DecWorld world, Graph input) {
		if (world.isCircular() || !DecUtils.infers(world.types())) {
			return input;
		}
		return closureOf(input);
	}

	/**
	 * The closure of a content with the backend, whatever the world that holds it: what {@link #infer} gives for a world that infers. The closure of the content of a shared world
	 * for its answer is this, so it is the one a world that held that content alone would have, with the same memories.
	 *
	 * @param input the statements to close, not written
	 * @return the input with what the backend derives from it, or the input itself when the backend derives nothing at all (an inert one)
	 */
	Graph closureOf(Graph input) {
		if (memo.inert(backend)) {
			return input;
		}
		RdfsClosure byStatement = byStatement();
		RdfsClosure.Added added = byStatement == null ? null : byStatement.deductions(List.of(input));
		if (added == null) {
			// the identity rounds close a graph again and again, and the occurrences of a tree repeat the same input: a graph closed before in this evaluation is not closed
			// again (with an identity the closures of OWL Mini and Full, one for each occurrence, took more than twenty seconds for a thousand occurrences)
			Graph deduced = deducedByBackend(input);
			return deduced == null ? closeBound(input) : UnionGraph.of(List.of(input, deduced));
		}
		List<Graph> all = new ArrayList<>(added.layers().size() + 1);
		all.add(input);
		all.addAll(added.layers());
		return UnionGraph.of(all);
	}

	/** The closure of a graph under the backend with the schema of the graph compiled once, when the backend allows it, to its fixed point; else {@link #close}. */
	private Graph closeBound(Graph input) {
		SchemaBinding binding = memo.binding(backend);
		return closedBy(backend, input, toFixedPoint, graph -> {
			InfGraph bound = binding == null ? null : binding.bind(graph);
			return bound == null ? run(backend, graph) : copyOf(bound);
		});
	}

	/**
	 * The closure of a graph under a backend, as a new graph, run again on its own result until a run adds nothing new; {@link Discovery} uses it to read
	 * the declarations that follow from the schema axioms of the reality that are kept apart.
	 *
	 * @param backend the domain inference backend
	 * @param input the statements to close
	 * @return the input with what the backend derives from it, to the fixed point
	 * @throws IllegalStateException if the backend still adds statements at the cap of runs ({@value #RUNS_PROPERTY})
	 */
	static Graph close(Reasoner backend, Graph input) {
		return closedBy(backend, input, true, graph -> run(backend, graph));
	}

	/** One closure, counted once whatever the number of runs it took. */
	private static Graph closedBy(Reasoner backend, Graph input, boolean toFixedPoint, UnaryOperator<Graph> run) {
		Round round = settled(backend, input, toFixedPoint, (given, known) -> {
			Graph result = run.apply(given);
			// what an earlier run gave is kept: a run on the graph without the axioms of the backend does not give back all of it
			Graph all = known == input ? result : union(known, result);
			return new Round(all, all, () -> newIn(all, known), null);
		});
		Graph closed = toFixedPoint ? withClosedAxioms(backend, round.result()) : round.result();
		Diagnostics.current().closure(input.size(), closed.size());
		EvaluationStats.current().closure();
		EvaluationStats.current().closureSize(input.size(), closed.size());
		return closed;
	}

	/** The statements of two graphs, as a new graph. */
	private static Graph union(Graph first, Graph second) {
		Graph all = GraphFactory.createDefaultGraph();
		first.find().forEachRemaining(all::add);
		second.find().forEachRemaining(all::add);
		return all;
	}

	/**
	 * The graph with the closure of the axioms of the backend: what the axioms derive among themselves, which a run on a graph does not give when the axioms are not in the graph and
	 * is not the same for a graph with data ({@code rdfs:range rdfs:subPropertyOf rdfs:range}), whatever the graph is.
	 */
	private static Graph withClosedAxioms(Reasoner backend, Graph closed) {
		Set<Triple> missing = new HashSet<>();
		BackendAxioms.closed(backend).forEach(t -> {
			if (!closed.contains(t)) {
				missing.add(t);
			}
		});
		if (missing.isEmpty()) {
			return closed;
		}
		Graph all = copyOf(closed);
		missing.forEach(all::add);
		return all;
	}

	/** One run of the backend on a graph, as a new graph. */
	static Graph run(Reasoner backend, Graph input) {
		return copyOf(ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(input)).getGraph());
	}

	private static Graph copyOf(Graph source) {
		Graph copy = GraphFactory.createDefaultGraph();
		source.find().forEachRemaining(copy::add);
		return copy;
	}

	/**
	 * One run of the backend in {@link #settled}.
	 *
	 * @param result what the closure is if this is the last run that added something: the graph the run gave, or the statements added by every run so far
	 * @param known what the next run is compared with: all the statements known after this run
	 * @param added the statements of this run that what was known before it did not have
	 * @param nothingNew whether the run adds nothing new up to the blank nodes it invented, when the run knows better than {@link RenamedBlanks#addNothing} on {@code added} and what was known
	 *        (the runs on the slices of a world say it slice by slice, {@link SlicedRounds}), else null
	 */
	private record Round(Graph result, Graph known, Supplier<List<Triple>> added, BooleanSupplier nothingNew) {
	}

	/** One run of the backend on a graph. */
	@FunctionalInterface
	private interface Run {
		/**
		 * @param given the graph to run the backend on: the input, then what is known without the axioms of the backend, which the backend adds again whatever the graph is
		 *        (the runs after the first are as long as the first on the graph alone, and not as long as on the graph with the hundred statements of the axioms: E07-T022l)
		 * @param known what is known before the run
		 * @return the run, or null if it lacks a statement of the graph it was given (a rule hides it)
		 */
		Round on(Graph given, Graph known);
	}

	/**
	 * The one place where the backend is run until it settles: a run on the input, and again on its own result until a run adds nothing new up to the blank nodes it
	 * invented ({@link #onlyRenamed}); once, as Jena does, when {@code toFixedPoint} is false. The result is the first run if that adds nothing new to the input (as the
	 * closure always was), else the last run that added something.
	 *
	 * @return the round whose result is the answer, or null if a run lacked a statement it was given
	 * @throws IllegalStateException if the backend still adds statements at the cap of runs ({@value #RUNS_PROPERTY})
	 */
	private static Round settled(Reasoner backend, Graph input, boolean toFixedPoint, Run run) {
		int cap = maxRuns();
		Set<Triple> axioms = toFixedPoint ? BackendAxioms.notGivenAgain(backend) : Set.of();
		Graph typing = toFixedPoint ? BackendAxioms.typing(backend) : null;
		Graph known = input;
		Round last = null;
		for (int runs = 1;; runs++) {
			Graph data = runs == 1 ? known : without(known, axioms);
			EvaluationStats.current().backendRun();
			Round round = run.on(typing == null || typing.isEmpty() ? data : UnionGraph.of(List.of(data, typing)), known);
			if (round == null || !toFixedPoint) {
				if (round != null) {
					EvaluationStats.current().settledAfter(runs);
				}
				return round;
			}
			List<Triple> added = round.added().get();
			if (round.nothingNew() == null ? RenamedBlanks.addNothing(added, known, input) : round.nothingNew().getAsBoolean()) {
				if (runs > 2) {
					log.debug("the backend settled after " + runs + " runs on a graph of " + input.size() + " statements");
				}
				EvaluationStats.current().settledAfter(runs);
				return runs == 1 ? round : last;
			}
			if (runs >= cap) {
				throw notSettled(runs, known.size(), added);
			}
			last = round;
			known = round.known();
		}
	}

	/** What a graph holds without the axioms that the backend adds by itself. */
	static Graph without(Graph graph, Set<Triple> axioms) {
		Graph rest = GraphFactory.createDefaultGraph();
		graph.find().forEachRemaining(t -> {
			if (!axioms.contains(t)) {
				rest.add(t);
			}
		});
		return rest;
	}

	/** The statements of a graph that another graph does not have. */
	private static List<Triple> newIn(Graph graph, Graph known) {
		List<Triple> added = new ArrayList<>();
		var triples = graph.find();
		try {
			while (triples.hasNext()) {
				Triple t = triples.next();
				if (!known.contains(t)) {
					added.add(t);
				}
			}
		} finally {
			triples.close();
		}
		return added;
	}

	static int maxRuns() {
		int cap = Integer.getInteger(RUNS_PROPERTY, DEFAULT_MAX_RUNS);
		if (cap < 2) {
			throw new IllegalStateException("the system property " + RUNS_PROPERTY + " must be at least 2 (one run that closes and one that finds nothing more to add), not " + cap);
		}
		return cap;
	}

	private static IllegalStateException notSettled(int runs, int size, List<Triple> added) {
		return new IllegalStateException("the inference backend did not settle: run " + runs + " on a graph of " + size + " statements still added " + added.size()
			+ " (for example " + added.subList(0, Math.min(EXAMPLES, added.size())) + "); the cap is " + runs + " runs, set with the system property " + RUNS_PROPERTY);
	}

	/**
	 * The content of a world closed under an identity: the names are replaced by the equal ones before the inference, and again in what
	 * the inference derived, until nothing new is said. The rounds are capped at {@link #MAX_IDENTITY_ROUNDS}: when the cap is reached
	 * a line is logged at warning level and the content of the last round is the answer.
	 */
	Graph inferClosed(DecWorld world, Graph input, Identity identity, Set<Node> declaredBlanks) {
		Graph core = infer(world, identity.close(input));
		for (int round = 0; round < MAX_IDENTITY_ROUNDS; round++) {
			Diagnostics.current().identityRound();
			Graph closed = identity.close(core);
			if (HandedOn.of(closed, declaredBlanks).size() == HandedOn.of(core, declaredBlanks).size()) {
				return core;
			}
			core = infer(world, closed);
		}
		log.warn("the identity of a world did not settle after " + MAX_IDENTITY_ROUNDS + " rounds: " + world + "; the content of the last round is used");
		return core;
	}

	/**
	 * What the backend adds to a graph, as a graph of its own, to the fixed point: the closure is read once, and again on the input with what it added until a run adds
	 * nothing new, and only the statements that the input did not have are kept, so the content of a world is the input as it is plus this, not a copy of both. Null when
	 * a closure lacks a statement of what it was given (a rule hides it): the caller then reads the closure as it is. A graph with the same statements as one closed
	 * before in this evaluation is not closed again (the worlds of a tree repeat the same input, and OWL Mini and Full take a hundred milliseconds for each).
	 *
	 * @param input the statements to close, not written
	 * @return the statements the closure has and the input has not, or null
	 * @throws IllegalStateException if the backend still adds statements at the cap of runs ({@value #RUNS_PROPERTY})
	 */
	Graph deducedByBackend(Graph input) {
		ContentKey key;
		Graph again;
		synchronized (deducedBefore) {
			key = keys.of(input);
			again = deducedBefore.get(key);
		}
		if (again != null) {
			return again == HIDDEN ? null : withNewBlanks(again, input);
		}
		Graph deduced = runToFixedPoint(input);
		synchronized (deducedBefore) {
			deducedBefore.putIfAbsent(key, deduced == null ? HIDDEN : deduced);
		}
		return deduced;
	}

	/**
	 * What {@link #deducedByBackend} gave for a graph with the same statements, for another world: the backend is not run again on the same input, which the
	 * occurrences of a tree of contexts repeat many times (the same world cited in many contexts, receiving the same). The blank nodes the backend invented stay
	 * with their occurrence, as they do in a result that was computed (two worlds do not hold the same node): they are replaced by new ones.
	 */
	private static Graph withNewBlanks(Graph deduced, Graph input) {
		if (sharedLayer() && !inventsBlanks(deduced, input)) {
			return deduced;
		}
		Map<Node, Node> fresh = new HashMap<>();
		Graph copy = new SetGraph();
		var triples = deduced.find();
		try {
			while (triples.hasNext()) {
				Triple t = triples.next();
				copy.add(Triple.create(renamed(t.getSubject(), input, fresh), t.getPredicate(), renamed(t.getObject(), input, fresh)));
			}
		} finally {
			triples.close();
		}
		return fresh.isEmpty() ? deduced : copy;
	}

	private static boolean sharedLayer() {
		return !"false".equalsIgnoreCase(System.getProperty(SHARED_LAYER_PROPERTY));
	}

	/** Whether a graph has a blank node that the input does not have, which is one that the backend invented. */
	private static boolean inventsBlanks(Graph deduced, Graph input) {
		var triples = deduced.find();
		try {
			while (triples.hasNext()) {
				Triple t = triples.next();
				if ((t.getSubject().isBlank() && !isIn(t.getSubject(), input)) || (t.getObject().isBlank() && !isIn(t.getObject(), input))) {
					return true;
				}
			}
			return false;
		} finally {
			triples.close();
		}
	}

	private static boolean isIn(Node node, Graph input) {
		return input.contains(node, Node.ANY, Node.ANY) || input.contains(Node.ANY, Node.ANY, node);
	}

	private static Node renamed(Node node, Graph input, Map<Node, Node> fresh) {
		if (!node.isBlank() || isIn(node, input)) {
			return node;
		}
		return fresh.computeIfAbsent(node, n -> NodeFactory.createBlankNode());
	}

	/**
	 * One run to the fixed point on a graph, whatever the memo knows: what the closure adds to it, or null when a run lacks a statement of the graph. With
	 * {@value CommonSeed#PROPERTY} on, the fixed point starts from the input plus the closure of a common part that the input contains ({@link CommonSeed}): the answer is the
	 * seed that the input did not have plus what the runs add to the seeded input, the same ground statements by monotonicity and equivalent ones with blank nodes; if a run lacks a statement of the
	 * seeded graph, or the restrictions of the world are not certified ({@link CommonSeed#answerCertified}: a guard of OWL Full may have taken a witness away), the world is closed as without.
	 */
	private Graph runToFixedPoint(Graph input) {
		Set<Triple> seed = seeds != null && CommonSeed.enabled() ? seeds.seedFor(input, this::runUnseeded) : Set.of();
		if (!seed.isEmpty()) {
			Graph extra = new SetGraph();
			seed.forEach(extra::add);
			Graph deduced = runUnseeded(new LayeredGraph(input, extra));
			if (deduced != null && seeds.answerCertified(input, extra, deduced)) {
				stats.seed();
				return new LayeredGraph(extra, deduced);
			}
		}
		return runUnseeded(input);
	}

	/** The same without a seed: what the closure adds to a graph, or null when a run lacks a statement of the graph. */
	private Graph runUnseeded(Graph input) {
		long identifying = EvaluationStats.start();
		Slicing.Plan plan = Slicing.plan(input, backend, !toFixedPoint);
		stats.identification(EvaluationStats.Identification.CLOSURE, identifying, 0);
		if (plan != null) {
			Graph sliced = runSliced(input, plan);
			if (sliced != null) {
				return sliced;
			}
		}
		Graph[] deduced = { null };
		Round round = settled(backend, input, toFixedPoint, (given, known) -> {
			Graph more = addedBy(given, known);
			if (more == null) {
				return null;
			}
			deduced[0] = deduced[0] == null ? more : new LayeredGraph(deduced[0], more);
			return new Round(deduced[0], new LayeredGraph(input, deduced[0]), () -> more.find().toList(), null);
		});
		stats.closure();
		if (round == null) {
			return null;
		}
		Graph result = toFixedPoint ? withSharedAxioms(backend, input, round.result()) : round.result();
		Diagnostics.current().closure(input.size(), input.size() + result.size());
		stats.closureSize(input.size(), input.size() + result.size());
		return result;
	}

	/**
	 * The same for a world cut in slices ({@link Slicing}): the runs are made on the slices side by side ({@link SlicedRounds}) and stop where the runs on the whole world
	 * would; the answer is the statements of all the slices. Null when a run lacks a statement of its graph, and the caller then runs the world whole.
	 */
	private Graph runSliced(Graph input, Slicing.Plan firstPlan) {
		Set<Triple> axioms = toFixedPoint ? BackendAxioms.notGivenAgain(backend) : Set.of();
		// one run: what Jena gives for the slices in one run, with nothing that only the fixed point of the whole world has (the pretyping of the top class, the closed axioms given back)
		// the certificate of the merge of the groups by the witnesses: the facets of each slice are read from the closure that the backend made of it, here
		List<Triple> schemaTriples = firstPlan.schema().find().toList();
		WitnessMerge certifier = null;
		java.util.concurrent.ConcurrentMap<Set<Triple>, WitnessMerge.Facets> seen = new java.util.concurrent.ConcurrentHashMap<>();
		java.util.concurrent.ConcurrentMap<Set<Triple>, Graph> done = new java.util.concurrent.ConcurrentHashMap<>();
		boolean certifying = Slicing.certifiesWitnesses(schemaTriples, backend);
		if (Slicing.certified(schemaTriples, backend)) {
			try {
				certifier = WitnessMerge.prepared(backend, schemaTriples);
			} catch (WitnessMerge.Unmergeable e) {
				return null;
			}
		}
		WitnessMerge reader = certifier;
		java.util.function.BiFunction<Graph, Graph, Graph> run = reader == null ? this::addedBy : (given, known) -> {
			Set<Triple> content = new java.util.HashSet<>(given.find().toList());
			if (certifying) {
				// the closure of a slice that was not changed by a join is not made again
				Graph before = done.get(content);
				if (before != null) {
					return before;
				}
			}
			Graph added = addedBy(given, known, (in, closed) -> {
				WitnessMerge.Facets facets = reader.facetsOfClosed(content, closed);
				if (facets != null) {
					seen.put(content, facets);
				}
			});
			if (certifying && added != null) {
				done.put(content, added);
			}
			return added;
		};
		// what the memory of the slices keeps beside the first run of a slice: its facets for the certificate, which are read from the closure and not from the statements the run adds
		SliceMemo.Side side = reader == null ? null : new SliceMemo.Side() {
			@Override
			public Object take(Graph given) {
				return seen.get(new java.util.HashSet<>(given.find().toList()));
			}

			@Override
			public void restore(Graph given, Object kept) {
				seen.put(new java.util.HashSet<>(given.find().toList()), (WitnessMerge.Facets) kept);
			}
		};
		Slicing.Plan plan = firstPlan;
		while (true) {
			SlicedRounds rounds = new SlicedRounds(plan, input, run, graph -> without(graph, axioms), toFixedPoint ? BackendAxioms.typing(backend) : null, sliceMemo, side);
			Round round = settled(backend, input, toFixedPoint, (given, known) -> {
				SlicedRounds.Out out = rounds.round();
				return out == null ? null : new Round(out.result(), new LayeredGraph(input, out.result()), out::added, out.nothingNew());
			});
			if (round == null) {
				return null;
			}
			stats.closure();
			if (certifier != null) {
				List<Set<Triple>> contents = new ArrayList<>();
				for (Graph slice : plan.slices()) {
					Set<Triple> content = new java.util.HashSet<>(schemaTriples);
					content.addAll(slice.find().toList());
					contents.add(content);
				}
				WitnessMerge.Ties ties;
				try {
					ties = certifier.certifyTies(contents, seen);
				} catch (WitnessMerge.Unmergeable e) {
					return null;
				}
				if (!ties.none()) {
					if (!certifying) {
						// two slices are tied by a witness that the production closures show: the world is closed whole
						return null;
					}
					// fifth part: the slices that are tied are put together and only those are run again (the others are in `done`), to the fixed point
					WitnessMerge.Counters.UNMERGE_ROUNDS.increment();
					WitnessMerge.learn(backend, schemaTriples, ties.clusters());
					int[] component = WitnessMerge.components(plan.slices().size(), ties.pairs());
					int count = 0;
					for (int c : component) {
						count = Math.max(count, c + 1);
					}
					if (count < 2) {
						return null;
					}
					List<Graph> joined = new ArrayList<>();
					for (int c = 0; c < count; c++) {
						Graph slice = new SetGraph();
						int members = 0;
						for (int i = 0; i < component.length; i++) {
							if (component[i] == c) {
								plan.slices().get(i).find().forEachRemaining(slice::add);
								members++;
							}
						}
						if (members > 1) {
							WitnessMerge.Counters.UNMERGED_PIECES.add(members);
							WitnessMerge.Counters.REDONE_PIECES.increment();
						}
						joined.add(slice);
					}
					Map<Node, Integer> owner = new HashMap<>();
					plan.memberOwner().forEach((member, slice) -> owner.put(member, slice < 0 ? slice : component[slice]));
					plan = new Slicing.Plan(plan.schema(), plan.invents(), plan.derived(), owner, joined, plan.terms(), plan.groups(), plan.biggest());
					continue;
				}
			}
			Graph assembled = rounds.assemble(round.result());
			Graph result = toFixedPoint ? withSharedAxioms(backend, input, assembled) : assembled;
			Diagnostics.current().closure(input.size(), input.size() + result.size());
			EvaluationStats.current().closureSize(input.size(), input.size() + result.size());
			return result;
		}
	}

	/**
	 * What a world adds to its input when the closure holds the closed axioms of the backend: what the runs deduced, and the closed axioms that neither the input nor the runs have.
	 * When the input holds none of them (the usual case) the axioms are one graph shared by every world of the backend, and what the runs deduced is read without them, so a world
	 * does not build its own copy of the thousand statements that the axioms are for OWL; the two parts have no statement in common.
	 */
	private static Graph withSharedAxioms(Reasoner backend, Graph input, Graph deduced) {
		Graph axioms = BackendAxioms.closedGraph(backend);
		if (axioms.isEmpty()) {
			return deduced;
		}
		if (!sharedLayer()) {
			return withOwnAxioms(axioms, input, deduced);
		}
		var inputTriples = input.find();
		try {
			while (inputTriples.hasNext()) {
				if (axioms.contains(inputTriples.next())) {
					return withOwnAxioms(axioms, input, deduced);
				}
			}
		} finally {
			inputTriples.close();
		}
		Graph rest = new SetGraph();
		deduced.find().filterDrop(axioms::contains).forEachRemaining(rest::add);
		return rest.isEmpty() ? axioms : new LayeredGraph(rest, axioms);
	}

	/** The same for an input that holds some of the axioms: the ones it has not, and the runs did not give, in a graph of the world. */
	private static Graph withOwnAxioms(Graph axioms, Graph input, Graph deduced) {
		Graph extra = new SetGraph();
		axioms.find().forEachRemaining(t -> {
			if (!input.contains(t) && !deduced.contains(t)) {
				extra.add(t);
			}
		});
		return extra.isEmpty() ? deduced : new LayeredGraph(deduced, extra);
	}

	/**
	 * One run of the backend on a graph: the statements it gives that what is known has not, or null if the run lacks a statement of the graph.
	 *
	 * @param input the graph the backend is run on
	 * @param known what is known: the input, and the statements of the earlier runs that the input has not because they are the axioms of the backend
	 */
	private Graph addedBy(Graph input, Graph known) {
		return addedBy(input, known, null);
	}

	/** The same, and {@code tap} is given the input and the inference graph that closed it, when the closure is certified ({@link WitnessMerge}). */
	private Graph addedBy(Graph input, Graph known, java.util.function.BiConsumer<Graph, InfGraph> tap) {
		SchemaBinding binding = memo.binding(backend);
		InfGraph bound = binding == null ? null : binding.bind(input);
		Graph graph = bound != null ? bound : ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(input)).getGraph();
		Graph added = new SetGraph();
		int kept = 0;
		var closed = graph.find();
		try {
			while (closed.hasNext()) {
				Triple t = closed.next();
				if (input.contains(t)) {
					kept++;
				} else if (!known.contains(t)) {
					added.add(t);
				}
			}
		} finally {
			closed.close();
		}
		if (tap != null && graph instanceof InfGraph inf) {
			tap.accept(input, inf);
		}
		return kept == input.size() ? added : null;
	}
}
