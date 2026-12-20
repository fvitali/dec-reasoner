/*
 * SPDX-License-Identifier: MIT
 * SnapshotBuildTimeTest.java - the snapshot of the harness does not carry the time of the build.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;

import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.Test;
import org.w3id.conjectures.DecDataset;

/**
 * Two differential tests that evaluate the same data at different moments must not fail because a build rewrote
 * {@code build-info.properties} in between: the snapshot keeps the {@code dec:buildTime} statement, but not its value. Every other
 * statement, including {@code dec:buildVersion}, stays as the answer gives it.
 */
class SnapshotBuildTimeTest {
	private static Map<String, Set<String>> snapshotWithTime(String time) {
		DecDataset d = new DecDataset(null, false, false, 60000, Profile.I0.newReasoner(), "0");
		d.buildtime = time;
		UpdateExec.dataset(d).update(UpdateFactory.create(Harness.PREFIXES + "INSERT DATA { :knows a dec:epistemicPredicate . :a :p :b }")).execute();
		return HarnessFactories.wrap(d).snapshot();
	}

	@Test
	void twoBuildTimesGiveTheSameSnapshotWithTheStatementStillThere() {
		Map<String, Set<String>> early = snapshotWithTime("10 Dec 2026 10:10:32 CET");
		Map<String, Set<String>> late = snapshotWithTime("10 Dec 2026 10:17:50 CET");
		assertEquals(early, late);
		assertTrue(early.get("R").stream().anyMatch(row -> row.endsWith(" dec:buildTime <build time>")), "the statement is still there: " + early.get("R"));
		assertTrue(early.get("R").stream().anyMatch(row -> row.contains(" dec:buildVersion ")), "the version is not masked");
	}
}
