/*
 * SPDX-License-Identifier: MIT
 * WitnessMerge.java - the groups of a cut that a witness of OWL Full ties together are put in one unit, to the fixed point.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.OWL_NS;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.InfGraph;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.TriplePattern;
import org.apache.jena.reasoner.rulesys.FBRuleInfGraph;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * The merge of the groups of a cut by the witnesses that OWL Full makes for the individuals of the data. A witness (the blank node that
 * {@code some1b} and {@code min1b} make for an individual of a restriction) is born of one group, but what it is identified with, or what the data of its group give it, may reach another group
 * through a node that the two have in common: a member of an enumeration, a value of {@code hasValue}, a neighbour of the individual. The ties of the rules do not see it ({@code docs/paper/diagnosi-gruppo-full.md}
 * §13), so the groups are cut as if there were no witness, each is closed apart with the backend, and the groups that a witness reaches are put together and closed again, until none is.
 *
 * <p>For a unit (a set of groups, with the bridges that the validation copies into them) the closure {@code C} of the schema and the unit is compared with the closure {@code C0} of the same unit with
 * the statements of the schema that make witnesses taken away ({@code someValuesFrom}, {@code minCardinality}, {@code cardinality}), and with the closure of the schema alone. A statement of {@code C} that
 * is neither in {@code C0} nor in the closure of the schema, and has no blank node of the schema, is <i>tainted</i>: it may depend on a witness. <i>Taint</i> is the set of the individuals (not the classes, not the
 * predicates) that the tainted statements name, <i>occurrences</i> the ones that all the statements that are not in the closure of the schema name. Two units are put together when the taint of one meets the
 * occurrences of the other, or when a class of a tainted typing of one is disjoint from a class that a typing of the other has (the rule of disjoint classes joins by the classes, not by an individual).
 * The proof, and what it takes for granted, is in the document.
 *
 * <p>State: none. Used by {@link Slicing}.
 */
final class WitnessMerge {
	/** The rules' own vocabulary: the prototypes of the classes are the objects of {@code rb:prototype}. */
	private static final String PROTOTYPE = "urn:x-hp-jena:rubrik/prototype";
	private static final String TYPE = DecUtils.RDF_NS + "type";
	private static final Set<String> WITNESS_RESTRICTIONS = Set.of(OWL_NS + "someValuesFrom", OWL_NS + "minCardinality", OWL_NS + "cardinality");
	private static final Node DISJOINT = org.apache.jena.graph.NodeFactory.createURI(OWL_NS + "disjointWith");

	/** Counters for the measures (fourth part): what the merge does, in counts and in nanoseconds of the thread that did it (wall and CPU), summed over the threads. Instrumentation only. */
	static final class Counters {
		static final java.util.concurrent.atomic.LongAdder MERGES = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder MERGE_NANOS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder PREPARES = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder PREPARE_HITS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder PREPARE_NANOS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder GROUPS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder UNITS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder BY_INDIVIDUAL = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder BY_CLASS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder BY_SCHEMA_WITNESS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder ROUNDS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder ANALYSES = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder ANALYSIS_HITS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder ANALYSIS_NANOS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder ANALYSIS_CPU_NANOS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder CLOSURES = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder CLEAN_ANALYSES = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder CERTIFICATES = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder CERTIFICATE_NANOS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder CERTIFICATE_PIECES = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder CERTIFICATE_REDONE = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder CERTIFICATE_FALLBACKS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder PRODUCTION_FACETS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder PRODUCTION_FACETS_NANOS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder PRODUCTION_FACETS_CPU_NANOS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder LOCAL_PLAIN = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder LOCAL_CERTIFIED = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder LOCAL_TOUCHING = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder LOCAL_OTHER = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder HINTS_LEARNED = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder HINT_UNIONS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder UNMERGE_ROUNDS = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder UNMERGED_PIECES = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder REDONE_PIECES = new java.util.concurrent.atomic.LongAdder();
		static final java.util.concurrent.atomic.LongAdder FINE_WITNESS_NANOS = new java.util.concurrent.atomic.LongAdder();

		private Counters() {
		}

		/** The counters as lines of a cell. */
		static java.util.Map<String, Long> snapshot() {
			java.util.Map<String, Long> m = new java.util.LinkedHashMap<>();
			m.put("witnessMerge.merges", MERGES.sum());
			m.put("witnessMerge.mergeMs", MERGE_NANOS.sum() / 1_000_000);
			m.put("witnessMerge.prepares", PREPARES.sum());
			m.put("witnessMerge.prepareHits", PREPARE_HITS.sum());
			m.put("witnessMerge.prepareMs", PREPARE_NANOS.sum() / 1_000_000);
			m.put("witnessMerge.fineWitnessMs", FINE_WITNESS_NANOS.sum() / 1_000_000);
			m.put("witnessMerge.groups", GROUPS.sum());
			m.put("witnessMerge.units", UNITS.sum());
			m.put("witnessMerge.byIndividual", BY_INDIVIDUAL.sum());
			m.put("witnessMerge.byClass", BY_CLASS.sum());
			m.put("witnessMerge.bySchemaWitness", BY_SCHEMA_WITNESS.sum());
			m.put("witnessMerge.rounds", ROUNDS.sum());
			m.put("witnessMerge.analyses", ANALYSES.sum());
			m.put("witnessMerge.analysisHits", ANALYSIS_HITS.sum());
			m.put("witnessMerge.analysisWallMs", ANALYSIS_NANOS.sum() / 1_000_000);
			m.put("witnessMerge.analysisCpuMs", ANALYSIS_CPU_NANOS.sum() / 1_000_000);
			m.put("witnessMerge.closures", CLOSURES.sum());
			m.put("witnessMerge.cleanAnalyses", CLEAN_ANALYSES.sum());
			m.put("witnessMerge.certificates", CERTIFICATES.sum());
			m.put("witnessMerge.certificateMs", CERTIFICATE_NANOS.sum() / 1_000_000);
			m.put("witnessMerge.certificatePieces", CERTIFICATE_PIECES.sum());
			m.put("witnessMerge.certificateRedone", CERTIFICATE_REDONE.sum());
			m.put("witnessMerge.certificateFallbacks", CERTIFICATE_FALLBACKS.sum());
			m.put("witnessMerge.localPlain", LOCAL_PLAIN.sum());
			m.put("witnessMerge.localCertified", LOCAL_CERTIFIED.sum());
			m.put("witnessMerge.localTouching", LOCAL_TOUCHING.sum());
			m.put("witnessMerge.localOther", LOCAL_OTHER.sum());
			m.put("witnessMerge.hintsLearned", HINTS_LEARNED.sum());
			m.put("witnessMerge.hintUnions", HINT_UNIONS.sum());
			m.put("witnessMerge.certifyRounds", UNMERGE_ROUNDS.sum());
			m.put("witnessMerge.piecesJoined", UNMERGED_PIECES.sum());
			m.put("witnessMerge.piecesRedone", REDONE_PIECES.sum());
			m.put("witnessMerge.productionFacets", PRODUCTION_FACETS.sum());
			m.put("witnessMerge.productionFacetsWallMs", PRODUCTION_FACETS_NANOS.sum() / 1_000_000);
			m.put("witnessMerge.productionFacetsCpuMs", PRODUCTION_FACETS_CPU_NANOS.sum() / 1_000_000);
			return m;
		}

