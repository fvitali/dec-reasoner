/*
 * SPDX-License-Identifier: MIT
 * SlicedRounds.java - the runs of the backend on the slices of a world, side by side, run by run.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * The fixed point of {@link BackendClosure} for a world cut in slices ({@link Slicing}). The closure of a world is the backend run on it, and again on its own result, until a run adds
 * nothing new up to the blank nodes it invents ({@link RenamedBlanks}); the OWL reasoners of Jena are not idempotent, so what the closure holds depends on how many runs were made
 * (OWL Full invents a blank node at every run for an existential restriction), and a slice closed apart would stop at its own run and give another answer. So the slices are run in
 * lock step: run <i>n</i> is made on every slice that is not settled, on the statements that the slice had after run <i>n</i>-1, as the run <i>n</i> of the whole world is; the runs
 * stop when the runs of all the slices together add nothing new, which is when the run of the whole world adds nothing; a slice whose run adds no statement at all is settled, as the
 * same run on the same statements would add none again, and is not run any more. What each run gives is what the same run of the whole world gives for the statements of the slice,
 * as no rule joins statements of two slices, and the whole world gives all the slices' statements at once.
 *
 * <p>When the runs stop. The test that a run adds nothing new up to the blank nodes it invents ({@link RenamedBlanks#addNothing}) is made slice by slice, on what the run gave the slice
 * and what the slice had, and the runs stop when it holds for every slice: the groups of blank nodes that it maps onto the nodes of the graph are within a slice, so it is the test of the
 * whole world; made on all the slices together it would search among the nodes of all of them and cost more, and the runs would go on for want of a mapping found in time. What a
 * slice gives that another slice gave a round before is not new to the world ({@link #newToTheWorld}).
 *
 * <p>The blank nodes. A backend with a rule that invents nodes from the schema alone (OWL Full gives a prototype to every class, and every run gives one more node to what a prototype
 * of a class with a restriction is) invents them in every slice, which has the schema, and the world has one set of them. To know which they are, the schema is run alone too, as one
 * more slice with no data ({@link Slicing.Plan#invents}): the groups of invented blank nodes that it makes are the world's own, and each slice gives its copy of them up (a copy is a
 * group of the same shape, found among the groups of the slice that mention nothing but the terms every slice has); what is left in a slice is what is about the individuals of the
 * slice, and stays. The classes that only the data have are typed as classes in every slice and in the run of the schema alone ({@link Slicing.Plan#derived}), so that the prototype of
 * each is made in all of them. Where the world makes a group equal to a member of an enumeration, the slice that has the member ({@link Slicing.Plan#memberOwner}) has the group mixed
 * with the statements about the member, and keeps its own; the other slices give theirs up, and so does the schema's run.
 *
 * <p>The runs of the slices of a round are made by several threads (the backend is not shared between them: each run makes its own inference graph). State: the statements of each
 * slice and what the backend deduced for it, and the rounds made, so that the answer of the round that settled can be assembled. Used by {@link BackendClosure}, one instance per closure.
 */
final class SlicedRounds {
	/** The threads that make the runs of the slices: daemons, shared by every closure, so a closure that is abandoned does not keep the program from ending. */
	private static final ExecutorService POOL = Executors.newCachedThreadPool(SlicedRounds::daemon);
	/** The threads of the slices when {@link Slicing#MAX_SLICE_PROPERTY} is on: as many as the processors, or {@code dec.opt.slicing.threads}, so that hundreds of small slices do not run at once. */
	private static volatile ExecutorService bounded;
	private static volatile int boundedBy;

	private static Thread daemon(Runnable runnable) {
		Thread thread = new Thread(runnable, "dec-slice");
		thread.setDaemon(true);
		return thread;
	}

