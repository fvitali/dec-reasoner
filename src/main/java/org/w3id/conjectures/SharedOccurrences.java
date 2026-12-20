/*
 * SPDX-License-Identifier: MIT
 * SharedOccurrences.java - the worlds that receive the same in every context are one occurrence for all the contexts that cite them.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;

import org.w3id.conjectures.Citations.Citation;
import org.w3id.conjectures.WorldRegistry.Found;

/**
 * The occurrences that several contexts share. What a world holds and cites does not depend on the context it is in when nothing but the shared worlds comes from the context,
 * and the paths to it are many where the worlds are few: a world cited in many contexts only as doxastic or verbatim, outside the groups of circular citations, is made once and
 * expanded once, and holds, cites and has as counterpart the same wherever it is cited. Its identity is what its evaluation is a function of: the graph, the type, and the shared
 * worlds that reach it from the contexts above ({@link #batch}, the {@code reach}; a verbatim world receives none). Two paths that give a world the same shared worlds, as the
 * levels of a diamond of citations that each declare the same shared world, lead to one occurrence, which costs what the graph of the worlds costs and not what the paths cost.
 * A context that gets a world in another way (another type) has an occurrence of its own ({@link #fork}).
 *
 * <p><b>The extension of E08-T144a</b> (the system property {@value #TREE_PROPERTY}, {@code true} by default; {@code false} is what is said above, {@code none} makes one occurrence for every path): the permeation
 * matrix gives a world that is not conjectural nothing from its context (a doxastic, verbatim or epistemic world receives only the shared worlds, and the worlds it contains give to it as they do
 * everywhere), so what it holds, what it cites and what it gives are a function of its graph, its type and the shared worlds that reach it, whoever cites it, written or received (a received citation
 * is read as a written one). The occurrences are therefore shared for the worlds that a context receives from the reality too, for the epistemic ones (which give to every context that cites them,
 * {@link WorldLinks}), and with the controls on (the qualifications of a world are written in the graph of each container that cites it: {@link NestedQualifications}), when the shared worlds that
 * reach them are the worlds of the reality, one object for every container. The names of the circular counterparts are the chain of contexts: a graph with a circular counterpart below it is
 * one occurrence for every path ({@link #holds} finds them, and the next tree is made without sharing them: {@link Sharing#without}). A conjectural world receives its context, and is one occurrence for every path.
 *
 * <p>What a shared world gives to the worlds below the context that declares it ({@link WorldLinks}) is the same at every level of the chain: the identity of an occurrence includes
 * the shared worlds above it, with their multiplicity (the key of a counterpart counts what each donor hands on, so two occurrences are the same counterpart only with the same
 * donors). The tree can grow after an occurrence was made (what the worlds receive can declare a shared world in a context above it): {@link #holds} then finds the occurrences
 * whose identity is no longer the one they were made with, and the registry is built again with one occurrence for every path.
 *
 * <p>State: the occurrences made so far, by identity; one instance per {@link WorldRegistry}, used by the thread that builds the tree.
 */
