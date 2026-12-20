# Reproducing the evaluation of the DEC reasoner 1.0

This folder is a self-contained package: datasets, queries and scripts to repeat the measurements of the evaluation of the DEC reasoner 1.0 **with and without the optimisations** described in the paper, and to produce the result tables. The discussion of the results is in the detail document [`evaluation-dec-1.0.md`](evaluation-dec-1.0.md) (same folder). This README only says what is here and how to run it.

Everything runs locally, from the files in this folder, with no network access except the one-off resolution of the Jena libraries (`./run.sh --setup`). No LLM and no external service is involved when the measurement runs.

## What is measured

The reasoner 1.0 is loaded with a Renaissance-paintings knowledge base (data from Wikidata plus hand-written, seeded cases) in three sizes (about 2,500, 5,000 and 10,000 triples of real data; see "Datasets"). For every **size x base reasoner x configuration** the scripts measure:

- the **load time** (permeation, inference and the controls all run at load time in the 1.0), the **wall-clock time** of the trial and the **peak resident memory** of the Java processes;
- the **correctness**: for each seeded case an ASK query (in `queries/observation/`) is asked and the answer is compared with the expected one in `data/expected-e06-t005f.tsv`, engine by engine.

Dimensions:

| dimension | values |
|---|---|
| size | `2500`, `5000`, `10k` (the files `renaissance-wd-*.trig`) |
| base reasoner (`--engines`) | `rdfs` (Jena RDFS), `micro`, `mini`, `full` (Jena OWL Micro, Mini, Full rule reasoners) |
| configuration (`--configs`) | **A** inference only; **B** inference + `dec:closedFor`; **C** B + `dec:checkInconsistencies` |

Configuration B loads the dataset once per closed predicate (`ex:mainAuthor`, `ex:commissionedBy`, `ex:conservationState`), each time with that predicate's `rdf:subject dec:closedFor` declaration only, and takes the union of the answers, because the 1.0 remembers a single `rdf:subject dec:closedFor` per pass (see "Known defects"). Configuration C adds one load with `[] dec:checkInconsistencies true` (and the closed-by-object declaration of `ex:sitter`).

### The three groups

| group (`--group`) | what it does |
|---|---|
| `naive` | whole datasets, **one trial at a time**, 6 GiB per Java process, one Fuseki process per load. This is the "obvious" way of using the 1.0. |
| `infra` | whole datasets, **more memory** per Java process (up to 8 GiB for OWL Mini and Full, chosen from the RAM of the machine), **independent trials in parallel** (size x engine x configuration), up to `cores - 2` processes at once within the memory budget. |
| `optimized` | everything of `infra`, plus **slicing**: the dataset is cut in slices, one per connected component of artworks (works in the same world, tied by `owl:sameAs`/`owl:differentFrom`, sharing a closed-by-object value, or linked to each other); each slice carries the whole `ex:S_Shared` **reduced to the syntactic module** of the terms of the slice; slices are loaded by several Java processes **in parallel**; the controls (closedFor, checkInconsistencies) are loaded **only where they are needed**: slices with fewer than two worlds and no seeded case of kind T2, T3, T4 are loaded in configuration A even when B or C is asked. For every engine, configuration A is also measured with the whole `S_Shared` instead of the module, to check that the reduction changes no answer. |

The groups run one after the other, never together, because they compete for the same memory and cores. Slices are not shipped: they are generated from the datasets the first time they are needed (a few seconds), into `generated/` (see `scripts/slice_1_0.py` for the exact rules).

## Requirements

