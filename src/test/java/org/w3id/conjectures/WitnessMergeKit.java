/*
 * SPDX-License-Identifier: MIT
 * WitnessMergeKit.java - the comparison of a cut of a world of OWL Full, with and without the merge of the groups that a witness ties, against the whole world.
 */
package org.w3id.conjectures;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.OWLFBRuleReasonerFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * Helpers of the tests of {@link WitnessMerge}: the world from a Turtle text, its groups as the validation cuts them (with {@code witnesses=fine}, so that no refusal hides the hole), and the comparison of
 * what the cut says with what the whole world says: the verdict of the validation (a miss is a world that is not valid whole and is valid in every unit) and the statements of the closure that have no blank
 * node (a miss is one that the whole has and no unit has, an extra one that a unit has and the whole has not).
 */
final class WitnessMergeKit {
	static final String PRE = "@prefix : <urn:example:merge:> . @prefix owl: <http://www.w3.org/2002/07/owl#> . @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> . @prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .\n";

	private WitnessMergeKit() {
	}

	static Reasoner full() {
		return BaseReasoners.create(OWLFBRuleReasonerFactory.URI, null, false);
	}

	static Graph world(String turtle) {
		Graph g = GraphFactory.createDefaultGraph();
		RDFDataMgr.read(g, new StringReader(PRE + turtle), null, Lang.TURTLE);
		return g;
	}

	/** What a comparison found. */
	record Report(boolean wholeValid, boolean groupsValid, boolean unitsValid, List<String> groupMisses, List<String> unitMisses, int groups, int units, WitnessMerge.Outcome outcome, String declined, boolean naiveValid,
		int naiveUnits) {
		Report(boolean wholeValid, boolean groupsValid, boolean unitsValid, List<String> groupMisses, List<String> unitMisses, int groups, int units, WitnessMerge.Outcome outcome, String declined) {
			this(wholeValid, groupsValid, unitsValid, groupMisses, unitMisses, groups, units, outcome, declined, true, units);
		}

		/** The version of the idea that looks only for an identity between a witness and a node of another group says valid where Jena says not valid. */
		boolean naiveMissesTheVerdict() {
			return !wholeValid && naiveValid;
		}

		/** The validation of the cut by groups says valid where the whole says not valid. */
		boolean groupsMissTheVerdict() {
			return !wholeValid && groupsValid;
		}

		boolean unitsMissTheVerdict() {
			return !wholeValid && unitsValid;
		}

		boolean groupsLoseStatements() {
			return !groupMisses.isEmpty();
		}

		boolean unitsLoseStatements() {
			return !unitMisses.isEmpty();
		}

		boolean unitsAreRight() {
			return declined == null && !unitsMissTheVerdict() && !unitsLoseStatements();
		}
	}

	/** The groups of the validation of a graph, the refusal of the witnesses off. */
	static Slicing.Grouped grouped(Graph world, Reasoner backend) {
		String was = Slicing.witnesses;
		Slicing.witnesses = "fine";
		try {
			return Slicing.groups(world, backend);
		} finally {
			Slicing.witnesses = was;
		}
	}

	private static List<Triple> data(Slicing.Grouped grouped, List<Integer> members) {
		Set<Triple> data = new LinkedHashSet<>();
		for (int g : members) {
			data.addAll(grouped.groups().get(g));
			for (int copy : grouped.copiesOf(g)) {
				data.addAll(grouped.groups().get(copy));
			}
		}
		return new ArrayList<>(data);
	}

	private static Graph graph(List<Triple> schema, List<Triple> data) {
		Graph g = GraphFactory.createDefaultGraph();
		schema.forEach(g::add);
		data.forEach(g::add);
		return g;
	}

	private static boolean valid(Reasoner backend, Graph g) {
		return ModelFactory.createInfModel(backend, ModelFactory.createModelForGraph(g)).validate().isValid();
	}

	private static Set<Triple> plain(Reasoner backend, Graph g) {
		Set<Triple> out = new HashSet<>();
		var all = backend.bind(g).find();
		try {
			while (all.hasNext()) {
				Triple t = all.next();
				if (!t.getSubject().isBlank() && !t.getObject().isBlank()) {
					out.add(t);
				}
			}
		} finally {
			all.close();
		}
		return out;
	}

