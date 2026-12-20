/*
 * SPDX-License-Identifier: MIT
 * OwlControl.java - the OWL coherence of a world by itself and of the union of two worlds, for the backend of the dataset.
 */
package org.w3id.conjectures;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasoner;
import org.apache.jena.reasoner.rulesys.OWLMicroReasoner;
import org.apache.jena.reasoner.rulesys.OWLMiniReasoner;
import org.apache.jena.reasoner.ValidityReport;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.vocabulary.RDF;

/**
 * Whether the content of a world, or of two worlds together, is valid for the domain backend: the consistency that
 * {@code dec:checkInconsistencies} asks for ({@link WorldControls}). A world is checked by itself on {@link #selfContent}; two worlds
 * disagree when their union is not valid and each of them is valid by itself, which is what {@link #validAlone} and
 * {@link #ofUnion} are for.
 *
 * <p>Two shortcuts that change no answer ({@code -Ddec.controlShortcuts=false} turns them off, for the differential test): a world whose
 * content, and that of the worlds it receives from, holds nothing that the backend could find invalid is valid without asking ({@link #mayClash}), and what
 * the backend says of a graph, or of a pair of graphs, is asked once for every content ({@link ContentKey}). A third change of cost, with its own switch
 * ({@code -Ddec.noPairCut=true}, and it is off with the shortcuts off too): the union of two worlds that no rule of the backend can join is not asked ({@link PairCut}, {@link #mayCut}).
 *
 * <p>State: the backend, the reality and the declarations, what was asked of each world, and what was found for each content, computed when first
 * asked for; one instance per evaluation, created by {@link WorldControls}. With {@value #PARALLEL_UNIONS_PROPERTY} the validations that are independent (the worlds by themselves, the unions of a level,
 * the pieces of a union that is cut) are made ahead on several threads ({@link #validateAhead}, {@link #uniteAhead}); what they find is kept in memories that are safe for threads ({@link Memo},
 * {@link ContentKey.Keys}), and the comparisons that ask for it run afterwards on the calling thread, in their order, so that the diagnoses and the report do not depend on the threads.
 */
final class OwlControl {
	/** The system property that, set to false, turns off the two shortcuts (the reference of the differential test); read when the control is made. */
	static final String PROPERTY = "dec.controlShortcuts";
	/** The system property that, set to false, turns off the third optimization of the cost of the exact fixed point: the closed axioms are validated as data. */
	static final String THIN_UNION_PROPERTY = "dec.opt.thinUnion";

	/** The system property that, set to false, makes the unions to the backend of a level one at a time instead of on several threads (on by default since E08-T098a); the answers are the same. Read when the control is made. */
	static final String PARALLEL_UNIONS_PROPERTY = "dec.opt.parallelUnions";
	/** The system property with the number of threads of {@value #PARALLEL_UNIONS_PROPERTY}: when absent or not a positive number, the processors but one for every two gigabytes of heap at most. */
	static final String PARALLEL_UNIONS_THREADS_PROPERTY = "dec.opt.parallelUnions.threads";

	private final Reasoner backend;
	private final DecWorld reality;
	private final Declarations declarations;
	private final boolean shortcuts;
	/** Whether the pairs of worlds that no rule can join are left out of the comparison ({@link PairCut}): with the shortcuts, unless {@code dec.noPairCut=true}. */
	private final boolean cut;
	/** The threads that make the unions ahead ({@link #uniteAhead}), or zero when they are made one at a time: only with the shortcuts, as the unions are kept by content, and when the switch is on. */
	private final int unionThreads;
	private final Memo<DecWorld, ValidityReport> alone = new Memo<>();
	private final Memo<DecWorld, Boolean> whole = new Memo<>();
	private final ContentKey.Keys keys = new ContentKey.Keys();
	/** What the backend said of a graph, by its content; the graph of a world by itself and its whole closure are the same graph for most worlds. */
	private final Memo<ContentKey, ValidityReport> ofContent = new Memo<>();
	private final Map<ContentKey.Pair, ValidityReport> ofUnions = new HashMap<>();
	/** What each world holds of its own and the schema of each context, for {@link #ofOwnUnion}, and the reports of the unions made with them. */
	private final Map<DecWorld, Graph> ownContents = new IdentityHashMap<>();
	private final Map<DecWorld, Graph> schemas = new IdentityHashMap<>();
	private final Map<DecWorld, Set<Graph>> givenToContexts = new IdentityHashMap<>();
	private final Map<List<Object>, ValidityReport> ofOwnUnions = new HashMap<>();
	private final Map<Graph, Boolean> relevantGraphs = new IdentityHashMap<>();
	private final Map<DecWorld, Boolean> relevantWorlds = new HashMap<>();
	/** What the backend says on its own, from nothing: the closure of the empty graph, read when first needed ({@link #axioms()}). */
	private volatile Graph axioms;
	/** The cut of the validations, made when first asked for ({@link #slicedValidation()}). */
	private SlicedValidation slicedValidation;
	/** The content without the statements the backend does not read ({@link BackendView}): the memories of the validations are by it, and it is what the backend is given. */
	private BackendView view = BackendView.none();