final class SharedOccurrences {
	/**
	 * System property that switches the sharing of occurrences back to what it was before E08-T007a (no occurrence is shared when the data declare a shared world), the
	 * reference of the differential tests; read when a pass of the registry begins.
	 */
	static final String SEPARATE_PROPERTY = "dec.noSharedSlicing";
	/**
	 * The system property of the switch of the sharing of the occurrences of the tree: {@code true} (the default) shares the occurrences that depend on nothing of their context, the
	 * ones that the worlds receive too and with the controls on; {@code false} shares as it was before (only what a world declares, with no control and no delusion declared); {@code none} makes one
	 * occurrence for every path, the reference of the differential tests.
	 */
	static final String TREE_PROPERTY = "dec.opt.sharedTree";
	private final WorldRegistry registry;
	/** Whether the occurrences that do not depend on their context are shared at all ({@link #mayShare}). */
	private final boolean enabled;
	/** The graphs whose occurrences are one for every path, because a circular counterpart lies below them (the previous build found it): see {@link #holds}. */
	private final Set<String> notShared;
	/** Whether the sharing is the one of E08-T144a ({@value #TREE_PROPERTY} true): received citations, the controls, and the occurrences with a circular counterpart below not shared. */
	private final boolean extended;
	/** Whether the controls are on, and then the shared worlds that reach an occurrence must be the same worlds from every context that cites it ({@link #batch}). */
	private final boolean controls;
	/** The graphs whose shared occurrence has a circular counterpart below it, found by {@link #holds}. */
	private final Set<String> circularBelow = new java.util.TreeSet<>();
	/** The citations that found the occurrence made already, in this tree. */
	private int hits;
	/** The graph an occurrence that several contexts share is of, by occurrence. */
	private final Map<DecWorld, String> keyOf = new IdentityHashMap<>();
	/** Whether the data declare a shared world, which {@link WorldRegistry#build} says: the occurrences made then stand for one for every path ({@link DecWorld#markPathsTold}). */
	private boolean sharedDeclared;
	/** The occurrences shared by several contexts, by identity ({@link #intern}). */
	private final Map<String, DecWorld> interned = new HashMap<>();
	/** The shared worlds that reached each occurrence when it was made ({@link #batch}, the {@code reach}), for {@link #holds}. */
	private final Map<DecWorld, String> reachOf = new IdentityHashMap<>();
	/** The keys of the shared worlds among the worlds that a context cites, once for each context that is complete (the reality cites every graph of the dataset: read once). */
	private final Map<DecWorld, List<String>> sharedOf = new IdentityHashMap<>();

	/**
	 * What the citations read in a context give each world they cite.
	 *
	 * @param types the types the citations give each world, by its key; empty when occurrences are not shared in this context
	 * @param reach the digest of the shared worlds that reach the worlds this context cites (its own and those of the contexts above), empty when none does
	 */
	record Batch(Map<String, Set<String>> types, String reach) {
	}

	/**
	 * Tells whether the data declare shared worlds, before the tree is built.
	 *
	 * @param declared the result of {@link #mentionsShared}
	 */
	void sharedDeclared(boolean declared) {
		sharedDeclared = declared;
	}

	SharedOccurrences(WorldRegistry registry, Sharing sharing) {
		this.registry = registry;
		this.enabled = sharing.enabled();
		this.extended = sharing.extended();
		this.controls = sharing.controls();
		this.notShared = sharing.notShared();
	}

	/**
	 * What decides whether the occurrences are shared in an evaluation.
	 *
	 * @param enabled whether the occurrences that do not depend on their context are shared at all
	 * @param controls whether the controls write something about the worlds of a container (a control of the consistency, of the closed values, a declared delusion)
	 * @param notShared the graphs whose occurrences are one for every path
	 */
	record Sharing(boolean enabled, boolean extended, boolean controls, Set<String> notShared) {
		/** @return no sharing */
		static Sharing off() {
			return new Sharing(false, false, false, Set.of());
		}

		/** @return sharing as it was before the controls and the received citations were counted (what the tests of the registry use) */
		static Sharing on() {
			return new Sharing(true, false, false, Set.of());
		}

		/**
		 * The sharing of an evaluation.
		 *
		 * @param declarations the global declarations
		 * @param snapshot the declared data
		 * @param identityLive whether the data can derive an identity ({@link Identity#mayDerive}), which forbids the sharing as it was before E08-T144a
		 * @param identityReadsContext whether a world takes the identity of its context ({@code dec:useCounterparts false} with data that can derive an identity): a named world does not with
		 *        {@code auto}, where only a classic reification reads its context
		 * @return the sharing the property {@value #TREE_PROPERTY} says, off when the data do not allow it
		 */
		static Sharing of(Declarations declarations, Evaluation.Snapshot snapshot, boolean identityLive, boolean identityReadsContext) {
			String mode = System.getProperty(TREE_PROPERTY, "true").trim();
			if ("none".equalsIgnoreCase(mode)) {
				return off();
			}
			if ("false".equalsIgnoreCase(mode)) {
				return new Sharing(mayShare(declarations, snapshot, identityLive, false), false, false, Set.of());
			}
			boolean controls = declarations.checkInconsistencies() || declarations.hasClosedFor() || !declarations.delusionalForward().isEmpty() || !declarations.delusionalReverse().isEmpty();
			return new Sharing(mayShare(declarations, snapshot, identityReadsContext, true), true, controls, Set.of());
		}