	/** The pool for the runs of the slices: the unbounded one as it always was, or, with a limit to the size of the slices, one of a fixed number of threads. */
	private static ExecutorService pool(int slices) {
		int threads = Math.max(1, Integer.getInteger("dec.opt.slicing.threads", Runtime.getRuntime().availableProcessors()));
		// hundreds of small slices (a limit to the size, or the stable packing of E08-T149a) are run by as many threads as the processors; a few slices, all at once, as they always were
		if (Integer.getInteger(Slicing.MAX_SLICE_PROPERTY, 0) <= 0 && slices <= Math.max(threads, Math.max(2, Runtime.getRuntime().availableProcessors()))) {
			return POOL;
		}
		synchronized (SlicedRounds.class) {
			if (bounded == null || boundedBy != threads) {
				bounded = Executors.newFixedThreadPool(threads, SlicedRounds::daemon);
				boundedBy = threads;
			}
			return bounded;
		}
	}

	/** What one run gives for the world: the statements it has after it, what it adds, and whether what it adds says nothing new, slice by slice. */
	record Out(Graph result, List<Triple> added, BooleanSupplier nothingNew) {
	}

	private final Slicing.Plan plan;
	private final Graph world;
	private final BiFunction<Graph, Graph, Graph> addedBy;
	private final UnaryOperator<Graph> withoutAxioms;
	private final Graph typing;
	/** The graphs the backend is run on: the slices, with the schema, and then the schema alone if the plan has one. */
	private final Graph[] inputs;
	/** The memory of the slices closed before in this evaluation ({@link SliceMemo}), or null. */
	private final SliceMemo.Session memo;
	private final SliceMemo.Side side;
	private final Graph[] deduced;
	private final boolean[] settled;
	private final List<Graph[]> history = new ArrayList<>();
	private final List<Graph> results = new ArrayList<>();
	private int runs;

	/**
	 * Prepares the runs of the slices of a world.
	 *
	 * @param plan the slices
	 * @param world the statements of the whole world, which the answer does not repeat
	 * @param addedBy one run of the backend: what it adds to what is known when given a graph, or null if it lacks a statement of the graph ({@link BackendClosure#addedBy})
	 * @param withoutAxioms the statements of a graph without the axioms that the backend adds by itself, which the runs after the first are not given
	 * @param typing the pretyping that every run is given, or null
	 */
	SlicedRounds(Slicing.Plan plan, Graph world, BiFunction<Graph, Graph, Graph> addedBy, UnaryOperator<Graph> withoutAxioms, Graph typing) {
		this(plan, world, addedBy, withoutAxioms, typing, null, null);
	}

	/**
	 * Prepares the runs of the slices of a world, taking the runs that were made before, on the same content, from a memory ({@link SliceMemo}).
	 *
	 * @param memo the memory of the evaluation, or null for no memory
	 * @param side what the memory keeps beside the first run of a slice, or null
	 */
	SlicedRounds(Slicing.Plan plan, Graph world, BiFunction<Graph, Graph, Graph> addedBy, UnaryOperator<Graph> withoutAxioms, Graph typing, SliceMemo memo, SliceMemo.Side side) {
		this.plan = plan;
		this.side = side;
		this.world = world;
		this.addedBy = addedBy;
		this.withoutAxioms = withoutAxioms;
		this.typing = typing == null || typing.isEmpty() ? null : typing;
		int n = plan.slices().size() + (plan.invents() ? 1 : 0);
		inputs = new Graph[n];
		deduced = new Graph[n];
		settled = new boolean[n];
		for (int i = 0; i < plan.slices().size(); i++) {
			inputs[i] = UnionGraph.of(List.of(plan.schema(), plan.slices().get(i)));
		}
		if (plan.invents()) {
			inputs[n - 1] = plan.schema();
		}
		if (memo == null) {
			this.memo = null;
		} else {
			List<Graph> contents = new ArrayList<>(plan.slices());
			if (plan.invents()) {
				contents.add(new SetGraph());
			}
			this.memo = memo.open(plan.schema(), contents);
		}
	}

