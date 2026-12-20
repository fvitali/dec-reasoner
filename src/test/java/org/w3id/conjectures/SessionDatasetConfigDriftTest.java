/*
 * SPDX-License-Identifier: MIT
 * SessionDatasetConfigDriftTest.java - the description of the session datasets of the viewer must say the same as config.ttl.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.RDFList;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.vocabulary.RDF;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * {@code viewer/session-dataset.ttl} is the description that the viewer sends to Fuseki ({@code POST /$/datasets}) to create the
 * dataset of a session; it is a copy of the block of
 * {@code reasoner/src/main/resources/config.ttl} that describes the dataset {@code dec}. A copy goes out of step when somebody
 * changes a value in one file only: these tests compare the two, so that the change turns them red.
 *
 * <p>The differences allowed are the ones the file says: the name of the service ({@code "dec"} in config.ttl, the placeholder
 * {@code @NAME@} in the description, replaced by the viewer) and the {@code fuseki:Server} block, which the administration API does
 * not accept in an uploaded description. Comments do not count.
 */
class SessionDatasetConfigDriftTest {

	private static final String BASE = "http://test.example/";
	private static final String FUSEKI = "http://jena.apache.org/fuseki#";
	private static final String DEC = "http://w3id.org/conjectures/";
	private static final String NAME_PLACEHOLDER = "@NAME@";

	private static Model config;
	private static Model session;

	@BeforeAll
	static void load() throws Exception {
		try (InputStream in = SessionDatasetConfigDriftTest.class.getResourceAsStream("/config.ttl")) {
			assertNotNull(in, "config.ttl is not on the classpath");
			config = ModelFactory.createDefaultModel();
			RDFParser.source(in).lang(Lang.TURTLE).base(BASE).parse(config);
		}
		Path file = Path.of("..", "viewer", "session-dataset.ttl");
		if (!Files.exists(file)) file = Path.of("viewer", "session-dataset.ttl");
		Assumptions.assumeTrue(Files.exists(file), "viewer/session-dataset.ttl is not next to the reasoner (a build of the reasoner alone)");
		session = ModelFactory.createDefaultModel();
		RDFParser.source(file).lang(Lang.TURTLE).base(BASE).parse(session);
	}

	/** The statements of {@code :decDataset}, as "predicate object" texts (what the reasoner reads when it opens the dataset). */
	private static Set<String> datasetStatements(Model model) {
		Resource dataset = model.createResource(BASE + "#decDataset");
		Set<String> out = new TreeSet<>();
		for (Statement s : dataset.listProperties().toList()) out.add(s.getPredicate().getURI() + " " + s.getObject());
		return out;
	}

	/** Removes the {@code fuseki:Server} block (the node and its list of services) and replaces the name of each service with a fixed text. */
	private static Model normalised(Model model) {
		Model copy = ModelFactory.createDefaultModel().add(model);
		Property services = copy.createProperty(FUSEKI, "services");
		Property name = copy.createProperty(FUSEKI, "name");
		for (Resource server : copy.listResourcesWithProperty(RDF.type, copy.createResource(FUSEKI + "Server")).toList()) {
			Statement list = server.getProperty(services);
			if (list != null) list.getObject().as(RDFList.class).removeList();
			server.removeProperties();
		}
		for (Resource service : copy.listResourcesWithProperty(RDF.type, copy.createResource(FUSEKI + "Service")).toList()) {
			service.removeAll(name);
			service.addProperty(name, "NAME");
		}
		return copy;
	}

	@Test
	void decDatasetHasTheSameProperties() {
		Set<String> inConfig = datasetStatements(config);
		Set<String> inSession = datasetStatements(session);
		assertTrue(inConfig.stream().anyMatch(s -> s.startsWith(DEC + "baseReasoner ")), "config.ttl names no dec:baseReasoner: the test would prove nothing");
		assertTrue(inConfig.stream().filter(s -> s.startsWith(DEC)).count() >= 5, "config.ttl has fewer dec: properties than expected: " + inConfig);
		Set<String> onlyConfig = new TreeSet<>(inConfig);
		onlyConfig.removeAll(inSession);
		Set<String> onlySession = new TreeSet<>(inSession);
		onlySession.removeAll(inConfig);
		assertTrue(onlyConfig.isEmpty() && onlySession.isEmpty(),
			"viewer/session-dataset.ttl and config.ttl differ on :decDataset.\n  only in config.ttl: " + onlyConfig + "\n  only in session-dataset.ttl: " + onlySession
				+ "\n  (change both files together)");
	}

	@Test
	void decPropertiesOfTheDatasetAreTheSame() {
		// the same check on the dec: part alone, with a message that says which setting differs
		List<String> inConfig = datasetStatements(config).stream().filter(s -> s.startsWith(DEC)).toList();
		List<String> inSession = datasetStatements(session).stream().filter(s -> s.startsWith(DEC)).toList();
		assertEquals(inConfig, inSession, "the dec: properties of :decDataset differ between config.ttl and viewer/session-dataset.ttl");
	}

	@Test
	void sessionDescriptionIsConfigWithoutServerBlockAndWithThePlaceholderName() {
		Model fromConfig = normalised(config);
		Model fromSession = normalised(session);
		assertTrue(fromConfig.isIsomorphicWith(fromSession), "viewer/session-dataset.ttl is not config.ttl without the fuseki:Server block and with another name.\n"
			+ "  only in config.ttl: " + difference(fromConfig, fromSession) + "\n  only in session-dataset.ttl: " + difference(fromSession, fromConfig));
	}

	@Test
	void sessionDescriptionHasTheNamePlaceholderAndNoServerBlock() {
		Property name = session.createProperty(FUSEKI, "name");
		List<Resource> services = session.listResourcesWithProperty(RDF.type, session.createResource(FUSEKI + "Service")).toList();
		assertEquals(1, services.size(), "the description must have exactly one fuseki:Service");
		assertEquals(NAME_PLACEHOLDER, services.get(0).getProperty(name).getString(), "the name of the service must be the placeholder the viewer replaces");
		assertFalse(session.contains(null, RDF.type, session.createResource(FUSEKI + "Server")), "the administration API does not accept a fuseki:Server block");
		assertEquals(1, config.listResourcesWithProperty(RDF.type, config.createResource(FUSEKI + "Server")).toList().size(), "config.ttl must have its fuseki:Server block");
	}

	/** The statements of {@code a} that {@code b} does not have, with the blank nodes written alike (enough to read the report). */
	private static Set<String> difference(Model a, Model b) {
		Set<String> out = new TreeSet<>();
		for (Statement s : a.listStatements().toList()) {
			if (s.getSubject().isAnon() || s.getObject().isAnon()) continue;
			if (!b.contains(s)) out.add(s.getSubject() + " " + s.getPredicate().getLocalName() + " " + s.getObject());
		}
		return out;
	}
}
