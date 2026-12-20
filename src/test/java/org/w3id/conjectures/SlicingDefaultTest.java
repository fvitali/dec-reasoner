/*
 * SPDX-License-Identifier: MIT
 * SlicingDefaultTest.java - the automatic slicing is on by default and only {@code dec.opt.slicing=false} turns it off.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The default of the master switch of the slicing, read at each closure: unset or any value but false is on, false (in any case) is off. */
class SlicingDefaultTest {
	private String saved;

	@BeforeEach
	void save() {
		saved = System.getProperty(Slicing.PROPERTY);
	}

	@AfterEach
	void restore() {
		if (saved == null) {
			System.clearProperty(Slicing.PROPERTY);
		} else {
			System.setProperty(Slicing.PROPERTY, saved);
		}
	}

	@Test
	void unsetMeansOn() {
		System.clearProperty(Slicing.PROPERTY);
		assertTrue(Slicing.enabled());
	}

	@Test
	void trueMeansOn() {
		System.setProperty(Slicing.PROPERTY, "true");
		assertTrue(Slicing.enabled());
	}

	@Test
	void falseMeansOffInAnyCase() {
		System.setProperty(Slicing.PROPERTY, "false");
		assertFalse(Slicing.enabled());
		System.setProperty(Slicing.PROPERTY, "False");
		assertFalse(Slicing.enabled());
	}
}
