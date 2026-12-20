/*
 * SPDX-License-Identifier: MIT
 * IdentityReduceFuzzMain.java - the loop of the random worlds of IdentityReduceFuzzTest, in a JVM of its own.
 */
package org.w3id.conjectures;

/**
 * The loop of {@link IdentityReduceFuzzTest}: for each seed, {@link IdentityReduceWorlds#check} with the reduction of the identities off and on for the three OWL profiles (the verdict of the cut
 * validation against Jena's, the groups, the slices) and for RDFS (groups and slices); prints the differences (protocol of {@link FuzzSupervisor.Child}), which {@link FuzzSupervisor} reads, and a
 * line with the counts at the end. It runs in a JVM of its own so that a seed on which Jena does not stop is killed by the supervisor at its limit and skipped.
 */
public final class IdentityReduceFuzzMain {
	/** The first seed of a default run. */
	static final long FROM = 9_200_000L;
	/** The seeds of a default run. */
	static final int SEEDS = 150;

	private IdentityReduceFuzzMain() {
	}

	/**
	 * Run by {@link IdentityReduceFuzzTest} (through {@link FuzzSupervisor}) with the seeds from {@link FuzzSupervisor#FROM} to {@link FuzzSupervisor#TO} and the end {@link FuzzSupervisor#DEADLINE}.
	 *
	 * @param args none
	 */
	public static void main(String[] args) {
		IdentityReduceWorlds.settings();
		long from = Long.getLong(FuzzSupervisor.FROM, FROM);
		long to = Long.getLong(FuzzSupervisor.TO, from + SEEDS);
		long deadline = Long.getLong(FuzzSupervisor.DEADLINE, System.currentTimeMillis() + 150_000L);
		IdentityReduceWorlds.Tally tally = new IdentityReduceWorlds.Tally();
		int failures = 0;
		for (long seed = from; seed < to && System.currentTimeMillis() < deadline; seed++) {
			FuzzSupervisor.Child.begin(seed, null);
			int before = tally.groupsCut;
			for (String difference : IdentityReduceWorlds.check(seed, new int[] { 0, 1, 2, 3 }, true, true, tally)) {
				failures++;
				FuzzSupervisor.Child.difference(seed, difference);
			}
			FuzzSupervisor.Child.end(seed, true, tally.groupsCut - before);
		}
		System.out.println("IDENTITY-REDUCE-FUZZ seeds " + from + ".." + (to - 1) + ": " + tally);
		System.exit(failures == 0 ? 0 : 1);
	}
}
