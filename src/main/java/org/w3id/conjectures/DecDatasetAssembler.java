/*
 * SPDX-License-Identifier: MIT
 * DecDatasetAssembler.java - the Fuseki assembler that builds a DecDataset from config.ttl.
 */
package org.w3id.conjectures;

import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Function;

import org.apache.jena.assembler.Assembler;
import org.apache.jena.assembler.Mode;
import org.apache.jena.assembler.assemblers.AssemblerBase;
import org.apache.jena.graph.Graph;
import org.apache.jena.query.Dataset;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.ResourceFactory;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.core.DatasetGraph;

/**
 * Fuseki assembler: it registers itself with Jena for the resource type {@code <http://w3id.org/conjectures/#DecDataset>}
 * (with the {@code #}; config.ttl does not use the type but assigns the assembler to the dataset with
 * {@code ja:assembler}). It reads the configuration of the dataset resource and builds a {@link DecDataset}:
 * {@code dec:location}, {@code dec:useTDB2}, {@code dec:allowUpdate}, {@code dec:queryTimeout}, {@code dec:loggingLevels},
 * {@code dec:baseReasoner} with {@code dec:rulesFile} (the Jena rules of the generic rule reasoner),
 * {@code dec:diagnostics} (default false; what every evaluation writes to the log about itself, see {@link Diagnostics}) with the optional
 * thresholds {@code dec:diagnosticsMemoryMegabytes} and {@code dec:diagnosticsMilliseconds},
 * {@code dec:defaultGraphType} (default {@code dec:epistemicWorld}; also {@code dec:doxasticWorld} and
 * {@code dec:verbatimWorld}: the type of the default graph), and {@code dec:shapesFile} with {@code dec:validate},
 * which configure the SHACL validation of the worlds. {@code dec:unionDefaultGraph} is read and passed on but ignored
 * by the dataset: it stays accepted so that existing configurations keep working. {@code dec:allowUpdate} was removed
 * and is ignored, with a warning in the log, when a configuration still has it.
 *
 * <p>Place in the model: the entry point of the reasoner in Fuseki; it knows nothing about worlds. State: nothing
 * but its logger. The registration with Jena ({@link #init()}) runs when the class is loaded, which Fuseki triggers
 * through the {@code ja:loadClass} entry of config.ttl.
 */
public class DecDatasetAssembler extends AssemblerBase {
	private static final DecLog log = DecLog.of(DecLog.ASSEMBLER);

	private static final String DEC = DecUtils.decPrefix;
	private static final Property LOCATION_PROP = ResourceFactory.createProperty(DEC, "location");
	private static final Property USE_TDB2_PROP = ResourceFactory.createProperty(DEC, "useTDB2");
	private static final Property UNION_DG_PROP = ResourceFactory.createProperty(DEC, "unionDefaultGraph");
	/** Removed option: still recognised, to be ignored with a warning instead of blocking the opening of a configuration that has it. */
	private static final Property ALLOW_UPDATE_PROP = ResourceFactory.createProperty(DEC, "allowUpdate");
	private static final Property QUERY_TIMEOUT_PROP = ResourceFactory.createProperty(DEC, "queryTimeout");
	private static final Property REASONER_URI_PROP = ResourceFactory.createProperty(DEC, "baseReasoner");
	private static final Property DEFAULT_TYPE_PROP = ResourceFactory.createProperty(DEC, "defaultGraphType");
	private static final Property VALIDATE_PROP = ResourceFactory.createProperty(DEC, "validate");
	private static final Property USE_COUNTERPARTS_PROP = ResourceFactory.createProperty(DEC, "useCounterparts");
	private static final Property SHAPES_FILE_PROP = ResourceFactory.createProperty(DEC, "shapesFile");
	private static final Property RULES_FILE_PROP = ResourceFactory.createProperty(DEC, "rulesFile");
	private static final Property DIAGNOSTICS_PROP = ResourceFactory.createProperty(DEC, "diagnostics");
	private static final Property DIAGNOSTICS_MEMORY_PROP = ResourceFactory.createProperty(DEC, "diagnosticsMemoryMegabytes");
	private static final Property DIAGNOSTICS_TIME_PROP = ResourceFactory.createProperty(DEC, "diagnosticsMilliseconds");
	private static final Property LOG_LEVELS_PROP = ResourceFactory.createProperty(DEC, "loggingLevels");