	OwlControl(Reasoner backend, DecWorld reality, Declarations declarations) {
		this.backend = backend;
		this.reality = reality;
		this.declarations = declarations;
		this.shortcuts = !"false".equals(System.getProperty(PROPERTY)) && isStandard(backend);
		this.cut = shortcuts && !"true".equals(System.getProperty(PairCut.PROPERTY));
		this.unionThreads = shortcuts && !"false".equalsIgnoreCase(System.getProperty(PARALLEL_UNIONS_PROPERTY)) ? threadsOfUnions() : 0;
	}

	/**
	 * The threads of the unions: the number given, else the processors, but no more than one for every two gigabytes of heap (at least two). The validation of a union with OWL Full holds
	 * about a gigabyte, and with the heap at its limit the threads spend their time in the collector: Full B at 2,500 triples with an 8 GB heap, 144 s on 4 threads, 220 s on 8, over 600 s on 14.
	 */
	private static int threadsOfUnions() {
		int threads = Math.min(Runtime.getRuntime().availableProcessors(), (int) Math.max(2, Runtime.getRuntime().maxMemory() >> 31));
		try {
			int asked = Integer.parseInt(System.getProperty(PARALLEL_UNIONS_THREADS_PROPERTY, "").trim());
			threads = asked > 0 ? asked : threads;
		} catch (NumberFormatException absent) {
			// the number of processors
		}
		return threads < 2 ? 0 : threads;
	}

	/**
	 * Sets the content that the backend reads ({@link BackendView}), before any validation is asked; it applies only with the shortcuts, which are the ones that keep the validations by content.
	 *
	 * @param view the view of the data of the evaluation
	 */
	void view(BackendView view) {
		this.view = shortcuts ? view : BackendView.none();
	}

	/**
	 * Whether the unions of a level are made ahead on several threads ({@link #uniteAhead}).
	 *
	 * @return true when {@value #PARALLEL_UNIONS_PROPERTY} is not false, with at least two threads, and the shortcuts too
	 */
	boolean parallelUnions() {
		return unionThreads > 1;
	}

	/**
	 * A pair of worlds whose union is asked of the backend.
	 *
	 * @param first one world, evaluated
	 * @param second the other
	 */
	record Duo(DecWorld first, DecWorld second) {
	}

	/**
	 * Makes, on several threads, the unions of the pairs that {@link #ofUnion} is about to be asked for, and keeps their reports by content as {@link #ofUnion} does, so that it finds them.
	 * The unions that are asked are the same, one for every content, and each report is the one the union alone has: only when they are made changes. The first is made on the calling
	 * thread, which starts what the backend prepares by itself the first time (the axioms, its rules); the others in a pool that is closed before this returns, or fails. A union is validated
	 * as {@link #validateThin} does, so it is cut in pieces, or not, by what {@link SlicedValidation} and its cost gate say.
	 *
	 * <p>Thread safety: the threads only read the closures of the worlds (nobody writes them any more) and the axioms, and each has its own graph and its own inference model; the reasoner of the backend
	 * is shared, as it is by the evaluations of different requests. What they write is in structures made for threads (the memory of the validations of the worlds by themselves, the keys of content,
	 * {@link SlicedValidation}, whose memories are locked or computed once, and the statistics); the reports of the unions, kept by content, are put by the calling thread, in the order of the pairs. A
	 * validation that is running when the cap of time ends cannot be interrupted (as the closure of a world cannot be): the pool is stopped, no other starts, and the threads end with that validation.
	 *
	 * @param asked the pairs, in the order the comparisons will ask them
	 * @param deadline the time cap of the request, checked while waiting and before every union
	 * @throws Deadline.Expired if the request ran out of time
	 */
	void uniteAhead(List<Duo> asked, Deadline deadline) {
		if (unionThreads < 2) {
			return;
		}
		Map<ContentKey.Pair, Duo> todo = new LinkedHashMap<>();
		for (Duo duo : asked) {
			ContentKey.Pair key = keys.pairOf(view.of(duo.first().core()), view.of(duo.second().core()));
			if (!ofUnions.containsKey(key)) {
				todo.putIfAbsent(key, duo);
			}
		}
		if (todo.size() < 2) {
			return;
		}
		List<Map.Entry<ContentKey.Pair, Duo>> entries = new ArrayList<>(todo.entrySet());
		Duo warm = entries.get(0).getValue();
		ofUnion(warm.first(), warm.second());
		List<Supplier<ValidityReport>> unions = new ArrayList<>();
		EvaluationStats.current().unionsAhead(entries.size() - 1);
		for (Map.Entry<ContentKey.Pair, Duo> entry : entries.subList(1, entries.size())) {
			Duo duo = entry.getValue();
			Graph first = duo.first().core();
			Graph second = duo.second().core();
			EvaluationStats.current().unionRun();
			unions.add(() -> validateThin(first, second));
		}
		List<ValidityReport> reports = runAhead(unions, deadline);
		for (int i = 0; i < reports.size(); i++) {
			// in the order of the pairs, so that what is kept does not depend on which union ended first
			ofUnions.put(entries.get(i + 1).getKey(), reports.get(i));
		}
	}

