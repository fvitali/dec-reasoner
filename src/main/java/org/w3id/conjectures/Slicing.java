/*
 * SPDX-License-Identifier: MIT
 * Slicing.java - cuts the content of a world in groups of statements that no rule of the backend can join, so that each is closed apart.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.OWL_NS;
import static org.w3id.conjectures.DecUtils.RDFS_NS;
import static org.w3id.conjectures.DecUtils.RDF_NS;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;

/**
 * The slicing of the content of a world, the idea of the user: once the statements that go into the backend are known, they are cut in groups, each is closed with the
 * schema, and the closure of the world is the union of the closures. The 1.0 did it by hand, cutting the data of the paintings in works that no term ties together; here the cut
 * is found from the content and from the rules of the backend ({@link SliceRules}), never from what the data are about, and it keeps together what a rule can join. The guarantee,
 * with the proof, is in {@code docs/paper/slicing-nei-mondi.md}; here it is in short.
 *
 * <p>The statements are told apart as <i>schema</i> (a predicate of the vocabularies, or a typing with a class of the vocabularies: every slice has all of them) and <i>data</i>
 * (the rest, with {@code owl:sameAs}, {@code owl:differentFrom} and the annotations). The schema must be made only of the constructs listed in {@link SliceSchema#PREDICATES} and
 * {@link SliceSchema#TYPES}, or the world is not sliced. The data are cut by tying their nodes, and a statement goes to the group of its subject:
 * <ol>
 * <li>the statements of one subject are one group;</li>
 * <li>the subject and the object of a statement are tied when the rules read its predicate along a chain ({@link SliceSchema#needs}: a transitive, symmetric or inverse property, one
 * with a restriction on a value or a range, or tied to such a one by a sub-property or an equivalence), and of an {@code owl:sameAs} or {@code owl:differentFrom}; the subjects that have
 * the same object are tied when the property is inverse functional;</li>
 * <li>the identity: the nodes that a rule may make the same ({@code identified}: the ends of an explicit identity, and what the functional, inverse functional or cardinality-restricted
 * properties, and the ones tied to them, say of them, taken to the fixed point; the members and the instances of an enumeration) are tied to the subject of every statement that has
 * them as object, because the rules of equality copy the statements of a name to its equal;</li>
 * <li>the instances of two disjoint classes, when both have some, are one group (a rule derives {@code owl:differentFrom} for every pair), and so are the instances of an enumeration
 * with its members (a rule gives the value of the enumeration to whatever has an instance as object), and the instances of a restriction on a value ({@code owl:hasValue}) with the
 * value (a rule gives every instance the statement {@code instance property value}): the value is taken as a member, so what has it as object is tied to its subject, and what the
 * functional, inverse functional or cardinality-restricted properties say of the statement that the data do not have is read as if they had it.</li>
 * </ol>
 * What the instances of a class are is taken from above: the nodes typed with it or with a class below it (a sub-class, an equivalent class, a class that a restriction on it is
 * sub-class of), the subjects and objects of the properties that have it as domain or range, the objects of the restrictions that have it as filler, and its members.
 *
 * <p>A world is not sliced when the switch {@value #PROPERTY} is off ({@code false}; it is on by default), the backend is not of a shape that {@link SliceRules} knows, the data have fewer
 * statements than {@value #MIN_PROPERTY} (100 by default: the cost of closing the schema once for each group is more than the cut gains), or the groups are too few or too big to
 * be worth it; the answer is then the one without it. Where it is sliced the groups are put together in at most {@value #SLICES_PROPERTY} slices (the number of the processors by default).
 *
 * <p>State: none; {@link #plan} is a function of the content and the backend. Used by {@link BackendClosure}.
 */
final class Slicing {
	/** The system property of the slicing: on by default, {@code false} turns it off. Read at each closure. */
	static final String PROPERTY = "dec.opt.slicing";
	/** The system property with the fewest data statements of a world that are sliced. */
	static final String MIN_PROPERTY = "dec.opt.slicing.min";
	/** The system property with the most slices a world is cut in. */
	static final String SLICES_PROPERTY = "dec.opt.slicing.slices";
	/**
	 * The system property with the most statements of data that a slice has (unset or 0: the groups are put in at most {@value #SLICES_PROPERTY} slices, as before). With it the
	 * groups are put together in as many slices as it takes, none with more than that, unless a group is bigger by itself, which is a slice alone; the slices are run on a pool of
	 * {@code dec.opt.slicing.threads} threads (the number of the processors by default).
	 */
	static final String MAX_SLICE_PROPERTY = "dec.opt.slicing.maxSlice";
	/**
	 * The system property that lets the slicing act when the backend is run once, as Jena does; on by default, read at each closure, and only with the master switch
	 * {@value #PROPERTY}. Off, a world that is closed with one run is not cut (as before E08-T082a). The fixed point of the backend is the other mode, {@value BackendClosure#FIXED_POINT_PROPERTY}.
	 */
	static final String ONE_PASS_PROPERTY = "dec.opt.slicing.onePass";
	/** The system property that makes each sliced closure print one line of what it cut (for the bench; off by default). */
	static final String TRACE_PROPERTY = "dec.opt.slicing.trace";
	private static final int DEFAULT_MIN = 100;
	/** A world where the biggest slice has more than this part of the data is not sliced: nothing is gained. */
	private static final double BIGGEST = 0.8;

	/** The properties of the vocabularies that are data: no rule reads them but the ones with a variable predicate. */
	private static final Set<String> ANNOTATIONS = Set.of(RDFS_NS + "label", RDFS_NS + "comment", RDFS_NS + "seeAlso", RDFS_NS + "isDefinedBy", OWL_NS + "versionInfo");
	static final Set<String> TOP_CLASSES = Set.of(OWL_NS + "Thing", RDFS_NS + "Resource", RDFS_NS + "Literal");
	static final String TYPE = RDF_NS + "type";
	private static final String SAME_AS = OWL_NS + "sameAs";
	private static final String DIFFERENT_FROM = OWL_NS + "differentFrom";

	private static final DecLog log = DecLog.of(DecLog.DATASET);
	/** What a test or the bench may watch: the plan of every closure that is sliced (null: nothing watches). */
	static volatile Consumer<Plan> observer;
	/** What a test or the bench may watch: why a closure that was asked to be sliced is not. */
	static volatile Consumer<String> declined;
	/** What the bench may watch: the time of each run of the slices of a closure, and how many slices it ran ({@link SlicedRounds}); null: nothing watches. */
	static volatile Consumer<String> rounds;

	/**
	 * A world cut in slices.
	 *
	 * @param schema the statements of schema, which every slice has
	 * @param slices the data, cut: the statements of each slice
	 * @param invents whether the backend makes nodes from the schema alone ({@link SliceRules#inventsFromSchema}): the schema is then run apart too ({@link SlicedRounds})
	 * @param memberOwner the slice that has the statements about each member of an enumeration (the members, the instances of the enumeration and what is tied to them are in one slice), -1 if the
	 *        data say nothing of it
	 * @param derived the statements that the schema has more than the world has, when {@code invents}: the classes that only the data have, typed as classes, so that every slice has
	 *        the prototype of each of them ({@link SlicedRounds}); they are what the backend derives of the data for the world, and the answer has them
	 * @param terms the nodes that every slice has: the ones the statements of the schema mention (the members of an enumeration too), and the predicates and the classes of the data
	 * @param groups how many groups of nodes were found before they were put together in slices
	 * @param biggest how many statements the biggest of the groups has
	 */
	record Plan(Graph schema, boolean invents, Set<Triple> derived, Map<Node, Integer> memberOwner, List<Graph> slices, Set<Node> terms, int groups, int biggest) {
	}

	private Slicing() {
	}

	/** The fewest data statements that a graph must have to be cut ({@value #MIN_PROPERTY}, 100 when unset; read at each use). */
	static int minimum() {
		return Integer.getInteger(MIN_PROPERTY, DEFAULT_MIN);
	}

	/** Whether the switch is on (read at each closure; true when unset). */
	static boolean enabled() {
		return !"false".equalsIgnoreCase(System.getProperty(PROPERTY));
	}

	/** Whether a world closed with one run of the backend is cut when the switch is on (read at each closure; true when unset). */
	static boolean onePassEnabled() {
		return !"false".equalsIgnoreCase(System.getProperty(ONE_PASS_PROPERTY));
	}

	/**
	 * Cuts the content of a world, if it can be.
	 *
	 * @param input the statements that the backend closes
	 * @param backend the backend that closes them
	 * @return the schema and the slices, or null if the world is not sliced
	 */
	static Plan plan(Graph input, Reasoner backend) {
		return plan(input, backend, false);
	}