		/**
		 * The same sharing without the occurrences of some graphs.
		 *
		 * @param more the graphs to add to the ones that are not shared
		 * @return the new sharing
		 */
		Sharing without(Set<String> more) {
			Set<String> all = new java.util.TreeSet<>(notShared);
			all.addAll(more);
			return new Sharing(enabled, extended, controls, all);
		}
	}

	/**
	 * Whether the occurrences that do not depend on their context can be one for all the contexts that cite them: when no control writes something about an occurrence
	 * relative to its container (the controls of the worlds inside others, the declared delusions), and no identity of the context is applied to the worlds it
	 * cites. The worlds are then a graph of citations and not a tree, which costs what the graph costs and not what the paths cost. The shared worlds are part of the
	 * identity of an occurrence ({@link #batch}), so they do not forbid it; the property {@value #SEPARATE_PROPERTY} brings back the rule that they do.
	 *
	 * @param declarations the global declarations
	 * @param snapshot the declared data
	 * @param identityLive whether the data can derive an identity that holds in a context ({@link Identity#mayDerive})
	 * @return true if the occurrences may be shared
	 */
	static boolean mayShare(Declarations declarations, Evaluation.Snapshot snapshot, boolean identityLive) {
		return mayShare(declarations, snapshot, identityLive, false);
	}

	/**
	 * As {@link #mayShare(Declarations, Evaluation.Snapshot, boolean)}, and with {@code withControls} the occurrences are shared when the controls are on too: the controls write what they
	 * find about the worlds of a container in the graph of that container ({@link NestedQualifications}), about the world as the container cites it, so one occurrence cited by many containers is
	 * qualified in each of them; a world asked for by name ({@code :W dec:checkInconsistencies true}) is not shared.
	 *
	 * @param withControls whether the controls and the declared delusions do not forbid the sharing
	 */
	static boolean mayShare(Declarations declarations, Evaluation.Snapshot snapshot, boolean identityLive, boolean withControls) {
		if (identityLive || !declarations.checkedWorlds().isEmpty()) {
			return false;
		}
		if (!withControls && (declarations.checkInconsistencies() || declarations.hasClosedFor() || !declarations.delusionalForward().isEmpty() || !declarations.delusionalReverse().isEmpty())) {
			return false;
		}
		// a shared world is valid in every world below the context that declares it: the occurrences that differ in the shared worlds they receive are told apart
		if (Boolean.getBoolean(SEPARATE_PROPERTY) && mentionsShared(snapshot.reality(), snapshot.named())) {
			return false;
		}
		if (withControls) {
			// a world declared delusional is qualified in the graph of the container that holds the declaration, about the world as that container cites it
			return true;
		}
		Node delusional = NodeFactory.createURI(DecUtils.delusionalWorld);
		return !snapshot.reality().contains(Node.ANY, DecUtils.RDF_TYPE, delusional)
			&& snapshot.named().values().stream().noneMatch(graph -> graph.contains(Node.ANY, DecUtils.RDF_TYPE, delusional));
	}

	/**
	 * Whether the data declare a shared world anywhere.
	 *
	 * @param reality the declared default graph
	 * @param named the declared named graphs
	 * @return true if some statement has {@code dec:sharedWorld} as its object
	 */
	static boolean mentionsShared(Graph reality, Map<Node, Graph> named) {
		Node shared = DecUtils.SHARED_WORLD;
		return reality.contains(Node.ANY, Node.ANY, shared) || named.values().stream().anyMatch(graph -> graph.contains(Node.ANY, Node.ANY, shared));
	}

