/*
 * SPDX-License-Identifier: MIT
 * DecDataset.java - the DEC dataset: declared store, updates, and queries answered by an evaluation.
 */
package org.w3id.conjectures;

import java.lang.ref.WeakReference;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.query.ARQ;
import org.apache.jena.query.Dataset;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.engine.main.QC;
import org.apache.jena.tdb2.TDB2Factory;

/**
 * The DEC dataset: a Jena {@link DatasetGraph} whose storage holds only what was declared, exactly as it was
 * inserted, and which answers queries with the evaluation of the declared data ({@link Evaluation}).
 *
 * <p>Place in the model: the facade Jena and Fuseki see. Updates go to the storage; the next read evaluates again,
 * from the declared data alone. Nothing the evaluation derives (inferences, permeated content, DEC qualifications)
 * is ever written back, so a deletion followed by a read gives what a load of the remainder would give (invariant
 * "cancellare equivale a non aver mai caricato"). Which evaluation answers a read, and when it is made again, is
 * decided by the {@link EvaluationCache} the dataset owns; the guarantee under concurrent reads and writes is
 * described in ARCHITETTURA.md.
 *
 * <p>What only forwards lives in {@link ForwardingDatasetGraph}, the writes in {@link DeclaredWrites}, the execution under a time cap
 * in {@link CappedEvaluator} and the build counter in {@link BuildInfo}.
 *
 * <p>State: the declared store; the base reasoner, the type of the default graph and the SHACL validation, fixed at
 * construction; the cache of the evaluation. Static: a weak reference to the last dataset constructed ({@link #getInstance()}), the version prefix. Realises
 * the decision that the declared graph is the only thing that is written.
 */
public class DecDataset extends ForwardingDatasetGraph {
	private static final DecLog log = DecLog.of(DecLog.DATASET);
	/** Prefix of the version string; the build counter follows. */
	private static String baseversion = "2.0.";
	/** Build time, e.g. "13 Sep 2025 18:42:10 CEST"; null if build-info.properties is absent. Shown in the log and in test reports. */
	public String buildtime = null;
	/** Version of the reasoner, {@code 2.0.<build counter>}. */
	public String version = null;

	/**
	 * The dataset constructed last, weakly: a strong reference would keep it (with its cache of evaluation, its store and, through its base reasoner, the entries that the static memories of the slicing
	 * hold for it) alive after Fuseki removed it, which with a dataset per session of the viewer is a leak. Whoever serves a dataset holds it strongly, so while it is served this is it.
	 */
	private static volatile WeakReference<DecDataset> instance = new WeakReference<>(null);
	/** The declared data: what was inserted, never what was derived. */
	private final DatasetGraph datasetGraph;
	private final Reasoner baseReasoner;
	/** The type of the default graph: epistemic (the default), doxastic or verbatim. */
	private final String defaultGraphType;
	private final int queryTimeout;
	/** The configured SHACL validation, or null when {@code dec:validate} is false and SHACL is off unless the data switch it on. */
	private final Validation validation;
	/** The validation with the shapes written in the data only, for data that switch SHACL on where the configuration has it off. */
	private final Validation dataOnlyValidation = Validation.dataOnly();
	/** The rules file of the configuration, which a generic rule reasoner named by the data needs. */
	private final String rulesFile;
	/** The base reasoners that the data named, created once each. */
	private final Map<String, Reasoner> dataReasoners = new ConcurrentHashMap<>();
	private final Evaluation.Settings settings;
	private final EvaluationCache cache;
	/** How many evaluations this dataset made: one per state of the data that was read, whatever the number of reads. */
	private final AtomicInteger evaluationsMade = new AtomicInteger();
	/** Runs the evaluations of the requests that have a time cap in threads of their own. */
	private final CappedEvaluator evaluators = new CappedEvaluator();
	/** The writes, which store in the declared data and remove from it. */
	private final DeclaredWrites writes;

