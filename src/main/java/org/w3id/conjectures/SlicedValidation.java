/*
 * SPDX-License-Identifier: MIT
 * SlicedValidation.java - the validation of a graph cut in pieces, each with the module of the schema it uses.
 */
package org.w3id.conjectures;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Predicate;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ValidityReport;
import org.apache.jena.reasoner.rulesys.FBRuleReasoner;
import org.apache.jena.reasoner.rulesys.Rule;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * The validation of a graph that the backend is asked for (the controls of variants B and C: the union of the closures of two worlds, a world by itself, the context), cut in pieces
 * that no rule of validation can join, each validated by itself with the module of the schema that its terms reach. The statements are those of {@link Slicing#groups} (the ties that are
 * safe for the closure are safe for the validation: {@code docs/paper/progetto-slicing-completo.md} §3.3, §5.2); the verdict is that of the whole graph under the lemma of locality of
 * validation (§5.2): a violation is an instance of a rule of validation whose data atoms are of one group, and whose guards are statements of the schema that share a term with it, so it is in
 * the piece of the group with the module of its terms.
 *
 * <p>What is not validated. The graph of a union is made of the closures of two worlds; a group whose statements are all of one of them, when that one is valid by itself and the module
 * of the group is the schema that that one has, is what that one validated, so it is not validated again: what remains is the part of the union that the two worlds make together, and
 * the schema that one adds to the other. The schema is validated by itself, in the module of the statements that one part has more than the other, or whole when the graph is of one part.
 *
 * <p>What stays whole. The cut is declined, and the caller validates the graph as it is, where the backend has a rule of a shape that is not known ({@link SliceRules#validationWhy}); where the
 * schema has a construct that the cut is not proved for ({@link SliceSchema.Unserved}); where the graph has fewer data statements than {@code dec.opt.slicing.min}; where what has to be
 * validated is {@code COST_SHARE} of the data or more (the cut would not pay). A piece that is not valid is not taken at its word: the whole graph is validated and its report is the answer
 * ({@link #confirm}), because the guards on prototypes of OWL Mini and Full make a piece say more than the whole.
 *
 * <p>The cost gate: before the graph is partitioned, {@link ValidationCostGate} says from the times that each path has taken on graphs of a similar size whether to cut it
 * or to validate it whole, here, and give the report; the verdict is the same either way. {@value #AUTO_PROPERTY} false or {@value ValidationCostGate#PROPERTY} false turn it off. In the large classes of graphs the gate does not validate graphs whole to measure the whole: it estimates its cost from
 * the smaller classes ({@value ValidationCostGate#MODEL_PROPERTY} {@code trial} brings back the old trials); the verdict is the same on both paths, so only the time depends on it.
 *
 * <p>State: the memory of the verdicts of the schemas that were validated alone, by content, and the statistics of the cost gate, in an instance; safe for threads: what a validation
 * knows is in its own variables, the memory of the schemas is a {@link Memo} and the gate is locked, so the controls of a level can validate on several threads with one instance. Used by {@link OwlControl}.
 */
final class SlicedValidation {
	/** The system property that turns the cut of the validations on, when the master switch {@value Slicing#PROPERTY} is on (true by default). */
	static final String PROPERTY = "dec.opt.slicing.validation";
	/** The system property that, set to false, leaves the backends that make prototypes (OWL Mini and Full) out of the cut of the validations (true by default). */
	static final String FULL_PROPERTY = "dec.opt.slicing.validation.full";
	/** The system property that, set to false, gives every piece the whole schema (true by default). */
	static final String MODULE_PROPERTY = "dec.opt.slicing.module";
	/** The system property that, set to false, turns the cost gates off, the share of the pieces and {@link ValidationCostGate}: the pieces are made even where they would be most of the graph or cost more than the whole (true by default). */
	static final String AUTO_PROPERTY = "dec.opt.slicing.auto";
	/**
	 * The system property that, set to false, turns off the shared-base mechanism (the first slice of {@code docs/paper/studio-base-comune.md} §9): the memory of the validated pieces by content and the errors of the pieces taken as the errors of the graph for the backends that have no guard that reads the graph
	 * (RDFS, OWL Micro). Off, this class does what it did before (true by default).
	 */
	static final String SHARED_PROPERTY = "dec.opt.slicing.sharedBase";
	/** The system property that, set to false, turns off only the memory of the pieces (true by default, and only with {@value #SHARED_PROPERTY}). */
	static final String SHARED_MEMO_PROPERTY = "dec.opt.slicing.sharedBase.memo";
	/** The system property that, set to false, turns off only the errors of the pieces taken as the errors of the graph (true by default, and only with {@value #SHARED_PROPERTY}). */
	static final String SHARED_CONFIRM_PROPERTY = "dec.opt.slicing.sharedBase.confirm";
	/**
	 * The system property that, set to true, makes a validation that takes the errors of the pieces as the errors of the graph validate the whole graph too and compare (the verdict and the nodes
	 * blamed), and fail with an {@link IllegalStateException} if they differ: a check for the tests and for the measures, which costs what the whole validation costs (false by default).
	 */
	static final String SHARED_VERIFY_PROPERTY = "dec.opt.slicing.sharedBase.verify";
	/**
	 * The system property of the local confirmation; on when unset (sixth part; set it to {@code false} to turn it off). {@code true}: a piece that is not valid is taken as an error of the union,
	 * without validating the union, when the module of schema of that piece is plain (the proved subset); {@code whole}: also, for a piece whose module is not plain, the piece with the whole schema
	 * decides (NOT proved, for the measures and the differential); anything else: off. It acts only with {@value #SHARED_PROPERTY} and {@value #SHARED_CONFIRM_PROPERTY} on, for the rules of OWL Mini and Full.
	 */
	static final String LOCAL_CONFIRM_PROPERTY = "dec.opt.slicing.sharedBase.localConfirm";
	/** The most data statements that the groups put in one piece have. */
	private static final int PIECE = 150;
	/** The share of the data that the pieces to validate may have before the cut is not worth it. */
	private static final double COST_SHARE = 0.7;
	/** The most validated pieces that the memory keeps: past it a piece is validated and not kept, as before (the memory is for the evaluation, and holds the statements of each piece). */
	private static final int MEMORY_LIMIT = 50_000;

	/**
	 * What is known of the rules of a backend, for taking the errors of a piece that is not valid as the errors of the whole graph: the rules are the ones that were read to prove it,
	 * recognised by their text, not by the name of the engine.
	 */
	enum Audit {
		/** Rules that were not read (another version of Jena, the rules of a user): a piece that is not valid is confirmed on the whole graph. */
		NONE,
		/** Rules in which none that is used for validating reads the graph so that more statements take violations away (RDFS, OWL Micro): the errors of a piece are errors of the whole graph. */
		MONOTONE,
		/**
		 * Rules of OWL Mini and Full, whose validation reads the prototypes of the classes ({@code noValue(?T rb:prototype ?X)}): the errors of a piece are errors of the whole graph only when the schema of the graph
		 * is {@link #plain}, so that no prototype is equal to any node and none has a statement that is not a typing.
		 */
		PROTOTYPES
	}

	/** The rules of Jena 5.1.0 that were read: the number of rules and the start of the SHA-256 of their texts, for RDFS, OWL Micro, OWL Mini and OWL Full. */
	private static final Map<String, Audit> READ = Map.of("45:3a7903914b33066e", Audit.MONOTONE, "228:be5a9271c9b33b9b", Audit.MONOTONE, "258:a5f841480165fbf4", Audit.PROTOTYPES,
		"263:6b76d165e426b473", Audit.PROTOTYPES);
	/** The predicates of the statements of a schema that is plain, {@link #plain}. */
	private static final Set<String> PLAIN_PREDICATES = Set.of(DecUtils.RDFS_NS + "subClassOf", DecUtils.RDFS_NS + "subPropertyOf", DecUtils.RDFS_NS + "domain", DecUtils.RDFS_NS + "range",
		DecUtils.OWL_NS + "disjointWith", DecUtils.OWL_NS + "equivalentClass", DecUtils.OWL_NS + "equivalentProperty", DecUtils.OWL_NS + "inverseOf");
	/** The classes that a plain schema types its terms with ({@code rdf:type}). */
	private static final Set<String> PLAIN_TYPES = Set.of(DecUtils.OWL_NS + "Class", DecUtils.RDFS_NS + "Class", DecUtils.RDF_NS + "Property", DecUtils.OWL_NS + "ObjectProperty",
		DecUtils.OWL_NS + "DatatypeProperty", DecUtils.OWL_NS + "AnnotationProperty", DecUtils.OWL_NS + "FunctionalProperty", DecUtils.OWL_NS + "InverseFunctionalProperty", DecUtils.OWL_NS + "SymmetricProperty",
		DecUtils.OWL_NS + "TransitiveProperty");
	private static final Map<Reasoner, Audit> AUDITED = new WeakHashMap<>();

	/** What watches may read: why a validation that was asked to be cut was not (null: nothing watches). */
	static volatile java.util.function.Consumer<String> declined;
	/** What watches may read: how many pieces a cut validation made and how many data statements they had (null: nothing watches). */
	static volatile java.util.function.Consumer<String> observer;
	/** Counters for the measures: the time spent in the partition of the graphs that were asked to be cut (the groups and the choice of what to validate, not the validations of the parts by themselves), in nanoseconds, and how many graphs. */
	static final java.util.concurrent.atomic.LongAdder PARTITION_NANOS = new java.util.concurrent.atomic.LongAdder();
	static final java.util.concurrent.atomic.LongAdder PARTITIONS = new java.util.concurrent.atomic.LongAdder();

	/** What a test may put in place of the test of what is a universal node, one that does not tie a piece to the schema: a mutant that must be noticed (null: {@link #universalOf}). */
	static volatile Predicate<Node> vocabulary;
	/** The groups of a graph: the production ones, or the ones a test gives. */
	private final Function<Graph, Slicing.Grouped> planner;
	/** The reports of the schemas validated alone, by their statements. */
	private final Memo<Set<Triple>, ValidityReport> schemas = new Memo<>();
	/** What each path of a validation took on graphs of each size. */
	private final ValidationCostGate gate = new ValidationCostGate();
	/** The reports of the pieces validated, by their exact statements (only with {@value #SHARED_PROPERTY}): the same statements are validated once. */
	private final Memo<Set<Triple>, ValidityReport> pieces = new Memo<>();
	/** How many pieces the memory holds ({@value #MEMORY_LIMIT} at most). */
	private final AtomicInteger remembered = new AtomicInteger();

	SlicedValidation() {
		this(input -> null);
	}

	/**
	 * @param planner how a graph is cut, or {@code input -> null} for the ties of {@link Slicing#groups}; a test gives a worse one to see that its comparison notices
	 */
	SlicedValidation(Function<Graph, Slicing.Grouped> planner) {
		this.planner = planner;
	}

	/**
	 * Whether the cut of the validations is on for a backend: the master switch, this one, and, for the backends that make prototypes for the classes and have rules of validation that read them
	 * (OWL Mini and Full), {@value #FULL_PROPERTY} unless it is false. The verdict of the pieces is taken as it is only when it is valid: see {@link #validate}.
	 */
	static boolean enabled(Reasoner backend) {
		if (!Slicing.enabled() || "false".equalsIgnoreCase(System.getProperty(PROPERTY))) {
			return false;
		}
		return !(SliceRules.inventsFromSchema(backend) && SliceRules.validationReadsPrototypes(backend)) || !"false".equalsIgnoreCase(System.getProperty(FULL_PROPERTY));
	}

	/**
	 * What is to be validated of a graph: its groups, the schema, what each part has of it, and the groups that are left out because a part that is valid by itself has them.
	 *
	 * @param why null when the graph is cut and the cut pays, else why not
	 */
	private record Selection(String why, Slicing.Grouped grouped, Schema schema, Predicate<Node> universal, boolean module, List<Set<Triple>> schemaOf, List<Boolean> valid, List<Integer> toValidate, int validated,
		int total) {
	}

	/** The time of a selection that is not the identification of the slices: the validations of the parts by themselves that it asks, and the groups, counted apart. */
	private static final class Clock {
		long nested;
		long grouping;
	}

	private Selection select(Reasoner backend, Graph thin, List<Graph> parts, Predicate<Graph> validAlone) {
		long started = EvaluationStats.start();
		Clock clock = new Clock();
		Predicate<Graph> timed = validAlone == null ? null : part -> {
			long asked = System.nanoTime();
			try {
				return validAlone.test(part);
			} finally {
				clock.nested += System.nanoTime() - asked;
			}
		};
		try {
			return selectTimed(backend, thin, parts, timed, clock);
		} finally {
			PARTITION_NANOS.add(System.nanoTime() - started - clock.nested);
			PARTITIONS.increment();
			EvaluationStats.current().identification(EvaluationStats.Identification.CHOICE, started, clock.nested + clock.grouping);
		}
	}

	private Selection selectTimed(Reasoner backend, Graph thin, List<Graph> parts, Predicate<Graph> validAlone, Clock clock) {
		Predicate<Node> universal = universalOf(backend);
		long grouping = EvaluationStats.start();
		Slicing.Grouped grouped = planner.apply(thin);
		if (grouped == null) {
			grouped = Slicing.groups(thin, backend, Slicing.minimum());
		}
		clock.grouping = System.nanoTime() - grouping;
		EvaluationStats.current().identification(EvaluationStats.Identification.GROUPING, grouping, 0);
		if (grouped.why() != null) {
			return new Selection(grouped.why(), grouped, null, universal, false, null, null, null, 0, 0);
		}
		int total = 0;
		for (List<Triple> group : grouped.groups()) {
			total += group.size();
		}
		if (total < Slicing.minimum()) {
			return new Selection("only " + total + " data statements", grouped, null, universal, false, null, null, null, 0, total);
		}
		Schema schema = new Schema(grouped.schema(), universal);
		boolean module = !"false".equalsIgnoreCase(System.getProperty(MODULE_PROPERTY));
		// what each part has of the schema, and which parts are valid by themselves
		List<Set<Triple>> schemaOf = new ArrayList<>();
		List<Boolean> valid = new ArrayList<>();
		for (Graph part : parts) {
			Set<Triple> mine = new HashSet<>();
			for (Triple t : grouped.schema()) {
				if (part.contains(t)) {
					mine.add(t);
				}
			}
			schemaOf.add(mine);
			valid.add(parts.size() > 1 && validAlone != null && validAlone.test(part));
		}
		List<Integer> toValidate = new ArrayList<>();
		int validated = 0;
		for (int i = 0; i < grouped.groups().size(); i++) {
			List<Triple> group = grouped.groups().get(i);
			if (!leftOut(withCopies(grouped, i), parts, schemaOf, valid, schema, module, universal)) {
				toValidate.add(i);
				validated += group.size();
			}
		}
		String why = !"false".equalsIgnoreCase(System.getProperty(AUTO_PROPERTY)) && validated >= COST_SHARE * total ? "the pieces to validate are " + validated + " of " + total + " data statements" : null;
		return new Selection(why, grouped, schema, universal, module, schemaOf, valid, toValidate, validated, total);
	}

	/**
	 * What the cut of a union validates, measured and not validated (the comparison of the slices with the ones of the 1.0 by hand asks for the partition only).
	 *
	 * @param validAlone the parts that are taken to be valid by themselves, so that the groups that are all in one of them, with its schema, are left out
	 * @return one row for each group that is validated, {statements of the group with the copies of the bridges, statements of the group, statements of its module of the schema, a number that
	 *         tells the group by its statements}; null if the union is not cut
	 */
	List<int[]> measure(Reasoner backend, Graph thin, List<Graph> parts, Predicate<Graph> validAlone) {
		Selection selection = select(backend, thin, parts, validAlone);
		if (selection.grouped().why() != null || selection.total() < Slicing.minimum()) {
			return null;
		}
		List<int[]> rows = new ArrayList<>();
		for (int i : selection.toValidate()) {
			List<Triple> all = withCopies(selection.grouped(), i);
			Set<Node> terms = new HashSet<>();
			all.forEach(t -> addTerms(t, terms, selection.universal()));
			rows.add(new int[] { all.size(), selection.grouped().groups().get(i).size(), selection.schema().module(terms).size(), new HashSet<>(all).hashCode() });
		}
		return rows;
	}

	/**
	 * Validates a graph by pieces, or whole when the cost gate says the pieces would cost more.
	 *
	 * @param backend the backend that validates
	 * @param thin the statements to validate (the parts, without the axioms of the backend)
	 * @param parts the graphs that {@code thin} is made of, the closures of the worlds: a statement of one of them is not new to it
	 * @param validAlone whether a part is valid by itself (asked of the parts only, for the groups to leave out); null: nothing is left out
	 * @return the verdict, with the reports of the pieces or the report of the whole graph, or null if the graph cannot be cut (the rules of the backend, the schema, too few data statements,
	 *         pieces that are most of the graph) and the caller validates it whole
	 */
	ValidityReport validate(Reasoner backend, Graph thin, List<Graph> parts, Predicate<Graph> validAlone) {
		EvaluationStats stats = EvaluationStats.current();
		int statements = thin.size();
		boolean gated = ValidationCostGate.enabled();
		ValidationCostGate.Choice choice = gated ? gate.choose(statements) : new ValidationCostGate.Choice(ValidationCostGate.Path.CUT, false);
		if (gated) {
			stats.gate(choice.path() == ValidationCostGate.Path.CUT, choice.probe());
		}
		if (choice.path() == ValidationCostGate.Path.WHOLE) {
			long started = EvaluationStats.start();
			ValidityReport whole = validateWhole(backend, thin, parts.size());
			gate.record(statements, choice, System.nanoTime() - started);
			return whole;
		}
		long started = EvaluationStats.start();
		long[] nested = { 0, 0 };
		long waited = SliceLinks.waitedNanos();
		Predicate<Graph> timed = validAlone == null ? null : part -> {
			long asked = System.nanoTime();
			long waitedBefore = SliceLinks.waitedNanos();
			try {
				return validAlone.test(part);
			} finally {
				// the validation of the part is counted and taken away whole, with the waits inside it, which are not to be taken away twice
				nested[0] += System.nanoTime() - asked;
				nested[1] += SliceLinks.waitedNanos() - waitedBefore;
			}
		};
		ValidityReport report = cut(backend, thin, parts, timed);
		if (gated) {
			// an attempt that stops after the partition costs the partition and then the whole validation that the caller makes (charged by what was measured of it). The time is the thread's own work: the time that it waited for the
			// closure of a schema that another thread was making is not taken as cost of the cut (it made the gate choose the whole graph, which costs 2-4 times more)
			long waits = SliceLinks.waitedNanos() - waited - nested[1];
			gate.record(statements, choice, gate.cutCost(statements, Math.max(0, System.nanoTime() - started - nested[0] - waits), report == null));
		}
		return report;
	}

	/**
	 * Validates a graph whole, counting the validation and its time: the kind is a world by itself or the closure of one when the graph is of one part, a union when it is of more.
	 *
	 * @param backend the backend that validates
	 * @param thin the statements to validate
	 * @param parts how many graphs {@code thin} is made of
	 * @return what the backend says of the graph
	 */
	static ValidityReport validateWhole(Reasoner backend, Graph thin, int parts) {
		long started = EvaluationStats.start();
		ValidityReport report = ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(thin)).validate();
		EvaluationStats.current().validation(parts > 1 ? EvaluationStats.Validation.UNION : EvaluationStats.Validation.ALONE, started);
		return report;
	}

	/**
	 * Validates whole a graph whose cut stopped after the partition ({@link #validate} gave null), and tells the cost gate how long it took: in the classes whose whole is estimated that is
	 * the only measure of the whole that the class gets, and without it the gate keeps paying the partition and the whole validation for good.
	 *
	 * @param backend the backend that validates
	 * @param thin the statements to validate
	 * @param parts how many graphs {@code thin} is made of
	 * @return what the backend says of the graph
	 */
	ValidityReport validateWholeAfterCut(Reasoner backend, Graph thin, int parts) {
		long started = System.nanoTime();
		ValidityReport whole = validateWhole(backend, thin, parts);
		if (ValidationCostGate.enabled()) {
			gate.sampleWhole(thin.size(), System.nanoTime() - started);
		}
		return whole;
	}

	/** @return the cost gate of this instance, for the tests */
	ValidationCostGate gate() {
		return gate;
	}

	/** The cut: the report of the pieces, or null when the graph is not cut and the caller validates it whole. */
	private ValidityReport cut(Reasoner backend, Graph thin, List<Graph> parts, Predicate<Graph> validAlone) {
		Selection selection = select(backend, thin, parts, validAlone);
		if (selection.why() != null) {
			return decline(selection.why());
		}
		Slicing.Grouped grouped = selection.grouped();
		Schema schema = selection.schema();
		boolean module = selection.module();
		Predicate<Node> universal = selection.universal();
		List<Set<Triple>> schemaOf = selection.schemaOf();
		List<Boolean> valid = selection.valid();
		List<Integer> toValidate = selection.toValidate();
		int validated = selection.validated();
		int total = selection.total();
		EvaluationStats stats = EvaluationStats.current();
		List<ValidityReport> reports = new ArrayList<>();
		ValidityReport ofSchema = parts.size() > 1 ? schemaAdded(backend, schema, universal, schemaOf, valid) : schemaAlone(backend, grouped.schema());
		if (ofSchema != null) {
			if (!ofSchema.isValid()) {
				return confirm(backend, thin, 0);
			}
			reports.add(ofSchema);
		}
		if (shared()) {
			return cutShared(backend, thin, selection, reports);
		}
		int pieces = 0;
		boolean merging = Slicing.certified(grouped.schema(), backend);
		List<Set<Triple>> validatedPieces = new ArrayList<>();
		for (List<Integer> piece : pack(toValidate, grouped.groups())) {
			Graph graph = GraphFactory.createDefaultGraph();
			Set<Node> terms = new HashSet<>();
			for (int i : piece) {
				for (Triple t : withCopies(grouped, i)) {
					graph.add(t);
					addTerms(t, terms, universal);
				}
			}
			(module ? schema.module(terms) : grouped.schema()).forEach(graph::add);
			long started = EvaluationStats.start();
			ValidityReport report = ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(graph)).validate();
			stats.validation(EvaluationStats.Validation.PIECE, started);
			pieces++;
			if (!report.isValid()) {
				return confirm(backend, thin, pieces);
			}
			reports.add(report);
			if (merging) {
				validatedPieces.add(new LinkedHashSet<>(graph.find().toList()));
			}
		}
		if (merging && !certified(Certificate.of(backend, grouped.schema()), validatedPieces)) {
			return confirm(backend, thin, pieces);
		}
		java.util.function.Consumer<String> watching = observer;
		if (watching != null) {
			watching.accept(pieces + " pieces, " + validated + " of " + total + " data statements");
		}
		return new Composite(reports);
	}

	/** Whether the shared-base mechanism is on ({@value #SHARED_PROPERTY}, read at each validation, true when unset). */
	static boolean shared() {
		return !"false".equalsIgnoreCase(System.getProperty(SHARED_PROPERTY));
	}

	private static boolean memoryOn() {
		return shared() && !"false".equalsIgnoreCase(System.getProperty(SHARED_MEMO_PROPERTY));
	}

	/** The mode of the local confirmation, {@value #LOCAL_CONFIRM_PROPERTY}: "true", "whole" or "off". */
	private static String localConfirmMode() {
		String value = System.getProperty(LOCAL_CONFIRM_PROPERTY);
		// sixth part: on when unset (the proved subset: a piece whose module of schema is plain); "false" or anything else but "true" and "whole": off
		return value == null || "true".equalsIgnoreCase(value) ? "true" : "whole".equalsIgnoreCase(value) ? "whole" : "off";
	}

	private static boolean localConfirmOn() {
		return shared() && !"false".equalsIgnoreCase(System.getProperty(SHARED_CONFIRM_PROPERTY));
	}

	/**
	 * What is known of the rules of a backend, for taking the errors of a piece as the errors of the graph: {@link Audit#MONOTONE} or {@link Audit#PROTOTYPES} when the text of its rules is the text of
	 * the rules that were read and the rules of validation read the prototypes of the classes exactly when it was found that they do;
	 * {@link Audit#NONE} otherwise (another version of Jena, the rules of a user).
	 *
	 * @param backend the backend that validates
	 * @return what is known of its rules
	 */
	static Audit audit(Reasoner backend) {
		synchronized (AUDITED) {
			Audit known = AUDITED.get(backend);
			if (known != null) {
				return known;
			}
		}
		Audit found = Audit.NONE;
		if (backend instanceof FBRuleReasoner rules && rules.getRules() != null) {
			Audit read = READ.get(fingerprint(rules.getRules()));
			if (read != null && (read == Audit.PROTOTYPES) == SliceRules.validationReadsPrototypes(backend)) {
				found = read;
			}
		}
		synchronized (AUDITED) {
			AUDITED.put(backend, found);
		}
		return found;
	}

	/**
	 * Forgets what is remembered for a backend (a dataset that is closing; see {@link SliceLinks#forget}).
	 *
	 * @param backend the backend of the dataset
	 */
	static void forget(Reasoner backend) {
		synchronized (AUDITED) {
			AUDITED.remove(backend);
		}
	}

	/**
	 * Whether a schema is plain (§9.3 of the study): all its statements are a sub-class, a sub-property, a domain, a range, a disjointness, an equivalence of classes or of properties, an inverse, or a typing
	 * of a term as a class or as a property (of the kinds that say nothing of the individuals), and none has a literal for object. In a plain schema the rules of OWL Mini and Full that give a statement about
	 * a node to the instances of a class, and so to the prototype of the class (the node that {@code prototype1} makes for it), are not applicable: they need a restriction on a value, an enumeration or a
	 * restriction that is existential or of a minimum, which a plain schema does not have. A prototype has then no statement that is not a typing, no rule makes it the same as another node, and the guard on
	 * the prototypes is true for every node of the data.
	 *
	 * @param schema the statements of the schema of the graph that is validated ({@link Slicing.Grouped#schema})
	 * @return true if every statement of it is of the kinds above
	 */
	static boolean plain(Collection<Triple> schema) {
		for (Triple t : schema) {
			Node predicate = t.getPredicate();
			if (!predicate.isURI() || t.getObject().isLiteral()) {
				return false;
			}
			String uri = predicate.getURI();
			if (PLAIN_PREDICATES.contains(uri)) {
				continue;
			}
			if (!uri.equals(DecUtils.RDF_NS + "type") || !t.getObject().isURI() || !PLAIN_TYPES.contains(t.getObject().getURI())) {
				return false;
			}
		}
		return true;
	}

	/** The number of the rules and the start of the SHA-256 of their texts: what recognises the rules that were read. */
	static String fingerprint(List<Rule> rules) {
		StringBuilder text = new StringBuilder();
		for (Rule rule : rules) {
			text.append(rule).append('\n');
		}
		try {
			byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
			StringBuilder hex = new StringBuilder();
			for (int i = 0; i < 8; i++) {
				hex.append(String.format("%02x", digest[i]));
			}
			return rules.size() + ":" + hex;
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/**
	 * The pieces, validated with the memory and the errors of the pieces: a piece is validated once for its exact statements, and where the rules of the backend have no guard that reads the graph ({@link Audit#MONOTONE}) a piece that is not valid is not
	 * given to the whole graph: the errors of the pieces are the errors of the graph, and every piece is validated so that none is missing. For the other backends the whole graph is validated, as in
	 * {@link #cut}, at the first piece that is not valid. With {@value #LOCAL_CONFIRM_PROPERTY} a piece that is not valid is also an error of the
	 * graph when its own module of schema is plain; the first piece that is not valid and has a module that is not plain gives the whole graph, whatever the pieces before it said.
	 */
	private ValidityReport cutShared(Reasoner backend, Graph thin, Selection selection, List<ValidityReport> reports) {
		Slicing.Grouped grouped = selection.grouped();
		Schema schema = selection.schema();
		boolean module = selection.module();
		Predicate<Node> universal = selection.universal();
		Audit audit = localConfirmOn() ? audit(backend) : Audit.NONE;
		boolean errorsOfPieces = audit == Audit.MONOTONE || audit == Audit.PROTOTYPES && plain(grouped.schema());
		String local = audit == Audit.PROTOTYPES ? localConfirmMode() : "off";
		int pieces = 0;
		boolean merging = Slicing.certified(grouped.schema(), backend);
		boolean certifying = Slicing.certifiesWitnesses(grouped.schema(), backend);
		List<Set<Triple>> validatedPieces = new ArrayList<>();
		List<Set<Triple>> pieceData = new ArrayList<>();
		List<Set<Node>> pieceTerms = new ArrayList<>();
		List<ValidityReport> pieceReports = new ArrayList<>();
		int base = reports.size();
		boolean anyDeferred = false;
		boolean anyPlain = false;
		Certificate certificate = merging ? Certificate.of(backend, grouped.schema()) : null;
		for (List<Integer> pack : pack(selection.toValidate(), grouped.groups())) {
			Set<Triple> data = new LinkedHashSet<>();
			Set<Node> terms = new HashSet<>();
			for (int i : pack) {
				for (Triple t : withCopies(grouped, i)) {
					data.add(t);
					addTerms(t, terms, universal);
				}
			}
			Collection<Triple> schemaOfPiece = module ? schema.module(terms) : grouped.schema();
			Set<Triple> content = new LinkedHashSet<>(data);
			content.addAll(schemaOfPiece);
			ValidityReport report = validated(backend, content, EvaluationStats.Validation.PIECE, certificate);
			pieces++;
			if (merging) {
				validatedPieces.add(content);
				pieceData.add(data);
				pieceTerms.add(terms);
				pieceReports.add(report);
			}
			if (report.isValid()) {
				reports.add(report);
				continue;
			}
			if (errorsOfPieces) {
				reports.add(report);
				continue;
			}
			if (!"off".equals(local) && plain(schemaOfPiece)) {
				// the module of this piece is plain: its errors are errors of the union
				WitnessMerge.Counters.LOCAL_PLAIN.increment();
				anyPlain = true;
				reports.add(report);
				continue;
			}
			if ("true".equals(local) && certifying) {
				// a module that is not plain; the errors of the piece are the union's if, after the certificate, the pieces are not tied and the piece
				// touches no statement that the witnesses of the schema make: decided after the loop, with the pieces that the certificate joins
				anyDeferred = true;
				reports.add(report);
				continue;
			}
			WitnessMerge.Counters.LOCAL_OTHER.increment();
			if ("whole".equals(local)) {
				// not proved (§4.4): the piece with the whole schema says it; kept for the measures and the differential
				Set<Triple> withWhole = new LinkedHashSet<>(data);
				withWhole.addAll(grouped.schema());
				reports.add(validated(backend, withWhole, EvaluationStats.Validation.LOCAL));
				continue;
			}
			return confirm(backend, thin, pieces);
		}
		java.util.function.Consumer<String> watching = observer;
		if (watching != null) {
			watching.accept(pieces + " pieces, " + selection.validated() + " of " + selection.total() + " data statements");
		}
		ValidityReport composed = new Composite(reports);
		// second part: the certificate runs whenever a piece is not valid and was taken (plain or deferred) too: the errors that the pieces tied by a witness have together are not in their reports
		boolean invalidTaken = anyDeferred || anyPlain;
		if (merging && (composed.isValid() || invalidTaken)) {
			if (certifying) {
				// fifth part: the pieces that the certificate finds tied are put together and only those are validated again, to the fixed point
				List<ValidityReport> rebuilt = certifyAndJoin(backend, grouped, schema, module, certificate, validatedPieces, pieceData, pieceTerms, pieceReports, invalidTaken);
				if (rebuilt == null) {
					return confirm(backend, thin, pieces);
				}
				if (invalidTaken) {
					WitnessMerge.Facets[] facets;
					try {
						facets = certificate.merge().facetsOf(validatedPieces, certificate.facets());
					} catch (WitnessMerge.Unmergeable e) {
						return confirm(backend, thin, pieces);
					}
					for (int i = 0; i < rebuilt.size(); i++) {
						if (rebuilt.get(i).isValid()) {
							continue;
						}
						Collection<Triple> schemaOfPiece = module ? schema.module(pieceTerms.get(i)) : grouped.schema();
						if (plain(schemaOfPiece)) {
							continue;
						}
						if (WitnessMerge.touches(facets[i])) {
							WitnessMerge.Counters.LOCAL_TOUCHING.increment();
							return confirm(backend, thin, pieces);
						}
						WitnessMerge.Counters.LOCAL_CERTIFIED.increment();
					}
				}
				List<ValidityReport> all = new ArrayList<>(reports.subList(0, base));
				all.addAll(rebuilt);
				composed = new Composite(all);
			} else if (!certified(certificate, validatedPieces)) {
				return confirm(backend, thin, pieces);
			}
		}
		if (!composed.isValid() && "true".equalsIgnoreCase(System.getProperty(SHARED_VERIFY_PROPERTY))) {
			ValidityReport whole = confirm(backend, thin, pieces);
			if (whole.isValid() || !OwlControl.focuses(whole).equals(OwlControl.focuses(composed))) {
				throw new IllegalStateException("the errors of the pieces are not those of the whole graph: whole " + (whole.isValid() ? "valid" : OwlControl.focuses(whole)) + ", pieces " + OwlControl.focuses(composed));
			}
		}
		return composed;
	}

	/**
	 * The certificate of the merge of the groups by the witnesses: the pieces that were validated, each as it was validated (with the module of schema it
	 * has), are analysed again as the validation closes them, and if two are tied, or a closure cannot be read, the verdict of the pieces is not taken and the whole graph is validated.
	 */
	private static boolean certified(Certificate certificate, List<Set<Triple>> pieces) {
		try {
			return certificate.merge().certify(pieces, certificate.facets());
		} catch (WitnessMerge.Unmergeable e) {
			return false;
		}
	}

	/**
	 * The certificate with unite-and-redo (fifth part): while two pieces are tied, they are put together (the data and the terms of both, the module of the schema of the terms), the new piece is validated, and
	 * the certificate is made again; the individuals that tied pieces are remembered for the cuts that follow. It ends because every round that finds a tie makes the pieces fewer. The lists are changed.
	 *
	 * @param allowInvalid whether a piece that was joined may be not valid (the pieces that were not valid are then decided by the caller); else the whole graph is validated
	 * @return the reports of the pieces at the end, or null if a closure cannot be read or a piece that was joined is not valid and that is not allowed (the whole graph is validated then)
	 */
	private List<ValidityReport> certifyAndJoin(Reasoner backend, Slicing.Grouped grouped, Schema schema, boolean module, Certificate certificate, List<Set<Triple>> contents, List<Set<Triple>> data, List<Set<Node>> terms,
		List<ValidityReport> reports, boolean allowInvalid) {
		while (true) {
			WitnessMerge.Ties ties;
			try {
				ties = certificate.merge().certifyTies(contents, certificate.facets());
			} catch (WitnessMerge.Unmergeable e) {
				return null;
			}
			if (ties.none()) {
				return reports;
			}
			WitnessMerge.Counters.UNMERGE_ROUNDS.increment();
			WitnessMerge.learn(backend, grouped.schema(), ties.clusters());
			int[] component = WitnessMerge.components(contents.size(), ties.pairs());
			int count = 0;
			for (int c : component) {
				count = Math.max(count, c + 1);
			}
			List<Set<Triple>> newContents = new ArrayList<>();
			List<Set<Triple>> newData = new ArrayList<>();
			List<Set<Node>> newTerms = new ArrayList<>();
			List<ValidityReport> newReports = new ArrayList<>();
			for (int c = 0; c < count; c++) {
				List<Integer> members = new ArrayList<>();
				for (int i = 0; i < component.length; i++) {
					if (component[i] == c) {
						members.add(i);
					}
				}
				if (members.size() == 1) {
					int i = members.get(0);
					newContents.add(contents.get(i));
					newData.add(data.get(i));
					newTerms.add(terms.get(i));
					newReports.add(reports.get(i));
					continue;
				}
				Set<Triple> joinedData = new LinkedHashSet<>();
				Set<Node> joinedTerms = new HashSet<>();
				for (int i : members) {
					joinedData.addAll(data.get(i));
					joinedTerms.addAll(terms.get(i));
				}
				Collection<Triple> schemaOfPiece = module ? schema.module(joinedTerms) : grouped.schema();
				Set<Triple> content = new LinkedHashSet<>(joinedData);
				content.addAll(schemaOfPiece);
				ValidityReport report = validated(backend, content, EvaluationStats.Validation.PIECE, certificate);
				WitnessMerge.Counters.UNMERGED_PIECES.add(members.size());
				WitnessMerge.Counters.REDONE_PIECES.increment();
				if (!report.isValid() && !allowInvalid) {
					return null;
				}
				newContents.add(content);
				newData.add(joinedData);
				newTerms.add(joinedTerms);
				newReports.add(report);
			}
			contents.clear();
			contents.addAll(newContents);
			data.clear();
			data.addAll(newData);
			terms.clear();
			terms.addAll(newTerms);
			reports.clear();
			reports.addAll(newReports);
		}
	}

	/** What the validation of the pieces gives to the certificate: the merge that has read the schema, and the facets of the pieces that this validation closed, taken from the inference model that validated each. */
	private record Certificate(WitnessMerge merge, java.util.concurrent.ConcurrentMap<Set<Triple>, WitnessMerge.Facets> facets) {
		static Certificate of(Reasoner backend, List<Triple> schema) {
			return new Certificate(WitnessMerge.prepared(backend, schema), new java.util.concurrent.ConcurrentHashMap<>());
		}
	}

	/** A piece validated from scratch, once for its exact statements when the memory is on (the key is never changed after: the callers do not write a set they have given). */
	private ValidityReport validated(Reasoner backend, Set<Triple> content, EvaluationStats.Validation kind) {
		return validated(backend, content, kind, null);
	}

	private ValidityReport validated(Reasoner backend, Set<Triple> content, EvaluationStats.Validation kind, Certificate certificate) {
		if (!memoryOn() || remembered.get() >= MEMORY_LIMIT) {
			return validateFresh(backend, content, kind, certificate);
		}
		boolean[] mine = { false };
		ValidityReport report = pieces.get(content, () -> {
			mine[0] = true;
			remembered.incrementAndGet();
			return validateFresh(backend, content, kind, certificate);
		});
		if (!mine[0]) {
			EvaluationStats.current().memoryHit();
		}
		return report;
	}

	private static ValidityReport validateFresh(Reasoner backend, Set<Triple> content, EvaluationStats.Validation kind, Certificate certificate) {
		Graph graph = GraphFactory.createDefaultGraph();
		content.forEach(graph::add);
		long started = EvaluationStats.start();
		org.apache.jena.rdf.model.InfModel model = ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(graph));
		ValidityReport report = model.validate();
		EvaluationStats.current().validation(kind, started);
		if (certificate != null) {
			// what this validation derived, read from the model that made it: the certificate of the merge of the groups by the witnesses
			WitnessMerge.Facets facets = certificate.merge().facetsOfValidated(content, model);
			if (facets != null) {
				certificate.facets().put(content, facets);
			}
		}
		return report;
	}

	/**
	 * What the backend says of the whole graph, when a piece is not valid: the report is then Jena's own, exactly. A piece can say a violation that the whole does not have: the rules of
	 * validation of the backends that make prototypes read {@code noValue(?T rb:prototype ?X)}, true for a node that is not known to be a class, and a piece knows less of what is a class
	 * than the whole. The guard is the only one that is not monotone and it only takes violations away as more is known, so a piece that is valid is valid in the whole (the other
	 * rules are local to a group), and one that is not valid is looked at again in the whole: the lemma of {@code docs/paper/progetto-slicing-completo.md} §5.2.
	 */
	private ValidityReport confirm(Reasoner backend, Graph thin, int pieces) {
		java.util.function.Consumer<String> watching = observer;
		if (watching != null) {
			watching.accept("a piece is not valid after " + pieces + " pieces: the whole graph is validated");
		}
		long started = EvaluationStats.start();
		ValidityReport whole = ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(thin)).validate();
		EvaluationStats.current().validation(EvaluationStats.Validation.CONFIRM, started);
		gate.sampleWhole(thin.size(), System.nanoTime() - started);
		return whole;
	}

	private static ValidityReport decline(String why) {
		java.util.function.Consumer<String> watching = declined;
		if (watching != null) {
			watching.accept(why);
		}
		return null;
	}

	/** The statements of a group and of the bridges that are copied into it ({@link Slicing.Grouped#copies}). */
	private static List<Triple> withCopies(Slicing.Grouped grouped, int i) {
		List<Integer> copies = grouped.copiesOf(i);
		if (copies.isEmpty()) {
			return grouped.groups().get(i);
		}
		List<Triple> all = new ArrayList<>(grouped.groups().get(i));
		copies.forEach(c -> all.addAll(grouped.groups().get(c)));
		return all;
	}

	/** Whether a group is what a valid part validated already: all its statements are in one part that is valid by itself, and its module is the schema that part has. */
	private static boolean leftOut(List<Triple> group, List<Graph> parts, List<Set<Triple>> schemaOf, List<Boolean> valid, Schema schema, boolean module, Predicate<Node> universal) {
		if (!module) {
			return false;
		}
		for (int p = 0; p < parts.size(); p++) {
			if (!valid.get(p)) {
				continue;
			}
			Graph part = parts.get(p);
			boolean inside = true;
			for (Triple t : group) {
				if (!part.contains(t)) {
					inside = false;
					break;
				}
			}
			if (inside) {
				Set<Node> terms = new HashSet<>();
				group.forEach(t -> addTerms(t, terms, universal));
				if (schemaOf.get(p).containsAll(schema.module(terms))) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * The report of the schema that a union has more than a part that is valid by itself, in the module of what is more: a violation among statements of the schema alone has one that the
	 * part does not have. Null when a valid part has all the schema, since the part said it was valid.
	 */
	private ValidityReport schemaAdded(Reasoner backend, Schema schema, Predicate<Node> universal, List<Set<Triple>> schemaOf, List<Boolean> valid) {
		Set<Triple> best = null;
		for (int p = 0; p < schemaOf.size(); p++) {
			if (valid.get(p)) {
				Set<Triple> more = new LinkedHashSet<>(schema.all());
				more.removeAll(schemaOf.get(p));
				if (best == null || more.size() < best.size()) {
					best = more;
				}
			}
		}
		if (best == null) {
			// no part is known to be valid: the whole schema is validated
			return schemaAlone(backend, schema.all());
		}
		if (best.isEmpty()) {
			return null;
		}
		Set<Node> terms = new HashSet<>();
		best.forEach(t -> addTerms(t, terms, universal));
		Set<Triple> statements = new LinkedHashSet<>(best);
		statements.addAll(schema.module(terms));
		return schemaAlone(backend, statements);
	}

	private ValidityReport schemaAlone(Reasoner backend, Collection<Triple> statements) {
		return schemas.get(new HashSet<>(statements), () -> {
			Graph graph = GraphFactory.createDefaultGraph();
			statements.forEach(graph::add);
			long started = EvaluationStats.start();
			ValidityReport known = ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(graph)).validate();
			EvaluationStats.current().validation(EvaluationStats.Validation.SCHEMA, started);
			return known;
		});
	}

	/** The most data statements of a piece: {@value #PIECE}, or {@value Slicing#MAX_SLICE_PROPERTY} when it is set (the tests ask for one group a piece). */
	private static int pieceLimit() {
		return Math.max(Integer.getInteger(Slicing.MAX_SLICE_PROPERTY, 0), 0) > 0 ? Integer.getInteger(Slicing.MAX_SLICE_PROPERTY, PIECE) : PIECE;
	}

	/** The groups put in pieces of at most {@link #pieceLimit} data statements, the first that fits, a group over the limit alone. */
	private static List<List<Integer>> pack(List<Integer> indices, List<List<Triple>> groups) {
		int limit = pieceLimit();
		List<List<Integer>> pieces = new ArrayList<>();
		List<Integer> sizes = new ArrayList<>();
		for (int index : indices) {
			int size = groups.get(index).size();
			int at = -1;
			for (int i = 0; i < pieces.size() && at < 0; i++) {
				if (sizes.get(i) + size <= limit) {
					at = i;
				}
			}
			if (at < 0) {
				pieces.add(new ArrayList<>());
				sizes.add(0);
				at = pieces.size() - 1;
			}
			pieces.get(at).add(index);
			sizes.set(at, sizes.get(at) + size);
		}
		return pieces;
	}

	/**
	 * The nodes that tie nothing: the constants of the rules of the backend (the language the rules are written in: {@code rdf:type}, {@code owl:FunctionalProperty},
	 * {@code owl:Thing}, {@code rdfs:subClassOf}, ...) and the datatypes of XSD. A rule reads a statement of the schema through a variable that a statement of the data binds, never through one of
	 * its own constants, so a statement of the schema is reached from a piece by the nodes it has that are not constants of the rules; §5.2 of {@code docs/paper/progetto-slicing-completo.md}
	 * gives the argument. What the schema says of a constant (a constraint on {@code rdf:Property}, a property of {@code rdf:type}) is not read this way: {@link Slicing#vocabularyHole}
	 * refuses the cut.
	 */
	private static Predicate<Node> universalOf(Reasoner backend) {
		Predicate<Node> mutant = vocabulary;
		if (mutant != null) {
			return mutant;
		}
		Set<Node> constants = SliceRules.topLevelConstants(backend);
		// owl:Property is in no rule of the backends, so it is not among the constants; but it is a class that the schema gives to the property of every restriction, and a statement that types a
		// property with it must not tie every other property that has it into one module ({@link Slicing#vocabularyHole} refuses the backend that has a rule that reads it)
		return node -> node.isURI() && (constants.contains(node) || node.getURI().startsWith(DecUtils.XSD_NS) || SliceSchema.owlPropertyServed && node.getURI().equals(SliceSchema.OWL_PROPERTY));
	}

	/** The nodes of a statement that tie it to the schema: all of its nodes (the predicate too) but the literals and the universal ones. */
	private static void addTerms(Triple t, Set<Node> into, Predicate<Node> universal) {
		for (Node node : new Node[] { t.getSubject(), t.getPredicate(), t.getObject() }) {
			if (!node.isLiteral() && !universal.test(node)) {
				into.add(node);
			}
		}
	}

	/** The statements of the schema of a graph, and what of it a set of terms reaches. */
	/** What a test may set to true to see that the closure of the modules under reachability is needed: the module of a piece is only the statements that name its terms (false in production). */
	static volatile boolean withoutReachability;

	private static final class Schema {
		private final List<Triple> all;
		private final Map<Node, List<Triple>> byTerm = new HashMap<>();
		private final Predicate<Node> universal;

		Schema(List<Triple> all, Predicate<Node> universal) {
			this.all = all;
			this.universal = universal;
			for (Triple t : all) {
				nodesOf(t).forEach(node -> byTerm.computeIfAbsent(node, k -> new ArrayList<>()).add(t));
			}
		}

		/** The nodes through which a statement of the schema is reached or reaches: its subject and its object, but the literals and the universal nodes; its predicate is the language of the schema. */
		private Set<Node> nodesOf(Triple t) {
			Set<Node> nodes = new HashSet<>();
			for (Node node : new Node[] { t.getSubject(), t.getObject() }) {
				if (!node.isLiteral() && !universal.test(node)) {
					nodes.add(node);
				}
			}
			return nodes;
		}

		List<Triple> all() {
			return all;
		}

		/**
		 * The module of a set of nodes: the statements of the schema reachable from them through the nodes of the statements, to the end (reachability in the graph of the schema, as the modules
		 * of the locality of Cuenca Grau, Horrocks, Kazakov and Sattler 2008 are closed under the terms they share, with the argument for the rules of Jena and not for the semantics of OWL DL).
		 */
		Set<Triple> module(Set<Node> seed) {
			if (withoutReachability) {
				// a mutant of the tests: only the statements that name a term, no reachability from the statements to the others
				Set<Triple> direct = new LinkedHashSet<>();
				seed.forEach(node -> direct.addAll(byTerm.getOrDefault(node, List.of())));
				return direct;
			}
			Set<Triple> found = new LinkedHashSet<>();
			Set<Node> seen = new HashSet<>(seed);
			Deque<Node> work = new ArrayDeque<>(seed);
			while (!work.isEmpty()) {
				for (Triple t : byTerm.getOrDefault(work.pop(), List.of())) {
					if (found.add(t)) {
						for (Node node : nodesOf(t)) {
							if (seen.add(node)) {
								work.push(node);
							}
						}
					}
				}
			}
			return found;
		}
	}

	/** The report of a graph validated in pieces: valid when every piece is, with the reports of all. */
	private static final class Composite implements ValidityReport {
		private final List<ValidityReport> reports;

		Composite(List<ValidityReport> reports) {
			this.reports = reports;
		}

		@Override
		public boolean isValid() {
			return reports.stream().allMatch(ValidityReport::isValid);
		}

		@Override
		public boolean isClean() {
			return reports.stream().allMatch(ValidityReport::isClean);
		}

		@Override
		public Iterator<Report> getReports() {
			List<Report> all = new ArrayList<>();
			for (ValidityReport report : reports) {
				report.getReports().forEachRemaining(all::add);
			}
			return all.iterator();
		}
	}
}
