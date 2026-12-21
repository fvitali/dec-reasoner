/*
 * SPDX-License-Identifier: MIT
 * SlicingCut.java - the nodes of the data tied together by the slicing, and the plan that comes of them.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.OWL_NS;
import static org.w3id.conjectures.Slicing.*;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.reasoner.Reasoner;

/**
 * The nodes of the data tied together, and the plan that comes of them: the working part of {@link Slicing}, which makes one instance for each cut. State: the ties of one cut; not thread safe.
 */
final class SlicingCut {
	private final SliceSchema schema;
	private final List<Triple> data;
	private final boolean inventing;
	private final Reasoner backend;
	private final List<Triple> schemaTriples;
	/** The ties to make: {@code both}, {@code rules} or {@code hand}. */
	private final String mode;
	private final Map<Object, Object> parent = new HashMap<>();
	private final Map<Node, List<Triple>> byPredicate = new HashMap<>();
	private final Map<Node, List<Node>> instancesOf = new HashMap<>();
	private Map<Node, Set<Object>> holders;
	/** Whether the plan is for a closure with one run of the backend: no class is typed for the slices ({@link #typedClasses}). */
	boolean onePass;
	/** Whether the ties are for the validation of a graph and not for the closure of a world ({@link #groups(Graph, Reasoner)}). */
	boolean validation;
	/** Whether the groups that a witness reaches are put together after the ties ({@link WitnessMerge}), for the closure. */
	boolean merging;
	/** Whether the groups that name an individual that tied pieces before are put together, for the closure ({@link WitnessMerge#hints}; the certificate after the runs decides). */
	boolean hinting;
	/** Whether the bridges may be copied, and what the rules tied when they were not made at once ({@link SliceLinks.Result}). */
	private boolean replicate;
	private SliceLinks.Result recorded;

	SlicingCut(SliceSchema schema, List<Triple> data, boolean inventing, Reasoner backend, List<Triple> schemaTriples, String mode) {
		this.mode = mode;
		this.schema = schema;
		this.data = data;
		this.inventing = inventing;
		this.backend = backend;
		this.schemaTriples = schemaTriples;
	}

	private Object find(Object node) {
		Object at = node;
		parent.putIfAbsent(at, at);
		while (!parent.get(at).equals(at)) {
			Object up = parent.get(at);
			parent.put(at, parent.get(up));
			at = up;
		}
		return at;
	}

	private boolean tie(Object a, Object b) {
		Object x = find(a);
		Object y = find(b);
		if (!x.equals(y)) {
			parent.put(x, y);
			return true;
		}
		return false;
	}

	private void tieAll(Collection<Object> group) {
		Object first = null;
		for (Object node : group) {
			if (first == null) {
				first = node;
			} else {
				tie(first, node);
			}
		}
	}

	/** Ties the nodes of the data that the rules join and returns the plan: the groups of statements to close apart, or the reason why the slicing is declined. */
	Plan plan(List<Triple> schemaTriples) {
		Set<Node> terms = link();
		if (merging) {
			String why = mergeByWitnesses();
			if (why != null) {
				return decline(why);
			}
		}
		if (hinting) {
			tieByHints();
		}
		return slices(schemaTriples, terms);
	}

	/** Ties the groups that name an individual that tied pieces before (no analysis: the certificate after the runs decides). */
	private void tieByHints() {
		Set<Set<Object>> hints = WitnessMerge.hints(backend, schemaTriples);
		if (hints.isEmpty()) {
			return;
		}
		Map<Object, Set<Object>> namesOf = new LinkedHashMap<>();
		for (Triple t : data) {
			Set<Object> names = namesOf.computeIfAbsent(find(key(t.getSubject())), k -> new HashSet<>());
			names.add(key(t.getSubject()));
			names.add(key(t.getObject()));
		}
		List<Object> roots = new ArrayList<>(namesOf.keySet());
		List<Set<Object>> names = new ArrayList<>(namesOf.values());
		int[] unit = WitnessMerge.hinted(hints, names);
		Object[] head = new Object[roots.size()];
		int unions = 0;
		for (int g = 0; g < roots.size(); g++) {
			if (head[unit[g]] == null) {
				head[unit[g]] = roots.get(g);
			} else if (tie(head[unit[g]], roots.get(g))) {
				unions++;
			}
		}
		WitnessMerge.Counters.HINT_UNIONS.add(unions);
	}

