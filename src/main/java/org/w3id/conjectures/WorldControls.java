/*
 * SPDX-License-Identifier: MIT
 * WorldControls.java - the controls between worlds: dec:closedFor, dec:checkInconsistencies and the SHACL validation of the pairs.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.RDF_TYPE;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ValidityReport;
import org.apache.jena.shacl.validation.ReportEntry;

/**
 * Compares worlds and writes the qualifications {@code dec:disagreesWith}, {@code dec:delusionalWorld} and {@code dec:inconsistentWorld}
 * into the derived statements of the answer, and the diagnoses of the controls into the report {@code dec:validationReport}
 * ({@link ValidationReport}). A world is named in the output with the forms it was cited with ({@link DecWorld#origins()})
 * and, when it is inside another world, with the name it has in the answers ({@link Counterparts#namesOf}: its counterpart, or its graph when it has none), never with its internal id.
 * The qualifications of a world inside another one are written in the graph of that one ({@link NestedQualifications}); the default graph holds those about the reality.
 *
 * <p><b>Disagreement</b> is always between two worlds: they disagree when the world that is their union violates what each
 * of them, by itself, does not: a shape of SHACL ({@link ShaclRun}), a clash of OWL ({@link OwlControl}), a {@code dec:closedFor} predicate
 * ({@link ClosedForControl}). A world that is inconsistent by itself is not, for that, in disagreement with the others. When one of the two is the
 * context (the reality, or the container of a world inside another one) the other disagrees with it and is delusional; the
 * context is never delusional. Two worlds that both give to the context (two epistemic ones) are not in disagreement: their union is
 * already in the context, which is inconsistent. Shared worlds are not compared for the disagreement (the shared are in the reality); two of them that clash make the context inconsistent, as it holds both. For OWL a pair is not asked of the backend when no rule
 * can join what only one has with what only the other has ({@link PairCut}): with each valid by itself the union is then valid, and no answer changes. Verbatim worlds
 * assert nothing and take no part in any control, unless the control of that very world was asked for (D2); a verbatim world that disagrees
 * with the context is not delusional, as no verbatim world is.
 *
 * <p><b>The principle of one level</b>: worlds are compared level by level, the siblings of a context with each other
 * and each with the context. The root level is the reality's context: the reality, the default graph when it is not
 * epistemic, and the worlds cited in the reality. Below it, every world that contains other worlds is the context of a level
 * of its own: its children are compared with each other and with it, and the qualification is in its graph, about the name each child has there.
 * Two worlds, one of which receives the content of the other, are not compared by {@code dec:closedFor}, but for the one pair of a context and a world that receives it (a conjectural one): a world that
 * receives the context is judged on what it says of its own, without what it receives (the user, 2026-12-15: "la congettura deve diventare delusional dopo che si scopre che le teste non sono di
 * modigliani"), so it is delusional and disagrees with the context when its own content contradicts it, and two siblings disagree only when their own contents do.
 *
 * <p><b>A conjectural world is judged on what it says of its own</b>, by the three controls. {@code dec:closedFor}: its values for the closed predicates are those it holds of its own
 * ({@link OwlControl#selfControlled}), compared with the closure of the context and with those of the siblings. SHACL: it is inconsistent by itself only if its own content violates the forms it has
 * or receives, and it is delusional if its content, with the context, violates what the context alone does not ({@link ShaclRun}). OWL: it is delusional if the union with the context is invalid; two siblings
 * are compared on the union of their closures when each is valid with the context, else, if one of them contradicts the context, on what each holds of its own with the schema of the context
 * ({@link #ownUnionAsked}), so that two worlds that say the same thing against the context do not disagree with each other. A world that does not receive its context is judged on its closure, as ever.
 *
 * <p><b>What is asked for.</b> {@code [] dec:checkInconsistencies true} asks for every world, nested ones included, with a cost of n squared:
 * every pair of every level, and every world by itself. {@code :W dec:checkInconsistencies true}
 * asks for the world W only, with a cost of n: W by itself, and W against its siblings and its container (for a world cited in the reality, the
 * other worlds cited there and the reality); the requests for several worlds add up, and the global one covers all. The way to ask for a single world is
 * <b>provisional</b>: a more elegant one will replace it. Without a request, the shapes of SHACL, if any, are still those of the
 * reality: each world of the root level is validated with the reality, and by itself, as it has always been.
 *
 * <p><b>{@code dec:closedFor} is a kind of control, not a switch</b> (decision of the user, 2026-12-11, which corrects the reading of 2026-11-28): a
 * {@code dec:closedFor} declaration asks, for every pair of every level and for every world by itself, only for the comparison of the values of the closed
 * predicates ({@link ClosedForControl}), on the closures the backend has inferred. It does not ask for the OWL control: no union and no validation of the backend
 * is made, unless {@code dec:checkInconsistencies} asks for it too, and then both run, as before. The report exists with a closedFor declaration.
 *
 * <p><b>Inconsistency</b> of a world by itself ({@code :g a dec:inconsistentWorld}): its OWL content is not valid for the backend, or a shape it
 * has or receives is violated by its content, the reality's too (a missing value is incompleteness: it stays in the report). It carries up: an
 * inconsistent world that gives to its context (an epistemic or shared one) makes the context inconsistent, up to the reality as long as the
 * chain is epistemic (A5, C2). The worlds declared delusional ({@link DeclaredDelusions}) add the context they contradict.
 *
 * <p>Every diagnosis goes also into the report, as a {@code sh:ValidationResult} of severity {@code sh:Violation}
 * ({@link ValidationReport.Diagnosis}): for a disagreement with the reality or the container, about the world that disagrees; for two
 * worlds that disagree, in both directions, as the qualifications are; for two epistemic worlds, about the reality compared with each. The report
 * exists when the SHACL validation has something to validate, when a control is asked for, or when it has a diagnosis.
 *
 * <p><b>Levels and pairs that are the same are made once</b> ({@link SharedLevels}): the comparison of a pair is a function of the kind of its two worlds and of how they give to each other and to the
 * container, so the pairs of a kind are compared once and the others take the result, and a level with the key of one compared before writes again only the pairs that wrote something.
 *
 * <p>State: the declarations, the worlds of the root level, the output graph, the report and the controls of the three kinds; one instance per
 * evaluation, called by {@link Evaluation}.
 */
final class WorldControls {
	private static final Node DISAGREES_WITH = NodeFactory.createURI(DecUtils.disagreesWith);
	private static final Node DELUSIONAL = NodeFactory.createURI(DecUtils.delusionalWorld);
	/** Qualification of a world whose own content is incoherent (decision of 2026-11-26, "forme SHACL e frammenti OWL dentro i mondi"). */
	private static final Node INCONSISTENT = NodeFactory.createURI(DecUtils.inconsistentWorld);

	/** The worlds that are compared with each other: the members of one level. The container is the world they are the children of, none at the root level. */
	private record Level(DecWorld container, List<DecWorld> members) {
	}

