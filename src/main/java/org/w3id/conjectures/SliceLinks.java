/*
 * SPDX-License-Identifier: MIT
 * SliceLinks.java - the ties between the statements of a graph, read from the rules of the backend.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.function.BiPredicate;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.TriplePattern;
import org.apache.jena.reasoner.rulesys.ClauseEntry;
import org.apache.jena.reasoner.rulesys.Functor;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * The ties between the statements of the data of a graph, derived mechanically from the rules of the backend, for the closure and for the validation alike. A rule can combine statements only
 * through the variables its body shares, so two statements have to be in one group if they can match two atoms of a rule that share a variable, with the same node at the shared places;
 * and two atoms that share nothing (the disjointness of two classes) tie all the statements they match. How:
 *
 * <ol>
 * <li><b>The guards.</b> The atoms of a body that are about the schema are matched against the schema of the graph closed by the backend (and against the restrictions, which the rules read as
 * functors {@code some(?P ?D)} and the like): each way to match them is an <i>environment</i>, which gives the variables of the guards a value (a property, a class). The data atoms of the
 * rule, with that environment, are patterns with some nodes known (the predicate {@code holder}, the class {@code Museum}) and some free.</li>
 * <li><b>The statements derived.</b> A statement a rule derives is in the group of the statements that made it, and a later rule can read it with a node in another place (the inverse has the
 * object as subject). The head of each rule, in each environment, gives <i>virtual</i> statements: the head instantiated with what one statement of the body binds, whose source is that statement.
 * Virtual statements are made again from virtual ones until a pass derives nothing new (never a fixed number of passes: a chain of restrictions is as long as it is).</li>
 * <li><b>The ties.</b> For each pair of atoms of a body that share a variable (an unbound one, or the one that an environment gave a value to), the statements, stated or virtual, that match
 * the two atoms with the same node at the shared places are tied through their sources.</li>
 * </ol>
 *
 * The statements of the schema are in every piece; the guards read the closure of the schema alone (what a rule says of a term of the schema that only the data derive is not read: assumption A1 of
 * {@code docs/paper/slicing-nei-mondi.md} §4). Too many environments or too many virtual statements make the graph not cut ({@link TooWide}). Statistics for the report: {@link #stats}.
 *
 * <p>State: the facts of a schema closed, kept by schema for the last few schemas of a backend; an instance is made for one graph. Not thread safe.
 */
final class SliceLinks {
	/** The most environments that the guards of all the rules give; more and the graph is not cut. */
	private static final int MAX_ENVIRONMENTS = 60_000;
	/** The most virtual statements; more and the graph is not cut. */
	private static final int MAX_VIRTUAL = 300_000;
	/** The most passes of the rules over the statements that they derive; the passes go on until one derives nothing new, and more than this is a graph that is not cut (never a stop that leaves ties out). */
	private static final int MAX_PASSES = 2_000;
	/** The most instances of a disjointness of two classes that are read one by one (the product of the instances of the two classes); more and all the statements of the two are tied. */
	private static final int MAX_PAIRS = 40_000;
	/** The most sets of nodes that the instances tie, when they are recorded; more and the graph is not cut. */
	private static final int MAX_EDGES = 1_500_000;
	/** The most steps of the matching of the body of one rule in one environment, in one pass; more and the graph is not cut. */
	private static final int MAX_MATCHES = 3_000_000;
	private static final String RDF_TYPE = DecUtils.RDF_NS + "type";
	private static final String SUB_CLASS = DecUtils.RDFS_NS + "subClassOf";
	private static final String EQUIVALENT = DecUtils.OWL_NS + "equivalentClass";

	/** For the numbers of the report only: the ties whose label (rule and kind of the shared variable) has one of these words in it are not made, to see how the groups would be if the statements that make them were copied to the groups instead (not exact: null in production). */
	static volatile List<String> skip;

	/** What a test may set to false to see what {@link #candidates} did before E08-T076a (the list of the first known place, not the shortest, and the entries that do not know it after the others): the same ties, more entries looked at (true: the shortest list, in the order of the pool). */
	static volatile boolean shortestCandidates = true;

	/** What a test may set to false to see what {@link #link} did before E08-T076a: the schema is closed with all the identities of the data (true: with the ones of the components of identities that have a term). */
	static volatile boolean filterIdentities = true;

	/** The most keys that the memory of the facts of a schema keeps for a backend, and the most sets of used properties that it keeps for the facts of a schema: the least recently used goes. */
	static final int MEMORY = 32;

	/**
	 * What a test may set to false to see what {@link #link} did before E08-T078a: an identity that the rules derive is refused even when the schema closed with the identities of the data
	 * has it already, so that the guards read it (true: it is not refused; see {@link #refuseDerivedIdentities}).
	 */
	static volatile boolean statedIdentities = true;

	/** What a test may set to false to see that the refusal of the identities that the rules derive is needed: a mutant that refuses none, which the tests must notice (true: the refusal is made). */
	static volatile boolean refuseDerived = true;

	/** What a test or the measure may set to see the memory as it was before E08-T076a: emptied when it has more than 6 schemas (more than 8 sets of properties used for the facts of a schema). */
	static volatile boolean legacyMemory = false;

	/** For the report and the tests: how many times the schema was closed ({@code facts}) and the rules were put in their environments ({@code prepare}) because the memory did not have them. */
	static final java.util.concurrent.atomic.AtomicLong FACTS_MISSES = new java.util.concurrent.atomic.AtomicLong();
	static final java.util.concurrent.atomic.AtomicLong PREPS_MISSES = new java.util.concurrent.atomic.AtomicLong();
	/** Counters of cost for the measures of the grid: calls, closures made, time of the closures, time waited, distinct keys, time of the calls of {@link #link} in its parts. */
	static final java.util.concurrent.atomic.AtomicLong FACTS_CALLS = new java.util.concurrent.atomic.AtomicLong();
	static final java.util.concurrent.atomic.AtomicLong CLOSE_NANOS = new java.util.concurrent.atomic.AtomicLong();
	static final java.util.concurrent.atomic.AtomicLong WAIT_NANOS = new java.util.concurrent.atomic.AtomicLong();
	static final java.util.concurrent.atomic.AtomicLong LINK_CALLS = new java.util.concurrent.atomic.AtomicLong();
	static final java.util.concurrent.atomic.AtomicLong PREPARED_NANOS = new java.util.concurrent.atomic.AtomicLong();
	static final java.util.concurrent.atomic.AtomicLong RUN_NANOS = new java.util.concurrent.atomic.AtomicLong();
	static final java.util.concurrent.atomic.AtomicLong CLOSE_FIND_NANOS = new java.util.concurrent.atomic.AtomicLong();
	static final java.util.concurrent.atomic.AtomicLong CLOSE_RESTR_NANOS = new java.util.concurrent.atomic.AtomicLong();
	static final java.util.concurrent.atomic.AtomicLong CLOSE_FUNCTOR_NANOS = new java.util.concurrent.atomic.AtomicLong();
	static final java.util.concurrent.atomic.AtomicLong CLOSE_IN = new java.util.concurrent.atomic.AtomicLong();
	static final java.util.concurrent.atomic.AtomicLong CLOSE_OUT = new java.util.concurrent.atomic.AtomicLong();
	static final Set<Integer> KEYS_SEEN = java.util.concurrent.ConcurrentHashMap.newKeySet();

	/**
	 * The counters of cost of the links, for the measures.
	 *
	 * @return name and value of each counter (the times in milliseconds)
	 */
	static Map<String, String> snapshot() {
		Map<String, String> out = new java.util.TreeMap<>();
		out.put("links.calls", String.valueOf(LINK_CALLS.get()));
		out.put("links.preparedMs", String.valueOf(PREPARED_NANOS.get() / 1_000_000));
		out.put("links.runMs", String.valueOf(RUN_NANOS.get() / 1_000_000));
		out.put("links.factsCalls", String.valueOf(FACTS_CALLS.get()));
		out.put("links.factsMisses", String.valueOf(FACTS_MISSES.get()));
		out.put("links.factsDistinctKeys", String.valueOf(KEYS_SEEN.size()));
		out.put("links.closeMs", String.valueOf(CLOSE_NANOS.get() / 1_000_000));
		out.put("links.waitMs", String.valueOf(WAIT_NANOS.get() / 1_000_000));
		out.put("links.closeFindMs", String.valueOf(CLOSE_FIND_NANOS.get() / 1_000_000));
		out.put("links.closeRestrictionsMs", String.valueOf(CLOSE_RESTR_NANOS.get() / 1_000_000));
		out.put("links.closeFunctorMs", String.valueOf(CLOSE_FUNCTOR_NANOS.get() / 1_000_000));
		out.put("links.closeIn", String.valueOf(CLOSE_IN.get()));
		out.put("links.closeOut", String.valueOf(CLOSE_OUT.get()));
		out.put("schemaMemo.hits", String.valueOf(SchemaMemo.HITS.get()));
		out.put("schemaMemo.misses", String.valueOf(SchemaMemo.MISSES.get()));
		out.put("links.prepsMisses", String.valueOf(PREPS_MISSES.get()));
		out.put("reduce.calls", String.valueOf(REDUCE_CALLS.get()));
		out.put("reduce.dropped", String.valueOf(REDUCE_DROPPED.get()));
		out.put("reduce.blocked", String.valueOf(REDUCE_BLOCKED.get()));
		return out;
	}

	/** What a test may set to see that the identities of the chains of a term must be kept: 1 gives the closure of the schema none of the identities, 2 only the ones that have a term for an end themselves (mutants that must be noticed); 0 is the cut. */
	static volatile int identityMutant = 0;

	/** What a test may set to false to see that the builtins that read the graph must be modelled ({@code countLiteralValues}): a mutant that must be noticed. */
	static volatile boolean readCounts = true;

	/**
	 * What a test may set to false to see what {@link #run} did before E08-T082a (a mutant that must be noticed): the disjointness of two classes is read instance by instance only when the ties are
	 * recorded, else it is tied at once by {@link #cartesian}, which makes no statement {@code owl:differentFrom} for the instances (true: read instance by instance whenever the pairs are not more than {@value #MAX_PAIRS}).
	 */
	static volatile boolean instancesAlways = true;

	/**
	 * What a test may set to false to see that {@link #cartesian} must tie the nodes (a mutant that must be noticed): the statements of the nodes that the atoms match, as subjects, are tied to the
	 * statements that give the typings; a node that is typed by derivation (the range of a property in another group) has its own statements in a group that the sources do not reach (true: tied).
	 */
	static volatile boolean tieNodes = true;

