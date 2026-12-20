/*
 * SPDX-License-Identifier: MIT
 * DecUtils.java - vocabulary, permeation matrix, type precedence and small helpers shared by the reasoner.
 */
package org.w3id.conjectures;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.core.Quad;

/**
 * Vocabulary, constants and helpers shared by the whole reasoner.
 *
 * <p>Place in the model: the leaf every other class depends on. It holds the namespaces and the nodes of the standard
 * vocabularies the reasoner reads, the DEC namespace and the names of the DEC types, the types the default graph can
 * have, the permeation matrix ({@link #DecPermeations}: the row receives from the column) with the inference setting
 * per type ({@link #DecInferenceSetting}), the rules by which a world with several types receives ({@link #receives}, a
 * decision of 2026-11-26 in docs/architettura.md), the triviality test used to keep the backend's own axioms out of
 * permeation, and the digest that makes derived blank node labels stable. The log is {@link DecLog}.
 *
 * <p>State: constants, nothing else. The matrix is read per context by {@link WorldRegistry}.
 */
public class DecUtils {
	/** Not instantiable: the class only holds constants and static helpers. */
	private DecUtils() {
	}

	/** Namespace of {@code rdf:}. */
	public static final String RDF_NS = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
	/** Namespace of {@code rdfs:}. */
	public static final String RDFS_NS = "http://www.w3.org/2000/01/rdf-schema#";
	/** Namespace of {@code owl:}. */
	public static final String OWL_NS = "http://www.w3.org/2002/07/owl#";
	/** Namespace of {@code xsd:}. */
	public static final String XSD_NS = "http://www.w3.org/2001/XMLSchema#";
	/** Namespace of {@code sh:}, the SHACL vocabulary. */
	public static final String SHACL_NS = "http://www.w3.org/ns/shacl#";

	/** {@code rdf:type}. */
	public static final Node RDF_TYPE = NodeFactory.createURI(RDF_NS + "type");
	/** {@code rdf:subject}, a component of a classical reification. */
	public static final Node RDF_SUBJECT = NodeFactory.createURI(RDF_NS + "subject");
	/** {@code rdf:predicate}, a component of a classical reification. */
	public static final Node RDF_PREDICATE = NodeFactory.createURI(RDF_NS + "predicate");
	/** {@code rdf:object}, a component of a classical reification. */
	public static final Node RDF_OBJECT = NodeFactory.createURI(RDF_NS + "object");
	/** {@code rdf:Statement}, the class of a classical reification. */
	public static final Node RDF_STATEMENT = NodeFactory.createURI(RDF_NS + "Statement");
	/** {@code rdfs:range}: with a DEC class of worlds or predicates it is an axiom that has no effect on the nature of worlds and predicates ({@link IgnoredAxioms}). */
	public static final Node RDFS_RANGE = NodeFactory.createURI(RDFS_NS + "range");
	/** {@code owl:range}, ignored like {@link #RDFS_RANGE}. */
	public static final Node OWL_RANGE = NodeFactory.createURI(OWL_NS + "range");
	/** {@code owl:sameAs}, used by the closedFor control to equate values. */
	public static final Node OWL_SAME_AS = NodeFactory.createURI(OWL_NS + "sameAs");

	/** Namespace of the DEC vocabulary. */
	public static final String decPrefix = "http://w3id.org/conjectures/";
	/** Predicate that qualifies two worlds as disagreeing; written by {@link WorldControls}. */
	public static final String disagreesWith = decPrefix + "disagreesWith";
	/** The name the reality (the default graph) takes in answers, e.g. as the subject of {@code dec:disagreesWith}. */
	public static final String realityGraph = decPrefix + "reality";
	/** The name the default graph takes in diagnoses when it is not epistemic (then it is a world like any other, and dec:reality is the union of the epistemic worlds). */
	public static final String defaultGraph = decPrefix + "defaultGraph";
	/** Class that qualifies a world that disagrees with the reality; written by {@link WorldControls}. */
	public static final String delusionalWorld = decPrefix + "delusionalWorld";
	/** The class {@code dec:sharedWorld}, the declared type of a shared world. */
	static final Node SHARED_WORLD = NodeFactory.createURI(decPrefix + "sharedWorld");
	/** The type name of a shared world, as a list for {@link #receives}. */
	static final List<String> SHARED_TYPE = List.of("shared");

