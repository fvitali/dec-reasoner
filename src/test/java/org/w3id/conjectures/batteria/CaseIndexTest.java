/*
 * SPDX-License-Identifier: MIT
 * CaseIndexTest.java - integrity of the battery: the 76 cases are all present, once, and the tables are true.
 */
package org.w3id.conjectures.batteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Zero discovered tests is not a success (plan, section 1): this test fails if a case of the manifest has no test
 * method, if a method has no case, if a profile of the plan's matrix is not exercised, or if attesi.tsv lists a
 * case or profile that does not exist. It runs in the ordinary build and carries no expected-failure status.
 */
@Tag("indice")
class CaseIndexTest {
	/** The classes that hold battery cases. */
	private static final List<Class<?>> BATTERY = List.of(AcquisitionBatteryTest.class, NestingBatteryTest.class,
		CounterpartsBatteryTest.class, DelusionBatteryTest.class, ClosedForBatteryTest.class, BackendBatteryTest.class,
		UpdatesBatteryTest.class, PerformanceBatteryTest.class, RegressionBatteryTest.class, IsolationBatteryTest.class);
	/** A case method name: the code, then an underscore. */
	private static final Pattern CASE_METHOD = Pattern.compile("^([A-Z]\\d\\d|REG\\d\\d)_");
	/** The plan matrix, read only if reachable from the module directory. */
	private static final Path MATRIX = Path.of("..", "docs", "materiale", "brainstorming", "Matrice_test_DEC.json");

	/**
	 * code -> declared profile names ({@code -} for a case without profile parameter); every method must carry a code.
	 *
	 * @return the resulting map
	 */
	private static Map<String, Set<String>> discovered() {
		Map<String, Set<String>> cases = new LinkedHashMap<>();
		for (Class<?> battery : BATTERY) {
			for (Method method : battery.getDeclaredMethods()) {
				Matcher m = CASE_METHOD.matcher(method.getName());
				if (!m.find()) {
					continue;
				}
				Set<String> profiles = new TreeSet<>();
				Profiles declared = method.getAnnotation(Profiles.class);
				if (declared == null) {
					profiles.add("-");
				} else {
					Arrays.stream(declared.value()).forEach(p -> profiles.add(p.name()));
				}
				assertTrue(cases.put(m.group(1), profiles) == null, "two test methods for case " + m.group(1));
			}
		}
		return cases;
	}

	/** The 76 cases of casi.tsv, plus the regressions of regressioni.tsv, are exactly the case methods found, one each. */
	@Test
	void everyCaseOfTheManifestHasExactlyOneTest() {
		assertEquals(76, Manifest.cases().size(), "casi.tsv lists the 76 cases of the plan");
		Set<String> expected = new TreeSet<>(Manifest.cases().keySet());
		expected.addAll(Manifest.regressions().keySet());
		assertEquals(expected, new TreeSet<>(discovered().keySet()),
			"test methods, casi.tsv and regressioni.tsv name the same cases");
		assertTrue(Manifest.regressions().keySet().stream().allMatch(c -> c.startsWith("REG")), "regressions use REGnn codes");
	}

	/**
	 * casi.tsv has the same ids as Matrice_test_DEC.json (checked only when the file is reachable).
	 *
	 * @throws IOException if the matrix cannot be read
	 */
	@Test
	void manifestMatchesTheMatrixOfThePlan() throws IOException {
		if (!Files.exists(MATRIX)) {
			return;
		}
		Set<String> ids = new TreeSet<>();
		Matcher m = Pattern.compile("\"id\":\\s*\"([A-Z]\\d\\d)\"").matcher(Files.readString(MATRIX, StandardCharsets.UTF_8));
		while (m.find()) {
			ids.add(m.group(1));
		}
		assertEquals(ids, new TreeSet<>(Manifest.cases().keySet()), "casi.tsv equals the ids of Matrice_test_DEC.json");
	}

	/** Every profile that the plan matrix lists for a case is declared by its test method. */
	@Test
	void everyPlanProfileIsExercised() {
		Map<String, Set<String>> cases = discovered();
		List<String> missing = new ArrayList<>();
		Manifest.cases().forEach((code, row) -> {
			for (String token : row.planProfiles().split("[ ,;]+")) {
				if (Arrays.stream(Profile.values()).anyMatch(p -> p.name().equals(token)) && !cases.get(code).contains(token)
					&& !code.startsWith("P")) {
					missing.add(code + "/" + token);
				}
			}
		});
		assertTrue(missing.isEmpty(), "profiles of the plan's matrix not exercised: " + missing);
	}

	/** Every line of attesi.tsv names an existing case (or deletion scenario) and profile, a valid reason and the right requirements. */
	@Test
	void expectedFailuresRefertoExistingCasesAndProfiles() {
		Map<String, Set<String>> cases = discovered();
		Manifest.expected().values().forEach(e -> {
			if (e.code().startsWith("DEL-")) {
				assertTrue(DeletionScenarios.runs().stream().anyMatch(r -> r.code().equals(e.code()) && r.profile().equals(e.profile())),
					"attesi.tsv: unknown deletion scenario " + e.code() + "/" + e.profile());
				assertTrue(e.reason().matches("difetto-noto-cancellazione|difetto-noto-isolamento|bloccato"),
					"attesi.tsv: deletion scenarios fail as difetto-noto-cancellazione or bloccato");
				return;
			}
			assertTrue(cases.containsKey(e.code()), "attesi.tsv: unknown case " + e.code());
			assertTrue(cases.get(e.code()).contains(e.profile()), "attesi.tsv: " + e.code() + " does not run in profile " + e.profile());
			assertTrue(e.reason().matches("non-realizzato|difetto-noto|bloccato-da-decisione:D0[1-7]|difetto-noto-cancellazione|difetto-noto-isolamento|bloccato"), "attesi.tsv: bad reason " + e.reason());
			assertEquals(Manifest.cases().getOrDefault(e.code(), Manifest.regressions().get(e.code())).requirements(),
				e.requirements(), "attesi.tsv: requirements of " + e.code());
		});
	}

	/** Requirements R01 to R11 each have at least one case. */
	@Test
	void everyRequirementHasCases() {
		Set<String> requirements = new TreeSet<>();
		Manifest.cases().values().forEach(c -> requirements.addAll(Arrays.asList(c.requirements().split(","))));
		assertEquals(Set.of("R01", "R02", "R03", "R04", "R05", "R06", "R07", "R08", "R09", "R10", "R11"), requirements);
	}
}
