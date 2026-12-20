/*
 * SPDX-License-Identifier: MIT
 * Counterparts.java - the worlds cited inside other worlds, named in the answers and queryable with GRAPH.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.RDF_TYPE;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.system.PrefixMap;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.util.iterator.ExtendedIterator;

/**
 * The counterparts of one evaluation: the occurrences of a graph in a context other than the reality, such as Bruno's world as Alice
 * sees it (decision of 2026-11-26, "Mondi e predicati cognitivi" in docs/architettura.md), and what the answers say about them. Inside the graph of a
 * world, an attribution with a cognitive predicate whose object is a world cited in that world, by a statement it declares or by one it receives
 * by permeation, points to the name of its counterpart instead of to the graph name, and {@code GRAPH <counterpart>} gives
 * the content the evaluation computed for that occurrence, whose own attributions are rewritten the same way, at any depth. The reality keeps
 * the graph names: its attributions are as declared.
 *
 * <p><b>A counterpart exists only if it is different</b> (decision of the user of 2026-11-29, PM-7-294..296). An occurrence is defined by the
 * graph, its type in the context and what it receives by permeation, and the content of the graph it starts from is always the declared one.
 * Occurrences with the same key, in whichever context, are one counterpart, with one name and one label; and an occurrence whose closed content is
 * the one of the graph by itself (its occurrence in the reality) is no counterpart at all: the statement that cites it keeps the name of the graph,
 * as if the world had cited the graph itself. A world without a name has no graph to be the same as, so it is always a counterpart, with a name for the content,
 * type and permeation it has; the circular counterparts (shown as declared, nothing to compare) keep the name of their chain of contexts. What the controls
 * say about an occurrence ({@link NestedQualifications}) does not change its name: it is written in the graph of the world that contains it, with the name the occurrence has.
 *
 * <p>The name of a counterpart is an IRI in the DEC namespace, opaque and stable: the digest of its key, the graph, the types and what it receives
 * ({@link #receivedBy}) and, when a circle starts below it, where the circular counterparts are below it ({@link #circularForm}), so it depends only on the declared data, not on the order they were loaded in, and it is the same in every
 * evaluation. It is not a blank node, which could not be a graph name in a query. The reserved graph {@code dec:counterparts} says what the name
 * stands for ({@code <counterpart> dec:counterpartOf :g}) and gives it a readable label, {@code "<graph> according to <agent>"}. The types of a
 * world cited inside another one are written in the graph of that one, with the name the container uses for it. Neither that graph nor the
 * counterparts are official graphs: {@link Evaluation#graphNames()} does not list them, and only a graph named explicitly reaches them.
 *
 * <p>State: the declarations, the tree, the names found so far (each occurrence is told apart the first time it is asked for), the index of the
 * counterparts by name (built when first needed), and the views built so far, each from its occurrence the first time it is asked for. Created by
 * {@link Evaluation} once the worlds are evaluated; reads of the views are safe from many threads. Realises the decisions on the
 * counterparts of docs/architettura.md and the invariant "Copia indipendente per contesto".
 */
final class Counterparts {
	private static final Node COUNTERPART_OF = NodeFactory.createURI(DecUtils.counterpartOf);
	/** The reserved graph that says which world each counterpart stands for: it exists always, is read only by its name and cannot be written to. */
	static final Node COUNTERPARTS_GRAPH = NodeFactory.createURI(DecUtils.decPrefix + "counterparts");
	private static final Node CIRCULAR = NodeFactory.createURI(DecUtils.circularWorld);
	private static final Node LABEL = NodeFactory.createURI(DecUtils.RDFS_NS + "label");
	private static final Counterparts NONE = new Counterparts(null, null, WorldAliases.none(), null, t -> false, null, null, new EvaluationStats(), null);

	/** What an occurrence is in the answers: a counterpart with this name, or (null) the graph itself. */
	private record Resolved(Node name) {
	}

	private final Declarations declarations;
	/** The representative of a graph name: worlds that the reality says are one are found under the key of the representative. */
	private final WorldAliases aliases;
	/** Computes the worlds that the evaluation did not need at once, and says what they hold. */
	private final Permeation permeation;
	/** What the controls say about the worlds inside other worlds, written in the graph of the world that contains them. */
	private final NestedQualifications qualifications;
	/** Whether a statement is what the backend says about its own vocabulary, and not a consequence of the content ({@link Evaluation}). */
	private final Predicate<Triple> noise;
	/** The labels of the counterparts. */
	private final CounterpartLabels labels;
	/** The counters of the evaluation, where the counterparts are counted per level when the index is built. */
	private final EvaluationStats stats;
	private final DecWorld root;
	private final Map<DecWorld, Resolved> resolved = new ConcurrentHashMap<>();
	private final Map<Node, Graph> views = new ConcurrentHashMap<>();
	/** The digest of the content of a graph that worlds hand on, once for each graph. */
	private final Map<Graph, String> digests = new IdentityHashMap<>();
	/** Whether a circular counterpart is cited below an occurrence, once for each ({@link #leadsToCircle}). */
	private final Map<DecWorld, Boolean> leading = new IdentityHashMap<>();
	/** Which of the worlds cited below an occurrence are circular counterparts, once for each ({@link #circularForm}). */
	private final Map<DecWorld, String> forms = new IdentityHashMap<>();
	/** What the circles say about the children of a level that is not built, from the model of the circles, or null when the levels are made. */
	private final java.util.function.Function<DecWorld, WorldRegistry.LazyCircles> lazyCircles;
	/** What the circles said of each level that is not built, once for each ({@link #lazyCirclesOf}). */
	private final Map<DecWorld, Object[]> told = new IdentityHashMap<>();
	private volatile CounterpartIndex index;

