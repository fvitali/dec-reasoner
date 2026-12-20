/*
 * SPDX-License-Identifier: MIT
 * IdentityReduceWorlds.java - random worlds with enumerations and identities of their members, and the comparison of the cut with and without the reduction of the identities.
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.RDFSRuleReasonerFactory;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * Support of {@link IdentityReduceDifferentialTest} and of the random run {@link IdentityReduceFuzzMain}. {@link #parts} makes a world (a schema and some data) with enumerations of one or two
 * members, {@code owl:hasValue}, {@code owl:allValuesFrom}, domain, range, a functional property, a disjointness, an equivalence with an enumeration, individuals with types and relations, and identities
 * (the member and a new individual in both directions, an empty witness {@code _:w owl:sameAs m} and {@code m owl:sameAs _:w} with statements on it, a chain of two nodes of no term that ends in the
 * member, an individual and a member, two members, {@code owl:differentFrom}, individuals); the existential restrictions are left out unless {@code dec.test.identityReduce.existentials} (they run Jena's
 * Mini and Full out of memory, as {@link SliceLinksCostDifferentialTest} says). {@link #check} compares, with {@link SliceLinks#identityReduce} off and on, the verdict of the cut validation against Jena's, the
 * groups of {@link Slicing#groups} and the slices of {@link Slicing#plan}: the answers with the reduction must be the ones without it, or coarser (the groups with it are unions of the groups without it).
 */
final class IdentityReduceWorlds {
	static final String[] PROFILES = { RDFSRuleReasonerFactory.URI, SlicingKit.PROFILES[0], SlicingKit.PROFILES[1], SlicingKit.PROFILES[2] };
	static final String[] NAMES = { "RDFS", "Micro", "Mini", "Full" };

	private IdentityReduceWorlds() {
	}