- **Java 17 or later** (the 1.0 jar is built for 17; the reference measurements used Temurin 24). `JAVA_HOME` is detected, or set it. A JDK is needed (the `optimized` group compiles `scripts/SlicesP.java`).
- **Python 3.8 or later**, standard library only.
- **Maven**, only once, for `./run.sh --setup` (it downloads Jena 4.8.0 and Log4j 2.20.0 from Maven Central into `~/.m2`). If you cannot use Maven, write the full classpath of the 1.0 (without the 1.0 jar itself) into `lib/classpath.txt`.
- **RAM and cores.** The memory plan is computed from the machine (`./run.sh --estimate` prints it). Reference machine: 24 GiB, 14 cores. With 8 GiB the `optimized` group and the small sizes still work, but the whole-dataset OWL Mini and Full trials will hit the memory or the time cap. 16 GiB or more is recommended for `infra`.
- macOS or Linux (the peak memory is read with `wait4`).
- Disk: this folder is about 5 MB; `generated/` adds about 12 MB; results are small.

## The reasoner 1.0 (jar)

The measured jar is `lib/dec-1.0.0.jar` (72,313 bytes, SHA-256 `05a24fc96885d85b4f5dfc4fd2cce082236b66d15e783d81c0b4e9b34a2dd76c`): it is small, so it is included, so that the measurement does not depend on how a later source tree evolved. To rebuild it from source, check out the tag `v1.0` (`git checkout v1.0`), which contains the 1.0 `pom.xml` at the repository root, and run there:

    mvn -q package -DskipTests        # produces target/dec-1.0.0.jar

and either copy it to `evaluation/lib/dec-1.0.0.jar` or point to it with `DEC_JAR=/path/to/dec-1.0.0.jar ./run.sh ...`. `lib/pom.xml` is not a build of the reasoner: it only lists the run-time libraries (Jena 4.8.0, Fuseki 4.8.0, Log4j 2.20.0) that `./run.sh --setup` resolves into `lib/classpath.txt` (a generated file with absolute paths of your machine; do not commit it).

## How to run

All commands from this folder.

    ./run.sh --setup                                   # once: writes lib/classpath.txt
    ./run.sh --estimate --group infra,optimized        # memory plan and expected duration, then exit
    ./run.sh --dry --group optimized                   # minimal dry run, about 10 seconds, results in results-dry/

    ./run.sh --group naive                             # whole datasets, one trial at a time
    ./run.sh --group infra                             # whole datasets, more memory, in parallel
    ./run.sh --group optimized                         # slices, S_Shared module, slices in parallel
    ./run.sh --group all                               # the three, in this order (default)
    ./run.sh --group infra,optimized                   # the two measured in the paper's final run

Options (all groups): `--sizes 2500,5000,10k`, `--engines rdfs,micro,mini,full`, `--configs A,B,C`, `--cap 300` (seconds per trial, default 300; a trial over the cap is reported as "over cap"), `--out DIR` (default `results/`). Example, the smallest meaningful run: `./run.sh --group all --sizes 2500 --engines rdfs,micro --configs A,B`.

`--dry` runs size 2,500, RDFS, configuration A only (and, for `optimized`, three slices; `--max-slices N`); it checks that everything works from this folder, it is not a measurement. `./run.sh --report` rebuilds `results/tables.md` from the raw files in `results/`.

Do other work on the machine as little as possible while a measurement runs: times are wall-clock and the program starts many Java processes; the load average at start is recorded in `results/meta.json`.

### Expected duration

On the reference machine (24 GiB, 14 cores, other processes lightly running) the measured durations of the final run were **about 26 minutes for `infra`** and **about 6 minutes for `optimized`**, together **about 33 minutes**. `naive` runs one trial at a time and takes about one hour with the default 300 s cap (the estimate of `./run.sh --estimate`, derived from the reference run; it is rougher than the other two). Most of the time of `infra` and `naive` is spent in trials that reach the cap (OWL Mini and Full with checks; OWL Full at 10,000 triples).

## What it produces

In `results/` (or `results-dry/`):