	/**
	 * Ties the groups that a witness reaches ({@link WitnessMerge}): the groups are the ones of the ties, the units that the merge makes are tied here, and the slices are made of them.
	 *
	 * @return null, or why the groups cannot be merged
	 */
	private String mergeByWitnesses() {
		Map<Object, List<Triple>> byRoot = new LinkedHashMap<>();
		for (Triple t : data) {
			byRoot.computeIfAbsent(find(key(t.getSubject())), k -> new ArrayList<>()).add(t);
		}
		List<Object> roots = new ArrayList<>(byRoot.keySet());
		WitnessMerge.Outcome outcome;
		try {
			outcome = WitnessMerge.merge(backend, schemaTriples, new ArrayList<>(byRoot.values()), List.of());
		} catch (WitnessMerge.Unmergeable e) {
			return "the groups cannot be merged for the witnesses: " + e.getMessage();
		}
		Object[] first = new Object[outcome.units()];
		for (int g = 0; g < roots.size(); g++) {
			int unit = outcome.unitOf()[g];
			if (first[unit] == null) {
				first[unit] = roots.get(g);
			} else {
				tie(first[unit], roots.get(g));
			}
		}
		return null;
	}

	/** The groups of the data, each the statements of the nodes that the rules tie (the same groups {@link #plan} puts in slices), after {@link #link}. */
	List<List<Triple>> groups() {
		Map<Object, List<Triple>> groups = new LinkedHashMap<>();
		for (Triple t : data) {
			groups.computeIfAbsent(find(key(t.getSubject())), k -> new ArrayList<>()).add(t);
		}
		return new ArrayList<>(groups.values());
	}

	/** The groups with the bridges that are copied (after {@link #link}): when the ties were recorded the groups of {@link SliceBridges}, else the ones of {@link #groups}. */
	Grouped grouped(List<Triple> schemaTriples) {
		if (recorded == null) {
			return new Grouped(schemaTriples, groups(), null);
		}
		int[] statements = new int[recorded.vertices()];
		for (int vertex : recorded.vertexOf()) {
			statements[vertex]++;
		}
		SliceBridges.Partition partition = SliceBridges.partition(recorded, statements, replicate, false);
		Map<Integer, List<Triple>> byGroup = new LinkedHashMap<>();
		for (int i = 0; i < data.size(); i++) {
			byGroup.computeIfAbsent(partition.group()[recorded.vertexOf()[i]], k -> new ArrayList<>()).add(data.get(i));
		}
		List<Integer> order = new ArrayList<>(byGroup.keySet());
		Map<Integer, Integer> indexOf = new HashMap<>();
		for (int i = 0; i < order.size(); i++) {
			indexOf.put(order.get(i), i);
		}
		List<List<Integer>> copies = new ArrayList<>();
		for (int i = 0; i < order.size(); i++) {
			List<Integer> mine = new ArrayList<>();
			for (int bridge : partition.copies().getOrDefault(order.get(i), java.util.Set.of())) {
				mine.add(indexOf.get(bridge));
			}
			copies.add(mine);
		}
		return new Grouped(schemaTriples, new ArrayList<>(byGroup.values()), null, copies);
	}

	/** Ties the nodes of the data that the rules may join; returns the nodes that every slice has. */
	Set<Node> link() {
		return link(false);
	}