	/**
	 * Cuts the content of a world for a closure made with one run of the backend or with its fixed point. With one run the plan is the one of the fixed point with three differences: the classes
	 * that only the data have are not typed as classes (the fixed point of the whole world does it at its second run, one run does not, and the answer must not have more than the run of the whole world has
	 * of what is not stable), the ties of the rules are enough for OWL Mini (the nodes that it makes are the prototypes of the classes; OWL Full, which makes witnesses of the restrictions too, keeps the ties
	 * written by hand as well), and the answer is what one run of each slice gives ({@link SlicedRounds}).
	 *
	 * @param input the statements that the backend closes
	 * @param backend the backend that closes them
	 * @param onePass whether the backend is run once (true) or to its fixed point (false)
	 * @return the schema and the slices, or null if the world is not sliced
	 */
	static Plan plan(Graph input, Reasoner backend, boolean onePass) {
		if (!enabled() || onePass && !onePassEnabled()) {
			return null;
		}
		String why = SliceRules.why(backend);
		if (why != null) {
			return decline("the rules of the backend: " + why);
		}
		List<Triple> schema = new ArrayList<>();
		List<Triple> data = new ArrayList<>();
		var all = input.find();
		try {
			while (all.hasNext()) {
				Triple t = all.next();
				(isSchema(t) ? schema : data).add(t);
			}
		} finally {
			all.close();
		}
		if (data.size() < minimum()) {
			return decline("only " + data.size() + " data statements");
		}
		SliceSchema read;
		try {
			read = SliceSchema.of(schema);
		} catch (SliceSchema.Unserved e) {
			return decline(e.getMessage());
		}
		String hole = vocabularyHole(schema, backend);
		if (hole != null) {
			return decline(hole);
		}
		// a witness of a data node is not seen by the ties, whatever the ties are (with tight or both the refusal was skipped, and the hole stayed open)
		String witnessing = witnessRestriction(schema, backend, false);
		if (witnessing != null) {
			return decline(witnessing);
		}
		boolean merging = mergesWitnesses(schema, backend);
		boolean certifying = certifiesWitnesses(schema, backend);
		if ((merging || certifying) && !onePass) {
			return decline("the merge of the groups by the witnesses is proved for one run of the backend, not for its fixed point");
		}
		try {
			boolean inventing = SliceRules.inventsFromSchema(backend);
			String mode = linkMode != null ? linkMode : inventing && (!onePass || SliceRules.makesWitnesses(backend)) ? (onePass && !"both".equals(schemaLinks) ? "tight" : "both") : "rules";
			if ("tight".equals(mode) && ("strict".equals(schemaLinks) || "fine".equals(schemaLinks))) {
				// a node that the schema makes and that is visible gets statements from the groups that its constants and classes reach, and the cut loses some
				String witness = "strict".equals(schemaLinks) ? schemaWitness(schema, backend) : fineWitness(schema, backend, read);
				if (witness != null) {
					return decline(witness);
				}
			}
			Cut cut = new Cut(read, data, inventing, backend, schema, mode);
			cut.onePass = onePass;
			cut.merging = merging;
			cut.hinting = certifying;
			return cut.plan(schema);
		} catch (SliceLinks.TooWide e) {
			return decline(e.getMessage());
		}
	}

	/**
	 * The groups of the statements of a graph for the validation: the data cut into the groups that the rules of validation cannot join, with the statements of the schema.
	 * The same ties as the closure's: they are the ones that are safe for both.
	 *
	 * @param schema the statements of the schema of the graph
	 * @param groups the groups of the data: every statement is in one, the bridges too (a bridge is a group of its own)
	 * @param why null when the graph is cut, else why not
	 * @param copies for each group, the groups of bridges that a piece with it must also have (empty: none)
	 */
	record Grouped(List<Triple> schema, List<List<Triple>> groups, String why, List<List<Integer>> copies) {
		Grouped(List<Triple> schema, List<List<Triple>> groups, String why) {
			this(schema, groups, why, List.of());
		}

		/** The groups that are copied into group {@code i}: bridges, which the cut does not tie to the groups that need them ({@link SliceBridges}). */
		List<Integer> copiesOf(int i) {
			return i < copies.size() ? copies.get(i) : List.of();
		}
	}

	/**
	 * Cuts the statements of a graph into groups for a validation, whatever the switch says (the caller asks for it), with no least number of data statements.
	 *
	 * @param input the statements that the backend validates
	 * @param backend the backend
	 * @return the schema and the groups, or the reason why the graph is not cut
	 */
	static Grouped groups(Graph input, Reasoner backend) {
		return groups(input, backend, 0);
	}

	/**
	 * Cuts the statements of a graph into groups for a validation, whatever the switch says (the caller asks for it). A graph with fewer data statements than {@code minimum} is not cut, and
	 * that is known before the schema is read, the holes of the vocabulary are looked for and the ties are made, as {@link #plan} does: such a graph is validated whole in any case.
	 *
	 * @param input the statements that the backend validates
	 * @param backend the backend
	 * @param minimum the fewest data statements that a graph must have to be cut (zero: no least)
	 * @return the schema and the groups, or the reason why the graph is not cut
	 */
	static Grouped groups(Graph input, Reasoner backend, int minimum) {
		String why = SliceRules.why(backend);
		if (why == null) {
			why = SliceRules.validationWhy(backend);
		}
		if (why != null) {
			return new Grouped(List.of(), List.of(), "the rules of the backend: " + why);
		}
		List<Triple> schema = new ArrayList<>();
		List<Triple> data = new ArrayList<>();
		var all = input.find();
		try {
			while (all.hasNext()) {
				Triple t = all.next();
				(isSchema(t) ? schema : data).add(t);
			}
		} finally {
			all.close();
		}
		if (data.size() < minimum) {
			return new Grouped(List.of(), List.of(), "only " + data.size() + " data statements");
		}
		SliceSchema read;
		try {
			read = SliceSchema.of(schema);
		} catch (SliceSchema.Unserved e) {
			return new Grouped(List.of(), List.of(), e.getMessage());
		}
		String hole = vocabularyHole(schema, backend);
		if (hole != null) {
			return new Grouped(List.of(), List.of(), hole);
		}
		String witnessing = witnessRestriction(schema, backend, true);
		if (witnessing != null) {
			return new Grouped(List.of(), List.of(), witnessing);
		}
		if (coverageCheck && certified(schema, backend)) {
			// the witnesses of the schema alone that the ties do not cover (as the closure asks for them in plan); the ones that are covered are named by what they stand for in the merge
			long began = System.nanoTime();
			String uncovered = fineWitness(schema, backend, read);
			WitnessMerge.Counters.FINE_WITNESS_NANOS.add(System.nanoTime() - began);
			if (uncovered != null) {
				return new Grouped(List.of(), List.of(), uncovered);
			}
		}
		Cut cut = new Cut(read, data, false, backend, schema, validationLinkMode);
		cut.validation = true;
		try {
			cut.link(SliceBridges.enabled());
		} catch (SliceLinks.TooWide e) {
			return new Grouped(List.of(), List.of(), e.getMessage());
		}
		Grouped grouped = cut.grouped(schema);
		if (certifiesWitnesses(schema, backend)) {
			return hinted(grouped, backend);
		}
		return mergesWitnesses(schema, backend) ? mergedByWitnesses(grouped, backend) : grouped;
	}

	/**
	 * The groups of a validation with the ones that name an individual that tied pieces before ({@link WitnessMerge#hints}) put together; no analysis (fifth part): the certificate after the validation decides.
	 */
	static Grouped hinted(Grouped grouped, Reasoner backend) {
		if (grouped.why() != null || grouped.groups().isEmpty()) {
			return grouped;
		}
		Set<Set<Object>> hints = WitnessMerge.hints(backend, grouped.schema());
		if (hints.isEmpty()) {
			return grouped;
		}
		List<Set<Object>> names = new ArrayList<>();
		for (List<Triple> group : grouped.groups()) {
			Set<Object> nodes = new HashSet<>();
			for (Triple t : group) {
				nodes.add(key(t.getSubject()));
				nodes.add(key(t.getObject()));
			}
			names.add(nodes);
		}
		int[] unitOf = WitnessMerge.hinted(hints, names);
		int units = 0;
		for (int u : unitOf) {
			units = Math.max(units, u + 1);
		}
		if (units == grouped.groups().size()) {
			return grouped;
		}
		WitnessMerge.Counters.HINT_UNIONS.add(grouped.groups().size() - units);
		return regroup(grouped, unitOf, units);
	}

