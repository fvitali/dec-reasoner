/*
 * SPDX-License-Identifier: MIT
 * CommonSeed.java - the closure of what many worlds hold in common, given to the fixed point of each world as a start.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.OWL_NS;
import static org.w3id.conjectures.DecUtils.RDFS_NS;
import static org.w3id.conjectures.DecUtils.RDF_NS;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.ClauseEntry;
import org.apache.jena.reasoner.rulesys.FBRuleReasoner;
import org.apache.jena.reasoner.rulesys.Functor;
import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasoner;
import org.apache.jena.reasoner.rulesys.Rule;

/**
 * The seed of the fixed point of a world (intervention 3 of {@code docs/paper/progetto-cause-residue.md}, switch {@value #PROPERTY}, off by default). The worlds of a dataset hold a
 * large part in common (the shared schema and identities, the same in all of them), and each of them closes it again: a run of the backend derives its consequences, and the later
 * runs derive what those make visible (the reflexive statements of the terms just typed), so a world of OWL Mini or Full takes three or four runs of which the last two add one or
 * two statements. If the closure of the common part is given to the first run with the input, the consequences of the common part are already there and the later runs have little left.
 *
 * <p><b>Why the answer is equivalent.</b> Let {@code F} be the operator of the fixed point ({@link BackendClosure}). The rules of the backend are monotone, so for the ground statements
 * {@code F} is monotone and idempotent: if {@code C} is contained in the input {@code G}, then {@code F(C)} is contained in {@code F(G)}, so {@code G ⊆ G ∪ F(C) ⊆ F(G)} and the ground part of
 * {@code F(G ∪ F(C))} is that of {@code F(G)}. The condition {@code C ⊆ G} is <em>checked</em>, statement by statement, for every world: a candidate that is not contained is not used. What is kept of
 * {@code F(C)} is only ground statements that are not axioms of the backend. But the blank nodes are not a function of the statements: the answer with the seed and the one without it are
 * <em>equivalent</em> (the same ground statements, and each blank node of one maps into the other, in both directions: {@link BlankHomomorphism}), not equal, and the equivalence needs one more
 * premise. A rule with a guard that reads the graph ({@code noValue}) is not monotone: Jena OWL Full makes a witness {@code x p _:b} of {@code C ⊑ some(p, D)} or {@code C ⊑ min(p, 1)} only if no statement
 * {@code x p *} is stored ({@code min1b}, {@code some1b}), and generates those rules only if {@code D ⊑ C} is not stored ({@code some1}). A seed that gives {@code x p y} or {@code D ⊑ C} earlier than the
 * run would derive it takes the witness away, and the answer no longer says that {@code x} has a {@code p} of type {@code D}. So the rules of the backend are read ({@link Guards}): with no
 * such guard (OWL Mini and Micro) the seed is used as it is; with the guards of OWL Full it is used only if the restrictions of the world are <em>certified</em> ({@link #certified}: every instance of an
 * existential restriction has its value in the data, or a ground value of the right type, so the witness is redundant in both answers), before the run with the seed and after it, and the world is closed
 * without the seed otherwise (so equal by definition); with a guard that is not known the seed is not used. The argument is in {@code docs/paper/progetto-cause-residue.md} section 8. The one rule that
 * reads the graph in a way that is not a function of its statements, {@code oneOf2} with {@code listEqual}, is not covered: it depends on the order of the statements, as it does for any
 * input.
 *
 * <p><b>How the common part is recognised.</b> By content, with no knowledge of the dataset: the candidates are sets of statements. The first world seen proposes nothing; for the next
 * ones, if no candidate is contained in the input, the new candidate is the part that the input has in common with the largest overlapping candidate (strictly smaller than it), or, if
 * none overlaps enough, with the input before it; it is a candidate only if it has at least {@value #DEFAULT_MIN} statements ({@value #MIN_PROPERTY}, read at each use) and the closure of
 * the candidate is computed once, by the caller (the cost is a closure of the common part: tenths of a second at ten thousand data statements). At most {@value #CANDIDATES} candidates
 * are kept and at most {@value #COMPUTATIONS} closures are computed in the life of an instance, so a dataset whose worlds have nothing in common pays a bounded cost; a world that does not
 * contain the common part, or any candidate, is closed as it always was.
 *
 * <p>State: one instance per {@link BackendClosure}, so per evaluation: the candidates, the input before the last one and the number of closures computed. The methods are synchronized, and
 * the closure of a candidate is computed outside the lock. Used by {@link BackendClosure}.
 */