	/**
	 * Validates ahead, on several threads, the worlds of a level by themselves, and their whole closures when the pairs that no rule can join are left out ({@link #mayCut}), which is what the comparisons
	 * of the level ask first ({@link #validAlone}, {@link #validCore}): they find the verdicts in the memories and the unions that follow ({@link #uniteAhead}) find the validity of their parts. A
	 * world that nothing in it could make invalid ({@link #mayClash}) is not validated, as it is not by the comparisons. The first validation is made on the calling thread, which starts what the
	 * backend prepares by itself the first time. Nothing changes of what the comparisons find: the verdict of a world is a function of its content.
	 *
	 * @param worlds the worlds of a level that take part in the comparisons, evaluated
	 * @param deadline the time cap of the request
	 * @throws Deadline.Expired if the request ran out of time
	 */
	void validateAhead(List<DecWorld> worlds, Deadline deadline) {
		if (unionThreads < 2) {
			return;
		}
		// on the calling thread: it fills what mayClash keeps for the worlds that it says yes to, which the threads then only read
		List<DecWorld> asked = worlds.stream().filter(this::mayClash).toList();
		List<Supplier<Boolean>> validations = new ArrayList<>();
		for (DecWorld world : asked) {
			validations.add(() -> validAlone(world));
			if (cut) {
				validations.add(() -> validCore(world));
			}
		}
		if (validations.size() < 2) {
			return;
		}
		validations.get(0).get();
		runAhead(validations.subList(1, validations.size()), deadline);
	}

	/**
	 * Runs tasks on a pool of {@link #unionThreads} threads, counting in the statistics of the evaluation, and gives their results in the order of the tasks. The pool is closed before this returns, or fails.
	 *
	 * @param tasks what to run; each is called once, on one of the threads
	 * @param deadline the time cap of the request, checked while waiting and before every task
	 * @return the results, in the order of the tasks
	 */
	private <T> List<T> runAhead(List<Supplier<T>> tasks, Deadline deadline) {
		EvaluationStats stats = EvaluationStats.current();
		ExecutorService pool = Executors.newFixedThreadPool(Math.min(unionThreads, tasks.size()), new UnionThreads());
		try {
			List<Future<T>> futures = new ArrayList<>();
			for (Supplier<T> task : tasks) {
				futures.add(pool.submit(() -> {
					EvaluationStats before = EvaluationStats.adopt(stats);
					try {
						deadline.check();
						return task.get();
					} finally {
						EvaluationStats.resume(before);
					}
				}));
			}
			List<T> results = new ArrayList<>();
			for (Future<T> future : futures) {
				results.add(await(future, deadline));
			}
			return results;
		} finally {
			pool.shutdownNow();
		}
	}

	private static <T> T await(Future<T> report, Deadline deadline) {
		while (true) {
			try {
				return report.get(100, TimeUnit.MILLISECONDS);
			} catch (TimeoutException waiting) {
				deadline.check();
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
				throw deadline.expired();
			} catch (ExecutionException failed) {
				if (failed.getCause() instanceof RuntimeException error) {
					throw error;
				}
				if (failed.getCause() instanceof Error error) {
					throw error;
				}
				throw new IllegalStateException(failed.getCause());
			}
		}
	}

	/** The threads of the unions made ahead: daemons, named, so that none keeps the process alive. */
	private static final class UnionThreads implements ThreadFactory {
		private final AtomicInteger count = new AtomicInteger();

		@Override
		public Thread newThread(Runnable task) {
			Thread thread = new Thread(task, "dec-union-" + count.incrementAndGet());
			thread.setDaemon(true);
			return thread;
		}
	}

	/**
	 * Whether the comparison of two worlds may be skipped when {@link PairCut} says that no rule can join them: only with a standard reasoner of Jena, with the shortcuts on
	 * and without {@code -Ddec.noPairCut=true}.
	 *
	 * @return true if the cut applies to this evaluation
	 */
	boolean mayCut() {
		return cut;
	}

	/**
	 * Whether the backend is the plain RDFS reasoner of Jena, with the shortcuts on: its only validation is the check of the literals against the ranges of the schema ({@link WorldIndex}).
	 *
	 * @return true for the RDFS reasoner with the shortcuts
	 */
	boolean isPlainRdfs() {
		return shortcuts && backend.getClass() == RDFSRuleReasoner.class;
	}

