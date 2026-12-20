/*
 * SPDX-License-Identifier: MIT
 * TempDirectories.java - removes the directories (TDB2 databases, files) that a test created with Harness.tempDirectory.
 */
package org.w3id.conjectures.batteria;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Global JUnit extension (registered in {@code META-INF/services}): a directory made by {@link Harness#tempDirectory} is
 * deleted when the test that made it ends; one made outside a test (in a {@code @BeforeAll}) when its class ends. A TDB2
 * database weighs hundreds of megabytes, so none must survive the run.
 */
public class TempDirectories implements BeforeEachCallback, AfterEachCallback, AfterAllCallback {
	private static final List<Path> CREATED = new ArrayList<>();
	private static int markOfTheTest = 0;

	/**
	 * Records a directory to delete.
	 *
	 * @param directory the directory just made
	 */
	static synchronized void register(Path directory) {
		CREATED.add(directory);
	}

	/**
	 * Deletes a directory tree, ignoring what cannot be deleted.
	 *
	 * @param root the directory to delete
	 */
	static void deleteTree(Path root) {
		try (Stream<Path> paths = Files.walk(root)) {
			paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
		} catch (IOException e) {
			// a temporary directory left behind is harmless
		}
	}

	private static synchronized void deleteFrom(int first) {
		for (int i = CREATED.size() - 1; i >= first; i--) {
			deleteTree(CREATED.remove(i));
		}
	}

	@Override
	public void beforeEach(ExtensionContext context) {
		synchronized (TempDirectories.class) {
			markOfTheTest = CREATED.size();
		}
	}

	@Override
	public void afterEach(ExtensionContext context) {
		deleteFrom(markOfTheTest);
	}

	@Override
	public void afterAll(ExtensionContext context) {
		deleteFrom(0);
	}
}
