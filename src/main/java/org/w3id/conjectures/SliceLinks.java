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

import static org.w3id.conjectures.SliceIdentities.*;

import org.w3id.conjectures.SliceIdentities.Dropped;
import org.w3id.conjectures.SliceIdentities.Reduction;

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
	static final int MAX_ENVIRONMENTS = 60_000;
	/** The most virtual statements; more and the graph is not cut. */
	static final int MAX_VIRTUAL = 300_000;
	/** The most passes of the rules over the statements that they derive; the passes go on until one derives nothing new, and more than this is a graph that is not cut (never a stop that leaves ties out). */
	static final int MAX_PASSES = 2_000;
	/** The most instances of a disjointness of two classes that are read one by one (the product of the instances of the two classes); more and all the statements of the two are tied. */
	static final int MAX_PAIRS = 40_000;
	/** The most sets of nodes that the instances tie, when they are recorded; more and the graph is not cut. */
	static final int MAX_EDGES = 1_500_000;
	/** The most steps of the matching of the body of one rule in one environment, in one pass; more and the graph is not cut. */
	static final int MAX_MATCHES = 3_000_000;
	static final String RDF_TYPE = DecUtils.RDF_NS + "type";
	/** The tests of a body that say what a node is, which are read where the node is known: an instance that fails one does not fire. */
	static final Set<String> KIND_TESTS = Set.of("isLiteral", "notLiteral", "isBNode", "notBNode");
	private static final String SUB_CLASS = DecUtils.RDFS_NS + "subClassOf";
	private static final String EQUIVALENT = DecUtils.OWL_NS + "equivalentClass";

	/** For the numbers of the report only: the ties whose label (rule and kind of the shared variable) has one of these words in it are not made, to see how the groups would be if the statements that make them were copied to the groups instead (not exact: null in production). */
	static volatile List<String> skip;

	/** What a test may set to false to see what {@link #candidates} did earlier (the list of the first known place, not the shortest, and the entries that do not know it after the others): the same ties, more entries looked at (true: the shortest list, in the order of the pool). */
	static volatile boolean shortestCandidates = true;

	/** What a test may set to false to see what {@link #link} did earlier: the schema is closed with all the identities of the data (true: with the ones of the components of identities that have a term). */
	static volatile boolean filterIdentities = true;

	/** The most keys that the memory of the facts of a schema keeps for a backend, and the most sets of used properties that it keeps for the facts of a schema: the least recently used goes. */
	static final int MEMORY = 32;

	/**
	 * What a test may set to false to see what {@link #link} did earlier: an identity that the rules derive is refused even when the schema closed with the identities of the data
	 * has it already, so that the guards read it (true: it is not refused; see {@link #refuseDerivedIdentities}).
	 */
	static volatile boolean statedIdentities = true;

	/** What a test may set to false to see that the refusal of the identities that the rules derive is needed: a mutant that refuses none, which the tests must notice (true: the refusal is made). */
	static volatile boolean refuseDerived = true;

	/** What a test or the measure may set to see the memory as it was earlier: emptied when it has more than 6 schemas (more than 8 sets of properties used for the facts of a schema). */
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
	 * What a test may set to false to see what {@link #run} did earlier (a mutant that must be noticed): the disjointness of two classes is read instance by instance only when the ties are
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
	static final class Facts {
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
		synchronized (SliceIdentities.SHAPES) {
			SliceIdentities.SHAPES.remove(backend);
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
					// earlier behaviour: more than 6 schemas (8 sets of properties) and the memory was emptied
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
	record Pat(Node[] pos, String[] origin) {
		String key() {
			return Arrays.toString(pos) + Arrays.toString(origin);
		}
	}

	/** A rule in an environment: its data atoms and its heads, the tests of its body that say what a node is (a literal, a blank node), and whether it gives a violation (a rule of validation). */
	record Prep(String rule, List<Pat> atoms, List<Pat> heads, List<Object[]> notEqual, Map<String, Node> env, List<Object[]> checks, boolean violation) {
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
		SliceLinkEngine links = new SliceLinkEngine(data, tie, vertexOf);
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

	/**
	 * What the rules of a backend do with {@code owl:sameAs}, once for a backend.
	 *
	 * @param backend the backend
	 * @return the shapes, see {@link SliceIdentities#identityShapes}
	 */
	static IdentityShapes identityShapes(Reasoner backend) {
		return SliceIdentities.identityShapes(backend);
	}

	/**
	 * The forms of the rules of a backend that read {@code owl:sameAs}, as text.
	 *
	 * @param backend the backend
	 * @return the forms, see {@link SliceIdentities#identityForms}
	 */
	static Set<String> identityForms(Reasoner backend) {
		return SliceIdentities.identityForms(backend);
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
	record Environments(List<Prep> preps, Set<Node> discardedByNotEqual) {
	}

	/** The system property that turns off (false) the reduction of the identities that the schema is closed with, see {@link #reduce}: the earlier behaviour. */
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
	static Environments prepsOf(Facts facts, Set<Node> used, Reasoner backend) {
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

	static Node value(Node node, Map<String, Node> env) {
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
	static Facts facts(List<Triple> schema, List<Triple> identities, Reasoner backend) {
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
	static Facts withUsage(Facts schema, List<Triple> data, Reasoner backend) {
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

	static boolean same(Node a, Node b) {
		return a.equals(b) || a.isLiteral() && b.isLiteral() && a.sameValueAs(b);
	}

}