	static String[] gen(long seed) {
		Random r = new Random(seed);
		StringBuilder a = new StringBuilder();
		StringBuilder b = new StringBuilder();
		int enums = 1 + r.nextInt(2);
		int members = 4;
		for (int k = 0; k < enums; k++) {
			int n = 1 + r.nextInt(2);
			a.append("ex:E").append(k).append(" owl:oneOf ( ");
			for (int j = 0; j < n; j++) {
				a.append("ex:m").append((k + j) % members).append(' ');
			}
			a.append(") . ");
		}
		for (int c = 0; c < 4; c++) {
			if (r.nextInt(3) == 0) {
				a.append("ex:C").append(c).append(" rdfs:subClassOf ex:C").append(r.nextInt(4)).append(" . ");
			}
		}
		if (r.nextInt(3) == 0) {
			a.append("ex:C").append(r.nextInt(4)).append(" owl:disjointWith ex:C").append(r.nextInt(4)).append(" . ");
		}
		if (r.nextBoolean()) {
			a.append("ex:p0 rdfs:range ex:E").append(r.nextInt(enums)).append(" . ");
		}
		if (r.nextInt(3) == 0) {
			a.append("ex:p1 a owl:FunctionalProperty . ");
		}
		if (r.nextInt(3) == 0) {
			a.append("ex:p2 rdfs:domain ex:C").append(r.nextInt(4)).append(" . ");
		}
		if (r.nextInt(3) == 0) {
			a.append("ex:R0 a owl:Restriction ; owl:onProperty ex:p").append(r.nextInt(3)).append(" ; owl:hasValue ex:m").append(r.nextInt(members)).append(" . ex:C").append(r.nextInt(4)).append(" rdfs:subClassOf ex:R0 . ");
		}
		if (r.nextInt(4) == 0) {
			a.append("ex:R1 a owl:Restriction ; owl:onProperty ex:p").append(r.nextInt(3)).append(" ; owl:allValuesFrom ex:C").append(r.nextInt(4)).append(" . ex:C").append(r.nextInt(4)).append(" rdfs:subClassOf ex:R1 . ");
		}
		if (r.nextInt(4) == 0 && Boolean.getBoolean("dec.test.identityReduce.existentials")) {
			a.append("ex:R2 a owl:Restriction ; owl:onProperty ex:p").append(r.nextInt(3)).append(" ; owl:someValuesFrom ex:E").append(r.nextInt(enums)).append(" . ex:C").append(r.nextInt(4)).append(" rdfs:subClassOf ex:R2 . ");
		}
		if (r.nextInt(5) == 0) {
			a.append("ex:C").append(r.nextInt(4)).append(" owl:equivalentClass ex:E").append(r.nextInt(enums)).append(" . ");
		}
		// data
		int individuals = 4 + r.nextInt(4);
		for (int i = 0; i < individuals; i++) {
			if (r.nextInt(3) > 0) {
				b.append("ex:i").append(i).append(" a ex:C").append(r.nextInt(4)).append(" . ");
			}
			for (int s = 0; s < 1 + r.nextInt(3); s++) {
				String object = r.nextInt(3) == 0 ? "ex:m" + r.nextInt(members) : "ex:i" + r.nextInt(individuals);
				b.append("ex:i").append(i).append(" ex:p").append(r.nextInt(3)).append(' ').append(object).append(" . ");
			}
		}
		for (int m = 0; m < members; m++) {
			if (r.nextInt(3) == 0) {
				b.append("ex:m").append(m).append(" ex:p").append(r.nextInt(3)).append(" ex:i").append(r.nextInt(individuals)).append(" . ");
			}
		}
		// identities of the members and of other individuals
		int ids = 1 + r.nextInt(5);
		for (int k = 0; k < ids; k++) {
			String m = "ex:m" + r.nextInt(members);
			switch (r.nextInt(8)) {
				case 0 -> b.append(m).append(" owl:sameAs ex:u").append(r.nextInt(3)).append(" . ");
				case 1 -> b.append("ex:u").append(r.nextInt(3)).append(" owl:sameAs ").append(m).append(" . ");
				case 2 -> {
					int w = r.nextInt(3);
					b.append("_:w").append(w).append(" owl:sameAs ").append(m).append(" . ").append(m).append(" owl:sameAs _:w").append(w).append(" . ");
					b.append("_:w").append(w).append(" ex:p").append(r.nextInt(3)).append(" ex:i").append(r.nextInt(individuals)).append(" . ");
				}
				case 3 -> b.append("ex:u0 owl:sameAs ex:u1 . ex:u1 owl:sameAs ").append(m).append(" . ");
				case 4 -> b.append("ex:i").append(r.nextInt(individuals)).append(" owl:sameAs ").append(m).append(" . ");
				case 5 -> b.append("ex:i").append(r.nextInt(individuals)).append(" owl:differentFrom ex:i").append(r.nextInt(individuals)).append(" . ");
				case 6 -> b.append("ex:m").append(r.nextInt(members)).append(" owl:sameAs ex:m").append(r.nextInt(members)).append(" . ");
				default -> b.append("ex:i").append(r.nextInt(individuals)).append(" owl:sameAs ex:i").append(r.nextInt(individuals)).append(" . ");
			}
		}
		return new String[] { a.toString(), b.toString() };
	}


	/** The two parts of the world of a seed: the schema and the data, as graphs. */
	static List<Graph> parts(long seed) {
		String[] world = gen(seed);
		return List.of(SlicingKit.parse(world[0]), SlicingKit.parse(world[1]));
	}

	static Graph union(Graph x, Graph y) {
		Graph out = GraphFactory.createDefaultGraph();
		x.find().forEachRemaining(out::add);
		y.find().forEachRemaining(out::add);
		return out;
	}

	/** The union of the parts as the validation gets it: the closures of the parts without the axioms of the backend when {@code closed}, else the parts as they are. */
	static Graph input(Reasoner backend, List<Graph> parts, boolean closed) {
		if (!closed) {
			return union(parts.get(0), parts.get(1));
		}
		Graph axioms = SlicingKit.closure(backend, GraphFactory.createDefaultGraph());
		Graph out = GraphFactory.createDefaultGraph();
		for (Graph part : parts) {
			SlicingKit.closure(backend, part).find().filterDrop(axioms::contains).forEachRemaining(out::add);
		}
		return out;
	}