	private static int rootOf(int[] parent, int i) {
		int at = i;
		while (parent[at] != at) {
			at = parent[at];
		}
		return at;
	}

	/**
	 * The groups of a validation with the ones that a witness reaches put together ({@link WitnessMerge}): the statements of the groups of a unit are one group, and a group that copies a bridge copies the
	 * unit that has it.
	 *
	 * @param grouped the groups
	 * @param backend the backend
	 * @return the groups of the units, or the reason why the graph is not cut
	 */
	static Grouped mergedByWitnesses(Grouped grouped, Reasoner backend) {
		if (grouped.why() != null || grouped.groups().isEmpty()) {
			return grouped;
		}
		List<List<Integer>> copies = new ArrayList<>();
		for (int i = 0; i < grouped.groups().size(); i++) {
			copies.add(grouped.copiesOf(i));
		}
		WitnessMerge.Outcome outcome;
		try {
			outcome = WitnessMerge.merge(backend, grouped.schema(), grouped.groups(), copies);
		} catch (WitnessMerge.Unmergeable e) {
			return new Grouped(List.of(), List.of(), "the groups cannot be merged for the witnesses: " + e.getMessage());
		}
		return regroup(grouped, outcome.unitOf(), outcome.units());
	}

	/** The groups of the units: the statements of the groups of a unit are one group, and a group that copies a bridge copies the unit that has it. */
	static Grouped regroup(Grouped grouped, int[] unitOf, int unitCount) {
		List<List<Integer>> copies = new ArrayList<>();
		for (int i = 0; i < grouped.groups().size(); i++) {
			copies.add(grouped.copiesOf(i));
		}
		List<List<Triple>> units = new ArrayList<>();
		List<java.util.Set<Integer>> copied = new ArrayList<>();
		for (int u = 0; u < unitCount; u++) {
			units.add(new ArrayList<>());
			copied.add(new java.util.TreeSet<>());
		}
		for (int i = 0; i < grouped.groups().size(); i++) {
			int unit = unitOf[i];
			units.get(unit).addAll(grouped.groups().get(i));
			for (int copy : copies.get(i)) {
				if (unitOf[copy] != unit) {
					copied.get(unit).add(unitOf[copy]);
				}
			}
		}
		List<List<Integer>> unitCopies = new ArrayList<>();
		copied.forEach(set -> unitCopies.add(new ArrayList<>(set)));
		return new Grouped(grouped.schema(), units, null, unitCopies);
	}

	/** The statements of a schema whose predicate says something about the classes it has for subject or object that an instance must satisfy. */
	private static final Set<String> CONSTRAINING = Set.of(OWL_NS + "disjointWith", OWL_NS + "equivalentClass", RDFS_NS + "subClassOf", OWL_NS + "allValuesFrom", OWL_NS + "someValuesFrom",
		OWL_NS + "complementOf", OWL_NS + "hasValue");
	/**
	 * The system property {@code dec.opt.slicing.links}: {@code rules} (the ties that the rules make), {@code hand} (before E08-T065e) or {@code both} (the union: ties more); unset: {@code rules} for
	 * a backend that makes no node from the schema alone, {@code both} for one that does (OWL Full). A node that a backend makes from the schema alone (the prototype of a class) is one node of the
	 * answer, and every statement that the rules give it is of it: the slices are run each with its copy of it, and the answer is the whole's up to blank nodes only if all the statements about it
	 * come from one slice. No instance of a rule has data atoms for such a node, so the ties of the rules do not see it; the ones written by hand absorb the nodes that it is the same as. A node
	 * that a rule makes from data is born in the group of the statements that made it (the lemma of locality of {@code docs/paper/slicing-nei-mondi.md} §4), and the rules' ties are enough.
	 */
	static volatile String linkMode = System.getProperty("dec.opt.slicing.links");
	/**
	 * The system property {@code dec.opt.slicing.schemaLinks}: the ties that a closure with one run of an OWL Full backend has when {@link #linkMode} is unset. {@code fine} (default): the ties of the
	 * rules, and by hand only the ones for the nodes that the schema makes (the members of an enumeration and the instances of one, the ends of {@code hasValue}, the disjoint classes), see {@link Cut#link}, and
	 * no cut if the schema alone has a visible blank node (a witness of an existential restriction) that those ties do not cover ({@link #fineWitness}: its constants are at most one member of an enumeration and its
	 * classes have no disjoint class), the criterion of {@code docs/paper/diagnosi-gruppo-full.md} §12, which closes C36, C37, C38 and the hole 1 and leaves the paintings at 10,000 cut (947); {@code tight}: the same
	 * ties and no refusal (the holes 2 and 3 are open: C36, C37, C38 lose statements); {@code both}: the union of the rules and of all the ties written by hand, as before E08-T102a (the fine group of OWL Full
	 * at 10,000 statements of data goes from 947 to 7,172 statements, and the holes are open); {@code strict}: {@code tight} and no cut if the schema alone has any visible blank node that it does not have in the
	 * input ({@link #schemaWitness}), which refuses the cut of every schema with one, among them the one of the paintings at 10,000.
	 */
	static volatile String schemaLinks = System.getProperty("dec.opt.slicing.schemaLinks", "fine");
	/** The same for the validation: the ties that the rules make are enough there ({@code dec.opt.slicing.links.validation}, {@code rules} by default); the closure keeps the ones written by hand too, because the assembly of the answer ({@link SlicedRounds}: the members of an enumeration, the nodes that OWL Full invents) is built on them. */
	static volatile String validationLinkMode = System.getProperty("dec.opt.slicing.links.validation", "rules");
	/** The predicates that say something of a property, and the ones that tie two properties. */
	private static final Set<String> PROPERTY_AXIOMS = Set.of(RDFS_NS + "domain", RDFS_NS + "range", RDFS_NS + "subPropertyOf", OWL_NS + "equivalentProperty", OWL_NS + "inverseOf");
	private static final Set<String> LINKING = Set.of(RDFS_NS + "subPropertyOf", OWL_NS + "equivalentProperty", OWL_NS + "inverseOf");
	private static final Set<String> PROPERTY_KINDS = Set.of(OWL_NS + "FunctionalProperty", OWL_NS + "InverseFunctionalProperty", OWL_NS + "SymmetricProperty", OWL_NS + "TransitiveProperty");
	/** The predicates whose two operands are constrained: a disjointness, an equivalence, a complement. */
	private static final Set<String> OPERANDS = Set.of(OWL_NS + "disjointWith", OWL_NS + "equivalentClass", OWL_NS + "complementOf");
	/** What a test may set to false to see that the check of {@link #vocabularyHole} is needed (true: the check is made). */
	static volatile boolean vocabularyCheck = true;