	private final Declarations declarations;
	private final DecWorld reality;
	private final DecWorld root;
	private final List<DecWorld> compared = new ArrayList<>();
	private final Graph out;
	private final ShaclRun shacl;
	/** The validation on the whole closures that the mode verify of the world index compares the cut one with ({@link #shaclPair}). */
	private ShaclRun wholeRun;
	/** The SHACL validation of the dataset (its global shapes are read by {@link WorldIndex}), or null when SHACL is off. */
	private final Validation validationOf;
	private final WorldFragments fragments;
	private final Deadline deadline;
	private final Consumer<DecWorld> ensure;
	private final ValidationReport report = new ValidationReport();
	private final OwlControl owl;
	private final ClosedForControl closedFor;
	/** The verdicts of the cut and of the closed values that depend on the content of the two worlds alone, made once ({@link PairMemo}). */
	private final PairMemo memo = new PairMemo();
	/** The levels of the subtrees that are the same, compared once ({@link SharedLevels}). */
	private final SharedLevels levelMemory = new SharedLevels();
	/** The ids of the kinds of the worlds of a level ({@link #shapeOf}), given as they are found. */
	private final Map<List<Object>, Integer> kindIds = new HashMap<>();
	/** The ids of the worlds of a level with everything that gives to them, for the key of the whole level. */
	private final Map<List<Object>, Integer> wholeIds = new HashMap<>();
	/** The ids of the signatures of the cut of the levels ({@link PairMemo.Signature}). */
	private final Map<PairMemo.Signature, Integer> signatureIds = new HashMap<>();
	/** What the pairs of each kind wrote ({@link PairClass}), found when the first pair of the kind was compared. */
	private final Map<PairClass, Integer> pairKinds = new HashMap<>();
	/** What the controls have written, counted by every diagnosis, settlement and inconsistency: the pairs that write nothing are the ones the shared levels do not write again. */
	private int written;
	private final Map<DecWorld, List<SharedClash>> sharedClashes = new HashMap<>();
	/** What each world holds of its own, for the comparison of closed values ({@link #ownContent}). */
	private final Map<DecWorld, Graph> ownContents = new IdentityHashMap<>();
	/** Whether each context contradicts its own context by what it holds of its own ({@link #contradictsItsContext}). */
	private final Map<DecWorld, Boolean> contradicting = new IdentityHashMap<>();
	/** The containers of each occurrence that several containers share ({@link #containersOf}), read when first needed. */
	private Map<DecWorld, Set<DecWorld>> containersOfShared;
	/** The analysis of each level for the comparisons that need not be made, made when the level first needs it ({@link PairCut}). */
	private final Map<Level, PairCut> cuts = new IdentityHashMap<>();
	/** {@code [] dec:checkInconsistencies true}: the OWL control, with SHACL beyond the root level, of every world. */
	private final boolean everyWorld;
	/** A {@code dec:closedFor} declaration: the comparison of the values of the closed predicates, in every pair and world, with no validation of the backend. */
	private final boolean closedForOn;
	private final Set<Node> askedWorlds;
	/** The names the answers give a world that a request can use for it besides its own ({@link Counterparts#askableNames}). */
	private final Function<DecWorld, Set<Node>> answerNames;
	/** The names the answers give a world, in the qualifications and in the report ({@link Counterparts#namesOf}). */
	private final Function<DecWorld, Collection<Node>> namesOf;
	/** Where the qualifications of the worlds inside other worlds go, for the graph of the world that contains them. */
	private final NestedQualifications nested;
	/** Whether the inference of the data can add statements that nobody wrote ({@link Discovery#mayDerive}), which the declared delusions read ({@link DeclaredDelusions}). */
	private final boolean mayDerive;
	private Graph validationReport;
	/** The pairs of the root level that the world index lists ({@link WorldIndex}), while that level is compared; else null. */
	private WorldIndex.Plan indexPlan;
	/** Whether the evaluation is over: the controls of a level that was built afterwards are made with no time cap, as the request that built it is not the one that evaluated. */
	private volatile boolean late;
	/** How deep the calls to {@link #namesOf} are on this thread: the levels that are built inside one have their controls kept for when they are read ({@link #controlsOfBuiltLevel}). */
	private final ThreadLocal<int[]> namesDepth = ThreadLocal.withInitial(() -> new int[1]);
	/** The worlds whose control by itself was made ({@link #aloneOf}), those of the levels that were built afterwards too. */
	private final Set<DecWorld> aloned = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
	/** The worlds of the root level, to ask whether a world is one of them in constant time. */
	private final Set<DecWorld> comparedSet = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
	/** The results of SHACL that the pairs added to the report, counted with {@link #written} for what a pair writes (the check of the index). */
	private long shaclEntries;

	/**
	 * Creates the controls of one evaluation; they run when {@link #run()} is called.
	 *
	 * @param declarations the global declarations (closedFor, checkInconsistencies, delusional predicates)
	 * @param backend the domain backend, for the consistency check
	 * @param reality the evaluated dec:reality (the default graph when it is epistemic, else the union of the epistemic worlds)
	 * @param root the default graph: compared too when it is not the reality, and its children are the other worlds compared
	 * @param out where the qualifications are written
	 * @param validation the SHACL validation, or null when SHACL is off altogether (neither the shapes file nor the shapes written in the worlds apply)
	 * @param fragments the OWL and SHACL fragments the worlds hold or receive
	 * @param deadline the time cap of the request, checked at every comparison and validation
	 * @param ensure computes a world that the permeation did not compute at once, as the worlds inside other worlds ({@link Permeation#ensure})
	 * @param answerNames the names the answers give a world, which a request for the control of a world can use ({@link Counterparts#askableNames})
	 * @param namesOf the names the answers give a world, for the qualifications and the report ({@link Counterparts#namesOf})
	 * @param nested receives the qualifications of the worlds inside other worlds
	 * @param mayDerive whether the inference of the data can add statements that nobody wrote ({@link Discovery#mayDerive})
	 */
	WorldControls(Declarations declarations, Reasoner backend, DecWorld reality, DecWorld root, Graph out, Validation validation, WorldFragments fragments,
			Deadline deadline, Consumer<DecWorld> ensure, Function<DecWorld, Set<Node>> answerNames, Function<DecWorld, Collection<Node>> namesOf, NestedQualifications nested,
			boolean mayDerive) {
		this.mayDerive = mayDerive;
		this.answerNames = answerNames;
		// the names of a counterpart are read from an index that, the first time it is asked, makes every level that was not made: the controls of those levels are kept until what they write is read ({@link NestedQualifications#postpone})
		this.namesOf = world -> {
			int[] depth = namesDepth.get();
			depth[0]++;
			Collection<Node> names;
			try {
				names = namesOf.apply(world);
			} finally {
				depth[0]--;
			}
			return names;
		};
		this.nested = nested;
		this.deadline = deadline;
		this.fragments = fragments;
		this.declarations = declarations;
		this.reality = reality;
		this.root = root;
		this.out = out;
		this.ensure = ensure;
		this.owl = new OwlControl(backend, reality, declarations);
		this.closedFor = new ClosedForControl(declarations, reality);
		this.validationOf = validation;
		this.shacl = validation == null ? null : validation.start(reality, fragments, report, this::ownContent);
		// a closedFor declaration is global (D1) but it asks only for the comparison of values: the OWL control is asked by checkInconsistencies alone
		this.everyWorld = declarations.checkInconsistencies();
		this.closedForOn = declarations.hasClosedFor();
		this.askedWorlds = declarations.checkedWorlds();
		if (everyWorld || !askedWorlds.isEmpty()) {
			// the unions that differ only in the statements the backend does not read are one question to it
			List<Graph> declared = new ArrayList<>();
			root.descendants().forEach(world -> declared.add(world.declared()));
			this.owl.view(BackendView.of(BackendView.modeFromProperty(), declarations, root.declared(), declared));
		}
		compared.add(reality);
		if (root != reality) {
			// a default graph that is not epistemic is a world like any other of its type, controls included
			compared.add(root);
		}
		compared.addAll(root.children().values());
		comparedSet.addAll(compared);
	}

	private void timeCheck() {
		if (!late) {
			deadline.check();
		}
	}

	/** Runs the controls the declarations ask for, the validation of SHACL and the declared delusions. */
	void run() {
		boolean check = everyWorld || !askedWorlds.isEmpty();
		if (check || closedForOn) {
			levels().forEach(this::pairs);
			if (!deferredLevels.isEmpty()) {
				// the controls of the levels that are not built are made when they are, and the report waits for them ({@link LazyView#settling})
				nested.reportSettlesLevels();
			}
		} else if (shacl != null) {
			pairs(new Level(null, compared));
		}
		alone(check);
		new DeclaredDelusions(declarations, reality, root, out, nested, namesOf, report, ensure, this::inconsistent, deadline, mayDerive).run();
		IgnoredAxioms.report(root, root.children().values(), report);
		if (shacl != null) {
			shacl.finish();
		}
		if (shacl != null || check || closedForOn || !report.isEmpty()) {
			validationReport = nested.hasDeferred() && nested.settlesReport() ? LazyView.settling(nested, report::build) : report.build();
		}
		late = true;
	}

	/**
	 * The diagnostic report of the last {@link #run()}.
	 *
	 * @return the report graph (SHACL, OWL, closedFor and declared delusions), or null when no control asked for it, there is nothing to validate with and there is no diagnosis
	 */
	Graph validationReport() {
		return validationReport;
	}