	/** The settings of {@link SliceLinksCostDifferentialTest}: the slicing on, groups and slices for graphs of some twenty statements. */
	static void settings() {
		SlicingKit.init();
		System.setProperty(Slicing.MAX_SLICE_PROPERTY, "0");
		System.setProperty(Slicing.SLICES_PROPERTY, "4");
	}

	static void restore() {
		SliceLinks.identityReduce = true;
		SliceLinks.reduceMutant = 0;
		SlicingKit.reset();
		System.clearProperty(Slicing.SLICES_PROPERTY);
		System.clearProperty(Slicing.MAX_SLICE_PROPERTY);
	}

	/** The groups of {@link Slicing#groups} (the schema and the groups as sets), or why not cut; null if Jena does not settle on the part. */
	static Slicing.Grouped groupsOf(Graph input, Reasoner backend) {
		try {
			return Slicing.groups(input, backend);
		} catch (RuntimeException | StackOverflowError e) {
			return null;
		}
	}

	/** The index of the group of each statement, or null if the union was not cut. */
	private static Map<Triple, Integer> indexOf(Slicing.Grouped grouped) {
		if (grouped == null || grouped.why() != null) {
			return null;
		}
		Map<Triple, Integer> index = new HashMap<>();
		for (int i = 0; i < grouped.groups().size(); i++) {
			for (Triple t : grouped.groups().get(i)) {
				index.put(t, i);
			}
		}
		return index;
	}

	/**
	 * Whether the groups with the reduction are the groups without it or unions of them: the same schema, and the statements of each group without it are in one group with it.
	 *
	 * @return null if they are, else what differs
	 */
	static String notFiner(Slicing.Grouped without, Slicing.Grouped with) {
		if (without == null || with == null) {
			return without == with ? null : "Jena settles on one and not on the other";
		}
		if (without.why() != null) {
			return null; // refused without it: with it, cut or refused, is not a loss
		}
		if (with.why() != null) {
			return "cut without the reduction, refused with it: " + with.why();
		}
		if (!new HashSet<>(without.schema()).equals(new HashSet<>(with.schema()))) {
			return "the schema differs";
		}
		Map<Triple, Integer> after = indexOf(with);
		for (List<Triple> group : without.groups()) {
			Set<Integer> where = new HashSet<>();
			for (Triple t : group) {
				where.add(after.get(t));
			}
			if (where.size() > 1) {
				return "a group without the reduction is in " + where.size() + " groups with it (finer)";
			}
		}
		return null;
	}

	/** The slices of {@link Slicing#plan}, as sets: null when the closure is not cut or Jena does not settle. */
	static Slicing.Plan planOf(Graph input, Reasoner backend) {
		try {
			return Slicing.plan(input, backend);
		} catch (RuntimeException | StackOverflowError e) {
			return null;
		}
	}

	static String slicesDiffer(Slicing.Plan without, Slicing.Plan with) {
		if (without == null) {
			return null;
		}
		if (with == null) {
			return "the closure is cut in slices without the reduction, and not with it";
		}
		Set<Set<Triple>> a = new HashSet<>();
		without.slices().forEach(slice -> a.add(slice.find().toSet()));
		Set<Set<Triple>> b = new HashSet<>();
		with.slices().forEach(slice -> b.add(slice.find().toSet()));
		if (a.equals(b) && without.schema().find().toSet().equals(with.schema().find().toSet())) {
			return null;
		}
		return with.groups() <= without.groups() && with.biggest() >= without.biggest() ? null : "slices differ and the groups are not coarser: " + without.groups() + "/" + without.biggest() + " groups/biggest without, " + with.groups() + "/" + with.biggest() + " with";
	}