	/**
	 * Whether the schema constrains a class of the vocabularies: a disjointness, an equivalence, a sub-class or a restriction on {@code rdf:Property}, {@code rdfs:Resource},
	 * {@code owl:Thing}, {@code rdfs:Class} and the like. The backends give those classes to a node from the way it is used, whatever the group of the statement that uses it: a term used as a
	 * predicate is an {@code rdf:Property} ({@link SliceRules#crossDerivedVocabulary}: the only one that a rule of the OWL backends gives to a node that is not the subject of the statement),
	 * and the machinery of Jena outside the rules gives {@code rdfs:Resource} and the others (the tests find a violation that the cut loses with {@code rdfs:Resource} as with
	 * {@code rdf:Property}). What the schema says of the class is read with the statements about the node itself, in its own group, and the statements that give the class are in the group
	 * of the one that uses the node: the cut would separate the two, so the graph is not cut. {@code owl:Nothing} is left out: a node is of it by the classes it has, in its group.
	 *
	 * @param schema the statements of the schema
	 * @param backend the backend
	 * @return null if the cut is safe, else the first statement that the cut is not proved for
	 */
	static String vocabularyHole(List<Triple> schema, Reasoner backend) {
		if (!vocabularyCheck) {
			return null;
		}
		Set<String> byRules = SliceRules.crossDerivedVocabulary(backend);
		Set<Node> language = SliceRules.ruleConstants(backend);
		for (Triple t : schema) {
			// owl:Property is served only while no rule reads it: the cores that the backends close type the property of a restriction with it, which no rule of the four backends has
			if (t.getPredicate().isURI() && t.getPredicate().getURI().equals(TYPE) && t.getObject().isURI() && t.getObject().getURI().equals(SliceSchema.OWL_PROPERTY) && language.contains(t.getObject())) {
				return "a rule of the backend reads owl:Property, which the schema types " + t.getSubject() + " with (" + t + ")";
			}
			// a property of the language of the rules (rdf:type, rdfs:subClassOf, owl:sameAs, ...) said to be functional, symmetric, or in a domain, a range, a sub-property or an inverse: the
			// statements that use it are read by the rules through the constant, and the cut does not tie a statement of the schema to a piece by a constant (SlicedValidation#universalOf)
			if (t.getPredicate().isURI() && t.getPredicate().getURI().equals(OWL_NS + "onProperty") && language.contains(t.getObject())) {
				// a restriction on a constant of the rules (rdf:type): what it says of the instances is read through the constant
				return "the schema has a restriction on " + t.getObject() + ", a constant of the rules (" + t + ")";
			}
			if (t.getPredicate().isURI() && !t.getSubject().equals(t.getObject())) {
				String predicate = t.getPredicate().getURI();
				boolean ofProperty = PROPERTY_AXIOMS.contains(predicate) || predicate.equals(TYPE) && t.getObject().isURI() && PROPERTY_KINDS.contains(t.getObject().getURI());
				boolean linking = LINKING.contains(predicate);
				if (ofProperty && language.contains(t.getSubject()) || linking && language.contains(t.getObject())) {
					return "the schema says something of " + (language.contains(t.getSubject()) ? t.getSubject() : t.getObject()) + ", a constant of the rules (" + t + ")";
				}
			}
			if (!t.getPredicate().isURI() || !CONSTRAINING.contains(t.getPredicate().getURI())) {
				continue;
			}
			String predicate = t.getPredicate().getURI();
			// a class of the vocabularies as the super-class of a sub-class statement, or as a filler, only gives the node a type; as the sub-class, or in a disjointness or an equivalence, it constrains
			boolean subClass = predicate.equals(RDFS_NS + "subClassOf");
			if (subClass && t.getSubject().equals(t.getObject())) {
				continue;
			}
			for (Node node : subClass ? new Node[] { t.getSubject() } : OPERANDS.contains(predicate) ? new Node[] { t.getSubject(), t.getObject() } : new Node[0]) {
				if (node.isURI() && (node.getURI().startsWith(RDF_NS) || node.getURI().startsWith(RDFS_NS) || node.getURI().startsWith(OWL_NS)) && !node.getURI().equals(OWL_NS + "Nothing")) {
					return "the schema constrains " + node.getURI() + ", which the backend gives to a node of another group" + (byRules.contains(node.getURI()) ? " by a rule" : "") + " (" + t + ")";
				}
			}
		}
		return null;
	}

	/**
	 * The system property {@code dec.opt.slicing.witnesses}: {@code certify} (default since E08-T125a sixth part): the world is cut as with {@code fine} and the certificate after the runs joins what the witnesses tie ({@link WitnessMerge}); {@code refuse} refuses the cut of a world whose backend makes witnesses ({@link SliceRules#makesWitnesses}) and whose schema has a restriction
	 * that they are made for ({@link #witnessRestriction}), for the closure and for the validation; {@code validation}: the refusal only for the validation (the closure has only the criterion of {@link #fineWitness}, E08-T105a: for
	 * the measures of the closure, in which the hole of {@code docs/paper/diagnosi-gruppo-full.md} §13 has not been shown); {@code fine}: no such refusal, only {@link #fineWitness} (for experiments only: the validation has the hole);
	 * {@code merge}: no refusal, and the groups that a witness reaches are put together ({@link WitnessMerge}); for the closure with one run of the backend and for the
	 * validation (the fixed point of the closure is refused, the proof is for one run).
	 */
	static volatile String witnesses = System.getProperty("dec.opt.slicing.witnesses", "certify");
	/** The predicates of the restrictions that OWL Full makes a witness for: {@code some1b} ({@code someValuesFrom}), {@code min1b} ({@code minCardinality}, and {@code cardinality}, which has a minimum). */
	private static final Set<String> WITNESS_RESTRICTIONS = Set.of(OWL_NS + "someValuesFrom", OWL_NS + "minCardinality", OWL_NS + "cardinality");

	/**
	 * The criterion of {@code docs/paper/diagnosi-gruppo-full.md} §13: a backend that makes witnesses and a schema with a restriction that has them are not cut. The witness of a data node {@code x} is a
	 * node that no statement of the data has, so no tie sees it, and what the data of {@code x} give it (a class by {@code allValuesFrom}, an identity, a difference) reaches the constants and the other
	 * groups through it. The test is on the statements of the schema and on the rules of the backend, not on the name of the backend: without a statement with one of the three predicates the functors
	 * {@code some(P, D)} and {@code min(P, 1)} that {@code makeInstance} rules read have no origin, and the rules have no instance.
	 *
	 * @param schema the statements of the schema
	 * @param backend the backend
	 * @param validation whether the cut is for a validation (else for a closure)
	 * @return the reason not to cut, or null if the backend makes no witnesses or the schema has no restriction that makes them (or the switch says {@code fine}, or {@code validation} and this is a closure)
	 */
	static String witnessRestriction(List<Triple> schema, Reasoner backend, boolean validation) {
		if (!("refuse".equals(witnesses) || validation && "validation".equals(witnesses)) || !SliceRules.makesWitnesses(backend)) {
			return null;
		}
		for (Triple t : schema) {
			if (t.getPredicate().isURI() && WITNESS_RESTRICTIONS.contains(t.getPredicate().getURI())) {
				return "the backend makes witnesses for the restriction " + t.getSubject() + " (" + t + "), and the ties do not see the witness of a data node";
			}
		}
		return null;
	}

	/**
	 * Whether the cut puts together the groups that a witness reaches ({@code dec.opt.slicing.witnesses=merge}, E08-T125a, {@link WitnessMerge}) instead of refusing: the backend makes witnesses and the schema has a
	 * restriction that they are made for.
	 *
	 * @param schema the statements of the schema
	 * @param backend the backend
	 * @return true if the switch says {@code merge} and there are witnesses to look for
	 */
	static boolean mergesWitnesses(List<Triple> schema, Reasoner backend) {
		if (!"merge".equals(witnesses) || !SliceRules.makesWitnesses(backend)) {
			return false;
		}
		for (Triple t : schema) {
			if (t.getPredicate().isURI() && WITNESS_RESTRICTIONS.contains(t.getPredicate().getURI())) {
				return true;
			}
		}
		return false;
	}

	/** Whether the cut is certified after the runs instead of analysed before them ({@code dec.opt.slicing.witnesses=certify}, E08-T125a fifth part): the same conditions as {@link #mergesWitnesses}. */
	static boolean certifiesWitnesses(List<Triple> schema, Reasoner backend) {
		if (!"certify".equals(witnesses) || !SliceRules.makesWitnesses(backend)) {
			return false;
		}
		for (Triple t : schema) {
			if (t.getPredicate().isURI() && WITNESS_RESTRICTIONS.contains(t.getPredicate().getURI())) {
				return true;
			}
		}
		return false;
	}

	/** Whether the runs are certified afterwards, for the merge and for the certify mode. */
	static boolean certified(List<Triple> schema, Reasoner backend) {
		return mergesWitnesses(schema, backend) || certifiesWitnesses(schema, backend);
	}

	/** What a test may set to false to cut the validation of a schema that {@link #fineWitness} refuses (to try what the rules after the cut do with it); true in production. */
	static volatile boolean coverageCheck = true;

	/** A world that is not sliced, and why (for the log and for what watches). */
	/**
	 * Closes the schema alone and looks for a blank node that is visible and that the schema does not have: a witness of a restriction, made by the backend from the schema (OWL Full). The slices have each its
	 * copy of it, and the statements that the data give it come from every group that its classes and constants reach, which no tie sees.
	 *
	 * @param schema the statements of the schema
	 * @param backend the backend
	 * @return the reason not to cut, or null if the schema alone makes no visible node
	 */
	static String schemaWitness(List<Triple> schema, Reasoner backend) {
		Graph alone = org.apache.jena.sparql.graph.GraphFactory.createDefaultGraph();
		Set<Node> own = new HashSet<>();
		for (Triple t : schema) {
			alone.add(t);
			own.add(t.getSubject());
			own.add(t.getObject());
		}
		try {
			var closed = backend.bind(alone).find();
			try {
				while (closed.hasNext()) {
					Triple t = closed.next();
					for (Node n : new Node[] { t.getSubject(), t.getObject() }) {
						if (n.isBlank() && !own.contains(n)) {
							return "a witness of the schema: " + t;
						}
					}
				}
			} finally {
				closed.close();
			}
		} catch (RuntimeException | StackOverflowError e) {
			return "the schema alone is not closed: " + e;
		}
		return null;
	}

