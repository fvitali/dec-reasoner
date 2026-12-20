/*
 * SPDX-License-Identifier: MIT
 * AnswerVocabulary.java - the vocabulary DEC adds to the default graph of an answer.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.RDF_TYPE;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;

/**
 * What {@link Evaluation} says in the default graph of an answer about the worlds and the predicates, besides the content: the
 * types of the worlds a governing statement cites and {@code dec:cognitivePredicate} (the incompatibility of epistemic and delusional is dealt with by {@link WorldControls}). Everything here is written in the answer only, never in the store and
 * never as input of the inference. No state: static functions of the graph they are given.
 */
final class AnswerVocabulary {

	private static final Node COGNITIVE_PREDICATE = NodeFactory.createURI(DecUtils.cognitivePredicate);

	private AnswerVocabulary() {
	}

	/**
	 * The vocabulary DEC adds on top of the types, in the answer only and whichever backend is in use: every cognitive predicate is a
	 * {@code dec:cognitivePredicate}. The worlds are not given a class of their own: the answers write only the most specific type of a world
	 * and the hierarchy of the types is not computed.
	 */
	static void addCognitive(Graph view, Declarations declarations) {
		declarations.cognitivePredicates().forEach(p -> view.add(Triple.create(p, RDF_TYPE, COGNITIVE_PREDICATE)));
	}

	/**
	 * The types of a world cited by governing statements, as statements of the graph of its context ({@code :g a dec:doxasticWorld},
	 * {@code :g a dec:epistemicWorld}): the most specific ones ({@link #mostSpecific}), because the type of a world is a list and the hierarchy of the types is not computed.
	 *
	 * @param view the graph of the context, the default graph for the worlds of the reality
	 * @param world the world, with its types in that context
	 * @param names the names the context uses for it: its graph names, or the name of its counterpart
	 * @param onlyGoverned whether a world that no governing statement cites is left out: in the reality a direct declaration is already there, as declared
	 */
	static void addTypes(Graph view, DecWorld world, Iterable<Node> names, boolean onlyGoverned) {
		addTypes(view, world, names, onlyGoverned, List.of());
	}

	/**
	 * The same, for a world whose name is also the name of a world that the graph already types for another reason (a graph of the reality that a world without
	 * a name cites: the graph is one, with one name, in the default graph): the types of the two together say which are the most specific, and the world writes
	 * only the ones of its own that stay.
	 *
	 * @param view the graph of the context
	 * @param world the world, with its types in that context
	 * @param names the names the context uses for it
	 * @param onlyGoverned whether a world that no governing statement cites is left out
	 * @param alsoTyped the types that the same name has in the same graph from elsewhere
	 */
	static void addTypes(Graph view, DecWorld world, Iterable<Node> names, boolean onlyGoverned, Collection<String> alsoTyped) {
		if (!onlyGoverned || world.isGoverned()) {
			Set<String> together = new TreeSet<>(world.types());
			together.addAll(alsoTyped);
			for (String type : mostSpecific(world.types())) {
				if (alsoTyped.isEmpty() || mostSpecific(together).contains(type)) {
					Node typeNode = NodeFactory.createURI(DecUtils.decPrefix + type + "World");
					names.forEach(name -> view.add(Triple.create(name, RDF_TYPE, typeNode)));
				}
			}
		}
	}

	/**
	 * Removes from an answer the types that another type of the same name in the same graph makes redundant ({@link #mostSpecific}): a world is typed by the
	 * answers with the most specific of its types, whatever put the others there (a world inside a shared one gives the shared world's content, with the types the
	 * answer wrote in it, to the worlds that receive it, so a graph can read the types of a name from more than one place).
	 *
	 * The types that the world itself declares stay, as declared: they are the data, not what the answer says of them.
	 *
	 * @param view the graph of the answer, changed
	 * @param declared the statements the world of the answer declares, which are kept
	 * @param alongside the graphs that are read with it for the answer, which also tell the types of a name and are not changed
	 */
	static void dropRedundantTypes(Graph view, Graph declared, Graph... alongside) {
		Map<Node, Set<String>> typesOf = new HashMap<>();
		Stream.concat(Stream.of(view), Stream.of(alongside)).forEach(graph -> graph.find(Node.ANY, RDF_TYPE, Node.ANY).forEachRemaining(t -> {
			String type = worldType(t.getObject());
			if (type != null) {
				typesOf.computeIfAbsent(t.getSubject(), k -> new TreeSet<>()).add(type);
			}
		}));
		List<Triple> redundant = new ArrayList<>();
		view.find(Node.ANY, RDF_TYPE, Node.ANY).forEachRemaining(t -> {
			String type = worldType(t.getObject());
			if (type != null && !mostSpecific(typesOf.get(t.getSubject())).contains(type) && !declared.contains(t)) {
				redundant.add(t);
			}
		});
		redundant.forEach(view::delete);
	}

	/** The type that a DEC world class says ({@code dec:doxasticWorld} is {@code doxastic}), or null for any other term. */
	private static String worldType(Node term) {
		if (!term.isURI() || !term.getURI().startsWith(DecUtils.decPrefix) || !term.getURI().endsWith("World")) {
			return null;
		}
		String type = term.getURI().substring(DecUtils.decPrefix.length(), term.getURI().length() - "World".length());
		return Set.of("doxastic", "epistemic", "conjectural", "shared").contains(type) ? type : null;
	}

	/**
	 * The types of a world that no other of its types makes redundant, by the hierarchy of the user (2026-11-29): a doxastic world is the generic one, above
	 * the epistemic and the conjectural. A shared world is not below the epistemic one (it is no cognitive world, only a fragment that the worlds hold), so a world that
	 * is epistemic and shared says both types. The world has all of them for the permeation, the answers say the specific ones
	 * (a world that is believed by Alice and known by Bruno is epistemic). Verbatim is on its own branch and always stays.
	 *
	 * @param types the types of a world, as the permeation has them
	 * @return the types the answers write, in the same order
	 */
	static List<String> mostSpecific(Collection<String> types) {
		boolean specific = types.contains("epistemic") || types.contains("conjectural") || types.contains("shared");
		return types.stream().filter(type -> !(type.equals("doxastic") && specific)).toList();
	}
}