	/**
	 * Constructs a DecDataset with the specified parameters.
	 *
	 * @param location the location of the dataset
	 * @param useTDB2 whether to use TDB2
	 * @param unionDefaultGraph accepted from the configuration and ignored: the default graph is never the union of the named ones
	 * @param queryTimeout the time cap of a request in milliseconds, evaluation included; zero or less for no cap
	 * @param baseReasoner the base reasoner to use
	 * @param levels the logging levels, as in {@link DecLog#configure}
	 */
	public DecDataset(
			String location,
			boolean useTDB2,
			boolean unionDefaultGraph,
			int queryTimeout,
			Reasoner baseReasoner,
			String levels) {
		this(location, useTDB2, unionDefaultGraph, queryTimeout, baseReasoner, levels, DecUtils.DEFAULT_GRAPH_TYPE);
	}

	/**
	 * Constructs a DecDataset with the specified parameters, including the type of the default graph.
	 *
	 * @param location the location of the dataset
	 * @param useTDB2 whether to use TDB2
	 * @param unionDefaultGraph accepted from the configuration and ignored: the default graph is never the union of the named ones
	 * @param queryTimeout the time cap of a request in milliseconds, evaluation included; zero or less for no cap
	 * @param baseReasoner the base reasoner to use
	 * @param levels the logging levels, as in {@link DecLog#configure}
	 * @param defaultGraphType the type of the default graph ({@code dec:defaultGraphType}): {@code epistemic} (the default:
	 *        the default graph is part of dec:reality and receives the epistemic worlds), {@code doxastic} (a belief: it
	 *        receives shared worlds, infers locally and gives nothing) or {@code verbatim} (it only holds what was
	 *        asserted); with the last two dec:reality is the union of the epistemic worlds alone
	 * @throws IllegalArgumentException if the type is none of the three
	 */
	public DecDataset(
			String location,
			boolean useTDB2,
			boolean unionDefaultGraph,
			int queryTimeout,
			Reasoner baseReasoner,
			String levels,
			String defaultGraphType) {
		this(location, useTDB2, unionDefaultGraph, queryTimeout, baseReasoner, levels, defaultGraphType, null);
	}

	/**
	 * Constructs a DecDataset with the specified parameters, including the SHACL shapes the worlds are validated with.
	 * SHACL is on: the shapes written in the worlds apply too.
	 *
	 * @param location the location of the dataset
	 * @param useTDB2 whether to use TDB2
	 * @param unionDefaultGraph accepted from the configuration and ignored: the default graph is never the union of the named ones
	 * @param queryTimeout the time cap of a request in milliseconds, evaluation included; zero or less for no cap
	 * @param baseReasoner the base reasoner to use
	 * @param levels the logging levels, as in {@link DecLog#configure}
	 * @param defaultGraphType the type of the default graph, as in the constructor without shapes
	 * @param shapes the global SHACL shapes ({@code dec:shapesFile}) the closure of each world is validated with after the
	 *        inference, or null for none: only the shapes written in the worlds, if any, then validate
	 * @throws IllegalArgumentException if the type is none of the three, or the shapes are not a valid SHACL shapes graph
	 */
	public DecDataset(
			String location,
			boolean useTDB2,
			boolean unionDefaultGraph,
			int queryTimeout,
			Reasoner baseReasoner,
			String levels,
			String defaultGraphType,
			Graph shapes) {
		this(location, useTDB2, unionDefaultGraph, queryTimeout, baseReasoner, levels, defaultGraphType, shapes, true);
	}

	/**
	 * Constructs a DecDataset with the specified parameters, including whether SHACL is on at all.
	 *
	 * @param location the location of the dataset
	 * @param useTDB2 whether to use TDB2
	 * @param unionDefaultGraph accepted from the configuration and ignored: the default graph is never the union of the named ones
	 * @param queryTimeout the time cap of a request in milliseconds, evaluation included; zero or less for no cap
	 * @param baseReasoner the base reasoner to use
	 * @param levels the logging levels, as in {@link DecLog#configure}
	 * @param defaultGraphType the type of the default graph, as in the constructor without shapes
	 * @param shapes the global SHACL shapes, or null for none; ignored (and not even checked) when {@code validate} is false
	 * @param validate {@code dec:validate}: false turns SHACL off altogether, so neither the shapes of the file nor those
	 *        written in the worlds apply and the answers are exactly those of a dataset without SHACL; the data can
	 *        still switch it on ({@code [] dec:validate true}), with the shapes written in the data only
	 * @throws IllegalArgumentException if the type is none of the three, or the shapes are not a valid SHACL shapes graph
	 */
	public DecDataset(
			String location,
			boolean useTDB2,
			boolean unionDefaultGraph,
			int queryTimeout,
			Reasoner baseReasoner,
			String levels,
			String defaultGraphType,
			Graph shapes,
			boolean validate) {
		this(location, useTDB2, unionDefaultGraph, queryTimeout, baseReasoner, levels, defaultGraphType, shapes, validate, null);
	}

