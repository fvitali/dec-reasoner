/*
 * SPDX-License-Identifier: MIT
 * Citations.java - reads which worlds a statement cites, and with what type, and the content of a world by name.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.RDF_OBJECT;
import static org.w3id.conjectures.DecUtils.RDF_PREDICATE;
import static org.w3id.conjectures.DecUtils.RDF_SUBJECT;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * What the declared data cite. A statement cites a world by a direct type declaration ({@code :g a dec:epistemicWorld}) or by a governing
 * predicate, direct or reverse ({@link Declarations}); the world is a graph name, a triple term or a complete reification. The reading is
 * the same for the registry that builds the worlds ({@link WorldRegistry}) and for the model of the circles ({@link CitationCircles}),
 * which is why it lives apart from both. It also holds the declared content of a world by name, which with transparency is the union of
 * the graphs of all the names that are one world ({@link WorldAliases}). A citation of a shared world with a governing predicate is not read: it is inert.
 *
 * <p>State: the declarations, the declared named graphs, the aliases, the declared reality, and three caches built when first asked for (the
 * complete reifications of each owner, the unions of graphs, the names of the shared worlds); one instance per pass of an evaluation, created by {@link WorldRegistry}.
 * Nothing static but the constants and the naming of keys.
 */
final class Citations {
	/**
	 * The owner of the worlds cited in the reality: not a graph name, only the place in the model of the citations and in the
	 * lookup of the reifications. A named world owns what it cites, a world without a name belongs to the owner of its context.
	 */
	static final Node REALITY_OWNER = NodeFactory.createURI("urn:dec:owner:reality");

	/**
	 * A citation of a world found in a statement.
	 *
	 * @param key the key of the world among its siblings: {@code g:<name>} or {@code a:<actor>|<predicate>}
	 * @param name the graph name, or null for a world without a name of its own
	 * @param content the triple this citation adds to a world without a name, or null for a named graph
	 * @param origin the form the statement cites the world with (graph name, triple term, reification node)
	 * @param type the DEC type this citation attributes
	 * @param governing whether it comes from a governing predicate rather than a direct type declaration
	 * @param statement the citing statement when the world is cited as a triple term or a reification node, else null
	 * @param owner the owner the statement was read under, for a world without a name (where a reification node is described), else null
	 */
	record Citation(String key, Node name, Triple content, Node origin, String type, boolean governing, Triple statement, Node owner) {
	}

	private final Declarations declarations;
	private final Map<Node, Graph> named;
	private final WorldAliases aliases;
	/** The declared default graph. */
	private final Graph realityGraph;
	/** The complete reifications of each owner, read from the graph where they are described, built the first time they are asked for. */
	private final Map<Node, Map<Node, Triple>> reifications = new HashMap<>();
	/** The content of the worlds with more than one name, united, built the first time it is asked for. */
	private final Map<Node, Graph> unions = new HashMap<>();
	/** The names of the shared worlds, which the data declare ({@code :S a dec:sharedWorld}); built the first time it is asked for. */
	private volatile Set<Node> sharedNames;

	/**
	 * Creates the reader for one pass.
	 *
	 * @param declarations the global declarations, which say which predicates cite a world
	 * @param named the declared named graphs, by name
	 * @param aliases the names of worlds that are one world
	 * @param realityGraph the declared default graph, where the reifications of the reality are described
	 */
	Citations(Declarations declarations, Map<Node, Graph> named, WorldAliases aliases, Graph realityGraph) {
		this.declarations = declarations;
		this.named = named;
		this.aliases = aliases;
		this.realityGraph = realityGraph;
	}

	/** The declared content of the world of a representative: the graph of the name, or the union of the graphs of all the names that are one. */
	Graph graphOf(Node representative) {
		if (aliases.isEmpty()) {
			return named.get(representative);
		}
		return unions.computeIfAbsent(representative, rep -> {
			List<Node> members = aliases.members(rep);
			if (members.size() == 1) {
				return named.get(rep);
			}
			Graph union = GraphFactory.createDefaultGraph();
			for (Node member : members) {
				Graph part = named.get(member);
				if (part != null) {
					part.find().forEachRemaining(union::add);
				}
			}
			return union;
		});
	}