		static long cpu() {
			java.lang.management.ThreadMXBean bean = java.lang.management.ManagementFactory.getThreadMXBean();
			return bean.isCurrentThreadCpuTimeSupported() ? bean.getCurrentThreadCpuTime() : 0L;
		}
	}

	/** What a test may set to true to see that the certificate is needed: the groups are not merged at all (a mutant of the analysis; null effect in production). */
	static volatile boolean mutantNoMerge;
	/** What a test or the measures may watch: one line for each merge (null: nothing watches). */
	static volatile Consumer<String> observer;
	/**
	 * What the units show of themselves, by backend, schema and statements of the unit: the validation of the unions of a reality with its worlds cuts the same groups of the reality again and again, and the
	 * closures that give the facets are not repeated for a unit that was seen. Cleared when it holds more than {@value #MEMORY_LIMIT} units.
	 */
	private static final Map<Reasoner, Map<Object, Map<Set<Triple>, Facets>>> MEMORY = new WeakHashMap<>();
	/** What the closure of the schema alone gives, by backend and by the schema up to the names of its blank nodes ({@link #form}): read once for a schema, not for each validation (sixth part). */
	private static final Map<Reasoner, Map<Object, Prepared>> PREPARED = new WeakHashMap<>();
	private static final int MEMORY_LIMIT = 100_000;

	/** The backend cannot be read for the merge (it does not give the hidden statements, or a closure fails): the cut is refused. */
	static final class Unmergeable extends RuntimeException {
		private static final long serialVersionUID = 1L;

		Unmergeable(String message) {
			super(message);
		}
	}

	/**
	 * What the merge found.
	 *
	 * @param unitOf for each group, the number of its unit (the same number: the groups are put together)
	 * @param units how many units
	 * @param rounds how many times the units were closed and compared, the first included
	 * @param byIndividual the merges that a shared individual made
	 * @param byClass the merges that disjoint classes made
	 * @param analysed how many closures of units were made (the closure with and the closure without the restrictions count two; the units seen before, by the same backend and schema, are not closed again)
	 * @param bySchemaWitness the merges that the individuals of the statements that the schema alone makes with its witnesses made
	 * @param witnesses how many witnesses of data (blank nodes that are not of the schema) the units had, as seen at the last round
	 */
	record Outcome(int[] unitOf, int units, int rounds, int byIndividual, int byClass, int analysed, int witnesses, int bySchemaWitness) {
	}

	/** What the schema alone gives, shared by the instances for the same schema ({@link #form}). */
	private record Prepared(Set<Triple> closedSchema, Set<Object> witnessed, Map<Node, Set<Node>> disjointOf, Set<Node> capped) {
	}

	/**
	 * A schema up to the names of its blank nodes: {@code names} gives each blank node of the schema a name that depends on its place (its triples, and the names of its neighbours, refined four times), and {@code key}
	 * is the schema with the blank nodes so named. If two blank nodes cannot be told apart the names are not used (empty) and the key is the schema itself: two graphs have the same key only if they are the same
	 * graph up to the renaming of blank nodes that the names make (they are told apart, so the renaming is one-to-one), or the very same statements.
	 */
	record SchemaForm(Map<Node, String> names, Object key) {
	}

	static SchemaForm form(List<Triple> schema) {
		Set<Node> blanks = new HashSet<>();
		for (Triple t : schema) {
			if (t.getSubject().isBlank()) {
				blanks.add(t.getSubject());
			}
			if (t.getObject().isBlank()) {
				blanks.add(t.getObject());
			}
		}
		if (blanks.isEmpty()) {
			return new SchemaForm(Map.of(), new HashSet<>(schema));
		}
		Map<Node, String> color = new HashMap<>();
		for (Node b : blanks) {
			color.put(b, "");
		}
		try {
			java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
			for (int round = 0; round < 4; round++) {
				Map<Node, List<String>> signs = new HashMap<>();
				for (Triple t : schema) {
					boolean s = t.getSubject().isBlank();
					boolean o = t.getObject().isBlank();
					if (!s && !o) {
						continue;
					}
					String sub = s ? "~" + color.get(t.getSubject()) : t.getSubject().toString();
					String obj = o ? "~" + color.get(t.getObject()) : t.getObject().toString();
					String line = sub + " " + t.getPredicate() + " " + obj;
					if (s) {
						signs.computeIfAbsent(t.getSubject(), k -> new ArrayList<>()).add("S " + line);
					}
					if (o) {
						signs.computeIfAbsent(t.getObject(), k -> new ArrayList<>()).add("O " + line);
					}
				}
				Map<Node, String> next = new HashMap<>();
				for (Node b : blanks) {
					List<String> lines = signs.getOrDefault(b, new ArrayList<>());
					java.util.Collections.sort(lines);
					byte[] hash = digest.digest(String.join("\n", lines).getBytes(java.nio.charset.StandardCharsets.UTF_8));
					next.put(b, java.util.HexFormat.of().formatHex(hash, 0, 12));
				}
				color = next;
			}
		} catch (java.security.NoSuchAlgorithmException e) {
			return new SchemaForm(Map.of(), new HashSet<>(schema));
		}
		if (new HashSet<>(color.values()).size() != blanks.size()) {
			return new SchemaForm(Map.of(), new HashSet<>(schema));
		}
		Map<Node, String> names = new HashMap<>();
		Set<Triple> named = new HashSet<>();
		Map<Node, Node> node = new HashMap<>();
		for (Node b : blanks) {
			names.put(b, "S:" + color.get(b));
			node.put(b, org.apache.jena.graph.NodeFactory.createURI("urn:x-merge:schema:S:" + color.get(b)));
		}
		for (Triple t : schema) {
			named.add(Triple.create(node.getOrDefault(t.getSubject(), t.getSubject()), t.getPredicate(), node.getOrDefault(t.getObject(), t.getObject())));
		}
		return new SchemaForm(names, named);
	}