	/**
	 * Collects the counterparts: every world cited inside another world, named or not, at any depth.
	 *
	 * @param declarations the global declarations, which say which predicates are cognitive
	 * @param root the default graph occurrence, with its worlds built
	 * @param aliases the names of worlds that are one world, and the actors that are one actor ({@link WorldAliases})
	 * @param permeation computes a world that was not computed with the others, and says what each holds
	 * @param noise whether a statement is what the backend says about its own vocabulary: it does not tell two worlds apart
	 * @param prefixes the prefixes of the dataset, or null
	 * @param qualifications what the controls say about the worlds inside other worlds (filled while the controls run, read when a view is built)
	 * @param stats the counters of the evaluation
	 * @param lazyCircles tells the circular children of a level that is not built without making it ({@link WorldRegistry#lazyCircles}), or null
	 */
	Counterparts(Declarations declarations, DecWorld root, WorldAliases aliases, Permeation permeation, Predicate<Triple> noise,
			PrefixMap prefixes, NestedQualifications qualifications, EvaluationStats stats, java.util.function.Function<DecWorld, WorldRegistry.LazyCircles> lazyCircles) {
		this.stats = stats;
		this.lazyCircles = lazyCircles;
		this.qualifications = qualifications;
		this.noise = noise;
		this.declarations = declarations;
		this.root = root;
		this.aliases = aliases;
		this.permeation = permeation;
		this.labels = new CounterpartLabels(declarations, permeation, prefixes);
	}

	/**
	 * The counterparts of an empty evaluation.
	 *
	 * @return an instance with no counterpart
	 */
	static Counterparts none() {
		return NONE;
	}

	/** The occurrences that are counterparts: whatever is cited inside another world, named or not, at any depth; the worlds of the reality's context are not. */
	private List<DecWorld> occurrences() {
		if (root == null) {
			return List.of();
		}
		Set<DecWorld> top = Collections.newSetFromMap(new IdentityHashMap<>());
		top.addAll(root.children().values());
		return root.allDescendants().stream().filter(world -> !top.contains(world)).toList();
	}

	/**
	 * What an occurrence is in the answers: the graph itself when its closed content is the one of the graph in the reality, else a counterpart named
	 * after its key: the graph, its types and what it receives.
	 */
	private Resolved resolve(DecWorld occurrence) {
		// not computeIfAbsent: telling an occurrence apart resolves its container, and a map must not be updated from inside its own update
		Resolved known = resolved.get(occurrence);
		if (known == null) {
			known = tellApart(occurrence);
			resolved.putIfAbsent(occurrence, known);
		}
		return known;
	}

	private Resolved tellApart(DecWorld occurrence) {
		if (permeation != null && occurrence.kind() == DecWorld.Kind.ANONYMOUS && (occurrence.isCircular() ? reentersItsContainer(occurrence) : citesItsContainer(occurrence))) {
			// a world without a name that cites itself: what it cites is what its container holds, so it is the container, told once
			return container(occurrence);
		}
		if (permeation != null && occurrence.kind() == DecWorld.Kind.NAMED && occurrence.isCircular() && citesItsContainer(occurrence)) {
			// the citation of itself is the container whether it is written or received: the circular counterpart that only re-enters the graph of its
			// container is that container, as the one that is not circular is
			return container(occurrence);
		}
		if (occurrence.kind() == DecWorld.Kind.NAMED && occurrence.hasType("shared")) {
			// a shared world is no cognitive world and has no counterparts, in any context: it holds what is written in it, in every context, so it is the graph
			return new Resolved(null);
		}
		if (occurrence.isCircular() || permeation == null) {
			return new Resolved(occurrence.counterpartName());
		}
		if (occurrence.kind() == DecWorld.Kind.ANONYMOUS) {
			// a world without a name has no graph to be the same as, so it is always a counterpart; the ones with the same content, type and permeation are one
			String key = "nameless " + digestOf(occurrence.declared()) + " " + occurrence.types() + " " + receivedBy(occurrence);
			return new Resolved(NodeFactory.createURI(DecUtils.counterpartPrefix + DecUtils.digest(key)));
		}
		String graphKey = Citations.key(aliases.canon(occurrence.origins().iterator().next()));
		if (citesItsContainer(occurrence)) {
			// a graph that cites itself, in the reality or in a counterpart, cites the world it is in: whatever lies below is that world's own, told once
			return container(occurrence);
		}
		boolean ends = leadsToCircle(occurrence);
		DecWorld original = root.children().get(graphKey);
		if (original != null && !ends && (permeation.holdTheSameByConstruction(occurrence, original)
			|| DecUtils.infers(occurrence.types()) == DecUtils.infers(original.types()) && receivedBy(occurrence).equals(receivedBy(original)))) {
			return new Resolved(null);
		}
		// the circular counterparts below it are part of the key: two occurrences of a graph that cite the same worlds but whose chains make a world circular in the one
		// and ordinary in the other (the circle is entered from another world) are not the same counterpart, so that what the view says does not depend on which came first
		String key = graphKey + " " + occurrence.types() + " " + receivedBy(occurrence) + (ends ? " circles " + circularForm(occurrence) : "");
		return new Resolved(NodeFactory.createURI(DecUtils.counterpartPrefix + DecUtils.digest(key)));
	}