	/**
	 * Constructs a DecDataset with the specified parameters, including the rules file of the configuration, which a generic
	 * rule reasoner named by the data ({@code [] dec:baseReasoner <GenericRuleReasoner>}) takes its rules from.
	 *
	 * @param location the location of the dataset
	 * @param useTDB2 whether to use TDB2
	 * @param unionDefaultGraph accepted from the configuration and ignored: the default graph is never the union of the named ones
	 * @param queryTimeout the time cap of a request in milliseconds, evaluation included; zero or less for no cap
	 * @param baseReasoner the base reasoner to use
	 * @param levels the logging levels, as in {@link DecLog#configure}
	 * @param defaultGraphType the type of the default graph, as in the constructor without shapes
	 * @param shapes the global SHACL shapes, or null for none; ignored (and not even checked) when {@code validate} is false
	 * @param validate {@code dec:validate}, as in the constructor before this one
	 * @param rulesFile {@code dec:rulesFile}, or null when the configuration has none
	 * @throws IllegalArgumentException if the type is none of the three, or the shapes are not a valid SHACL shapes graph
	 */
	public DecDataset(
			String location,
			boolean useTDB2,
			boolean unionDefaultGraph,
			int queryTimeout,
			Reasoner baseReasoner,
			String levels,
			String defaultGraphType,
			Graph shapes,
			boolean validate,
			String rulesFile) {
		this(location, useTDB2, unionDefaultGraph, queryTimeout, baseReasoner, levels, defaultGraphType, shapes, validate, rulesFile, UseCounterparts.AUTO);
	}

	/**
	 * Constructs a DecDataset with all the parameters of the configuration, {@code dec:useCounterparts} included.
	 *
	 * @param location the location of the dataset
	 * @param useTDB2 whether to use TDB2
	 * @param unionDefaultGraph accepted from the configuration and ignored
	 * @param queryTimeout the time cap of a request in milliseconds, evaluation included; zero or less for no cap
	 * @param baseReasoner the base reasoner to use
	 * @param levels the logging levels, as in {@link DecLog#configure}
	 * @param defaultGraphType the type of the default graph
	 * @param shapes the global SHACL shapes, or null for none
	 * @param validate {@code dec:validate}
	 * @param rulesFile {@code dec:rulesFile}, or null when the configuration has none
	 * @param useCounterparts {@code dec:useCounterparts} of the configuration: the data may write another
	 * @throws IllegalArgumentException if the type is none of the three, or the shapes are not a valid SHACL shapes graph
	 */
	DecDataset(
			String location,
			boolean useTDB2,
			boolean unionDefaultGraph,
			int queryTimeout,
			Reasoner baseReasoner,
			String levels,
			String defaultGraphType,
			Graph shapes,
			boolean validate,
			String rulesFile,
			UseCounterparts useCounterparts) {
		this(location, useTDB2, unionDefaultGraph, queryTimeout, baseReasoner, levels, defaultGraphType, shapes, validate, rulesFile, useCounterparts, Diagnostics.Options.OFF);
	}