	/** What a test or the bench may watch: for each rule and kind of shared variable, how many ties joined two groups that were apart (null: nothing watches). */
	static volatile Map<String, int[]> stats;
	/** The key of {@link #stats} that counts the lists of candidates that were made by putting together the entries of a node and the ones that do not know the place (the virtual statements of the existentials). */
	static final String MERGED = "candidates with entries that do not know the place";

	/** The ties are too many to be made: the graph is not cut. */
	static final class TooWide extends RuntimeException {
		private static final long serialVersionUID = 1L;

		TooWide(String message) {
			super(message, null, false, false);
		}
	}

	/** The schema closed by a backend, and the restrictions as the rules read them. */
	private static final class Facts {
		final List<Triple> all = new ArrayList<>();
		final Map<Node, List<Triple>> byPredicate = new HashMap<>();
		/** Each one: the class, the predicate ({@code subClassOf} or {@code equivalentClass}), the name of the functor, and its two arguments. */
		final List<Object[]> functors = new ArrayList<>();
		/** The rules in their environments, by the properties the data use (the facts that the data give to a guard). */
		final Map<Set<Node>, Environments> preps = memory(8);
		/** The facts with what the data give, by the properties the data use. */
		final Map<Set<Node>, Facts> usage = memory(8);
	}

	/**
	 * The schemas closed, by backend and by key (the schema with the identities): one computation per key, shared as a future. The map and the order of use of its entries are under the lock of
	 * this map, for the time of a lookup and never for the closure, which is made by the thread that first asked for the key, outside any lock; the threads that ask for the same key wait for it,
	 * those that ask for other keys do not (a class-wide monitor made all of them wait, 78 % of the thread time of the grouping in Full C 10.000: {@code docs/paper/diagnosi-full-c-5000.md} §10.11).
	 */
	private static final Map<Reasoner, Map<Set<Triple>, FutureTask<Facts>>> FACTS = new WeakHashMap<>();

	/**
	 * Forgets what is remembered for a backend (the schemas closed with their rules in their environments, and the identity shapes). The maps are weak on the backend, but a value of a weak map is held by the
	 * map until it is touched again after the key was collected, so what a dataset that was removed had memorised stayed in the heap until some other evaluation used the map. Only a memory: the
	 * next use computes it again.
	 *
	 * @param backend the backend of a dataset that is closing
	 */
	static void forget(Reasoner backend) {
		synchronized (FACTS) {
			FACTS.remove(backend);
		}
		synchronized (SHAPES) {
			SHAPES.remove(backend);
		}
	}

	/** The time that the current thread spent waiting for a closure that another thread was making (see {@link #waitedNanos}). */
	private static final ThreadLocal<long[]> WAITED = ThreadLocal.withInitial(() -> new long[1]);

	/**
	 * The nanoseconds that the current thread has spent so far waiting, in {@link #facts}, for the closure of a schema that another thread was making. It is not work of the thread: whoever measures the
	 * cost of what the thread does takes the difference of two readings away ({@link ValidationCostGate} is given a cost without the waits).
	 *
	 * @return the total for the thread
	 */
	static long waitedNanos() {
		return WAITED.get()[0];
	}