	/**
	 * Whether a declared graph holds a statement that the backend can find invalid (OWL, the schema of RDFS, a literal that is not well formed), by the same test that {@link #mayClash} makes; remembered by graph.
	 * Called by the thread of the controls only.
	 *
	 * @param graph a graph that nobody writes
	 * @return true if it holds one
	 */
	boolean declaresVocabularyOfClashes(Graph graph) {
		return relevantGraphs.computeIfAbsent(graph, OwlControl::hasVocabularyOfClashes);
	}

	/** The reasoners of Jena of which the report of validity is known to say something only of the vocabulary of RDFS, OWL and the datatypes; not the rules of the user, which can say anything. */
	private static boolean isStandard(Reasoner backend) {
		return backend instanceof OWLFBRuleReasoner || backend instanceof OWLMicroReasoner || backend instanceof OWLMiniReasoner || backend.getClass() == RDFSRuleReasoner.class;
	}

	/**
	 * Whether the content of a world could make it invalid, with another or by itself: it, or a world it receives from at any distance, holds a statement of
	 * OWL or of the schema of RDFS, or a literal that is not well formed. Without any, the backend has nothing to find in the closure, whatever it is united with
	 * if that has none either, so the validation is not made (shortcut 1). With the rules of the user, or with the shortcuts off, every world could.
	 *
	 * @param world a world, evaluated
	 * @return false only when its validity is known without asking the backend
	 */
	boolean mayClash(DecWorld world) {
		if (!shortcuts) {
			return true;
		}
		return relevant(world, new HashSet<>());
	}

	private boolean relevant(DecWorld world, Set<DecWorld> visited) {
		Boolean known = relevantWorlds.get(world);
		if (known != null) {
			return known;
		}
		if (!visited.add(world)) {
			return false;
		}
		boolean found = relevantGraphs.computeIfAbsent(world.declared(), OwlControl::hasVocabularyOfClashes) || world.donors().stream().anyMatch(donor -> relevant(donor, visited));
		if (found || visited.size() == 1) {
			// a "no" found inside a walk that was cut at a cycle is final only for the world the walk began at
			relevantWorlds.put(world, found);
		}
		return found;
	}

	/** Whether a graph holds a statement that the backend can find invalid: OWL, the schema of RDFS, a literal that is not well formed. */
	private static boolean hasVocabularyOfClashes(Graph graph) {
		var triples = graph.find();
		try {
			while (triples.hasNext()) {
				Triple t = triples.next();
				if (WorldFragments.isOwlTriple(t) || DecUtils.isSchemaTriple(t) || (t.getObject().isLiteral() && !t.getObject().getLiteral().isWellFormed())) {
					return true;
				}
			}
		} finally {
			triples.close();
		}
		return false;
	}

	/**
	 * The validity of a world by itself.
	 *
	 * @param world a world, evaluated
	 * @return what the backend says of the {@link #selfContent} of the world
	 */
	ValidityReport ofSelf(DecWorld world) {
		return alone.get(world, () -> validate(selfContent(world)));
	}

	/**
	 * Whether a world is valid by itself.
	 *
	 * @param world a world, evaluated
	 * @return true if its {@link #selfContent} is valid
	 */
	boolean validAlone(DecWorld world) {
		return !mayClash(world) || ofSelf(world).isValid();
	}

	/**
	 * Whether the whole closure of a world is valid, what it received included: the validity of a world that is a context, or that is compared with a
	 * sibling, since everything it received is then in the union.
	 *
	 * @param world a world, evaluated
	 * @return true if the closure is valid for the backend
	 */
	boolean validCore(DecWorld world) {
		return whole.get(world, () -> !mayClash(world) || validate(world.core()).isValid());
	}

	/**
	 * Whether a bare world is valid with the schema that the other worlds of its level have: its statements, which the backend does not close (a circular counterpart), with the closure of the shared worlds
	 * that reach the context of the level. It is the world that the bare one would be if it received them, and what {@link WorldIndex} needs to treat it as one of the worlds that hold the same schema.
	 *
	 * @param bare a world that has no donors and is not inferred
	 * @param shared the shared worlds that reach the context of its level
	 * @return true if the union is valid for the backend
	 */
	boolean validWithShared(DecWorld bare, Set<DecWorld> shared) {
		Graph both = new SetGraph();
		bare.core().find().forEachRemaining(both::add);
		for (DecWorld world : shared) {
			world.core().find().forEachRemaining(both::add);
		}
		return validate(both).isValid();
	}