	/**
	 * The types that the citations of a call give each named world, and the shared worlds that reach the worlds it cites.
	 *
	 * @param context the world whose content holds the statements
	 * @param found the citations and their statements
	 * @param received whether the statements are ones the context receives, not ones it declares
	 * @return the types by world and the shared worlds that reach them; empty for the reality, when occurrences are not shared, for the received statements before E08-T144a, and with the
	 *         controls on where a shared world of a context other than the reality reaches the worlds
	 */
	Batch batch(DecWorld context, List<Found> found, boolean received) {
		Map<String, Set<String>> types = new HashMap<>();
		String reach = "";
		// what a world receives is read as what it declares: the worlds it cites by a received statement are shared as the ones it cites by a written one
		if (enabled && (extended || !received) && !context.isReality()) {
			for (Found f : found) {
				if (f.citation().name() != null) {
					types.computeIfAbsent(f.citation().key(), k -> new HashSet<>()).add(f.citation().type());
				}
			}
			List<String> shared = new ArrayList<>();
			types.forEach((key, given) -> {
				if (DecUtils.isShared(given) && !context.builtChildren().containsKey(key)) {
					shared.add(key);
				}
			});
			reach = digestOf(reaching(context, shared, sharedOf));
			if (controls && (!shared.isEmpty() || !sharedOnlyAtTheRoot(context))) {
				// the controls compare the worlds of a container with the shared worlds that reach them, as that container holds them: they are the same worlds from every container only when
				// the reality holds them all, so no occurrence is shared where another context holds a shared world
				types.clear();
				reach = "";
			}
		}
		return new Batch(types, reach);
	}

	/**
	 * The shared worlds that reach a world cited in a context, as {@link WorldLinks#linkLevel} gives them to it: the shared worlds the context cites and those that each
	 * context above it cites, once for every context, in the order of their keys (the same world declared at several levels reaches it once for each). The contexts above are
	 * complete, so what they cite is read once ({@code sharedOf}); the context itself is being read.
	 *
	 * @param context the context
	 * @param notYet the keys of the shared worlds that the context is about to cite
	 * @param sharedOf the keys of the shared worlds cited by a context, by context, filled as the contexts are asked for
	 * @return the sorted keys
	 */
	private static List<String> reaching(DecWorld context, List<String> notYet, Map<DecWorld, List<String>> sharedOf) {
		List<String> keys = new ArrayList<>(notYet);
		keys.addAll(sharedAmong(context));
		for (DecWorld above = context.context(); above != null; above = above.context()) {
			keys.addAll(sharedOf.computeIfAbsent(above, SharedOccurrences::sharedAmong));
		}
		Collections.sort(keys);
		return keys;
	}

	/**
	 * Whether no shared world is cited by the context or by a world above it other than the reality: the shared worlds that reach an occurrence are then the ones of the reality, one world for every
	 * container. The contexts above are complete, so what they cite is read once ({@code sharedOf}); the context itself is being read.
	 */
	private boolean sharedOnlyAtTheRoot(DecWorld context) {
		if (!sharedAmong(context).isEmpty()) {
			return false;
		}
		for (DecWorld above = context.context(); above != null && !above.isReality(); above = above.context()) {
			if (!sharedOf.computeIfAbsent(above, SharedOccurrences::sharedAmong).isEmpty()) {
				return false;
			}
		}
		return true;
	}

	/** The keys of the shared worlds among the worlds a context cites, the way {@link WorldLinks#linkLevel} counts them: the ones that are not circular counterparts. */
	private static List<String> sharedAmong(DecWorld context) {
		List<String> keys = new ArrayList<>();
		for (Map.Entry<String, DecWorld> child : context.builtChildren().entrySet()) {
			if (DecUtils.isShared(child.getValue().types()) && !child.getValue().isCircular()) {
				keys.add(child.getKey());
			}
		}
		return keys;
	}

	/** The digest of a list of keys; empty for none, so that the identity of an occurrence that no shared world reaches is the one it has without them. */
	private static String digestOf(List<String> keys) {
		return keys.isEmpty() ? "" : DecUtils.digest(String.join("\n", keys));
	}