	/**
	 * The complete reifications that the graph of an owner describes: the node and the triple it reifies. A reification is read
	 * in the graph where it is described, so the same node can reify different triples in different graphs.
	 */
	private Map<Node, Triple> reificationsOf(Node owner) {
		return reifications.computeIfAbsent(owner, k -> {
			Graph graph = REALITY_OWNER.equals(k) ? realityGraph : graphOf(k);
			Map<Node, Node[]> components = new HashMap<>();
			if (graph != null) {
				graph.find().forEachRemaining(t -> {
					Node p = t.getPredicate();
					int slot = p.equals(RDF_SUBJECT) ? 0 : p.equals(RDF_PREDICATE) ? 1 : p.equals(RDF_OBJECT) ? 2 : -1;
					if (slot >= 0) {
						Node[] known = components.computeIfAbsent(t.getSubject(), n -> new Node[3]);
						if (known[slot] == null || known[slot].toString().compareTo(t.getObject().toString()) > 0) {
							known[slot] = t.getObject();
						}
					}
				});
			}
			Map<Node, Triple> complete = new HashMap<>();
			components.forEach((node, c) -> {
				if (c[0] != null && c[1] != null && c[2] != null) {
					complete.put(node, Triple.create(c[0], c[1], c[2]));
				}
			});
			return complete;
		});
	}

	/**
	 * The key of a named world among its siblings in {@link DecWorld#children()}.
	 *
	 * @param name the graph name of the world
	 * @return the key, {@code g:<name>}
	 */
	static String key(Node name) {
		return "g:" + name;
	}

	/**
	 * The place of the world a citation cites in the model of the citations: its name for a named world, and for a world
	 * without a name the form it is cited with, under the owner of the context (a form is a value, a triple term or a
	 * reification node: it is the same wherever it is cited in the same owner, so a chain of reifications that cites itself
	 * is a circle and a finite nesting of triple terms is not).
	 */
	static Node modelNode(Node owner, Citation citation) {
		return citation.name() != null ? citation.name() : modelNode(owner, citation.origin());
	}

	/** The model node of a world without a name cited with a form under an owner. */
	static Node modelNode(Node owner, Node form) {
		return NodeFactory.createURI("urn:dec:anonymous:" + owner + "|" + form);
	}

	/**
	 * Whether a statement has the shape of a citation: a direct type declaration, or a governing predicate (direct or reverse). Whether
	 * it cites a world, and which, depends on the owner it is read under ({@link #of}), because a node is a reification
	 * only in the graph that describes it.
	 */
	boolean isCitingShape(Triple t) {
		return Declarations.declaredWorldType(t) != null || !declarations.forwardTypes(t.getPredicate()).isEmpty()
			|| !declarations.reverseTypes(t.getPredicate()).isEmpty();
	}

	/**
	 * The worlds a statement cites: by a direct type declaration, by a forward governing predicate, by a reverse one.
	 *
	 * @param t the statement
	 * @param owner the owner of the context that holds it (the reality, a named graph, or for a world without a name the owner of its context): where the reifications are read
	 * @return the citations, except those of a shared world: a statement that cites a shared world with a governing predicate cites nothing
	 */
	List<Citation> of(Triple t, Node owner) {
		List<Citation> citing = citationsOf(t, owner);
		if (citing.stream().noneMatch(c -> c.governing() && c.name() != null)) {
			return citing;
		}
		// the citation of a shared world is inert: a shared world is known to every world, so saying that somebody knows, believes or supposes it adds nothing
		// to the world that says it nor to what the somebody believes; the statement stays in the answer as written and makes no world, no type and no circle
		Set<Node> shared = sharedNames();
		List<Citation> found = new ArrayList<>(citing.size());
		for (Citation citation : citing) {
			if (!(citation.governing() && citation.name() != null && shared.contains(citation.name()))) {
				found.add(citation);
			}
		}
		return found;
	}

