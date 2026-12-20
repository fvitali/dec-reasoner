/*
 * SPDX-License-Identifier: MIT
 * ForwardEquality.java - the twin of the OWL Mini and Full reasoners of Jena whose substitution of owl:sameAs is run forward, for the fixed point of the backend.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import org.apache.jena.reasoner.InfGraph;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.FBRuleInfGraph;
import org.apache.jena.reasoner.rulesys.FBRuleReasoner;
import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.reasoner.rulesys.OWLMiniReasoner;
import org.apache.jena.reasoner.rulesys.OWLMiniReasonerFactory;
import org.apache.jena.reasoner.rulesys.Rule;
import org.apache.jena.shared.impl.JenaParameters;

/**
 * The twin of a standard OWL Mini or Full reasoner of Jena (step 1 of {@code docs/paper/progetto-uguaglianza-full.md}): the same rules, read from the reasoner, but the rule
 * {@code equality1}, which gives each pair {@code X owl:sameAs Y} two backward rules with a free predicate that the engine tables and whose completion check is quadratic in the goals, is
 * replaced by the same Horn clauses as two forward rules, {@code eqS} and {@code eqO}, that the RETE network evaluates with indexed joins.
 *
 * <p>Used only for the runs of {@link BackendClosure} to the fixed point, and only with {@code -Ddec.opt.forwardEquality=true} (off by default, read at each evaluation). There the repetition
 * makes the twin exact: the closed sets of the two rule sets are the same, so are their fixed points (up to the blank nodes the backend invents, {@link RenamedBlanks}). The controls
 * of {@link OwlControl}, which run once on graphs that are not closed, keep the standard reasoner. A reasoner that is not the standard Mini or Full (RDFS, Micro, the user's rules, a
 * subclass) or that has no {@code equality1} is its own twin.
 *
 * <p>Jena keeps the preload of OWL Full in a static field, so a Full twin overrides {@link OWLFBRuleReasoner#getPreload} with an instance one: it stays an
 * {@code OWLFBRuleReasoner}, as {@link SchemaBinding} and {@link OwlControl} ask, and neither poisons nor is poisoned by the standard instances. State: the twins, by reasoner, so they live as long as it does; safe for several threads.
 */
final class ForwardEquality {
	/** The system property that, set to true, runs the fixed point of the backend with the forward substitution of {@code owl:sameAs} (off by default, read at each evaluation). */
	static final String PROPERTY = "dec.opt.forwardEquality";

	/**
	 * The system property that, set to true, restricts {@code oneOf3} in the twin to {@code owl:sameAs} (intervention 1 of {@code docs/paper/progetto-cause-residue.md}; off by default,
	 * read at each evaluation, and it matters only when the twin is on). The rule says only "each instance of a single enumeration is the member": the substitution in the other
	 * predicates is done by {@code eqO}. Lemma 3 of the design: the closed sets are the same ({@code oneOf3} with a free predicate is a variant of the goal {@code (?,?,?)}, and it is read
	 * again for each blank node equal to the member). A run does not produce the same set (the ground statements {@code (Y P x)} come a round later), but the fixed point does, in its part
	 * without blank nodes; the witnesses of the part with blank nodes vary from run to run as with the standard reasoner. Not applied to {@link OwlControl}, which keeps the standard reasoner.
	 */
	static final String ONE_OF_PROPERTY = "dec.opt.oneOfSameAs";

	private static final String SAME_AS = "<http://www.w3.org/2002/07/owl#sameAs>";
	private static final String SUBSTITUTED = "equality1";
	private static final String ONE_OF = "oneOf3";
	private static final String ONE_OF_SAME_AS = "[oneOf3s: (?C <http://www.w3.org/2002/07/owl#oneOf> ?l), (?l <http://www.w3.org/1999/02/22-rdf-syntax-ns#first> ?x), "
			+ "(?l <http://www.w3.org/1999/02/22-rdf-syntax-ns#rest> <http://www.w3.org/1999/02/22-rdf-syntax-ns#nil>) -> "
			+ "[ (?I " + SAME_AS + " ?x) <- (?I <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> ?C), (?I " + SAME_AS + " ?I) ] ]";
	private static final String EQ_S = "[eqS: (?X " + SAME_AS + " ?Y), (?X ?P ?V), notEqual(?X,?Y) -> (?Y ?P ?V)]";
	private static final String EQ_O = "[eqO: (?X " + SAME_AS + " ?Y), (?V ?P ?X), notEqual(?X,?Y) -> (?V ?P ?Y)]";

	/** The twins by reasoner, [0] with the standard {@code oneOf3} and [1] with {@code oneOf3s}; a twin holds no reference to the reasoner it comes from. */
	private static final Map<Reasoner, Reasoner[]> TWINS = new WeakHashMap<>();