	/** The terms of the rules' own vocabulary ({@code rb:prototype}): a statement with one of them as predicate is read by a schema atom only ({@code prototype2}), never joined with the data. */
	private static final String RULES_VOCABULARY = "urn:x-hp-jena:rubrik/";

	/**
	 * The criterion of {@code docs/paper/diagnosi-gruppo-full.md} §12: closes the schema alone with the backend, the hidden statements included, and refuses the cut if a group of the blank nodes
	 * that it makes, with a visible one, is not covered by the ties. The nodes that a backend makes are the ones of {@code makeTemp} (the prototypes, hidden) and {@code makeInstance} (the witnesses of
	 * {@code some1b}, {@code some1b2}, {@code min1b}); a group is a connected component of them, by the statements of the closure that have one on both sides. A group is covered if the constants that its nodes
	 * are in a statement with (not a typing, not the rules' own vocabulary) are at most one and a member of an enumeration, and none of its classes has a disjoint class: the data reach such a node only through
	 * a constant that its statements share with a statement of the data (§12.3, lemma 1) or through {@code distinct1}; the ties of the members put the first in one group, and the second does not exist.
	 *
	 * @param schema the statements of the schema
	 * @param backend the backend
	 * @param read the schema as read for the slicing
	 * @return the reason not to cut, or null if every visible blank node of the schema alone is covered (or there is none)
	 */
	static String fineWitness(List<Triple> schema, Reasoner backend, SliceSchema read) {
		// a function of the statements of the schema and of the backend ({@code read} is made from the schema), made once for each schema; a failure of the moment is not kept
		return SchemaMemo.of("fineWitness", backend, schema, () -> {
			String why = fineWitnessFresh(schema, backend, read);
			return new SchemaMemo.Kept<>(why, why == null || !why.startsWith("the schema alone is not closed"));
		});
	}

	private static String fineWitnessFresh(List<Triple> schema, Reasoner backend, SliceSchema read) {
		Graph alone = org.apache.jena.sparql.graph.GraphFactory.createDefaultGraph();
		Set<Node> own = new HashSet<>();
		for (Triple t : schema) {
			alone.add(t);
			own.add(t.getSubject());
			own.add(t.getObject());
		}
		try {
			org.apache.jena.reasoner.InfGraph closed = backend.bind(alone);
			Set<Node> visible = new HashSet<>();
			var shown = closed.find();
			try {
				while (shown.hasNext()) {
					Triple t = shown.next();
					for (Node n : new Node[] { t.getSubject(), t.getObject() }) {
						if (n.isBlank() && !own.contains(n)) {
							visible.add(n);
						}
					}
				}
			} finally {
				shown.close();
			}
			if (visible.isEmpty()) {
				return null;
			}
			if (!(closed instanceof org.apache.jena.reasoner.rulesys.FBRuleInfGraph rules)) {
				return "a witness of the schema, and the backend does not give the hidden statements: " + visible.iterator().next();
			}
			List<Triple> everything = new ArrayList<>();
			var full = rules.findFull(new org.apache.jena.reasoner.TriplePattern(Node.ANY, Node.ANY, Node.ANY));
			try {
				while (full.hasNext()) {
					everything.add(full.next());
				}
			} finally {
				full.close();
			}
			return uncoveredWitness(everything, own, visible, read);
		} catch (RuntimeException | StackOverflowError e) {
			return "the schema alone is not closed: " + e;
		}
	}

	/** The part of {@link #fineWitness} that reads the closure: the groups of new blank nodes, their constants and classes. */
	private static String uncoveredWitness(List<Triple> everything, Set<Node> own, Set<Node> visible, SliceSchema read) {
		Map<Node, Node> parent = new HashMap<>();
		for (Triple t : everything) {
			for (Node n : new Node[] { t.getSubject(), t.getObject() }) {
				if (n.isBlank() && !own.contains(n)) {
					parent.putIfAbsent(n, n);
				}
			}
		}
		for (Triple t : everything) {
			if (parent.containsKey(t.getSubject()) && parent.containsKey(t.getObject())) {
				Node a = groupRoot(parent, t.getSubject());
				Node b = groupRoot(parent, t.getObject());
				if (!a.equals(b)) {
					parent.put(a, b);
				}
			}
		}
		Set<Node> groups = new HashSet<>();
		for (Node n : visible) {
			groups.add(groupRoot(parent, n));
		}
		Map<Node, Set<Node>> constants = new HashMap<>();
		Map<Node, Set<Node>> classes = new HashMap<>();
		Map<Node, Set<Node>> disjoint = new HashMap<>();
		for (Triple t : everything) {
			boolean typing = t.getPredicate().isURI() && t.getPredicate().getURI().equals(TYPE);
			if (t.getPredicate().isURI() && t.getPredicate().getURI().equals(OWL_NS + "disjointWith")) {
				disjoint.computeIfAbsent(t.getSubject(), k -> new HashSet<>()).add(t.getObject());
				disjoint.computeIfAbsent(t.getObject(), k -> new HashSet<>()).add(t.getSubject());
			}
			for (int side = 0; side < 2; side++) {
				Node node = side == 0 ? t.getSubject() : t.getObject();
				Node other = side == 0 ? t.getObject() : t.getSubject();
				if (!parent.containsKey(node) || parent.containsKey(other) || !groups.contains(groupRoot(parent, node))) {
					continue;
				}
				if (typing) {
					if (side == 0) {
						classes.computeIfAbsent(groupRoot(parent, node), k -> new HashSet<>()).add(other);
					}
				} else if (!(t.getPredicate().isURI() && t.getPredicate().getURI().startsWith(RULES_VOCABULARY)) && !isFunctor(other)) {
					constants.computeIfAbsent(groupRoot(parent, node), k -> new HashSet<>()).add(other);
				}
			}
		}
		Set<Node> enumerated = new HashSet<>();
		read.enumerations.values().forEach(enumerated::addAll);
		for (Node group : groups) {
			Set<Node> known = constants.getOrDefault(group, Set.of());
			if (known.size() > 1) {
				return "a witness of the schema that the ties do not cover: it has " + known.size() + " constants (" + known + ")";
			}
			if (known.size() == 1 && !enumerated.containsAll(known)) {
				return "a witness of the schema that the ties do not cover: its constant " + known.iterator().next() + " is not a member of an enumeration";
			}
			for (Node cls : classes.getOrDefault(group, Set.of())) {
				if (!disjoint.getOrDefault(cls, Set.of()).isEmpty()) {
					return "a witness of the schema that the ties do not cover: its class " + cls + " is disjoint from " + disjoint.get(cls).iterator().next();
				}
			}
		}
		return null;
	}

	private static boolean isFunctor(Node node) {
		return node.isLiteral() && node.getLiteralDatatypeURI() != null && node.getLiteralDatatypeURI().equals("urn:x-hp-jena:Functor");
	}

	private static Node groupRoot(Map<Node, Node> parent, Node node) {
		Node at = node;
		while (!parent.get(at).equals(at)) {
			at = parent.get(at);
		}
		return at;
	}

	private static Plan decline(String why) {
		log.debug("the world is not sliced: " + why);
		Consumer<String> watching = declined;
		if (watching != null) {
			watching.accept(why);
		}
		return null;
	}

	/** Whether a statement is of the schema: a predicate of the vocabularies that is not an annotation or an identity, or a typing with a class of the vocabularies that is not a top class. */
	static boolean isSchema(Triple t) {
		if (!t.getPredicate().isURI()) {
			return false;
		}
		String uri = t.getPredicate().getURI();
		if (uri.equals(TYPE)) {
			Node object = t.getObject();
			return object.isURI() && (object.getURI().startsWith(RDF_NS) || object.getURI().startsWith(RDFS_NS) || object.getURI().startsWith(OWL_NS)) && !TOP_CLASSES.contains(object.getURI());
		}
		return (uri.startsWith(RDF_NS) || uri.startsWith(RDFS_NS) || uri.startsWith(OWL_NS)) && !ANNOTATIONS.contains(uri) && !uri.equals(SAME_AS) && !uri.equals(DIFFERENT_FROM);
	}

	/** The key of a node in the groups: a literal by its value, as the rules join it, any other node as itself. */
	static Object key(Node node) {
		return node.isLiteral() ? node.getIndexingValue() : node;
	}

