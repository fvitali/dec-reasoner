/*
 * SPDX-License-Identifier: MIT
 * ExpectedOutcome.java - JUnit extension that turns the expected failures of attesi.tsv into a build gate.
 */
package org.w3id.conjectures.batteria;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.InvocationInterceptor;
import org.junit.jupiter.api.extension.ReflectiveInvocationContext;
import org.opentest4j.TestAbortedException;

/**
 * Classifies every execution of a battery case against {@code attesi.tsv}:
 *
 * <ul>
 * <li>passes and is not listed: {@code SUPERATO};</li>
 * <li>fails and is listed: {@code ATTESO_FALLITO}, reported to JUnit as skipped so the build stays green;</li>
 * <li>passes but is listed: {@code INATTESO_SUPERATO}, the build fails (the line must go);</li>
 * <li>fails and is not listed: {@code INATTESO_FALLITO}, the build fails with the original error.</li>
 * </ul>
 *
 * With {@code -Dbatteria.record=true} nothing fails: the raw outcome is recorded, which is how
 * {@code attesi.tsv} is (re)generated after a deliberate review.
 *
 * <p>Every execution is appended to {@code target/batteria/esiti.tsv} for {@link RunReport}. The gate of the cases run with
 * each base reasoner is the same class with another {@link Gate} ({@link BaseReasonerOutcome}).
 */
public class ExpectedOutcome implements InvocationInterceptor {
	/**
	 * What tells one gate from another.
	 *
	 * @param outcomes where every execution is appended
	 * @param logDirectory the directory, beside {@code outcomes}, with the log of each case
	 * @param recordProperty the system property that switches the record mode on
	 * @param tableName the name of the table of expected failures, for the messages
	 * @param reasonOf the reason an execution is expected to fail, by {@code code/subject}, or null if it is not listed
	 * @param subjectType the type of the argument that names the subject of the execution (profile, reasoner) when the case has no key
	 * @param planColumns whether the outcomes carry the requirements and the heap, as for the cases of the plan
	 */
	record Gate(Path outcomes, String logDirectory, String recordProperty, String tableName, Function<String, String> reasonOf,
			Class<?> subjectType, boolean planColumns) {
	}

	/** The gate of the cases of the plan. */
	private static final Gate PLAN = new Gate(Path.of("target", "batteria", "esiti.tsv"), "log", "batteria.record", "attesi.tsv",
		key -> Manifest.expected().containsKey(key) ? Manifest.expected().get(key).reason() : null, Profile.class, true);
	/** The outcomes files already emptied by this run. */
	private static final Set<Path> PREPARED = new HashSet<>();
	/** Where every execution of the plan is appended, for {@link RunReport}. */
	static final Path OUTCOMES = PLAN.outcomes();

	/** This gate. */
	private final Gate gate;
	/** Record mode: classify and log but never fail. */
	private final boolean record;

	/** The gate of the cases of the plan. */
	public ExpectedOutcome() {
		this(PLAN);
	}

	/**
	 * A gate with its own table and files; the outcomes file is emptied the first time a gate that writes to it is created.
	 *
	 * @param gate what tells this gate from the one of the plan
	 */
	protected ExpectedOutcome(Gate gate) {
		this.gate = gate;
		this.record = Boolean.getBoolean(gate.recordProperty());
		synchronized (PREPARED) {
			if (PREPARED.add(gate.outcomes())) {
				try {
					Files.createDirectories(gate.outcomes().getParent());
					Files.deleteIfExists(gate.outcomes());
				} catch (IOException e) {
					throw new IllegalStateException("cannot prepare " + gate.outcomes(), e);
				}
			}
		}
	}

