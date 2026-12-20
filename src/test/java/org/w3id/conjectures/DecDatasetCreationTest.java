/*
 * SPDX-License-Identifier: MIT
 * DecDatasetCreationTest.java - legacy DecDataset tests: construction and configuration of a DecDataset: storage, singleton, timeout.
 */
package org.w3id.conjectures;

import org.apache.jena.reasoner.ReasonerRegistry;
import org.apache.jena.sparql.core.DatasetGraph;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Order;
import org.apache.jena.query.Dataset;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.MethodOrderer;

/**
 * Legacy tests on construction and configuration of a {@link DecDataset}: storage, singleton, timeout.
 * Split by theme from the original {@code DecDatasetTest}: same test methods, assertions and outcomes.
 */
@SuppressWarnings("unused")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class DecDatasetCreationTest extends DecDatasetTestBase {

	/**
	 * Creating a {@link DecDataset} on TDB2 storage (location {@code ""}, union default graph) succeeds and yields a non-null dataset.
	 *
	 * <p>Test 1 of the original suite (its assertion messages start with "Test 1:").
	 */
	@Order(1)
	@Test
	
	
	void test001_TDB2Dataset() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 1 testTDB2Dataset\n----------------------------");
		DatasetGraph dataset = new DecDataset("", true, true, 60000, ReasonerRegistry.getOWLReasoner(),"1");
		checkNotNull(dataset, "Test 1: TDB2 dataset should be created successfully", "TDB2 dataset created successfully as expected");
	}

	/**
	 * Creating an in-memory {@link DecDataset} succeeds and yields a non-null dataset.
	 *
	 * <p>Test 2 of the original suite (its assertion messages start with "Test 2:").
	 */
	@Order(2)
	
	@Test
	
	
	void test002_InMemoryDataset() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 2 testInMemoryDataset\n----------------------------");
		DatasetGraph dataset = new DecDataset(null, false, false, 60000, ReasonerRegistry.getOWLReasoner(),"1");
		checkNotNull(dataset, "Test 2: In-memory dataset should be created successfully", "In-memory dataset created successfully as expected");
	}

	/**
	 * {@code DecDataset.getInstance()} returns the dataset created by the fixture (non-null and the same object).
	 *
	 * <p>Test 3 of the original suite (its assertion messages start with "Test 3:").
	 */
	@Order(3)
	
	@Test
	
	
	void test003_GetInstance() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 3 testGetInstance\n----------------------------");
		checkNotNull(DecDataset.getInstance(), "Test 3: getInstance() should return a non-null dataset", "getInstance() returned correct dataset instance as expected");
		checkEquals(dataset, DecDataset.getInstance(), "Test 3: getInstance() should return the same dataset instance", "getInstance() returned correct dataset instance as expected");
	}

	/**
	 * The query timeout passed to the constructor (30000 ms) is returned by {@code getQueryTimeout()}.
	 *
	 * <p>Test 4 of the original suite (its assertion messages start with "Test 4:").
	 */
	@Order(4)
	
	@Test
	
	
	void test004_QueryTimeout() {
		if (debug >= 1) DecUtils.out("\n----------------------------\n 4 testQueryTimeout\n----------------------------");
		DecDataset dataset = new DecDataset(null, false, false, 30000, ReasonerRegistry.getOWLReasoner(),"1");
		checkEquals(30000, dataset.getQueryTimeout(), "Test 4: Query timeout should be set to 30000", "Query timeout set correctly to 30000 as expected");
	}

}