	/** The nodes of the data tied together, and the plan that comes of them. */
	private static final class Cut {
		private final SliceSchema schema;
		private final List<Triple> data;
		private final boolean inventing;
		private final Reasoner backend;
		private final List<Triple> schemaTriples;
		/** The ties to make: {@code both}, {@code rules} or {@code hand}. */
		private final String mode;
		private final Map<Object, Object> parent = new HashMap<>();
		private final Map<Node, List<Triple>> byPredicate = new HashMap<>();
		private final Map<Node, List<Node>> instancesOf = new HashMap<>();
		private Map<Node, Set<Object>> holders;
		/** Whether the plan is for a closure with one run of the backend: no class is typed for the slices ({@link #typedClasses}). */
		private boolean onePass;
		/** Whether the ties are for the validation of a graph and not for the closure of a world ({@link #groups(Graph, Reasoner)}). */
		private boolean validation;
		/** Whether the groups that a witness reaches are put together after the ties ({@link WitnessMerge}), for the closure. */
		private boolean merging;
		/** Whether the groups that name an individual that tied pieces before are put together, for the closure ({@link WitnessMerge#hints}; the certificate after the runs decides). */
		private boolean hinting;
		/** Whether the bridges may be copied, and what the rules tied when they were not made at once ({@link SliceLinks.Result}). */
		private boolean replicate;
		private SliceLinks.Result recorded;

		Cut(SliceSchema schema, List<Triple> data, boolean inventing, Reasoner backend, List<Triple> schemaTriples, String mode) {
			this.mode = mode;
			this.schema = schema;
			this.data = data;
			this.inventing = inventing;
			this.backend = backend;
			this.schemaTriples = schemaTriples;
		}

		private Object find(Object node) {
			Object at = node;
			parent.putIfAbsent(at, at);
			while (!parent.get(at).equals(at)) {
				Object up = parent.get(at);
				parent.put(at, parent.get(up));
				at = up;
			}
			return at;
		}

		private boolean tie(Object a, Object b) {
			Object x = find(a);
			Object y = find(b);
			if (!x.equals(y)) {
				parent.put(x, y);
				return true;
			}
			return false;
		}

		private void tieAll(Collection<Object> group) {
			Object first = null;
			for (Object node : group) {
				if (first == null) {
					first = node;
				} else {
					tie(first, node);
				}
			}
		}

		Plan plan(List<Triple> schemaTriples) {
			Set<Node> terms = link();
			if (merging) {
				String why = mergeByWitnesses();
				if (why != null) {
					return decline(why);
				}
			}
			if (hinting) {
				tieByHints();
			}
			return slices(schemaTriples, terms);
		}

		/** Ties the groups that name an individual that tied pieces before (no analysis: the certificate after the runs decides). */
		private void tieByHints() {
			Set<Set<Object>> hints = WitnessMerge.hints(backend, schemaTriples);
			if (hints.isEmpty()) {
				return;
			}
			Map<Object, Set<Object>> namesOf = new LinkedHashMap<>();
			for (Triple t : data) {
				Set<Object> names = namesOf.computeIfAbsent(find(key(t.getSubject())), k -> new HashSet<>());
				names.add(key(t.getSubject()));
				names.add(key(t.getObject()));
			}
			List<Object> roots = new ArrayList<>(namesOf.keySet());
			List<Set<Object>> names = new ArrayList<>(namesOf.values());
			int[] unit = WitnessMerge.hinted(hints, names);
			Object[] head = new Object[roots.size()];
			int unions = 0;
			for (int g = 0; g < roots.size(); g++) {
				if (head[unit[g]] == null) {
					head[unit[g]] = roots.get(g);
				} else if (tie(head[unit[g]], roots.get(g))) {
					unions++;
				}
			}
			WitnessMerge.Counters.HINT_UNIONS.add(unions);
		}

		/**
		 * Ties the groups that a witness reaches ({@link WitnessMerge}): the groups are the ones of the ties, the units that the merge makes are tied here, and the slices are made of them.
		 *
		 * @return null, or why the groups cannot be merged
		 */
		private String mergeByWitnesses() {
			Map<Object, List<Triple>> byRoot = new LinkedHashMap<>();
			for (Triple t : data) {
				byRoot.computeIfAbsent(find(key(t.getSubject())), k -> new ArrayList<>()).add(t);
			}
			List<Object> roots = new ArrayList<>(byRoot.keySet());
			WitnessMerge.Outcome outcome;
			try {
				outcome = WitnessMerge.merge(backend, schemaTriples, new ArrayList<>(byRoot.values()), List.of());
			} catch (WitnessMerge.Unmergeable e) {
				return "the groups cannot be merged for the witnesses: " + e.getMessage();
			}
			Object[] first = new Object[outcome.units()];
			for (int g = 0; g < roots.size(); g++) {
				int unit = outcome.unitOf()[g];
				if (first[unit] == null) {
					first[unit] = roots.get(g);
				} else {
					tie(first[unit], roots.get(g));
				}
			}
			return null;
		}

		/** The groups of the data, each the statements of the nodes that the rules tie (the same groups {@link #plan} puts in slices), after {@link #link}. */
		List<List<Triple>> groups() {
			Map<Object, List<Triple>> groups = new LinkedHashMap<>();
			for (Triple t : data) {
				groups.computeIfAbsent(find(key(t.getSubject())), k -> new ArrayList<>()).add(t);
			}
			return new ArrayList<>(groups.values());
		}

		/** The groups with the bridges that are copied (after {@link #link}): when the ties were recorded the groups of {@link SliceBridges}, else the ones of {@link #groups}. */
		Grouped grouped(List<Triple> schemaTriples) {
			if (recorded == null) {
				return new Grouped(schemaTriples, groups(), null);
			}
			int[] statements = new int[recorded.vertices()];
			for (int vertex : recorded.vertexOf()) {
				statements[vertex]++;
			}
			SliceBridges.Partition partition = SliceBridges.partition(recorded, statements, replicate, false);
			Map<Integer, List<Triple>> byGroup = new LinkedHashMap<>();
			for (int i = 0; i < data.size(); i++) {
				byGroup.computeIfAbsent(partition.group()[recorded.vertexOf()[i]], k -> new ArrayList<>()).add(data.get(i));
			}
			List<Integer> order = new ArrayList<>(byGroup.keySet());
			Map<Integer, Integer> indexOf = new HashMap<>();
			for (int i = 0; i < order.size(); i++) {
				indexOf.put(order.get(i), i);
			}
			List<List<Integer>> copies = new ArrayList<>();
			for (int i = 0; i < order.size(); i++) {
				List<Integer> mine = new ArrayList<>();
				for (int bridge : partition.copies().getOrDefault(order.get(i), java.util.Set.of())) {
					mine.add(indexOf.get(bridge));
				}
				copies.add(mine);
			}
			return new Grouped(schemaTriples, new ArrayList<>(byGroup.values()), null, copies);
		}

		/** Ties the nodes of the data that the rules may join; returns the nodes that every slice has. */
		Set<Node> link() {
			return link(false);
		}