	/**
	 * Makes the next run on every slice that is not settled.
	 *
	 * @return what the run adds to the world, and the statements the world has after it; null if a run lacks a statement of the graph it was given
	 */
	Out round() {
		runs++;
		long begun = System.nanoTime();
		List<Future<Graph>> futures = new ArrayList<>();
		ExecutorService pool = pool(inputs.length);
		for (int i = 0; i < inputs.length; i++) {
			if (settled[i]) {
				futures.add(null);
				continue;
			}
			int slice = i;
			futures.add(pool.submit(() -> run(slice)));
		}
		Graph[] now = deduced.clone();
		Graph[] known = new Graph[inputs.length];
		List<Graph> mores = new ArrayList<>();
		List<Integer> who = new ArrayList<>();
		boolean lacking = false;
		for (int i = 0; i < inputs.length; i++) {
			if (futures.get(i) == null) {
				continue;
			}
			Graph more = await(futures.get(i));
			if (more == null) {
				lacking = true;
			} else if (more.isEmpty()) {
				settled[i] = true;
			} else {
				known[i] = deduced[i] == null ? inputs[i] : new LayeredGraph(inputs[i], deduced[i]);
				now[i] = now[i] == null ? more : new LayeredGraph(now[i], more);
				mores.add(more);
				who.add(i);
			}
		}
		if (lacking) {
			return null;
		}
		Consumer<String> watching = Slicing.rounds;
		if (Boolean.getBoolean(Slicing.TRACE_PROPERTY)) {
			System.err.println("MEASURE slicing run " + runs + ": " + (System.nanoTime() - begun) / 1_000_000 + " ms, " + futures.stream().filter(f -> f != null).count() + " slices run");
		}
		if (watching != null) {
			watching.accept("run " + runs + ": " + (System.nanoTime() - begun) / 1_000_000 + " ms, " + futures.stream().filter(f -> f != null).count() + " slices run");
		}
		if (memo != null) {
			long[] counts = memo.drain();
			EvaluationStats.current().sliceRuns(counts[0], counts[1], counts[2]);
		}
		List<List<Triple>> newBySlice = newToTheWorld(mores);
		List<Triple> added = new ArrayList<>();
		newBySlice.forEach(added::addAll);
		BooleanSupplier nothingNew = () -> {
			for (int k = 0; k < newBySlice.size(); k++) {
				if (!RenamedBlanks.addNothing(newBySlice.get(k), known[who.get(k)], world)) {
					return false;
				}
			}
			return true;
		};
		System.arraycopy(now, 0, deduced, 0, now.length);
		history.add(now);
		List<Graph> parts = new ArrayList<>();
		for (Graph part : now) {
			if (part != null) {
				parts.add(part);
			}
		}
		Graph result = parts.isEmpty() ? new SetGraph() : UnionGraph.of(parts);
		results.add(result);
		return new Out(result, added, nothingNew);
	}

	/**
	 * What a round adds to the world, by slice: the statements that the runs of the slices gave, but for the ones that the world had (the input, what the slices deduced before this
	 * round) and for the copies of one another that the slices gave, since the world would have them once. A slice can give a statement that another slice gave a round before, because
	 * what it derives it from comes to it later; the run of the whole world would not have added it. {@code deduced} is read as it was before the round.
	 */
	private List<List<Triple>> newToTheWorld(List<Graph> mores) {
		Set<Triple> seen = new HashSet<>();
		List<List<Triple>> bySlice = new ArrayList<>();
		for (Graph more : mores) {
			List<Triple> added = new ArrayList<>();
			more.find().forEachRemaining(t -> {
				if (!invented(t.getSubject()) && !invented(t.getObject())) {
					if (!world.contains(t) && !derivedBefore(t) && seen.add(t)) {
						added.add(t);
					}
				} else {
					added.add(t);
				}
			});
			bySlice.add(added);
		}
		return bySlice;
	}

	private boolean derivedBefore(Triple t) {
		for (Graph before : deduced) {
			if (before != null && before.contains(t)) {
				return true;
			}
		}
		return false;
	}

