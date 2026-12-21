## How to run it

From the project root, with `JAVA_TOOL_OPTIONS="-Djava.io.tmpdir=$TMPDIR"` if the default temporary folder is not writable:

```
mvn -B -o -f reasoner/pom.xml clean test                          # everything except the P cases
mvn -B -o -f reasoner/pom.xml test -Dbatteria.groups=gruppo-A     # one group: gruppo-A, -N, -K, -L, -C, -V, -U
mvn -B -o -f reasoner/pom.xml test -Dtest=ClosedForBatteryTest    # one class
mvn -B -o -f reasoner/pom.xml test -Pprestazioni                  # the cases P01-P10, separately
```

The build fails if a case listed in `attesi.tsv` passes (`INATTESO_SUPERATO`), if a case not listed fails (`INATTESO_FALLITO`), or if `CaseIndexTest` finds a mismatch among the 76 cases of the manifest, the test methods and the Matrix. The gate was tested at delivery: a case that passes but is listed makes the build fail, and so does one that fails but is not listed.

When an epoch makes a case pass, that case's line leaves `attesi.tsv` (if it stays, the build fails: that is the signal that the case has passed). To regenerate the list after a deliberate revision: `-Dbatteria.record=true` (no failure; raw results in `reasoner/target/batteria/esiti.tsv`).

## How it is built

Under `reasoner/src/test/` (no production file touched; `reasoner/pom.xml` has only the surefire configuration and the `prestazioni` profile).