	/**
	 * Constructs a DecDataset with all the parameters of the configuration, {@code dec:diagnostics} included.
	 *
	 * @param location the location of the dataset
	 * @param useTDB2 whether to use TDB2
	 * @param unionDefaultGraph accepted from the configuration and ignored
	 * @param queryTimeout the time cap of a request in milliseconds, evaluation included; zero or less for no cap
	 * @param baseReasoner the base reasoner to use
	 * @param levels the logging levels, as in {@link DecLog#configure}
	 * @param defaultGraphType the type of the default graph
	 * @param shapes the global SHACL shapes, or null for none
	 * @param validate {@code dec:validate}
	 * @param rulesFile {@code dec:rulesFile}, or null when the configuration has none
	 * @param useCounterparts {@code dec:useCounterparts} of the configuration: the data may write another
	 * @param diagnostics {@code dec:diagnostics} with its thresholds: what every evaluation writes to the log about itself
	 * @throws IllegalArgumentException if the type is none of the three, or the shapes are not a valid SHACL shapes graph
	 */
	DecDataset(
			String location,
			boolean useTDB2,
			boolean unionDefaultGraph,
			int queryTimeout,
			Reasoner baseReasoner,
			String levels,
			String defaultGraphType,
			Graph shapes,
			boolean validate,
			String rulesFile,
			UseCounterparts useCounterparts,
			Diagnostics.Options diagnostics) {
		DecLog.configure(levels);
		if (!validate) {
			this.validation = null;
		} else {
			this.validation = shapes == null ? dataOnlyValidation : Validation.of(shapes);
		}
		if (!DecUtils.DEFAULT_GRAPH_TYPES.contains(defaultGraphType)) {
			throw DecUtils.badDefaultGraphType(defaultGraphType);
		}
		this.defaultGraphType = defaultGraphType;
		this.rulesFile = rulesFile;

		DecDataset.instance = new WeakReference<>(this);
		Dataset dataset;
		String datasetLocation = (location != null) ? location : DecUtils.DEFAULT_LOCATION;
		if (useTDB2) {
			log.debug("   accessing TDB2 dataset");
			dataset = TDB2Factory.connectDataset(datasetLocation);
		} else {
			log.debug("   created in-memory dataset");
			// transactional with abort, like TDB2: an update that fails (Fuseki aborts it) leaves nothing of its earlier operations
			dataset = DatasetFactory.createTxnMem();
		}
		this.datasetGraph = dataset.asDatasetGraph();
		// GRAPH ?w with ?w bound to a triple term or a literal gives no rows, never the error of the engine
		QC.setFactory(datasetGraph.getContext(), GraphNameGuard.FACTORY);

		this.queryTimeout = queryTimeout;
		if (queryTimeout > 0) {
			// the cap of the evaluation is ours (Deadline); the execution of the query is capped by the engine, with the same value
			datasetGraph.getContext().set(ARQ.queryTimeout, String.valueOf(queryTimeout));
		}
		this.baseReasoner = baseReasoner;
		this.settings = new Evaluation.Settings(baseReasoner, defaultGraphType, validation, dataOnlyValidation, this::dataReasoner, useCounterparts, diagnostics, new ClosureMemo(),
			!Boolean.getBoolean("dec.eagerWorlds"));
		this.cache = new EvaluationCache(datasetGraph, this::evaluate, queryTimeout);
		this.writes = new DeclaredWrites(datasetGraph, cache, this::evaluation, this::dataReasoner);

		log.info("DecDataset: logging level (" + DecLog.DATASET + "): " + DecLog.level(DecLog.DATASET));

		BuildInfo build = BuildInfo.read();
		buildtime = build.time();
		version = baseversion + build.counter();

		log.info(
			"=================================================================",
			"",
			"DecDataset version " + version + " built at " + buildtime,
			"logging levels: " + levels,
			"",
			"=================================================================",
			false);
	}

	/** The reasoner a datum of the data names ({@code [] dec:baseReasoner <uri>}), created the first time it is asked for. */
	private Reasoner dataReasoner(String uri) {
		return dataReasoners.computeIfAbsent(uri, u -> BaseReasoners.create(u, rulesFile, false));
	}

	/**
	 * The value of {@code dec:useCounterparts} that applies to the data now: the one written in the data
	 * ({@code [] dec:useCounterparts false}), else the one of the configuration, else {@code auto}.
	 *
	 * @return {@code auto}, {@code true} or {@code false}
	 */
	public String getUseCounterparts() { return evaluation().useCounterparts().text(); }

	/**
	 * The type of the default graph.
	 *
	 * @return {@code epistemic}, {@code doxastic} or {@code verbatim}, as set by {@code dec:defaultGraphType}
	 */
	public String getDefaultGraphType() { return defaultGraphType; }