	static {
		init();  // Ensures `init()` is always called when the class is loaded
	}

	/** Creates the assembler; Jena instantiates it once, through {@link #init()}. */
	public DecDatasetAssembler() {
		super();
	}

	/**
	 * Registers this assembler with Jena for the resource type {@code <http://w3id.org/conjectures/#DecDataset>}. Called
	 * once, by the static initializer, when the class is loaded.
	 */
	public static void init() {
		log.info("Assembler init");
		Assembler.general.implementWith(
			ResourceFactory.createResource(DecUtils.decPrefix + "#DecDataset"),
			new DecDatasetAssembler()
		);
	}

	/**
	 * Builds the dataset described by {@code root}. The logging levels are read first, so that the rest of the opening
	 * is logged at the level the configuration asks for. A base reasoner outside the five admitted, or that cannot be
	 * created, is a configuration error and the dataset does not open ({@link BaseReasoners#create}); without {@code dec:baseReasoner} it is OWL Mini. {@code dec:useCounterparts} is
	 * {@code auto}, {@code true} or {@code false} and {@code auto} when absent; any other value does not open the dataset.
	 *
	 * @param a the assembler in use (unused)
	 * @param root the resource that describes the dataset
	 * @param mode the assembler mode (unused)
	 * @return the dataset wrapping a new {@link DecDataset}
	 * @throws RuntimeException if the dataset cannot be created
	 */
	@Override
	public Dataset open(Assembler a, Resource root, Mode mode) {
		try {
			String levels = value(root, LOG_LEVELS_PROP, "1", Statement::getString);
			DecLog.configure(levels);
			log.info("DecDatasetAssembler: open");
			String location = value(root, LOCATION_PROP, DecUtils.DEFAULT_LOCATION, Statement::getString);
			boolean useTDB2 = value(root, USE_TDB2_PROP, false, Statement::getBoolean);
			boolean unionDefaultGraph = value(root, UNION_DG_PROP, false, Statement::getBoolean);
			if (root.hasProperty(ALLOW_UPDATE_PROP)) {
				log.warn("dec:allowUpdate is no longer an option and is ignored: a Fuseki service exposes a read-only dataset with its own endpoints");
			}
			int queryTimeout = value(root, QUERY_TIMEOUT_PROP, 0, Statement::getInt);
			String reasonerURI = value(root, REASONER_URI_PROP, null, Statement::getString);
			String defaultGraphType = defaultGraphType(root);
			boolean validate = value(root, VALIDATE_PROP, true, Statement::getBoolean);
			Graph shapes = validate ? shapes(root) : null;
			UseCounterparts useCounterparts = value(root, USE_COUNTERPARTS_PROP, UseCounterparts.AUTO, s -> UseCounterparts.of(s.getObject().asNode()));

			Diagnostics.Options diagnostics = new Diagnostics.Options(value(root, DIAGNOSTICS_PROP, false, Statement::getBoolean),
				value(root, DIAGNOSTICS_MEMORY_PROP, 0L, Statement::getLong), value(root, DIAGNOSTICS_TIME_PROP, 0L, Statement::getLong));

			root.listProperties().forEachRemaining(stmt ->
				log.info("Property: " + stmt.getPredicate() + " -> " + stmt.getObject())
			);

			String rulesFile = value(root, RULES_FILE_PROP, null, Statement::getString);
			Reasoner baseReasoner = BaseReasoners.create(reasonerURI, rulesFile, true);
			log.info("DecDatasetAssembler: baseReasoner: " + baseReasoner);

			DatasetGraph datasetGraph = new DecDataset(location, useTDB2, unionDefaultGraph, queryTimeout, baseReasoner, levels, defaultGraphType, shapes, validate, rulesFile, useCounterparts, diagnostics);
			log.info("DecDatasetAssembler: logging level (" + DecLog.ASSEMBLER + "): " + DecLog.level(DecLog.ASSEMBLER));

			return DatasetFactory.wrap(datasetGraph);
		} catch (Exception e) {
			logError("open", e);
			throw new RuntimeException("Error opening dataset", e);
		}
	}