| File | Role |
| --- | --- |
| `java/.../batteria/Harness.java` | A new dataset for each case; data with SPARQL INSERT DATA, reads with SPARQL on the dataset (public interface); log of every update, query and sorted result; observation methods with no public form that throw `NotObservable` |
| `Profile.java`, `Profiles.java` | Profiles I0, IR, IO, SR, SO; one run per declared profile |
| `Data.java` | Notation of the plan (p, q, t, governing predicates, CP) |
| `ExpectedOutcome.java` | Extension that compares each run with `attesi.tsv`: build gate, outcomes in `target/batteria/esiti.tsv`, log per case in `target/batteria/log/<case>-<profile>.txt` (input, queries, results, times, heap) |
| `RunReport.java` | At the end of a run writes `target/batteria/resoconto.json` and `.md` (header, status per case, per profile, per requirement) and inserts this note (`resources/batteria/resoconto-note.md`) into them |
| `Manifest.java`, `CaseIndexTest.java` | Reading of the tables and integrity check (76 cases, one test each, Matrix profiles exercised, requirements R01-R11 covered) |
| `AcquisitionBatteryTest` (A), `NestingBatteryTest` (N), `CounterpartsBatteryTest` (K), `DelusionBatteryTest` (L), `ClosedForBatteryTest` (C), `BackendBatteryTest` (V), `UpdatesBatteryTest` (U), `PerformanceBatteryTest` (P) | The cases; the method is named `<code>_<description>` |
| `resources/batteria/fixture/` | F1-F6 and the Guernica scenario, as files |
| `resources/batteria/casi.tsv` | Manifest: code, group, requirements (from the plan's table, section 11), profiles, decisions |
| `resources/batteria/attesi.tsv` | The expected failures: code, profile, reason (`non-realizzato`, `difetto-noto`, `bloccato-da-decisione:D0x`), requirements, note |

## Choices and limits

1. **Observations with no public form.** Many oracles of the plan (COUNT_W, W(C,a,pred,G), ID(W), ORIGIN, NEG, BAD, SUSPENDED, constraints on sets, incoherence, CALLS, VISITED, completeness status, validation report, DEC export, state of a reification, delusion of an occurrence, shape of the answer, slicing switch, evaluation limits) have no public form today. They are `Harness` methods that throw `NotObservable`: the case fails, and the failure is listed as "not realised". Where possible the observable checks run first (worlds by graph name, root view, absences): a case that fails on an observable check is a real comparison with the reasoner. **The steps after the first unobservable point have not yet been run**, and the formats that these methods return (for example "incomplete", "CP=off", the lines of the report) are test-side hypotheses: they must be confirmed when an epoch gives the point its public form.
2. **IR repetition in IO.** Applied as the plan says (section 1) to every IR case, except N08 (the backend is a test rule, IR only). SR and SO run with the RDFS/OWL backend: SHACL is not integrated in the reasoner, so the cases that require validation are "not realised" or blocked.
3. **Open decisions.** The cases with a decision in the Matrix (C03, K05, K08, L10, N10, N11, V09, U09) run up to the step that depends on the decision and then throw `BlockedByDecision`; no oracle is chosen. Inconsistency in the plan: V01 and V03 ("as V01") say to configure the shape F5 as an incompatibility, "decision D05", and U05 runs V01, but the Matrix does not link D05 to any case. I treated them as blocked by D05 (V01, V03, U05). V04 and P07 also depend on the configuration vocabulary of D05 (the completeness policy of the shape), but the plan does not say so: I left them "not realised". The PM decides whether to reclassify them. C03 has a determined legacy part (identity in R, no disagreement) and a CP=on part that depends on D01: a single test, which stays blocked by D01.
4. **closedFor.** C01-C05 are written with the plan's expected outcome; a case that fails on the closedFor check is listed in `attesi.tsv` as `difetto-noto` (known defect), and leaves the list when it passes.
5. **Oracles interpreted from the plan's text** (to review if not shared): N04 "reconstructing the snapshot" as a change in the same dataset (an UPDATE that replaces the link, with no residues); V05 second step read as "q and t absent in the belief"; K04 with a functional property (`:identity`, two values) and an inverse-functional one (`:ssn`), with a preliminary check that the identity derived in R exists; L09 and L11 also check that the local delusion declaration does not appear in R as a triple; the label `dec:delusionalWorld` is used only to check the absence of a delusion, never as proof that there is one (except L12, where it is the public form available today of the derived delusion); U06 turns CP off by removing the triple `dec:useCounterparts` with SPARQL (today CP is data, not configuration).
6. **Steps not run.** K09: legacy case 28 is `@Disabled` in the legacy suite ("not working and VERY SLOW"); I do not run it, so as not to block the build, and K09 fails for this reason (cause recorded). V08: the iteration limit and the timeout are not configurable, so the backend that does not terminate is never loaded with data. A08: Jena 4.8.0 does not read `<<( ... )>>` (`Bad subject in RDF-star triple`); this also holds for Jena 5.1.0 (same outcomes of the suite on 5.1.0).
7. **Cases that pass with caution.** N03 passes because the reasoner today propagates nothing through nested links: the plan's expectation (p does not rise) is met, but the test does not distinguish a correct reasoner from one that does not propagate. K01, K04, K06 and V05 have positive checks (identity in R, q/t in the shared schema) and are more discriminating. K09 has a weak oracle by construction (absence of a counterpart predicate: the plan asks to record, not to judge).
8. **P cases.** They run the full reference (and check its answer) and then ask for the slicing switch or the VISITED/CALLS tools, which do not exist: expected failure. The benchmark protocol of the plan (warm-up, 20 measurements, p95, memory) is not implemented: it belongs to the benchmarks task. The sizes (1, 10, 100, 1000 worlds; depth up to 25) are those of the plan.
9. **Suite in parallel.** `DecDataset` has static state (instance, log levels): the battery must not run in parallel (surefire is sequential by default). `junit-platform.properties` enables the auto-detection of the extensions for `RunReport`, which passively observes the legacy suite too, without modifying it.
10. **Plan and legacy suite.** The plan mentions 33 legacy `@Test`; there are 32 (test009 does not exist), as in the baseline.

## Historical note

The report describes only the last run: the history of the defects later fixed (closedFor, re-evaluation after deletions, other behaviours) is not repeated here.