	/** An occurrence that is the graph of its container is the container: the graph itself when the container is a world of the reality's context, else what the container is. */
	private Resolved container(DecWorld occurrence) {
		DecWorld container = occurrence.context();
		return container.context() == root ? new Resolved(null) : resolve(container);
	}

	/**
	 * Whether an occurrence is a graph cited by a world that is the same graph (the container cites itself: declared, or received by permeation): the citation of
	 * itself is always blocked, whatever the types it is cited with, so with nothing more from the context than the container already holds, it holds what the
	 * container holds, and it is the container itself, whether the container is the graph in the reality or a counterpart, and whatever a second closure of the backend
	 * adds to what the container handed on. Everything else it receives (the shared worlds) must be what the container receives too: the same graphs with the same
	 * statements. A world without a name is the same graph when it is cited with a form of its container and holds the same declared statements.
	 */
	private boolean citesItsContainer(DecWorld occurrence) {
		DecWorld container = occurrence.context();
		if (container == null || occurrence.kind() != container.kind()) {
			return false;
		}
		if (occurrence.kind() == DecWorld.Kind.NAMED) {
			if (!Citations.key(aliases.canon(container.origins().iterator().next())).equals(Citations.key(aliases.canon(occurrence.origins().iterator().next())))) {
				return false;
			}
		} else if (!sameNamelessGraph(occurrence, container)) {
			return false;
		}
		Set<String> received = new TreeSet<>();
		container.donors().forEach(donor -> received.add(donor.origins() + " " + digestOf(donor.declared())));
		return occurrence.donors().stream().allMatch(donor -> donor == container || received.contains(donor.origins() + " " + digestOf(donor.declared())));
	}

	/** Whether a world without a name is the graph of its container: cited with a form of it, and with the same declared statements. */
	private boolean sameNamelessGraph(DecWorld occurrence, DecWorld container) {
		return occurrence.kind() == DecWorld.Kind.ANONYMOUS && container.kind() == DecWorld.Kind.ANONYMOUS && container.origins().containsAll(occurrence.origins())
			&& digestOf(occurrence.declared()).equals(digestOf(container.declared()));
	}

	/** Whether a circular counterpart without a name is the graph of its container, which cites itself: the chain only re-enters the container, it leads nowhere. */
	private boolean reentersItsContainer(DecWorld occurrence) {
		DecWorld container = occurrence.context();
		return container != null && sameNamelessGraph(occurrence, container) && !container.isCircular() && citesItsContainer(container);
	}

	/**
	 * Whether a circular counterpart is cited below an occurrence: the true re-entry of a world into its own chain is told by the
	 * circular counterpart, so the occurrences that lead to it stay counterparts, with their names, as the way to reach it.
	 */
	private boolean leadsToCircle(DecWorld occurrence) {
		settleBelow(occurrence);
		synchronized (leading) {
			return leadsToCircle(occurrence, leading);
		}
	}

	/**
	 * Builds the levels that are not built below an occurrence and that the circles cannot tell ({@link WorldRegistry#lazyCircles}), before the circles are looked for in it (E09-T065,
	 * E09-T066). Making a level runs the controls of that level, which tell the names of the worlds in it, this occurrence among them; if that happened while
	 * {@link #leadsToCircle(DecWorld, Map)} had already written its guard for the occurrence, the controls would read the guard as the answer, tell the occurrence apart as one that
	 * leads to no circle, and the name they cache would not be the one of the tree made at once. The levels that the circles tell are not built: that is what makes the name of an
	 * occurrence cost its own level, and not the ones of every world below it.
	 */
	private void settleBelow(DecWorld occurrence) {
		if (LazyLevel.shapeMode() == LazyLevel.Mode.VERIFY) {
			verifyShape(occurrence);
		}
		settleBelow(occurrence, Collections.newSetFromMap(new IdentityHashMap<>()));
	}

	private void settleBelow(DecWorld world, Set<DecWorld> seen) {
		if (!seen.add(world)) {
			return;
		}
		if (world.lazyLevel() != null && lazyCirclesOf(world) == null) {
			world.children();
		}
		for (DecWorld child : new ArrayList<>(world.builtChildren().values())) {
			settleBelow(child, seen);
		}
	}

