/*
 * SPDX-License-Identifier: MIT
 * ReceivedCitations.java - the citations that the worlds receive by permeation, read as if they declared them (extracted from WorldRegistry).
 */
package org.w3id.conjectures;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

import org.w3id.conjectures.Citations.Citation;

/**
 * The second half of the construction of the tree of worlds: what a world receives from its donors can cite worlds that the world did not declare, and
 * those worlds are made, and may change who gives to whom, until the tree stops growing. It keeps the work lists of that fixed point (what each world
 * hands on of what it declares, what it receives, who receives from whom), the statements that a graph hands on, read once for every graph, and the unions
 * of what worlds receive, shared by the worlds that receive the same. It makes the worlds through the {@link WorldRegistry} that owns it ({@code cite}, {@code expand}, which stay there with
 * the rest of the construction of the tree) and the links with {@link WorldLinks}.
 *
 * <p>State: the caches of one evaluation, filled by {@link #apply} and used by the thread that builds the tree. Created and used by {@link WorldRegistry}.
 */
final class ReceivedCitations {
	private final WorldRegistry registry;
	private final Declarations declarations;
	/** The statements of a named graph that a world gives to the worlds that receive it and that cite a world, read once for every occurrence of the graph. */
	private final Map<Graph, List<Triple>> givenByGraph = new IdentityHashMap<>();
	/** The same for the occurrences that give their content to their context. */
	private final Map<Graph, List<Triple>> givenByGivingGraph = new IdentityHashMap<>();
	/** What the worlds receive, by the parts it is made of ({@link #receivedBy}). */
	private final Map<Parts, Set<Triple>> unions = new HashMap<>();

	/**
	 * Creates the reader for the tree that a registry builds.
	 *
	 * @param registry the registry that builds the tree
	 * @param declarations the global declarations
	 */
	ReceivedCitations(WorldRegistry registry, Declarations declarations) {
		this.registry = registry;
		this.declarations = declarations;
	}

	/** Forgets the unions of what worlds received, which the tree does not need once it is built. */
	void forgetUnions() {
		unions.clear();
	}

	/** What each world declares that cites a world and hands on, and what it receives, kept after the tree is built: the levels that are built when asked for read them. */
	private final Map<DecWorld, List<Triple>> own = new HashMap<>();
	private final Map<DecWorld, Set<Triple>> received = new HashMap<>();
	private final Map<DecWorld, List<DecWorld>> receiversOf = new HashMap<>();
	private final Map<DecWorld, Set<Triple>> lastRead = new IdentityHashMap<>();
	private final Deque<DecWorld> toReceive = new ArrayDeque<>();
	private final Set<DecWorld> queued = new HashSet<>();
	private final Set<DecWorld> toCite = new LinkedHashSet<>();
	private final Set<DecWorld> toLink = new LinkedHashSet<>();
	/** The worlds whose level is not built, with the statements their level is made of, which the fixed point has not read: they are read again when the tree stops growing, with what the worlds finally receive. */
	private final Map<DecWorld, Set<Triple>> deferred = new java.util.LinkedHashMap<>();
	/** The statements of what a world receives that are not the plain ones, once for each set of plain statements (the worlds that receive the same share the set). */
	private final Map<Set<Triple>, Set<Triple>> eagerByPart = new IdentityHashMap<>();
	/** What each donor hands on of the citing statements it received, for the set it was asked about last ({@link #passedOn}). */
	private final Map<DecWorld, Object[]> passedBy = new IdentityHashMap<>();
	/** The statements that the level of each world not built is made of, kept for when it is built. */
	private final Map<DecWorld, Set<Triple>> lazyPlain = new IdentityHashMap<>();
	/** The worlds that must not wait: they were deferred and what they receive turned out to be more than the plain citations of the reality. */
	private final Set<DecWorld> immediate = new HashSet<>();
	private DecWorld applied;