	/**
	 * Whether a world with these types is a shared world.
	 *
	 * @param types the types of the world
	 * @return true if the types include {@link #SHARED_TYPE}
	 */
	static boolean isShared(Collection<String> types) {
		return types.contains("shared");
	}
	/** Class of a predicate that makes the world it cites a declared delusion: {@code :LoisLane :denies :W} (read by {@link Declarations}, a world cited by it is also doxastic). */
	public static final String delusionalPredicate = decPrefix + "delusionalPredicate";
	/** The reverse of {@link #delusionalPredicate}: {@code :W :deniedBy :LoisLane}. */
	public static final String delusionalReversePredicate = decPrefix + "delusionalReversePredicate";
	/** Abstract class, superclass of every world type and qualification except {@code dec:reality}; written in the default graph of the answers only. */
	public static final String cognitiveWorld = decPrefix + "cognitiveWorld";
	/** Abstract class, superclass of the classes that declare a predicate governing ({@code dec:epistemicPredicate}, ...); written in the default graph of the answers only. */
	public static final String cognitivePredicate = decPrefix + "cognitivePredicate";
	/** Predicate {@code <counterpart> dec:counterpartOf <world>}: the named graph the counterpart is a copy of, in another context. */
	public static final String counterpartOf = decPrefix + "counterpartOf";
	/** Namespace of the opaque names of the counterparts of the worlds cited inside other worlds. */
	public static final String counterpartPrefix = decPrefix + "counterpart/";
	/** The qualification of a world in a cycle of the graph of the citations between worlds. */
	public static final String circularWorld = decPrefix + "circularWorld";
	/** The qualification of a world that is inconsistent by itself. */
	public static final String inconsistentWorld = decPrefix + "inconsistentWorld";
	/** Predicate {@code rdf:Subject dec:closedFor p} / {@code rdf:Object dec:closedFor p}: the values of p must agree across worlds. */
	public static final String CLOSED_FOR = decPrefix + "closedFor";

	/** Location of a dataset when the configuration gives none. */
	public static final String DEFAULT_LOCATION = "/tmp/dec-dataset";

	/** The type the default graph has when {@code dec:defaultGraphType} is absent. */
	public static final String DEFAULT_GRAPH_TYPE = "epistemic";
	/** The types the default graph can have ({@code dec:defaultGraphType}). */
	public static final List<String> DEFAULT_GRAPH_TYPES = List.of(DEFAULT_GRAPH_TYPE, "doxastic", "verbatim");

	// DEC type indices, in the order of decCategories (the rows and columns of the matrices below)
	/** Index of the verbatim type: registered, never inferred upon, receives nothing. */
	public static final int VERBATIM = 0;
	/** Index of the doxastic type. */
	public static final int DOXASTIC = 1;
	/** Index of the epistemic type. */
	public static final int EPISTEMIC = 2;
	/** Index of the conjectural type. */
	public static final int CONJECTURAL = 3;
	/** Index of the shared type: a fragment that the curator writes once and that every world below its context that is not verbatim holds as written; it receives nothing. */
	public static final int SHARED = 4;

	/** Number of DEC types. */
	private static final int numOfDecTypes = 5;
	/** {@code DecPermeations[x][y]}: a world of type x receives the content of the worlds of type y (in the same context). */
	public static final boolean[][] DecPermeations = new boolean[numOfDecTypes][numOfDecTypes];
	/** Whether a world of a given type is closed with the inference of the domain backend. */
	public static final boolean[]   DecInferenceSetting = new boolean[numOfDecTypes];
	/**
	 * The types of a child world whose content its context receives. The context is the reality for the worlds
	 * cited in the reality, and a world in the role of reality for the worlds cited inside it. The reality is not a
	 * type: it is the default graph, the union of what was asserted and of every epistemic world.
	 */
	private static final List<String> CONTEXT_RECEIVES = List.of("epistemic", "shared");
	/** The types of a child world that receives the content of its context. */
	private static final List<String> RECEIVES_CONTEXT = List.of("conjectural");

	/** The DEC type names, in the order of the indices above. */
	public static final List<String> decCategories = List.of(
		"verbatim", "doxastic", "epistemic", "conjectural", "shared"
	);