	/**
	 * The mode {@code verify} of {@code -Ddec.opt.lazyShape}: tells the circles of the levels that are not built below an occurrence, builds them all, and fails when the level that is made
	 * says otherwise (which children are circular, that the others lead to no circle).
	 */
	private void verifyShape(DecWorld occurrence) {
		Map<DecWorld, Object[]> told = new IdentityHashMap<>();
		collectTold(occurrence, told, Collections.newSetFromMap(new IdentityHashMap<>()));
		if (told.isEmpty()) {
			return;
		}
		occurrence.allDescendants();
		told.forEach((world, said) -> {
			WorldRegistry.LazyCircles lazy = (WorldRegistry.LazyCircles) said[0];
			@SuppressWarnings("unchecked")
			Set<String> before = (Set<String>) said[1];
			SortedSet<String> circular = new TreeSet<>();
			for (Map.Entry<String, DecWorld> child : world.children().entrySet()) {
				DecWorld cited = child.getValue();
				boolean reentry = cited.isCircular() && cited.origins().equals(world.origins());
				if (before.contains(child.getKey())) {
					continue;
				}
				if (cited.isCircular() && !reentry) {
					circular.add(child.getKey());
				} else if (!cited.isCircular() && leadsToCircle(cited, new IdentityHashMap<>())) {
					throw new IllegalStateException("what the circles say of " + world.id() + " is not what its level made says: " + child.getKey() + " leads to a circle");
				}
			}
			if (!circular.equals(new TreeSet<>(lazy.keys())) || !lazy.form().equals(String.join(",", lazy.keys().stream().map(key -> key + "!").toList()))) {
				throw new IllegalStateException("what the circles say of " + world.id() + " is not what its level made says: " + lazy.keys() + " against " + circular);
			}
		});
	}

	private void collectTold(DecWorld world, Map<DecWorld, Object[]> told, Set<DecWorld> seen) {
		if (!seen.add(world)) {
			return;
		}
		if (world.lazyLevel() != null) {
			WorldRegistry.LazyCircles lazy = lazyCirclesOf(world);
			if (lazy != null) {
				told.put(world, new Object[] { lazy, new HashSet<>(world.builtChildren().keySet()) });
			}
		}
		for (DecWorld child : new ArrayList<>(world.builtChildren().values())) {
			collectTold(child, told, seen);
		}
	}

	/**
	 * Where the circular counterparts are below an occurrence: for each world it cites, in the order of the keys, whether it is circular, and for the ones that are not and lead to a
	 * circle the same of what they cite. It is what a chain of contexts leaves of the state of the circles in the worlds below an occurrence (the second step into a circle is
	 * circular, the first is not): the result of the rule, not the rule, so it is the same whichever reading of the rule the registry applies.
	 */
	private String circularForm(DecWorld occurrence) {
		settleBelow(occurrence);
		synchronized (leading) {
			String known = forms.get(occurrence);
			if (known == null) {
				WorldRegistry.LazyCircles lazy = lazyCirclesOf(occurrence);
				if (lazy != null && occurrence.builtChildren().isEmpty()) {
					known = lazy.form();
				} else {
					// the children that are made and, for a level that is not, the circular ones the model tells (they are leaves: only their keys count)
					Map<String, String> parts = new java.util.TreeMap<>();
					if (lazy != null) {
						lazy.keys().forEach(key -> parts.put(key, key + "!"));
					}
					for (Map.Entry<String, DecWorld> child : (lazy == null ? occurrence.children() : occurrence.builtChildren()).entrySet()) {
						DecWorld cited = child.getValue();
						if (cited.isCircular() && cited.origins().equals(occurrence.origins())) {
							continue;
						}
						if (cited.isCircular()) {
							parts.put(child.getKey(), child.getKey() + "!");
						} else if (leadsToCircle(cited, leading)) {
							parts.put(child.getKey(), child.getKey() + "(" + circularForm(cited) + ")");
						}
					}
					known = String.join(",", parts.values());
				}
				forms.put(occurrence, known);
			}
			return known;
		}
	}

	/** What the circles say about the level of an occurrence that is not built, or null when it is built or cannot be told. */
	private WorldRegistry.LazyCircles lazyCirclesOf(DecWorld world) {
		if (lazyCircles == null || world.lazyLevel() == null) {
			return null;
		}
		synchronized (told) {
			Object[] known = told.get(world);
			if (known == null) {
				known = new Object[] { lazyCircles.apply(world) };
				told.put(world, known);
			}
			return (WorldRegistry.LazyCircles) known[0];
		}
	}

	private boolean leadsToCircle(DecWorld world, Map<DecWorld, Boolean> known) {
		Boolean found = known.get(world);
		if (found != null) {
			return found;
		}
		known.put(world, Boolean.FALSE);
		boolean leads = false;
		WorldRegistry.LazyCircles lazy = lazyCirclesOf(world);
		if (lazy != null) {
			leads = !lazy.keys().isEmpty();
		}
		for (DecWorld child : (lazy == null ? world.children() : world.builtChildren()).values()) {
			// a graph that cites itself is the graph itself citing itself: the circular citation that only re-enters the graph of its container leads nowhere
			boolean reentry = child.isCircular() && child.origins().equals(world.origins());
			// a circular counterpart counts whether the citation that gave it was written or received
			leads |= !reentry && (child.isCircular() || leadsToCircle(child, known));
		}
		known.put(world, leads);
		return leads;
	}

	/**
	 * What an occurrence receives by permeation, as the key of a counterpart has it: the digests of what the worlds that give to it hand on, in a fixed order, except the
	 * worlds inside it that are the same graph ({@link #citesItsContainer}). The
	 * content of the graph itself is not in it (it is always the declared one), so the name does not change with the statements of the graph, only with what its context
	 * gives it.
	 */
	private String receivedBy(DecWorld occurrence) {
		List<String> given = new ArrayList<>();
		for (DecWorld donor : occurrence.donors()) {
			// the world that cites its container hands on what the container already holds: it is not something the container receives
			if (donor.context() != occurrence || !citesItsContainer(donor)) {
				given.add(digestOf(permeation.handedOn(donor)));
			}
		}
		Collections.sort(given);
		return String.join(",", given);
	}

