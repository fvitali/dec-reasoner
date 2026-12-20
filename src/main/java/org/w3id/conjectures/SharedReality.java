/*
 * SharedReality.java - the switch of the layered cores: the reality is closed once and the worlds that receive it read it by reference.
 */
package org.w3id.conjectures;

/**
 * The switch {@value #PROPERTY} of the closure of the worlds as layers over the closed reality. {@code true} (the default): a world that receives the reality reads it as a layer
 * that is shared and never copied, and closes only what it adds ({@link RdfsClosure} for the RDFS reasoner, whatever the number of runs asked of the backend, because the closure of
 * a union is the union of the closures under the same schema, docs/paper/progetto-realta-condivisa.md); {@code false}: the closure of every world as before (the backend runs on a
 * copy of the whole content); {@code verify}: both, and the answers are compared, a difference is an error. Read at every closure, so a test can change it.
 *
 * <p>No state. Used by {@link BackendClosure} and {@link Permeation}.
 */
final class SharedReality {
	/** The system property that chooses the mode. */
	static final String PROPERTY = "dec.opt.sharedReality";

	/** How the closure of a world is made. */
	enum Mode {
		/** As before: the backend runs on the whole content of every world. */
		OFF,
		/** The layered cores. */
		ON,
		/** Layered and as before, compared. */
		VERIFY
	}

	/** How many worlds were told that their core is layers over the reality's core, for the tests and the measures. */
	static final java.util.concurrent.atomic.AtomicLong LAYERED_WORLDS = new java.util.concurrent.atomic.AtomicLong();

	private SharedReality() {
	}

	/**
	 * The mode asked for.
	 *
	 * @return {@link Mode#ON} unless the property is {@code false} or {@code verify}
	 */
	static Mode mode() {
		String value = System.getProperty(PROPERTY);
		if ("false".equalsIgnoreCase(value)) {
			return Mode.OFF;
		}
		return "verify".equalsIgnoreCase(value) ? Mode.VERIFY : Mode.ON;
	}

	/**
	 * Whether the layered cores are used.
	 *
	 * @return true unless the mode is {@link Mode#OFF}
	 */
	static boolean enabled() {
		return mode() != Mode.OFF;
	}
}
