/*
 * SPDX-License-Identifier: MIT
 * BaseReasoner.java - the five base reasoners that dec accepts, chosen through dec:baseReasoner in the dataset configuration.
 */
package org.w3id.conjectures.batteria;

import java.io.StringReader;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;

import org.apache.jena.assembler.Assembler;
import org.apache.jena.assembler.Mode;
import org.apache.jena.query.Dataset;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.Rule;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.w3id.conjectures.DecDataset;
import org.w3id.conjectures.DecDatasetAssembler;

/**
 * The reasoners already installed in Fuseki that dec accepts (decision of the user, 2026-11-26, docs/architettura.md):
 * RDFS, OWL in the Micro, Mini and Full profiles, and the Jena generic rule reasoner (which needs {@code dec:rulesFile}). Every dataset of the battery
 * for a reasoner is built the way Fuseki builds it: {@link DecDatasetAssembler#open} reads a configuration with
 * {@code dec:baseReasoner}, and the reasoner the dataset ends up with is the one the battery cases run on.
 */
enum BaseReasoner {
	/** The Jena RDFS rule reasoner (the one of {@code ReasonerRegistry.getRDFSReasoner()}). */
	RDFS("http://jena.hpl.hp.com/2003/RDFSExptRuleReasoner", Profile.IR),
	/** OWL Micro. */
	OWL_MICRO("http://jena.hpl.hp.com/2003/OWLMicroFBRuleReasoner", Profile.IO),
	/** OWL Mini. */
	OWL_MINI("http://jena.hpl.hp.com/2003/OWLMiniFBRuleReasoner", Profile.IO),
	/** OWL Full (the one of the legacy tests; no longer the default, which is OWL Mini since 2026-12-17). */
	OWL_FULL("http://jena.hpl.hp.com/2003/OWLFBRuleReasoner", Profile.IO),
	/** The Jena generic rule reasoner, with the RDFS-like rules of {@link #RULES_FILE} given through {@code dec:rulesFile}. */
	JENA_RULES("http://jena.hpl.hp.com/2003/GenericRuleReasoner", Profile.I0);

	/** One execution of a case on each of the five reasoners. */
	@Target(ElementType.METHOD)
	@Retention(RetentionPolicy.RUNTIME)
	@ParameterizedTest(name = "{displayName} [{0}]")
	@EnumSource(BaseReasoner.class)
	@interface EachReasoner {
	}

	/** The rules the generic rule reasoner is given: six RDFS rules, path relative to {@code reasoner/} where the tests run. */
	static final String RULES_FILE = "src/test/resources/batteria/fixture/rdfs-like.rules";
	/** The namespace of the dec vocabulary. */
	private static final String DEC = "http://w3id.org/conjectures/";
	/** The resource that describes the dataset in the configuration. */
	private static final String DATASET = "urn:example:configured-dataset";

	/** The value of {@code dec:baseReasoner}. */
	private final String uri;
	/** The profile of the existing battery whose capability this reasoner matches, for the log header only. */
	private final Profile logProfile;

	/**
	 * Creates a reasoner entry.
	 *
	 * @param uri the value of {@code dec:baseReasoner}
	 * @param logProfile the battery profile recorded in the case log
	 */
	BaseReasoner(String uri, Profile logProfile) {
		this.uri = uri;
		this.logProfile = logProfile;
	}

	/**
	 * The value that selects this reasoner in {@code dec:baseReasoner}.
	 *
	 * @return the URI
	 */
	String uri() {
		return uri;
	}

	/**
	 * Whether a scenario written for the profiles of the existing battery applies to this reasoner. Every reasoner has at least
	 * the RDFS consequences the scenarios need (the rule reasoner through its RDFS-like rules), so a scenario applies to all
	 * five as soon as it is written for one of the profiles without SHACL ({@code I0}, {@code IR}, {@code IO}); a scenario
	 * written only for the profiles with SHACL applies to none.
	 *
	 * @param profiles the profiles the scenario is written for
	 * @return whether the condition described above holds
	 */
	boolean appliesTo(List<Profile> profiles) {
		return profiles.contains(Profile.I0) || profiles.contains(Profile.IR) || profiles.contains(Profile.IO);
	}

	/**
	 * The reasoner built directly, without dec: the registry's for the URI, and for the rule reasoner the same rules
	 * that the configuration gives. It is the oracle for what the dataset's reasoner must be and derive.
	 *
	 * @return a new reasoner
	 */
	Reasoner direct() {
		return this == JENA_RULES ? new GenericRuleReasoner(Rule.rulesFromURL(RULES_FILE)) : ReasonerRegistry.theRegistry().create(uri, null);
	}

	/**
	 * A dataset assembled from a configuration that sets {@code dec:baseReasoner} to the given value, or leaves it out.
	 *
	 * @param reasonerUri the value of {@code dec:baseReasoner}, or null to leave the parameter out
	 * @return the dataset the assembler builds
	 * @throws RuntimeException whatever the assembler raises for the configuration
	 */
	static DecDataset assemble(String reasonerUri) {
		return assemble(reasonerUri, null, 0);
	}

	/**
	 * A dataset assembled from a configuration that sets {@code dec:baseReasoner}, {@code dec:useCounterparts} and {@code dec:queryTimeout}.
	 *
	 * @param reasonerUri the value of {@code dec:baseReasoner}, or null to leave the parameter out
	 * @param useCounterparts the value of {@code dec:useCounterparts} ({@code auto}, {@code true}, {@code false}), or null to leave the parameter out
	 * @param queryTimeout the value of {@code dec:queryTimeout} in milliseconds, or zero to leave the parameter out
	 * @return the dataset the assembler builds
	 * @throws RuntimeException whatever the assembler raises for the configuration
	 */
	static DecDataset assemble(String reasonerUri, String useCounterparts, int queryTimeout) {
		String rules = JENA_RULES.uri.equals(reasonerUri) ? "<" + DEC + "rulesFile> \"" + RULES_FILE + "\" ;\n" : "";
		String parameter = reasonerUri == null ? "" : "<" + DEC + "baseReasoner> \"" + reasonerUri + "\" ;\n" + rules;
		parameter += useCounterparts == null ? "" : "<" + DEC + "useCounterparts> \"" + useCounterparts + "\" ;\n";
		parameter += queryTimeout <= 0 ? "" : "<" + DEC + "queryTimeout> " + queryTimeout + " ;\n";
		String configuration = "<" + DATASET + "> " + parameter + "<" + DEC + "loggingLevels> \"0\" .\n";
		Model model = ModelFactory.createDefaultModel();
		model.read(new StringReader(configuration), null, "TTL");
		Resource root = model.getResource(DATASET);
		Dataset dataset = (Dataset) new DecDatasetAssembler().open(Assembler.general, root, Mode.DEFAULT);
		return (DecDataset) dataset.asDatasetGraph();
	}

	/**
	 * A new dataset configured with this reasoner: the case harness runs on the reasoner that the assembler selected.
	 *
	 * @return the harness, empty
	 */
	Harness fresh() {
		return Harness.withReasoner(logProfile, assemble(uri).getBaseReasoner(), name() + " selected by dec:baseReasoner \"" + uri + "\"");
	}
}