	/** A digest of the statements of a graph, whatever the order they are read in, without what the backend says about its own vocabulary (which a second closure can add). */
	private String digestOf(Graph content) {
		synchronized (digests) {
			String known = digests.get(content);
			if (known == null) {
				// the lines in the order of their text, each once, joined by a line break: the text DecUtils.digest takes, hashed as it is written, with the lines sorted in parallel
				List<String> lines = new ArrayList<>();
				content.find().forEachRemaining(t -> {
					if (!noise.test(t)) {
						lines.add(t.toString());
					}
				});
				String[] sorted = lines.toArray(new String[0]);
				java.util.Arrays.parallelSort(sorted);
				try {
					java.security.MessageDigest sha = java.security.MessageDigest.getInstance("SHA-256");
					String before = null;
					for (String line : sorted) {
						if (!line.equals(before)) {
							if (before != null) {
								sha.update((byte) '\n');
							}
							sha.update(line.getBytes(java.nio.charset.StandardCharsets.UTF_8));
							before = line;
						}
					}
					known = java.util.HexFormat.of().formatHex(sha.digest(), 0, 8);
				} catch (java.security.NoSuchAlgorithmException e) {
					throw new IllegalStateException("SHA-256 is required by every Java platform", e);
				}
				digests.put(content, known);
			}
			return known;
		}
	}

	/** Whether a type is a class of the data, which the view says as the world holds it: the view rewrites and adds only the types of DEC. */
	private static boolean isOwnType(Node type) {
		return type != null && type.isURI() && !type.getURI().startsWith(DecUtils.decPrefix);
	}

	/**
	 * What the view of a world says about a pattern, when it is what the world holds, so that the view (which makes the level of the world: the names of the worlds it cites)
	 * is not made for it: the statements of a predicate that is not cognitive, not DEC and not a type of DEC, whoever the subject is; and, for a subject that the view has no more to say about,
	 * every predicate. The view adds to what the world holds only the types and the qualifications of the worlds it cites, which have the name of a world as subject, and rewrites the
	 * attributions: a subject that has no statement with a cognitive predicate, a type of DEC or a DEC predicate, is not cited by a statement of the world, and is not the name of a counterpart,
	 * has the statements the world holds and nothing else; the same for an object that is not a term of DEC, is cited by no statement of the world and is not a name that the view gives ({@link #isViewName}: the
	 * name of a counterpart, which the view points the attributions to, and the name of the world, which the qualification of a world that disagrees with it has as its object: E09-T070). A pattern with the name of a counterpart as the
	 * subject is never served. {@code -Ddec.opt.heldRows=verify} compares what is served with the view ({@link LazyView}).
	 *
	 * @param world a named world of the reality, evaluated
	 * @param pattern what is asked
	 * @param computed ensures that the world is computed
	 * @return the statements, or null when the view has to be made
	 */
	ExtendedIterator<Triple> heldRows(DecWorld world, Triple pattern, Permeation computed) {
		Node predicate = pattern.getPredicate();
		Node subject = pattern.getSubject();
		if (predicate != null && predicate.isURI()) {
			if (declarations.isCognitive(predicate) || predicate.getURI().startsWith(DecUtils.decPrefix) || predicate.equals(RDF_TYPE) && !isOwnType(pattern.getObject())) {
				return null;
			}
		} else if (!"false".equalsIgnoreCase(System.getProperty("dec.opt.heldRows", "true").trim()) && subject != null && subject.isConcrete()
			&& !isViewName(world, subject)) {
			computed.ensure(world);
			// every predicate: the subject must have no statement the view rewrites or adds to, and no statement of the world may cite it
			for (Graph part : List.of(world.core(), world.extras())) {
				for (Triple held : part.find(subject, Node.ANY, Node.ANY).toList()) {
					Node p = held.getPredicate();
					if (declarations.isCognitive(p) || p.equals(RDF_TYPE) && !isOwnType(held.getObject()) || p.isURI() && p.getURI().startsWith(DecUtils.decPrefix)) {
						return null;
					}
				}
				for (Node cognitive : declarations.cognitivePredicates()) {
					if (part.contains(Node.ANY, cognitive, subject)) {
						return null;
					}
				}
			}
			return world.core().find(pattern).andThen(world.extras().find(pattern));
		} else if (!"false".equalsIgnoreCase(System.getProperty("dec.opt.heldRows", "true").trim()) && pattern.getObject() != null && pattern.getObject().isConcrete()
			&& !(subject != null && subject.isConcrete() && isViewName(world, subject))
			&& !(pattern.getObject().isURI() && (pattern.getObject().getURI().startsWith(DecUtils.decPrefix))) && !isViewName(world, pattern.getObject())) {
			// every subject and predicate, for an object that no cognitive statement of the world cites and that is not a name the view gives: the view says it as the world holds it
			computed.ensure(world);
			Node object = pattern.getObject();
			for (Graph part : List.of(world.core(), world.extras())) {
				for (Node cognitive : declarations.cognitivePredicates()) {
					if (part.contains(Node.ANY, cognitive, object) || part.contains(object, cognitive, Node.ANY)) {
						return null;
					}
				}
			}
			return world.core().find(pattern).andThen(world.extras().find(pattern));
		} else {
			return null;
		}
		computed.ensure(world);
		return world.core().find(pattern).andThen(world.extras().find(pattern));
	}

