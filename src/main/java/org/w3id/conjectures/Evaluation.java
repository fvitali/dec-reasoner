/*
 * SPDX-License-Identifier: MIT
 * Evaluation.java - one evaluation of the declared dataset: the answers the dataset gives.
 */
package org.w3id.conjectures;


import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.riot.system.PrefixMap;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * The outcome of evaluating the declared quads: the default graph (the reality with its DEC qualifications) and the
 * named graphs (the worlds of the reality's context), as they are queried. It is a pure function of the declared
 * data ({@link Snapshot}): nothing is written back to the declared store, nothing survives from a previous
 * evaluation, so a deletion followed by an evaluation gives what a load of the remainder would have given
 * (invariant "cancellare equivale a non aver mai caricato"). The answer does not depend on the logging level.
 *
 * <p>What the default graph holds: the reality inferred and enriched with the content of the worlds it receives; the
 * DEC statements and the triple terms as declared; the DEC types of every world a governing statement cites in the reality, and of every graph that a cognitive predicate cites anywhere
 * ({@code :g a dec:doxasticWorld}, {@code :g a dec:epistemicWorld}: only the most specific ones, as the world has them; the types of a world relative to another world are in that
 * world's graph); {@code dec:disagreesWith}, {@code dec:delusionalWorld} and {@code dec:inconsistentWorld} from the controls about the worlds of the reality's context ({@link WorldControls}: an epistemic world that is also delusional, or two epistemic worlds that clash, make {@code dec:reality a dec:inconsistentWorld}; those about a world inside another one, and a circular counterpart ({@code <counterpart> a dec:circularWorld}), are in the graph of the world that cites it, {@link NestedQualifications}); the
 * the content of the worlds cited as a triple term or a reification, in the form they were cited with (decision:
 * answers give the form of origin), so inferred content also comes back as {@code s p <<t>>} or as a reification.
 * A named graph holds one world of the reality's context.
 *
 * <p>State: the two views and the circles found, immutable after construction; nothing static. Created by
 * {@link DecDataset} (through its {@link EvaluationCache}) when something was written since the last one. Realises the invariant
 * "cancellare equivale a non aver mai caricato" and the decisions on how worlds are named in answers.
 */
final class Evaluation {
	/**
	 * What the configuration of the dataset gives an evaluation, and what the data may override
	 * ({@code [] dec:baseReasoner <uri>}, {@code [] dec:validate true|false} and {@code [] dec:useCounterparts auto|true|false}): the data win, and where they
	 * say nothing the configuration is used.
	 *
	 * @param baseReasoner the configured base reasoner
	 * @param defaultGraphType the type of the default graph
	 * @param validation the configured SHACL validation, or null when {@code dec:validate} is false in the configuration
	 * @param dataOnly the validation with no shapes file, for data that switch SHACL on where the configuration has it off
	 * @param reasoners how the reasoner a datum names is made (the URI is already checked as admitted)
	 * @param useCounterparts the configured {@code dec:useCounterparts}
	 * @param diagnostics the configured {@code dec:diagnostics}: what the evaluation writes to the log about itself
	 * @param closures the closures of the occurrences that the evaluations leave for the next one
	 * @param lazyWorlds whether the worlds that no answer needs at once are computed when something asks for them (the default), or all of them first
	 */
	record Settings(Reasoner baseReasoner, String defaultGraphType, Validation validation, Validation dataOnly,
			Function<String, Reasoner> reasoners, UseCounterparts useCounterparts, Diagnostics.Options diagnostics, ClosureMemo closures, boolean lazyWorlds) {
		/**
		 * The use of the counterparts to apply given what the data say.
		 *
		 * @param declarations the options read from the data
		 * @return the value of the data, else the configured one
		 */
		UseCounterparts useCounterpartsFor(Declarations declarations) {
			return declarations.useCounterparts() == null ? useCounterparts : declarations.useCounterparts();
		}

		/**
		 * The base reasoner to use given what the data say.
		 *
		 * @param declarations the options read from the data
		 * @return the reasoner of the data, else the configured one
		 */
		Reasoner baseReasonerFor(Declarations declarations) {
			return declarations.baseReasoner() == null ? baseReasoner : reasoners.apply(declarations.baseReasoner());
		}

		/**
		 * The SHACL validation to use given what the data say.
		 *
		 * @param declarations the options read from the data
		 * @return the validation: none if the data switch SHACL off, the configured one if the data say nothing, the
		 *         configured one (or, if the configuration has none, the one with the shapes of the data only) if they switch it on
		 */
		Validation validationFor(Declarations declarations) {
			Boolean choice = declarations.validate();
			if (choice == null) {
				return validation;
			}
			return !choice ? null : validation != null ? validation : dataOnly;
		}
	}

	/**
	 * The declared data an evaluation starts from, copied out of the store so that the evaluation does not hold a
	 * transaction while it runs.
	 *
	 * @param reality the declared default graph
	 * @param named the declared named graphs that have at least one statement, by name
	 * @param prefixes the prefixes of the dataset, used to abbreviate the labels of the counterparts, or null
	 */
	record Snapshot(Graph reality, Map<Node, Graph> named, PrefixMap prefixes) {
		/**
		 * The declared data with no prefixes: the labels of the counterparts then use the IRIs.
		 *
		 * @param reality the declared default graph
		 * @param named the declared named graphs that have at least one statement, by name
		 */
		Snapshot(Graph reality, Map<Node, Graph> named) {
			this(reality, named, null);
		}

		/**
		 * Tells whether nothing is declared at all.
		 *
		 * @return true if the reality and every named graph are empty
		 */
		boolean isEmpty() {
			return reality.isEmpty() && named.isEmpty();
		}

		/**
		 * Tells whether the data call dec: some declared statement, in the default graph or in a named graph, has a
		 * subject, a predicate or an object in the DEC namespace. When none does, the reasoner answers as a plain
		 * Fuseki with inference would: no version statements, no shapes written in the data.
		 *
		 * @return true if some declared statement has a term in the DEC namespace
		 */
		boolean callsDec() {
			return hasDecTerm(reality) || named.values().stream().anyMatch(Snapshot::hasDecTerm);
		}

		private static boolean hasDecTerm(Graph graph) {
			return graph.find().filterKeep(DecUtils::isDecStatement).hasNext();
		}
	}

	private final Graph defaultView;
	private final Map<Node, Graph> namedViews;
	private final Counterparts counterparts;
	private final java.util.function.Supplier<List<String>> circles;
	private final UseCounterparts useCounterparts;
	private final boolean callsDec;
	private final EvaluationStats stats;

	private Evaluation(Graph defaultView, Map<Node, Graph> namedViews, Counterparts counterparts, java.util.function.Supplier<List<String>> circles,
			UseCounterparts useCounterparts, boolean callsDec, EvaluationStats stats) {
		this.stats = stats;
		this.useCounterparts = useCounterparts;
		this.callsDec = callsDec;
		this.defaultView = defaultView;
		this.namedViews = namedViews;
		this.counterparts = counterparts;
		this.circles = circles;
	}

	/**
	 * What this evaluation computed and what it reused, and the time of each phase.
	 *
	 * @return the counters of this evaluation
	 */
	EvaluationStats stats() {
		return stats;
	}

	/**
	 * Tells whether the data of this evaluation call dec ({@link Snapshot#callsDec()}). When they do not, the reasoner answers as a
	 * plain Fuseki with inference would, errors included.
	 *
	 * @return true if some declared statement has a term in the DEC namespace
	 */
	boolean callsDec() {
		return callsDec;
	}

	/**
	 * Subject of the version statements: a blank node, as in 1.x, but with a fixed label instead of a fresh one, so that
	 * the answer stays a function of the declared data alone (invariant "Due piani": two evaluations of the same data
	 * give identical answers, which the deletion differential tests compare label by label).
	 */
	private static final Node BUILD_INFO_SUBJECT = NodeFactory.createBlankNode("dec-build-info");

	/**
	 * Adds the automatic version statements to the default graph of the answer, as the 1.x reasoner did: one blank
	 * node with {@code dec:buildTime} and {@code dec:buildVersion}, both plain string literals. They live only in the
	 * answer (invariant "Due piani"): never stored, never fed to the inference. A missing datum is left out. The caller
	 * adds them only when the data call dec ({@link Snapshot#callsDec()}).
	 */
	private static void addBuildInfo(Graph view, String version, String buildTime) {
		Node subject = BUILD_INFO_SUBJECT;
		if (buildTime != null) {
			view.add(Triple.create(subject, NodeFactory.createURI(DecUtils.decPrefix + "buildTime"), NodeFactory.createLiteral(buildTime)));
		}
		if (version != null) {
			view.add(Triple.create(subject, NodeFactory.createURI(DecUtils.decPrefix + "buildVersion"), NodeFactory.createLiteral(version)));
		}
	}

	/**
	 * The evaluation of an empty dataset: no named graph, and a default graph that holds what the base reasoner says on
	 * its own (its axioms), as a Fuseki with the same inference would answer on an empty dataset. A default graph that
	 * does not infer (verbatim) holds nothing. The store stays empty: the axioms are in the answer only.
	 *
	 * @param backend the domain inference backend
	 * @param defaultGraphType the type of the default graph
	 * @param useCounterparts the configured {@code dec:useCounterparts}: the data say nothing
	 * @return an evaluation with no named graph
	 */
	static Evaluation empty(Reasoner backend, String defaultGraphType, UseCounterparts useCounterparts) {
		Graph view = DecUtils.infers(List.of(defaultGraphType)) ? OriginForms.backendAxioms(backend, false) : GraphFactory.createDefaultGraph();
		return new Evaluation(view, Collections.emptyMap(), Counterparts.none(), List::of, useCounterparts, false, new EvaluationStats());
	}

	/**
	 * Evaluates a snapshot: declarations, tree of worlds, permeation and inference, controls, then the assembly of the
	 * answers. Called by {@link DecDataset} when the cache has no evaluation for the state of the store. The deadline is
	 * checked between the steps and the worlds; when it expires nothing is returned, so no partial evaluation exists.
	 *
	 * @param snapshot the declared data
	 * @param settings the configuration of the dataset, which the options written in the data may override
	 * @param version the version of the reasoner, or null if unknown; goes into the answer as {@code dec:buildVersion}
	 * @param buildTime the build time as text, or null if unknown; goes into the answer as {@code dec:buildTime}
	 * @param deadline the time cap of the request
	 * @return the answers, with the report as the named graph {@code dec:validationReport} when validating; the
	 *         evaluation of an empty dataset ({@link #empty}) if nothing is declared
	 * @throws IllegalArgumentException if the options written in the data are not admitted or conflict
	 * @throws Deadline.Expired if the deadline passed
	 */
	static Evaluation of(Snapshot snapshot, Settings settings, String version, String buildTime, Deadline deadline) {
		Diagnostics diagnostics = Diagnostics.begin(settings.diagnostics());
		EvaluationStats stats = EvaluationStats.begin();
		long started = EvaluationStats.start();
		boolean answered = false;
		try {
			Evaluation evaluation = evaluate(snapshot, settings, version, buildTime, deadline, diagnostics, stats);
			stats.finish(started);
			answered = true;
			return evaluation;
		} catch (OutOfMemoryError error) {
			diagnostics.outOfMemory(error);
			throw error;
		} finally {
			EvaluationStats.end();
			diagnostics.end(answered);
		}
	}

	private static Evaluation evaluate(Snapshot snapshot, Settings settings, String version, String buildTime, Deadline deadline, Diagnostics diagnostics,
			EvaluationStats stats) {
		String defaultGraphType = settings.defaultGraphType();
		if (snapshot.isEmpty()) {
			return empty(settings.baseReasoner(), defaultGraphType, settings.useCounterparts());
		}
		ClosureMemo.Scope memo = settings.closures().begin();
		snapshot = memo.canonical(snapshot);
		boolean callsDec = snapshot.callsDec();
		// the backend is run to its fixed point only where dec is called and the option is on; else once, as Jena and Fuseki
		boolean toFixedPoint = callsDec && BackendClosure.fixedPoint();
		Declarations declarations = Declarations.read(snapshot.reality());
		Reasoner backend = settings.baseReasonerFor(declarations);
		Validation validation = settings.validationFor(declarations);
		UseCounterparts useCounterparts = settings.useCounterpartsFor(declarations);
		boolean mayDerive = Discovery.mayDerive(backend, snapshot);
		// the identity is looked at only when the data can say something about it (transparency, and the classic reification with auto)
		boolean identityLive = useCounterparts != UseCounterparts.TRUE && Identity.mayDerive(backend, snapshot);
		WorldAliases aliases = identityLive && useCounterparts == UseCounterparts.FALSE ? WorldAliases.create() : WorldAliases.none();
		if (aliases != WorldAliases.none()) {
			// the identity that the reality writes holds in every world below it: the actors that are one are one from the first pass, not only after a pass has found it
			aliases.mergeActors(Identity.of(snapshot.reality(), Identity.NONE));
		}
		DerivedCitations discovered = new DerivedCitations();
		boolean lazyLevels = LazyLevel.mode() != LazyLevel.Mode.OFF && callsDec && aliases == WorldAliases.none() && useCounterparts != UseCounterparts.FALSE
			&& (!mayDerive || LazyLevel.schemaCannotDeriveCitations(backend, declarations, snapshot));
		NestedQualifications nested = new NestedQualifications();
		WorldRegistry registry;
		DecWorld reality;
		int round = 0;
		Permeation permeation;
		while (true) {
			// a pass; what it finds out (declarations of predicates, citations, worlds that are one) is written into the data of this evaluation, and a new pass follows
			SharedOccurrences.Sharing sharing = SharedOccurrences.Sharing.of(declarations, snapshot, identityLive, identityLive && useCounterparts == UseCounterparts.FALSE);
			registry = new WorldRegistry(declarations, snapshot.named(), defaultGraphType, useCounterparts, discovered, aliases, sharing, deadline);
			registry.lazyNested(lazyLevels && round == 0);
			long phase = EvaluationStats.start();
			try (Diagnostics.Step step = diagnostics.step("worlds")) {
				reality = round == 0 ? registry.reuse(memo.previousTree(), snapshot.reality()) : null;
				if (reality == null) {
					reality = registry.build(snapshot.reality());
					for (int attempt = 0; !registry.sharingHolds(); attempt++) {
						// the occurrences that contexts share are not all alike: a shared world declared above them while the tree grew, or a circular counterpart below one of them, which has the
						// name of its chain: one occurrence for every path of those graphs, or of all of them when that is not it
						sharing = attempt < 2 && !registry.circularBelowShared().isEmpty() ? sharing.without(registry.circularBelowShared()) : SharedOccurrences.Sharing.off();
						registry = new WorldRegistry(declarations, snapshot.named(), defaultGraphType, useCounterparts, discovered, aliases, sharing, deadline);
						registry.lazyNested(lazyLevels && round == 0);
						reality = registry.build(snapshot.reality());
					}
				}
			}
			if (LazyLevel.mode() == LazyLevel.Mode.VERIFY && registry.hasPendingLevels()) {
				verifyLevels(registry, reality, new WorldRegistry(declarations, snapshot.named(), defaultGraphType, useCounterparts, discovered, aliases, sharing, deadline), snapshot.reality());
			}
			stats.add(EvaluationStats.Phase.TREE, phase);
			stats.addCounter(EvaluationStats.Counter.SHARED_CITATIONS, registry.sharedCitations());
			stats.setCounter(EvaluationStats.Counter.UNSHARED_GRAPHS, registry.unsharedGraphs());
			permeation = new Permeation(backend, declarations, useCounterparts, identityLive, toFixedPoint, deadline, memo);
			Permeation known = permeation;
			registry.onLevelBuilt((container, made) -> known.adopt(made));
			registry.afterLevel(nested::levelBuilt);
			phase = EvaluationStats.start();
			try (Diagnostics.Step step = diagnostics.step("permeation")) {
				permeation.evaluate(reality, registry.epistemicUnion(), settings.lazyWorlds(), mayDerive);
			}
			stats.add(EvaluationStats.Phase.PERMEATION, phase);
			boolean grew;
			phase = EvaluationStats.start();
			try (Diagnostics.Step step = diagnostics.step("discovery")) {
				grew = Discovery.widen(snapshot, registry, reality, declarations, mayDerive, discovered);
				grew |= aliases != WorldAliases.none() && aliases.merge(WorldAliases.worldsThatAreOne(permeation.realityIdentity(), reality));
				grew |= aliases != WorldAliases.none() && aliases.mergeActors(permeation.realityIdentity());
			}
			stats.add(EvaluationStats.Phase.DISCOVERY, phase);
			List<DecWorld> below = reality.descendants();
			stats.pass(1 + below.size() + (registry.epistemicUnion() == null ? 0 : 1));
			stats.worlds(reality, below);
			diagnostics.pass(round + 1, grew, reality);
			if (!grew) {
				break;
			}
			if (++round >= Discovery.MAX_ROUNDS) {
				DecLog.of(DecLog.DATASET).warn("the discovery of worlds did not settle after " + round + " passes");
				break;
			}
			deadline.check();
			declarations = Declarations.read(snapshot.reality());
		}

		Permeation lastPermeation = permeation;
		long phase = EvaluationStats.start();
		Graph derived = GraphFactory.createDefaultGraph();
		// the counterparts are told apart as the controls need their names: a request for a control names a world as the answers do, and the qualifications and the report
		// give it the name it has there; the qualifications of a world inside another one are written in the graph of the one that contains it
		Graph[] ownVocabulary = new Graph[1];
		Predicate<Triple> noise = t -> {
			synchronized (ownVocabulary) {
				if (ownVocabulary[0] == null) {
					ownVocabulary[0] = OriginForms.backendAxioms(backend, toFixedPoint);
				}
				return OriginForms.isBackendNoise(t, ownVocabulary[0]);
			}
		};
		WrittenCircles.mark(reality, registry, derived, nested);
		Counterparts counterparts = new Counterparts(declarations, reality, aliases, lastPermeation, noise, snapshot.prefixes(), nested, stats, registry::lazyCircles);
		WorldControls controls = new WorldControls(declarations, backend, registry.realityWorld(reality), reality, derived, validation, new WorldFragments(reality, callsDec), deadline,
			lastPermeation::ensure, counterparts::askableNames, counterparts::namesForControls, nested, mayDerive);
		try (Diagnostics.Step step = diagnostics.step("controls")) {
			controls.run();
		}
		stats.add(EvaluationStats.Phase.CONTROLS, phase);
		if (registry.levelCount() > 0) {
			// the controls may have built levels that were not: the occurrences of the tree are the ones it has now
			List<DecWorld> now = reality.descendants();
			stats.worlds(reality, now);
			stats.occurrencesNow(1 + now.size() + (registry.epistemicUnion() == null ? 0 : 1));
		}
		deadline.check();
		phase = EvaluationStats.start();

		// the answer is assembled in a new graph: derived statements (types, qualifications, restored forms) are only
		// part of the answer, they never go back to the declared store nor feed the inference
		// the closed reality is read in place and not copied (-Ddec.opt.sharedReality): what the answer adds and takes away is all it writes
		Graph view;
		if (SharedReality.enabled()) {
			Graph derivedNow = GraphFactory.createDefaultGraph();
			addAll(derivedNow, derived);
			view = new AnswerGraph(UnionGraph.of(List.of(reality.core(), reality.extras(), derivedNow)));
		} else {
			view = GraphFactory.createDefaultGraph();
			addAll(view, reality.core());
			addAll(view, reality.extras());
			addAll(view, derived);
		}
		Map<Node, Graph> named = new LinkedHashMap<>();

		// the views stay lazy when the tree had levels that were not built, even if reading a name has made them since (the index of the names makes all): their controls wait for the view
		boolean lazyViews = registry.levelCount() > 0;
		Declarations answered = declarations;
		Graph axioms = reality.children().values().stream().anyMatch(w -> w.kind() == DecWorld.Kind.ANONYMOUS)
			? OriginForms.backendAxioms(backend, toFixedPoint) : GraphFactory.createDefaultGraph();
		for (DecWorld world : reality.children().values()) {
			deadline.check();
			if (world.kind() == DecWorld.Kind.NAMED) {
				AnswerVocabulary.addTypes(view, world, world.origins(), true);
				// the view says the types and the qualifications of the worlds of the level of the world: when that level is not built, it is made when something reads the view
				Graph worldView = lazyViews ? new LazyView(() -> counterparts.viewOf(world), pattern -> counterparts.heldRows(world, pattern, lastPermeation),
					() -> UnionGraph.of(List.of(world.core(), world.extras()))) : counterparts.viewOf(world);
				if (world.hasType("shared") && !world.isCircular()) {
					// a shared world shows what is written and what the base reasoner derives from it alone, made only when an answer reads the graph
					Graph written = worldView;
					worldView = new SharedClosedView(written, () -> lastPermeation.sharedConsequences(world));
				}
				for (Node name : world.origins()) {
					named.put(name, worldView);
				}
			} else {
				OriginForms.restoreOriginForm(view, world, axioms);
			}
		}
		counterparts.qualifyNameless(view);
		if (callsDec) {
			addBuildInfo(view, version, buildTime);
		}
		// what the answer says about the counterparts is a function of the tree alone: with the tree of the evaluation before it is the graph of that one
		Graph describing = registry.reusedCounterpartView();
		if (describing == null) {
			describing = GraphFactory.createDefaultGraph();
			counterparts.describe(describing);
		}
		AnswerVocabulary.addCognitive(view, declarations);
		AnswerVocabulary.dropRedundantTypes(view, reality.declared(), describing);
		Graph answer = describing.isEmpty() ? view : new LayeredGraph(view, describing);
		if (controls.validationReport() != null) {
			named.put(Validation.REPORT_GRAPH, controls.validationReport());
		}
		stats.add(EvaluationStats.Phase.VIEWS, phase);
		memo.keepTree(registry.keep(reality, snapshot.reality(), snapshot.named(), round == 0, describing));
		memo.publish();
		// the circular counterparts of the levels that are not built are told when somebody asks for them: they are made then
		WorldRegistry finalRegistry = registry;
		List<String> circlesNow = lazyViews ? null : List.copyOf(registry.circles());
		java.util.function.Supplier<List<String>> circles = circlesNow != null ? () -> circlesNow : memoized(finalRegistry::circles);
		return new Evaluation(answer, named, counterparts, circles, useCounterparts, callsDec, stats);
	}

	/**
	 * The mode {@code verify} of {@code -Ddec.opt.lazyNested}: builds every level of the tree, and the tree made all at once, and fails when an occurrence differs (identity, types,
	 * circular, shared, forms, donors in order) or the circles told are not the same.
	 */
	private static void verifyLevels(WorldRegistry lazy, DecWorld lazyRoot, WorldRegistry eager, Graph reality) {
		eager.lazyNested(false);
		DecWorld eagerRoot = eager.build(reality);
		Set<String> built = shapes(lazyRoot.allDescendants());
		Set<String> full = shapes(eagerRoot.allDescendants());
		if (!built.equals(full) || !lazy.circles().equals(eager.circles())) {
			Set<String> only = new java.util.TreeSet<>(built);
			only.removeAll(full);
			Set<String> missing = new java.util.TreeSet<>(full);
			missing.removeAll(built);
			throw new IllegalStateException("the levels built when asked for are not the tree built at once: only in the first " + only.stream().limit(5).toList() + ", only in the second "
				+ missing.stream().limit(5).toList() + ", circles " + lazy.circles().equals(eager.circles()));
		}
	}

	private static Set<String> shapes(List<DecWorld> worlds) {
		Set<String> shapes = new java.util.TreeSet<>();
		for (DecWorld world : worlds) {
			shapes.add(world.id() + " " + world.types() + " " + world.isCircular() + " " + world.isInterned() + " " + world.origins() + " " + world.donors().stream().map(DecWorld::id).toList());
		}
		return shapes;
	}

	/** A function that is computed once, the first time it is asked for. */
	private static java.util.function.Supplier<List<String>> memoized(java.util.function.Supplier<List<String>> source) {
		List<List<String>> known = new ArrayList<>(1);
		return () -> {
			synchronized (known) {
				if (known.isEmpty()) {
					known.add(source.get());
				}
				return known.get(0);
			}
		};
	}

	/**
	 * The use of the counterparts this evaluation was made with: the one the data write ({@code [] dec:useCounterparts}), else the configured one.
	 *
	 * @return the effective {@code dec:useCounterparts}
	 */
	UseCounterparts useCounterparts() {
		return useCounterparts;
	}

	/** Copies every statement of {@code source} into {@code target}. */
	private static void addAll(Graph target, Graph source) {
		source.find().forEachRemaining(target::add);
	}

	/**
	 * The default graph as queried.
	 *
	 * @return the reality with its inferences, DEC qualifications and restored forms
	 */
	Graph defaultView() {
		return defaultView;
	}

	/**
	 * The named graph (a world of the reality's context) as queried.
	 *
	 * @param name the graph name, or the name of a counterpart
	 * @return the world's graph, or an empty graph if there is none of that name
	 */
	Graph namedView(Node name) {
		Graph view = namedViews.get(name);
		if (view == null) {
			view = counterparts.view(name);
		}
		return view != null ? view : GraphFactory.createDefaultGraph();
	}

	/**
	 * The names of the worlds of the reality's context that SPARQL can query as graphs: the declared named graphs and
	 * the worlds only cited by a governing statement (possibly empty, possibly holding what they receive).
	 *
	 * @return the graph names; worlds without a name and counterparts in other contexts are not among them
	 */
	Set<Node> graphNames() {
		return namedViews.keySet();
	}

	/**
	 * Tells whether a name is the counterpart of a world of this evaluation. Counterparts are not listed
	 * ({@link #graphNames()}), but a graph named explicitly exists for SPARQL.
	 *
	 * @param name a graph name
	 * @return true if it names a counterpart
	 */
	boolean isCounterpart(Node name) {
		return counterparts.view(name) != null;
	}

	/**
	 * The term of the declared statement that a term seen in the answers stands for.
	 *
	 * @param graph the graph the statement is declared in
	 * @param term the subject or the object as the answers show it
	 * @return the graph name when {@code term} is a counterpart cited in {@code graph}, the forms of the world when it has no name, else {@code term}
	 */
	List<Node> declaredTerms(Node graph, Node term) {
		return counterparts.declaredNames(graph, term);
	}

	/**
	 * The circular counterparts found while building the worlds.
	 *
	 * @return one message per citation that produced a circular counterpart, sorted; empty when there were none
	 */
	List<String> circles() {
		return circles.get();
	}

	/**
	 * The quads matching a pattern.
	 *
	 * @param g {@code Node.ANY} for every graph, null or a default graph name for the default graph, else a graph name
	 * @param s subject pattern, null or ANY for any
	 * @param p predicate pattern
	 * @param o object pattern
	 * @return the matching quads; default graph statements carry {@link Quad#defaultGraphNodeGenerated}
	 */
	Iterator<Quad> quads(Node g, Node s, Node p, Node o) {
		List<Quad> found = new ArrayList<>();
		if (g == Node.ANY || g == null || Quad.isDefaultGraph(g)) {
			defaultView.find(s, p, o).forEachRemaining(t -> found.add(Quad.create(Quad.defaultGraphNodeGenerated, t)));
		}
		if (g == Node.ANY) {
			namedQuads(found, null, s, p, o);
		} else if (g != null && !Quad.isDefaultGraph(g)) {
			namedQuads(found, g, s, p, o);
		}
		return found.iterator();
	}

	/**
	 * The quads of the named graphs matching a pattern.
	 *
	 * @param g a graph name, or null or {@code Node.ANY} for every named graph
	 * @param s subject pattern
	 * @param p predicate pattern
	 * @param o object pattern
	 * @return the matching quads
	 */
	Iterator<Quad> namedQuads(Node g, Node s, Node p, Node o) {
		List<Quad> found = new ArrayList<>();
		namedQuads(found, g == Node.ANY ? null : g, s, p, o);
		return found.iterator();
	}

	/** Appends to {@code found} the quads of the named view called {@code g} (every named view if {@code g} is null); the counterparts only answer to their own name. */
	private void namedQuads(List<Quad> found, Node g, Node s, Node p, Node o) {
		Graph counterpart = g == null ? null : counterparts.view(g);
		if (counterpart != null) {
			counterpart.find(s, p, o).forEachRemaining(t -> found.add(Quad.create(g, t)));
		}
		for (Map.Entry<Node, Graph> view : namedViews.entrySet()) {
			if (g == null || g.equals(view.getKey())) {
				view.getValue().find(s, p, o).forEachRemaining(t -> found.add(Quad.create(view.getKey(), t)));
			}
		}
	}
}