		/** The ties, recorded (when the mode is {@code rules}) if bridges may be copied ({@link SliceBridges}); then {@link #grouped} makes the groups. */
		Set<Node> link(boolean replicateBridges) {
			this.replicate = replicateBridges && "rules".equals(mode);
			Set<Node> terms = new HashSet<>(schema.mentioned);
			for (Triple t : data) {
				Node p = t.getPredicate();
				terms.add(p);
				byPredicate.computeIfAbsent(p, k -> new ArrayList<>()).add(t);
				if (p.isURI() && p.getURI().equals(TYPE)) {
					terms.add(t.getObject());
					instancesOf.computeIfAbsent(t.getObject(), k -> new ArrayList<>()).add(t.getSubject());
				}
			}
			if ("subject".equals(mode)) {
				// a mutant for the tests: the statements of one subject are the only groups, no tie at all, which must be noticed by the differentials
				for (Triple t : data) {
					find(key(t.getSubject()));
				}
				return terms;
			}
			if (!"hand".equals(mode)) {
				// the ties that the rules of the backend make (SliceLinks): the same for the closure and for the validation
				for (Triple t : data) {
					find(key(t.getSubject()));
				}
				recorded = SliceLinks.link(data, schemaTriples, backend, (a, b) -> tie(key(a.getSubject()), key(b.getSubject())), replicate, validation);
				if ("rules".equals(mode)) {
					return terms;
				}
			}
			// the mode tight: the ties of the rules, and by hand only the ones of the nodes that the schema makes: no identity-based absorption, no inverse or common-object tie
			boolean tight = "tight".equals(mode);
			Set<Object> absorbing;
			if (tight) {
				absorbing = new HashSet<>();
				schema.members.forEach(absorbing::add);
				schema.enumerations.keySet().forEach(c -> absorbing.addAll(instances(Set.of(c))));
			} else {
				absorbing = absorbingNodes();
			}
			Map<Object, Object> firstWith = new HashMap<>();
			Map<Node, boolean[]> needs = new HashMap<>();
			for (Triple t : data) {
				Node p = t.getPredicate();
				find(key(t.getSubject()));
				if (p.isURI() && p.getURI().equals(TYPE)) {
					continue;
				}
				boolean[] kinds = needs.computeIfAbsent(p, k -> schema.needs(p));
				Object subject = key(t.getSubject());
				Object object = key(t.getObject());
				String uri = p.isURI() ? p.getURI() : "";
				if (!tight && (kinds[0] || uri.equals(SAME_AS) || uri.equals(DIFFERENT_FROM)) || absorbing.contains(object)) {
					tie(subject, object);
				}
				if (!tight && kinds[1]) {
					Object other = firstWith.putIfAbsent(object, subject);
					if (other != null) {
						tie(other, subject);
					}
				}
			}
			for (Map.Entry<Node, List<Node>> e : schema.enumerations.entrySet()) {
				List<Object> group = new ArrayList<>(e.getValue());
				group.addAll(instances(Set.of(e.getKey())));
				tieAll(group);
			}
			for (Node restriction : schema.values.keySet()) {
				// the value that every instance of a restriction on a value has: a node of the schema, tied to the instances as the members of an enumeration are
				tieAll(instances(Set.of(restriction)));
			}
			// the fillers of the restrictions: a witness that OWL Full makes for one is typed with the filler, and the rule of disjoint classes gives it a difference with every instance of the other class
			Set<Node> fillers = new HashSet<>();
			if (tight) {
				schema.restrictions.values().forEach(r -> {
					if (r[1] != null) {
						fillers.add(r[1]);
					}
				});
			}
			for (Node[] pair : schema.disjoint) {
				Set<Object> left = instances(Set.of(pair[0]));
				Set<Object> right = instances(Set.of(pair[1]));
				// a class of the pair that has a filler among its sub-classes may have a witness that the data do not show: its star is tied even if the other class is the only one with instances
				boolean witnesses = tight && !java.util.Collections.disjoint(schema.classesOf(pair[0]), fillers) || tight && !java.util.Collections.disjoint(schema.classesOf(pair[1]), fillers);
				if (!left.isEmpty() && !right.isEmpty() || witnesses) {
					List<Object> group = new ArrayList<>(left);
					group.addAll(right);
					tieAll(group);
				}
			}
			return terms;
		}

		/**
		 * The nodes that the rules of equality may copy statements to or from, so that every statement that has one as object is tied to its subject: the nodes that a rule may make
		 * the same as another ({@link #identified}), and the members and the instances of an enumeration (a rule gives the member to whatever has an instance as object).
		 */
		private Set<Object> absorbingNodes() {
			Set<Object> nodes = identified();
			schema.members.forEach(nodes::add);
			schema.enumerations.keySet().forEach(c -> nodes.addAll(instances(Set.of(c))));
			return nodes;
		}

		/**
		 * The nodes that a rule may make the same as another: the ends of an explicit identity, and what the properties that give an identity (functional, inverse functional, with a
		 * cardinality, an enumeration for range or domain, and the ones tied to them) say of them: a node that two others are the value of, for a functional property, makes them one,
		 * and what a node is the value of, for an inverse functional one; the classes of nodes that are one are taken together, to the end, as the statements of one are the statements
		 * of the others. A property tied by an inverse, a chain or a symmetry to one of them is taken as giving an identity to every end of its statements.
		 */
		private Set<Object> identified() {
			Map<Object, Object> same = new HashMap<>();
			Set<Object> nodes = new HashSet<>();
			for (String predicate : List.of(SAME_AS, DIFFERENT_FROM)) {
				for (Triple t : byPredicate.getOrDefault(org.apache.jena.graph.NodeFactory.createURI(predicate), List.of())) {
					unite(same, key(t.getSubject()), key(t.getObject()));
					nodes.add(key(t.getSubject()));
					nodes.add(key(t.getObject()));
				}
			}
			List<Map<Object, Set<Object>>> reads = new ArrayList<>();
			for (Node seed : schema.identityProperties()) {
				Set<Node> group = schema.relatedTo(seed);
				boolean forward = schema.forward(seed);
				boolean backward = schema.backward(seed);
				boolean coarse = group.stream().anyMatch(q -> schema.inverses.contains(q) || schema.chained.contains(q));
				Map<Object, Set<Object>> reading = new HashMap<>();
				for (Node q : group) {
					for (Triple t : byPredicate.getOrDefault(q, List.of())) {
						if (coarse) {
							nodes.add(key(t.getSubject()));
							nodes.add(key(t.getObject()));
						} else {
							if (forward) {
								reading.computeIfAbsent(key(t.getSubject()), k -> new HashSet<>()).add(key(t.getObject()));
							}
							if (backward) {
								reading.computeIfAbsent(key(t.getObject()), k -> new HashSet<>()).add(key(t.getSubject()));
							}
						}
					}
				}
				for (Map.Entry<Node, Set<Object>> holders : holdersOfValues().entrySet()) {
					Node value = schema.values.get(holders.getKey());
					Node property = schema.propertyOf(holders.getKey());
					if (property == null || !group.contains(property)) {
						continue;
					}
					// what has a restriction on a value has the statement (holder property value) that the data do not have
					for (Object holder : holders.getValue()) {
						if (coarse) {
							nodes.add(holder);
							nodes.add(key(value));
						}
						if (forward) {
							reading.computeIfAbsent(holder, k -> new HashSet<>()).add(key(value));
						}
						if (backward) {
							reading.computeIfAbsent(key(value), k -> new HashSet<>()).add(holder);
						}
					}
				}
				reads.add(reading);
			}
			boolean changed = true;
			while (changed) {
				changed = false;
				for (Map<Object, Set<Object>> reading : reads) {
					Map<Object, Object> firstValue = new HashMap<>();
					for (Map.Entry<Object, Set<Object>> e : reading.entrySet()) {
						Object cls = root(same, e.getKey());
						for (Object value : e.getValue()) {
							Object other = firstValue.putIfAbsent(cls, value);
							if (other != null && !root(same, other).equals(root(same, value))) {
								unite(same, other, value);
								nodes.add(other);
								nodes.add(value);
								changed = true;
							}
						}
					}
				}
			}
			same.keySet().forEach(nodes::add);
			return nodes;
		}

		/** The nodes that may have each restriction on a value: its instances, as {@link #instances} takes them (kept: the data do not change while the cut is made). */
		private Map<Node, Set<Object>> holdersOfValues() {
			if (holders == null) {
				holders = new HashMap<>();
				for (Node restriction : schema.values.keySet()) {
					holders.put(restriction, instances(Set.of(restriction)));
				}
			}
			return holders;
		}

		private static Object root(Map<Object, Object> same, Object node) {
			Object at = node;
			while (same.containsKey(at) && !same.get(at).equals(at)) {
				at = same.get(at);
			}
			return at;
		}

		private static void unite(Map<Object, Object> same, Object a, Object b) {
			Object x = root(same, a);
			Object y = root(same, b);
			same.putIfAbsent(x, x);
			same.putIfAbsent(y, y);
			if (!x.equals(y)) {
				same.put(x, y);
			}
		}

		/** The nodes that may be instances of the classes ({@link SliceSchema#classesOf}): typed with one, members of an enumeration, ends of the properties that have one as domain, range or filler. */
		private Set<Object> instances(Set<Node> start) {
			Set<Node> classes = new HashSet<>();
			start.forEach(c -> classes.addAll(schema.classesOf(c)));
			// what has a restriction on a property that has the class for domain has the property, so it is of the class
			Set<Node> held = new HashSet<>();
			classes.forEach(c -> schema.restrictionsOnDomain(c).forEach(restriction -> held.addAll(schema.classesOf(restriction))));
			Set<Object> nodes = new HashSet<>();
			held.forEach(c -> instancesOf.getOrDefault(c, List.of()).forEach(n -> nodes.add(key(n))));
			Set<Node> properties = new HashSet<>();
			for (Node c : classes) {
				instancesOf.getOrDefault(c, List.of()).forEach(n -> nodes.add(key(n)));
				schema.enumerations.getOrDefault(c, List.of()).forEach(nodes::add);
				if (schema.values.containsKey(c)) {
					nodes.add(key(schema.values.get(c)));
				}
				schema.domains.forEach((property, domain) -> {
					if (domain.contains(c)) {
						properties.addAll(schema.relatedTo(property));
					}
				});
				schema.ranges.forEach((property, range) -> {
					if (range.contains(c)) {
						properties.addAll(schema.relatedTo(property));
					}
				});
				schema.restrictions.forEach((restriction, parts) -> {
					if (c.equals(parts[1]) && parts[0] != null) {
						properties.addAll(schema.relatedTo(parts[0]));
					}
				});
			}
			for (Node property : properties) {
				for (Triple t : byPredicate.getOrDefault(property, List.of())) {
					nodes.add(key(t.getSubject()));
					nodes.add(key(t.getObject()));
				}
			}
			return nodes;
		}

