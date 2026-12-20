/*
 * SPDX-License-Identifier: MIT
 * HandedOn.java - what a world gives to the worlds that receive it: its non-trivial statements without invented blank nodes.
 */
package org.w3id.conjectures;

import java.util.Set;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * What a world gives to the worlds that receive it, in the two cases where it is the closure of the world and not what the world starts from: a world closed
 * under an identity or a classic reification, whose names the closure has replaced. It is its non-trivial statements without the blank nodes the backend invented,
 * and the statements that were written, trivial or not (decision of the user of 2026-12-05, PM-7-389-1: a statement with a subject in the RDF, RDFS, OWL or XSD
 * namespace that a world is given passes on as any other). Statements that the backend produces about its own vocabulary come and go with the size of the
 * input and are not content, and statements with blank nodes it invented are renamed at every computation. A statement is handed on unless it mentions a
 * blank node the backend invented, that is one that no declared graph holds.
 *
 * <p>Place in the model: used by {@link Permeation} for the worlds closed under an identity, by {@link BackendClosure} for the rounds of the identity, and by
 * {@link Discovery} for the statements it follows. Only static functions.
 */
final class HandedOn {
	/** Not instantiable: the class only holds static functions. */
	private HandedOn() {
	}

	/**
	 * Whether a statement is handed on.
	 *
	 * @param t the statement
	 * @param declaredBlanks the blank nodes that the declared graphs hold
	 * @return true unless it mentions a blank node that no declared graph holds
	 */
	static boolean isHandedOn(Triple t, Set<Node> declaredBlanks) {
		return (!t.getSubject().isBlank() || declaredBlanks.contains(t.getSubject()))
			&& (!t.getObject().isBlank() || declaredBlanks.contains(t.getObject()));
	}

	/** Whether the closure of a world holds a statement with a blank node that the backend invented. */
	static boolean inventsBlanks(Graph core, Set<Node> declaredBlanks) {
		var triples = core.find();
		try {
			while (triples.hasNext()) {
				Triple t = triples.next();
				if ((t.getSubject().isBlank() && !declaredBlanks.contains(t.getSubject())) || (t.getObject().isBlank() && !declaredBlanks.contains(t.getObject()))) {
					return true;
				}
			}
			return false;
		} finally {
			triples.close();
		}
	}

	/**
	 * What a world with this content gives to the worlds that receive it.
	 *
	 * @param core the content of the world
	 * @param declaredBlanks the blank nodes that the declared graphs hold
	 * @return a new graph with the non-trivial statements that are handed on
	 */
	static Graph of(Graph core, Set<Node> declaredBlanks) {
		Graph given = new SetGraph();
		core.find().forEachRemaining(t -> {
			if (!DecUtils.isTrivial(t) && isHandedOn(t, declaredBlanks)) {
				given.add(t);
			}
		});
		return given;
	}

	/**
	 * What a world closed under an identity gives: the statements of {@link #of(Graph, Set)} and, of the statements that the world was given, the trivial ones too.
	 *
	 * @param core the content of the world
	 * @param written what the world was given, before the closure: what it declares and what the donors handed on
	 * @param declaredBlanks the blank nodes that the declared graphs hold
	 * @return a new graph
	 */
	static Graph of(Graph core, Graph written, Set<Node> declaredBlanks) {
		Graph given = of(core, declaredBlanks);
		written.find().forEachRemaining(t -> {
			if (DecUtils.isTrivial(t) && isHandedOn(t, declaredBlanks)) {
				given.add(t);
			}
		});
		return given;
	}
}
