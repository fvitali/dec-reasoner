/*
 * SPDX-License-Identifier: MIT
 * RulesFileConfigTest.java - dec:rulesFile gives the rules of the Jena rule reasoner; the admitted dec:baseReasoner values.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.jena.assembler.Assembler;
import org.apache.jena.assembler.Mode;
import org.apache.jena.query.Dataset;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Resource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.w3id.conjectures.DecDataset;
import org.w3id.conjectures.DecDatasetAssembler;

/** The rules of {@code dec:rulesFile} apply inside the worlds like the rules of any other reasoner; configuration errors stop the dataset from opening. */
@Tag("gruppo-V")
class RulesFileConfigTest {
	private static final String DEC = "http://w3id.org/conjectures/";
	private static final String RULES_REASONER = "http://jena.hpl.hp.com/2003/GenericRuleReasoner";
	private static final String RULE = "[r: (?x <urn:example:a> ?y) -> (?x <urn:example:b> ?y)]\n";
	private static final String BELIEF = ":believes a dec:doxasticPredicate . :Alice :believes :G . :G { :x :a :y }";

	private static Path file(String content) throws IOException {
		Path parent = Path.of("target", "rules");
		Files.createDirectories(parent);
		Path file = Files.createTempFile(parent, "rules-", ".rules");
		Files.writeString(file, content);
		return file;
	}

	private static DecDataset open(String reasonerUri, String rulesFile) {
		Model model = ModelFactory.createDefaultModel();
		Resource root = model.createResource("urn:example:dataset");
		if (reasonerUri != null) {
			root.addProperty(model.createProperty(DEC + "baseReasoner"), reasonerUri);
		}
		if (rulesFile != null) {
			root.addProperty(model.createProperty(DEC + "rulesFile"), rulesFile);
		}
		root.addProperty(model.createProperty(DEC + "loggingLevels"), "0");
		Dataset dataset = (Dataset) new DecDatasetAssembler().open(Assembler.general, root, Mode.DEFAULT);
		return (DecDataset) dataset.asDatasetGraph();
	}

	@Test
	void rulesOfTheFileApplyInsideTheWorlds() throws IOException {
		Harness h = HarnessFactories.wrap(open(RULES_REASONER, file(RULE).toString())).load(BELIEF);
		h.expectWorld(":G", ":x :b :y", true);
		h.expectRoot(":x :b :y", false);
	}

	@Test
	void rdfsLikeRulesGiveTheConsequencesOfF2() {
		Harness h = HarnessFactories.wrap(open(RULES_REASONER, "src/test/resources/batteria/fixture/rdfs-like.rules"))
			.load(":believes a dec:doxasticPredicate . :Alice :believes :G . :G { " + Data.t(Data.P) + Data.f2() + " }");
		h.expectWorld(":G", Data.Q, true).expectWorld(":G", Data.T, true);
		h.expectRoot(Data.T, false);
	}

	@Test
	void withoutTheRulesFileTheRuleReasonerIsAConfigurationError() {
		RuntimeException error = assertThrows(RuntimeException.class, () -> open(RULES_REASONER, null));
		assertTrue(String.valueOf(error.getCause()).contains("dec:rulesFile"), "the error says what is missing: " + error.getCause());
	}

	@Test
	void unreadableOrInvalidRulesAreAConfigurationError() throws IOException {
		assertThrows(RuntimeException.class, () -> open(RULES_REASONER, "target/rules/missing.rules"));
		String invalid = file("[r: (?x <urn:example:a> ?y) ->").toString();
		assertThrows(RuntimeException.class, () -> open(RULES_REASONER, invalid));
	}

	@Test
	void rulesFileWithoutAnyRuleIsAConfigurationError() throws IOException {
		String comments = file("# only a comment\n").toString();
		String empty = file("").toString();
		assertThrows(RuntimeException.class, () -> open(RULES_REASONER, comments));
		assertThrows(RuntimeException.class, () -> open(RULES_REASONER, empty));
	}

	@Test
	void rulesFileIsRefusedWithAReasonerThatDoesNotUseRules() throws IOException {
		String rules = file(RULE).toString();
		assertThrows(RuntimeException.class, () -> open("http://jena.hpl.hp.com/2003/RDFSExptRuleReasoner", rules));
		assertThrows(RuntimeException.class, () -> open(null, rules));
	}

	@Test
	void notAdmittedUriListsTheAdmittedOnes() {
		RuntimeException error = assertThrows(RuntimeException.class, () -> open("http://jena.hpl.hp.com/2003/TransitiveReasoner", null));
		String message = String.valueOf(error.getCause());
		assertTrue(message.contains("OWLMicroFBRuleReasoner") && message.contains("RDFSExptRuleReasoner") && message.contains("GenericRuleReasoner"), message);
		assertFalse(message.isBlank());
	}
}