	/** The ties, recorded (when the mode is {@code rules}) if bridges may be copied ({@link SliceBridges}); then {@link #grouped} makes the groups. */
	Set<Node> link(boolean replicateBridges) {
		this.replicate = replicateBridges && "rules".equals(mode);
		Set<Node> terms = new HashSet<>(schema.mentioned);
		for (Triple t : data) {
			Node p = t.getPredicate();
			terms.add(p);
			byPredicate.computeIfAbsent(p, k -> new ArrayList<>()).add(t);
			if (p.isURI() && p.getURI().equals(TYPE)) {
				terms.add(t.getObject());
				instancesOf.computeIfAbsent(t.getObject(), k -> new ArrayList<>()).add(t.getSubject());
			}
		}
		if ("subject".equals(mode)) {
			// a mutant for the tests: the statements of one subject are the only groups, no tie at all, which must be noticed by the differentials
			for (Triple t : data) {
				find(key(t.getSubject()));
			}
			return terms;
		}
		if (!"hand".equals(mode)) {
			// the ties that the rules of the backend make (SliceLinks): the same for the closure and for the validation
			for (Triple t : data) {
				find(key(t.getSubject()));
			}
			recorded = SliceLinks.link(data, schemaTriples, backend, (a, b) -> tie(key(a.getSubject()), key(b.getSubject())), replicate, validation);
			if ("rules".equals(mode)) {
				return terms;
			}
		}
		// the mode tight: the ties of the rules, and by hand only the ones of the nodes that the schema makes: no identity-based absorption, no inverse or common-object tie
		boolean tight = "tight".equals(mode);
		Set<Object> absorbing;
		if (tight) {
			absorbing = new HashSet<>();
			schema.members.forEach(absorbing::add);
			schema.enumerations.keySet().forEach(c -> absorbing.addAll(instances(Set.of(c))));
		} else {
			absorbing = absorbingNodes();
		}
		Map<Object, Object> firstWith = new HashMap<>();
		Map<Node, boolean[]> needs = new HashMap<>();
		for (Triple t : data) {
			Node p = t.getPredicate();
			find(key(t.getSubject()));
			if (p.isURI() && p.getURI().equals(TYPE)) {
				continue;
			}
			boolean[] kinds = needs.computeIfAbsent(p, k -> schema.needs(p));
			Object subject = key(t.getSubject());
			Object object = key(t.getObject());
			String uri = p.isURI() ? p.getURI() : "";
			if (!tight && (kinds[0] || uri.equals(SAME_AS) || uri.equals(DIFFERENT_FROM)) || absorbing.contains(object)) {
				tie(subject, object);
			}
			if (!tight && kinds[1]) {
				Object other = firstWith.putIfAbsent(object, subject);
				if (other != null) {
					tie(other, subject);
				}
			}
		}
		for (Map.Entry<Node, List<Node>> e : schema.enumerations.entrySet()) {
			List<Object> group = new ArrayList<>(e.getValue());
			group.addAll(instances(Set.of(e.getKey())));
			tieAll(group);
		}
		for (Node restriction : schema.values.keySet()) {
			// the value that every instance of a restriction on a value has: a node of the schema, tied to the instances as the members of an enumeration are
			tieAll(instances(Set.of(restriction)));
		}
		// the fillers of the restrictions: a witness that OWL Full makes for one is typed with the filler, and the rule of disjoint classes gives it a difference with every instance of the other class
		Set<Node> fillers = new HashSet<>();
		if (tight) {
			schema.restrictions.values().forEach(r -> {
				if (r[1] != null) {
					fillers.add(r[1]);
				}
			});
		}
		for (Node[] pair : schema.disjoint) {
			Set<Object> left = instances(Set.of(pair[0]));
			Set<Object> right = instances(Set.of(pair[1]));
			// a class of the pair that has a filler among its sub-classes may have a witness that the data do not show: its star is tied even if the other class is the only one with instances
			boolean witnesses = tight && !java.util.Collections.disjoint(schema.classesOf(pair[0]), fillers) || tight && !java.util.Collections.disjoint(schema.classesOf(pair[1]), fillers);
			if (!left.isEmpty() && !right.isEmpty() || witnesses) {
				List<Object> group = new ArrayList<>(left);
				group.addAll(right);
				tieAll(group);
			}
		}
		return terms;
	}

	/**
	 * The nodes that the rules of equality may copy statements to or from, so that every statement that has one as object is tied to its subject: the nodes that a rule may make
	 * the same as another ({@link #identified}), and the members and the instances of an enumeration (a rule gives the member to whatever has an instance as object).
	 */
	private Set<Object> absorbingNodes() {
		Set<Object> nodes = identified();
		schema.members.forEach(nodes::add);
		schema.enumerations.keySet().forEach(c -> nodes.addAll(instances(Set.of(c))));
		return nodes;
	}