	/** A map that keeps the {@link #MEMORY} keys that were used last: reading a key is using it, and the one that was used least long ago goes when there are more. */
	private static <K, V> Map<K, V> memory(int legacyLimit) {
		return new LinkedHashMap<>(16, 0.75f, true) {
			private static final long serialVersionUID = 1L;

			@Override
			public V put(K key, V value) {
				if (legacyMemory && size() > legacyLimit && !containsKey(key)) {
					// before E08-T076a: more than 6 schemas (8 sets of properties) and the memory was emptied
					clear();
				}
				return super.put(key, value);
			}

			@Override
			protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
				return !legacyMemory && size() > MEMORY;
			}
		};
	}

	/** A pattern of an atom, with the environment applied: the nodes it knows, and for each place the variable it came from (to find the places that share one). */
	private record Pat(Node[] pos, String[] origin) {
		String key() {
			return Arrays.toString(pos) + Arrays.toString(origin);
		}
	}

	/** A rule in an environment: its data atoms and its heads, the tests of its body that say what a node is (a literal, a blank node), and whether it gives a violation (a rule of validation). */
	private record Prep(String rule, List<Pat> atoms, List<Pat> heads, List<Object[]> notEqual, Map<String, Node> env, List<Object[]> checks, boolean violation) {
	}

	/** A statement of the pool: the nodes (null: not known), and the statements of the data that it comes from (all of them: a statement derived from two groups has sources in both). */
	private static final class Entry {
		final Node[] n;
		final int[] srcs;
		final int id;

		Entry(Node[] n, int[] srcs, int id) {
			this.n = n;
			this.srcs = srcs;
			this.id = id;
		}
	}

	/**
	 * A set of nodes of the data (the subjects of the statements, called vertices) that one instance of a rule needs together, or that all the instances of a disjointness of two big classes may.
	 *
	 * @param vertices the vertices, sorted
	 * @param label the rule and the kind of the shared variable, for the statistics
	 * @param root whether the instance is one of a rule of validation (it gives a violation): the pieces must have all its sources, the ones that it has from the instances that derived what
	 *        it reads too; the instances that are not roots only matter for what they give to one that is
	 */
	record Edge(int[] vertices, String label, boolean root) {
	}

	/**
	 * What {@link #link} gives when the ties are recorded and not made (the replication of the bridges): for each statement of the data the vertex of its subject, and the sets of
	 * vertices that the instances of the rules tie. {@link SliceBridges} picks what to replicate and makes the groups.
	 *
	 * @param vertexOf the vertex of the subject of each statement of the data
	 * @param vertices how many vertices
	 * @param edges the sets of vertices that one instance of a rule has statements of (two or more), without repetitions
	 */
	record Result(int[] vertexOf, int vertices, List<Edge> edges) {
	}

	private final List<Triple> data;
	private final BiPredicate<Triple, Triple> tie;
	/** The vertex of the subject of each statement of the data, and the sets of vertices that the instances tie, when they are recorded and not made (null: made at once). */
	private final int[] vertexOf;
	private final Map<List<Integer>, Edge> edges;
	private final List<Entry> pool = new ArrayList<>();
	@SuppressWarnings("unchecked")
	private final Map<Node, List<Entry>>[] index = new Map[] { new HashMap<>(), new HashMap<>(), new HashMap<>() };
	@SuppressWarnings("unchecked")
	private final List<Entry>[] unknown = new List[] { new ArrayList<>(), new ArrayList<>(), new ArrayList<>() };
	private final Set<List<Node>> seenVirtual = new HashSet<>();
	private int virtual;

	private SliceLinks(List<Triple> data, BiPredicate<Triple, Triple> tie, int[] vertexOf) {
		this.data = data;
		this.tie = tie;
		this.vertexOf = vertexOf;
		this.edges = vertexOf == null ? null : new LinkedHashMap<>();
	}

	/**
	 * Ties the statements of a graph that the rules of the backend can combine.
	 *
	 * @param data the statements of the data
	 * @param schema the statements of the schema
	 * @param backend the backend
	 * @param tie ties two statements (their groups); true if they were apart; not used when {@code record} is set
	 * @param validation whether the ties are for the validation of a graph (an identity that the rules derive and the schema closed with the data already has is not refused) or for the closure of a world
	 * @param record whether the ties are recorded as {@link Edge}s instead of made (the caller then replicates the bridges: {@link SliceBridges}), and the disjointness of two classes is read
	 *        instance by instance, so that what the instances derive from it is read by the rules too; else it is one tie of all the statements of the two classes
	 * @return the vertices and the edges when {@code record} is set, else null
	 * @throws TooWide if the guards or the virtual statements are too many
	 */
	static Result link(List<Triple> data, List<Triple> schema, Reasoner backend, BiPredicate<Triple, Triple> tie, boolean record, boolean validation) {
		LINK_CALLS.incrementAndGet();
		long began = System.nanoTime();
		Prepared prepared = preparedFor(data, schema, backend);
		PREPARED_NANOS.addAndGet(System.nanoTime() - began);
		List<Prep> preps = prepared.environments().preps();
		int[] vertexOf = null;
		int vertices = 0;
		if (record) {
			Map<Object, Integer> ids = new HashMap<>();
			vertexOf = new int[data.size()];
			for (int i = 0; i < vertexOf.length; i++) {
				vertexOf[i] = ids.computeIfAbsent(Slicing.key(data.get(i).getSubject()), k -> ids.size());
			}
			vertices = ids.size();
		}
		SliceLinks links = new SliceLinks(data, tie, vertexOf);
		Set<Node> schemaTerms = new HashSet<>();
		for (Triple t : schema) {
			schemaTerms.add(t.getSubject());
			schemaTerms.add(t.getObject());
		}
		began = System.nanoTime();
		links.run(preps, schemaTerms);
		RUN_NANOS.addAndGet(System.nanoTime() - began);
		links.refuseDerivedIdentities(schemaTerms, validation && statedIdentities ? prepared.facts() : null, prepared.dropped());
		return record ? new Result(vertexOf, vertices, new ArrayList<>(links.edges.values())) : null;
	}

	/**
	 * The environments of the rules of the backend for a graph, as text, one for each rule in each way that its guards match (for the tests: what the closure of the schema with the identities of the
	 * data, or without the ones that no guard reads, gives to the guards).
	 */
	static java.util.Set<String> environmentsOf(List<Triple> data, List<Triple> schema, Reasoner backend) {
		java.util.Set<String> out = new java.util.TreeSet<>();
		for (Prep prep : prepsFor(data, schema, backend)) {
			StringBuilder text = new StringBuilder(prep.rule());
			prep.atoms().forEach(p -> text.append('|').append(p.key()));
			prep.heads().forEach(p -> text.append('>').append(p.key()));
			prep.checks().forEach(c -> text.append('#').append(c[0]).append(value((Node) c[1], prep.env())));
			out.add(text.toString());
		}
		return out;
	}

	/** The rules of the backend in the environments that the schema of a graph gives, from the memory when it has them. */
	private static List<Prep> prepsFor(List<Triple> data, List<Triple> schema, Reasoner backend) {
		return preparedFor(data, schema, backend).environments().preps();
	}

	/**
	 * The rules of the backend in the environments of a graph, with the facts of the schema that the guards read (the schema closed with the identities of the data), and the identities
	 * that the closure was not given because they are reduced.
	 */
	private record Prepared(Environments environments, Facts facts, Dropped dropped) {
	}

	/**
	 * The rules in the environments that the guards give, and the nodes that a {@code notEqual} read in an environment that it discarded (the two nodes were the same): the reduction of the identities
	 * reads these too (after the review: otherwise what the tests of the environments read of a term would depend on what the filter dropped).
	 */
	private record Environments(List<Prep> preps, Set<Node> discardedByNotEqual) {
	}

	/** The system property that turns off (false) the reduction of the identities that the schema is closed with, see {@link #reduce}: the behaviour of E08-T128a. */
	static final String IDENTITY_REDUCE_PROPERTY = "dec.opt.slicing.identityReduce";

	/** What a test or the measure may set to false to close the schema with the identities that {@link #withTerms} gives, all of them (true, the default of {@value #IDENTITY_REDUCE_PROPERTY}: without the reduced ones). */
	static volatile boolean identityReduce = !"false".equalsIgnoreCase(System.getProperty(IDENTITY_REDUCE_PROPERTY, "true"));

	/** Mutants for the tests of the reduction, which they must notice: 1 = no check of what the environments read (C4-C6), 2 = components with any number of terms (C1: the last one found is the one checked), 3 = the pairs of a reduced component are not read by the refusal, 9 = the ones that the term of the component has in the facts are not, 10 = the environments that a notEqual discarded are not looked at (C6), 11 = a head with the term as subject and nothing else known does not block it (Lemma 2), 12 = the term inside a functor (the class of a restriction) is not read, 4 = components touched by differentFrom too (C3), 5, 6 and 7 = the check of the atoms (C4), of the predicate of the heads (C5), of the tests of the kind and the notEqual (C6) alone is not made, 8 = components with a literal (C2); 0 is the reduction. */
	static volatile int reduceMutant = 0;

	/** For the report and the tests: the unions whose identities were looked at for the reduction, the components reduced and the candidates that an environment read, which stayed. */
	static final java.util.concurrent.atomic.AtomicLong REDUCE_CALLS = new java.util.concurrent.atomic.AtomicLong();
	static final java.util.concurrent.atomic.AtomicLong REDUCE_DROPPED = new java.util.concurrent.atomic.AtomicLong();
	static final java.util.concurrent.atomic.AtomicLong REDUCE_BLOCKED = new java.util.concurrent.atomic.AtomicLong();

	private static Prepared preparedFor(List<Triple> data, List<Triple> schema, Reasoner backend) {
		List<Triple> identities = new ArrayList<>();
		for (Triple t : data) {
			if (t.getPredicate().isURI() && (t.getPredicate().getURI().equals(DecUtils.OWL_NS + "sameAs") || t.getPredicate().getURI().equals(DecUtils.OWL_NS + "differentFrom"))) {
				identities.add(t);
			}
		}
		Set<Node> used = new HashSet<>();
		for (Triple t : data) {
			used.add(t.getPredicate());
		}
		List<Triple> given = filterIdentities ? withTerms(identities, schema, data, used) : identities;
		Dropped dropped = Dropped.NONE;
		if (identityReduce && filterIdentities && identityMutant == 0 && !given.isEmpty() && identityShapes(backend).known()) {
			REDUCE_CALLS.incrementAndGet();
			Reduction reduction = reduce(given, schema, data, used, backend);
			given = reduction.kept();
			dropped = reduction.dropped();
		}
		Facts facts = withUsage(facts(schema, given, backend), data, backend);
		return new Prepared(prepsOf(facts, used, backend), facts, dropped);
	}

	/** The rules of the backend in the environments that the facts give, from the memory of the facts when it has them for these properties used. */
	private static Environments prepsOf(Facts facts, Set<Node> used, Reasoner backend) {
		Environments preps;
		synchronized (FACTS) {
			preps = facts.preps.get(used);
		}
		if (preps == null) {
			PREPS_MISSES.incrementAndGet();
			preps = prepare(facts, backend);
			synchronized (FACTS) {
				facts.preps.put(used, preps);
			}
		}
		return preps;
	}

	/**
	 * The identities that were not given to the closure of the schema because their components are reduced, and the pairs of nodes that those components make the same, which the closure would have
	 * (the rules derive them again as statements that {@link #refuseDerivedIdentities} must take for read, not for new).
	 *
	 * @param rootOf the component of each node of a reduced component (its representative), for a backend whose closure has every pair of nodes of a component
	 * @param statements the {@code owl:sameAs} statements of the reduced components, for the other backends: the closure has them (and the inverses of them when the backend reads {@code owl:sameAs} at all: Micro makes it symmetric)
	 * @param withInverses whether the closure has the inverse of each statement
	 */
	private record Dropped(Map<Object, Object> rootOf, Map<Object, Node> termOf, Set<Triple> statements, boolean withInverses) {
		static final Dropped NONE = new Dropped(Map.of(), Map.of(), Set.of(), false);

		/**
		 * Whether the closure of the schema with the identities has {@code u owl:sameAs v}, for a node of a reduced component. With the pairs of the component (the identities of the
		 * component, closed), also the ones that the term of the component has in the facts that were read ({@code read}: the closure without the reduced components) with a node
		 * outside the component, and with the term of another reduced component (the closure of the identities of the whole is an equivalence: review of E08-T130a, W4).
		 */
		boolean has(Node u, Node v, Set<Triple> read) {
			if (!rootOf.isEmpty()) {
				Object ru = rootOf.get(Slicing.key(u));
				Object rv = rootOf.get(Slicing.key(v));
				if (ru != null && ru.equals(rv)) {
					return true;
				}
				if (reduceMutant == 9) {
					return false;
				}
				Node same = NodeFactory.createURI(DecUtils.OWL_NS + "sameAs");
				if (ru != null && rv != null) {
					Node mu = termOf.get(ru);
					Node mv = termOf.get(rv);
					return read.contains(Triple.create(mu, same, mv)) || read.contains(Triple.create(mv, same, mu));
				}
				Object root = ru != null ? ru : rv;
				if (root != null) {
					Node m = termOf.get(root);
					Node w = ru != null ? v : u;
					return read.contains(Triple.create(m, same, w)) || read.contains(Triple.create(w, same, m));
				}
				return false;
			}
			Node same = NodeFactory.createURI(DecUtils.OWL_NS + "sameAs");
			return statements.contains(Triple.create(u, same, v)) || withInverses && statements.contains(Triple.create(v, same, u));
		}
	}

	private record Reduction(List<Triple> kept, Dropped dropped) {
	}

	/**
	 * What the rules of a backend do with {@code owl:sameAs}, from {@link SliceRules#shapes} (C7 of {@code docs/paper/progetto-identita-ridotte.md}).
	 *
	 * @param known every rule that has {@code owl:sameAs} in its body is of a form that the reduction was proved for (symmetry, transitivity, the type {@code owl:Thing}, the copy of the statements of a
	 *        node to the nodes that are the same as it, the equivalences with the two ends typed as classes or properties, the rules of validation); with another form (a rule of the user) nothing is reduced
	 * @param closesPairs the closure has the pair {@code u owl:sameAs v} for every two nodes of a component (the rules of symmetry and of transitivity)
	 * @param readsSameAs some rule has {@code owl:sameAs} in its body (RDFS has none: its closure has no more identities than the ones it is given)
	 */
	record IdentityShapes(boolean known, boolean closesPairs, boolean readsSameAs) {
	}

	private static final Map<Reasoner, IdentityShapes> SHAPES = new WeakHashMap<>();

	/** The forms of the rules that read {@code owl:sameAs}, once for a backend, the nodes of a rule renamed by the order of their first use ({@code v0, v1, ...}) and the terms of the vocabularies, but {@code owl:sameAs} and {@code rdf:type}, as {@code V}. */
	private static final Set<String> SAME_AS_FORMS = Set.of(
		"v0 sameAs v1 => v1 sameAs v0",
		"v0 sameAs v1, v1 sameAs v2 => v0 sameAs v2",
		"v0 sameAs v1 => v0 type V",
		"v0 sameAs v1, notEqual(v0 v1), v1 v2 v3 => v0 v2 v3",
		"v0 sameAs v1, notEqual(v0 v1), v2 v3 v1 => v2 v3 v0",
		"v0 sameAs v1, v0 type V, v1 type V => v0 V v1",
		"v0 sameAs v1, v0 type V => v0 V v1");

	/**
	 * The forms of the rules of a backend that read {@code owl:sameAs}: whether they are the ones that the reduction of the identities is proved for, and what its closure does with the identities.
	 * The rules of validation are accepted by their head (they only derive violations). Memory by backend.
	 *
	 * @param backend the backend
	 * @return the inventory
	 */
	static IdentityShapes identityShapes(Reasoner backend) {
		synchronized (SHAPES) {
			IdentityShapes known = SHAPES.get(backend);
			if (known != null) {
				return known;
			}
		}
		boolean ok = true;
		boolean symmetry = false;
		boolean transitivity = false;
		boolean reads = false;
		for (SliceRules.Shape shape : SliceRules.shapes(backend)) {
			if (!readsSameAs(shape)) {
				continue;
			}
			reads = true;
			if (derivesViolationsOnly(shape)) {
				continue;
			}
			String form = formOf(shape);
			ok &= SAME_AS_FORMS.contains(form);
			symmetry |= form.equals("v0 sameAs v1 => v1 sameAs v0");
			transitivity |= form.equals("v0 sameAs v1, v1 sameAs v2 => v0 sameAs v2");
		}
		IdentityShapes shapes = new IdentityShapes(ok, symmetry && transitivity, reads);
		synchronized (SHAPES) {
			SHAPES.put(backend, shapes);
		}
		return shapes;
	}

	/** Whether a rule has {@code owl:sameAs} as the predicate of an atom of its body. */
	private static boolean readsSameAs(SliceRules.Shape shape) {
		return shape.body().stream().anyMatch(c -> c instanceof TriplePattern t && t.getPredicate().isURI() && t.getPredicate().getURI().equals(DecUtils.OWL_NS + "sameAs"));
	}

	/** Whether a rule of validation: all that it derives is violations. */
	private static boolean derivesViolationsOnly(SliceRules.Shape shape) {
		return shape.head().stream().allMatch(c -> c instanceof TriplePattern t && SliceRules.isRubrik(t.getPredicate()));
	}

	/**
	 * The rules of a backend that read {@code owl:sameAs}, each as the line of text that {@link #identityShapes} tells from the forms that it knows (for the tests: what the backend has, so that a version of
	 * Jena that changes it is noticed); the rules of validation are not in it.
	 *
	 * @param backend the backend
	 * @return the forms
	 */
	static Set<String> identityForms(Reasoner backend) {
		Set<String> forms = new java.util.TreeSet<>();
		for (SliceRules.Shape shape : SliceRules.shapes(backend)) {
			if (readsSameAs(shape) && !derivesViolationsOnly(shape)) {
				forms.add(formOf(shape));
			}
		}
		return forms;
	}

	/** A rule as a line of text, to be told from the forms of {@link #SAME_AS_FORMS}: nodes by their first use, vocabulary terms in the place of the type or of a predicate as {@code V}, builtins by name and arguments. */
	private static String formOf(SliceRules.Shape shape) {
		Map<String, String> names = new HashMap<>();
		StringBuilder text = new StringBuilder();
		String separator = "";
		for (ClauseEntry clause : shape.body()) {
			text.append(separator).append(clauseText(clause, names));
			separator = ", ";
		}
		text.append(" =>");
		for (ClauseEntry clause : shape.head()) {
			text.append(' ').append(clauseText(clause, names));
		}
		return text.toString();
	}

	private static String clauseText(ClauseEntry clause, Map<String, String> names) {
		if (clause instanceof TriplePattern t) {
			return nodeText(t.getSubject(), names) + ' ' + nodeText(t.getPredicate(), names) + ' ' + nodeText(t.getObject(), names);
		}
		if (clause instanceof Functor f) {
			StringBuilder text = new StringBuilder(f.getName()).append('(');
			for (int i = 0; i < f.getArgLength(); i++) {
				text.append(i == 0 ? "" : " ").append(nodeText(f.getArgs()[i], names));
			}
			return text.append(')').toString();
		}
		return clause.toString();
	}

	private static String nodeText(Node node, Map<String, String> names) {
		if (SliceRules.isVariable(node)) {
			return names.computeIfAbsent(node.toString(), k -> "v" + names.size());
		}
		if (node.isURI()) {
			String uri = node.getURI();
			if (uri.equals(DecUtils.OWL_NS + "sameAs")) {
				return "sameAs";
			}
			if (uri.equals(RDF_TYPE)) {
				return "type";
			}
			if (isOfVocabularies(uri) || SliceRules.isRubrik(node)) {
				return "V";
			}
		}
		return node.toString();
	}

	/**
	 * The identities that the schema is closed with, without the components of {@code owl:sameAs} that are copies of one term that no atom of data reads.
	 * A component is reduced if it has exactly one node that is a term (as in {@link #withTerms}), no literal, no {@code owl:differentFrom} at one of its nodes, and in the term of it none of the environments
	 * of the rules, made without the reduced components, has an atom of data, the predicate of a head, a test of the kind of a node or a {@code notEqual} (the environments that the identity adds
	 * to these are the same as the others with the nodes of the component in the place of the term, only in the heads: Lemma 1 of the document). The choice is a fixed point: it starts with every
	 * component that may be reduced and gives back to the closure the ones whose term an environment reads, until none does. A backend with a rule that reads {@code owl:sameAs} in another form does not
	 * come here ({@link #identityShapes}).
	 *
	 * @param given the identities that {@link #withTerms} gives
	 * @param schema the statements of the schema
	 * @param data the statements of the data
	 * @param used the properties that the data use
	 * @param backend the backend
	 * @return the identities that remain, and the ones that the refusal of the identities that the rules derive reads as if the closure had them
	 */
	private static Reduction reduce(List<Triple> given, List<Triple> schema, List<Triple> data, Set<Node> used, Reasoner backend) {
		Set<Object> terms = termsOf(schema, data, used);
		Map<Object, Object> parent = new HashMap<>();
		Set<Object> touchedByDifference = new HashSet<>();
		for (Triple t : given) {
			if (!t.getPredicate().getURI().equals(DecUtils.OWL_NS + "sameAs")) {
				touchedByDifference.add(Slicing.key(t.getSubject()));
				touchedByDifference.add(Slicing.key(t.getObject()));
				continue;
			}
			Object a = root(parent, Slicing.key(t.getSubject()));
			Object b = root(parent, Slicing.key(t.getObject()));
			if (!a.equals(b)) {
				parent.put(a, b);
			}
		}
		Map<Object, List<Object>> members = new HashMap<>();
		for (Object node : new ArrayList<>(parent.keySet())) {
			members.computeIfAbsent(root(parent, node), k -> new ArrayList<>()).add(node);
		}
		Map<Object, Node> candidates = new HashMap<>();
		for (Map.Entry<Object, List<Object>> component : members.entrySet()) {
			Node term = null;
			int count = 0;
			boolean ok = true;
			for (Object member : component.getValue()) {
				// a literal has for key its value, which is not a node
				if (!(member instanceof Node) && reduceMutant != 8 || reduceMutant != 4 && touchedByDifference.contains(member)) {
					ok = false;
					break;
				}
				if (member instanceof Node node && isTerm(node, terms)) {
					count++;
					term = node;
				}
			}
			if (ok && (count == 1 || reduceMutant == 2 && count >= 1)) {
				candidates.put(component.getKey(), term);
			}
		}
		if (candidates.isEmpty()) {
			return new Reduction(given, Dropped.NONE);
		}
		Set<Object> dropped = new HashSet<>(candidates.keySet());
		List<Triple> kept;
		while (true) {
			kept = new ArrayList<>();
			for (Triple t : given) {
				if (!(t.getPredicate().getURI().equals(DecUtils.OWL_NS + "sameAs") && dropped.contains(root(parent, Slicing.key(t.getSubject()))))) {
					kept.add(t);
				}
			}
			if (dropped.isEmpty()) {
				break;
			}
			Environments preps = prepsOf(withUsage(facts(schema, kept, backend), data, backend), used, backend);
			Set<Object> blocked = new HashSet<>();
			for (Object root : dropped) {
				if (reduceMutant != 1 && reads(candidates.get(root), preps)) {
					blocked.add(root);
				}
			}
			if (blocked.isEmpty()) {
				break;
			}
			REDUCE_BLOCKED.addAndGet(blocked.size());
			dropped.removeAll(blocked);
		}
		REDUCE_DROPPED.addAndGet(dropped.size());
		return new Reduction(kept, droppedOf(given, dropped, candidates, members, parent, backend));
	}

	/** What the refusal of the derived identities reads of the reduced components: the pairs of their nodes when the closure of the backend has them all, else their statements. */
	private static Dropped droppedOf(List<Triple> given, Set<Object> dropped, Map<Object, Node> terms, Map<Object, List<Object>> members, Map<Object, Object> parent, Reasoner backend) {
		if (dropped.isEmpty() || reduceMutant == 3) {
			return Dropped.NONE;
		}
		IdentityShapes shapes = identityShapes(backend);
		if (shapes.closesPairs()) {
			Map<Object, Object> rootOf = new HashMap<>();
			Map<Object, Node> termOf = new HashMap<>();
			for (Object root : dropped) {
				termOf.put(root, terms.get(root));
				for (Object node : members.get(root)) {
					rootOf.put(node, root);
				}
			}
			return new Dropped(rootOf, termOf, Set.of(), false);
		}
		Set<Triple> statements = new HashSet<>();
		for (Triple t : given) {
			if (t.getPredicate().getURI().equals(DecUtils.OWL_NS + "sameAs") && dropped.contains(root(parent, Slicing.key(t.getSubject())))) {
				statements.add(t);
			}
		}
		return new Dropped(Map.of(), Map.of(), statements, shapes.readsSameAs());
	}

	/** Whether an environment has the node in an atom of data, as the predicate of a head, in a test of the kind of a node or in a {@code notEqual}: where the node is not only copied by the identity. */
	private static boolean reads(Node m, Environments environments) {
		if (reduceMutant != 10 && environments.discardedByNotEqual().contains(m)) {
			return true;
		}
		for (Prep prep : environments.preps()) {
			for (Pat atom : prep.atoms()) {
				for (Node n : atom.pos()) {
					if (n != null && reduceMutant != 5 && (m.equals(n) || reduceMutant != 12 && insideFunctor(m, n))) {
						return true;
					}
				}
			}
			for (Pat head : prep.heads()) {
				if (m.equals(head.pos()[1]) && reduceMutant != 6) {
					return true;
				}
				// a head with the term as subject and nothing else known: its copy for a node of the component is not told from the statement of the identity that it was made with (Lemma 2)
				if (m.equals(head.pos()[0]) && head.pos()[1] == null && head.pos()[2] == null && reduceMutant != 11) {
					return true;
				}
				if (head.pos()[2] != null && insideFunctor(m, head.pos()[2]) && reduceMutant != 5) {
					return true;
				}
			}
			for (Object[] check : prep.checks()) {
				if (m.equals(value((Node) check[1], prep.env())) && reduceMutant != 7) {
					return true;
				}
			}
			for (Object[] pair : prep.notEqual()) {
				if ((m.equals(value((Node) pair[0], prep.env())) || m.equals(value((Node) pair[1], prep.env()))) && reduceMutant != 7) {
					return true;
				}
			}
		}
		return false;
	}

	/** Whether the node is an argument of the functor that {@link #pat} makes a node of ({@code urn:dec:functor:max:P:1}: the class of the members of a restriction). */
	private static boolean insideFunctor(Node m, Node n) {
		return n.isURI() && n.getURI().startsWith("urn:dec:functor:") && n.getURI().contains(m.toString().replace(" ", "_"));
	}

	/** The nodes that a guard may read: the ones that the schema mentions, the properties that the data use and the classes that the data type with (by {@link Slicing#key}). */
	private static Set<Object> termsOf(List<Triple> schema, List<Triple> data, Set<Node> used) {
		Set<Object> terms = new HashSet<>();
		for (Triple t : schema) {
			terms.add(Slicing.key(t.getSubject()));
			terms.add(Slicing.key(t.getObject()));
		}
		for (Node predicate : used) {
			terms.add(Slicing.key(predicate));
		}
		for (Triple t : data) {
			if (t.getPredicate().isURI() && t.getPredicate().getURI().equals(RDF_TYPE)) {
				terms.add(Slicing.key(t.getObject()));
			}
		}
		return terms;
	}

	private static boolean isTerm(Object node, Set<Object> terms) {
		return terms.contains(node) || node instanceof Node n && n.isURI() && isOfVocabularies(n.getURI());
	}

	/**
	 * The identities of the data that the schema is closed with: the ones of the components of identities (the nodes that {@code owl:sameAs} and {@code owl:differentFrom} put together, through
	 * the nodes that they have in common) that have a node that a guard may read: a node that the schema mentions, a property that the data use, a class that the data type with, a node of the vocabularies.
	 * An identity of a component that has none is not given to the closure. The closure of the schema with it only says things of nodes that no statement of the schema names, that are not
	 * the predicate of a statement and are not the class of a typing: an equality rule copies the statements of a node to the nodes that are the same as it, and these nodes have none that a guard reads;
	 * the guards that read an identity ({@code (?X rdf:type rdf:Property)}, the equivalences of classes and properties) are on the nodes that are classes and properties, and a chain of identities that
	 * ends in one has one in its component. The identities of the data are in the pool in any case: it is where the rules tie the statements of the nodes they say are the same. What the closure
	 * of the schema does not have is a fact on nodes of no term, which no environment can use: the environments are the same ({@code SliceLinksIdentitiesTest}). A closure that costs 8-12 times
	 * more in OWL Mini and Full with 46 identities of the data between works does not need them.
	 */
	private static List<Triple> withTerms(List<Triple> identities, List<Triple> schema, List<Triple> data, Set<Node> used) {
		if (identities.isEmpty()) {
			return identities;
		}
		if (identityMutant == 1) {
			return new ArrayList<>();
		}
		Set<Object> terms = termsOf(schema, data, used);
		// the components of the identities, by union-find over the nodes
		Map<Object, Object> parent = new HashMap<>();
		for (Triple t : identities) {
			Object a = root(parent, Slicing.key(t.getSubject()));
			Object b = root(parent, Slicing.key(t.getObject()));
			if (!a.equals(b)) {
				parent.put(a, b);
			}
		}
		if (identityMutant == 2) {
			List<Triple> own = new ArrayList<>();
			for (Triple t : identities) {
				if (terms.contains(Slicing.key(t.getSubject())) || terms.contains(Slicing.key(t.getObject()))) {
					own.add(t);
				}
			}
			return own;
		}
		Set<Object> read = new HashSet<>();
		for (Object node : new ArrayList<>(parent.keySet())) {
			if (isTerm(node, terms)) {
				read.add(root(parent, node));
			}
		}
		List<Triple> kept = new ArrayList<>();
		for (Triple t : identities) {
			if (read.contains(root(parent, Slicing.key(t.getSubject())))) {
				kept.add(t);
			}
		}
		return kept;
	}

	private static boolean isOfVocabularies(String uri) {
		return uri.startsWith(DecUtils.RDF_NS) || uri.startsWith(DecUtils.RDFS_NS) || uri.startsWith(DecUtils.OWL_NS);
	}

	private static Object root(Map<Object, Object> parent, Object node) {
		Object at = node;
		while (true) {
			Object up = parent.putIfAbsent(at, at);
			if (up == null || up.equals(at)) {
				break;
			}
			at = up;
		}
		return at;
	}

	/** The rules of the backend in each of the environments that their guards have in the facts: the data atoms and the heads, as patterns. */
	private static Environments prepare(Facts facts, Reasoner backend) {
		List<Prep> preps = new ArrayList<>();
		Set<Node> discarded = new HashSet<>();
		Set<String> seen = new HashSet<>();
		int environments = 0;
		for (SliceRules.Shape shape : SliceRules.shapes(backend)) {
			List<TriplePattern> guards = new ArrayList<>();
			List<Object[]> atoms = new ArrayList<>();
			List<Object[]> notEqual = new ArrayList<>();
			List<Object[]> checks = new ArrayList<>();
			for (ClauseEntry clause : shape.body()) {
				if (clause instanceof TriplePattern t) {
					if (SliceRules.isSchemaAtom(t)) {
						if (!isFlag(t)) {
							guards.add(t);
						}
					} else {
						atoms.add(new Object[] { t.getSubject(), t.getPredicate(), t.getObject() });
					}
				} else if (clause instanceof Functor f) {
					if (KIND_TESTS.contains(f.getName()) && f.getArgs().length == 1) {
						checks.add(new Object[] { f.getName(), f.getArgs()[0] });
					} else if (f.getName().equals("noValue") && f.getArgs().length >= 2 && !SliceRules.isRubrik(f.getArgs()[1])) {
						atoms.add(new Object[] { f.getArgs()[0], f.getArgs()[1], f.getArgs().length > 2 ? f.getArgs()[2] : null });
					} else if (readCounts && f.getName().equals("countLiteralValues") && f.getArgs().length >= 2) {
						// the builtin counts the values of ?P of ?X in the graph: they are read, though no atom of the body names them
						atoms.add(new Object[] { f.getArgs()[0], f.getArgs()[1], null });
					} else if (f.getName().equals("notEqual") && f.getArgs().length == 2) {
						notEqual.add(new Object[] { f.getArgs()[0], f.getArgs()[1] });
					}
				}
			}
			if (atoms.isEmpty()) {
				continue;
			}
			boolean violation = shape.head().stream().anyMatch(c -> c instanceof TriplePattern t && SliceRules.isRubrik(t.getPredicate()) && t.getPredicate().getURI().endsWith("violation"));
			List<Map<String, Node>> envs = new ArrayList<>();
			environments(guards, new HashMap<>(), facts, envs);
			for (Map<String, Node> env : envs) {
				if (!distinct(notEqual, env)) {
					for (Object[] pair : notEqual) {
						Node a = value((Node) pair[0], env);
						Node b = value((Node) pair[1], env);
						if (a != null && b != null && same(a, b)) {
							discarded.add(a);
						}
					}
					continue;
				}
				if (++environments > MAX_ENVIRONMENTS) {
					throw new TooWide("more than " + MAX_ENVIRONMENTS + " ways to match the guards of the rules");
				}
				List<Pat> pats = new ArrayList<>();
				for (Object[] atom : atoms) {
					pats.add(pat((Node) atom[0], (Node) atom[1], (Node) atom[2], env));
				}
				List<Pat> heads = new ArrayList<>();
				for (ClauseEntry clause : shape.head()) {
					if (clause instanceof TriplePattern t && !SliceRules.isSchemaAtom(t) && !SliceRules.isRubrik(t.getPredicate())) {
						heads.add(pat(t.getSubject(), t.getPredicate(), t.getObject(), env));
					}
				}
				StringBuilder key = new StringBuilder(shape.name());
				pats.forEach(p -> key.append('|').append(p.key()));
				checks.forEach(c -> key.append('#').append(c[0]).append(value((Node) c[1], env)));
				heads.forEach(p -> key.append('>').append(p.key()));
				if (seen.add(key.toString())) {
					preps.add(new Prep(shape.name(), pats, heads, notEqual, env, checks, violation));
				}
			}
		}
		return new Environments(preps, discarded);
	}

	private static boolean isFlag(TriplePattern t) {
		return SliceRules.isValidationFlag(t);
	}

	private static boolean distinct(List<Object[]> notEqual, Map<String, Node> env) {
		for (Object[] pair : notEqual) {
			Node a = value((Node) pair[0], env);
			Node b = value((Node) pair[1], env);
			if (a != null && b != null && same(a, b)) {
				return false;
			}
		}
		return true;
	}

	private static Node value(Node node, Map<String, Node> env) {
		return SliceRules.isVariable(node) ? env.get(node.toString()) : node;
	}

	private static Pat pat(Node s, Node p, Node o, Map<String, Node> env) {
		Node[] pos = new Node[3];
		String[] origin = new String[3];
		Node[] given = { s, p, o };
		for (int r = 0; r < 3; r++) {
			Node node = given[r];
			if (node == null) {
				continue;
			}
			if (SliceRules.isVariable(node)) {
				origin[r] = node.toString();
				pos[r] = env.get(origin[r]);
			} else if (node.isLiteral() && node.getLiteralValue() instanceof Functor functor) {
				// the class of the members of a restriction, {@code max(?P 1)}: one node for the functor with its arguments, if the environment gives them, else any
				StringBuilder name = new StringBuilder("urn:dec:functor:").append(functor.getName());
				boolean known = true;
				for (Node arg : functor.getArgs()) {
					Node value = SliceRules.isVariable(arg) ? env.get(arg.toString()) : arg;
					known &= value != null;
					name.append(':').append(value);
				}
				pos[r] = known ? NodeFactory.createURI(name.toString().replace(" ", "_")) : null;
			} else {
				pos[r] = node;
			}
		}
		return new Pat(pos, origin);
	}

	// ---- the guards: the schema closed, and its restrictions ----

	/**
	 * The schema closed by the backend, with the identities that the data state: a rule reads a guard of the schema that an identity gives (p sameAs q, with p a property, makes p equivalent
	 * to q, and a rule of sub-properties reads it), which is not a fact of the schema alone.
	 */
	private static Facts facts(List<Triple> schema, List<Triple> identities, Reasoner backend) {
		Set<Triple> key = new HashSet<>(schema);
		key.addAll(identities);
		FACTS_CALLS.incrementAndGet();
		KEYS_SEEN.add(key.hashCode());
		Map<Set<Triple>, FutureTask<Facts>> known;
		FutureTask<Facts> task;
		FutureTask<Facts> mine = null;
		synchronized (FACTS) {
			known = FACTS.computeIfAbsent(backend, k -> memory(6));
			task = known.get(key);
			if (task == null) {
				FACTS_MISSES.incrementAndGet();
				mine = new FutureTask<>(() -> {
					long began = System.nanoTime();
					try {
						return close(schema, identities, backend);
					} finally {
						CLOSE_NANOS.addAndGet(System.nanoTime() - began);
					}
				});
				known.put(key, mine);
				task = mine;
			}
		}
		if (mine != null) {
			mine.run();
		}
		long asked = mine == null && !task.isDone() ? System.nanoTime() : 0;
		boolean interrupted = false;
		try {
			while (true) {
				try {
					return task.get();
				} catch (InterruptedException e) {
					interrupted = true;
				} catch (ExecutionException e) {
					if (mine != null) {
						synchronized (FACTS) {
							known.remove(key, mine);
						}
					}
					if (e.getCause() instanceof RuntimeException r) {
						throw r;
					}
					if (e.getCause() instanceof Error r) {
						throw r;
					}
					throw new IllegalStateException(e.getCause());
				}
			}
		} finally {
			if (asked != 0) {
				WAITED.get()[0] += System.nanoTime() - asked;
				WAIT_NANOS.addAndGet(System.nanoTime() - asked);
			}
			if (interrupted) {
				Thread.currentThread().interrupt();
			}
		}
	}

	/**
	 * The closure of a schema with identities by the backend, and its restrictions: a function of the three arguments only (the backend is bound to a graph of its own, which nothing else sees), and a
	 * {@link Facts} that nothing changes once it is returned (the future that publishes it gives the threads that read it what was written before).
	 */
	private static Facts close(List<Triple> schema, List<Triple> identities, Reasoner backend) {
		Facts facts = new Facts();
		Graph graph = GraphFactory.createDefaultGraph();
		schema.forEach(graph::add);
		identities.forEach(graph::add);
		long began = System.nanoTime();
		for (Triple t : backend.bind(graph).find(Node.ANY, Node.ANY, Node.ANY).toList()) {
			facts.all.add(t);
			facts.byPredicate.computeIfAbsent(t.getPredicate(), k -> new ArrayList<>()).add(t);
		}
		CLOSE_FIND_NANOS.addAndGet(System.nanoTime() - began);
		CLOSE_IN.addAndGet(schema.size() + identities.size());
		CLOSE_OUT.addAndGet(facts.all.size());
		began = System.nanoTime();
		restrictions(schema, facts);
		CLOSE_RESTR_NANOS.addAndGet(System.nanoTime() - began);
		began = System.nanoTime();
		functorClosure(facts, backend);
		CLOSE_FUNCTOR_NANOS.addAndGet(System.nanoTime() - began);
		return facts;
	}

	/**
	 * The facts that the data give to a guard: the class of the vocabularies that a rule gives to a node from the way a statement uses it ({@link SliceRules#crossDerivedVocabulary}:
	 * for the OWL backends, {@code rdf:Property} for a term used as a predicate), which equality3 reads as a guard ({@code (?X rdf:type rdf:Property)}). The facts of the schema are not changed.
	 */
	private static Facts withUsage(Facts schema, List<Triple> data, Reasoner backend) {
		Node property = NodeFactory.createURI(DecUtils.RDF_NS + "Property");
		if (!SliceRules.crossDerivedVocabulary(backend).contains(property.getURI())) {
			return schema;
		}
		Set<Node> used = new HashSet<>();
		for (Triple t : data) {
			used.add(t.getPredicate());
		}
		synchronized (FACTS) {
			Facts known = schema.usage.get(used);
			if (known != null) {
				return known;
			}
		}
		Facts facts = new Facts();
		facts.all.addAll(schema.all);
		schema.byPredicate.forEach((k, v) -> facts.byPredicate.put(k, new ArrayList<>(v)));
		facts.functors.addAll(schema.functors);
		Node type = NodeFactory.createURI(RDF_TYPE);
		for (Node predicate : used) {
			Triple usage = Triple.create(predicate, type, property);
			facts.all.add(usage);
			facts.byPredicate.computeIfAbsent(type, k -> new ArrayList<>()).add(usage);
		}
		synchronized (FACTS) {
			schema.usage.put(used, facts);
		}
		return facts;
	}

	/**
	 * The functors that the rules derive from the ones of the restrictions (a cardinality is a minimum and a maximum, and so on): the rules whose body is about the schema alone and whose head says a
	 * functor, applied until they give nothing new.
	 */
	private static void functorClosure(Facts facts, Reasoner backend) {
		Set<String> known = new HashSet<>();
		for (Object[] f : facts.functors) {
			known.add(Arrays.toString(f));
		}
		for (int round = 0; round < 6; round++) {
			boolean grew = false;
			for (SliceRules.Shape shape : SliceRules.shapes(backend)) {
				List<TriplePattern> guards = new ArrayList<>();
				List<TriplePattern> heads = new ArrayList<>();
				boolean onlySchema = true;
				for (ClauseEntry clause : shape.body()) {
					if (clause instanceof TriplePattern t) {
						if (SliceRules.isSchemaAtom(t)) {
							if (!isFlag(t)) {
								guards.add(t);
							}
						} else {
							onlySchema = false;
						}
					}
				}
				for (ClauseEntry clause : shape.head()) {
					if (clause instanceof TriplePattern t && t.getObject().isLiteral() && t.getObject().getLiteralValue() instanceof Functor) {
						heads.add(t);
					}
				}
				if (!onlySchema || heads.isEmpty()) {
					continue;
				}
				List<Map<String, Node>> envs = new ArrayList<>();
				environments(guards, new HashMap<>(), facts, envs);
				for (Map<String, Node> env : envs) {
					for (TriplePattern head : heads) {
						Functor functor = (Functor) head.getObject().getLiteralValue();
						Node subject = value(head.getSubject(), env);
						Node on = functor.getArgs().length == 2 ? value(functor.getArgs()[0], env) : null;
						Node arg = functor.getArgs().length == 2 ? value(functor.getArgs()[1], env) : null;
						if (subject != null && on != null && arg != null && head.getPredicate().isURI()) {
							Object[] fact = { subject, head.getPredicate().getURI(), functor.getName(), on, arg };
							if (known.add(Arrays.toString(fact))) {
								facts.functors.add(fact);
								grew = true;
							}
						}
					}
				}
			}
			if (!grew) {
				break;
			}
		}
	}

	/** The functors of the restrictions: for each class below a restriction (or equivalent to one), {@code some(P D)}, {@code all}, {@code min}, {@code max}, {@code card}, {@code hasValue}. */
	private static void restrictions(List<Triple> schema, Facts facts) {
		Map<Node, Node> property = new HashMap<>();
		Map<Node, List<Object[]>> parts = new HashMap<>();
		for (Triple t : schema) {
			String p = t.getPredicate().isURI() ? t.getPredicate().getURI() : "";
			if (p.equals(DecUtils.OWL_NS + "onProperty")) {
				property.put(t.getSubject(), t.getObject());
			} else if (p.startsWith(DecUtils.OWL_NS)) {
				String name = switch (p.substring(DecUtils.OWL_NS.length())) {
					case "someValuesFrom" -> "some";
					case "allValuesFrom" -> "all";
					case "minCardinality" -> "min";
					case "maxCardinality" -> "max";
					case "cardinality" -> "card";
					case "hasValue" -> "hasValue";
					default -> null;
				};
				if (name != null) {
					parts.computeIfAbsent(t.getSubject(), k -> new ArrayList<>()).add(new Object[] { name, t.getObject() });
				}
			}
		}
		// the restriction itself is equivalent to its functor (what the rules of restrictions say of it)
		for (Map.Entry<Node, List<Object[]>> e : parts.entrySet()) {
			Node on = property.get(e.getKey());
			for (Object[] part : e.getValue()) {
				if (on != null) {
					facts.functors.add(new Object[] { e.getKey(), EQUIVALENT, part[0], on, part[1] });
				}
			}
		}
		for (Triple t : facts.all) {
			String p = t.getPredicate().isURI() ? t.getPredicate().getURI() : "";
			if ((p.equals(SUB_CLASS) || p.equals(EQUIVALENT)) && parts.containsKey(t.getObject())) {
				for (Object[] part : parts.get(t.getObject())) {
					Node on = property.get(t.getObject());
					if (on != null) {
						facts.functors.add(new Object[] { t.getSubject(), p, part[0], on, part[1] });
					}
				}
			}
		}
	}

	private static void environments(List<TriplePattern> guards, Map<String, Node> env, Facts facts, List<Map<String, Node>> out) {
		if (guards.isEmpty()) {
			out.add(env);
			if (out.size() > MAX_ENVIRONMENTS) {
				throw new TooWide("more than " + MAX_ENVIRONMENTS + " ways to match the guards of a rule");
			}
			return;
		}
		// the guard with the most nodes known goes first
		int best = 0;
		int bestKnown = -1;
		for (int i = 0; i < guards.size(); i++) {
			TriplePattern g = guards.get(i);
			int known = 0;
			for (Node node : new Node[] { g.getSubject(), g.getPredicate(), g.getObject() }) {
				if (!SliceRules.isVariable(node) || env.containsKey(node.toString())) {
					known++;
				}
			}
			if (known > bestKnown) {
				bestKnown = known;
				best = i;
			}
		}
		TriplePattern guard = guards.get(best);
		List<TriplePattern> rest = new ArrayList<>(guards);
		rest.remove(best);
		List<Map<String, Node>> matches = new ArrayList<>();
		match(guard, env, facts, matches);
		for (Map<String, Node> next : matches) {
			environments(rest, next, facts, out);
		}
	}

	private static void match(TriplePattern guard, Map<String, Node> env, Facts facts, List<Map<String, Node>> out) {
		Node object = guard.getObject();
		if (object.isLiteral() && object.getLiteralValue() instanceof Functor functor) {
			String predicate = guard.getPredicate().isURI() ? guard.getPredicate().getURI() : "";
			for (Object[] fact : facts.functors) {
				if (fact[1].equals(predicate) && fact[2].equals(functor.getName()) && functor.getArgs().length == 2) {
					Map<String, Node> next = new HashMap<>(env);
					if (unify(guard.getSubject(), (Node) fact[0], next) && unify(functor.getArgs()[0], (Node) fact[3], next) && unify(functor.getArgs()[1], (Node) fact[4], next)) {
						out.add(next);
					}
				}
			}
			return;
		}
		Node predicate = guard.getPredicate();
		Node bound = SliceRules.isVariable(predicate) ? env.get(predicate.toString()) : predicate;
		List<Triple> candidates = bound != null ? facts.byPredicate.getOrDefault(bound, List.of()) : facts.all;
		for (Triple t : candidates) {
			Map<String, Node> next = new HashMap<>(env);
			if (unify(guard.getSubject(), t.getSubject(), next) && unify(predicate, t.getPredicate(), next) && unify(object, t.getObject(), next)) {
				out.add(next);
			}
		}
	}

	private static boolean unify(Node pattern, Node fact, Map<String, Node> env) {
		if (SliceRules.isVariable(pattern)) {
			Node bound = env.get(pattern.toString());
			if (bound == null) {
				env.put(pattern.toString(), fact);
				return true;
			}
			return same(bound, fact);
		}
		return same(pattern, fact);
	}

	private static boolean same(Node a, Node b) {
		return a.equals(b) || a.isLiteral() && b.isLiteral() && a.sameValueAs(b);
	}

	// ---- the pool of statements, the virtual ones, the ties ----

	private void add(Node[] nodes, int[] srcs) {
		Entry entry = new Entry(nodes, srcs, pool.size());
		pool.add(entry);
		for (int r = 0; r < 3; r++) {
			if (nodes[r] == null) {
				unknown[r].add(entry);
			} else {
				index[r].computeIfAbsent(nodes[r], k -> new ArrayList<>()).add(entry);
			}
		}
	}

	/**
	 * The entries that may match a pattern, in the order of the pool: of the places of the pattern that are known, the one whose list is the shortest (the entries that have the node there, and the ones
	 * that do not know that place); a literal is looked for by its value only when it is all that is known; all the pool when nothing is. Every list has all the entries that match the pattern, so what
	 * the choice changes is how many are looked at ({@link #matches} is the filter), not which ones match; and the entries are always in the order of the pool (an entry that does not know the
	 * place is put where it was added), so the order in which the instances of a rule are visited does not depend on the place that was chosen. The list may be the index itself: the callers read the entries that
	 * it has when they ask (the ones that they add while they read are for the next time).
	 */
	private List<Entry> candidates(Pat atom) {
		if (!shortestCandidates) {
			return firstKnownCandidates(atom);
		}
		int best = -1;
		long cost = Long.MAX_VALUE;
		for (int r : new int[] { 1, 0, 2 }) {
			Node known = atom.pos()[r];
			if (known != null && !known.isLiteral()) {
				List<Entry> found = index[r].get(known);
				long size = (found == null ? 0 : found.size()) + (long) unknown[r].size();
				if (size < cost) {
					cost = size;
					best = r;
				}
			}
		}
		if (best < 0) {
			List<Entry> list = firstKnownCandidates(atom);
			if (list != pool) {
				// a literal known: the entries of the same value too, which the index has under other forms; in the order of the pool
				list.sort(java.util.Comparator.comparingInt(e -> e.id));
			}
			return list;
		}
		List<Entry> found = index[best].getOrDefault(atom.pos()[best], List.of());
		List<Entry> blind = unknown[best];
		if (blind.isEmpty()) {
			return found;
		}
		Map<String, int[]> watching = stats;
		if (watching != null) {
			watching.computeIfAbsent(MERGED, k -> new int[1])[0]++;
		}
		List<Entry> merged = new ArrayList<>(found.size() + blind.size());
		int i = 0;
		int j = 0;
		while (i < found.size() || j < blind.size()) {
			merged.add(j >= blind.size() || i < found.size() && found.get(i).id < blind.get(j).id ? found.get(i++) : blind.get(j++));
		}
		return merged;
	}

	/** What {@link #candidates} was before E08-T076a: by the predicate, else the subject, else the object, else all; the entries of the place first, then the ones that do not know it. */
	private List<Entry> firstKnownCandidates(Pat atom) {
		for (int r : new int[] { 1, 0, 2 }) {
			Node known = atom.pos()[r];
			if (known != null) {
				List<Entry> out = new ArrayList<>(index[r].getOrDefault(known, List.of()));
				out.addAll(unknown[r]);
				if (known.isLiteral()) {
					// a literal is indexed by its lexical form: the ones that are the same value may have another
					for (Map.Entry<Node, List<Entry>> e : index[r].entrySet()) {
						if (e.getKey().isLiteral() && !e.getKey().equals(known) && e.getKey().sameValueAs(known)) {
							out.addAll(e.getValue());
						}
					}
				}
				return out;
			}
		}
		return pool;
	}

	private static boolean matches(Pat atom, Entry entry) {
		for (int r = 0; r < 3; r++) {
			Node known = atom.pos()[r];
			if (known != null && entry.n[r] != null && !same(known, entry.n[r])) {
				return false;
			}
		}
		return true;
	}

	private void run(List<Prep> preps, Set<Node> schemaTerms) {
		for (int i = 0; i < data.size(); i++) {
			Triple t = data.get(i);
			add(new Node[] { t.getSubject(), t.getPredicate(), t.getObject() }, new int[] { i });
		}
		// the rules in each environment, over and over until nothing is derived: the statements that their heads give are read by the next time
		List<Prep> connected = new ArrayList<>();
		List<Prep> apart = new ArrayList<>();
		for (Prep prep : preps) {
			if (components(prep.atoms()) > 1) {
				apart.add(prep);
			} else {
				connected.add(prep);
			}
		}
		// recorded ties: the instances of the disjointness of two classes are read one by one when they are not too many, so that the rules that read what they derive (the difference of two
		// nodes) have the sources of the difference, and a bridge can be copied instead of tied; else, and when the ties are made at once, it is one tie of all (see cartesian)
		List<Prep> instanced = new ArrayList<>();
		List<Prep> whole = new ArrayList<>();
		for (Prep prep : apart) {
			// instance by instance whenever the pairs are not too many, whether the ties are recorded or not, so that the statement of difference that an instance has is read by the rules that read it
			(edges != null || instancesAlways ? instanced : whole).add(prep);
		}
		for (int pass = 0;; pass++) {
			if (pass > MAX_PASSES) {
				throw new TooWide("the rules still derive new statements after " + MAX_PASSES + " passes");
			}
			int before = virtual;
			for (Prep prep : connected) {
				matched = 0;
				enumerate(prep, new ArrayList<>(prep.atoms()), new HashMap<>(), new ArrayList<>());
			}
			for (Prep prep : instanced) {
				if (product(prep) <= MAX_PAIRS) {
					matched = 0;
					enumerate(prep, new ArrayList<>(prep.atoms()), new HashMap<>(), new ArrayList<>());
				}
			}
			if (virtual == before) {
				break;
			}
		}
		// the atoms that share nothing read the statements that the others derived too (the instances of a class by an equivalence)
		for (Prep prep : whole) {
			cartesian(prep);
		}
		for (Prep prep : instanced) {
			if (product(prep) > MAX_PAIRS) {
				cartesian(prep);
			}
		}
	}

	/** How many ways there are to match all the atoms of a body that share nothing, one after the other, in the pool as it is. */
	private long product(Prep prep) {
		long product = 1;
		for (Pat atom : prep.atoms()) {
			long count = 0;
			for (Entry e : candidates(atom)) {
				if (matches(atom, e)) {
					count++;
				}
			}
			product = Math.min(product * count, Long.MAX_VALUE / 2);
		}
		return product;
	}

	private int matched;

	/**
	 * An identity that the rules derive between two terms that are used as classes or properties (or are terms of the schema) is a guard that the schema alone does not give (the guards are read in
	 * the schema closed with the identities that are stated): the graph is not cut.
	 *
	 * <p>Unless the guards read it already (for a validation: {@code read} is the facts, the schema closed with the identities of the data) and the data do not use its ends as a
	 * predicate or a class. The rules derive it again as a virtual statement (the virtual statements are not told from the stated ones), but the graph states it, or the schema closed with the
	 * identities that it states gives it (symmetry, transitivity), so a guard that reads it reads it in the cut as in the whole, with everything that the backend derives from it and the schema.
	 * The closed core of a world has the identities that Full makes for the members of its enumerations ({@code _:b owl:sameAs CharlesV}), and every union of such cores was refused for them (the
	 * section 11 of {@code docs/paper/diagnosi-costo-slice.md}). What the closure of the schema does not have is what the data add to a node by the way they use it: a term used as a predicate is a
	 * property, and equality3 reads it as a guard ({@link #withUsage}, which adds the typing after the closure), so an identity of two predicates stays refused whatever the facts say
	 * ({@code SlicedValidationCounterexamplesTest}, C22), and so does one of a class that the data type with. An identity that the union derives and no part has is not in the facts: refused as before.
	 *
	 * @param schemaTerms the nodes that the statements of the schema have as subject or object
	 * @param read the facts that the guards read, or null when the identities that they have are not told from the new ones
	 * @param dropped the identities of the components that were reduced ({@link #reduce}), which the closure of the schema was not given and would have: read as the facts are
	 */
	private void refuseDerivedIdentities(Set<Node> schemaTerms, Facts read, Dropped dropped) {
		if (!refuseDerived) {
			return;
		}
		Set<Triple> readIdentities = new HashSet<>();
		if (read != null) {
			readIdentities.addAll(read.byPredicate.getOrDefault(NodeFactory.createURI(DecUtils.OWL_NS + "sameAs"), List.of()));
		}
		Set<Node> used = new HashSet<>();
		for (Entry e : pool) {
			if (e.id < data.size()) {
				Triple t = data.get(e.srcs[0]);
				used.add(t.getPredicate());
				if (t.getPredicate().isURI() && t.getPredicate().getURI().equals(RDF_TYPE)) {
					used.add(t.getObject());
				}
			}
		}
		Set<Node> terms = new HashSet<>(schemaTerms);
		terms.addAll(used);
		for (int i = data.size(); i < pool.size(); i++) {
			Entry e = pool.get(i);
			if (e.n[1] != null && e.n[1].isURI() && e.n[1].getURI().equals(DecUtils.OWL_NS + "sameAs") && !(e.n[0] != null && e.n[0].equals(e.n[2]))) {
				if (e.n[0] != null && e.n[2] != null && !used.contains(e.n[0]) && !used.contains(e.n[2]) && (readIdentities.contains(Triple.create(e.n[0], e.n[1], e.n[2])) || read != null && dropped.has(e.n[0], e.n[2], readIdentities))) {
					continue;
				}
				for (Node end : new Node[] { e.n[0], e.n[2] }) {
					// the terms of the vocabularies are the language of the rules, which the closed cores say things of (the property owl:inverseOf is symmetric): not the ones the data use
					if (end != null && terms.contains(end) && !(end.isURI() && (end.getURI().startsWith(DecUtils.RDF_NS) || end.getURI().startsWith(DecUtils.RDFS_NS) || end.getURI().startsWith(DecUtils.OWL_NS)))) {
						throw new TooWide("the rules derive an identity of " + end + ", a term used as a class or a property");
					}
				}
			}
		}
	}

	/** The number of parts that the atoms of a body fall in when the ones that share a variable are put together. */
	private static int components(List<Pat> atoms) {
		int n = atoms.size();
		int[] component = new int[n];
		Arrays.setAll(component, i -> i);
		for (int i = 0; i < n; i++) {
			for (int j = i + 1; j < n; j++) {
				if (shares(atoms.get(i), atoms.get(j))) {
					component[find(component, i)] = find(component, j);
				}
			}
		}
		Set<Integer> roots = new HashSet<>();
		for (int i = 0; i < n; i++) {
			roots.add(find(component, i));
		}
		return roots.size();
	}

	private static boolean shares(Pat a, Pat b) {
		for (String origin : a.origin()) {
			if (origin != null && Arrays.asList(b.origin()).contains(origin)) {
				return true;
			}
		}
		return false;
	}

	/** Atoms that share nothing, as the two typings of the disjointness of two classes: every statement of one is tied to every statement of the other. */
	private void cartesian(Prep prep) {
		String key = "cartesian" + prep.rule() + prep.atoms().stream().map(Pat::key).toList();
		if (!seenItems.add(key)) {
			return;
		}
		Set<Integer> sources = new LinkedHashSet<>();
		boolean every = true;
		for (Pat atom : prep.atoms()) {
			boolean mine = false;
			boolean typing = atom.pos()[1] != null && atom.pos()[1].isURI() && atom.pos()[1].getURI().equals(RDF_TYPE);
			for (Entry e : candidates(atom)) {
				if (matches(atom, e)) {
					mine = true;
					for (int src : e.srcs) {
						sources.add(src);
					}
					if (tieNodes) {
						// the node that an entry is about has statements of its own in the group of its subject, which may not be the group of the statements that give it the typing (a type by derivation, from a
						// statement of another group): tied too, so that the rules that read what the instances of the two atoms derive (a difference) find all the statements of the nodes
						for (int place = 0; place < 3; place += 2) {
							Node node = e.n[place];
							if (node != null && !node.isLiteral() && (place == 0 || !typing)) {
								int own = ownStatement(node);
								if (own >= 0) {
									sources.add(own);
								}
							}
						}
					}
				}
			}
			every &= mine;
		}
		if (every) {
			tieAll(sources.stream().mapToInt(Integer::intValue).toArray(), prep.rule() + "|disjoint classes", prep.violation());
		}
	}

	/** The first statement of the data that has the node as subject, or -1: the statements of one subject are one group, so one of them stands for all. */
	private int ownStatement(Node node) {
		if (firstOfSubject == null) {
			firstOfSubject = new HashMap<>();
			for (int i = 0; i < data.size(); i++) {
				firstOfSubject.putIfAbsent(Slicing.key(data.get(i).getSubject()), i);
			}
		}
		return firstOfSubject.getOrDefault(Slicing.key(node), -1);
	}

	private Map<Object, Integer> firstOfSubject;

	private final Set<String> seenItems = new HashSet<>();

	/**
	 * Matches the atoms of a body one after the other against the pool, the atom with the most nodes known first; each way to match all of them is an instance of the rule: its statements are
	 * tied, and its head gives a virtual statement. A statement whose node is not known matches any node.
	 */
	private void enumerate(Prep prep, List<Pat> remaining, Map<String, Node> bind, List<Entry> chosen) {
		if (remaining.isEmpty()) {
			complete(prep, bind, chosen);
			return;
		}
		if (++matched > MAX_MATCHES) {
			throw new TooWide("more than " + MAX_MATCHES + " ways to match the body of the rule " + prep.rule());
		}
		int best = 0;
		int bestKnown = -1;
		for (int k = 0; k < remaining.size(); k++) {
			int known = 0;
			Pat atom = remaining.get(k);
			for (int r = 0; r < 3; r++) {
				if (atom.pos()[r] != null || atom.origin()[r] != null && bind.containsKey(atom.origin()[r])) {
					known += r == 1 ? 3 : 2;
				}
			}
			if (known > bestKnown) {
				bestKnown = known;
				best = k;
			}
		}
		Pat atom = remaining.get(best);
		List<Pat> rest = new ArrayList<>(remaining);
		rest.remove(best);
		Node[] now = new Node[3];
		for (int r = 0; r < 3; r++) {
			now[r] = atom.pos()[r] != null ? atom.pos()[r] : atom.origin()[r] != null ? bind.get(atom.origin()[r]) : null;
		}
		Pat effective = new Pat(now, atom.origin());
		List<Entry> list = candidates(effective);
		for (int i = 0, size = list.size(); i < size; i++) {
			Entry e = list.get(i);
			if (!matches(effective, e)) {
				continue;
			}
			Map<String, Node> next = bind;
			boolean copied = false;
			boolean consistent = true;
			for (int r = 0; r < 3 && consistent; r++) {
				String origin = atom.origin()[r];
				if (origin != null && now[r] == null && e.n[r] != null) {
					Node before = next.get(origin);
					if (before == null) {
						if (!copied) {
							next = new HashMap<>(bind);
							copied = true;
						}
						next.put(origin, e.n[r]);
					} else {
						consistent = same(before, e.n[r]);
					}
				}
			}
			if (consistent) {
				chosen.add(e);
				enumerate(prep, rest, next, chosen);
				chosen.remove(chosen.size() - 1);
			}
		}
	}

	/** The tests of a body that say what a node is, which are read where the node is known: an instance that fails one does not fire. */
	private static final Set<String> KIND_TESTS = Set.of("isLiteral", "notLiteral", "isBNode", "notBNode");

	private static boolean passes(Prep prep, Map<String, Node> bind) {
		for (Object[] check : prep.checks()) {
			Node arg = (Node) check[1];
			Node node = SliceRules.isVariable(arg) ? bind.getOrDefault(arg.toString(), prep.env().get(arg.toString())) : arg;
			if (node == null) {
				continue;
			}
			boolean ok = switch ((String) check[0]) {
				case "isLiteral" -> node.isLiteral();
				case "notLiteral" -> !node.isLiteral();
				case "isBNode" -> node.isBlank();
				default -> !node.isBlank();
			};
			if (!ok) {
				return false;
			}
		}
		return true;
	}

	private void complete(Prep prep, Map<String, Node> bind, List<Entry> chosen) {
		if (!passes(prep, bind)) {
			return;
		}
		for (Object[] pair : prep.notEqual()) {
			Node a = SliceRules.isVariable((Node) pair[0]) ? bind.getOrDefault(pair[0].toString(), prep.env().get(pair[0].toString())) : (Node) pair[0];
			Node b = SliceRules.isVariable((Node) pair[1]) ? bind.getOrDefault(pair[1].toString(), prep.env().get(pair[1].toString())) : (Node) pair[1];
			if (a != null && b != null && same(a, b)) {
				return;
			}
		}
		int[] sources = sourcesOf(chosen);
		if (sources.length > 1) {
			tieAll(sources, prep.rule() + "|" + kinds(prep), prep.violation());
		}
		for (Pat head : prep.heads()) {
			Node[] instance = new Node[3];
			boolean known = false;
			for (int r = 0; r < 3; r++) {
				Node node = head.pos()[r] != null ? head.pos()[r] : head.origin()[r] != null ? bind.get(head.origin()[r]) : null;
				instance[r] = node;
				known |= node != null;
			}
			boolean novel = known;
			for (Entry e : chosen) {
				boolean sameKnown = true;
				for (int r = 0; r < 3 && sameKnown; r++) {
					sameKnown = instance[r] == null || e.n[r] != null && same(instance[r], e.n[r]);
				}
				if (sameKnown) {
					novel = false;
					break;
				}
			}
			if (novel && seenVirtual.add(Arrays.asList(instance))) {
				if (++virtual > MAX_VIRTUAL) {
					throw new TooWide("more than " + MAX_VIRTUAL + " statements derived by the heads of the rules");
				}
				Map<String, int[]> watching = stats;
				if (watching != null) {
					watching.computeIfAbsent("virtual " + prep.rule() + " " + (instance[1] == null ? "?" : instance[1].getLocalName()), k -> new int[1])[0]++;
				}
				add(instance, sources);
			}
		}
	}

	/** The statements of the data that the statements of an instance come from, each once. */
	private static int[] sourcesOf(List<Entry> chosen) {
		if (chosen.size() == 1) {
			return chosen.get(0).srcs;
		}
		int[] all = new int[8];
		int n = 0;
		for (Entry e : chosen) {
			for (int src : e.srcs) {
				boolean seen = false;
				for (int i = 0; i < n && !seen; i++) {
					seen = all[i] == src;
				}
				if (!seen) {
					if (n == all.length) {
						all = Arrays.copyOf(all, n * 2);
					}
					all[n++] = src;
				}
			}
		}
		return Arrays.copyOf(all, n);
	}

	private final Map<Prep, String> kindOf = new HashMap<>();

	/** What the shared variables of a rule are: a place of a predicate, a class (the object of a typing), a term the environment fixed, an individual. */
	private String kinds(Prep prep) {
		return kindOf.computeIfAbsent(prep, p -> {
			Set<String> kinds = new java.util.TreeSet<>();
			List<Pat> atoms = p.atoms();
			for (int i = 0; i < atoms.size(); i++) {
				for (int j = i + 1; j < atoms.size(); j++) {
					for (int a = 0; a < 3; a++) {
						String origin = atoms.get(i).origin()[a];
						for (int b = 0; origin != null && b < 3; b++) {
							if (origin.equals(atoms.get(j).origin()[b])) {
								kinds.add(kindOfPlace(atoms.get(i), a));
								kinds.add(kindOfPlace(atoms.get(j), b));
							}
						}
					}
				}
			}
			return String.join("+", kinds);
		});
	}

	private static String kindOfPlace(Pat atom, int role) {
		boolean typing = atom.pos()[1] != null && atom.pos()[1].isURI() && atom.pos()[1].getURI().equals(RDF_TYPE);
		return role == 1 ? "predicate" : role == 2 && typing ? "class" : atom.pos()[role] != null ? "schema term" : "individual";
	}

	private static int find(int[] component, int i) {
		int at = i;
		while (component[at] != at) {
			component[at] = component[component[at]];
			at = component[at];
		}
		return at;
	}

	/**
	 * Ties the statements that an instance of a rule needs together: at once, or, when the ties are recorded, as the set of the vertices of their subjects.
	 *
	 * @param sources the statements of the data
	 * @param label what the tie is for (the statistics)
	 * @param root whether the instance gives a violation ({@link Edge#root})
	 */
	private void tieAll(int[] sources, String label, boolean root) {
		List<String> skipping = skip;
		if (skipping != null && skipping.stream().anyMatch(label::contains)) {
			return;
		}
		if (edges != null) {
			int[] vertices = new int[sources.length];
			int n = 0;
			for (int source : sources) {
				int vertex = vertexOf[source];
				boolean seen = false;
				for (int i = 0; i < n && !seen; i++) {
					seen = vertices[i] == vertex;
				}
				if (!seen) {
					vertices[n++] = vertex;
				}
			}
			if (n < 2) {
				return;
			}
			vertices = Arrays.copyOf(vertices, n);
			Arrays.sort(vertices);
			List<Integer> key = Arrays.stream(vertices).boxed().toList();
			Edge known = edges.get(key);
			if (known == null || !known.root() && root) {
				if (known == null && edges.size() >= MAX_EDGES) {
					throw new TooWide("more than " + MAX_EDGES + " sets of nodes that the rules tie");
				}
				edges.put(key, new Edge(vertices, label, root));
			}
			return;
		}
		Set<Integer> distinct = new LinkedHashSet<>();
		for (int source : sources) {
			distinct.add(source);
		}
		Integer first = null;
		int merged = 0;
		for (Integer source : distinct) {
			if (first == null) {
				first = source;
			} else if (tie.test(data.get(first), data.get(source))) {
				merged++;
			}
		}
		Map<String, int[]> watching = stats;
		if (watching != null && merged > 0) {
			watching.computeIfAbsent(label, k -> new int[1])[0] += merged;
		}
	}
}