	/**
	 * Reads the attributions that the worlds receive by permeation as if they declared them:
	 * the world a received attribution cites becomes a counterpart in the context that receives it, with the type the
	 * attribution gives it, so that the attribution points to it. The reality is read after the worlds, by {@link #applyReceivedByReality}. A new world or a new type changes who gives to whom, so the permeation is linked
	 * again and the received attributions are read again, until the tree stops growing. It ends because the circles
	 * ({@link CitationCircles#find}) were found on a graph of the citations that holds the received ones too, so a chain cannot
	 * come back to a group more than one step. Leaves the permeation linked.
	 *
	 * <p>A conjectural world whose level is only what the reality gives it is not given its children here ({@link WorldRegistry#lazyLevelOf}): the level is built when something asks
	 * for the children of the world ({@link #buildLevel}).
	 */
	void apply(DecWorld root) {
		applied = root;
		List<DecWorld> every = new ArrayList<>(root.descendants());
		every.add(root);
		if (registry.epistemicUnion != null) {
			every.add(registry.epistemicUnion);
		}
		// the worlds that are there are all new to the linking and to the statements they receive; nothing is known of them yet
		registry.pendingNew.clear();
		registry.pendingLink.clear();
		registry.pendingOwn.clear();
		own.clear();
		received.clear();
		receiversOf.clear();
		lastRead.clear();
		toReceive.clear();
		queued.clear();
		toCite.clear();
		deferred.clear();
		toLink.clear();
		toLink.addAll(every);
		for (DecWorld world : every) {
			own.put(world, ownOf(world));
			if (queued.add(world)) {
				toReceive.add(world);
			}
		}
		fixedPoint(root, true);
		// the donors in the order a linking from nothing gives them, which does not depend on the order the tree grew in
		List<DecWorld> worlds = root.descendants();
		root.resetDonors();
		worlds.forEach(DecWorld::resetDonors);
		if (registry.epistemicUnion != null) {
			registry.epistemicUnion.resetDonors();
		}
		EvaluationStats.mark("begin final link");
		WorldLinks.link(root, registry.epistemicUnion, registry.deadline);
		EvaluationStats.mark("end final link");
	}

	private void edge(DecWorld donor, DecWorld receiver) {
		if (!receiver.donors().contains(donor)) {
			receiver.addDonor(donor);
			receiversOf.computeIfAbsent(donor, k -> new ArrayList<>()).add(receiver);
			if (queued.add(receiver)) {
				toReceive.add(receiver);
			}
		}
	}

	/** What the growth of the tree made: worlds to link and to read, contexts whose children or types changed, worlds that hold more statements to give. */
	private void absorbGrowth() {
		for (DecWorld world : registry.pendingNew) {
			toLink.add(world);
			own.put(world, ownOf(world));
			if (queued.add(world)) {
				toReceive.add(world);
			}
		}
		registry.pendingNew.clear();
		toLink.addAll(registry.pendingLink);
		registry.pendingLink.clear();
		for (DecWorld world : registry.pendingOwn) {
			List<Triple> now = ownOf(world);
			if (!now.equals(own.get(world))) {
				own.put(world, now);
				for (DecWorld receiver : receiversOf.getOrDefault(world, List.of())) {
					if (queued.add(receiver)) {
						toReceive.add(receiver);
					}
				}
			}
		}
		registry.pendingOwn.clear();
	}