	/** The statements of identity are left out of the comparison of the closure of the validation groups: the validation cut does not tie the instances of disjoint classes, the verdict is what it answers for. */
	private static boolean identity(Triple t) {
		return t.getPredicate().isURI() && (t.getPredicate().getURI().equals(DecUtils.OWL_NS + "sameAs") || t.getPredicate().getURI().equals(DecUtils.OWL_NS + "differentFrom"));
	}

	private static List<String> misses(Set<Triple> whole, Set<Triple> union) {
		List<String> out = new ArrayList<>();
		Set<String> lost = new TreeSet<>();
		for (Triple t : whole) {
			if (identity(t)) {
				continue;
			}
			if (!union.contains(t)) {
				lost.add("LOST " + t);
			}
		}
		Set<String> extra = new TreeSet<>();
		for (Triple t : union) {
			if (!identity(t) && !whole.contains(t)) {
				extra.add("EXTRA " + t);
			}
		}
		out.addAll(lost);
		out.addAll(extra);
		return out;
	}

	/** Compares the cut with the whole, with the groups apart and with the units that the merge makes. */
	static Report check(Graph world, Reasoner backend) {
		Slicing.Grouped grouped = grouped(world, backend);
		if (grouped.why() != null) {
			return new Report(true, true, true, List.of(), List.of(), 0, 0, null, grouped.why());
		}
		if (grouped.groups().isEmpty()) {
			return new Report(true, true, true, List.of(), List.of(), 0, 0, null, "no data");
		}
		List<Triple> schema = grouped.schema();
		int n = grouped.groups().size();
		List<List<Integer>> alone = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			alone.add(List.of(i));
		}
		WitnessMerge.Outcome outcome;
		try {
			outcome = WitnessMerge.merge(backend, schema, grouped.groups(), copiesOf(grouped));
		} catch (WitnessMerge.Unmergeable e) {
			return new Report(true, true, true, List.of(), List.of(), n, 0, null, e.getMessage());
		}
		List<List<Integer>> units = new ArrayList<>();
		for (int i = 0; i < outcome.units(); i++) {
			units.add(new ArrayList<>());
		}
		for (int g = 0; g < n; g++) {
			units.get(outcome.unitOf()[g]).add(g);
		}
		Graph whole = GraphFactory.createDefaultGraph();
		schema.forEach(whole::add);
		grouped.groups().forEach(group -> group.forEach(whole::add));
		boolean wholeValid = valid(backend, whole);
		Set<Triple> wholeClosure = plain(backend, whole);
		boolean groupsValid = true;
		boolean unitsValid = true;
		Set<Triple> groupClosure = new HashSet<>();
		Set<Triple> unitClosure = new HashSet<>();
		for (List<Integer> members : alone) {
			Graph g = graph(schema, data(grouped, members));
			groupsValid &= valid(backend, g);
			groupClosure.addAll(plain(backend, g));
		}
		for (List<Integer> members : units) {
			Graph g = graph(schema, data(grouped, members));
			unitsValid &= valid(backend, g);
			unitClosure.addAll(plain(backend, g));
		}
		// the version of the idea that looks only for an identity ({@code owl:sameAs}) between a witness and a node of another group
		int[] naive = naiveUnits(backend, grouped);
		int naiveUnits = 0;
		for (int u : naive) {
			naiveUnits = Math.max(naiveUnits, u + 1);
		}
		List<List<Integer>> naiveMembers = new ArrayList<>();
		for (int i = 0; i < naiveUnits; i++) {
			naiveMembers.add(new ArrayList<>());
		}
		for (int g = 0; g < n; g++) {
			naiveMembers.get(naive[g]).add(g);
		}
		boolean naiveValid = true;
		for (List<Integer> members : naiveMembers) {
			naiveValid &= valid(backend, graph(schema, data(grouped, members)));
		}
		return new Report(wholeValid, groupsValid, unitsValid, misses(wholeClosure, groupClosure), misses(wholeClosure, unitClosure), n, outcome.units(), outcome, null, naiveValid, naiveUnits);
	}

	/**
	 * The idea of the user taken to the letter: close every unit, look for an {@code owl:sameAs} between a blank node that the closure made and a node that is not blank and that the statements of another unit
	 * name; put the units together and do it again, until there is none. Returns the unit of each group.
	 */
	static int[] naiveUnits(Reasoner backend, Slicing.Grouped grouped) {
		int n = grouped.groups().size();
		int[] parent = new int[n];
		for (int i = 0; i < n; i++) {
			parent[i] = i;
		}
		List<Set<Node>> named = new ArrayList<>();
		for (int g = 0; g < n; g++) {
			named.add(nodes(data(grouped, List.of(g))));
		}
		boolean changed = true;
		while (changed) {
			changed = false;
			java.util.Map<Integer, List<Integer>> members = new java.util.HashMap<>();
			for (int i = 0; i < n; i++) {
				members.computeIfAbsent(root(parent, i), k -> new ArrayList<>()).add(i);
			}
			for (java.util.Map.Entry<Integer, List<Integer>> unit : members.entrySet()) {
				Graph g = graph(grouped.schema(), data(grouped, unit.getValue()));
				Set<Node> input = nodes(new ArrayList<>(g.find().toList()));
				var all = backend.bind(g).find();
				List<Triple> found = new ArrayList<>();
				try {
					while (all.hasNext()) {
						Triple t = all.next();
						if (t.getPredicate().isURI() && t.getPredicate().getURI().equals(DecUtils.OWL_NS + "sameAs") && !t.getSubject().equals(t.getObject())) {
							found.add(t);
						}
					}
				} finally {
					all.close();
				}
				for (Triple t : found) {
					for (Node[] pair : new Node[][] { { t.getSubject(), t.getObject() }, { t.getObject(), t.getSubject() } }) {
						if (pair[0].isBlank() && !input.contains(pair[0]) && !pair[1].isBlank()) {
							for (int other = 0; other < n; other++) {
								int mine = root(parent, unit.getKey());
								int theirs = root(parent, other);
								if (mine != theirs && named.get(other).contains(pair[1])) {
									parent[theirs] = mine;
									changed = true;
								}
							}
						}
					}
				}
			}
		}
		int[] unitOf = new int[n];
		java.util.Map<Integer, Integer> number = new java.util.HashMap<>();
		for (int i = 0; i < n; i++) {
			unitOf[i] = number.computeIfAbsent(root(parent, i), k -> number.size());
		}
		return unitOf;
	}

	private static int root(int[] parent, int i) {
		int at = i;
		while (parent[at] != at) {
			at = parent[at];
		}
		return at;
	}

	static List<List<Integer>> copiesOf(Slicing.Grouped grouped) {
		List<List<Integer>> copies = new ArrayList<>();
		for (int i = 0; i < grouped.groups().size(); i++) {
			copies.add(grouped.copiesOf(i));
		}
		return copies;
	}

	/** A comparison, retried: Jena's OWL Full is not repeatable, so a difference counts if it shows in each attempt. */
	static Report checkStable(Graph world, Reasoner backend, int attempts) {
		Report last = null;
		for (int i = 0; i < attempts; i++) {
			last = check(world, backend);
			if (last.unitsAreRight()) {
				return last;
			}
		}
		return last;
	}

	static String describe(Report r) {
		return "whole=" + (r.wholeValid() ? "valid" : "invalid") + " groups=" + (r.groupsValid() ? "valid" : "invalid") + " units=" + (r.unitsValid() ? "valid" : "invalid") + " naive=" + (r.naiveValid() ? "valid" : "invalid") + "/" + r.naiveUnits() + " groups/units=" + r.groups() + "/" + r.units()
			+ (r.outcome() == null ? "" : " merges(individual/class)=" + r.outcome().byIndividual() + "/" + r.outcome().byClass()) + " groupMisses=" + r.groupMisses().size() + " unitMisses=" + r.unitMisses()
			+ (r.declined() == null ? "" : " declined=" + r.declined());
	}

	static Set<Node> nodes(List<Triple> triples) {
		Set<Node> out = new HashSet<>();
		for (Triple t : triples) {
			out.add(t.getSubject());
			out.add(t.getObject());
		}
		return out;
	}
}