	/** The levels to compare: the root level, then the level of every world below it that contains other worlds. */
	private List<Level> levels() {
		List<Level> levels = new ArrayList<>();
		levels.add(new Level(null, compared));
		root.children().values().forEach(world -> levelsBelow(world, levels));
		return levels;
	}

	/** The containers whose level is made: an occurrence that several containers cite ({@link SharedOccurrences}) has one level, whoever cites it. */
	private final Set<DecWorld> levelled = java.util.Collections.newSetFromMap(new IdentityHashMap<>());

	/** The containers whose level is not built: their controls are made when it is ({@link NestedQualifications#whenBuilt}), and the worlds of the level are not listed. */
	private final List<DecWorld> deferredLevels = new ArrayList<>();

	private void levelsBelow(DecWorld container, List<Level> levels) {
		if (container.lazyLevel() != null) {
			if (levelled.add(container)) {
				deferredLevels.add(container);
				nested.whenBuilt(container, () -> controlsOfBuiltLevel(container));
				List<DecWorld> donors = donorsMade(container);
				if (!donors.isEmpty()) {
					// the worlds that give to the container are made, and what the pairs of them write about the container itself ({@code dec:inconsistentWorld}, up to the reality) is in a graph that may
					// be read before the level is: those pairs are made now, and only those; the rest of the level is made when it is (after E09-T068)
					List<DecWorld> members = new ArrayList<>();
					members.add(container);
					members.addAll(donors);
					levels.add(new Level(container, members));
				}
			}
			return;
		}
		if (container.children().isEmpty() || !levelled.add(container)) {
			return;
		}
		List<DecWorld> members = new ArrayList<>();
		members.add(container);
		members.addAll(container.children().values());
		levels.add(new Level(container, members));
		container.children().values().forEach(world -> levelsBelow(world, levels));
	}

	/**
	 * The worlds of a container whose level is not built that give to it already made (an epistemic or a shared one, which the deferred part, made of doxastic, conjectural and verbatim worlds,
	 * never is). The pair of two of them, or of one with the container, or one of them inconsistent, writes about the container itself ({@code dec:inconsistentWorld}) in the graph of its context,
	 * which may have been read by the time the level is built.
	 */
	private static List<DecWorld> donorsMade(DecWorld container) {
		List<DecWorld> donors = null;
		for (DecWorld child : container.builtChildren().values()) {
			if (child.hasType("epistemic") || child.hasType("shared")) {
				if (donors == null) {
					donors = new ArrayList<>();
				}
				donors.add(child);
			}
		}
		return donors == null ? List.of() : donors;
	}

	/**
	 * The controls of the level of a container whose level was not built when the controls went through and has just been: its pairs, those of the levels below it that are built, and the control by
	 * itself of the worlds of them, as the controls of a tree made at once do ({@link NestedQualifications#whenBuilt}). They run on the thread that built the level, and with no time cap.
	 */
	private void controlsOfBuiltLevel(DecWorld container) {
		if (namesDepth.get()[0] > 0) {
			// a level that reading a name made (the index of the names makes all of them): its controls are made when what they write is read, not for every level
			nested.postpone(container, () -> {
				int before = written;
				controlsOfBuiltLevel(container);
				written = before;
			});
			return;
		}
		levelled.remove(container);
		List<Level> below = new ArrayList<>();
		levelsBelow(container, below);
		below.forEach(this::pairs);
		boolean check = everyWorld || !askedWorlds.isEmpty();
		for (DecWorld world : container.descendants()) {
			if (aloned.add(world)) {
				aloneOf(world, check);
			} else if (world.isInterned() && nested.isInconsistent(world)) {
				// an occurrence that several containers cite was controlled once, with the first of them, and carried its inconsistency up to the containers that were made then: the occurrences
				// of this level that hold it are made now, and are inconsistent as the tree made at once has them
				carryInconsistency(world);
			}
		}
	}

	/** The world that does for the others of a level what the reality does for the worlds cited in it: the reality, or the container. */
	private DecWorld contextOf(Level level) {
		return level.container() == null ? reality : level.container();
	}

	/** Whether the OWL control of this world, by itself, was asked for: every world, or a name of it. */
	private boolean asks(DecWorld world) {
		return everyWorld || askedByName(world);
	}

	/** Whether the control of this very world was asked for, with {@code :W dec:checkInconsistencies true}. */
	private boolean askedByName(DecWorld world) {
		return (!NestedQualifications.isNested(world) && world.origins().stream().anyMatch(askedWorlds::contains)) || answerNames.apply(world).stream().anyMatch(askedWorlds::contains);
	}

	/**
	 * Whether a world takes part in the comparisons: a verbatim world does not, unless its own control was asked for (D2), and a shared one
	 * does not, as its content is in the reality (B4).
	 */
	private boolean takesPart(DecWorld world) {
		return !world.hasType("shared") && (!isVerbatim(world) || askedByName(world));
	}

	/** A world that only has the type verbatim: it asserts nothing. */
	private static boolean isVerbatim(DecWorld world) {
		return world.types().size() == 1 && world.hasType("verbatim");
	}

	/**
	 * Whether the OWL control of a pair of the level was asked for: a world of the pair is asked, and it is not the container
	 * (the container is compared with its children as one of them, not with the siblings it has in its own level).
	 */
	private boolean covers(Level level, DecWorld a, DecWorld b) {
		return everyWorld || (asks(a) && a != level.container()) || (asks(b) && b != level.container());
	}