		/**
		 * The classes of the typings of the data that the statements of the schema do not mention, typed as classes: what the backend derives of the data, given to every slice, so
		 * that the prototype that the backend makes for a class (OWL Full) is made in every slice and in the run of the schema alone, the same.
		 */
		private Set<Triple> typedClasses() {
			Node classType = org.apache.jena.graph.NodeFactory.createURI(OWL_NS + "Class");
			Node type = org.apache.jena.graph.NodeFactory.createURI(TYPE);
			Set<Triple> typed = new HashSet<>();
			for (Node cls : instancesOf.keySet()) {
				if (cls.isURI() && !schema.mentioned.contains(cls) && !TOP_CLASSES.contains(cls.getURI())) {
					typed.add(Triple.create(cls, type, classType));
				}
			}
			return typed;
		}

		/**
		 * The stable packing of the groups ({@link SliceMemo#stableSize} statements to a slice): a group with more statements than that is a slice alone; the others go, each, to the slice
		 * numbered by the hash of the smallest name of a subject of the group, among as many slices as the series 1, 2, 3, 4, 6, 8, 12, 16, ... gives for the statements of the small groups.
		 */
		private void stablePacking(Map<Object, List<Triple>> groups, List<Graph> slices, List<Integer> sizes, Map<Object, Integer> sliceOf) {
			int limit = SliceMemo.stableSize();
			int small = 0;
			for (List<Triple> group : groups.values()) {
				if (group.size() <= limit) {
					small += group.size();
				}
			}
			int buckets = stableSteps(Math.max(1, (small + limit - 1) / limit));
			Map<Integer, Integer> sliceOfBucket = new HashMap<>();
			for (Map.Entry<Object, List<Triple>> group : groups.entrySet()) {
				List<Triple> triples = group.getValue();
				int target;
				if (triples.size() > limit) {
					slices.add(new SetGraph());
					sizes.add(0);
					target = slices.size() - 1;
				} else {
					String name = null;
					for (Triple t : triples) {
						String subject = t.getSubject().toString();
						if (name == null || subject.compareTo(name) < 0) {
							name = subject;
						}
					}
					int bucket = Math.floorMod(scramble(name.hashCode()), buckets);
					Integer known = sliceOfBucket.get(bucket);
					if (known == null) {
						slices.add(new SetGraph());
						sizes.add(0);
						known = slices.size() - 1;
						sliceOfBucket.put(bucket, known);
					}
					target = known;
				}
				triples.forEach(slices.get(target)::add);
				sizes.set(target, sizes.get(target) + triples.size());
				sliceOf.put(group.getKey(), target);
			}
		}

		/** The least number of the series 1, 2, 3, 4, 6, 8, 12, 16, 24, ... (the powers of two and three times them) that is at least {@code n}. */
		private static int stableSteps(int n) {
			int power = 1;
			while (power < n) {
				if (power >= 2 && power * 3 / 2 >= n) {
					return power * 3 / 2;
				}
				power *= 2;
			}
			return power;
		}

		/** A mix of the bits of a hash, so that names that differ by a digit do not fall in neighbouring slices. */
		private static int scramble(int hash) {
			int h = hash * 0x9E3779B1;
			h ^= h >>> 15;
			h *= 0x85EBCA6B;
			h ^= h >>> 13;
			return h;
		}

		/** The groups of the data as slices: the statements by the group of their subject, the groups put in at most the number of slices that is asked, the biggest first. */
		private Plan slices(List<Triple> schemaTriples, Set<Node> terms) {
			Map<Object, List<Triple>> groups = new LinkedHashMap<>();
			for (Triple t : data) {
				groups.computeIfAbsent(find(key(t.getSubject())), k -> new ArrayList<>()).add(t);
			}
			int maxSlice = Math.max(0, Integer.getInteger(MAX_SLICE_PROPERTY, 0));
			int wanted = maxSlice > 0 ? groups.size() : Math.min(groups.size(), Integer.getInteger(SLICES_PROPERTY, Math.max(2, Runtime.getRuntime().availableProcessors())));
			if (wanted < 2) {
				return decline("one group of statements");
			}
			int biggest = groups.values().stream().mapToInt(List::size).max().orElse(0);
			if (biggest > BIGGEST * data.size()) {
				return decline("the biggest of " + groups.size() + " groups has " + biggest + " of " + data.size() + " statements");
			}
			List<Graph> slices = new ArrayList<>();
			List<Integer> sizes = new ArrayList<>();
			Map<Object, Integer> sliceOf = new HashMap<>();
			List<Map.Entry<Object, List<Triple>>> bySize = groups.entrySet().stream()
				.sorted(Comparator.comparingInt((Map.Entry<Object, List<Triple>> g) -> g.getValue().size()).reversed()).toList();
			if (maxSlice > 0) {
				// first fit, the biggest group first: the fullest slice that still holds the group, else a new slice; a group over the limit is a slice alone
				for (Map.Entry<Object, List<Triple>> group : bySize) {
					int size = group.getValue().size();
					int target = -1;
					for (int i = 0; i < slices.size(); i++) {
						if (sizes.get(i) + size <= maxSlice && (target < 0 || sizes.get(i) > sizes.get(target))) {
							target = i;
						}
					}
					if (target < 0) {
						slices.add(new SetGraph());
						sizes.add(0);
						target = slices.size() - 1;
					}
					group.getValue().forEach(slices.get(target)::add);
					sizes.set(target, sizes.get(target) + size);
					sliceOf.put(group.getKey(), target);
				}
				if (slices.size() < 2) {
					return decline("one slice");
				}
			} else if (SliceMemo.mode() != SliceMemo.Mode.OFF && (data.size() + SliceMemo.stableSize() - 1) / SliceMemo.stableSize() > wanted) {
				// stable packing: a group goes to the slice of the hash of its name, and the number of slices is a step of a fixed series, so that the slice a group is in
				// depends on the group and not on the others: the same slice comes back in the closures of the worlds that hold the same data with a few statements more or less
				stablePacking(groups, slices, sizes, sliceOf);
				if (slices.size() < 2) {
					return decline("one slice");
				}
			} else {
				for (int i = 0; i < wanted; i++) {
					slices.add(new SetGraph());
					sizes.add(0);
				}
				for (Map.Entry<Object, List<Triple>> group : bySize) {
					int smallest = 0;
					for (int i = 1; i < wanted; i++) {
						if (sizes.get(i) < sizes.get(smallest)) {
							smallest = i;
						}
					}
					group.getValue().forEach(slices.get(smallest)::add);
					sizes.set(smallest, sizes.get(smallest) + group.getValue().size());
					sliceOf.put(group.getKey(), smallest);
				}
			}
			Map<Node, Integer> memberOwner = new HashMap<>();
			for (Node member : schema.members) {
				memberOwner.put(member, sliceOf.getOrDefault(find(key(member)), -1));
			}
			Set<Triple> derived = inventing && !onePass ? typedClasses() : Set.of();
			Graph schemaGraph = new SetGraph();
			schemaTriples.forEach(schemaGraph::add);
			derived.forEach(schemaGraph::add);
			Plan plan = new Plan(schemaGraph, inventing, derived, memberOwner, slices, terms, groups.size(), biggest);
			Consumer<Plan> watching = observer;
			if (watching != null) {
				watching.accept(plan);
			}
			if (Boolean.getBoolean(TRACE_PROPERTY)) {
				System.err.println("MEASURE slicing: " + data.size() + " data statements, " + groups.size() + " groups, the biggest has " + biggest + ", " + slices.size() + " slices, the biggest has "
					+ sizes.stream().mapToInt(Integer::intValue).max().orElse(0));
			}
			return plan;
		}
	}
}