final class CommonSeed {
	/** The system property that turns the seed on (off by default), read at each world. */
	static final String PROPERTY = "dec.opt.seedCommon";
	/** The system property with the fewest statements of a candidate (default {@value #DEFAULT_MIN}; a test lowers it to use small worlds), read at each use. */
	static final String MIN_PROPERTY = "dec.opt.seedCommon.min";
	static final int DEFAULT_MIN = 30;
	/** The candidates kept at the same time. */
	static final int CANDIDATES = 4;
	/** The closures of a candidate computed by one instance, at most. */
	static final int COMPUTATIONS = 8;

	private static final String RUBRIK_PROTOTYPE = "urn:x-hp-jena:rubrik/prototype";
	private static final Node TYPE = NodeFactory.createURI(RDF_NS + "type");
	private static final Node SUB_CLASS_OF = NodeFactory.createURI(RDFS_NS + "subClassOf");
	private static final Node ON_PROPERTY = NodeFactory.createURI(OWL_NS + "onProperty");
	private static final Node SOME_VALUES_FROM = NodeFactory.createURI(OWL_NS + "someValuesFrom");
	private static final Set<Node> MINIMUMS = Set.of(NodeFactory.createURI(OWL_NS + "minCardinality"), NodeFactory.createURI(OWL_NS + "cardinality"));

	/** What the rules of a backend do with a seed: the guards that read the graph decide whether the seed can be used and how. */
	enum Guards {
		/** No rule has a guard that reads the graph, but the private one of the prototypes: the seed is used as it is. */
		NONE,
		/** The guards of OWL Full ({@code min1b}, {@code some1b}, {@code some1}), and no other: the seed is used if the restrictions of the world are {@linkplain CommonSeed#certified certified}. */
		CERTIFIED,
		/** A guard that is not known, or a backend that is not a rule engine: the seed is not used. */
		FORBIDDEN
	}

	/** A common part and what the backend derives from it: ground, without axioms of the backend, and with none of the statements of the part. */
	private record Candidate(Set<Triple> common, Set<Triple> derived) {
	}

	private final Reasoner backend;
	private final Guards guards;
	private final List<Candidate> candidates = new ArrayList<>();
	private Set<Triple> before;
	private int computed;

	/**
	 * Creates the seeds of the worlds of one backend.
	 *
	 * @param backend the backend whose closure is the fixed point (its axioms are not part of a seed)
	 */
	CommonSeed(Reasoner backend) {
		this.backend = backend;
		this.guards = guardsOf(backend);
	}

	/**
	 * Reads the guards ({@code noValue}) in the rules of a backend, the hybrid rules included and the rules of validation (which the closure never turns on) left out. A guard on the
	 * {@code rb:prototype} of a class is private (only the rule that makes the prototype writes it, and the seed has no blank node or hidden one); a guard with a variable predicate is the one
	 * of {@code min1b} and {@code some1b}, one on {@code rdfs:subClassOf} the one of {@code some1}; any other is not known.
	 *
	 * @param backend the domain inference backend
	 * @return what the seed can do with it
	 */
	static Guards guardsOf(Reasoner backend) {
		List<Rule> rules = backend instanceof FBRuleReasoner fb ? fb.getRules() : backend instanceof GenericRuleReasoner generic ? generic.getRules() : null;
		if (rules == null) {
			return Guards.FORBIDDEN;
		}
		boolean reads = false;
		for (List<ClauseEntry> body : SliceRules.activeBodies(rules)) {
			for (ClauseEntry clause : body) {
				if (!(clause instanceof Functor f) || !f.getName().equals("noValue")) {
					continue;
				}
				Node predicate = f.getArgs().length > 1 ? f.getArgs()[1] : null;
				if (predicate != null && predicate.isURI() && predicate.getURI().equals(RUBRIK_PROTOTYPE)) {
					continue;
				}
				if (predicate == null || !predicate.isVariable() && !SUB_CLASS_OF.equals(predicate)) {
					return Guards.FORBIDDEN;
				}
				reads = true;
			}
		}
		if (!reads) {
			return Guards.NONE;
		}
		return backend instanceof OWLFBRuleReasoner ? Guards.CERTIFIED : Guards.FORBIDDEN;
	}

	/** @return true if {@value #PROPERTY} is true */
	static boolean enabled() {
		return Boolean.getBoolean(PROPERTY);
	}

	private static int min() {
		return Math.max(1, Integer.getInteger(MIN_PROPERTY, DEFAULT_MIN));
	}

