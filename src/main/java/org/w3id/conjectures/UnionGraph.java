/*
 * SPDX-License-Identifier: MIT
 * UnionGraph.java - the content of a world as a stack of graphs that are shared, not as a copy ("nuclei per differenza").
 */
package org.w3id.conjectures;

import java.util.ArrayList;
import java.util.List;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.util.iterator.ExtendedIterator;

/**
 * A read-only graph that is the union of other graphs, read in place. The content of a world is what its graph declares, plus what its donors hand
 * on, plus what the backend derived: the first is one object for all the occurrences of a graph, the second is the layers of the graphs that the
 * donors handed on, and the third is made of graphs that are shared by the worlds with the same schema and the same layers. A world is its difference
 * from what it is made of, and building it costs the number of layers and not the number of statements. The statements are a set: one that is in two
 * layers is read once, which costs a lookup in the earlier layers for every statement of a later one, so a world is read in full only when something
 * asks for all its statements (a view of a counterpart, a comparison); what a world hands on and the inference ask the layers one by one, and once.
 *
 * <p>The layers are graphs nobody writes after the world is computed, and a layer that is itself a {@code UnionGraph} is taken layer by layer, so a
 * layer is always a plain graph and a statement is looked up in as many graphs as the world has sources, not as deep as the chain of donors. Two
 * unions with the same layers in the same order are the same content ({@link #sameLayers}), which is how worlds that receive the same are
 * recognised without reading anything; a union that would have more than {@value #MAX_LAYERS} layers is copied into one graph.
 *
 * <p>State: the layers (immutable) and the count of the statements, computed when first asked (it reads every layer: nothing on the path of a world
 * asks for it). Used by {@link Permeation}, {@link RdfsClosure}, {@link Contents}.
 */
final class UnionGraph extends GraphBase {
	/** More layers than this are copied into one graph: a lookup visits every layer. */
	private static final int MAX_LAYERS = 48;

	private final Graph[] layers;
	private volatile int size = -1;

	private UnionGraph(Graph[] layers) {
		this.layers = layers;
	}

	/**
	 * The union of some graphs, taken layer by layer, without a layer twice and without an empty one.
	 *
	 * @param parts the graphs, the first the one that is read first; a null is ignored
	 * @return an empty graph, the only layer if there is one, else a union; a copy if the union would have too many layers
	 */
	static Graph of(List<? extends Graph> parts) {
		List<Graph> flat = new ArrayList<>(parts.size() + 4);
		for (Graph part : parts) {
			if (part == null) {
				continue;
			}
			if (part instanceof UnionGraph union) {
				for (Graph layer : union.layers) {
					addOnce(flat, layer);
				}
			} else {
				addOnce(flat, part);
			}
		}
		if (flat.isEmpty()) {
			return new SetGraph();
		}
		if (flat.size() == 1) {
			return flat.get(0);
		}
		if (flat.size() > MAX_LAYERS) {
			Graph copy = new SetGraph();
			for (Graph layer : flat) {
				layer.find().forEachRemaining(copy::add);
			}
			return copy;
		}
		return new UnionGraph(flat.toArray(new Graph[0]));
	}

	private static void addOnce(List<Graph> flat, Graph layer) {
		for (Graph seen : flat) {
			if (seen == layer) {
				return;
			}
		}
		if (!layer.isEmpty()) {
			flat.add(layer);
		}
	}

	/**
	 * The graphs a graph is made of.
	 *
	 * @param graph a graph
	 * @return its layers if it is a union, else the graph itself
	 */
	static List<Graph> layersOf(Graph graph) {
		return graph instanceof UnionGraph union ? List.of(union.layers) : List.of(graph);
	}

	/**
	 * Whether two graphs are made of the same layers in the same order, which makes them the same content without reading it.
	 *
	 * @param a a graph
	 * @param b a graph
	 * @return true if both are made of the same graphs
	 */
	static boolean sameLayers(Graph a, Graph b) {
		Graph[] mine = a instanceof UnionGraph union ? union.layers : new Graph[] {a};
		Graph[] theirs = b instanceof UnionGraph union ? union.layers : new Graph[] {b};
		if (mine.length != theirs.length) {
			return false;
		}
		for (int i = 0; i < mine.length; i++) {
			if (mine[i] != theirs[i]) {
				return false;
			}
		}
		return true;
	}

	/**
	 * A number that two graphs that {@link Contents.Comparisons} takes as the same have in common: the number and the sizes of the layers.
	 *
	 * @param graph a graph
	 * @return the number
	 */
	static int fingerprint(Graph graph) {
		if (graph instanceof UnionGraph union) {
			int h = union.layers.length;
			for (Graph layer : union.layers) {
				h = h * 31 + layer.size();
			}
			return h;
		}
		return graph.size();
	}

	@Override
	protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
		ExtendedIterator<Triple> found = layers[0].find(pattern);
		for (int i = 1; i < layers.length; i++) {
			int before = i;
			found = found.andThen(layers[i].find(pattern).filterDrop(t -> inLayersBefore(before, t)));
		}
		return found;
	}

	private boolean inLayersBefore(int end, Triple t) {
		for (int i = 0; i < end; i++) {
			if (layers[i].contains(t)) {
				return true;
			}
		}
		return false;
	}

	@Override
	protected boolean graphBaseContains(Triple t) {
		return inLayersBefore(layers.length, t);
	}

	@Override
	protected int graphBaseSize() {
		int known = size;
		if (known < 0) {
			known = layers[0].size();
			for (int i = 1; i < layers.length; i++) {
				var triples = layers[i].find();
				try {
					while (triples.hasNext()) {
						if (!inLayersBefore(i, triples.next())) {
							known++;
						}
					}
				} finally {
					triples.close();
				}
			}
			size = known;
		}
		return known;
	}

	@Override
	public void performAdd(Triple t) {
		throw new UnsupportedOperationException("the content of a world is read only");
	}

	@Override
	public void performDelete(Triple t) {
		throw new UnsupportedOperationException("the content of a world is read only");
	}
}