	/** One run of the backend on a slice, with what the slice had after the run before. */
	private Graph run(int slice) {
		Graph known = deduced[slice] == null ? inputs[slice] : new LayeredGraph(inputs[slice], deduced[slice]);
		Supplier<Graph> given = () -> {
			Graph data = runs == 1 ? known : withoutAxioms.apply(known);
			return typing == null ? data : UnionGraph.of(List.of(data, typing));
		};
		if (memo == null) {
			return addedBy.apply(given.get(), known);
		}
		return memo.run(slice, runs, inputs[slice], given, in -> addedBy.apply(in, known), side);
	}

	private static Graph await(Future<Graph> future) {
		try {
			return future.get();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("the closure was interrupted", e);
		} catch (ExecutionException e) {
			if (e.getCause() instanceof RuntimeException runtime) {
				throw runtime;
			}
			throw new IllegalStateException(e.getCause());
		}
	}

	/**
	 * The statements that the world has, from the round that was the last to add something (the result that this class gave for it): the statements of the slices, with the groups
	 * of blank nodes of the schema once.
	 *
	 * @param result what {@link #round} gave for the round
	 * @return the statements the backend deduced for the world, as one graph
	 */
	Graph assemble(Graph result) {
		Graph[] state = history.get(results.indexOf(result));
		int slices = plan.slices().size();
		Graph all = GraphFactory.createDefaultGraph();
		List<List<List<Triple>>> ofSchema = new ArrayList<>();
		for (Graph part : state) {
			List<List<Triple>> mine = new ArrayList<>();
			if (part != null) {
				for (List<Triple> cluster : blankClusters(part, all)) {
					if (mentionsOnlyTerms(cluster)) {
						mine.add(cluster);
					} else {
						cluster.forEach(all::add);
					}
				}
			}
			ofSchema.add(mine);
		}
		// the nodes that the backend makes equal to a member of an enumeration are one group in the whole world, with the statements of the member; the slice that has the member has it, and
		// the others (and the schema alone, when no slice has the member) give up theirs, whatever their size: how many nodes the backend invents for it varies from run to run
		for (int slice = 0; slice < slices; slice++) {
			int here = slice;
			ofSchema.get(slice).removeIf(cluster -> {
				Node member = memberOf(cluster);
				return member != null && plan.memberOwner().get(member) != here;
			});
		}
		List<List<Triple>> own = plan.invents() ? ofSchema.get(slices) : List.of();
		boolean[] elsewhere = new boolean[own.size()];
		for (int k = 0; k < own.size(); k++) {
			int owner = ownerOf(own.get(k));
			elsewhere[k] = owner >= 0;
			for (int slice = 0; slice < slices; slice++) {
				if (slice != owner) {
					giveUpCopy(own.get(k), ofSchema.get(slice));
				}
			}
		}
		for (int slice = 0; slice < slices; slice++) {
			ofSchema.get(slice).forEach(cluster -> cluster.forEach(all::add));
		}
		plan.derived().stream().filter(t -> !world.contains(t)).forEach(all::add);
		for (int k = 0; k < own.size(); k++) {
			if (!elsewhere[k]) {
				own.get(k).forEach(all::add);
			}
		}
		Graph answer = new SetGraph();
		all.find().forEachRemaining(answer::add);
		return answer;
	}

	/**
	 * Takes out of the groups of a slice every one that is a copy of a group of the schema's own (one of the same shape). How many copies a slice has varies from run to run (OWL Full of Jena
	 * is not repeatable, E08-T065a: the slice has two to four of a shape where the run of the schema alone has two or three), so the ones taken out are the ones the slice has, not as many as the
	 * schema's own run has: the answer has the groups of the schema's run, which the slices only repeat, and nothing more of their shape.
	 */
	private void giveUpCopy(List<Triple> own, List<List<Triple>> groups) {
		String shape = fingerprint(own);
		groups.removeIf(group -> group.size() == own.size() && fingerprint(group).equals(shape));
	}

	/** The member of an enumeration that a group of statements mentions, or null. */
	private Node memberOf(List<Triple> group) {
		for (Triple t : group) {
			for (Node node : new Node[] { t.getSubject(), t.getObject() }) {
				if (plan.memberOwner().containsKey(node)) {
					return node;
				}
			}
		}
		return null;
	}