	/**
	 * The statements to add to the input of a world before the fixed point: the consequences of a common part that the input contains, which the input does not have.
	 *
	 * @param input the statements of the world, not written
	 * @param deduce what the backend adds to a graph to its fixed point without a seed, or null if a run lacks a statement of the graph (then the candidate is not used)
	 * @return the statements to add (not in the input, ground, no axiom of the backend), or an empty set if no common part is known for this world
	 */
	Set<Triple> seedFor(Graph input, Function<Graph, Graph> deduce) {
		if (guards == Guards.FORBIDDEN) {
			return Set.of();
		}
		Set<Triple> now = triplesOf(input);
		Candidate chosen;
		Set<Triple> proposal = null;
		synchronized (this) {
			Set<Triple> last = before;
			before = now;
			chosen = largestIn(now);
			if (chosen == null && computed < COMPUTATIONS) {
				proposal = proposalFor(now, last);
			}
			if (proposal != null) {
				computed++;
			}
		}
		if (chosen == null && proposal != null) {
			chosen = candidateOf(proposal, deduce);
		}
		if (chosen == null) {
			return Set.of();
		}
		Set<Triple> seed = new HashSet<>(chosen.derived());
		seed.removeIf(now::contains);
		if (guards == Guards.CERTIFIED && !seed.isEmpty()) {
			Set<Triple> seeded = new HashSet<>(now);
			seeded.addAll(seed);
			if (!certified(now, seeded)) {
				return Set.of();
			}
		}
		return seed;
	}

	/**
	 * Whether the answer of a world closed from a seed can be kept (the second use of {@link #certified}, on the statements the run derived). True if the backend has no guard that reads the graph;
	 * for the guards of OWL Full, whether the restrictions of the world are certified in the input, the seed and the answer together.
	 *
	 * @param input the statements of the world
	 * @param seed what was added to the input before the run
	 * @param deduced what the run added to the input with the seed
	 * @return true if the answer is equivalent to the one without the seed
	 */
	boolean answerCertified(Graph input, Graph seed, Graph deduced) {
		if (guards != Guards.CERTIFIED) {
			return guards == Guards.NONE;
		}
		Set<Triple> given = triplesOf(input);
		Set<Triple> all = new HashSet<>(given);
		all.addAll(triplesOf(seed));
		all.addAll(triplesOf(deduced));
		return certified(given, all);
	}

	/**
	 * The certificate of the existential restrictions of a world, for the guards of OWL Full (see the class comment). Every node {@code R} with {@code owl:onProperty P} and a facet that Jena turns
	 * into {@code some} or {@code min} ({@code owl:someValuesFrom D}, {@code owl:minCardinality}, {@code owl:cardinality}) and every {@code x} with {@code x rdf:type R} in the closure must be
	 * <i>resolved</i>: {@code x P n} is among the given statements of the world (stored in every run, so the guard fails in the same way with and without the seed), or {@code n} is ground, with
	 * {@code x P n} and {@code n rdf:type D} for every filler {@code D}, in the closure (a true witness, that the same closure without the seed has too). And no filler {@code D} may be below a class
	 * {@code C} with {@code C ⊑ R} ({@code some1} is guarded by {@code noValue(D ⊑ C)}, and the seed may have given {@code D ⊑ C} earlier). It reads more than it must (any value of the cardinality, any
	 * node as {@code x}): a false alarm only costs the seed of that world.
	 *
	 * @param given the statements of the world
	 * @param closure the statements of the world, the seed and what the backend derived (a superset of {@code given})
	 * @return true if no restriction can have lost a witness to the seed
	 */
	static boolean certified(Set<Triple> given, Set<Triple> closure) {
		Map<Node, Set<Node>> properties = new HashMap<>();
		Map<Node, Set<Node>> fillers = new HashMap<>();
		Set<Node> minimums = new HashSet<>();
		for (Triple t : closure) {
			Node predicate = t.getPredicate();
			if (ON_PROPERTY.equals(predicate)) {
				properties.computeIfAbsent(t.getSubject(), k -> new HashSet<>()).add(t.getObject());
			} else if (SOME_VALUES_FROM.equals(predicate)) {
				fillers.computeIfAbsent(t.getSubject(), k -> new HashSet<>()).add(t.getObject());
			} else if (MINIMUMS.contains(predicate)) {
				minimums.add(t.getSubject());
			}
		}
		Set<Node> restrictions = new HashSet<>();
		Set<Node> allFillers = new HashSet<>();
		for (Node restriction : properties.keySet()) {
			if (fillers.containsKey(restriction) || minimums.contains(restriction)) {
				restrictions.add(restriction);
				allFillers.addAll(fillers.getOrDefault(restriction, Set.of()));
			}
		}
		if (restrictions.isEmpty()) {
			return true;
		}
		Map<Node, Set<Node>> instances = new HashMap<>();
		Map<Node, Set<Node>> above = new HashMap<>();
		Set<Node> watched = new HashSet<>();
		for (Node restriction : restrictions) {
			watched.addAll(properties.get(restriction));
		}
		for (Triple t : closure) {
			if (TYPE.equals(t.getPredicate()) && restrictions.contains(t.getObject())) {
				instances.computeIfAbsent(t.getObject(), k -> new HashSet<>()).add(t.getSubject());
			} else if (SUB_CLASS_OF.equals(t.getPredicate()) && allFillers.contains(t.getSubject())) {
				above.computeIfAbsent(t.getSubject(), k -> new HashSet<>()).add(t.getObject());
			}
		}
		for (Node restriction : restrictions) {
			for (Node filler : fillers.getOrDefault(restriction, Set.of())) {
				for (Node over : above.getOrDefault(filler, Set.of())) {
					if (over.equals(restriction) || closure.contains(Triple.create(over, SUB_CLASS_OF, restriction))) {
						return false;
					}
				}
			}
		}
		Set<Node> everyInstance = new HashSet<>();
		instances.values().forEach(everyInstance::addAll);
		Map<List<Node>, Set<Node>> values = new HashMap<>();
		for (Triple t : closure) {
			if (watched.contains(t.getPredicate()) && everyInstance.contains(t.getSubject())) {
				values.computeIfAbsent(List.of(t.getSubject(), t.getPredicate()), k -> new HashSet<>()).add(t.getObject());
			}
		}
		Set<List<Node>> givenPairs = new HashSet<>();
		for (Triple t : given) {
			if (watched.contains(t.getPredicate())) {
				givenPairs.add(List.of(t.getSubject(), t.getPredicate()));
			}
		}
		for (Node restriction : restrictions) {
			for (Node x : instances.getOrDefault(restriction, Set.of())) {
				for (Node property : properties.get(restriction)) {
					List<Node> key = List.of(x, property);
					if (!givenPairs.contains(key) && !hasWitness(values.getOrDefault(key, Set.of()), fillers.getOrDefault(restriction, Set.of()), closure)) {
						return false;
					}
				}
			}
		}
		return true;
	}