	/**
	 * Whether a term is a name that the view of a world gives to a world, which the statements the world holds do not have: the name of a counterpart (the view points the attributions to it, types it
	 * and qualifies it), and the name of the world itself (the qualification of a world cited in it that disagrees with it has it as the object).
	 */
	private static boolean isViewName(DecWorld world, Node term) {
		return term.isURI() && term.getURI().startsWith(DecUtils.counterpartPrefix) || world.origins().contains(term);
	}

	/**
	 * The names a request for the control of a world inside another one can use for it: the name of its counterpart, as the answers show it.
	 *
	 * @param occurrence a world of the tree
	 * @return the name of its counterpart, none if it is the graph itself or a world of the reality's context
	 */
	Set<Node> askableNames(DecWorld occurrence) {
		if (permeation == null || occurrence.context() == null || occurrence.context().isReality() || occurrence.isCircular()) {
			return Set.of();
		}
		Node name = resolve(occurrence).name();
		return name == null ? Set.of() : Set.of(name);
	}

	/**
	 * The names the answers give a world, the same in the graph that qualifies it and in the report of the controls: the forms it is cited with when it is in the context
	 * of the reality, and inside another world the name of its counterpart, or the forms of its graph when it has no counterpart.
	 * A counterpart that no answer serves (it lies only below an occurrence that is the graph itself, {@link CounterpartIndex#reached}) has no name that is registered in
	 * {@code dec:counterparts}: it has none here either, so that the report never names what the graph of the counterparts does not say.
	 *
	 * @param occurrence a world of the tree
	 * @return its names
	 */
	Collection<Node> namesOf(DecWorld occurrence) {
		return names(occurrence, false);
	}

	/**
	 * The names of an occurrence for the controls, which write them into the report: the same names, but a name that every container of the chain of the occurrence has a counterpart for is told without the
	 * index, which makes every level ({@link #reachedByItsContainers}). The graphs of the answers ask {@link #namesOf}, which keeps the index for the occurrences below the second level: it is what
	 * makes the levels below a world be controlled before the qualifications of the world are written.
	 *
	 * @param occurrence a world of the tree
	 * @return its names
	 */
	Collection<Node> namesForControls(DecWorld occurrence) {
		return names(occurrence, true);
	}

	private Collection<Node> names(DecWorld occurrence, boolean byContainers) {
		if (!NestedQualifications.isNested(occurrence)) {
			return occurrence.origins();
		}
		Node name = resolve(occurrence).name();
		if (name == null) {
			return occurrence.origins();
		}
		if (reachedAtOnce(occurrence) || byContainers && reachedByItsContainers(occurrence)) {
			// a world cited by a world of the reality's context, with a name of its own, is reached by the first step of the index: the index, which makes every level of the evaluation, is not asked
			if ("verify".equalsIgnoreCase(System.getProperty("dec.opt.lazyShape", "true").trim()) && !index().reached().contains(name)) {
				throw new IllegalStateException("the name " + name + " of a world cited by a world of the context is not reached by the index");
			}
			return List.of(name);
		}
		return index().reached().contains(name) ? List.of(name) : List.of();
	}

	/**
	 * Whether the name of an occurrence is reached without the index: it is cited by a world of the reality's context ({@link CounterpartIndex#reached} starts from the worlds of the context and
	 * takes the name of each world they cite that has one).
	 */
	private static boolean reachedAtOnce(DecWorld occurrence) {
		DecWorld container = occurrence.context();
		return container != null && container.context() != null && container.context().isReality() && !"false".equalsIgnoreCase(System.getProperty("dec.opt.lazyShape", "true").trim());
	}

	/**
	 * Whether the name of an occurrence is reached without the index, at any depth: every container of the chain from it up to the world of the reality's context has a counterpart of its own, so the walk of
	 * {@link CounterpartIndex#reached} that goes down through the occurrences with a name passes through all of them. An occurrence that several containers cite, or a container without a name, is for the index.
	 */
	private boolean reachedByItsContainers(DecWorld occurrence) {
		if ("false".equalsIgnoreCase(System.getProperty("dec.opt.lazyShape", "true").trim()) || occurrence.isInterned()) {
			return false;
		}
		DecWorld container = occurrence.context();
		while (container != null && container.context() != null && !container.context().isReality()) {
			if (container.isInterned() || resolve(container).name() == null) {
				return false;
			}
			container = container.context();
		}
		return container != null && container.context() != null && container.context().isReality();
	}

	/** The names an occurrence has in the graph of its container: the name of its counterpart, or the forms the graph is cited with. */
	private Collection<Node> namesIn(DecWorld occurrence) {
		Node name = resolve(occurrence).name();
		return name == null ? occurrence.origins() : List.of(name);
	}

	/**
	 * What a named world holds as the answers show it: its evaluated content with the attributions rewritten, so that
	 * each one points to the counterpart of the world it cites in this world, when this world cites it, and the types of the worlds it cites.
	 *
	 * @param world a named world of the reality or a counterpart, evaluated
	 * @return a new graph with its closure, the statements kept apart, and the types and qualifications of the worlds cited in it
	 */
	Graph viewOf(DecWorld world) {
		return viewOf(world, List.of(world));
	}