	/**
	 * The slice that has the statements about the member of an enumeration that a group of the schema's own mentions (the backend makes what is of the class equal to the member, so the
	 * group is mixed with what is said of the member in that slice, which keeps its own), or -1 if the group mentions no member, or the data say nothing of it.
	 */
	private int ownerOf(List<Triple> group) {
		for (Triple t : group) {
			for (Node node : new Node[] { t.getSubject(), t.getObject() }) {
				Integer owner = plan.memberOwner().get(node);
				if (owner != null) {
					return owner;
				}
			}
		}
		return -1;
	}

	/** What a group of statements about invented blank nodes looks like without the names of the blank nodes: its statements with a blank node for the nodes, sorted. */
	private String fingerprint(List<Triple> group) {
		List<String> lines = new ArrayList<>();
		for (Triple t : group) {
			lines.add((invented(t.getSubject()) ? "_" : t.getSubject().toString()) + " " + t.getPredicate() + " " + (invented(t.getObject()) ? "_" : t.getObject().toString()));
		}
		lines.sort(null);
		return String.join("\n", lines);
	}

	/**
	 * What a slice has of a world: its statements that mention no blank node that the backend invented are added to the graph (the ones the world has already are not), and the others
	 * are returned, grouped by the invented blank nodes that are tied by them.
	 */
	private List<List<Triple>> blankClusters(Graph slice, Graph into) {
		Map<Node, Node> parent = new HashMap<>();
		List<Triple> withBlanks = new ArrayList<>();
		slice.find().forEachRemaining(t -> {
			boolean subject = invented(t.getSubject());
			boolean object = invented(t.getObject());
			if (!subject && !object) {
				if (!world.contains(t)) {
					into.add(t);
				}
				return;
			}
			withBlanks.add(t);
			parent.putIfAbsent(subject ? t.getSubject() : t.getObject(), subject ? t.getSubject() : t.getObject());
			if (subject && object) {
				union(parent, t.getSubject(), t.getObject());
			}
		});
		Map<Node, List<Triple>> clusters = new HashMap<>();
		for (Triple t : withBlanks) {
			clusters.computeIfAbsent(root(parent, invented(t.getSubject()) ? t.getSubject() : t.getObject()), k -> new ArrayList<>()).add(t);
		}
		return new ArrayList<>(clusters.values());
	}

	/** Whether a node is a blank node that the world does not have, so the backend invented it. */
	private boolean invented(Node node) {
		return node.isBlank() && !world.contains(node, Node.ANY, Node.ANY) && !world.contains(Node.ANY, Node.ANY, node);
	}

	private static Node root(Map<Node, Node> parent, Node node) {
		Node at = node;
		while (!parent.get(at).equals(at)) {
			parent.put(at, parent.get(parent.get(at)));
			at = parent.get(at);
		}
		return at;
	}

	private static void union(Map<Node, Node> parent, Node a, Node b) {
		parent.putIfAbsent(a, a);
		parent.putIfAbsent(b, b);
		parent.put(root(parent, a), root(parent, b));
	}

	/** Whether a group of statements about invented blank nodes mentions no node but terms that every slice has, so that every slice has one of its own kind. */
	private boolean mentionsOnlyTerms(List<Triple> cluster) {
		for (Triple t : cluster) {
			for (Node node : new Node[] { t.getSubject(), t.getObject() }) {
				if (!invented(node) && !isTerm(node)) {
					return false;
				}
			}
		}
		return true;
	}

	/** Whether a node is one that every slice has: a term of the schema or a predicate or class of the data, or one of the vocabularies. */
	private boolean isTerm(Node node) {
		return plan.terms().contains(node) || node.isURI() && (node.getURI().startsWith(DecUtils.RDF_NS) || node.getURI().startsWith(DecUtils.RDFS_NS)
			|| node.getURI().startsWith(DecUtils.OWL_NS) || node.getURI().startsWith(DecUtils.XSD_NS));
	}
}