	/**
	 * Reads {@code dec:defaultGraphType}, a resource that must be one of the three world classes the default graph can have.
	 *
	 * @param root the resource that describes the dataset
	 * @return {@code epistemic} when absent, else the name of the type
	 * @throws IllegalArgumentException if the value is not {@code dec:epistemicWorld}, {@code dec:doxasticWorld} or {@code dec:verbatimWorld}
	 */
	private static String defaultGraphType(Resource root) {
		Statement statement = single(root, DEFAULT_TYPE_PROP);
		if (statement == null) {
			return DecUtils.DEFAULT_GRAPH_TYPE;
		}
		Object configured = statement.getObject();
		String type = DecUtils.DECtypes.get(configured.toString());
		if (type == null || !DecUtils.DEFAULT_GRAPH_TYPES.contains(type)) {
			throw DecUtils.badDefaultGraphType(configured);
		}
		return type;
	}

	/**
	 * Reads the shapes graph of {@code dec:shapesFile}, a path or URL. Called only when {@code dec:validate} is true
	 * (the default): with {@code dec:validate false} SHACL is off altogether and the file is not read.
	 *
	 * @param root the resource that describes the dataset
	 * @return the shapes graph, or null when there is no {@code dec:shapesFile}
	 * @throws RuntimeException if the file cannot be read or parsed (an explicit configuration error, never a silent skip)
	 */
	private static Graph shapes(Resource root) {
		String file = value(root, SHAPES_FILE_PROP, null, Statement::getString);
		return file == null ? null : RDFDataMgr.loadGraph(file);
	}

	/** Logs where an exception was raised (class, method, source line, thread) before it is rethrown. */
	private static void logError(String method, Exception e) {
		StackTraceElement origin = e.getStackTrace().length > 0 ? e.getStackTrace()[0] : null;
		String location = origin != null ? String.format("(%s:%d)", origin.getFileName(), origin.getLineNumber()) : "(unknown location)";
		log.error(String.format("[%s] [Thread: %s] Exception in DecDatasetAssembler.%s %s - %s",
			LocalDateTime.now(), Thread.currentThread().getName(), method, location, e));
	}

	/**
	 * Reads one configuration property of the dataset resource.
	 *
	 * @param <T> the type of the value
	 * @param root the resource that describes the dataset
	 * @param property the property to read
	 * @param defaultValue the value when the property is absent
	 * @param read how to read the statement's object (string, boolean or integer)
	 * @return the configured value, or {@code defaultValue}
	 * @throws IllegalArgumentException if the property has more than one value: the dataset does not open, no value is chosen for it
	 */
	private static <T> T value(Resource root, Property property, T defaultValue, Function<Statement, T> read) {
		Statement statement = single(root, property);
		return statement == null ? defaultValue : read.apply(statement);
	}

	/**
	 * The only statement a configuration property has.
	 *
	 * @param root the resource that describes the dataset
	 * @param property the property to read
	 * @return the statement, or null if the property is absent
	 * @throws IllegalArgumentException if there is more than one: the configuration is ambiguous and is never resolved silently
	 */
	private static Statement single(Resource root, Property property) {
		List<Statement> statements = root.listProperties(property).toList();
		if (statements.size() > 1) {
			throw new IllegalArgumentException("conflicting values for dec:" + property.getLocalName() + " in the configuration: "
				+ statements.stream().map(s -> s.getObject().toString()).sorted().toList() + "; give it only one");
		}
		return statements.isEmpty() ? null : statements.get(0);
	}
}
