/*
 * SPDX-License-Identifier: MIT
 * HarnessFactories.java - the datasets of the acceptance battery that are built with a storage, shapes or a configuration of their own.
 */
package org.w3id.conjectures.batteria;

import java.nio.file.Path;

import org.apache.jena.assembler.Assembler;
import org.apache.jena.assembler.Mode;
import org.apache.jena.graph.Graph;
import org.apache.jena.query.Dataset;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.w3id.conjectures.DecDataset;
import org.w3id.conjectures.DecDatasetAssembler;

/**
 * The {@link Harness} fixtures that are not the plain in-memory dataset of a profile: TDB2 storage, SHACL shapes, a dataset built by the assembler
 * or by the caller.
 */
public final class HarnessFactories {
	private HarnessFactories() {
	}

	/**
	 * A new dataset on TDB2 storage in a temporary directory under {@code target/tdb2} (always writable), removed
	 * when the JVM ends. This is the storage Fuseki
	 * uses in production; unlike the in-memory default it lets a reader keep a snapshot while a writer commits
	 * (multiple readers, one writer), which the concurrency cases need.
	 *
	 * @param profile the profile whose reasoner the dataset uses
	 * @return the harness
	 */
	public static Harness onTdb2(Profile profile) {
		Path directory = Harness.tempDirectory("tdb2", "dec-tdb2-");
		Runtime.getRuntime().addShutdownHook(new Thread(() -> TempDirectories.deleteTree(directory)));
		return new Harness(profile, new DecDataset(directory.toString(), true, false, 60000, profile.newReasoner(), "0"),
			profile.description() + ", TDB2 storage in " + directory, true);
	}

	/**
	 * A new dataset validated with SHACL shapes, as configured with {@code dec:shapesFile}.
	 *
	 * @param profile the profile of the dataset
	 * @param reasoner the backend of the dataset
	 * @param shapesTurtle the shapes in Turtle
	 * @return this harness, for chaining
	 * @throws IllegalArgumentException if the shapes are not a valid SHACL shapes graph
	 */
	public static Harness withShapes(Profile profile, Reasoner reasoner, String shapesTurtle) {
		return new Harness(profile, new DecDataset(null, false, false, 60000, reasoner, "0", "epistemic",
			shapesGraph(shapesTurtle)), profile.description() + ", SHACL shapes configured", false);
	}

	/**
	 * The shapes graph of a Turtle text, as {@link DecDataset} takes it.
	 *
	 * @param shapesTurtle the shapes in Turtle
	 * @return the graph
	 */
	public static Graph shapesGraph(String shapesTurtle) {
		return RDFParser.fromString(shapesTurtle).lang(Lang.TURTLE).toGraph();
	}

	/**
	 * A new dataset built the way Fuseki builds it, by the assembler, from a configuration with the RDFS reasoner and, if given,
	 * {@code dec:shapesFile} and {@code dec:validate}.
	 *
	 * @param shapesFile the path of the shapes file, or null to leave the parameter out
	 * @param validate the value of {@code dec:validate}, or null to leave the parameter out
	 * @return this harness, for chaining
	 */
	public static Harness configured(String shapesFile, Boolean validate) {
		Model config = ModelFactory.createDefaultModel();
		Resource root = config.createResource("urn:example:dataset");
		root.addProperty(config.createProperty("http://w3id.org/conjectures/baseReasoner"), "http://jena.hpl.hp.com/2003/RDFSExptRuleReasoner");
		if (shapesFile != null) {
			root.addProperty(config.createProperty("http://w3id.org/conjectures/shapesFile"), shapesFile);
		}
		if (validate != null) {
			root.addLiteral(config.createProperty("http://w3id.org/conjectures/validate"), validate);
		}
		Dataset dataset = (Dataset) new DecDatasetAssembler().open(Assembler.general, root, Mode.DEFAULT);
		return wrap((DecDataset) dataset.asDatasetGraph());
	}

	/**
	 * A harness on a dataset built by the caller (for example by the assembler, from a configuration).
	 *
	 * @param dataset the dataset under test
	 * @return this harness, for chaining
	 */
	public static Harness wrap(DecDataset dataset) {
		return new Harness(Profile.SR, dataset, "dataset built by the caller", false);
	}

	/**
	 * A harness on a dataset with TDB2 storage built by the caller: updates and queries run in their own transactions.
	 *
	 * @param dataset the dataset under test
	 * @return this harness, for chaining
	 */
	public static Harness wrapTdb2(DecDataset dataset) {
		return new Harness(Profile.SR, dataset, "TDB2 dataset built by the caller", true);
	}

	/**
	 * A new dataset validated with SHACL shapes and the reasoner of the profile.
	 *
	 * @param profile the profile of the dataset
	 * @param shapesTurtle the shapes in Turtle
	 * @return this harness, for chaining
	 */
	public static Harness withShapes(Profile profile, String shapesTurtle) {
		return withShapes(profile, profile.newReasoner(), shapesTurtle);
	}
}