	/** What a unit shows of itself: the individuals that its tainted statements name, the ones that its statements name, and the classes in play. */
	record Facets(Set<Object> taint, Set<Object> occurrences, Set<Node> needs, Set<Node> typed, int witnesses, boolean touchesSchemaWitness, Set<Object> anchors) {
		Facets(Set<Object> taint, Set<Object> occurrences, Set<Node> needs, Set<Node> typed, int witnesses, boolean touchesSchemaWitness) {
			this(taint, occurrences, needs, typed, witnesses, touchesSchemaWitness, Set.of());
		}
	}

	private final Reasoner backend;
	private final List<Triple> schema;
	private final List<Triple> stripped = new ArrayList<>();
	/** The closure of the schema alone, the blank nodes of the schema named by what they stand for ({@link #canonical}). */
	private Set<Triple> closedSchema = new HashSet<>();
	/** The individuals that the statements of the closure of the schema alone name when they need a witness (not in the closure of the schema without the restrictions): what every unit has and what the units that name them share. */
	private Set<Object> witnessed = new HashSet<>();
	private Map<Node, Set<Node>> disjointOf = new HashMap<>();
	/** The properties that a cardinality restriction with a maximum is on: the rule of validation of {@code maxCardinality 1} joins its atoms through the values of one of them. */
	private Set<Node> capped = new HashSet<>();
	private final List<List<Triple>> groups;
	private final List<List<Integer>> copies;
	private final Map<Set<Triple>, Facets> memory;
	/** The names of the blank nodes of the schema and the key of the schema ({@link #form}). */
	private final SchemaForm form;
	private final AtomicInteger made = new AtomicInteger();

	private WitnessMerge(Reasoner backend, List<Triple> schema, List<List<Triple>> groups, List<List<Integer>> copies) {
		this.backend = backend;
		this.schema = schema;
		this.groups = groups;
		this.copies = copies;
		this.form = form(schema);
		Object key = form.key();
		synchronized (MEMORY) {
			Map<Object, Map<Set<Triple>, Facets>> bySchema = MEMORY.computeIfAbsent(backend, b -> new HashMap<>());
			if (bySchema.values().stream().mapToInt(Map::size).sum() > MEMORY_LIMIT) {
				bySchema.clear();
			}
			this.memory = bySchema.computeIfAbsent(key, k -> new ConcurrentHashMap<>());
		}
	}

	/**
	 * Merges the groups of a cut.
	 *
	 * @param backend the backend that closes (it must give the hidden statements: an OWL rule reasoner of Jena)
	 * @param schema the statements of the schema
	 * @param groups the groups of the data
	 * @param copies for each group, the groups whose statements it also has (bridges of the validation), or an empty list
	 * @return the units
	 * @throws Unmergeable if a closure cannot be read
	 */
	static Outcome merge(Reasoner backend, List<Triple> schema, List<List<Triple>> groups, List<List<Integer>> copies) {
		return new WitnessMerge(backend, schema, groups, copies).run();
	}

	/** Numbers the units from 0, in the order of the first group of each. */
	static int[] dense(int[] roots) {
		Map<Integer, Integer> number = new HashMap<>();
		int[] unit = new int[roots.length];
		for (int i = 0; i < roots.length; i++) {
			unit[i] = number.computeIfAbsent(roots[i], k -> number.size());
		}
		return unit;
	}

	/** What the closures of the schema alone give, read once: the schema without the restrictions, the capped properties, the closure of the schema. */
	private void prepare() {
		long began = System.nanoTime();
		Counters.PREPARES.increment();
		try {
			prepareTimed();
		} finally {
			Counters.PREPARE_NANOS.add(System.nanoTime() - began);
		}
	}

	private void prepareTimed() {
		for (Triple t : schema) {
			if (!(t.getPredicate().isURI() && WITNESS_RESTRICTIONS.contains(t.getPredicate().getURI()))) {
				stripped.add(t);
			}
		}
		Prepared known;
		synchronized (PREPARED) {
			Map<Object, Prepared> bySchema = PREPARED.get(backend);
			known = bySchema == null ? null : bySchema.get(form.key());
		}
		if (known != null) {
			Counters.PREPARE_HITS.increment();
			closedSchema = known.closedSchema();
			witnessed = known.witnessed();
			disjointOf = known.disjointOf();
			capped = known.capped();
			return;
		}
		cappedProperties();
		closeSchema();
		synchronized (PREPARED) {
			PREPARED.computeIfAbsent(backend, b -> new HashMap<>()).put(form.key(), new Prepared(closedSchema, witnessed, disjointOf, capped));
		}
	}

	private Outcome run() {
		long began = System.nanoTime();
		Outcome outcome = runTimed();
		Counters.MERGES.increment();
		Counters.MERGE_NANOS.add(System.nanoTime() - began);
		Counters.GROUPS.add(outcome.unitOf().length);
		Counters.UNITS.add(outcome.units());
		Counters.BY_INDIVIDUAL.add(outcome.byIndividual());
		Counters.BY_CLASS.add(outcome.byClass());
		Counters.BY_SCHEMA_WITNESS.add(outcome.bySchemaWitness());
		Counters.ROUNDS.add(outcome.rounds());
		return outcome;
	}