	/**
	 * The nodes that a rule may make the same as another: the ends of an explicit identity, and what the properties that give an identity (functional, inverse functional, with a
	 * cardinality, an enumeration for range or domain, and the ones tied to them) say of them: a node that two others are the value of, for a functional property, makes them one,
	 * and what a node is the value of, for an inverse functional one; the classes of nodes that are one are taken together, to the end, as the statements of one are the statements
	 * of the others. A property tied by an inverse, a chain or a symmetry to one of them is taken as giving an identity to every end of its statements.
	 */
	private Set<Object> identified() {
		Map<Object, Object> same = new HashMap<>();
		Set<Object> nodes = new HashSet<>();
		for (String predicate : List.of(SAME_AS, DIFFERENT_FROM)) {
			for (Triple t : byPredicate.getOrDefault(org.apache.jena.graph.NodeFactory.createURI(predicate), List.of())) {
				unite(same, key(t.getSubject()), key(t.getObject()));
				nodes.add(key(t.getSubject()));
				nodes.add(key(t.getObject()));
			}
		}
		List<Map<Object, Set<Object>>> reads = new ArrayList<>();
		for (Node seed : schema.identityProperties()) {
			Set<Node> group = schema.relatedTo(seed);
			boolean forward = schema.forward(seed);
			boolean backward = schema.backward(seed);
			boolean coarse = group.stream().anyMatch(q -> schema.inverses.contains(q) || schema.chained.contains(q));
			Map<Object, Set<Object>> reading = new HashMap<>();
			for (Node q : group) {
				for (Triple t : byPredicate.getOrDefault(q, List.of())) {
					if (coarse) {
						nodes.add(key(t.getSubject()));
						nodes.add(key(t.getObject()));
					} else {
						if (forward) {
							reading.computeIfAbsent(key(t.getSubject()), k -> new HashSet<>()).add(key(t.getObject()));
						}
						if (backward) {
							reading.computeIfAbsent(key(t.getObject()), k -> new HashSet<>()).add(key(t.getSubject()));
						}
					}
				}
			}
			for (Map.Entry<Node, Set<Object>> holders : holdersOfValues().entrySet()) {
				Node value = schema.values.get(holders.getKey());
				Node property = schema.propertyOf(holders.getKey());
				if (property == null || !group.contains(property)) {
					continue;
				}
				// what has a restriction on a value has the statement (holder property value) that the data do not have
				for (Object holder : holders.getValue()) {
					if (coarse) {
						nodes.add(holder);
						nodes.add(key(value));
					}
					if (forward) {
						reading.computeIfAbsent(holder, k -> new HashSet<>()).add(key(value));
					}
					if (backward) {
						reading.computeIfAbsent(key(value), k -> new HashSet<>()).add(holder);
					}
				}
			}
			reads.add(reading);
		}
		boolean changed = true;
		while (changed) {
			changed = false;
			for (Map<Object, Set<Object>> reading : reads) {
				Map<Object, Object> firstValue = new HashMap<>();
				for (Map.Entry<Object, Set<Object>> e : reading.entrySet()) {
					Object cls = root(same, e.getKey());
					for (Object value : e.getValue()) {
						Object other = firstValue.putIfAbsent(cls, value);
						if (other != null && !root(same, other).equals(root(same, value))) {
							unite(same, other, value);
							nodes.add(other);
							nodes.add(value);
							changed = true;
						}
					}
				}
			}
		}
		same.keySet().forEach(nodes::add);
		return nodes;
	}

	/** The nodes that may have each restriction on a value: its instances, as {@link #instances} takes them (kept: the data do not change while the cut is made). */
	private Map<Node, Set<Object>> holdersOfValues() {
		if (holders == null) {
			holders = new HashMap<>();
			for (Node restriction : schema.values.keySet()) {
				holders.put(restriction, instances(Set.of(restriction)));
			}
		}
		return holders;
	}

	private static Object root(Map<Object, Object> same, Object node) {
		Object at = node;
		while (same.containsKey(at) && !same.get(at).equals(at)) {
			at = same.get(at);
		}
		return at;
	}

	private static void unite(Map<Object, Object> same, Object a, Object b) {
		Object x = root(same, a);
		Object y = root(same, b);
		same.putIfAbsent(x, x);
		same.putIfAbsent(y, y);
		if (!x.equals(y)) {
			same.put(x, y);
		}
	}