	@Override
	public void interceptTestMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> context,
			ExtensionContext extension) throws Throwable {
		classify(invocation, context);
	}

	@Override
	public void interceptTestTemplateMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> context,
			ExtensionContext extension) throws Throwable {
		classify(invocation, context);
	}

	/**
	 * Runs the case and classifies it against the table of the gate, then fails or aborts accordingly. A test whose name has
	 * no underscore is not a case of the battery and runs as it is.
	 *
	 * @param invocation the test invocation
	 * @param context the test method and its arguments
	 * @throws Throwable the original failure, for an unexpected failure
	 */
	private void classify(Invocation<Void> invocation, ReflectiveInvocationContext<Method> context) throws Throwable {
		String name = context.getExecutable().getName();
		if (name.indexOf('_') < 0) {
			invocation.proceed();
			return;
		}
		CaseKey key = context.getArguments().stream().filter(CaseKey.class::isInstance).map(CaseKey.class::cast).findFirst().orElse(null);
		String code = key != null ? key.code() : name.substring(0, name.indexOf('_'));
		String subject = key != null ? key.profile()
			: context.getArguments().stream().filter(gate.subjectType()::isInstance).map(Object::toString).findFirst().orElse("-");
		String reason = gate.reasonOf().apply(code + "/" + subject);
		Harness.beginCase();
		long start = System.nanoTime();
		Throwable failure = null;
		try {
			invocation.proceed();
		} catch (Throwable t) {
			failure = t;
		}
		long millis = (System.nanoTime() - start) / 1_000_000;
		String status = failure == null ? (reason == null ? "SUPERATO" : "INATTESO_SUPERATO")
			: (reason == null ? "INATTESO_FALLITO" : "ATTESO_FALLITO");
		String message = failure == null ? "" : failure.getClass().getSimpleName() + ": " + failure.getMessage();
		append(code, subject, status, reason, millis, message);
		writeLog(code, subject, status, message);
		if (record) {
			return;
		}
		switch (status) {
			case "ATTESO_FALLITO" -> throw new TestAbortedException("expected failure (" + reason + "): " + message);
			case "INATTESO_SUPERATO" -> throw new AssertionError(code + "/" + subject + " passed but " + gate.tableName()
				+ " lists it as expected to fail (" + reason + "): remove that line from " + gate.tableName());
			case "INATTESO_FALLITO" -> throw failure;
			default -> {
			}
		}
	}

	/**
	 * Writes the per-case log: status, first failure and every dataset log.
	 *
	 * @param code the case code
	 * @param subject the profile or reasoner, or {@code -}
	 * @param status the classification
	 * @param message the first failure message, or empty
	 * @throws IOException if the file cannot be written
	 */
	private void writeLog(String code, String subject, String status, String message) throws IOException {
		Path file = gate.outcomes().resolveSibling(gate.logDirectory()).resolve(code + "-" + subject + ".txt");
		Files.createDirectories(file.getParent());
		Files.writeString(file, "# " + code + "/" + subject + " " + status + "\n# " + message + "\n" + Harness.caseLog(),
			StandardCharsets.UTF_8);
	}

	/**
	 * Appends one line to the outcomes file.
	 *
	 * @param code the case code
	 * @param subject the profile or reasoner, or {@code -}
	 * @param status the classification
	 * @param reason the reason it is expected to fail, or null
	 * @param millis the duration
	 * @param message the first failure message, or empty
	 * @throws IOException if the file cannot be written
	 */
	private void append(String code, String subject, String status, String reason, long millis, String message) throws IOException {
		String oneLine = message.replaceAll("\\s+", " ");
		String shortMessage = oneLine.substring(0, Math.min(oneLine.length(), 900));
		String line;
		if (gate.planColumns()) {
			Manifest.CaseRow row = Manifest.cases().getOrDefault(code, Manifest.regressions().get(code));
			Runtime rt = Runtime.getRuntime();
			long heapMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
			line = String.join("\t", code, subject, status, reason == null ? "-" : reason,
				row != null ? row.requirements() : code.startsWith("DEL-") ? "R10" : "?", Long.toString(millis), Long.toString(heapMb), shortMessage);
		} else {
			line = String.join("\t", code, subject, status, reason == null ? "-" : reason, Long.toString(millis), shortMessage);
		}
		synchronized (PREPARED) {
			Files.writeString(gate.outcomes(), line + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		}
	}
}