	/**
	 * The types a predicate can govern: every type but {@code shared}. A shared world is what the dataset says everybody knows, not what an
	 * agent says (decision of the user), so no predicate attributes it: a world is shared only by the type declaration
	 * {@code :S a dec:sharedWorld}, written and true epistemically. {@code dec:sharedPredicate} and {@code dec:sharedReversePredicate}
	 * are not recognised: like {@code dec:realityPredicate} they are content like any other.
	 */
	public static final List<String> governingCategories = List.of("verbatim", "doxastic", "epistemic", "conjectural");

	/** URI of a world type ({@code dec:epistemicWorld}) to its name ({@code epistemic}). */
	public static final Map<String, String> DECtypes = new HashMap<>();
	/** URI of a governing-predicate class ({@code dec:epistemicPredicate}) to the type of the world it governs. */
	public static final Map<String, String> DECpredicateTypes = new HashMap<>();
	/** URI of a reverse governing-predicate class ({@code dec:epistemicReversePredicate}) to the type of the world it governs. */
	public static final Map<String, String> DECReversePredicateTypes = new HashMap<>();

	/** The namespaces {@link #replacePrefixes} shortens, each with the prefix at the same position of {@link #PREFIXES}. */
	private static final String[] NAMESPACES = {
		"urn:x-arq:", RDF_NS, RDFS_NS, OWL_NS, XSD_NS, decPrefix,
		"https://www.dublincore.org/", "http://www.w3.org/ns/prov#", "http://example.org/"
	};
	private static final String[] PREFIXES = { "", "rdf:", "rdfs:", "owl:", "xsd:", "dec:", "dc:", "prov:", "ex:" };

	/**
	 * The beginnings of a subject that make a statement trivial: the standard namespaces, the Jena rule-engine
	 * namespace, and the bare prefixes {@code rdf}, {@code rdfs}, {@code owl} and {@code xsd}, which match any subject
	 * whose text begins with those letters (the label of a blank node, for example). The log output and the permeation
	 * depend on the bare prefixes.
	 */
	private static final String[] TRIVIAL_BEGINNINGS = {
		RDF_NS, RDFS_NS, OWL_NS, XSD_NS, "urn:x-hp-jena:rubrik/", "rdf", "rdfs", "owl", "xsd"
	};

	static {
		for (String category : decCategories) {
			DECtypes.put(decPrefix + category + "World", category);
		}
		for (String category : governingCategories) {
			DECpredicateTypes.put(decPrefix + category + "Predicate", category);
			DECReversePredicateTypes.put(decPrefix + category + "ReversePredicate", category);
		}

		// a delusional predicate cites a doxastic world that is declared delusional too: the delusion is read by Declarations
		DECpredicateTypes.put(delusionalPredicate, "doxastic");
		DECReversePredicateTypes.put(delusionalReversePredicate, "doxastic");

		// Permeations: DecPermeations[x][y] = true means that x receives the content of y (among the worlds of one context).
		// Verbatim worlds receive nothing and are not inferred upon.
		DecInferenceSetting[VERBATIM] = false;

		DecInferenceSetting[DOXASTIC] = true;
		DecPermeations[DOXASTIC][SHARED] = true;

		DecInferenceSetting[EPISTEMIC] = true;
		DecPermeations[EPISTEMIC][SHARED] = true;

		DecInferenceSetting[CONJECTURAL] = true;
		DecPermeations[CONJECTURAL][SHARED] = true;

		// a shared world is no cognitive world (decision of the user, 2026-12-05): it receives nothing, from nobody and not from itself, and is not
		// inferred upon; it only gives what it holds, as written, to every world that is not verbatim
		DecInferenceSetting[SHARED] = false;
	}

	/** The position of each type in {@link #decCategories}, looked up by hash: the order of the types of a world is asked for at every comparison of two of them. */
	private static final Map<String, Integer> CATEGORY_INDEX = new HashMap<>();

	static {
		for (int i = 0; i < decCategories.size(); i++) {
			CATEGORY_INDEX.put(decCategories.get(i), i);
		}
	}

	/**
	 * The position of a type in {@link #decCategories}.
	 *
	 * @param type a type name
	 * @return its index, or -1 as {@code List#indexOf} says when it is none
	 */
	static int categoryIndex(String type) {
		Integer index = CATEGORY_INDEX.get(type);
		return index == null ? -1 : index;
	}