	/** Whether one of the values is ground and has every type of the fillers. */
	private static boolean hasWitness(Set<Node> values, Set<Node> fillers, Set<Triple> closure) {
		for (Node value : values) {
			if (value.isBlank()) {
				continue;
			}
			boolean typed = true;
			for (Node filler : fillers) {
				typed &= closure.contains(Triple.create(value, TYPE, filler));
			}
			if (typed) {
				return true;
			}
		}
		return false;
	}

	/** The largest candidate that all of whose statements the world has, or null. */
	private Candidate largestIn(Set<Triple> now) {
		Candidate best = null;
		for (Candidate candidate : candidates) {
			if ((best == null || candidate.common().size() > best.common().size()) && now.containsAll(candidate.common())) {
				best = candidate;
			}
		}
		return best;
	}

	/** The new common part to close: what the world shares with the candidate that overlaps it most, else with the world before it; null if that is too little. */
	private Set<Triple> proposalFor(Set<Triple> now, Set<Triple> last) {
		Set<Triple> best = null;
		for (Candidate candidate : candidates) {
			Set<Triple> shared = intersection(candidate.common(), now);
			if (best == null || shared.size() > best.size()) {
				best = shared;
			}
		}
		if (best == null || best.size() < min()) {
			best = last == null ? null : intersection(last, now);
		}
		return best == null || best.size() < min() ? null : best;
	}

	/** Closes a common part and keeps it as a candidate; null if the backend cannot say (a rule hides a statement of the part). */
	private Candidate candidateOf(Set<Triple> common, Function<Graph, Graph> deduce) {
		Graph part = new SetGraph();
		common.forEach(part::add);
		Graph deduced = deduce.apply(part);
		if (deduced == null) {
			return null;
		}
		Graph axioms = BackendAxioms.closedGraph(backend);
		Set<Triple> notGiven = BackendAxioms.notGivenAgain(backend);
		Set<Triple> derived = new HashSet<>();
		var all = deduced.find();
		try {
			while (all.hasNext()) {
				Triple t = all.next();
				if (isGround(t) && !common.contains(t) && !notGiven.contains(t) && !axioms.contains(t)) {
					derived.add(t);
				}
			}
		} finally {
			all.close();
		}
		Candidate candidate = new Candidate(common, derived);
		synchronized (this) {
			if (candidates.size() >= CANDIDATES) {
				candidates.remove(0);
			}
			candidates.add(candidate);
		}
		return candidate;
	}

	private static boolean isGround(Triple t) {
		return !t.getSubject().isBlank() && !t.getObject().isBlank();
	}

	private static Set<Triple> intersection(Set<Triple> first, Set<Triple> second) {
		Set<Triple> smaller = first.size() <= second.size() ? first : second;
		Set<Triple> larger = smaller == first ? second : first;
		Set<Triple> both = new HashSet<>();
		for (Triple t : smaller) {
			if (larger.contains(t)) {
				both.add(t);
			}
		}
		return both;
	}

	private static Set<Triple> triplesOf(Graph graph) {
		Set<Triple> all = new HashSet<>();
		var triples = graph.find();
		try {
			while (triples.hasNext()) {
				all.add(triples.next());
			}
		} finally {
			triples.close();
		}
		return all;
	}
}
