/*
 * SPDX-License-Identifier: MIT
 * SharedLevels.java - the levels of controls of the subtrees that are the same, made once.
 */
package org.w3id.conjectures;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The memory of the levels of controls of {@link WorldControls}, by what a level is a function of (step 2 of {@code docs/paper/progetto-controparti-condivise.md}, section 7 of it for the proof).
 * A world cited in many contexts is as many occurrences, and a congetturale that receives the reality repeats inside itself, and inside each counterpart it has, the whole reality: the
 * containers are tens of thousands and the distinct ones a few hundred. The comparisons of the worlds of a container are a function of the members of the level and of how they give
 * to each other ({@link WorldControls#levelKey}, which says what is in the key), so the pairs of a level are examined once for each key; the pairs that wrote something ({@link #keep}) are
 * the ones that the other containers with the same key write again, each about its own worlds and with its own names. Nothing else is shared: the tree, the names and the order in which
 * the qualifications are written are what they were, because the pairs that write nothing write nothing in every container of the key.
 *
 * <p>The switch is the system property {@value #PROPERTY}: {@code true} (the default) shares, {@code false} compares every pair of every level as before (the reference of the differential
 * tests), {@code verify} compares every pair and checks that what each level writes is what the key remembers, and fails when it is not (the check of the key). Read when the controls are made.
 *
 * <p>State: the pairs of each key of the evaluation; used by the thread of the controls only.
 */
final class SharedLevels {
	/** The system property of the switch: {@code true}, {@code false} or {@code verify}. */
	static final String PROPERTY = "dec.opt.sharedCounterparts";
	/** A pair that wrote something with a shared pair check ({@link WorldControls}). */
	static final int SHARED_PAIR = 1;
	/** A pair that wrote something with the comparison. */
	static final int COMPARED = 2;

	/** How the levels are shared. */
	enum Mode {
		/** Every pair of every level is compared. */
		OFF,
		/** A level whose key was seen is not compared again: the pairs that wrote something are written again. */
		ON,
		/** Every pair is compared and checked against what the key remembers. */
		VERIFY
	}

	private final Mode mode;
	private final Map<List<Object>, int[]> pairs = new HashMap<>();

	SharedLevels() {
		this(modeFromProperty());
	}

	SharedLevels(Mode mode) {
		this.mode = mode;
	}

	/** @return the mode the property says: on unless it is {@code false}, or {@code verify} */
	static Mode modeFromProperty() {
		String value = System.getProperty(PROPERTY, "true").trim();
		return "false".equalsIgnoreCase(value) ? Mode.OFF : "verify".equalsIgnoreCase(value) ? Mode.VERIFY : Mode.ON;
	}

	/** @return how the levels are shared */
	Mode mode() {
		return mode;
	}

	/**
	 * What the level with a key wrote when it was compared.
	 *
	 * @param key the key of the level ({@link WorldControls#levelKey})
	 * @return the pairs that wrote something, three integers for each (the position of the first world, of the second, the kinds of what was written), or null if the key is new
	 */
	int[] find(List<Object> key) {
		return pairs.get(key);
	}

	/**
	 * Remembers what a level wrote.
	 *
	 * @param key the key of the level
	 * @param written the pairs that wrote something, as {@link #find} gives them
	 */
	void keep(List<Object> key, int[] written) {
		pairs.put(key, written);
	}

	/** @return the number of distinct keys seen */
	int size() {
		return pairs.size();
	}
}