	private Outcome runTimed() {
		prepare();
		if (mutantNoMerge) {
			int[] alone = new int[groups.size()];
			for (int i = 0; i < alone.length; i++) {
				alone[i] = i;
			}
			return new Outcome(alone, alone.length, 1, 0, 0, 0, 0, 0);
		}
		int n = groups.size();
		int[] parent = new int[n];
		for (int i = 0; i < n; i++) {
			parent[i] = i;
		}
		Facets[] facets = new Facets[n];
		Set<Integer> dirty = new HashSet<>();
		for (int i = 0; i < n; i++) {
			dirty.add(i);
		}
		int rounds = 0;
		int byIndividual = 0;
		int byClass = 0;
		int bySchemaWitness = 0;
		while (true) {
			rounds++;
			List<Integer> todo = new ArrayList<>(dirty);
			Map<Integer, List<Integer>> members = membersOf(parent);
			Facets[] made = new Facets[todo.size()];
			IntStream.range(0, todo.size()).parallel().forEach(k -> made[k] = remembered(unitData(members.get(todo.get(k)))));
			for (int k = 0; k < todo.size(); k++) {
				facets[todo.get(k)] = made[k];
			}
			dirty.clear();
			Map<Object, List<Integer>> occurrenceIndex = new HashMap<>();
			Map<Node, List<Integer>> typedIndex = new HashMap<>();
			for (int root : members.keySet()) {
				for (Object node : facets[root].occurrences()) {
					occurrenceIndex.computeIfAbsent(node, k -> new ArrayList<>()).add(root);
				}
				for (Node cls : facets[root].typed()) {
					typedIndex.computeIfAbsent(cls, k -> new ArrayList<>()).add(root);
				}
			}
			Set<Integer> changed = new HashSet<>();
			int touching = -1;
			for (int root : new ArrayList<>(members.keySet())) {
				if (facets[root].touchesSchemaWitness()) {
					if (touching < 0) {
						touching = root;
					} else if (union(parent, touching, root, changed)) {
						bySchemaWitness++;
						announce("schema witness (units " + touching + ", " + root + ")");
					}
				}
				for (Object node : facets[root].taint()) {
					for (int other : occurrenceIndex.getOrDefault(node, List.of())) {
						if (union(parent, root, other, changed)) {
							byIndividual++;
							announce("individual " + node + " (units " + root + ", " + other + ")");
						}
					}
				}
				for (Node cls : facets[root].needs()) {
					for (int other : typedIndex.getOrDefault(cls, List.of())) {
						if (union(parent, root, other, changed)) {
							byClass++;
							announce("class " + cls + " (units " + root + ", " + other + ")");
						}
					}
				}
			}
			if (changed.isEmpty()) {
				break;
			}
			for (int g : changed) {
				dirty.add(find(parent, g));
			}
		}
		int[] roots = new int[n];
		int witnesses = 0;
		for (int i = 0; i < n; i++) {
			roots[i] = find(parent, i);
		}
		for (int root : membersOf(parent).keySet()) {
			witnesses += facets[root].witnesses();
		}
		int[] unit = dense(roots);
		int units = 0;
		for (int u : unit) {
			units = Math.max(units, u + 1);
		}
		return new Outcome(unit, units, rounds, byIndividual, byClass, 2 * this.made.get(), witnesses, bySchemaWitness);
	}

	private static void announce(String what) {
		Consumer<String> watching = observer;
		if (watching != null) {
			watching.accept(what);
		}
	}

	private static Map<Integer, List<Integer>> membersOf(int[] parent) {
		Map<Integer, List<Integer>> members = new HashMap<>();
		for (int i = 0; i < parent.length; i++) {
			members.computeIfAbsent(find(parent, i), k -> new ArrayList<>()).add(i);
		}
		return members;
	}

	private static int find(int[] parent, int i) {
		int at = i;
		while (parent[at] != at) {
			parent[at] = parent[parent[at]];
			at = parent[at];
		}
		return at;
	}

	/** Puts two units together; true if they were apart. The group numbers of the new unit are recorded in {@code changed}. */
	private static boolean union(int[] parent, int a, int b, Set<Integer> changed) {
		int x = find(parent, a);
		int y = find(parent, b);
		if (x == y) {
			return false;
		}
		parent[x] = y;
		changed.add(y);
		return true;
	}

	/** The statements of a unit: its groups and the bridges that each of them copies. */
	private List<Triple> unitData(List<Integer> members) {
		Set<Triple> data = new LinkedHashSet<>();
		for (int g : members) {
			data.addAll(groups.get(g));
			if (g < copies.size()) {
				for (int copy : copies.get(g)) {
					data.addAll(groups.get(copy));
				}
			}
		}
		return new ArrayList<>(data);
	}

	/** The properties of the restrictions with {@code owl:maxCardinality} or {@code owl:cardinality}. */
	private void cappedProperties() {
		Set<Node> restrictions = new HashSet<>();
		for (Triple t : schema) {
			if (t.getPredicate().isURI() && (t.getPredicate().getURI().equals(OWL_NS + "maxCardinality") || t.getPredicate().getURI().equals(OWL_NS + "cardinality"))) {
				restrictions.add(t.getSubject());
			}
		}
		for (Triple t : schema) {
			if (t.getPredicate().isURI() && t.getPredicate().getURI().equals(OWL_NS + "onProperty") && restrictions.contains(t.getSubject())) {
				capped.add(t.getObject());
			}
		}
	}