	private ForwardEquality() {
	}

	/**
	 * Whether the property asks for the forward substitution.
	 *
	 * @return true if {@value #PROPERTY} is true
	 */
	static boolean on() {
		return Boolean.getBoolean(PROPERTY);
	}

	/**
	 * Whether the property asks for {@code oneOf3} restricted to {@code owl:sameAs} in the twin.
	 *
	 * @return true if {@value #ONE_OF_PROPERTY} is true
	 */
	static boolean oneOfSameAs() {
		return Boolean.getBoolean(ONE_OF_PROPERTY);
	}

	/**
	 * The reasoner to run the fixed point with: the twin if the property is on and the backend is a standard OWL Mini or Full, else the backend.
	 *
	 * @param backend the domain inference backend
	 * @return the backend or its twin
	 */
	static Reasoner forFixedPoint(Reasoner backend) {
		return on() ? twin(backend) : backend;
	}

	/**
	 * The twin of a backend, whatever {@value #PROPERTY} says; {@value #ONE_OF_PROPERTY} chooses the form of {@code oneOf3}.
	 *
	 * @param backend the domain inference backend
	 * @return the twin of a standard OWL Mini or Full reasoner with {@code equality1}, else the backend itself
	 */
	static Reasoner twin(Reasoner backend) {
		boolean full = backend.getClass() == OWLFBRuleReasoner.class;
		boolean mini = backend.getClass() == OWLMiniReasoner.class;
		if (!full && !mini || backend instanceof FBRuleReasoner rules && rules.getBoundSchema() != null) {
			return backend;
		}
		synchronized (TWINS) {
			Reasoner[] known = TWINS.computeIfAbsent(backend, key -> new Reasoner[2]);
			int slot = oneOfSameAs() ? 1 : 0;
			if (known[slot] == null) {
				known[slot] = make(backend, full, slot == 1);
			}
			return known[slot];
		}
	}

	private static Reasoner make(Reasoner backend, boolean full, boolean restricted) {
		List<Rule> rules = rulesOf(backend, restricted);
		if (rules == null) {
			return backend;
		}
		return build(full, rules);
	}

	/**
	 * A standard Mini or Full reasoner with the rules given, built as a twin is (a Full one has its own preload).
	 *
	 * @param full true for OWL Full, false for OWL Mini
	 * @param rules the rules of the reasoner
	 * @return the reasoner
	 */
	static Reasoner build(boolean full, List<Rule> rules) {
		if (full) {
			return new FullTwin(rules);
		}
		OWLMiniReasoner twin = new OWLMiniReasoner(OWLMiniReasonerFactory.theInstance());
		twin.setRules(rules);
		return twin;
	}

	/** The rules of the reasoner with {@code equality1} replaced by {@code eqS} and {@code eqO}, or null if it has none; with {@code restricted}, {@code oneOf3} is {@code oneOf3s}. */
	private static List<Rule> rulesOf(Reasoner backend, boolean restricted) {
		List<Rule> given = backend instanceof FBRuleReasoner rules ? rules.getRules() : ((GenericRuleReasoner) backend).getRules();
		List<Rule> changed = new ArrayList<>(given.size() + 1);
		boolean found = false;
		for (Rule rule : given) {
			if (SUBSTITUTED.equals(rule.getName())) {
				found = true;
				changed.add(Rule.parseRule(EQ_S));
				changed.add(Rule.parseRule(EQ_O));
			} else if (restricted && ONE_OF.equals(rule.getName())) {
				changed.add(Rule.parseRule(ONE_OF_SAME_AS));
			} else {
				changed.add(rule);
			}
		}
		return found ? List.copyOf(changed) : null;
	}

	/** The OWL Full reasoner with the forward substitution: the preload is of the instance, built as Jena builds the static one. */
	private static final class FullTwin extends OWLFBRuleReasoner {
		private FBRuleInfGraph ownPreload;

		FullTwin(List<Rule> rules) {
			super(OWLFBRuleReasonerFactory.theInstance());
			setRules(rules);
		}

		@Override
		public synchronized InfGraph getPreload() {
			if (ownPreload == null) {
				// the steps of Jena 5.1.0 (OWLFBRuleReasoner#getPreload), under the lock of the class and with the filtering of hidden nodes on while the preload is prepared
				synchronized (OWLFBRuleReasoner.class) {
					boolean filtering = JenaParameters.enableFilteringOfHiddenInfNodes;
					JenaParameters.enableFilteringOfHiddenInfNodes = true;
					try {
						FBRuleInfGraph graph = new FBRuleInfGraph(this, rules, null);
						graph.prepare();
						ownPreload = graph;
					} finally {
						JenaParameters.enableFilteringOfHiddenInfNodes = filtering;
					}
				}
			}
			return ownPreload;
		}
	}
}