	/**
	 * The error for a {@code dec:defaultGraphType} that is none of {@link #DEFAULT_GRAPH_TYPES}.
	 *
	 * @param found what the configuration gave
	 * @return the exception to throw
	 */
	public static IllegalArgumentException badDefaultGraphType(Object found) {
		return new IllegalArgumentException("dec:defaultGraphType must be dec:epistemicWorld, dec:doxasticWorld or dec:verbatimWorld, not " + found);
	}

	/**
	 * Whether a context receives the content of a child with these types: when any of them is epistemic or shared.
	 *
	 * @param childTypes the types of the child
	 * @return true if the context receives the child
	 */
	public static boolean contextReceives(Collection<String> childTypes) {
		for (String type : childTypes) {
			if (CONTEXT_RECEIVES.contains(type)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether a child with these types receives the content of its context: when any of them is conjectural.
	 *
	 * @param childTypes the types of the child
	 * @return true if the child receives the context
	 */
	public static boolean receivesContext(Collection<String> childTypes) {
		for (String type : childTypes) {
			if (RECEIVES_CONTEXT.contains(type)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether any world could receive from a world with these types in the permeation matrix, whatever it is itself: when not, {@link #receives} is false for every receiver, which lets
	 * a loop over the siblings of a world skip the ones that cannot give.
	 *
	 * @param donor the types of the world that would give
	 * @return true if some column of {@link #DecPermeations} of one of the types has a true entry
	 */
	public static boolean canGive(Collection<String> donor) {
		for (String d : donor) {
			int column = categoryIndex(d);
			for (boolean[] row : DecPermeations) {
				if (row[column]) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Whether any type of a receiving world admits any type of a donor world, both among the worlds of one context, in the permeation matrix: a world with
	 * several types receives according to the union of the rules of all of them.
	 *
	 * @param receiver the types of the world that would receive
	 * @param donor the types of the world that would give
	 * @return true if some pair of types is allowed by {@link #DecPermeations}
	 */
	public static boolean receives(Collection<String> receiver, Collection<String> donor) {
		if (receiver.contains("shared")) {
			return false;
		}
		for (String r : receiver) {
			for (String d : donor) {
				if (DecPermeations[categoryIndex(r)][categoryIndex(d)]) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Whether a world with these types is closed with the inference of the backend: it is if any of its types is.
	 *
	 * @param types the types of the world
	 * @return true if some type has inference enabled in {@link #DecInferenceSetting}
	 */
	public static boolean infers(Collection<String> types) {
		if (types.contains("shared")) {
			return false;
		}
		for (String type : types) {
			if (DecInferenceSetting[categoryIndex(type)]) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether an IRI belongs to the standard vocabularies the backend knows (RDF, RDFS, OWL, XSD).
	 *
	 * @param iri an IRI
	 * @return true if it starts with one of those namespaces
	 */
	public static boolean isStandardVocabulary(String iri) {
		return iri.startsWith(RDF_NS) || iri.startsWith(RDFS_NS) || iri.startsWith(OWL_NS) || iri.startsWith(XSD_NS);
	}

	/**
	 * Whether a statement is about the schema of a world and not about its individuals: a statement with a predicate of RDFS, OWL or SHACL
	 * other than the annotations and the identity of individuals, or the typing of a term as a class, a property or a shape. The statement of
	 * a world that the reality has to contain for the world to contradict it leaves these out.
	 *
	 * @param t the statement
	 * @return true for the statements of the schema of a world
	 */
	public static boolean isSchemaTriple(Triple t) {
		Node p = t.getPredicate();
		Node o = t.getObject();
		if (p.equals(RDF_TYPE)) {
			return o.isURI() && (o.getURI().startsWith(RDFS_NS) || o.getURI().startsWith(SHACL_NS)
				|| (o.getURI().startsWith(OWL_NS) && !o.getURI().equals(OWL_NS + "NamedIndividual")) || o.getURI().equals(RDF_NS + "Property"));
		}
		if (!p.isURI()) {
			return false;
		}
		String uri = p.getURI();
		if (uri.startsWith(SHACL_NS)) {
			return true;
		}
		if (uri.startsWith(RDFS_NS)) {
			return !SCHEMA_EXCEPTIONS.contains(uri);
		}
		return uri.startsWith(OWL_NS) && !SCHEMA_EXCEPTIONS.contains(uri);
	}

	/** The predicates of RDFS and OWL that are about individuals, not about the schema. */
	private static final Set<String> SCHEMA_EXCEPTIONS = Set.of(RDFS_NS + "label", RDFS_NS + "comment", RDFS_NS + "seeAlso",
		RDFS_NS + "isDefinedBy", OWL_NS + "sameAs", OWL_NS + "differentFrom");

	/**
	 * Whether a statement is a DEC statement: any of its terms is in the DEC namespace. In the reality such statements
	 * are kept apart from the inference (see {@link Permeation}).
	 *
	 * @param t the statement
	 * @return true if its subject, predicate or object starts with the DEC namespace
	 */
	public static boolean isDecStatement(Triple t) {
		return isDecTerm(t.getSubject()) || isDecTerm(t.getPredicate()) || isDecTerm(t.getObject());
	}

	/**
	 * Whether a node is an IRI of the DEC namespace.
	 *
	 * @param node any node
	 * @return true for an IRI that starts with the DEC namespace
	 */
	public static boolean isDecTerm(Node node) {
		return node.isURI() && node.getURI().startsWith(decPrefix);
	}

	/**
	 * Replaces the namespaces the reasoner knows with their short forms, for log output and for the tests.
	 *
	 * @param s a string containing IRIs
	 * @return the string with {@code rdf:}, {@code rdfs:}, {@code owl:}, {@code xsd:}, {@code dec:}, {@code dc:},
	 *         {@code prov:} and {@code ex:} in place of the long namespaces
	 */
	public static String replacePrefixes(String s) {
		String t = s;
		for (int i = 0; i < NAMESPACES.length; i++) {
			t = t.replace(NAMESPACES[i], PREFIXES[i]);
		}
		return t;
	}

	/**
	 * Whether a statement is the backend's own noise (RDF, RDFS, OWL, XSD axioms and their consequences), which must
	 * not be handed on from a world to the worlds that receive it. Only the subject counts: the statement is trivial
	 * when its subject starts with one of the standard namespaces (RDF, RDFS, OWL, XSD, or the Jena rule-engine
	 * namespace), except {@code rdf:subject} and {@code rdf:object}, or with one of the bare prefixes {@code rdf},
	 * {@code rdfs}, {@code owl} and {@code xsd}, which match any subject whose text begins with those letters (the
	 * label of a blank node, for example). The predicate and the object never matter.
	 *
	 * @param s the subject, as a string
	 * @return true if the statement is trivial
	 */
	public static boolean isTrivial(String s) {
		if (s == null || s.equals(RDF_SUBJECT.getURI()) || s.equals(RDF_OBJECT.getURI())) {
			return false;
		}
		for (String beginning : TRIVIAL_BEGINNINGS) {
			if (s.startsWith(beginning)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether a statement is trivial; see {@link #isTrivial(String)}. Called by {@link Permeation}
	 * on every statement a world receives, and by {@link Evaluation} on the content of the worlds it restores.
	 *
	 * @param t the statement
	 * @return true if its subject is in a standard namespace
	 */
	public static boolean isTrivial(Triple t) {
		return isTrivial(t.getSubject().toString());
	}

	/**
	 * Whether a quad is trivial; see {@link #isTrivial(String)}. Used only by the log output.
	 *
	 * @param q the quad
	 * @return true if its subject is in a standard namespace
	 */
	public static boolean isTrivial(Quad q) {
		return isTrivial(q.getSubject().toString());
	}

	/**
	 * First 16 hexadecimal digits of the SHA-256 of a text: the stable part of a derived blank node label, the same
	 * for the same text in every evaluation.
	 *
	 * @param text the text to digest
	 * @return the 16 hexadecimal digits
	 */
	public static String digest(String text) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)), 0, 8);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is required by every Java platform", e);
		}
	}

	/**
	 * Prints the arguments to the console whatever the log level, as {@link DecLog#print} does. Kept for the test
	 * classes, which print with it; the reasoner itself logs through {@link DecLog}. Remove together with the calls in
	 * {@code src/test} when they use {@link DecLog}.
	 *
	 * @param args what to print
	 */
	public static void out(Object... args) {
		DecLog.print(args);
	}

	/**
	 * The configured logging level of a position, as {@link DecLog#level} gives it. Kept for the test base class, which
	 * reads position 10; remove together with that call when it uses {@link DecLog}.
	 *
	 * @param n the position
	 * @return its level
	 */
	public static int getDebugLevel(int n) {
		return DecLog.level(n);
	}
}