	/**
	 * What the worlds give and receive, kept to the fixed point as the tree grows: the donors of a world only grow (the types only grow), so what
	 * is linked stays, what a world receives only grows, and what is new is added; a new statement received or a new world is read in its turn.
	 */
	private void fixedPoint(DecWorld root, boolean reality) {
		while (true) {
			registry.cap().check();
			EvaluationStats.mark("fixedPoint toLink=" + toLink.size() + " toReceive=" + toReceive.size() + " toCite=" + toCite.size() + " deferred=" + deferred.size());
			// the tree does not change while the contexts are linked (the edges only add donors): the shared worlds of a context are read once for all the contexts below it
			Map<DecWorld, List<DecWorld>> sharedChildren = new IdentityHashMap<>();
			for (DecWorld context : toLink) {
				WorldLinks.linkLevel(context, context == root, registry.epistemicUnion, this::edge, sharedChildren);
			}
			toLink.clear();
			while (!toReceive.isEmpty()) {
				DecWorld world = toReceive.poll();
				queued.remove(world);
				Set<Triple> now = receivedBy(world, own, received);
				Set<Triple> before = received.get(world);
				if (before == null || now.size() != before.size()) {
					received.put(world, now);
					if (!now.isEmpty() && !world.isCircular() && world != root && world != registry.epistemicUnion) {
						toCite.add(world);
					}
					for (DecWorld receiver : receiversOf.getOrDefault(world, List.of())) {
						if (queued.add(receiver)) {
							toReceive.add(receiver);
						}
					}
				}
			}
			boolean grew = false;
			EvaluationStats.mark("received read");
			registry.levelsRoundOver();
			eagerByPart.clear();
			for (DecWorld world : new ArrayList<>(toCite)) {
				toCite.remove(world);
				if (received.get(world) == lastRead.get(world)) {
					continue;
				}
				lastRead.put(world, received.get(world));
				Set<Triple> part = immediate.contains(world) ? Set.of() : registry.lazyPart(world, received.get(world));
				if (!part.isEmpty()) {
					// the worlds of the plain statements are what the reality gives this world and nothing else: they are made when something asks for them; the others are made now
					deferred.put(world, part);
					Set<Triple> now = eagerByPart.get(part);
					if (now == null) {
						now = new LinkedHashSet<>(received.get(world));
						now.removeAll(part);
						eagerByPart.put(part, now);
					}
					int made = registry.sharedMade();
					grew |= citeStatements(world, now);
					if (registry.sharedMade() != made) {
						// this world made occurrences that the others of its kind share: what is plain for them now is not what it was
						registry.levelsRoundOver();
						eagerByPart.clear();
					}
					continue;
				}
				deferred.remove(world);
				world.lazyLevel(null);
				grew |= citeStatements(world, received.get(world));
			}
			EvaluationStats.mark("cited");
			if (!grew && reality) {
				grew = applyReceivedByReality(root, received);
			}
			EvaluationStats.mark("byReality");
			absorbGrowth();
			if (!grew && toLink.isEmpty() && toReceive.isEmpty() && toCite.isEmpty()) {
				// the tree has stopped growing: a level that was deferred stays so only if what the tree finally gives it is still the plain citations of the reality
				boolean reopened = false;
				registry.levelsRoundOver();
				eagerByPart.clear();
				// the worlds that receive the same statements share the sets (one object for all of them): two sets are compared once, not once for each world
				Map<Set<Triple>, Map<Set<Triple>, Boolean>> compared = new java.util.IdentityHashMap<>();
				for (DecWorld world : new ArrayList<>(deferred.keySet())) {
					Set<Triple> part = registry.lazyPart(world, received.get(world));
					Set<Triple> before = deferred.get(world);
					if (!compared.computeIfAbsent(part, k -> new java.util.IdentityHashMap<>()).computeIfAbsent(before, k -> part.equals(before))) {
						deferred.remove(world);
						if (part.isEmpty()) {
							immediate.add(world);
							world.lazyLevel(null);
						}
						lastRead.remove(world);
						toCite.add(world);
						reopened = true;
					}
				}
				if (!reopened) {
					break;
				}
			}
		}
		deferred.forEach((world, part) -> {
			registry.deferLevel(world);
			lazyPlain.put(world, part);
		});
		deferred.clear();
	}

	/** Makes the worlds a world cites by some of the statements it receives. */
	private boolean citeStatements(DecWorld world, Collection<Triple> statements) {
		Node owner = registry.ownerOf(world);
		List<WorldRegistry.Found> found = new ArrayList<>();
		for (Triple t : statements) {
			for (Citation citation : registry.citations.of(t, owner)) {
				found.add(new WorldRegistry.Found(t, citation));
			}
		}
		List<DecWorld> created = new ArrayList<>();
		boolean grew = registry.cite(world, found, true, created);
		for (DecWorld child : created) {
			registry.expand(child);
		}
		return grew;
	}