	/**
	 * The time cap of a request, evaluation included ({@code dec:queryTimeout}).
	 *
	 * @return the cap in milliseconds; zero or less means none
	 */
	public int getQueryTimeout() { return queryTimeout; }

	/**
	 * The dataset constructed last, while it is open and something else holds it; only the tests use it.
	 *
	 * @return the last dataset constructed, or null if there is none, it was closed or nothing holds it any more
	 */
	public static DecDataset getInstance() { return instance.get(); }

	/**
	 * The reasoner the domain inference of the worlds uses.
	 *
	 * @return the base reasoner
	 */
	public Reasoner getBaseReasoner() { return baseReasoner; }

	@Override DatasetGraph declared() { return datasetGraph; }

	@Override EvaluationCache cache() { return cache; }

	/**
	 * The underlying dataset graph, which holds the declared data only.
	 *
	 * @return the declared store
	 */
	public DatasetGraph getDatasetGraph() { return datasetGraph; }

	/**
	 * Whether a graph node is the default graph.
	 *
	 * @param graphName the node to check
	 * @return true for the default graph, expressed as null, any, or either default graph name
	 */
	public boolean isDefaultGraph(Node graphName) {
		return DeclaredWrites.isDefaultGraph(graphName);
	}

	/**
	 * The evaluation to answer the current thread's reads with, as the {@link EvaluationCache} decides.
	 *
	 * @return the evaluation of the data visible to the current thread
	 */
	@Override
	Evaluation evaluation() {
		cache.checkDeadline();
		return cache.current();
	}

	/** @return how many evaluations this dataset made since it was created: a read of a state already evaluated is not one */
	int evaluationsMade() {
		return evaluationsMade.get();
	}

	/**
	 * Evaluates a snapshot of the declared data; the cache calls it when it has no evaluation for the state.
	 *
	 * @param snapshot the declared data
	 * @param deadline the time cap of the request that asked for the evaluation
	 * @return the evaluation of the snapshot
	 * @throws Deadline.Expired if the request ran out of time: nothing is returned, so nothing reaches the cache
	 */
	private Evaluation evaluate(Evaluation.Snapshot snapshot, Deadline deadline) {
		log.info("evaluating");
		evaluationsMade.incrementAndGet();
		return evaluators.run(() -> Evaluation.of(snapshot, settings, version, buildtime, deadline), deadline);
	}

	/**
	 * The circular attributions found in the last evaluation: citations of a world of a circle of citations, inside its own
	 * circle and for the second time in a chain of contexts, which give a circular counterpart (shown as declared, not
	 * followed). Useful to diagnose a dataset without reading the log.
	 *
	 * @return one message per such citation, sorted; empty when there were none
	 */
	public List<String> getCircles() {
		return evaluation().circles();
	}

	/**
	 * The default graph of the dataset as queried (the reality with inferences and DEC qualifications).
	 *
	 * @return the default graph
	 */
	@Override public Graph getDefaultGraph() {
		return new DecGraphView(this, Quad.defaultGraphNodeGenerated);
	}

	/**
	 * A specific graph of the dataset as queried (a world of the reality's context).
	 *
	 * @param graphNode the node representing the graph
	 * @return the graph corresponding to the node; empty if there is none
	 */
	@Override public Graph getGraph(Node graphNode) {
		return new DecGraphView(this, DeclaredWrites.declaredName(graphNode));
	}

	/**
	 * Adds a quad to the declared data.
	 *
	 * @param g the graph node
	 * @param s the subject node
	 * @param p the predicate node
	 * @param o the object node
	 * @throws IllegalArgumentException if the graph is the reserved report graph, or an option of the data is not admitted
	 */
	@Override public void add(Node g, Node s, Node p, Node o) {
		writes.add(g, s, p, o);
	}

	/**
	 * Adds a quad to the declared data.
	 *
	 * @param quad the quad to add
	 */
	@Override public void add(Quad quad) {
		add(quad.getGraph(), quad.getSubject(), quad.getPredicate(), quad.getObject());
	}