	/**
	 * Whether every occurrence that several contexts share is still what it was made as: for each occurrence, the shared worlds that reach it from the contexts that cite it
	 * are the ones that were counted when it was made, and the context that made it still cites it (it is the one that links the donors, {@link WorldLinks}). They are not when
	 * the tree grew after an occurrence was made (a world that a context receives declares a shared world in a context above it, or cites the occurrence with another type, which
	 * gives that context an occurrence of its own): the occurrences are then not all alike, and the registry must be built again without sharing them.
	 *
	 * <p>The names of the circular counterparts are the digest of the chain of contexts, so merged paths would be one name where they were many: the data that declare shared
	 * worlds and have circles keep one occurrence for every path, as they had before the shared worlds were counted in the identity. Where the data declare no shared world
	 * nothing receives anything from the contexts, and the occurrences are what they were.
	 *
	 * @param root the reality, with its tree built
	 * @param mentionsShared whether the data declare a shared world ({@link #mentionsShared})
	 * @param circles whether the tree has circular counterparts
	 * @return true if the tree can be used as it is
	 */
	boolean holds(DecWorld root, boolean mentionsShared, boolean circles) {
		if (extended) {
			if (!enabled || interned.isEmpty()) {
				return true;
			}
			// a circular counterpart has the name of its chain of contexts: below an occurrence that many chains lead to, it would be one name where the paths make many
			if (circles && markCircularBelow()) {
				return false;
			}
			if (controls && !sharedOnlyAtTheRootEverywhere(root)) {
				return false;
			}
			if (!mentionsShared) {
				return true;
			}
		} else {
			if (!enabled || interned.isEmpty() || !mentionsShared) {
				return true;
			}
			if (circles) {
				return false;
			}
		}
		List<DecWorld> contexts = new ArrayList<>(root.descendants());
		contexts.add(0, root);
		Map<DecWorld, List<String>> now = new IdentityHashMap<>();
		Map<DecWorld, String> reaches = new IdentityHashMap<>();
		Set<DecWorld> madeHere = Collections.newSetFromMap(new IdentityHashMap<>());
		Set<DecWorld> cited = Collections.newSetFromMap(new IdentityHashMap<>());
		for (DecWorld context : contexts) {
			for (DecWorld child : context.builtChildren().values()) {
				if (!child.isInterned()) {
					continue;
				}
				cited.add(child);
				if (child.context() == context) {
					madeHere.add(child);
				}
				if (!reachOf.get(child).equals(receivesShared(child.types()) ? reaches.computeIfAbsent(context, c -> digestOf(reaching(c, List.of(), now))) : "")) {
					return false;
				}
			}
		}
		return madeHere.containsAll(cited);
	}

	/** @return the occurrences made so far that several contexts share */
	int made() {
		return interned.size();
	}

	/** @return the citations of the tree that found the occurrence they cite made already by another context */
	int hits() {
		return hits;
	}

	/** @return the graphs whose occurrences are one for every path because a circular counterpart lies below them */
	int unshared() {
		return notShared.size();
	}

	/** The graphs whose shared occurrence has a circular counterpart below it, found by {@link #holds}: a new tree is made with one occurrence for every path of them. */
	Set<String> circularBelow() {
		return circularBelow;
	}

	/** Finds the shared occurrences that have a circular counterpart below them; says whether there are some. */
	private boolean markCircularBelow() {
		Map<DecWorld, Boolean> below = new IdentityHashMap<>();
		boolean any = false;
		for (Map.Entry<DecWorld, String> shared : keyOf.entrySet()) {
			if (circularBelow(shared.getKey(), below)) {
				circularBelow.add(shared.getValue());
				any = true;
			}
		}
		return any;
	}

	private static boolean circularBelow(DecWorld world, Map<DecWorld, Boolean> known) {
		Boolean found = known.get(world);
		if (found != null) {
			return found;
		}
		boolean below = false;
		for (DecWorld child : world.builtChildren().values()) {
			below |= child.isCircular() | circularBelow(child, known);
		}
		known.put(world, below);
		return below;
	}

	/** Whether, once the tree is built, no context that cites a shared occurrence has a shared world of its own or below a world other than the reality (see {@link #batch}). */
	private boolean sharedOnlyAtTheRootEverywhere(DecWorld root) {
		for (DecWorld context : root.descendants()) {
			boolean citesShared = false;
			for (DecWorld child : context.builtChildren().values()) {
				citesShared |= child.isInterned();
			}
			if (citesShared) {
				for (DecWorld here = context; here != null && !here.isReality(); here = here.context()) {
					if (!sharedAmong(here).isEmpty()) {
						return false;
					}
				}
			}
		}
		return true;
	}