- `tables.md`: the tables (load time, wall-clock time, peak memory, per group, size, engine, configuration; the summary of the groups side by side; the table of the slices and of the reduction of `S_Shared`; the comparison module / whole `S_Shared`; correctness per kind of case; list of anomalies);
- `g1-*.json`, `g2-*.json`, `g3-*.json`: raw results of the groups `naive`, `infra`, `optimized`, one file per trial, with the per-case verdicts; `g3-moduli-*.json` and `g3-confronto-modulo-*.json` for the slices;
- `meta.json` (machine, memory plan, load average, wall-clock totals), `run.log`, `logs/`, `FINITO` (one line: `ok` or `error`, time).

Times in the tables: **time** is the sum of the load times (for `optimized`, the sum over the slices: a sequential-equivalent time); **wall** is the duration of the trial on the clock (for `optimized`, with the slices in parallel).

## Layout

| path | content |
|---|---|
| `run.sh` | the single entry point |
| `data/renaissance-wd-{2500,5000,10k}.trig` | the datasets (TriG with named graphs: one per world) |
| `data/renaissance-wd-*.provenance.tsv` | the provenance of every triple (Wikidata item or "SINTETICO ..." for the seeded ones) |
| `data/expected-e06-t005f.tsv` | the expected truth of the 80 seeded cases, case by case and engine by engine (column names in Italian: `tipo`, `gradino` = step, `osservabile` = the ASK, `rdfs`/`micro`/`mini`/`full` = expected outcome; `in_2500`, `in_5000`, `in_10k` tell in which sizes the case exists) |
| `data/controls/` | the declarations loaded for the controls: `closed-*.trig` (one `rdf:subject dec:closedFor` each), `closedobj-sitter.trig`, `check.trig` (`dec:checkInconsistencies`) |
| `data/controls-closedfor.trig`, `data/controls-check.trig` | the same declarations in one file, to try the 1.0 by hand; the scripts do not use them because the 1.0 loses two of the three predicates when they are declared together |
| `data/config-*.ttl` | the Fuseki configurations of the 1.0 (RDFS and OWL base reasoner; the scripts substitute the OWL engine; query timeout 2 h, no logging) |
| `queries/observation/` | the 100 ASK queries of the seeded cases (80 cases; the T1 cases have two: in the world and on reality), generated from `data/expected-e06-t005f.tsv` |
| `queries/bench/` | the eight analysis queries of the bench (`q01` paintings per museum, `q02` artists per century, `q03` patron chain, `q04` size by medium, `q05`, `q06` disagreement between worlds, `q07` delusional worlds, `q08` opinions on one painting). `q01` is the "first query" that the trials time after the load |
| `queries/bench-wikidata/` | the same eight queries adapted to the Wikidata vocabulary; not run by these scripts, included for use on the datasets |
| `scripts/measure.py` | the program (called by `run.sh`) |
| `scripts/dec1.py`, `fuseki_run.py`, `observe.py` | libraries: start the 1.0 in Fuseki, SPARQL access, cases and verdicts |
| `scripts/slice_1_0.py`, `Conv.java` | slicing (TriG to N-Quads, then the slices by connected components) |
| `scripts/SlicesP.java` | loads a list of slices in one JVM and runs their ASK queries (group `optimized`) |
| `scripts/SysInfo.java`, `reference-durations.json` | reads RAM and cores; reference durations for `--estimate` |
| `lib/` | `dec-1.0.0.jar`, `pom.xml` (run-time libraries), `classpath.txt` (generated by `--setup`) |
| `generated/`, `results/`, `results-dry/` | created by the scripts; do not commit |

### Why the build scripts are not here

The datasets were produced from raw Wikidata responses (about 21 MB, not included) by a generator and a catalogue of the seeded cases. They cannot be regenerated from the files in `data/` alone, and the measurement never regenerates them: the `.trig` files are the datasets, and `.provenance.tsv` says where every triple comes from. The generator and the raw responses are in the history of the DEC project (`reasoner/src/test/resources/bench/v1/build` and `wikidata/raw`).

## Datasets and seeded cases