	/** The closure of the schema alone, as a set (what every unit has), the classes that it says disjoint, and the individuals that need a witness of the schema. */
	private void closeSchema() {
		Graph alone = GraphFactory.createDefaultGraph();
		Graph plainAlone = GraphFactory.createDefaultGraph();
		Set<Node> input = new HashSet<>();
		for (Triple t : schema) {
			alone.add(t);
			input.add(t.getSubject());
			input.add(t.getObject());
		}
		stripped.forEach(plainAlone::add);
		try {
			InfGraph closed = backend.bind(alone);
			List<Triple> visible = visibleOf(closed);
			Map<Node, String> keys = schemaBlanks(fullOf(closed), input, form.names());
			keys.putAll(form.names().entrySet().stream().collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
			for (Triple t : visible) {
				Triple c = canonical(t, keys);
				closedSchema.add(c);
				if (t.getPredicate().equals(DISJOINT)) {
					disjointOf.computeIfAbsent(c.getSubject(), k -> new HashSet<>()).add(c.getObject());
					disjointOf.computeIfAbsent(c.getObject(), k -> new HashSet<>()).add(c.getSubject());
				}
			}
			// a statement that the schema makes only with its witnesses (a value that the witness of a prototype has, an identity of the witness with a member, and, E08-T127a, a statement of a prototype itself, which the
			// visible closure hides) names individuals that every unit shares: the closure with the hidden statements, compared with the one without the restrictions, both with the blank nodes of the schema named by place
			List<Triple> everything = fullOf(closed);
			InfGraph plainClosed = backend.bind(plainAlone);
			Map<Node, String> plainKeys = schemaBlanks(fullOf(plainClosed), input, form.names());
			plainKeys.putAll(form.names());
			Set<Triple> plainNamed = new HashSet<>();
			for (Triple t : fullOf(plainClosed)) {
				plainNamed.add(canonical(t, plainKeys));
			}
			for (Triple t : everything) {
				Triple c = canonical(t, keys);
				if (!plainNamed.contains(c) && !Slicing.isSchema(t) && !rules(t)) {
					boolean type = c.getPredicate().isURI() && c.getPredicate().getURI().equals(TYPE);
					for (Node node : new Node[] { c.getSubject(), c.getObject() }) {
						if (!node.isBlank() && !(type && node == c.getObject())) {
							witnessed.add(Slicing.key(node));
						}
					}
				}
			}
		} catch (RuntimeException | StackOverflowError e) {
			if (e instanceof Unmergeable unmergeable) {
				throw unmergeable;
			}
			throw new Unmergeable("the schema alone is not closed: " + e);
		}
	}

	private static List<Triple> visibleOf(InfGraph closed) {
		List<Triple> out = new ArrayList<>();
		var shown = closed.find();
		try {
			while (shown.hasNext()) {
				out.add(shown.next());
			}
		} finally {
			shown.close();
		}
		return out;
	}

	private static List<Triple> fullOf(InfGraph closed) {
		if (!(closed instanceof FBRuleInfGraph rules)) {
			throw new Unmergeable("the backend does not give the hidden statements");
		}
		List<Triple> out = new ArrayList<>();
		var everything = rules.findFull(new TriplePattern(Node.ANY, Node.ANY, Node.ANY));
		try {
			while (everything.hasNext()) {
				out.add(everything.next());
			}
		} finally {
			everything.close();
		}
		return out;
	}

	/** A statement of the vocabulary of the rules themselves (the flag of the validation, the violations): not about the individuals. */
	private static boolean rules(Triple t) {
		return t.getPredicate().isURI() && t.getPredicate().getURI().startsWith("urn:x-hp-jena:rubrik/");
	}

	/** A blank node of the schema is the same node in every closure by what it stands for: {@code urn:x-merge:schema:<key>}. */
	private static Node canonical(Node node, Map<Node, String> keys) {
		String key = keys.get(node);
		return key == null ? node : org.apache.jena.graph.NodeFactory.createURI("urn:x-merge:schema:" + key);
	}

	private static Triple canonical(Triple t, Map<Node, String> keys) {
		if (keys.isEmpty()) {
			return t;
		}
		return Triple.create(canonical(t.getSubject(), keys), t.getPredicate(), canonical(t.getObject(), keys));
	}

	/** The facets of a unit, from the memory if the unit was seen with this backend and this schema. */
	private Facets remembered(List<Triple> data) {
		Set<Triple> key = new HashSet<>(data);
		Facets known = memory.get(key);
		if (known != null) {
			Counters.ANALYSIS_HITS.increment();
			return known;
		}
		long began = System.nanoTime();
		long cpu = Counters.cpu();
		Facets facets = analyse(data);
		Counters.ANALYSIS_NANOS.add(System.nanoTime() - began);
		Counters.ANALYSIS_CPU_NANOS.add(Counters.cpu() - cpu);
		Counters.ANALYSES.increment();
		made.incrementAndGet();
		memory.put(key, facets);
		return facets;
	}

	/** The facets of a unit: the closure with the restrictions and the closure without them, compared. */
	private Facets analyse(List<Triple> data) {
		Set<Triple> content = new LinkedHashSet<>(schema);
		content.addAll(data);
		return analyseContent(content, false, null);
	}

	/**
	 * The facets of the content of a piece as it is validated (the schema that the piece has and its data).
	 *
	 * @param content the statements of the piece
	 * @param production whether the closure is made as the validation makes it ({@code validate()} on an inference model) and not as a plain {@code find}
	 */
	private Facets analyseContent(Set<Triple> content, boolean production, InfGraph given) {
		// the closure with the restrictions (made here unless given), the one without them (twice for the certificate) unless the piece has nothing that a witness could have made (C1, below)
		Counters.CLOSURES.add(given == null ? 1 : 0);
		Graph with = GraphFactory.createDefaultGraph();
		Graph without = GraphFactory.createDefaultGraph();
		Set<Node> input = new HashSet<>();
		for (Triple t : content) {
			with.add(t);
			if (!(t.getPredicate().isURI() && WITNESS_RESTRICTIONS.contains(t.getPredicate().getURI()))) {
				without.add(t);
			}
			input.add(t.getSubject());
			input.add(t.getObject());
		}
		List<Triple> visible;
		List<Triple> full;
		try {
			InfGraph closed;
			if (production) {
				if (given != null) {
					closed = given;
				} else {
					org.apache.jena.rdf.model.InfModel model = org.apache.jena.rdf.model.ModelFactory.createInfModel(backend, org.apache.jena.rdf.model.ModelFactory.createModelForGraph(with));
					model.validate();
					if (!(model.getGraph() instanceof InfGraph inf)) {
						throw new Unmergeable("the inference model has no inference graph");
					}
					closed = inf;
				}
			} else {
				closed = backend.bind(with);
			}
			visible = visibleOf(closed);
			full = fullOf(closed);
		} catch (RuntimeException | StackOverflowError e) {
			if (e instanceof Unmergeable unmergeable) {
				throw unmergeable;
			}
			throw new Unmergeable("a unit is not closed: " + e);
		}
		Map<Node, String> keys = schemaBlanks(full, input, form.names());
		keys.putAll(form.names());
		Set<Object> inputKeys = new HashSet<>();
		for (Node node : input) {
			inputKeys.add(Slicing.key(node));
		}
		Set<Object> taint = new HashSet<>();
		Set<Object> occurrences = new HashSet<>();
		Set<Node> needs = new HashSet<>();
		Set<Node> typed = new HashSet<>();
		Set<Node> witnesses = new HashSet<>();
		List<Triple> counted = new ArrayList<>();
		List<Triple> countedAsRead = new ArrayList<>();
		for (Triple t : visible) {
			// a statement that the schema alone has, up to the names of its blank nodes, is every unit's; one that names a blank node of the schema and needs data is not (it is the unit's, and names the node by what it stands for)
			Triple c = canonical(t, keys);
			if (closedSchema.contains(c) || Slicing.isSchema(t) || rules(t)) {
				continue;
			}
			counted.add(c);
			countedAsRead.add(t);
			boolean type = c.getPredicate().isURI() && c.getPredicate().getURI().equals(TYPE);
			for (Node node : new Node[] { c.getSubject(), c.getObject() }) {
				if (node.isBlank() && !input.contains(node)) {
					witnesses.add(node);
				}
			}
			addIndividual(c.getSubject(), input, occurrences, null);
			if (type) {
				typed.add(c.getObject());
			} else {
				addIndividual(c.getObject(), input, occurrences, null);
			}
		}
		// C1: what is tainted is what only a witness makes, and the closure without the restrictions that make witnesses tells it. A piece in whose closure no statement
		// names a blank node that is not its own (a witness of the data, or a node of the schema that the data reach) and that touches none of the individuals that the schema's witnesses share has no statement made through a
		// witness: nothing is tainted and the two closures are not made.
		Set<Triple> plain = null;
		boolean clean = cleanOn() && !touchesAny(occurrences) && namesNoNewBlank(countedAsRead, input);
		if (clean) {
			Counters.CLEAN_ANALYSES.increment();
		} else {
			Counters.CLOSURES.add(production ? 2 : 1);
			try {
				plain = new HashSet<>(visibleOf(backend.bind(without)));
				if (production) {
					// the closure without the restrictions is another run: what two runs both have is what is taken as derivable without a witness, so that a run that gives less makes the taint bigger, never smaller
					plain.retainAll(visibleOf(backend.bind(without)));
				}
			} catch (RuntimeException | StackOverflowError e) {
				if (e instanceof Unmergeable unmergeable) {
					throw unmergeable;
				}
				throw new Unmergeable("a unit is not closed: " + e);
			}
			for (int k = 0; k < counted.size(); k++) {
				if (plain.contains(countedAsRead.get(k))) {
					continue;
				}
				Triple c = counted.get(k);
				addIndividual(c.getSubject(), input, occurrences, taint);
				if (c.getPredicate().isURI() && c.getPredicate().getURI().equals(TYPE)) {
					needs.addAll(disjointOf.getOrDefault(c.getObject(), Set.of()));
				} else {
					addIndividual(c.getObject(), input, occurrences, taint);
				}
			}
		}
		// the rule of validation of maxCardinality 1 joins the typing of X and the difference of two values of X only through the statements (X P V): the neighbours of a tainted individual by such a property are tainted
		if (!capped.isEmpty()) {
			// and a statement by such a property that names an individual that the schema's witnesses share makes the other node of it tainted: the typing of X in another unit is joined to it by this chain
			for (Triple t : counted) {
				if (capped.contains(t.getPredicate()) && (witnessed.contains(Slicing.key(t.getSubject())) || witnessed.contains(Slicing.key(t.getObject())))) {
					addIndividual(t.getSubject(), input, occurrences, taint);
					addIndividual(t.getObject(), input, occurrences, taint);
				}
			}
		}
		if (!capped.isEmpty() && !taint.isEmpty()) {
			boolean grown = true;
			while (grown) {
				int before = taint.size();
				for (Triple t : counted) {
					if (capped.contains(t.getPredicate()) && (taint.contains(Slicing.key(t.getSubject())) || taint.contains(Slicing.key(t.getObject())))) {
						addIndividual(t.getSubject(), input, occurrences, taint);
						addIndividual(t.getObject(), input, occurrences, taint);
					}
				}
				grown = taint.size() > before;
			}
		}
		boolean touches = touchesAny(occurrences);
		Set<Object> anchors = new HashSet<>();
		for (Object node : taint) {
			if (inputKeys.contains(node)) {
				anchors.add(node);
			}
		}
		return new Facets(taint, occurrences, needs, typed, witnesses.size(), touches, anchors);
	}

	/**
	 * The certificate after the pieces were validated: the facets of every piece as it was validated (its own schema, the closure made as the validation makes it, twice, the facets of the runs put together),
	 * and whether no two pieces are tied. The analysis that made the units is one run of the closure of each; what the validation derived can have more, so this is looked at again on what was validated.
	 *
	 * @param backend the backend
	 * @param schema the statements of the schema of the graph
	 * @param pieces the statements of each piece that was validated
	 * @return true if no two pieces are tied (taint and occurrences, disjoint classes, the individuals that the schema's witnesses share)
	 * @throws Unmergeable if a closure cannot be read
	 */
	static boolean certify(Reasoner backend, List<Triple> schema, List<Set<Triple>> pieces) {
		WitnessMerge merge = new WitnessMerge(backend, schema, List.of(), List.of());
		merge.prepare();
		return merge.certify(pieces, Map.of());
	}

	/** A merge that has read the schema, for the facets of the pieces that the validation closes ({@link #facetsOfValidated}). */
	static WitnessMerge prepared(Reasoner backend, List<Triple> schema) {
		WitnessMerge merge = new WitnessMerge(backend, schema, List.of(), List.of());
		merge.prepare();
		return merge;
	}

	/**
	 * The facets of a piece from the inference model that validated it: what the production derived, the statements that its {@code validate()} left in the model (no new run). Null if the model cannot be read.
	 */
	Facets facetsOfValidated(Set<Triple> content, org.apache.jena.rdf.model.InfModel model) {
		return model.getGraph() instanceof InfGraph inf ? facetsOfClosed(content, inf) : null;
	}

	/** The facets of a piece from the inference graph that closed it (the closure of production of a slice): what it derived, no new run. Null if the graph cannot be read. */
	Facets facetsOfClosed(Set<Triple> content, InfGraph closed) {
		long began = System.nanoTime();
		long cpu = Counters.cpu();
		try {
			return analyseContent(content, true, closed);
		} catch (Unmergeable e) {
			return null;
		} finally {
			Counters.PRODUCTION_FACETS.increment();
			Counters.PRODUCTION_FACETS_NANOS.add(System.nanoTime() - began);
			Counters.PRODUCTION_FACETS_CPU_NANOS.add(Counters.cpu() - cpu);
		}
	}

	/**
	 * The certificate on the pieces: the facets that the validation gave for a piece (when it closed it itself), and for the others (the memory of the validated pieces did not close them) the closure made as the validation
	 * makes it, twice, put together.
	 *
	 * @param pieces the statements of each piece that was validated
	 * @param known the facets taken from the inference models of the validation, by the statements of the piece
	 */
	boolean certify(List<Set<Triple>> pieces, Map<Set<Triple>, Facets> known) {
		return certifyTies(pieces, known).none();
	}

	/** The facets of the pieces: the ones the validation gave, and for the others the closure made as the validation makes it, twice, put together. */
	Facets[] facetsOf(List<Set<Triple>> pieces, Map<Set<Triple>, Facets> known) {
		Facets[] facets = new Facets[pieces.size()];
		IntStream.range(0, pieces.size()).parallel().forEach(i -> {
			Facets given = known.get(pieces.get(i));
			if (given != null) {
				facets[i] = given;
			} else {
				Counters.CERTIFICATE_REDONE.increment();
				facets[i] = merge(analyseContent(pieces.get(i), true, null), analyseContent(pieces.get(i), true, null));
			}
		});
		return facets;
	}

	/** What a test may set to true to see that the condition of the local confirmation of the pieces with a module that is not plain is needed: the pieces are taken as touching no witness of the schema (a mutant; no effect in production). */
	static volatile boolean mutantIgnoreTouch;

	/** Whether the individuals of a piece touch the statements that the schema's witnesses make ({@link Facets#touchesSchemaWitness}), for the local confirmation. */
	static boolean touches(Facets facets) {
		return !mutantIgnoreTouch && facets.touchesSchemaWitness();
	}

	/** The certificate, with the ties it found (empty: certified). */
	Ties certifyTies(List<Set<Triple>> pieces, Map<Set<Triple>, Facets> known) {
		if (mutantNoCertificate) {
			return new Ties(new ArrayList<>(), new ArrayList<>());
		}
		long began = System.nanoTime();
		Counters.CERTIFICATES.increment();
		Counters.CERTIFICATE_PIECES.add(pieces.size());
		try {
			Facets[] facets = facetsOf(pieces, known);
			Ties found = ties(facets);
			if (!found.none()) {
				Counters.CERTIFICATE_FALLBACKS.increment();
				for (Facets f : facets) {
					if (f.touchesSchemaWitness()) {
						Set<Object> cluster = new HashSet<>(f.anchors());
						for (Object node : f.occurrences()) {
							if (witnessed.contains(node) && !node.toString().startsWith("urn:x-merge:")) {
								cluster.add(node);
							}
						}
						found.clusters().add(cluster);
					}
				}
			}
			return found;
		} finally {
			Counters.CERTIFICATE_NANOS.add(System.nanoTime() - began);
		}
	}

	private static Facets merge(Facets a, Facets b) {
		Set<Object> taint = new HashSet<>(a.taint());
		taint.addAll(b.taint());
		Set<Object> occurrences = new HashSet<>(a.occurrences());
		occurrences.addAll(b.occurrences());
		Set<Node> needs = new HashSet<>(a.needs());
		needs.addAll(b.needs());
		Set<Node> typed = new HashSet<>(a.typed());
		typed.addAll(b.typed());
		Set<Object> anchors = new HashSet<>(a.anchors());
		anchors.addAll(b.anchors());
		return new Facets(taint, occurrences, needs, typed, Math.max(a.witnesses(), b.witnesses()), a.touchesSchemaWitness() || b.touchesSchemaWitness(), anchors);
	}

	/** The pieces that are tied, as pairs of indices, and the individuals that tie them (what a later cut may be told to keep together). */
	record Ties(List<int[]> pairs, List<Set<Object>> clusters) {
		boolean none() {
			return pairs.isEmpty();
		}
	}

	/** Whether two of the facets are tied: the test that the merge makes, on given facets (for the certificate and for the tests that do not need a closure). */
	static boolean tied(Facets[] facets) {
		return !ties(facets).none();
	}

	/** The ties of the pieces by their facets: taint against occurrences, disjoint classes, the individuals that the schema's witnesses share. */
	static Ties ties(Facets[] facets) {
		List<int[]> pairs = new ArrayList<>();
		List<Set<Object>> clusters = new ArrayList<>();
		Map<Object, List<Integer>> occurrences = new HashMap<>();
		Map<Node, List<Integer>> typed = new HashMap<>();
		for (int i = 0; i < facets.length; i++) {
			for (Object node : facets[i].occurrences()) {
				occurrences.computeIfAbsent(node, k -> new ArrayList<>()).add(i);
			}
			for (Node cls : facets[i].typed()) {
				typed.computeIfAbsent(cls, k -> new ArrayList<>()).add(i);
			}
		}
		int touching = -1;
		for (int i = 0; i < facets.length; i++) {
			if (facets[i].touchesSchemaWitness()) {
				if (touching >= 0) {
					pairs.add(new int[] { touching, i });
				} else {
					touching = i;
				}
			}
			for (Object node : facets[i].taint()) {
				for (int j : occurrences.getOrDefault(node, List.of())) {
					if (j != i) {
						pairs.add(new int[] { i, j });
						Set<Object> cluster = new HashSet<>(facets[i].anchors());
						cluster.add(node);
						clusters.add(cluster);
					}
				}
			}
			for (Node cls : facets[i].needs()) {
				for (int j : typed.getOrDefault(cls, List.of())) {
					if (j != i) {
						pairs.add(new int[] { i, j });
						clusters.add(new HashSet<>(facets[i].anchors()));
					}
				}
			}
		}
		return new Ties(pairs, clusters);
	}

	/**
	 * The memory of the ties that certificates found (fifth part): the individuals that tied pieces, by backend and schema. It is not trusted: a cut is told to keep together the groups that name one of them,
	 * which can only make the pieces bigger; the certificate decides.
	 */
	private static final Map<Reasoner, Map<Object, Set<Set<Object>>>> HINTS = new WeakHashMap<>();
	private static final int HINT_LIMIT = 20_000;

	/** What a test may set to true to see that the certificate decides in the certify mode: it finds no tie (a mutant; no effect in production). */
	static volatile boolean mutantNoCertificate;

	/**
	 * Forgets what is remembered for a backend (a dataset that is closing; see {@link SliceLinks#forget}).
	 *
	 * @param backend the backend of the dataset
	 */
	static void forget(Reasoner backend) {
		synchronized (MEMORY) {
			MEMORY.remove(backend);
		}
		synchronized (PREPARED) {
			PREPARED.remove(backend);
		}
		synchronized (HINTS) {
			HINTS.remove(backend);
		}
	}

	/** Forgets what was remembered of the ties (for the tests: the first world of a schema is the one that the certificate must catch). */
	static void forgetHints() {
		synchronized (HINTS) {
			HINTS.clear();
		}
	}

	/** The clusters of individuals that tied pieces before (each: the individuals of the tie and the tainted individuals of the data of the piece that had them), for this backend and schema (a copy). */
	static Set<Set<Object>> hints(Reasoner backend, List<Triple> schema) {
		Set<Set<Object>> out = new HashSet<>();
		synchronized (HINTS) {
			Map<Object, Set<Set<Object>>> bySchema = HINTS.get(backend);
			Set<Set<Object>> known = bySchema == null ? null : bySchema.get(form(schema).key());
			if (known != null) {
				out.addAll(known);
			}
		}
		// the individuals that the schema's own witnesses share are known before any cut: the certificate would tie every unit that names one of them (Touch), so the groups that name one are put together in advance
		try {
			Set<Object> shared = new HashSet<>();
			for (Object node : prepared(backend, schema).witnessed) {
				if (!node.toString().startsWith("urn:x-merge:")) {
					shared.add(node);
				}
			}
			if (!shared.isEmpty()) {
				out.add(shared);
			}
		} catch (Unmergeable e) {
			// no schema witnesses known: only what was learned
		}
		return out;
	}

	/** Remembers the clusters of individuals that tied pieces. */
	static void learn(Reasoner backend, List<Triple> schema, List<Set<Object>> clusters) {
		if (clusters.isEmpty()) {
			return;
		}
		synchronized (HINTS) {
			Set<Set<Object>> known = HINTS.computeIfAbsent(backend, b -> new HashMap<>()).computeIfAbsent(form(schema).key(), k -> new HashSet<>());
			for (Set<Object> cluster : clusters) {
				if (known.size() < HINT_LIMIT && !cluster.isEmpty() && known.add(new HashSet<>(cluster))) {
					Counters.HINTS_LEARNED.increment();
				}
			}
		}
	}

	/**
	 * The groups that a cut is told to keep together: for each remembered cluster, the groups that name one of its individuals are one. Not trusted (the certificate decides).
	 *
	 * @param groupNodes for each group, the keys of the individuals it names
	 * @return the number of unit of each group
	 */
	static int[] hinted(Set<Set<Object>> hints, List<Set<Object>> groupNodes) {
		int n = groupNodes.size();
		int[] parent = new int[n];
		for (int i = 0; i < n; i++) {
			parent[i] = i;
		}
		Set<Object> wanted = new HashSet<>();
		hints.forEach(wanted::addAll);
		Map<Object, List<Integer>> index = new HashMap<>();
		for (int i = 0; i < n; i++) {
			for (Object node : groupNodes.get(i)) {
				if (wanted.contains(node)) {
					index.computeIfAbsent(node, k -> new ArrayList<>()).add(i);
				}
			}
		}
		for (Set<Object> hint : hints) {
			int head = -1;
			for (Object node : hint) {
				for (int i : index.getOrDefault(node, List.of())) {
					if (head < 0) {
						head = i;
					} else {
						parent[find(parent, i)] = find(parent, head);
					}
				}
			}
		}
		int[] roots = new int[n];
		for (int i = 0; i < n; i++) {
			roots[i] = find(parent, i);
		}
		return dense(roots);
	}

	/** The components of the pieces that the ties join, as a number of component for each piece. */
	static int[] components(int pieces, List<int[]> pairs) {
		int[] parent = new int[pieces];
		for (int i = 0; i < pieces; i++) {
			parent[i] = i;
		}
		for (int[] pair : pairs) {
			parent[find(parent, pair[0])] = find(parent, pair[1]);
		}
		int[] roots = new int[pieces];
		for (int i = 0; i < pieces; i++) {
			roots[i] = find(parent, i);
		}
		return dense(roots);
	}

	/** The system property that, set to false, makes the certificate always read the closures without the restrictions that make witnesses (C1, E09-T141: the reference of the measures); read at each analysis. */
	static final String CLEAN_PROPERTY = "dec.opt.cleanCertificate";

	private static boolean cleanOn() {
		return !"false".equalsIgnoreCase(System.getProperty(CLEAN_PROPERTY));
	}

	/** Whether the individuals that a piece names include one that the witnesses of the schema share. */
	private boolean touchesAny(Set<Object> occurrences) {
		for (Object node : occurrences) {
			if (witnessed.contains(node)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether none of the statements that the facets are read from (the visible ones of the closure of a piece that the schema alone does not have: the ones that name individuals) names a blank node that the
	 * piece does not have, a witness of the data or a node that the schema makes by itself and that the data reach. A rule that makes a witness ({@code makeInstance}: {@code some1b}, {@code some1b2}, {@code min1b}) has the new
	 * node in its head, and the head is a statement that is visible unless it is about a prototype (which is the schema's: the nodes that it is made with are in the closure of the schema alone, and the ones
	 * that the data reach are caught by {@link #touchesAny}); where there is none no derivation went through a witness.
	 */
	private static boolean namesNoNewBlank(List<Triple> read, Set<Node> input) {
		for (Triple t : read) {
			if ((t.getSubject().isBlank() && !input.contains(t.getSubject())) || (t.getObject().isBlank() && !input.contains(t.getObject()))) {
				return false;
			}
		}
		return true;
	}

	private static void addIndividual(Node node, Set<Node> input, Set<Object> occurrences, Set<Object> taint) {
		if (node.isBlank() && !input.contains(node)) {
			return;
		}
		Object key = Slicing.key(node);
		occurrences.add(key);
		if (taint != null) {
			taint.add(key);
		}
	}

	/**
	 * The blank nodes that the schema makes by itself, each named by what it stands for: the prototype of a class ({@code P:<class>}, the object of {@code rb:prototype}), and the witness that has a prototype (or one of
	 * these witnesses) for subject by a property ({@code <name of the subject>|<property>}), read in the closure with the hidden statements. Every closure has its own blank nodes for them, and the same names.
	 */
	private static Map<Node, String> schemaBlanks(List<Triple> full, Set<Node> input, Map<Node, String> names) {
		Map<Node, String> own = new HashMap<>();
		for (Triple t : full) {
			// the prototype of an enumeration is the same as its member, and the rule of equality copies the statement to the member: only the blank nodes are the schema's own
			if (t.getPredicate().isURI() && t.getPredicate().getURI().equals(PROTOTYPE) && t.getObject().isBlank() && !input.contains(t.getObject())) {
				own.putIfAbsent(t.getObject(), "P:" + names.getOrDefault(t.getSubject(), t.getSubject().toString()));
			}
		}
		boolean grown = true;
		while (grown) {
			grown = false;
			for (Triple t : full) {
				// the edge of the witness of a prototype is a property of the data: not a type, and not an identity (the rule of disjoint classes gives a prototype a difference with every witness of the other class)
				boolean type = t.getPredicate().isURI() && (t.getPredicate().getURI().equals(TYPE) || t.getPredicate().getURI().equals(OWL_NS + "differentFrom") || t.getPredicate().getURI().equals(OWL_NS + "sameAs"));
				if (!type && own.containsKey(t.getSubject()) && t.getObject().isBlank() && !input.contains(t.getObject()) && !own.containsKey(t.getObject())) {
					own.put(t.getObject(), own.get(t.getSubject()) + "|" + t.getPredicate());
					grown = true;
				}
			}
		}
		return own;
	}
}
