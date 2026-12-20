/*
 * SPDX-License-Identifier: MIT
 * UseCounterparts.java - the values of dec:useCounterparts: referential opacity, transparency, or what Jena does.
 */
package org.w3id.conjectures;

import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Node;

/**
 * The value of the parameter {@code dec:useCounterparts} (decision of 2026-11-27, E04): whether the worlds are closed to
 * identity. It is read from the configuration of the dataset and may be overridden in the data with
 * {@code [] dec:useCounterparts false}, as {@code dec:baseReasoner} and {@code dec:validate} are; without either it is
 * {@link #AUTO}. A value that is not one of the three is never replaced silently: the configuration does not open and the
 * update that writes it is refused.
 *
 * <p>State: none. Used by {@link Declarations} (the option in the data), {@link DecDatasetAssembler} (the configuration),
 * {@link Evaluation.Settings} and {@link WorldRegistry} (where the counterparts are made).
 */
enum UseCounterparts {
	/** What Jena and Fuseki do today: named graphs and triple terms are opaque, the classic reification is transparent. */
	AUTO("auto"),
	/** Referential opacity: every world is closed to identity. The behaviour of the counterparts of the nested worlds. */
	TRUE("true"),
	/** Referential transparency: an {@code owl:sameAs} that holds applies inside the worlds too. */
	FALSE("false");

	private final String text;

	UseCounterparts(String text) {
		this.text = text;
	}

	/**
	 * The text of the value, as it is written in the configuration and in the data.
	 *
	 * @return {@code auto}, {@code true} or {@code false}
	 */
	String text() {
		return text;
	}

	/**
	 * Reads the value an option of the configuration or of the data has: {@code auto}, {@code true} or {@code false} as a simple
	 * literal ({@code xsd:string}); {@code true} and {@code false} also as an {@code xsd:boolean}. Any other datatype
	 * ({@code "true"^^xsd:integer}) and any language tag ({@code "true"@en}) is refused.
	 *
	 * @param value the object of the statement
	 * @return the value
	 * @throws IllegalArgumentException if it is not such a literal with one of the three texts
	 */
	static UseCounterparts of(Node value) {
		String lexical = null;
		if (value.isLiteral()) {
			boolean string = XSDDatatype.XSDstring.equals(value.getLiteralDatatype());
			boolean flag = XSDDatatype.XSDboolean.equals(value.getLiteralDatatype());
			if (string || flag) {
				lexical = value.getLiteralLexicalForm();
				if (flag && AUTO.text.equals(lexical)) {
					lexical = null;
				}
			}
		}
		for (UseCounterparts candidate : values()) {
			if (candidate.text.equals(lexical)) {
				return candidate;
			}
		}
		throw new IllegalArgumentException("dec:useCounterparts must be auto, true or false, not " + value);
	}
}
