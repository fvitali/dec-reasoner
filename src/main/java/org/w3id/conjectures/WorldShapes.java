/*
 * SPDX-License-Identifier: MIT
 * WorldShapes.java - the kinds of the worlds of a level and of their pairs, which the shared levels of the controls between worlds are keyed by.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;

import org.w3id.conjectures.WorldControls.Level;

/**
 * The kind of each world of a level and the kind of each of their pairs, for {@link SharedLevels} and for the pairs of the same kind that {@link WorldControls} compares once. Working part of
 * {@link WorldControls}, split from it to keep each file short. State: the ids given to the kinds, signatures and contents found so far, for one evaluation; not thread safe.
 */
final class WorldShapes {
	private final WorldControls controls;
	private final boolean shaclOn;
	private final Set<Node> askedWorlds;
	private final PairMemo memo;
	private final OwlControl owl;
	private final boolean everyWorld;
	private final boolean closedForOn;
	/** The ids of the kinds of the worlds of a level ({@link #shapeOf}), given as they are found. */
	private final Map<List<Object>, Integer> kindIds = new HashMap<>();
	/** The ids of the worlds of a level with everything that gives to them, for the key of the whole level. */
	private final Map<List<Object>, Integer> wholeIds = new HashMap<>();
	/** The ids of the signatures of the cut of the levels ({@link PairMemo.Signature}). */
	private final Map<PairMemo.Signature, Integer> signatureIds = new HashMap<>();

	/**
	 * Creates the kinds of one evaluation.
	 *
	 * @param controls the controls of the evaluation, which tell what a world holds of its own and which worlds it clashes with
	 * @param shaclOn whether the SHACL validation is on
	 * @param askedWorlds the worlds whose control was asked for by name
	 * @param memo the verdicts made once for the pairs, which also give the ids of the contents
	 * @param owl the OWL control
	 * @param everyWorld whether the OWL control of every world is asked
	 * @param closedForOn whether the closed values are compared
	 */
	WorldShapes(WorldControls controls, boolean shaclOn, Set<Node> askedWorlds, PairMemo memo, OwlControl owl, boolean everyWorld, boolean closedForOn) {
		this.controls = controls;
		this.shaclOn = shaclOn;
		this.askedWorlds = askedWorlds;
		this.memo = memo;
		this.owl = owl;
		this.everyWorld = everyWorld;
		this.closedForOn = closedForOn;
	}

	/**
	 * Everything a pair of a level is decided by besides the level as a whole: the kind of each of the two worlds ({@link #shapeOf}), whether each gives to the other, to the context, or
	 * receives from it, and the signature of the cut of the level ({@link PairMemo.Signature}). What the comparison of a pair writes is a function of these, so two pairs of the same
	 * kind, in any levels, write the same, each about its own worlds.
	 */
	record PairClass(int first, int second, int context, int signature, int relations) {
	}

	/**
	 * The levels with a key and the kinds of their worlds, for {@link SharedLevels} and the pairs of the same kind.
	 *
	 * @param key what the whole level is a function of
	 * @param kinds the kind of each member for the pairs (the context by what the pair reads of it)
	 * @param donors for each member, the positions of the members that give to it
	 */
	record Shape(List<Object> key, int[] kinds, java.util.BitSet[] donors, boolean[] receivesContext, boolean[] mayClash, DecWorld context, boolean upToBlanks) {
	}

	/**
	 * The kind of a pair. The container enters the decisions of a pair of two of its children only through whether its closure is valid, which is asked when one of them may clash and
	 * receives it, and through who gives to whom: its content is not part of the kind, so that the pairs of the same worlds are one kind in the containers that hold them.
	 */
	PairClass kindOf(Shape shape, int signature, int i, int j) {
		java.util.BitSet[] donors = shape.donors();
		int relations = (donors[j].get(i) ? 1 : 0) | (donors[i].get(j) ? 2 : 0) | (donors[i].get(0) ? 4 : 0) | (donors[j].get(0) ? 8 : 0) | (donors[0].get(i) ? 16 : 0) | (donors[0].get(j) ? 32 : 0);
		int context = i == 0 ? -1 : (everyWorld && (shape.receivesContext()[i] || shape.receivesContext()[j]) && (shape.mayClash()[i] || shape.mayClash()[j])) ? (owl.validCore(shape.context()) ? 1 : 0) : -2;
		return new PairClass(shape.kinds()[i], shape.kinds()[j], context, signature, relations);
	}

	/** Returns a small integer that stands for the signature, the same one each time the same signature is given. */
	int signatureId(PairMemo.Signature signature) {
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
	Shape shapeOf(Level level, boolean allowUpToBlanks) {
		DecWorld context = level.container();
		List<DecWorld> members = level.members();
		if (shaclOn || !askedWorlds.isEmpty()) {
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
			light.add(!closedForOn || world.hasType("shared") || sharedDonors.isEmpty() || controls.sharedClashes(world).isEmpty());
			if (i == 0 && closedForOn) {
				// a container that contradicts its own context by what it holds of its own is compared by that, not by its closure
				light.add(controls.contradictsItsContext(world));
			}
			// the members that give to it, by position, and the content of what gives to it that the comparisons read through it
			java.util.BitSet givers = new java.util.BitSet(n);
			long[] content = new long[world.donors().size()];
			long[] apart = new long[content.length];
			int k = 0;
			int apartCount = 0;
			for (DecWorld donor : world.donors()) {
				Integer at = position.get(donor);
				if (at != null && (i == 0 || !controls.isOwnChild(donor, world))) {
					givers.set(at);
				}
				long id = ((long) memo.graphId(donor.declared()) << 33) | ((long) memo.coreId(donor) << 1) | (donor == context ? 1 : 0);
				content[k++] = id;
				// what the context gives to its own children is not what this world holds of its own, so it is not in its kind
				if (donor != context && (i == 0 || owl.heldOfItsOwn(donor, controls.ownContext(world)))) {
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
}