	/** The view of a world, with the qualifications of every occurrence that is the same counterpart. */
	private Graph viewOf(DecWorld world, List<DecWorld> same) {
		permeation.ensure(world);
		Graph view = GraphFactory.createDefaultGraph();
		copy(world, world.core(), view);
		copy(world, world.extras(), view);
		// the occurrences that are the same counterpart cite worlds of their own chains (the circular ones have the name of theirs): the view says what each of them cites
		same.forEach(occurrence -> occurrence.children().values().forEach(cited -> {
			if (NestedQualifications.isNested(world)) {
				// the view of a counterpart computes the counterparts it cites, with every occurrence of each
				Node name = resolve(cited).name();
				(name == null ? List.of(cited) : index().membersOf().getOrDefault(name, List.of(cited))).forEach(permeation::ensure);
			}
			// a circular counterpart of a named world has the name of its own chain: only the container whose chain it is tells it; a world without a name has no chain of its own, so the view tells what all its occurrences cite
			if (occurrence == world || !cited.isCircular() || world.kind() == DecWorld.Kind.ANONYMOUS) {
				writeTypes(view, cited);
			}
		}));
		qualifications.writeIn(same, view, this::namesOf);
		AnswerVocabulary.dropRedundantTypes(view, world.declared());
		return view;
	}

	/** What the graph of a container says about a world it cites: its types and, for a circular counterpart, that it is one, with the name the container uses for it. */
	private void writeTypes(Graph view, DecWorld cited) {
		writeTypes(view, cited, Set.of());
	}

	private void writeTypes(Graph view, DecWorld cited, Collection<String> alsoTyped) {
		if (cited.kind() == DecWorld.Kind.ANONYMOUS && resolve(cited).name() == null) {
			// a world without a name that cites itself, in a container of the reality: it is its container, which has no name to be typed with (it does not appear)
			return;
		}
		AnswerVocabulary.addTypes(view, cited, namesIn(cited), false, alsoTyped);
		// a circular counterpart that is its container (a graph that cites itself) is no counterpart and has no name to be qualified with
		if (cited.isCircular() && resolve(cited).name() != null) {
			namesIn(cited).forEach(name -> view.add(Triple.create(name, RDF_TYPE, CIRCULAR)));
		}
	}

	/** Copies the statements of a graph of the world into the view; an attribution of a world the world cites goes to the counterpart. */
	private void copy(DecWorld world, Graph source, Graph view) {
		source.find().forEachRemaining(t -> view.add(declarations.isCognitive(t.getPredicate()) ? attribution(world, t) : t));
	}

	/**
	 * The attribution with the counterpart of the cited world in place of its name, or as it is when the world has no
	 * counterpart of it (nothing to point to: the registry makes an occurrence for every attribution the world declares or receives, and the
	 * ones that are the graph itself keep its name). The world is the object of a direct predicate and the subject of a reverse one, so
	 * the counterpart goes on the side where the declaration says the world is.
	 */
	private Triple attribution(DecWorld world, Triple t) {
		Node predicate = t.getPredicate();
		Node subject = t.getSubject();
		Node object = t.getObject();
		if (!declarations.forwardTypes(predicate).isEmpty()) {
			object = counterpartOr(citedBy(world, t, object), object);
		}
		if (!declarations.reverseTypes(predicate).isEmpty()) {
			subject = counterpartOr(citedBy(world, t, subject), subject);
		}
		return Triple.create(subject, predicate, object);
	}

	/** The name of the counterpart of a cited world, or the term the statement has when the world is not cited or is the graph itself. */
	private Node counterpartOr(DecWorld cited, Node term) {
		if (cited == null) {
			return term;
		}
		Node name = resolve(cited).name();
		return name == null ? term : name;
	}

	/**
	 * The world a statement of {@code world} cites with {@code node}: the named world of that name, or the world without a name
	 * that the statement's actor and predicate cite with that form (a triple term, or a reification node described in the world).
	 * Null if the world cites none with it.
	 */
	private DecWorld citedBy(DecWorld world, Triple t, Node node) {
		DecWorld named = world.children().get(Citations.key(aliases.canon(node)));
		if (named != null) {
			return named;
		}
		DecWorld unnamed = world.children().get(Citations.anonymousKey(t, node, aliases));
		return unnamed != null && unnamed.origins().contains(node) ? unnamed : null;
	}

	/** The counterparts by name, built the first time they are needed: every occurrence is told apart, which computes what it holds. */
	private CounterpartIndex index() {
		CounterpartIndex known = index;
		if (known == null) {
			synchronized (this) {
				known = index;
				if (known == null) {
					CounterpartIndex built = CounterpartIndex.build(root, occurrences(), occurrence -> resolve(occurrence).name());
					built.byName().forEach((name, first) -> stats.counterpart(first.depth(), built.membersOf().get(name).size()));
					known = built;
					index = known;
				}
			}
		}
		return known;
	}

