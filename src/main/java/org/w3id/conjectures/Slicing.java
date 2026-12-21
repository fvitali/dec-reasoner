/*
 * SPDX-License-Identifier: MIT
 * Slicing.java - cuts the content of a world in groups of statements that no rule of the backend can join, so that each is closed apart.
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
	 * {@value #PROPERTY}. Off, a world that is closed with one run is not cut (as before). The fixed point of the backend is the other mode, {@value BackendClosure#FIXED_POINT_PROPERTY}.
	 */
	static final String ONE_PASS_PROPERTY = "dec.opt.slicing.onePass";
	/** The system property that makes each sliced closure print one line of what it cut (for the bench; off by default). */
	static final String TRACE_PROPERTY = "dec.opt.slicing.trace";
	private static final int DEFAULT_MIN = 100;
	/** A world where the biggest slice has more than this part of the data is not sliced: nothing is gained. */
	static final double BIGGEST = 0.8;

	/** The properties of the vocabularies that are data: no rule reads them but the ones with a variable predicate. */
	private static final Set<String> ANNOTATIONS = Set.of(RDFS_NS + "label", RDFS_NS + "comment", RDFS_NS + "seeAlso", RDFS_NS + "isDefinedBy", OWL_NS + "versionInfo");
	static final Set<String> TOP_CLASSES = Set.of(OWL_NS + "Thing", RDFS_NS + "Resource", RDFS_NS + "Literal");
	static final String TYPE = RDF_NS + "type";
	static final String SAME_AS = OWL_NS + "sameAs";
	static final String DIFFERENT_FROM = OWL_NS + "differentFrom";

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
			SlicingCut cut = new SlicingCut(read, data, inventing, backend, schema, mode);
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
		SlicingCut cut = new SlicingCut(read, data, false, backend, schema, validationLinkMode);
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
	 * The system property {@code dec.opt.slicing.links}: {@code rules} (the ties that the rules make), {@code hand} (the earlier mode) or {@code both} (the union: ties more); unset: {@code rules} for
	 * a backend that makes no node from the schema alone, {@code both} for one that does (OWL Full). A node that a backend makes from the schema alone (the prototype of a class) is one node of the
	 * answer, and every statement that the rules give it is of it: the slices are run each with its copy of it, and the answer is the whole's up to blank nodes only if all the statements about it
	 * come from one slice. No instance of a rule has data atoms for such a node, so the ties of the rules do not see it; the ones written by hand absorb the nodes that it is the same as. A node
	 * that a rule makes from data is born in the group of the statements that made it (the lemma of locality of {@code docs/paper/slicing-nei-mondi.md} §4), and the rules' ties are enough.
	 */
	static volatile String linkMode = System.getProperty("dec.opt.slicing.links");
	/**
	 * The system property {@code dec.opt.slicing.schemaLinks}: the ties that a closure with one run of an OWL Full backend has when {@link #linkMode} is unset. {@code fine} (default): the ties of the
	 * rules, and by hand only the ones for the nodes that the schema makes (the members of an enumeration and the instances of one, the ends of {@code hasValue}, the disjoint classes), see {@link SlicingCut#link}, and
	 * no cut if the schema alone has a visible blank node (a witness of an existential restriction) that those ties do not cover ({@link #fineWitness}: its constants are at most one member of an enumeration and its
	 * classes have no disjoint class), the criterion of {@code docs/paper/diagnosi-gruppo-full.md} §12, which closes C36, C37, C38 and the hole 1 and leaves the paintings at 10,000 cut (947); {@code tight}: the same
	 * ties and no refusal (the holes 2 and 3 are open: C36, C37, C38 lose statements); {@code both}: the union of the rules and of all the ties written by hand, as before (the fine group of OWL Full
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
	 * The system property {@code dec.opt.slicing.witnesses}: {@code certify} (default): the world is cut as with {@code fine} and the certificate after the runs joins what the witnesses tie ({@link WitnessMerge}); {@code refuse} refuses the cut of a world whose backend makes witnesses ({@link SliceRules#makesWitnesses}) and whose schema has a restriction
	 * that they are made for ({@link #witnessRestriction}), for the closure and for the validation; {@code validation}: the refusal only for the validation (the closure has only the criterion of {@link #fineWitness}: for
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
	 * Whether the cut puts together the groups that a witness reaches ({@code dec.opt.slicing.witnesses=merge}, {@link WitnessMerge}) instead of refusing: the backend makes witnesses and the schema has a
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

	/** Whether the cut is certified after the runs instead of analysed before them ({@code dec.opt.slicing.witnesses=certify}): the same conditions as {@link #mergesWitnesses}. */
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

	static Plan decline(String why) {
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
}
