/*
 * SPDX-License-Identifier: MIT
 * WrittenCircles.java - tells circular the worlds of a circle of citations with a negation that the worlds write.
 */
package org.w3id.conjectures;

import static org.w3id.conjectures.DecUtils.RDF_TYPE;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;

/**
 * The answer's side of the circles that the worlds write (decision of the user of 2026-12-15 on the liar of two worlds, PM-9-554-1, the same outcome as the liar of one world,
 * {@link DeclaredDelusions}): a graph whose citations close a group with the citations of other graphs, and that holds a negation (a delusional citation between two worlds of the
 * group), is {@code :w a dec:circularWorld} in the default graph, whatever the number of worlds of the circle and wherever the circle is entered. The registry does not evaluate the citations of the circle ({@link WorldRegistry#cite}), so the worlds keep their own
 * statements and nothing rises through them; here the worlds are only qualified. A graph cited inside another world (a counterpart, because a citation outside the circle led there) is
 * qualified in the graph of that container, as every qualification of a world below the reality is ({@link NestedQualifications}).
 *
 * <p>A circle without a negation (Harald and the Gazette), one that only the reality closes, or that a world closes only with what it receives from the reality (the conjectures of
 * the Modigliani heads), is not suspended: it is evaluated and marked as before. Nothing static, nothing to do when no circle is suspended.
 */
final class WrittenCircles {
	private static final Node CIRCULAR = NodeFactory.createURI(DecUtils.circularWorld);

	private WrittenCircles() {
	}

	/**
	 * Writes the circular qualification of the worlds of every written circle: in {@code out} for the worlds of the reality, in {@code nested} for the worlds below another one.
	 *
	 * @param reality the root of the tree of worlds
	 * @param registry the registry that built the tree, which knows the circles
	 * @param out the part of the default graph that the evaluation derives, for the worlds of the reality
	 * @param nested the qualifications of the worlds below another world, written in the graph of the one that contains them
	 */
	static void mark(DecWorld reality, WorldRegistry registry, Graph out, NestedQualifications nested) {
		if (!registry.hasWrittenCircles()) {
			return;
		}
		for (DecWorld world : reality.builtChildren().values()) {
			if (registry.onWrittenCircle(world)) {
				world.origins().forEach(name -> out.add(Triple.create(name, RDF_TYPE, CIRCULAR)));
			}
		}
		for (DecWorld container : reality.descendants()) {
			for (DecWorld world : container.builtChildren().values()) {
				if (registry.onWrittenCircle(world)) {
					nested.circular(container, world);
				}
			}
		}
	}
}
