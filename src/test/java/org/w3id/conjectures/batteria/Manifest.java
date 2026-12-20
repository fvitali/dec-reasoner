/*
 * SPDX-License-Identifier: MIT
 * Manifest.java - reads the two resource tables of the battery: casi.tsv (the 76 cases) and attesi.tsv (expected failures).
 */
package org.w3id.conjectures.batteria;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tab-separated tables under {@code src/test/resources/batteria}. Lines starting with {@code #} are comments.
 *
 * <ul>
 * <li>{@code casi.tsv}: code, group, requirements, plan profiles, decisions, type.</li>
 * <li>{@code regressioni.tsv}: same columns, for the regression cases outside the plan (codes {@code REGnn}).</li>
 * <li>{@code attesi.tsv}: code, profile ({@code -} for a case without profile parameter), reason
 * ({@code non-realizzato}, {@code difetto-noto} or {@code bloccato-da-decisione:D0x}), requirements, note.</li>
 * </ul>
 */
public final class Manifest {
	/**
	 * One row of casi.tsv.
	 *
	 * @param code the case code
	 * @param group the group letter
	 * @param requirements the requirements of the case, comma separated
	 * @param planProfiles the profiles listed by the plan
	 * @param decisions the open decisions
	 */
	public record CaseRow(String code, String group, String requirements, String planProfiles, String decisions) {
	}

	/**
	 * One row of attesi.tsv: a case/profile that is expected to fail, and why.
	 *
	 * @param code the case code
	 * @param profile the profile of the dataset
	 * @param reason the reason
	 * @param requirements the requirements of the case, comma separated
	 * @param note the note
	 */
	public record Expected(String code, String profile, String reason, String requirements, String note) {
		/**
		 * The key used in attesi.tsv.
		 *
		 * @return {@code code/profile}
		 */
		public String key() {
			return code + "/" + profile;
		}
	}

	/** The 76 cases of the plan, in file order. */
	private static final Map<String, CaseRow> CASES = new LinkedHashMap<>();
	/** The regression cases outside the plan. */
	private static final Map<String, CaseRow> REGRESSIONS = new LinkedHashMap<>();
	/** The expected failures, by {@code code/profile}. */
	private static final Map<String, Expected> EXPECTED = new LinkedHashMap<>();

	static {
		for (String[] f : table("/batteria/casi.tsv")) {
			CASES.put(f[0], new CaseRow(f[0], f[1], f[2], f[3], f[4]));
		}
		for (String[] f : table("/batteria/regressioni.tsv")) {
			REGRESSIONS.put(f[0], new CaseRow(f[0], f[1], f[2], f[3], f[4]));
		}
		for (String[] f : table("/batteria/attesi.tsv")) {
			Expected e = new Expected(f[0], f[1], f[2], f[3], f.length > 4 ? f[4] : "");
			EXPECTED.put(e.key(), e);
		}
	}

	/** Static holder, not instantiable. */
	private Manifest() {
	}

	/**
	 * The 76 cases, in file order.
	 *
	 * @return the resulting map
	 */
	public static Map<String, CaseRow> cases() {
		return CASES;
	}

	/**
	 * Regression cases found after the plan was written (regressioni.tsv): outside the 76 cases of the plan.
	 *
	 * @return the resulting map
	 */
	public static Map<String, CaseRow> regressions() {
		return REGRESSIONS;
	}

	/**
	 * The expected failures, keyed by {@code code/profile}.
	 *
	 * @return the resulting map
	 */
	public static Map<String, Expected> expected() {
		return EXPECTED;
	}

	/**
	 * Reads a tab-separated resource, skipping blank and comment lines.
	 *
	 * @param resource the classpath resource
	 * @return one array of fields per line
	 */
	static List<String[]> table(String resource) {
		List<String[]> rows = new ArrayList<>();
		try (InputStream in = Manifest.class.getResourceAsStream(resource)) {
			if (in == null) {
				throw new IllegalStateException("missing resource " + resource);
			}
			BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
			String line;
			while ((line = reader.readLine()) != null) {
				if (!line.isBlank() && !line.startsWith("#")) {
					rows.add(line.split("\t", -1));
				}
			}
		} catch (IOException e) {
			throw new IllegalStateException("cannot read " + resource, e);
		}
		return rows;
	}
}