	/** The nodes that may be instances of the classes ({@link SliceSchema#classesOf}): typed with one, members of an enumeration, ends of the properties that have one as domain, range or filler. */
	private Set<Object> instances(Set<Node> start) {
		Set<Node> classes = new HashSet<>();
		start.forEach(c -> classes.addAll(schema.classesOf(c)));
		// what has a restriction on a property that has the class for domain has the property, so it is of the class
		Set<Node> held = new HashSet<>();
		classes.forEach(c -> schema.restrictionsOnDomain(c).forEach(restriction -> held.addAll(schema.classesOf(restriction))));
		Set<Object> nodes = new HashSet<>();
		held.forEach(c -> instancesOf.getOrDefault(c, List.of()).forEach(n -> nodes.add(key(n))));
		Set<Node> properties = new HashSet<>();
		for (Node c : classes) {
			instancesOf.getOrDefault(c, List.of()).forEach(n -> nodes.add(key(n)));
			schema.enumerations.getOrDefault(c, List.of()).forEach(nodes::add);
			if (schema.values.containsKey(c)) {
				nodes.add(key(schema.values.get(c)));
			}
			schema.domains.forEach((property, domain) -> {
				if (domain.contains(c)) {
					properties.addAll(schema.relatedTo(property));
				}
			});
			schema.ranges.forEach((property, range) -> {
				if (range.contains(c)) {
					properties.addAll(schema.relatedTo(property));
				}
			});
			schema.restrictions.forEach((restriction, parts) -> {
				if (c.equals(parts[1]) && parts[0] != null) {
					properties.addAll(schema.relatedTo(parts[0]));
				}
			});
		}
		for (Node property : properties) {
			for (Triple t : byPredicate.getOrDefault(property, List.of())) {
				nodes.add(key(t.getSubject()));
				nodes.add(key(t.getObject()));
			}
		}
		return nodes;
	}

	/**
	 * The classes of the typings of the data that the statements of the schema do not mention, typed as classes: what the backend derives of the data, given to every slice, so
	 * that the prototype that the backend makes for a class (OWL Full) is made in every slice and in the run of the schema alone, the same.
	 */
	private Set<Triple> typedClasses() {
		Node classType = org.apache.jena.graph.NodeFactory.createURI(OWL_NS + "Class");
		Node type = org.apache.jena.graph.NodeFactory.createURI(TYPE);
		Set<Triple> typed = new HashSet<>();
		for (Node cls : instancesOf.keySet()) {
			if (cls.isURI() && !schema.mentioned.contains(cls) && !TOP_CLASSES.contains(cls.getURI())) {
				typed.add(Triple.create(cls, type, classType));
			}
		}
		return typed;
	}

	/**
	 * The stable packing of the groups ({@link SliceMemo#stableSize} statements to a slice): a group with more statements than that is a slice alone; the others go, each, to the slice
	 * numbered by the hash of the smallest name of a subject of the group, among as many slices as the series 1, 2, 3, 4, 6, 8, 12, 16, ... gives for the statements of the small groups.
	 */
	private void stablePacking(Map<Object, List<Triple>> groups, List<Graph> slices, List<Integer> sizes, Map<Object, Integer> sliceOf) {
		int limit = SliceMemo.stableSize();
		int small = 0;
		for (List<Triple> group : groups.values()) {
			if (group.size() <= limit) {
				small += group.size();
			}
		}
		int buckets = stableSteps(Math.max(1, (small + limit - 1) / limit));
		Map<Integer, Integer> sliceOfBucket = new HashMap<>();
		for (Map.Entry<Object, List<Triple>> group : groups.entrySet()) {
			List<Triple> triples = group.getValue();
			int target;
			if (triples.size() > limit) {
				slices.add(new SetGraph());
				sizes.add(0);
				target = slices.size() - 1;
			} else {
				String name = null;
				for (Triple t : triples) {
					String subject = t.getSubject().toString();
					if (name == null || subject.compareTo(name) < 0) {
						name = subject;
					}
				}
				int bucket = Math.floorMod(scramble(name.hashCode()), buckets);
				Integer known = sliceOfBucket.get(bucket);
				if (known == null) {
					slices.add(new SetGraph());
					sizes.add(0);
					known = slices.size() - 1;
					sliceOfBucket.put(bucket, known);
				}
				target = known;
			}
			triples.forEach(slices.get(target)::add);
			sizes.set(target, sizes.get(target) + triples.size());
			sliceOf.put(group.getKey(), target);
		}
	}

	/** The least number of the series 1, 2, 3, 4, 6, 8, 12, 16, 24, ... (the powers of two and three times them) that is at least {@code n}. */
	private static int stableSteps(int n) {
		int power = 1;
		while (power < n) {
			if (power >= 2 && power * 3 / 2 >= n) {
				return power * 3 / 2;
			}
			power *= 2;
		}
		return power;
	}

	/** A mix of the bits of a hash, so that names that differ by a digit do not fall in neighbouring slices. */
	private static int scramble(int hash) {
		int h = hash * 0x9E3779B1;
		h ^= h >>> 15;
		h *= 0x85EBCA6B;
		h ^= h >>> 13;
		return h;
	}