	/** What {@link #check} counts, for the report of a run. */
	static final class Tally {
		int verdicts;
		int cutValidations;
		int groupsCompared;
		int groupsCut;
		int slicesCompared;
		int slicesCut;
		int jenaFailures;

		@Override
		public String toString() {
			return "verdicts " + verdicts + " (cut " + cutValidations + "), groups " + groupsCompared + " (cut " + groupsCut + "), slices " + slicesCompared + " (cut " + slicesCut + "), Jena failures " + jenaFailures
				+ ", components reduced " + SliceLinks.REDUCE_DROPPED.get() + ", kept because an environment reads the term " + SliceLinks.REDUCE_BLOCKED.get();
		}
	}

	/**
	 * Compares the world of a seed with the reduction off and on, for the given profiles, raw and closed.
	 *
	 * @param seed the seed of the world
	 * @param profiles the indexes in {@link #PROFILES}
	 * @param verdict whether to compare the verdict of the cut validation against Jena's (not for RDFS)
	 * @param groups whether to compare the groups and the slices of the closure
	 * @param tally what was compared
	 * @return the differences, one line each
	 */
	static List<String> check(long seed, int[] profiles, boolean verdict, boolean groups, Tally tally) {
		List<String> bad = new ArrayList<>();
		String[] world = gen(seed);
		for (int p : profiles) {
			for (int mode = 0; mode < 2; mode++) {
				boolean closed = mode == 1;
				String key = "seed " + seed + " " + NAMES[p] + (closed ? " closed" : " raw");
				if (verdict && p > 0) {
					String without;
					String with;
					try {
						SliceLinks.identityReduce = false;
						without = SlicingKit.one(PROFILES[p], SlicingKit.parse(world[0]), SlicingKit.parse(world[1]), closed);
						SliceLinks.identityReduce = true;
						with = SlicingKit.one(PROFILES[p], SlicingKit.parse(world[0]), SlicingKit.parse(world[1]), closed);
					} catch (RuntimeException | StackOverflowError e) {
						tally.jenaFailures++;
						continue;
					}
					if (!with.startsWith("jena-exception") && !without.startsWith("jena-exception")) {
						tally.verdicts++;
						tally.cutValidations += with.startsWith("agree") ? 1 : 0;
						if (with.startsWith("DIFF") && !without.startsWith("DIFF")) {
							bad.add(key + ": verdict with the reduction differs from Jena's, not without it: with=" + with + " without=" + without + " A: " + world[0] + " B: " + world[1]);
						}
						if (without.startsWith("agree") && !with.startsWith("agree")) {
							bad.add(key + ": the validation is cut without the reduction and not with it: with=" + with);
						}
					}
				}
				if (groups) {
					try {
						Reasoner backend = BaseReasoners.create(PROFILES[p], null, false);
						List<Graph> parts = parts(seed);
						Graph input = input(backend, parts, closed);
						SliceLinks.identityReduce = false;
						Slicing.Grouped without = groupsOf(input, backend);
						Slicing.Plan planWithout = closed ? null : planOf(input, backend);
						SliceLinks.identityReduce = true;
						Slicing.Grouped with = groupsOf(input, backend);
						Slicing.Plan planWith = closed ? null : planOf(input, backend);
						tally.groupsCompared++;
						tally.groupsCut += without != null && without.why() == null ? 1 : 0;
						String finer = notFiner(without, with);
						if (finer != null) {
							bad.add(key + ": groups: " + finer);
						}
						if (!closed) {
							tally.slicesCompared++;
							tally.slicesCut += planWithout != null ? 1 : 0;
							String differ = slicesDiffer(planWithout, planWith);
							if (differ != null) {
								bad.add(key + ": slices: " + differ);
							}
						}
					} catch (RuntimeException | StackOverflowError e) {
						tally.jenaFailures++; // Jena does not settle on a part
					}
				}
			}
		}
		SliceLinks.identityReduce = true;
		return bad;
	}
}