	/**
	 * Makes the children of a world whose level was deferred, as the fixed point would have made them, and what lies below them that cannot wait: the worlds the level cites are linked to the
	 * world, to the shared worlds above it and to each other, and what they receive and cite is read to the fixed point. A level below that is only what the reality gives is deferred in its
	 * turn. Called by {@link LazyLevel#build} with the registry's lock held.
	 *
	 * @param world the world whose children are made
	 * @return the occurrences made, with the ones below them that are built
	 */
	List<DecWorld> buildLevel(DecWorld world) {
		registry.pendingNew.clear();
		registry.pendingLink.clear();
		registry.pendingOwn.clear();
		// the worlds the context had before (the ones it cites by what it declares or receives from a world it depends on) keep what they were linked with
		Set<DecWorld> before = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		before.addAll(world.descendants());
		boolean grew = citeStatements(world, lazyPlain.getOrDefault(world, Set.of()));
		absorbGrowth();
		if (grew) {
			toLink.add(world);
		}
		fixedPoint(applied, false);
		// the occurrences this level made: the ones below the world whose context is the world or one of them (an occurrence that other contexts share belongs to the one that made it)
		List<DecWorld> made = new ArrayList<>();
		Set<DecWorld> inside = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		inside.add(world);
		for (DecWorld below : world.descendants()) {
			if (inside.contains(below.context())) {
				inside.add(below);
				if (!before.contains(below)) {
					made.add(below);
				}
			}
		}
		// their donors in the order a linking from nothing gives them
		made.forEach(DecWorld::resetDonors);
		Set<DecWorld> fresh = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		fresh.addAll(made);
		WorldLinks.linkBelow(world, fresh, registry.epistemicUnion, registry.cap());
		return made;
	}

	/**
	 * The statements that the level of a world that is not built is made of.
	 *
	 * @param world a world of the tree
	 * @return the plain statements the level is made of, or null when the world has no level that is not built; read with the lock of the levels held
	 */
	Set<Triple> lazyPlainOf(DecWorld world) {
		return lazyPlain.get(world);
	}

	/**
	 * What a world receives of the citing statements, as the fixed point left it.
	 *
	 * @param world a world of the tree
	 * @return the statements, empty when it receives none or is not known
	 */
	Set<Triple> receivedOf(DecWorld world) {
		return received.getOrDefault(world, Set.of());
	}

	/** The statements a world declares that cite a world and that it hands on, as the fixed point left them. */
	List<Triple> handedOn(DecWorld world) {
		return own.getOrDefault(world, List.of());
	}

	/** The statements a world declares that cite a world and that it hands on, read once for every graph when the world is a named graph without opaque reifications. */
	private List<Triple> ownOf(DecWorld world) {
		// which citations of a world without a name a world hands on depends on whether it gives to its context: the graphs are read once for each of the two
		return world.kind() == DecWorld.Kind.NAMED && !world.hasOpaqueReifications()
			? (Permeation.givesToContext(world) ? givenByGivingGraph : givenByGraph).computeIfAbsent(world.declared(), g -> citingStatementsOf(world)) : citingStatementsOf(world);
	}

	/**
	 * The citing statements a world receives from its donors now: the ones they give and the ones they receive. The same parts give the same set, so
	 * the worlds that receive the same share it.
	 */
	private Set<Triple> receivedBy(DecWorld world, Map<DecWorld, List<Triple>> own, Map<DecWorld, Set<Triple>> received) {
		List<Collection<Triple>> parts = new ArrayList<>();
		for (DecWorld donor : world.donors()) {
			List<Triple> given = own.get(donor);
			if (given != null && !given.isEmpty()) {
				parts.add(given);
			}
			Set<Triple> passed = received.get(donor);
			if (passed != null && !passed.isEmpty()) {
				// what a world keeps apart does not permeate, whether it wrote it or received it: the same rule for both
				parts.add(passedOn(donor, passed));
			}
		}
		if (parts.isEmpty()) {
			return Set.of();
		}
		if (parts.size() == 1 && parts.get(0) instanceof Set<Triple> single) {
			return single;
		}
		return unions.computeIfAbsent(new Parts(parts.toArray()), k -> {
			Set<Triple> all = new HashSet<>();
			parts.forEach(all::addAll);
			return all;
		});
	}

	/**
	 * What a donor gives of the citing statements it received: the ones it does not keep apart. The set itself when it keeps none apart, which is what lets the worlds
	 * that receive the same share the same union; else a set made once for the donor and the set.
	 */
	private Set<Triple> passedOn(DecWorld donor, Set<Triple> passed) {
		Object[] known = passedBy.get(donor);
		if (known != null && known[0] == passed) {
			// the worlds that a donor gives to ask the same: what it hands on is read once for the set (a conjecture gives its whole level the reality it received)
			@SuppressWarnings("unchecked")
			Set<Triple> again = (Set<Triple>) known[1];
			return again;
		}
		Set<Triple> handed = passedOnNow(donor, passed);
		passedBy.put(donor, new Object[] { passed, handed });
		return handed;
	}