	/**
	 * Adds all quads from another dataset graph to this dataset.
	 *
	 * @param src the source dataset graph
	 */
	@Override public void addAll(DatasetGraph src) {
		src.find().forEachRemaining(this::add);
	}

	/**
	 * Adds a graph to the declared data.
	 *
	 * @param graphName the name of the graph
	 * @param graph the graph to add
	 * @throws IllegalArgumentException if the graph name is the reserved report graph
	 */
	@Override public void addGraph(Node graphName, Graph graph) {
		writes.addGraph(graphName, graph);
	}

	/** Clears all data from the dataset. */
	@Override public void clear() {
		writes.clear();
	}

	/**
	 * Deletes a quad from the declared data. A statement that is only inferred is not declared, so nothing changes. A
	 * subject or an object that is the name of a counterpart cited in the graph stands for the graph it is a counterpart of.
	 *
	 * @param g the graph node
	 * @param s the subject node
	 * @param p the predicate node
	 * @param o the object node
	 */
	@Override public void delete(Node g, Node s, Node p, Node o) {
		writes.delete(g, s, p, o);
	}

	/**
	 * Deletes a quad from the declared data.
	 *
	 * @param quad the quad to delete
	 */
	@Override public void delete(Quad quad) {
		delete(quad.getGraph(), quad.getSubject(), quad.getPredicate(), quad.getObject());
	}

	/**
	 * Deletes any declared quads matching the given pattern from the dataset.
	 *
	 * @param g the graph node
	 * @param s the subject node
	 * @param p the predicate node
	 * @param o the object node
	 */
	@Override public void deleteAny(Node g, Node s, Node p, Node o) {
		writes.deleteAny(g, s, p, o);
	}

	/**
	 * Closes the dataset.
	 */
	@Override public void close() {
		if (instance.get() == this) {
			instance = new WeakReference<>(null);
		}
		evaluators.close();
		datasetGraph.close();
		// what the slicing memorised for the reasoners of this dataset is released now, not when another evaluation touches the weak maps
		forgetMemos(baseReasoner);
		dataReasoners.values().forEach(DecDataset::forgetMemos);
	}

	/** Drops the static memories that are keyed by a reasoner of a dataset that is closing; they only save work, the next use computes them again. */
	private static void forgetMemos(Reasoner reasoner) {
		SliceLinks.forget(reasoner);
		SchemaMemo.forget(reasoner);
		SliceRules.forget(reasoner);
		WitnessMerge.forget(reasoner);
		SlicedValidation.forget(reasoner);
	}

	/**
	 * Lists the graphs SPARQL can query: the named worlds of the reality's context, declared or only cited by a governing
	 * statement. A world cited but never declared (for instance a conjecture with no hypothesis of its own, which
	 * still receives the reality) is listed, so {@code GRAPH ?g} reaches it. Worlds without a name and counterparts in
	 * other contexts are not graphs.
	 *
	 * @return an iterator over the graph nodes
	 */
	@Override public Iterator<Node> listGraphNodes() { return List.copyOf(evaluation().graphNames()).iterator(); }

	/**
	 * Removes a graph from the declared data.
	 *
	 * @param graphName the name of the graph to remove
	 */
	@Override public void removeGraph(Node graphName) {
		writes.removeGraph(graphName);
	}

	/**
	 * Checks if a graph exists for SPARQL: it is declared, or it is a named world of the reality's context that a
	 * governing statement cites, or it is the counterpart of a world cited inside another world (named explicitly, never listed), or it is the reserved report graph {@code dec:validationReport}, which always exists
	 * (empty when nothing is validated): {@code CLEAR ALL} lists the graphs once and then checks each one, and the
	 * report would vanish from the answers as soon as the first graph is cleared and the data evaluates to nothing.
	 *
	 * @param graphNode the node representing the graph
	 * @return true if the graph is declared or cited, false otherwise
	 */
	@Override public boolean containsGraph(Node graphNode) {
		log.trace("containsGraph:", graphNode, 4);
		return Validation.REPORT_GRAPH.equals(graphNode) || datasetGraph.containsGraph(graphNode) || evaluation().graphNames().contains(graphNode)
			|| evaluation().isCounterpart(graphNode);
	}
}