	/** The names of the shared worlds of the data: the subjects of a declaration {@code a dec:sharedWorld} in the reality or in any declared graph, by representative. */
	private Set<Node> sharedNames() {
		if (sharedNames == null) {
			Set<Node> names = new HashSet<>();
			Node shared = DecUtils.SHARED_WORLD;
			if (realityGraph != null) {
				realityGraph.find(Node.ANY, DecUtils.RDF_TYPE, shared).forEachRemaining(t -> names.add(aliases.canon(t.getSubject())));
			}
			for (Graph graph : named.values()) {
				graph.find(Node.ANY, DecUtils.RDF_TYPE, shared).forEachRemaining(t -> names.add(aliases.canon(t.getSubject())));
			}
			sharedNames = names;
		}
		return sharedNames;
	}

	/** The worlds a statement cites, shared ones included. */
	private List<Citation> citationsOf(Triple t, Node owner) {
		List<Citation> found = new ArrayList<>(2);
		String declared = Declarations.declaredWorldType(t);
		if (declared != null) {
			Citation citation = citationOf(t.getSubject(), owner, declared, false, t);
			if (citation != null && citation.name() != null) {
				found.add(citation);
			}
		}
		// a predicate declared with several types attributes all of them
		for (String forward : declarations.forwardTypes(t.getPredicate())) {
			addIfPresent(found, citationOf(t.getObject(), owner, forward, true, t));
		}
		for (String reverse : declarations.reverseTypes(t.getPredicate())) {
			addIfPresent(found, citationOf(t.getSubject(), owner, reverse, true, t));
		}
		return found;
	}

	/** Adds a citation to the list unless the node could not cite a world (it was null). */
	private static void addIfPresent(List<Citation> found, Citation citation) {
		if (citation != null) {
			found.add(citation);
		}
	}

	/** How a node cites a world, or null when it cannot (a literal): a triple term, a reification, or a graph name. */
	private Citation citationOf(Node node, Node owner, String type, boolean governing, Triple statement) {
		if (node.isNodeTriple()) {
			return anonymous(node.getTriple(), node, type, governing, statement, owner);
		}
		// a complete reification wins over a graph name
		Triple reified = reificationsOf(owner).get(node);
		if (reified != null) {
			return anonymous(reified, node, type, governing, statement, owner);
		}
		if (node.isURI() || node.isBlank()) {
			Node name = aliases.canon(node);
			return new Citation(key(name), name, null, node, type, governing, null, null);
		}
		return null;
	}

	/**
	 * A citation of a world without a name of its own. Its key is the actor and the predicate of the citing statement:
	 * every content cited with the same actor and predicate in one context belongs to one world,
	 * "Alice's beliefs in the reality", so the inference goes across them.
	 */
	private Citation anonymous(Triple content, Node origin, String type, boolean governing, Triple statement, Node owner) {
		return new Citation(anonymousKey(statement, origin, aliases), null, content, origin, type, governing, statement, owner);
	}

	/**
	 * The key of a world without a name among its siblings: {@code a:<actor>|<predicate>}, where the actor is the other end of
	 * the citing statement, whichever end the cited world is.
	 *
	 * @param statement the citing statement
	 * @param origin the form the statement cites the world with, one of its ends
	 * @param aliases the actors that are one actor (transparency): the actor in the key is the representative of its class
	 * @return the key
	 */
	static String anonymousKey(Triple statement, Node origin, WorldAliases aliases) {
		Node actor = statement.getObject().equals(origin) ? statement.getSubject() : statement.getObject();
		return "a:" + aliases.actor(actor) + "|" + statement.getPredicate();
	}
}