	/**
	 * The validity of the union of the closures of two worlds.
	 *
	 * @param a one world, evaluated
	 * @param b the other world, evaluated
	 * @return what the backend says of the union
	 */
	ValidityReport ofUnion(DecWorld a, DecWorld b) {
		if (!shortcuts) {
			EvaluationStats.current().unionRun();
			return ModelFactory.createInfModel(backend, ModelFactory.createUnion(ModelFactory.createModelForGraph(a.core()), ModelFactory.createModelForGraph(b.core()))).validate();
		}
		ContentKey.Pair pair = keys.pairOf(view.of(a.core()), view.of(b.core()));
		ValidityReport known = ofUnions.get(pair);
		if (known == null) {
			EvaluationStats.current().unionRun();
			known = validateThin(a.core(), b.core());
			ofUnions.put(pair, known);
		}
		return known;
	}

	/**
	 * The validity of what two worlds that receive their context hold of their own, with the schema of the context (the OWL and RDFS statements of its closure): the clash of two siblings that
	 * does not come from the context alone, for the worlds whose closure with the context is invalid by itself ({@link WorldControls}). Made once for every content.
	 *
	 * @param a one world, evaluated
	 * @param b the other world, evaluated
	 * @param context the context of the two
	 * @return what the backend says of the union of the {@link #selfContent} of both and the schema of the context
	 */
	ValidityReport ofOwnUnion(DecWorld a, DecWorld b, DecWorld context) {
		Graph first = ownContents.computeIfAbsent(a, this::selfContent);
		Graph second = ownContents.computeIfAbsent(b, this::selfContent);
		Graph schema = schemas.computeIfAbsent(context, c -> {
			Graph found = GraphFactory.createDefaultGraph();
			// the lists that a schema is made of (enumerations, unions, chains) and the nodes without a name that it describes go with it, or the backend would read a broken list
			c.core().find().filterKeep(t -> WorldFragments.isOwlTriple(t) || DecUtils.isSchemaTriple(t) || t.getSubject().isBlank() || RDF.first.asNode().equals(t.getPredicate()) || RDF.rest.asNode().equals(t.getPredicate())).forEachRemaining(found::add);
			return found;
		});
		List<ContentKey> up = keys.unionOf(view.of(first), view.of(second), view.of(schema));
		List<Object> key = List.of(new ContentKey.Pair(up.get(0), up.get(1)), up.get(2));
		ValidityReport known = ofOwnUnions.get(key);
		if (known == null) {
			EvaluationStats.current().unionRun();
			known = validateThin(first, second, schema);
			ofOwnUnions.put(key, known);
		}
		return known;
	}