	private Set<Triple> passedOnNow(DecWorld donor, Set<Triple> passed) {
		Set<Triple> kept = null;
		for (Triple t : passed) {
			if (Permeation.isKeptApart(t, donor, declarations)) {
				if (kept == null) {
					kept = new HashSet<>();
				}
				kept.add(t);
			}
		}
		if (kept == null) {
			return passed;
		}
		Set<Triple> rest = new HashSet<>(passed);
		rest.removeAll(kept);
		return rest;
	}

	/**
	 * Reads as declared the attributions that the reality receives from the worlds that give to it (principle of the user of
	 * 2026-11-27: what the reality holds, written, derived or received, counts as written): a world cited by an epistemic or shared world is a
	 * world of the reality, with the type the attribution gives it, as if the reality declared the statement. It is read here, with the
	 * declared statements the donors hold, so that no second pass of the evaluation is needed for them ({@link Discovery} writes only what
	 * the inference derived). The reification a statement cites is read in the graph of the donor that describes it, since the reality does not
	 * hold its components. What closes a circle is not read ({@link #closesCircle}): that is the stop at the first loop.
	 *
	 * @param root the reality
	 * @param received what every world receives ({@link #receivedCitations})
	 * @return whether the tree grew
	 */
	private boolean applyReceivedByReality(DecWorld root, Map<DecWorld, Set<Triple>> received) {
		List<DecWorld> readers = new ArrayList<>();
		readers.add(root);
		if (registry.epistemicUnion != null) {
			readers.add(registry.epistemicUnion);
		}
		Set<Triple> statements = new LinkedHashSet<>();
		for (DecWorld reader : readers) {
			statements.addAll(received.getOrDefault(reader, Set.of()));
		}
		List<WorldRegistry.Found> found = new ArrayList<>();
		for (Triple t : statements) {
			if (root.declared().contains(t)) {
				continue;
			}
			Node owner = registry.named.entrySet().stream().filter(graph -> graph.getValue().contains(t)).map(graph -> registry.aliases.canon(graph.getKey())).findFirst()
				.orElse(Citations.REALITY_OWNER);
			for (Citation citation : registry.citations.of(t, owner)) {
				found.add(new WorldRegistry.Found(t, citation));
				registry.readByReality.add(t);
			}
		}
		for (WorldRegistry.Found f : found) {
			DecWorld known = root.children().get(f.citation().key());
			if (known != null && !known.isCited()) {
				known.markCited();
				registry.pendingLink.add(root);
			}
		}
		List<DecWorld> created = new ArrayList<>();
		boolean grew = registry.cite(root, found, false, created);
		for (DecWorld child : created) {
			registry.expand(child);
		}
		return grew;
	}

	/** A list of statements that make up what a world receives, compared by reference: the same lists and sets, in the same order, give the same union. */
	private static final class Parts {
		private final Object[] parts;
		private final int hash;

		Parts(Object[] parts) {
			this.parts = parts;
			int h = 1;
			for (Object part : parts) {
				h = h * 31 + System.identityHashCode(part);
			}
			this.hash = h;
		}

		@Override
		public int hashCode() {
			return hash;
		}

		@Override
		public boolean equals(Object other) {
			if (!(other instanceof Parts that) || that.parts.length != parts.length) {
				return false;
			}
			for (int i = 0; i < parts.length; i++) {
				if (parts[i] != that.parts[i]) {
					return false;
				}
			}
			return true;
		}
	}

	/** The statements a world declares that cite a world and that it hands on: not kept apart and not trivial. */
	private List<Triple> citingStatementsOf(DecWorld world) {
		List<Triple> given = new ArrayList<>();
		world.declared().find().forEachRemaining(t -> {
			if (!Permeation.isKeptApart(t, world, declarations) && registry.citations.isCitingShape(t)) {
				given.add(t);
			}
		});
		return given;
	}
}