	/**
	 * The graph of a counterpart.
	 *
	 * @param name a graph name
	 * @return the counterpart's view, the graph {@code dec:counterparts} for its own name, or null if the name is not a counterpart of this evaluation
	 */
	Graph view(Node name) {
		if (COUNTERPARTS_GRAPH.equals(name)) {
			return views.computeIfAbsent(name, n -> whichWorld());
		}
		if (permeation == null || !name.isURI() || !name.getURI().startsWith(DecUtils.counterpartPrefix)) {
			return null;
		}
		CounterpartIndex known = index();
		DecWorld occurrence = known.reached().contains(name) ? known.byName().get(name) : null;
		return occurrence == null ? null : views.computeIfAbsent(name, n -> viewOf(occurrence, known.membersOf().get(name)));
	}

	/**
	 * The terms a declared statement has for an object the answers show as a counterpart: an update that binds the
	 * counterpart name (a {@code DELETE WHERE} over the attributions of a world) must reach the statements as they were
	 * declared, with the graph name, or with each of the forms a world without a name is cited with. Only the counterparts
	 * cited inside the world {@code graph} are mapped.
	 *
	 * @param graph the name of the graph the statement is declared in
	 * @param term the subject (of a reverse attribution) or the object (of a direct one) of the statement, as the update gives it
	 * @return the graph the counterpart is of, or the forms of the world without a name, or the term itself if it is no counterpart cited in {@code graph}
	 */
	List<Node> declaredNames(Node graph, Node term) {
		if (permeation == null || !term.isURI() || !term.getURI().startsWith(DecUtils.counterpartPrefix)) {
			return List.of(term);
		}
		CounterpartIndex known = index();
		for (DecWorld occurrence : known.membersOf().getOrDefault(term, List.of())) {
			for (DecWorld container : known.containers().getOrDefault(occurrence, List.of())) {
				if (container.kind() == DecWorld.Kind.NAMED && container.origins().contains(graph)) {
					return occurrence.kind() == DecWorld.Kind.NAMED ? List.of(occurrence.origins().iterator().next()) : List.copyOf(occurrence.origins());
				}
			}
		}
		return List.of(term);
	}

	/**
	 * Writes what the default graph says about the worlds cited by a world of the reality that has no name: it has no graph of its own, so the types of what it
	 * cites (and {@code dec:circularWorld} for a circular counterpart) are in the default graph, where its content is. The types a world has in the
	 * context of a graph, and the circular counterparts that graph cites, are in the graph of that context ({@link #viewOf}); no name of a counterpart is written
	 * in the default graph for anything else, and whose counterpart each name is goes into {@link #COUNTERPARTS_GRAPH}.
	 *
	 * @param defaultView the default graph of the answer
	 */
	void describe(Graph defaultView) {
		if (root != null) {
			for (DecWorld nameless : root.children().values()) {
				if (nameless.kind() == DecWorld.Kind.ANONYMOUS) {
					nameless.children().values().forEach(cited -> writeTypes(defaultView, cited, typesInTheReality(cited)));
				}
			}
		}
	}

	/** The types that the reality gives to the graph that an occurrence is, when the occurrence is that graph itself (it has the name the reality uses for it): none otherwise. */
	private Collection<String> typesInTheReality(DecWorld occurrence) {
		if (occurrence.kind() != DecWorld.Kind.NAMED || resolve(occurrence).name() != null) {
			return Set.of();
		}
		DecWorld twin = root.children().get(Citations.key(aliases.canon(occurrence.origins().iterator().next())));
		return twin == null ? Set.of() : twin.types();
	}

	/**
	 * Writes into the default graph the qualifications of the worlds cited by a world of the reality that has no name: it has no graph of its own, so what the controls
	 * say about them is where its content and the types of what it cites are ({@link #describe}). Not part of {@link #describe}, which depends on the tree alone.
	 *
	 * @param defaultView the default graph of the answer
	 */
	void qualifyNameless(Graph defaultView) {
		if (root != null) {
			List<DecWorld> nameless = root.children().values().stream().filter(world -> world.kind() == DecWorld.Kind.ANONYMOUS).toList();
			qualifications.writeIn(nameless, defaultView, this::namesOf);
		}
	}

	/**
	 * The graph {@code dec:counterparts}: {@code <counterpart> dec:counterpartOf <world>} for each form the world is cited with, and the readable label
	 * of the counterpart; a function of the occurrences alone.
	 */
	private Graph whichWorld() {
		Graph graph = GraphFactory.createDefaultGraph();
		if (root == null) {
			return graph;
		}
		CounterpartIndex known = index();
		for (Map.Entry<Node, List<DecWorld>> counterpart : known.membersOf().entrySet()) {
			if (!known.reached().contains(counterpart.getKey())) {
				continue;
			}
			Set<Node> forms = new LinkedHashSet<>();
			Set<DecWorld> sameCounterpart = Collections.newSetFromMap(new IdentityHashMap<>());
			sameCounterpart.addAll(counterpart.getValue());
			// the counterpart cited inside itself (a world that receives the citation of itself) is no context of its own to tell
			counterpart.getValue().forEach(occurrence -> forms.addAll(occurrence.origins()));
			forms.forEach(world -> graph.add(Triple.create(counterpart.getKey(), COUNTERPART_OF, world)));
			graph.add(Triple.create(counterpart.getKey(), LABEL, NodeFactory.createLiteralLang(labels.label(forms, labels.ways(counterpart.getValue(), known, sameCounterpart)), "en")));
		}
		return graph;
	}
}