	/** The groups of the data as slices: the statements by the group of their subject, the groups put in at most the number of slices that is asked, the biggest first. */
	private Plan slices(List<Triple> schemaTriples, Set<Node> terms) {
		Map<Object, List<Triple>> groups = new LinkedHashMap<>();
		for (Triple t : data) {
			groups.computeIfAbsent(find(key(t.getSubject())), k -> new ArrayList<>()).add(t);
		}
		int maxSlice = Math.max(0, Integer.getInteger(MAX_SLICE_PROPERTY, 0));
		int wanted = maxSlice > 0 ? groups.size() : Math.min(groups.size(), Integer.getInteger(SLICES_PROPERTY, Math.max(2, Runtime.getRuntime().availableProcessors())));
		if (wanted < 2) {
			return decline("one group of statements");
		}
		int biggest = groups.values().stream().mapToInt(List::size).max().orElse(0);
		if (biggest > BIGGEST * data.size()) {
			return decline("the biggest of " + groups.size() + " groups has " + biggest + " of " + data.size() + " statements");
		}
		List<Graph> slices = new ArrayList<>();
		List<Integer> sizes = new ArrayList<>();
		Map<Object, Integer> sliceOf = new HashMap<>();
		List<Map.Entry<Object, List<Triple>>> bySize = groups.entrySet().stream()
			.sorted(Comparator.comparingInt((Map.Entry<Object, List<Triple>> g) -> g.getValue().size()).reversed()).toList();
		if (maxSlice > 0) {
			// first fit, the biggest group first: the fullest slice that still holds the group, else a new slice; a group over the limit is a slice alone
			for (Map.Entry<Object, List<Triple>> group : bySize) {
				int size = group.getValue().size();
				int target = -1;
				for (int i = 0; i < slices.size(); i++) {
					if (sizes.get(i) + size <= maxSlice && (target < 0 || sizes.get(i) > sizes.get(target))) {
						target = i;
					}
				}
				if (target < 0) {
					slices.add(new SetGraph());
					sizes.add(0);
					target = slices.size() - 1;
				}
				group.getValue().forEach(slices.get(target)::add);
				sizes.set(target, sizes.get(target) + size);
				sliceOf.put(group.getKey(), target);
			}
			if (slices.size() < 2) {
				return decline("one slice");
			}
		} else if (SliceMemo.mode() != SliceMemo.Mode.OFF && (data.size() + SliceMemo.stableSize() - 1) / SliceMemo.stableSize() > wanted) {
			// stable packing: a group goes to the slice of the hash of its name, and the number of slices is a step of a fixed series, so that the slice a group is in
			// depends on the group and not on the others: the same slice comes back in the closures of the worlds that hold the same data with a few statements more or less
			stablePacking(groups, slices, sizes, sliceOf);
			if (slices.size() < 2) {
				return decline("one slice");
			}
		} else {
			for (int i = 0; i < wanted; i++) {
				slices.add(new SetGraph());
				sizes.add(0);
			}
			for (Map.Entry<Object, List<Triple>> group : bySize) {
				int smallest = 0;
				for (int i = 1; i < wanted; i++) {
					if (sizes.get(i) < sizes.get(smallest)) {
						smallest = i;
					}
				}
				group.getValue().forEach(slices.get(smallest)::add);
				sizes.set(smallest, sizes.get(smallest) + group.getValue().size());
				sliceOf.put(group.getKey(), smallest);
			}
		}
		Map<Node, Integer> memberOwner = new HashMap<>();
		for (Node member : schema.members) {
			memberOwner.put(member, sliceOf.getOrDefault(find(key(member)), -1));
		}
		Set<Triple> derived = inventing && !onePass ? typedClasses() : Set.of();
		Graph schemaGraph = new SetGraph();
		schemaTriples.forEach(schemaGraph::add);
		derived.forEach(schemaGraph::add);
		Plan plan = new Plan(schemaGraph, inventing, derived, memberOwner, slices, terms, groups.size(), biggest);
		Consumer<Plan> watching = observer;
		if (watching != null) {
			watching.accept(plan);
		}
		if (Boolean.getBoolean(TRACE_PROPERTY)) {
			System.err.println("MEASURE slicing: " + data.size() + " data statements, " + groups.size() + " groups, the biggest has " + biggest + ", " + slices.size() + " slices, the biggest has "
				+ sizes.stream().mapToInt(Integer::intValue).max().orElse(0));
		}
		return plan;
	}
}