	/** What the backend says of a graph, made once for every graph with the same content (shortcut 2), and of the graph without the axioms of the backend (shortcut 3). */
	private ValidityReport validate(Graph graph) {
		if (!shortcuts) {
			return ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(graph)).validate();
		}
		if (graph.size() >= PERSISTED_MINIMUM) {
			// a large graph (the closure of the reality) is validated once for all the evaluations that read the same graph, by identity: what the backend says of it is a function of it and of the backend
			Persisted known = PERSISTED.get(graph);
			if (known != null && known.backend().get() == backend) {
				EvaluationStats.current().addCounter(EvaluationStats.Counter.INDEX_PERSISTED, 1);
				return known.report();
			}
			ValidityReport made = ofContent.get(keys.ofIso(view.of(graph)), () -> validateThin(graph));
			PERSISTED.put(graph, new Persisted(new java.lang.ref.WeakReference<>(backend), made));
			return made;
		}
		// the validity of a graph by itself is a function of the graph up to the names of its blank nodes (C2)
		return ofContent.get(keys.ofIso(view.of(graph)), () -> validateThin(graph));
	}

	/** The graphs of this size or more are validated once for all the evaluations that read the same graph. */
	private static final int PERSISTED_MINIMUM = 5000;

	private record Persisted(java.lang.ref.WeakReference<Reasoner> backend, ValidityReport report) {
	}

	private static final Map<Graph, Persisted> PERSISTED = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

	/**
	 * The report of the backend on a graph read without the statements that the backend says from nothing. Those are in the closure of every graph (the
	 * rules are monotonic where they are not about the individuals), so the closure of the graph without them is the closure of the graph, and the report
	 * is the same, while the engine does not read the six hundred statements of the axioms of OWL one by one as data (shortcut 3, E06-T008a; the
	 * differential test compares it with the report of the graph as it is).
	 */
	/**
	 * Whether the validated graph is read without the closed axioms of the backend too: the system property {@value #THIN_UNION_PROPERTY}, on by default, read at each validation; set to
	 * false the graph is read without the axioms of a run only, as before E08-T005a. The report is the same either way.
	 */
	private static boolean thinUnion() {
		return !"false".equalsIgnoreCase(System.getProperty(THIN_UNION_PROPERTY));
	}

	private ValidityReport validateThin(Graph... parts) {
		ValidityReport report = validateThin(view, parts);
		if (view.mode() == BackendView.Mode.VERIFY && view.active()) {
			// the check of the projection: the backend says the same of the content as it is
			ValidityReport whole = validateThin(BackendView.none(), parts);
			if (whole.isValid() != report.isValid() || !focuses(whole).equals(focuses(report))) {
				throw new IllegalStateException("the projection of the unions does not hold: the content as it is is " + (whole.isValid() ? "valid" : "invalid " + focuses(whole))
					+ ", without the statements that the backend does not read it is " + (report.isValid() ? "valid" : "invalid " + focuses(report)));
			}
		}
		return report;
	}

	private ValidityReport validateThin(BackendView content, Graph... parts) {
		Graph axioms = axioms();
		// the closed axioms are in every world and are consequences of the empty graph, like the axioms of a run: not read as data either (the third optimization)
		Set<Triple> closedAxioms = thinUnion() ? BackendAxioms.closed(backend) : Set.of();
		Graph thin = GraphFactory.createDefaultGraph();
		for (Graph part : parts) {
			content.of(part).find().filterDrop(t -> axioms.contains(t) || closedAxioms.contains(t)).forEachRemaining(thin::add);
		}
		if (SlicedValidation.enabled(backend)) {
			// the cut of the validation (dec.opt.slicing.validation): pieces with the module of their schema, the groups a valid part validated already left out; null when the graph is validated whole
			SlicedValidation sliced = slicedValidation();
			Split split = partsOf(parts);
			ValidityReport cut = sliced.validate(backend, thin, split.parts(), part -> validate(split.isCopy(part) ? split.base() : part).isValid());
			if (cut != null) {
				return cut;
			}
			// the cut stopped after the partition: the whole validation that follows is told to the cost gate as a measure of the whole
			return sliced.validateWholeAfterCut(backend, thin, parts.length);
		}
		// the whole graph, counted by kind as the validations of the cut are
		return SlicedValidation.validateWhole(backend, thin, parts.length);
	}

	/**
	 * The parts that a validation is made of (C3, E09-T141, {@code docs/paper/diagnosi-full-annidati-10k.md} §11.3): the graphs that the caller gave, except a single graph that holds the whole closure of the reality,
	 * which is the reality (validated once for every evaluation: {@link #validate}) and what the graph holds besides it. The validation is then the one of a union of two parts, which leaves out the groups that
	 * lie in a part that is valid by itself, so a world that receives the reality is validated by what it adds to it and not whole. The statements are the same, and so is the answer.
	 */
	private Split partsOf(Graph[] parts) {
		Split plain = new Split(List.of(parts), null, null);
		if (parts.length != 1 || "false".equalsIgnoreCase(System.getProperty(REALITY_BASE_PROPERTY))) {
			return plain;
		}
		Graph whole = parts[0];
		Graph base = reality.core();
		if (whole == base || base.size() < PERSISTED_MINIMUM || whole.size() <= base.size() - base.size() / 8) {
			return plain;
		}
		Graph copy = baseIn(whole, base);
		if (copy == null) {
			return plain;
		}
		Graph added = GraphFactory.createDefaultGraph();
		whole.find().filterDrop(copy::contains).forEachRemaining(added::add);
		if (added.isEmpty()) {
			return plain;
		}
		EvaluationStats.current().addCounter(EvaluationStats.Counter.REALITY_BASE, 1);
		return new Split(List.of(copy, added), copy, base);
	}

	/** The parts of a validation, and, when the reality is one of them, the copy of it that the graph holds and the reality itself (the copy is valid because the reality is). */
	private record Split(List<Graph> parts, Graph copy, Graph base) {
		/** Whether a part is valid by itself: what the backend says of it; of the copy of the reality, what it says of the reality, which is the same graph up to the names of its blank nodes. */
		boolean isCopy(Graph part) {
			return copy != null && part == copy;
		}
	}

	/**
	 * The reality as a graph holds it: every statement that the backend reads (the view of the validations, {@link BackendView}) is in the graph, the world that receives the reality not holding the statements that
	 * the permeation keeps apart, which the backend does not read. A world that receives the reality holds the blank nodes that the backend invented for it under other names ({@link SliceMemo}), so the
	 * blank nodes of the reality are matched to those of the graph: each to the one node of the graph that has all the statements it has with a term that is not blank (and the statements among blank nodes are
	 * then looked for under the match); a match that is not one-to-one or not unique, or a statement that is not found, gives up. The copy is the reality under that match: a graph that the
	 * graph holds, the same as the reality up to the names of the blank nodes of the match, so valid when the reality is.
	 *
	 * @param whole the graph
	 * @param base the closure of the reality
	 * @return the copy of the reality that the graph holds, or null if it does not hold one
	 */
	private Graph baseIn(Graph whole, Graph base) {
		Graph copy = GraphFactory.createDefaultGraph();
		List<Triple> blank = new ArrayList<>();
		var triples = base.find();
		try {
			while (triples.hasNext()) {
				Triple t = triples.next();
				if (t.getSubject().isBlank() || t.getObject().isBlank()) {
					blank.add(t);
				} else if (whole.contains(t)) {
					copy.add(t);
				} else if (!view.leavesOut(t)) {
					return null;
				}
			}
		} finally {
			triples.close();
		}
		if (blank.isEmpty()) {
			return copy;
		}
		List<Triple> held = new ArrayList<>();
		whole.find().filterKeep(t -> t.getSubject().isBlank() || t.getObject().isBlank()).forEachRemaining(held::add);
		Map<Node, Set<List<Object>>> wanted = withTerms(blank);
		Map<Node, Set<List<Object>>> offered = withTerms(held);
		// the blank nodes of the reality with most statements first, each to a node of the graph that is not taken and has all of them, the one with the fewest more first: nodes with the same statements (the copies
		// of one witness) are told apart by nothing, and any of them will do; what is not found, or what the statements among blank nodes do not bear out below, gives up
		Set<Node> nodes = new LinkedHashSet<>();
		for (Triple t : blank) {
			for (Node node : new Node[] { t.getSubject(), t.getObject() }) {
				if (node.isBlank()) {
					nodes.add(node);
				}
			}
		}
		List<Node> order = new ArrayList<>(nodes);
		order.sort((x, y) -> Integer.compare(wanted.getOrDefault(y, Set.of()).size(), wanted.getOrDefault(x, Set.of()).size()));
		Map<Node, Node> match = new HashMap<>();
		Set<Node> taken = new HashSet<>();
		for (Node node : order) {
			Set<List<Object>> need = wanted.get(node);
			if (need == null || need.isEmpty()) {
				return null;
			}
			Node found = null;
			int fewest = Integer.MAX_VALUE;
			for (Map.Entry<Node, Set<List<Object>>> candidate : offered.entrySet()) {
				if (!taken.contains(candidate.getKey()) && candidate.getValue().size() < fewest && candidate.getValue().containsAll(need)) {
					found = candidate.getKey();
					fewest = candidate.getValue().size();
				}
			}
			if (found == null) {
				return null;
			}
			taken.add(found);
			match.put(node, found);
		}
		for (Triple t : blank) {
			Triple under = Triple.create(match.getOrDefault(t.getSubject(), t.getSubject()), t.getPredicate(), match.getOrDefault(t.getObject(), t.getObject()));
			if (whole.contains(under)) {
				copy.add(under);
			} else if (!view.leavesOut(t)) {
				return null;
			}
		}
		return copy;
	}

	/** What each blank node of some statements has with a term that is not blank: the role, the predicate and the other term. */
	private static Map<Node, Set<List<Object>>> withTerms(List<Triple> triples) {
		Map<Node, Set<List<Object>>> found = new HashMap<>();
		for (Triple t : triples) {
			if (t.getSubject().isBlank() && !t.getObject().isBlank()) {
				found.computeIfAbsent(t.getSubject(), k -> new HashSet<>()).add(List.of("s", t.getPredicate(), t.getObject()));
			} else if (t.getObject().isBlank() && !t.getSubject().isBlank()) {
				found.computeIfAbsent(t.getObject(), k -> new HashSet<>()).add(List.of("o", t.getPredicate(), t.getSubject()));
			}
		}
		return found;
	}

	/** The system property that, set to false, validates a graph that holds the reality as a whole and not as the reality and what it adds (C3); read at each validation. */
	static final String REALITY_BASE_PROPERTY = "dec.opt.realityBase";

	/** What the backend says from nothing, read once; the first call is made on the calling thread before any thread of {@link #validateAhead} or {@link #uniteAhead} starts, and the threads only read it. */
	private Graph axioms() {
		Graph known = axioms;
		if (known == null) {
			synchronized (this) {
				known = axioms;
				if (known == null) {
					known = GraphFactory.createDefaultGraph();
					ModelFactory.createInfModel(backend, ModelFactory.createDefaultModel()).getGraph().find().forEachRemaining(known::add);
					axioms = known;
				}
			}
		}
		return known;
	}

	private synchronized SlicedValidation slicedValidation() {
		if (slicedValidation == null) {
			slicedValidation = new SlicedValidation();
		}
		return slicedValidation;
	}

	/**
	 * The nodes a validity report blames, when it says which: an error whose extra information, the culprit, is a resource or a statement
	 * (then its subject). The report of the reasoner has no fixed shape, so a blank node, which is not a stable name, and
	 * an error without such information are left out; a diagnosis with no focus is still given.
	 *
	 * @param validity what the reasoner found for a graph
	 * @return the nodes, in the order found; a single null when none can be told
	 */
	static Set<Node> focuses(ValidityReport validity) {
		Set<Node> nodes = new LinkedHashSet<>();
		Iterator<ValidityReport.Report> reports = validity.getReports();
		while (reports.hasNext()) {
			ValidityReport.Report found = reports.next();
			Object extra = found.getExtension();
			Node node = extra instanceof RDFNode resource ? resource.asNode() : extra instanceof Triple triple ? triple.getSubject() : extra instanceof Node n ? n : null;
			if (found.isError() && node != null && !node.isBlank()) {
				nodes.add(node);
			}
		}
		if (nodes.isEmpty()) {
			nodes.add(null);
		}
		return nodes;
	}

	/**
	 * The content that counts for the OWL coherence of a world by itself. For most worlds it is the closure, which holds
	 * the declared content and what the world receives. A world that receives its context (a conjecture) does not
	 * answer for it: its content is the declared one plus what it receives from the donors other than the context, so
	 * an incoherence of the reality alone does not make the conjecture inconsistent; what the context itself receives (the epistemic worlds that give to it) is the context's, so it is not in it either. The shared worlds are not the context's:
	 * a world inside another one holds those that reach it through its container too, as the container does. The graph is not closed with the
	 * backend: it is valid exactly when its closure is.
	 *
	 * @param world a world, evaluated
	 * @return the closure itself, or a new graph for a world that receives its context
	 */
	Graph selfContent(DecWorld world) {
		return selfContent(world, false);
	}

	/**
	 * The same content for the controls that compare values ({@code dec:closedFor}): with the statements that have a triple term, which the world keeps apart and the backend never sees ({@link DecWorld#controlled()}).
	 *
	 * @param world a world, evaluated
	 * @return what {@link #selfContent(DecWorld)} is, plus the triple-term statements the world declares and those the donors other than its context keep apart
	 */
	Graph selfControlled(DecWorld world) {
		return selfContent(world, true);
	}

	private Graph selfContent(DecWorld world, boolean tripleTerms) {
		DecWorld context = world.context() == null || world.context().isReality() ? reality : world.context();
		if (!world.donors().contains(context)) {
			return tripleTerms ? world.controlled() : world.core();
		}
		Graph content = GraphFactory.createDefaultGraph();
		world.declared().find().filterDrop(t -> Permeation.isKeptApart(t, world, declarations)).forEachRemaining(content::add);
		if (tripleTerms) {
			world.declared().find().filterKeep(world::isTripleTermApart).forEachRemaining(content::add);
		}
		// the same depth as DecWorld#controlled: what the donors of the donors keep apart too
		Set<DecWorld> apartSeen = new HashSet<>(Set.of(world));
		for (DecWorld donor : world.donors()) {
			// what the context receives (the epistemic worlds that give to it, or the occurrence of one that the world cites because it received the citation from the context) is the context's: it is not
			// what the world holds of its own, unlike a shared world, which is nobody's
			if (heldOfItsOwn(donor, context)) {
				donor.core().find().filterDrop(t -> DecUtils.isTrivial(t) || Permeation.isKeptApart(t, world, declarations)).forEachRemaining(content::add);
				if (tripleTerms) {
					addKeptApart(donor, apartSeen, content);
				}
			}
		}
		if (!context.isReality()) {
			world.sharedDonors().forEach(shared -> {
				shared.core().find().filterDrop(t -> DecUtils.isTrivial(t) || Permeation.isKeptApart(t, world, declarations)).forEachRemaining(content::add);
				if (tripleTerms) {
					addKeptApart(shared, apartSeen, content);
				}
			});
		}
		return content;
	}

	/**
	 * Whether what a donor of a world gives is part of what the world holds of its own ({@link #selfContent}): not the context itself, nor what the context receives; a shared world is nobody's, so it is.
	 * The sharing of the levels reads it for the kind of a world ({@link WorldControls}), so that two worlds with the same donors, one of which is given what the other is not by its context, are not mixed.
	 *
	 * @param donor a world that gives to the world
	 * @param context the context of the world
	 * @return true if the content of the donor is in what the world holds of its own
	 */
	boolean heldOfItsOwn(DecWorld donor, DecWorld context) {
		return donor != context && (donor.hasType("shared") || !context.donors().contains(donor) && !givenToContext(context).contains(donor.declared()));
	}

	/**
	 * The graphs of the worlds that give to a context, read once for each context. Called by the threads of {@link #validateAhead} (through {@link #ofSelf}), so the map is locked; the
	 * computation reads only the donors of the context and asks no map, so it does not come back in.
	 */
	private Set<Graph> givenToContext(DecWorld context) {
		synchronized (givenToContexts) {
			return givenToContexts.computeIfAbsent(context, c -> {
				Set<Graph> graphs = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
				c.donors().forEach(donor -> graphs.add(donor.declared()));
				return graphs;
			});
		}
	}

	/** Adds what a world and the worlds that give to it, directly or not, keep apart with a triple term; every world once. */
	private static void addKeptApart(DecWorld from, Set<DecWorld> seen, Graph content) {
		ArrayDeque<DecWorld> queue = new ArrayDeque<>(List.of(from));
		while (!queue.isEmpty()) {
			DecWorld world = queue.poll();
			if (seen.add(world)) {
				world.tripleTerms().find().forEachRemaining(content::add);
				queue.addAll(world.donors());
			}
		}
	}
}