	/** Whether a world with these types receives the shared worlds that reach it, which are part of its identity: a doxastic world, and an epistemic one when those are shared too ({@link #extended}). */
	private boolean receivesShared(Set<String> types) {
		return types.contains("doxastic") || extended && types.contains("epistemic");
	}

	/**
	 * Whether the world a citation cites, not there yet in the context, is an occurrence that other contexts share: it is cited as doxastic or verbatim only (a world that
	 * receives nothing but shared worlds and gives nothing), or as epistemic only (one that gives to the context that cites it, and receives nothing from it), and it is in no
	 * group of circular citations.
	 *
	 * @param batch what the citations of the call give each world
	 * @param citation the citation
	 * @param owner the owner the statement is read under
	 * @return true if {@link #intern} applies
	 */
	boolean applies(Batch batch, Citation citation, Node owner) {
		Set<String> types = batch.types().get(citation.key());
		return types != null && types.size() == 1 && (types.contains("doxastic") || types.contains("verbatim") || extended && types.contains("epistemic")) && registry.outsideTheCircles(owner, citation)
			&& !notShared.contains(citation.key());
	}

	/**
	 * Whether a citation in a context finds the occurrence it would share already made, or does not share one: a level that is not built is deferred only when the first context that cites
	 * the worlds has made them (the one that makes an occurrence is the one that links its donors, so it must be the same whatever order the answers are asked in).
	 *
	 * @param batch what the citations of the context give each world
	 * @param citation the citation
	 * @param owner the owner the statement is read under
	 * @return true when {@link #intern} would make nothing
	 */
	boolean madeAlready(Batch batch, Citation citation, Node owner) {
		if (!applies(batch, citation, owner)) {
			return true;
		}
		String type = batch.types().get(citation.key()).iterator().next();
		String reach = receivesShared(Set.of(type)) ? batch.reach() : "";
		return interned.containsKey("~" + citation.key() + "|" + type + (reach.isEmpty() ? "" : "|" + reach));
	}

	/**
	 * The occurrence that the contexts of the same kind share, found or made: its id is the graph, the type and the shared worlds that reach it, not the chain of contexts.
	 * Made once, expanded once.
	 *
	 * @param context the world that cites it
	 * @param citation the citation
	 * @param batch what the citations of the call give each world
	 * @param created receives the world when it is new
	 * @return the occurrence, now a child of the context
	 */
	DecWorld intern(DecWorld context, Citation citation, Batch batch, List<DecWorld> created) {
		String type = batch.types().get(citation.key()).iterator().next();
		// a verbatim world receives nothing, not even the shared worlds
		String reach = receivesShared(Set.of(type)) ? batch.reach() : "";
		String id = "~" + citation.key() + "|" + type + (reach.isEmpty() ? "" : "|" + reach);
		DecWorld node = interned.get(id);
		if (node != null) {
			hits++;
		}
		if (node == null) {
			node = registry.createChild(context, citation, id);
			node.markInterned();
			// where the tree has one occurrence for every path, the ways to a counterpart are told for each path on its own: the label of what lies below this occurrence is the same
			if (sharedDeclared || extended) {
				node.markPathsTold();
			}
			reachOf.put(node, reach);
			keyOf.put(node, citation.key());
			interned.put(id, node);
			registry.pendingNew.add(node);
			created.add(node);
		}
		context.builtChildren().put(citation.key(), node);
		return node;
	}

	/**
	 * Gives a context an occurrence of its own in place of the shared one, with the types it had there: the world is cited in this context in a way that the other
	 * contexts do not cite it. The occurrence is made as any other, below this context.
	 *
	 * @param context the context
	 * @param citation the citation that makes the occurrence differ
	 * @param shared the shared occurrence
	 * @return the occurrence of the context
	 */
	DecWorld fork(DecWorld context, Citation citation, DecWorld shared) {
		DecWorld own = registry.addChild(context, citation);
		shared.types().forEach(type -> own.attribute(type, shared.isGoverned(), null));
		shared.origins().forEach(own::addOrigin);
		registry.pendingLink.add(context);
		return own;
	}
}