	/**
	 * Compares every unordered pair of a level, in a fixed order, for the controls that were asked for. Without a request the pairs of the
	 * root level that have the reality are still validated with SHACL.
	 */
	private void pairs(Level level) {
		boolean nested = level.container() != null;
		DecWorld context = contextOf(level);
		List<DecWorld> members = level.members();
		if (nested) {
			members.forEach(ensure);
		}
		Shape shape = nested && levelMemory.mode() != SharedLevels.Mode.OFF ? shapeOf(level, true) : null;
		PairMemo.Signature cutSignature = null;
		if (shape != null && shape.upToBlanks() && everyWorld && owl.mayCut()) {
			// C2: the kinds were made up to the names of the blank nodes of the worlds, which the cut reads by name when the signature of the level names one: then the kinds are exact
			cutSignature = cutOf(level).signature();
			if (!cutSignature.blanks().isEmpty()) {
				shape = shapeOf(level, false);
			}
		}
		if (shape != null && shape.upToBlanks()) {
			EvaluationStats.current().count(EvaluationStats.Counter.ISO_LEVELS, context.depth() + 1);
		}
		int[] known = shape == null ? null : levelMemory.find(shape.key());
		boolean verify = levelMemory.mode() == SharedLevels.Mode.VERIFY;
		int depth = context.depth() + 1;
		if (known != null && !verify) {
			// the level of a subtree that is the same as one compared before: the pairs that wrote something write it again, about these worlds; the others write nothing
			EvaluationStats.current().count(EvaluationStats.Counter.SUBTREES_REUSED, depth);
			for (int k = 0; k < known.length; k += 3) {
				timeCheck();
				replay(level, known[k], known[k + 1], known[k + 2]);
			}
			return;
		}
		if (shape == null) {
			if ((!nested || WorldIndex.nestedOn()) && indexed(level)) {
				return;
			}
			if (owl.parallelUnions() && (everyWorld || !askedWorlds.isEmpty())) {
				uniteAhead(level, null);
			}
			for (int i = 0; i < members.size(); i++) {
				for (int j = i + 1; j < members.size(); j++) {
					timeCheck();
					comparePair(level, i, j);
				}
			}
			return;
		}
		EvaluationStats stats = EvaluationStats.current();
		stats.count(known == null ? EvaluationStats.Counter.SUBTREES_COMPUTED : EvaluationStats.Counter.SUBTREES_REUSED, depth);
		// the cut and the validity of the container are only asked when the OWL control is (checkInconsistencies): with closedFor alone no validation is made, and none is made here
		int signature = everyWorld && owl.mayCut() ? signatureId(cutSignature != null ? cutSignature : cutOf(level).signature()) : -1;
		int n = members.size();
		if (owl.parallelUnions() && (everyWorld || !askedWorlds.isEmpty())) {
			// the unions that the pairs of kinds not seen yet will ask, one pair for each kind
			Set<PairClass> seen = new HashSet<>();
			List<int[]> pending = new ArrayList<>();
			for (int i = 0; i < n; i++) {
				for (int j = i + 1; j < n; j++) {
					PairClass kind = kindOf(shape, signature, i, j);
					if (!pairKinds.containsKey(kind) && seen.add(kind)) {
						pending.add(new int[] { i, j });
					}
				}
			}
			uniteAhead(level, pending);
		}
		List<Integer> wrote = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			for (int j = i + 1; j < n; j++) {
				timeCheck();
				PairClass kind = kindOf(shape, signature, i, j);
				Integer settled = pairKinds.get(kind);
				int kinds;
				if (settled == null) {
					kinds = comparePair(level, i, j);
					pairKinds.put(kind, kinds);
				} else {
					stats.count(EvaluationStats.Counter.PAIRS_SHARED, depth);
					if (verify) {
						kinds = comparePair(level, i, j);
						if (kinds != settled) {
							throw new IllegalStateException("the kind of a pair does not hold: pair " + i + "," + j + " of a level wrote " + kinds + " and the first of its kind " + settled);
						}
					} else {
						kinds = settled;
						replay(level, i, j, kinds);
					}
				}
				if (kinds != 0) {
					wrote.add(i);
					wrote.add(j);
					wrote.add(kinds);
				}
			}
		}
		int[] now = wrote.stream().mapToInt(Integer::intValue).toArray();
		if (known == null) {
			levelMemory.keep(shape.key(), now);
		} else if (!java.util.Arrays.equals(known, now)) {
			throw new IllegalStateException("the key of a level does not hold: a level with the same key wrote " + java.util.Arrays.toString(now) + " and the first wrote " + java.util.Arrays.toString(known));
		}
	}

	/**
	 * Compares the pairs of the root level that the world index lists ({@link WorldIndex}), in the order of the cycle of today; the others write nothing. With {@code verify} every pair is made as
	 * today and one that is not listed must write nothing.
	 *
	 * @return false when the level is not indexed (few worlds, the switch off, or a control for which the pairs cannot be left out): it is compared as always
	 */
	private boolean indexed(Level level) {
		WorldIndex.Mode mode = WorldIndex.mode();
		List<DecWorld> members = level.members();
		if (mode == WorldIndex.Mode.OFF || members.size() < WorldIndex.minimum(level.container() != null)) {
			return false;
		}
		long started = System.nanoTime();
		DecWorld context = contextOf(level);
		WorldIndex.Plan plan = WorldIndex.build(new WorldIndex.Inputs(members, context, this::takesPart, closedForOn ? w -> closedForContent(w, context) : null, this::ownContent, declarations,
			everyWorld, !everyWorld && !askedWorlds.isEmpty(), owl, fragments, validationOf, shacl != null, level.container() != null));
		if (plan == null) {
			return false;
		}
		EvaluationStats stats = EvaluationStats.current();
		boolean below = level.container() != null;
		stats.addCounter(below ? EvaluationStats.Counter.INDEX_NESTED_POSSIBLE : EvaluationStats.Counter.INDEX_POSSIBLE, plan.possible());
		stats.addCounter(below ? EvaluationStats.Counter.INDEX_NESTED_CANDIDATES : EvaluationStats.Counter.INDEX_CANDIDATES, plan.size());
		if (shacl != null) {
			shacl.slice(plan.slicing());
		}
		indexPlan = plan;
		try {
			if (plan.owlIndexed() && owl.parallelUnions() && everyWorld) {
				List<int[]> pending = new ArrayList<>();
				for (int k = 0; k < plan.size(); k++) {
					if (!plan.cleanPair(members.get(plan.first(k)), members.get(plan.second(k)))) {
						pending.add(new int[] { plan.first(k), plan.second(k) });
					}
				}
				if (!pending.isEmpty()) {
					uniteAhead(level, pending);
				}
			}
			if (mode == WorldIndex.Mode.VERIFY) {
				int n = members.size();
				for (int i = 0; i < n; i++) {
					for (int j = i + 1; j < n; j++) {
						timeCheck();
						if (plan.listed(i, j)) {
							comparePair(level, i, j);
						} else {
							verifyNothing(level, plan, i, j);
						}
					}
				}
			} else {
				for (int k = 0; k < plan.size(); k++) {
					timeCheck();
					comparePair(level, plan.first(k), plan.second(k));
				}
			}
		} finally {
			indexPlan = null;
			stats.addCounter(EvaluationStats.Counter.INDEX_MICROS, (System.nanoTime() - started) / 1000);
		}
		return true;
	}

	/** The check of {@code verify}: a pair that the index does not list is made as it is made without the index, and must write nothing. */
	private void verifyNothing(Level level, WorldIndex.Plan plan, int i, int j) {
		long before = written + shaclEntries;
		long writtenBefore = written;
		indexPlan = null;
		if (shacl != null) {
			shacl.slice(null);
		}
		try {
			comparePair(level, i, j);
		} finally {
			indexPlan = plan;
			if (shacl != null) {
				shacl.slice(plan.slicing());
			}
		}
		if (written + shaclEntries != before) {
			throw new IllegalStateException("the world index left out a pair that writes: positions " + i + "," + j + " of a level of " + level.members().size() + " worlds: " + level.members().get(i).origins() + " and "
				+ level.members().get(j).origins() + ", writes " + (written - writtenBefore) + ", results of SHACL " + (shaclEntries + written - before - (written - writtenBefore)));
		}
	}

	/** The controls of one pair of a level, as they always were; says what they wrote: {@link SharedLevels#SHARED_PAIR} for the check of two shared worlds, {@link SharedLevels#COMPARED} for the comparison. */
	private int comparePair(Level level, int i, int j) {
		DecWorld context = contextOf(level);
		boolean nested = level.container() != null;
		DecWorld a = level.members().get(i);
		DecWorld b = level.members().get(j);
		int before = written;
		int kinds = 0;
		if (a.hasType("shared") && b.hasType("shared") && a != context && b != context && closedForOn) {
			sharedPair(level, a, b);
			kinds |= written != before ? SharedLevels.SHARED_PAIR : 0;
		}
		if (!takesPart(a) || !takesPart(b)) {
			return kinds;
		}
		boolean asked = covers(level, a, b);
		boolean validated = shacl != null && (asked || (!nested && (a == context || b == context)));
		if (asked || closedForOn || validated) {
			int mid = written;
			compare(level, a, b, asked, validated);
			kinds |= written != mid ? SharedLevels.COMPARED : 0;
		}
		return kinds;
	}

	/** Writes again what a pair of a kind that wrote something writes, about the worlds of this level. */
	private void replay(Level level, int i, int j, int kinds) {
		DecWorld a = level.members().get(i);
		DecWorld b = level.members().get(j);
		if ((kinds & SharedLevels.SHARED_PAIR) != 0) {
			sharedPair(level, a, b);
		}
		if ((kinds & SharedLevels.COMPARED) != 0) {
			compare(level, a, b, covers(level, a, b), false);
		}
	}

	/**
	 * Everything a pair of a level is decided by besides the level as a whole: the kind of each of the two worlds ({@link #shapeOf}), whether each gives to the other, to the context, or
	 * receives from it, and the signature of the cut of the level ({@link PairMemo.Signature}). What the comparison of a pair writes is a function of these, so two pairs of the same
	 * kind, in any levels, write the same, each about its own worlds.
	 */
	private record PairClass(int first, int second, int context, int signature, int relations) {
	}

	/**
	 * The levels with a key and the kinds of their worlds, for {@link SharedLevels} and the pairs of the same kind.
	 *
	 * @param key what the whole level is a function of
	 * @param kinds the kind of each member for the pairs (the context by what the pair reads of it)
	 * @param donors for each member, the positions of the members that give to it
	 */
	private record Shape(List<Object> key, int[] kinds, java.util.BitSet[] donors, boolean[] receivesContext, boolean[] mayClash, DecWorld context, boolean upToBlanks) {
	}

	/**
	 * The kind of a pair. The container enters the decisions of a pair of two of its children only through whether its closure is valid, which is asked when one of them may clash and
	 * receives it, and through who gives to whom: its content is not part of the kind, so that the pairs of the same worlds are one kind in the containers that hold them.
	 */
	private PairClass kindOf(Shape shape, int signature, int i, int j) {
		java.util.BitSet[] donors = shape.donors();
		int relations = (donors[j].get(i) ? 1 : 0) | (donors[i].get(j) ? 2 : 0) | (donors[i].get(0) ? 4 : 0) | (donors[j].get(0) ? 8 : 0) | (donors[0].get(i) ? 16 : 0) | (donors[0].get(j) ? 32 : 0);
		int context = i == 0 ? -1 : (everyWorld && (shape.receivesContext()[i] || shape.receivesContext()[j]) && (shape.mayClash()[i] || shape.mayClash()[j])) ? (owl.validCore(shape.context()) ? 1 : 0) : -2;
		return new PairClass(shape.kinds()[i], shape.kinds()[j], context, signature, relations);
	}

	private int signatureId(PairMemo.Signature signature) {
		return signatureIds.computeIfAbsent(signature, s -> signatureIds.size());
	}

	/**
	 * What the comparisons of a level are a function of, for {@link SharedLevels}: whether the level can be shared at all (its worlds are the children of the container and keep no
	 * reification apart, and nothing is asked by name, and SHACL has nothing to say in a nested level), and then, for each member in order, its kind and who of the members gives to it. The kind
	 * of a member is the content of its closure, its types, the content of what it declares, whether the backend could find it invalid, whether it clashes with the shared worlds that reach
	 * it, and, for a world that is not the container, the content of what it declares and holds of the worlds that give to it and of the shared worlds that reach it. The comparisons read nothing
	 * else of a world: the cut and the comparison of the closed values are functions of the closures, of what the worlds and the worlds that give to them declare, and of which of the
	 * members are verbatim or shared; the validity of a world by itself is a function of what it declares and of the closures of the worlds that give to it; the union of two is a
	 * function of the two closures; the qualifications are about the worlds themselves and are written by the pairs that are replayed. The names are not read by any decision.
	 *
	 * @param level a level below a container
	 * @return the key and the kinds, or null when the level is compared as it is
	 */
	private Shape shapeOf(Level level, boolean allowUpToBlanks) {
		DecWorld context = level.container();
		List<DecWorld> members = level.members();
		if (shacl != null || !askedWorlds.isEmpty()) {
			return null;
		}
		Map<DecWorld, Integer> position = new IdentityHashMap<>();
		for (int i = 0; i < members.size(); i++) {
			DecWorld world = members.get(i);
			if (i > 0 && world.context() != context && !world.isInterned() || world.hasOpaqueReifications()) {
				return null;
			}
			position.put(world, i);
		}
		int n = members.size();
		int[] whole = new int[n];
		int[] kinds = new int[n];
		boolean[] receivesCtx = new boolean[n];
		boolean[] clashes = new boolean[n];
		java.util.BitSet[] among = new java.util.BitSet[n];
		// C2: the kinds are made from the ids of the contents of these graphs; up to the names of the blank nodes only if no blank node is in two of them (a node in two of them is a node that
		// the worlds share, which the pairs read as one), else exact. The decisions of a pair are functions of the contents and read no name, so for graphs that share no node they are the same up to the names.
		boolean upToBlanks = false;
		if (allowUpToBlanks && ContentKey.isoOn()) {
			List<Graph> used = new ArrayList<>();
			for (DecWorld world : members) {
				used.add(world.controlled());
				used.add(world.declared());
				for (DecWorld donor : world.donors()) {
					used.add(donor.controlled());
					used.add(donor.declared());
				}
				for (DecWorld donor : world.sharedDonors()) {
					used.add(donor.controlled());
					used.add(donor.declared());
				}
			}
			upToBlanks = memo.beginShape(used) && memo.hasBlanks(used);
		}
		for (int i = 0; i < n; i++) {
			DecWorld world = members.get(i);
			List<Object> light = new ArrayList<>(6);
			light.add(memo.coreId(world));
			light.add(List.copyOf(world.types()));
			light.add(memo.graphId(world.declared()));
			light.add(owl.mayClash(world));
			Set<DecWorld> sharedDonors = world.sharedDonors();
			light.add(!closedForOn || world.hasType("shared") || sharedDonors.isEmpty() || sharedClashes(world).isEmpty());
			if (i == 0 && closedForOn) {
				// a container that contradicts its own context by what it holds of its own is compared by that, not by its closure
				light.add(contradictsItsContext(world));
			}
			// the members that give to it, by position, and the content of what gives to it that the comparisons read through it
			java.util.BitSet givers = new java.util.BitSet(n);
			long[] content = new long[world.donors().size()];
			long[] apart = new long[content.length];
			int k = 0;
			int apartCount = 0;
			for (DecWorld donor : world.donors()) {
				Integer at = position.get(donor);
				if (at != null && (i == 0 || !isOwnChild(donor, world))) {
					givers.set(at);
				}
				long id = ((long) memo.graphId(donor.declared()) << 33) | ((long) memo.coreId(donor) << 1) | (donor == context ? 1 : 0);
				content[k++] = id;
				// what the context gives to its own children is not what this world holds of its own, so it is not in its kind
				if (donor != context && (i == 0 || owl.heldOfItsOwn(donor, ownContext(world)))) {
					apart[apartCount++] = id;
				}
			}
			long[] shared = new long[sharedDonors.size()];
			k = 0;
			for (DecWorld donor : sharedDonors) {
				shared[k++] = ((long) memo.graphId(donor.declared()) << 32) | memo.coreId(donor);
			}
			among[i] = givers;
			// what a world holds by itself, which is what the validity of the world by itself is about, is what it declares and what the worlds other than its container give to it: the
			// container's own closure is not in it, so the worlds of one graph in different containers are the same kind
			boolean receivesContext = i > 0 && givers.get(0);
			receivesCtx[i] = receivesContext;
			clashes[i] = (Boolean) light.get(3);
			List<Object> kind = new ArrayList<>(light);
			kind.add(receivesContext);
			// what a world that receives its context holds of its own is part of its kind when the backend could find it invalid or the closed values are compared on it
			if (receivesContext && ((Boolean) light.get(3) || closedForOn)) {
				kind.add(java.util.Arrays.stream(apart, 0, apartCount).sorted().boxed().toList());
				kind.add(java.util.Arrays.stream(shared).sorted().boxed().toList());
			}
			kinds[i] = kindIds.computeIfAbsent(kind, l -> kindIds.size());
			whole[i] = wholeIds.computeIfAbsent(withDonors(light, content, shared), l -> wholeIds.size());
		}
		List<Object> key = new ArrayList<>(2 * n);
		for (int i = 0; i < n; i++) {
			key.add(whole[i]);
			key.add(among[i]);
		}
		memo.endShape();
		return new Shape(key, kinds, among, receivesCtx, clashes, context, upToBlanks);
	}

	/** The kind of a member with what gives to it: the same kind of content in any order of the donors. */
	private static List<Object> withDonors(List<Object> light, long[] content, long[] shared) {
		List<Object> kind = new ArrayList<>(light);
		kind.add(java.util.Arrays.stream(content).sorted().boxed().toList());
		kind.add(java.util.Arrays.stream(shared).sorted().boxed().toList());
		return kind;
	}

	/**
	 * Two shared worlds of a level whose values for a closed predicate do not correspond. They are not in disagreement (a shared world is compared with no
	 * one), but both give to the context, so their union is in it and the context is inconsistent by itself: the reality, for a level of the root (B4).
	 * What each holds of its own is compared, as what each receives from the other is the same content.
	 */
	private void sharedPair(Level level, DecWorld a, DecWorld b) {
		if (!closedForOn) {
			return;
		}
		DecWorld context = contextOf(level);
		for (ClosedForControl.Clash clash : closedFor.clashes(a.declared(), b.declared())) {
			inconsistent(context);
			String message = "Two shared worlds hold values that do not correspond for the closed predicate " + clash.predicate() + (clash.bySubject() ? "" : " (as an object)")
				+ ": their union is in the context, which is inconsistent by itself";
			for (Node key : clash.keys()) {
				namesOf.apply(context).forEach(name -> report.add(new ValidationReport.Diagnosis(name, null, ValidationReport.CLOSED_FOR_VIOLATION, message,
					key.isBlank() ? null : key, clash.predicate(), !clash.bySubject())));
			}
		}
	}

	/** The controls of one pair; a disagreement found by any of them is settled once. {@code asked} is the OWL control of the pair, the comparison of closed values goes with the declaration. */
	private void compare(Level level, DecWorld a, DecWorld b, boolean asked, boolean validated) {
		DecWorld context = contextOf(level);
		// the pair is counted at the level of the worlds compared: the one below the context of the level
		EvaluationStats.current().compared(context.depth() + 1, a == context || b == context);
		boolean disagree = false;
		if (closedForOn && !skipsClosedFor(a, b, context) && sharedClashes(a).isEmpty() && sharedClashes(b).isEmpty()) {
			// a world that is incoherent by itself with a shared world is in disagreement with no one (B1)
			disagree |= closedFor(level, a, b);
		}
		if (asked) {
			disagree |= inconsistency(level, a, b);
		}
		if (validated) {
			disagree |= shaclPair(level, a, b);
		}
		if (disagree) {
			settle(level, a, b);
		}
	}

	private boolean closedFor(Level level, DecWorld a, DecWorld b) {
		boolean found = false;
		DecWorld context = contextOf(level);
		for (ClosedForControl.Clash clash : memo.clashes(closedFor, closedForContent(a, context), closedForContent(b, context), context.depth() + 1)) {
			found = true;
			String message = "The two worlds give values that do not correspond for the closed predicate " + clash.predicate() + (clash.bySubject() ? "" : " (as an object)");
			for (Node key : clash.keys()) {
				// a blank node is not a stable name: the label of one that a reasoner made changes from an evaluation to the other
				diagnose(level, a, b, ValidationReport.CLOSED_FOR_VIOLATION, message, key.isBlank() ? null : key, clash.predicate(), !clash.bySubject());
			}
		}
		return found;
	}

	/**
	 * Whether the comparison of the closed values of a pair is not made. Two worlds, one of which receives the other, would disagree only through the permeation, so they are not compared; the one
	 * pair that is is a context and a world that receives it and that it does not receive (a conjectural one): that world is judged on what it says of its own ({@link #closedForContent}),
	 * so that it is delusional when this contradicts the context and is not when it only repeats it.
	 */
	private boolean skipsClosedFor(DecWorld a, DecWorld b, DecWorld context) {
		boolean aFromB = receivesFrom(a, b, context);
		boolean bFromA = receivesFrom(b, a, context);
		if (!aFromB && !bFromA) {
			return false;
		}
		if (a == context && !aFromB || b == context && !bFromA) {
			// a world that cites itself, inside it, is not compared with itself: its occurrence there has the content it has
			return a.origins().stream().anyMatch(b.origins()::contains);
		}
		return true;
	}

	/**
	 * What the comparison of closed values reads of a world of a pair: the context its closure, as it is the reality for the others, and every other world what it holds of its own, that is without what it
	 * receives from the context ({@link OwlControl#selfControlled}; the closure itself for a world that does not receive it). Made once for each world.
	 */
	private Graph closedForContent(DecWorld world, DecWorld context) {
		if (world != context) {
			return ownContent(world);
		}
		return contradictsItsContext(context) ? ownContent(context) : context.controlled();
	}

	/**
	 * Whether a context that is a conjecture (one that gives nothing to its own context) contradicts it by what it holds of its own, so it is delusional: its closure then holds both values, and the worlds that it cites would clash
	 * with the context's closure for repeating what the context says. They are compared with what the context holds of its own, as the OWL control takes away what the receivers of an invalid context could add.
	 * Made once for each context.
	 */
	private boolean contradictsItsContext(DecWorld context) {
		Boolean known = contradicting.get(context);
		if (known == null) {
			DecWorld up = context.context() == null || context.context().isReality() ? reality : context.context();
			known = up != context && context.hasType("conjectural") && !Permeation.givesToContext(context) && receives(context, up) && !closedFor.clashes(ownContent(context), up.controlled()).isEmpty();
			contradicting.put(context, known);
		}
		return known;
	}

	/** The context of a world, as {@link OwlControl#selfContent} reads it. */
	private DecWorld ownContext(DecWorld world) {
		return world.context() == null || world.context().isReality() ? reality : world.context();
	}

	/** What a world holds of its own, made once ({@link OwlControl#selfControlled}). */
	private Graph ownContent(DecWorld world) {
		return ownContents.computeIfAbsent(world, owl::selfControlled);
	}

	private static boolean receives(DecWorld world, DecWorld context) {
		return world.donors().contains(context);
	}

	/**
	 * Whether a world receives another one of the same level, as the comparison of two worlds asks it: the other is among its donors, and not as a world that it cites itself. An occurrence
	 * that several containers cite ({@link SharedOccurrences}) is one of the worlds of the level and also one of the worlds that a sibling cites inside itself, from which that sibling
	 * receives it: that is the occurrence the sibling has of the world, which is another occurrence of the same graph when the tree has one for every path, and does not make the two
	 * worlds of the level one the donor of the other. The container receives the worlds that it cites: for it the other is a world of the level.
	 *
	 * @param world a world of the level
	 * @param other another world of the level
	 * @param container the container of the level
	 */
	private boolean receivesFrom(DecWorld world, DecWorld other, DecWorld container) {
		return world.donors().contains(other) && (world == container || !isOwnChild(other, world));
	}

	/** Whether a world is one of those that another cites inside itself: only an occurrence that several containers cite can be, for one that is the child of a single world is not a member of another level. */
	private boolean isOwnChild(DecWorld child, DecWorld container) {
		return child.isInterned() && containersOf(child).contains(container);
	}

	/** The consistency control for one pair: they disagree if the union of their content is not valid for the backend and each is valid by itself. */
	private boolean inconsistency(Level level, DecWorld a, DecWorld b) {
		if (indexPlan != null && indexPlan.cleanPair(a, b)) {
			// nothing of the two that the backend could find invalid, and the same schema: the union is valid when each is (WorldIndex)
			return false;
		}
		DecWorld context = contextOf(level);
		ValidityReport validity;
		if (unionAsked(level, a, b, true)) {
			validity = owl.ofUnion(a, b);
		} else if (ownUnionAsked(level, a, b)) {
			validity = owl.ofOwnUnion(a, b, context);
		} else {
			return false;
		}
		if (validity.isValid()) {
			return false;
		}
		String message = a == context || b == context
			? "The world disagrees with " + (level.container() == null ? "the reality" : "its container") + ": the union of their content is not valid for the reasoner"
			: "The two worlds disagree: the union of their content is not valid for the reasoner";
		OwlControl.focuses(validity).forEach(focus -> diagnose(level, a, b, ValidationReport.OWL_INCONSISTENCY, message, focus, null, false));
		return true;
	}

	/**
	 * Whether two siblings, one of which contradicts the context by itself (a delusional world), are asked whether what each holds of its own clashes with the other, with the schema of the context: the union of
	 * their closures would clash because of that one world and the context alone, which makes it no disagreement of the two. Each must be valid by itself and the context valid.
	 */
	private boolean ownUnionAsked(Level level, DecWorld a, DecWorld b) {
		DecWorld context = contextOf(level);
		if (a == context || b == context || !(receives(a, context) && !owl.validCore(a) || receives(b, context) && !owl.validCore(b))) {
			return false;
		}
		return (owl.mayClash(a) || owl.mayClash(b)) && owl.validAlone(a) && owl.validAlone(b) && owl.validCore(context);
	}

	/**
	 * Whether the union of a pair is asked of the backend: neither has something the backend could find invalid, or one is not valid by itself, or no rule can join them,
	 * and the answer is no. It is what {@link #inconsistency} decides before the union, kept apart so that {@link #uniteAhead} can find the unions of a level without making them.
	 *
	 * @param count whether the pair is counted in the statistics of the evaluation (the pass that decides is, the pass that looks ahead is not)
	 */
	private boolean unionAsked(Level level, DecWorld a, DecWorld b, boolean count) {
		if (!owl.mayClash(a) && !owl.mayClash(b)) {
			// nothing in either that the backend could find invalid, so neither is the union
			return false;
		}
		DecWorld context = contextOf(level);
		// each is valid by itself: the context with all it holds, a world without the context it receives (the disagreement of two worlds is in their union,
		// not in what the reality or the container says of either); a context that is not valid takes away what its receivers could add to it
		if (a == context || b == context) {
			if (!owl.validCore(context) || !owl.validAlone(a == context ? b : a)) {
				return false;
			}
		} else if (!owl.validAlone(a) || !owl.validAlone(b) || ((receives(a, context) || receives(b, context)) && !owl.validCore(context))) {
			return false;
		} else if (receives(a, context) && !owl.validCore(a) || receives(b, context) && !owl.validCore(b)) {
			// a world that contradicts the context (the delusional one) disagrees with it, and the clash of its union with a sibling is that one, not a clash of the two
			return false;
		}
		boolean spared = owl.mayCut() && owl.validCore(a) && owl.validCore(b) && memo.cuts(cutOf(level), a, b, contextOf(level).depth() + 1);
		if (count) {
			EvaluationStats.current().pair(contextOf(level).depth() + 1, spared);
		}
		// no rule of the backend can join what the two say: with each valid, so is the union
		return !spared;
	}

	/**
	 * With {@code -Ddec.opt.parallelUnions=true}, makes ahead, on several threads, the validations of the worlds by themselves and the unions to the backend that the comparisons of a level are about to ask.
	 * The comparisons then run as always, in their fixed order, and find each union made: the answers and the diagnoses are written by the same
	 * passes in the same order, so they do not change. Only the validations of the backend are in the threads.
	 */
	private void uniteAhead(Level level, List<int[]> only) {
		List<DecWorld> members = level.members();
		List<OwlControl.Duo> asked = new ArrayList<>();
		if (only == null) {
			// the worlds by themselves first: the question of every pair below, and of the cut of the unions, is whether its worlds are valid
			owl.validateAhead(members.stream().filter(this::takesPart).toList(), deadline);
			for (int i = 0; i < members.size(); i++) {
				for (int j = i + 1; j < members.size(); j++) {
					timeCheck();
					addAsked(level, members.get(i), members.get(j), asked);
				}
			}
		} else {
			// only the pairs that nothing has been asked of before: the others have their unions made (the kind of a pair says it)
			Set<DecWorld> worlds = new java.util.LinkedHashSet<>();
			for (int[] pair : only) {
				if (takesPart(members.get(pair[0])) && takesPart(members.get(pair[1]))) {
					worlds.add(members.get(pair[0]));
					worlds.add(members.get(pair[1]));
				}
			}
			owl.validateAhead(new ArrayList<>(worlds), deadline);
			for (int[] pair : only) {
				timeCheck();
				addAsked(level, members.get(pair[0]), members.get(pair[1]), asked);
			}
		}
		owl.uniteAhead(asked, deadline);
	}

	private void addAsked(Level level, DecWorld a, DecWorld b, List<OwlControl.Duo> asked) {
		if (takesPart(a) && takesPart(b) && covers(level, a, b) && !(indexPlan != null && indexPlan.cleanPair(a, b)) && unionAsked(level, a, b, false)) {
			asked.add(new OwlControl.Duo(a, b));
		}
	}

	/** The analysis of a level: the worlds that take part in its comparisons, which are the worlds a pair of it is made of. */
	private PairCut cutOf(Level level) {
		return cuts.computeIfAbsent(level, l -> new PairCut(l.members().stream().filter(this::takesPart).toList()));
	}

	/**
	 * The SHACL control for one pair: the results the union has and neither world has by itself. All of them go to the report; a disagreement is only a contradiction among them,
	 * not a missing value of the open world ({@code sh:minCount}, {@code sh:qualifiedMinCount}, {@code sh:hasValue}), which is incompleteness as it is for a world by itself
	 * ({@link Validation#hasContradiction}).
	 */
	private boolean shaclPair(Level level, DecWorld a, DecWorld b) {
		DecWorld context = contextOf(level);
		List<ReportEntry> introduced = shacl.introduced(a, b, context);
		if (indexPlan != null && indexPlan.slicing() != null && WorldIndex.mode() == WorldIndex.Mode.VERIFY && validationOf != null) {
			// the pair is also validated on the whole closures, as the cycle of today does, by a run of its own (what a run keeps by the shapes it parsed would otherwise be shared), and the two must say the
			// same, but for the label of the blank node of a shape (a pair of two circular counterparts had results only on the cut)
			if (wholeRun == null) {
				wholeRun = validationOf.start(reality, fragments, new ValidationReport(), this::ownContent);
			}
			Set<String> cut = new java.util.TreeSet<>();
			Set<String> whole = new java.util.TreeSet<>();
			introduced.forEach(entry -> cut.add(ValidationReport.key(entry).replaceAll("_:[A-Za-z0-9-]+", "_:b")));
			wholeRun.introduced(a, b, context).forEach(entry -> whole.add(ValidationReport.key(entry).replaceAll("_:[A-Za-z0-9-]+", "_:b")));
			if (!cut.equals(whole)) {
				throw new IllegalStateException("the SHACL validation on the touched nodes differs from the one on the closures: " + a.origins() + " and " + b.origins() + " give " + cut + " against " + whole);
			}
		}
		shaclEntries += introduced.size();
		for (ReportEntry entry : introduced) {
			if (a != context) {
				namesOf.apply(a).forEach(name -> namesOf.apply(b).forEach(other -> report.add(name, other, entry)));
			}
			if (b != context) {
				namesOf.apply(b).forEach(name -> namesOf.apply(a).forEach(other -> report.add(name, other, entry)));
			}
		}
		return Validation.hasContradiction(introduced);
	}

	/**
	 * The worlds whose control by itself was asked for, checked by {@link #consistentByItself}: with the global control every world, those inside
	 * others too (E2), else the asked ones, at any depth; with {@code dec:closedFor}, every world is compared with the shared worlds it receives, with no
	 * validation of the backend. The results of SHACL of every world of the root level are in the report whatever is asked.
	 */
	private void alone(boolean check) {
		Set<DecWorld> worlds = new LinkedHashSet<>(compared);
		if (check || closedForOn) {
			root.children().values().forEach(world -> worlds.addAll(world.descendants()));
		}
		for (DecWorld world : worlds) {
			if (aloned.add(world)) {
				aloneOf(world, check);
			}
		}
	}

	/** The controls of one world by itself: its shapes, its OWL content, its closed values against the shared worlds it receives. */
	private void aloneOf(DecWorld world, boolean check) {
		boolean nested = !comparedSet.contains(world);
		boolean asked = check && asks(world);
		if (isVerbatim(world) && !askedByName(world) || nested && !asked && !closedForOn) {
			return;
		}
		if (nested) {
			// inside another world: it may not have been computed with the others
			ensure.accept(world);
		}
		if (shacl != null && (!nested || asked)) {
			shacl.reportAlone(world, () -> namesOf.apply(world));
			// a true violation by the reality itself makes the reality inconsistent, as for any world; a missing value is incompleteness and qualifies nobody (C2, F6)
			if (asked && Validation.hasContradiction(shacl.alone(world))) {
				inconsistent(world);
			}
		}
		if (asked && fragments.hasFragments(world)) {
			consistentByItself(world);
		}
		if (closedForOn) {
			closedForByItself(world);
		}
	}

	/**
	 * The closed predicates of a world against the shared worlds it receives. A shared world is compared with no one: it gives what it holds to every world
	 * (the reality too), as a fragment of the worlds that everyone shares, so a clash of it with a world is inside that world. A world that holds, for a closed
	 * predicate, values that do not correspond to those of a shared world it receives is inconsistent by itself, with no disagreement: an epistemic one
	 * makes the reality inconsistent, a doxastic or conjectural one only itself. What the world holds of its own is what it has without its context.
	 */
	private void closedForByItself(DecWorld world) {
		for (SharedClash found : sharedClashes(world)) {
			ClosedForControl.Clash clash = found.clash();
			inconsistent(world);
			String message = "The world holds values that do not correspond to those of a shared world for the closed predicate " + clash.predicate() + (clash.bySubject() ? "" : " (as an object)")
				+ ": it is inconsistent by itself";
			for (Node key : clash.keys()) {
				namesOf.apply(world).forEach(name -> report.add(new ValidationReport.Diagnosis(name, null, ValidationReport.CLOSED_FOR_VIOLATION, message,
					key.isBlank() ? null : key, clash.predicate(), !clash.bySubject())));
			}
		}
	}

	private record SharedClash(ClosedForControl.Clash clash) {
	}

	/** The clashes of a world with the shared worlds it receives, found once ({@link #closedForByItself}). */
	private List<SharedClash> sharedClashes(DecWorld world) {
		return sharedClashes.computeIfAbsent(world, w -> {
			List<SharedClash> found = new ArrayList<>();
			if (!w.hasType("shared") && closedForOn) {
				Set<DecWorld> donors = w.sharedDonors();
				Graph own = donors.isEmpty() ? null : ownContent(w);
				for (DecWorld donor : donors) {
					timeCheck();
					closedFor.clashes(ownContent(donor), own).forEach(clash -> found.add(new SharedClash(clash)));
				}
			}
			return found;
		});
	}

	/** The consistency of a world by itself: its content must be valid for the backend, else the world is inconsistent (its shapes are validated by {@link ShaclRun}). */
	private void consistentByItself(DecWorld world) {
		timeCheck();
		ValidityReport validity = owl.ofSelf(world);
		if (!validity.isValid()) {
			inconsistent(world);
			String message = "The world is inconsistent by itself: its content is not valid for the reasoner";
			OwlControl.focuses(validity).forEach(focus -> namesOf.apply(world).forEach(name ->
				report.add(new ValidationReport.Diagnosis(name, null, ValidationReport.OWL_INCONSISTENCY, message, focus, null, false))));
		}
	}

	/**
	 * Writes that a world is inconsistent by itself, whatever it disagrees with: {@code :g a dec:inconsistentWorld}
	 * (the reality is {@code dec:reality}, which appears here as a subject; a world inside another one is qualified in the graph of its container). It is independent of the disagreement and of the delusion, and lives with them. The inconsistency of a world that gives
	 * to its context goes up to the context, and so on while the chain gives: an inconsistent epistemic world is a reason for the reality to be.
	 *
	 * @param world the world
	 */
	private void inconsistent(DecWorld world) {
		written++;
		carryInconsistency(world);
	}

	/**
	 * Marks a world inconsistent and carries it up to every world it gives to, as the containers that are made now have it: what {@link #inconsistent} does, without counting a new diagnosis.
	 *
	 * @param world the world
	 */
	private void carryInconsistency(DecWorld world) {
		Set<DecWorld> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		java.util.ArrayDeque<DecWorld> work = new java.util.ArrayDeque<>();
		work.add(world);
		while (!work.isEmpty()) {
			DecWorld now = work.poll();
			if (!seen.add(now)) {
				continue;
			}
			if (NestedQualifications.isNested(now)) {
				nested.inconsistent(now);
			} else {
				now.origins().forEach(name -> out.add(Triple.create(name, RDF_TYPE, INCONSISTENT)));
			}
			work.addAll(givesTo(now));
		}
	}

	/**
	 * The worlds a world gives to: the context that receives it (the reality for a world of the root level), none if it gives to none. An occurrence that several containers cite ({@link SharedOccurrences})
	 * gives to each of them that receives it, as the occurrence of each container does.
	 */
	private List<DecWorld> givesTo(DecWorld world) {
		if (world.isReality()) {
			return List.of();
		}
		if (world.isInterned()) {
			List<DecWorld> up = new ArrayList<>();
			for (DecWorld container : containersOf(world)) {
				if (container.donors().contains(world)) {
					up.add(container);
				}
			}
			return up;
		}
		DecWorld context = world.context() == root ? reality : world.context();
		return context.donors().contains(world) ? List.of(context) : List.of();
	}

	/** How many of the levels built after the controls began are in {@link #containersOfShared}. */
	private int containersNoted;

	/**
	 * The containers that cite an occurrence that several containers share, in the order of the tree. The tree is read once, when the first is asked, without building the levels that are not (the
	 * worlds that give to a container are made with it, so they are known); the levels that are built afterwards add theirs (the controls of a level that is not built do not wait for the
	 * others to be, and what they ask of the containers is the same).
	 */
	private Set<DecWorld> containersOf(DecWorld shared) {
		synchronized (containersOfLock) {
			if (containersOfShared == null) {
				containersOfShared = new IdentityHashMap<>();
				containersNoted = nested.builtLevelsFrom(0).size();
				for (DecWorld container : root.descendants()) {
					noteContainers(container, null);
				}
			}
			List<DecWorld> built = nested.builtLevelsFrom(containersNoted);
			for (DecWorld container : built) {
				noteContainers(container, java.util.Collections.newSetFromMap(new IdentityHashMap<>()));
			}
			containersNoted += built.size();
			return containersOfShared.getOrDefault(shared, Set.of());
		}
	}

	/** Records the shared occurrences that a container cites and, when {@code seen} is not null, those cited by the occurrences below it, made so far. */
	private void noteContainers(DecWorld container, Set<DecWorld> seen) {
		if (seen != null && !seen.add(container)) {
			return;
		}
		for (DecWorld child : new ArrayList<>(container.builtChildren().values())) {
			if (child.isInterned()) {
				containersOfShared.computeIfAbsent(child, k -> new LinkedHashSet<>()).add(container);
			}
			if (seen != null && !child.builtChildren().isEmpty()) {
				noteContainers(child, seen);
			}
		}
	}

	private final Object containersOfLock = new Object();

	/** Writes the diagnosis of a pair into the report, in the direction the qualification has: about the world that disagrees with the context, or both ways. */
	private void diagnose(Level level, DecWorld a, DecWorld b, Node component, String message, Node focus, Node path, boolean inverse) {
		written++;
		DecWorld context = contextOf(level);
		for (Node na : namesOf.apply(a)) {
			for (Node nb : namesOf.apply(b)) {
				if (a == context) {
					report.add(new ValidationReport.Diagnosis(nb, na, component, message, focus, path, inverse));
				} else if (b == context) {
					report.add(new ValidationReport.Diagnosis(na, nb, component, message, focus, path, inverse));
				} else if (bothGive(context, a, b)) {
					// the union of the two is in the context: the diagnosis is about the context
					for (Node nc : namesOf.apply(context)) {
						report.add(new ValidationReport.Diagnosis(nc, na, component, message, focus, path, inverse));
						report.add(new ValidationReport.Diagnosis(nc, nb, component, message, focus, path, inverse));
					}
				} else {
					report.add(new ValidationReport.Diagnosis(na, nb, component, message, focus, path, inverse));
					report.add(new ValidationReport.Diagnosis(nb, na, component, message, focus, path, inverse));
				}
			}
		}
	}

	/** Whether two worlds both give to the context, so that their union is in it. */
	private static boolean bothGive(DecWorld context, DecWorld a, DecWorld b) {
		return context.donors().contains(a) && context.donors().contains(b);
	}

	/**
	 * Writes what a disagreement means. With the context, only the other world disagrees with it and is delusional (a verbatim one is not, and
	 * an epistemic one that is makes the context inconsistent, as it cannot be); two worlds that both give to the context make it inconsistent;
	 * else the two disagree with each other.
	 */
	private void settle(Level level, DecWorld a, DecWorld b) {
		written++;
		DecWorld context = contextOf(level);
		boolean inside = level.container() != null;
		if (a == context || b == context) {
			DecWorld other = a == context ? b : a;
			if (inside) {
				nested.disagrees(context, other, context);
				if (!isVerbatim(other)) {
					nested.delusional(context, other);
				}
			} else {
				for (Node name : other.origins()) {
					context.origins().forEach(c -> out.add(Triple.create(name, DISAGREES_WITH, c)));
					if (!isVerbatim(other)) {
						out.add(Triple.create(name, RDF_TYPE, DELUSIONAL));
					}
				}
			}
			if (other.hasType("epistemic") || other.hasType("shared")) {
				inconsistent(context);
			}
		} else if (bothGive(context, a, b)) {
			inconsistent(context);
		} else if (inside) {
			nested.disagrees(context, a, b);
			nested.disagrees(context, b, a);
		} else {
			for (Node na : a.origins()) {
				for (Node nb : b.origins()) {
					out.add(Triple.create(na, DISAGREES_WITH, nb));
					out.add(Triple.create(nb, DISAGREES_WITH, na));
				}
			}
		}
	}
}