Real data: Renaissance paintings from Wikidata (CC0): 63, 159 and 388 paintings in the three sizes, with authors, holders, dimensions, dates, media, commissioners and the attribution disputes recorded in Wikidata (2,840, 5,722 and 11,457 triples in the files, seeded cases included). Each dispute, and each opinion, is a **world** (a named graph) in the DEC sense: the default graph is reality, `ex:S_Shared` is the shared world (ontology and agreed facts), the other graphs are doxastic, epistemic or conjectural worlds. Six identity situations (`owl:sameAs`, `owl:differentFrom`) are included.

On top of the real data, 20, 40 and 80 **seeded cases** (`F01`...`F80`, nested: the cases of a size are in the bigger ones) make one phenomenon at a time visible. Four kinds:

| kind | what is observed |
|---|---|
| **T1** inference isolated or permeated | a triple inferred by the engine inside one world; a doxastic world keeps it to itself, an epistemic world also gives it to reality |
| **T2** disagreement from `dec:closedFor` | the closed triple exists in world A only by inference; world B states it with another value: `A dec:disagreesWith B` |
| **T3** disagreement from OWL incoherence | the union of two worlds is OWL incoherent, each alone is coherent (needs `dec:checkInconsistencies`) |
| **T4** delusional world | one world is incoherent with reality, each alone is coherent: `dec:delusionalWorld` |

Each case has a **step**, the weakest engine that finds it; the steps are inclusive (a case of step Micro is found by Micro, Mini and Full, not by RDFS): T1 and T2 have RDFS, Micro, Mini and Full steps; T3 and T4 have Micro, Mini and Full steps (RDFS reports no incoherence of these kinds). Per block of 20 cases: T1 and T2 one RDFS, one Micro, one Mini, two Full; T3 and T4 two Micro, two Mini, one Full. All seeded triples are marked in the provenance file; the agents of the cases are labelled `Synthetic ...`. Configuration A (inference only) cannot find T2, T3 and T4 by construction; B adds T2; C adds T3 and T4.

## Known defects of the 1.0 and of Jena that explain missed cases

A few expected cases are not found even in the full configuration. They are not errors of the package:

- **One `closedFor` per pass.** The 1.0 keeps a single `rdf:subject dec:closedFor` declaration per load: with three declared together two predicates are lost. Hence B and C load once per closed predicate and merge the answers.
- **Order dependence of `closedFor`.** The comparison between two worlds stops at the first individual that the other world lacks (a `break` in the 1.0 code), and the worlds are scanned in hash-map order: the same pair is found or missed depending on the names of the worlds. Seen on case F08 (T2): found on the whole dataset, missed on the slice, where the order of the worlds is the opposite. It also explains why some T2 cases are missed in `optimized` (one or two cases per engine and size) and in the whole-dataset OWL Mini/Full trials.
- **`closedFor` flags also equal values**: two worlds with the closed predicate for the same subject are marked as disagreeing even when the values are equal. No such pair is expected in the seeded cases.
- **Second permeation destroys reality.** After the first permeation any further change (a second load, a SPARQL update) makes the next query see only a fraction of the default graph. The scripts therefore always load once per Fuseki process (or once per `DecDataset` in `SlicesP`).
- **Pairwise validation grows with the square of the worlds**, which is why OWL Mini and Full with `checkInconsistencies` exceed the cap on whole datasets (hours at 10,000 triples) and why slicing is so effective.
- **Jena OWL Full does not see a functional property that is not declared a datatype property.** The seeded cases F14 (T3) and F19 (T4), step Mini, use `ex:creationYear`: Mini detects the contradiction, Full does not. This violates the expected inclusion Full over Mini and shows up as one or two missed cases for Full in configuration C. Case F78 (another known Jena contradiction) is observable only where the load finishes within the cap.

## Licence

The data come from Wikidata and are released under CC0. The rest of the package (scripts, queries, seeded cases, configuration) follows the licence of the DEC project, MIT.
