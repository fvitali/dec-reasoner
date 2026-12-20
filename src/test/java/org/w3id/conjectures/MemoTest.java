/*
 * SPDX-License-Identifier: MIT
 * MemoTest.java - the memory of the validations that threads share computes each key once and forgets a key whose computation failed.
 */
package org.w3id.conjectures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

/** What {@link Memo} promises to the threads of the controls: one computation for a key, however many ask at once, the same result for all, and no result kept for a computation that failed. */
class MemoTest {
	@Test
	void aKeyAskedByManyThreadsAtOnceIsComputedOnce() throws Exception {
		Memo<String, Integer> memo = new Memo<>();
		AtomicInteger computed = new AtomicInteger();
		int threads = 16;
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		try {
			List<Future<Integer>> results = new ArrayList<>();
			for (int i = 0; i < threads; i++) {
				results.add(pool.submit(() -> {
					start.await();
					return memo.get("k", () -> {
						computed.incrementAndGet();
						try {
							Thread.sleep(50);
						} catch (InterruptedException interrupted) {
							Thread.currentThread().interrupt();
						}
						return 7;
					});
				}));
			}
			start.countDown();
			for (Future<Integer> result : results) {
				assertEquals(7, result.get());
			}
		} finally {
			pool.shutdownNow();
		}
		assertEquals(1, computed.get());
	}

	@Test
	void aFailedComputationIsForgottenAndTheErrorIsThrown() {
		Memo<String, Integer> memo = new Memo<>();
		assertThrows(IllegalStateException.class, () -> memo.get("k", () -> {
			throw new IllegalStateException("no");
		}));
		assertEquals(3, memo.get("k", () -> 3));
	}
}
