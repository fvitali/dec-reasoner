# Measurement dataset

A synthetic dataset, generated once and stored in two files that the measurements always reload unchanged. The generator
(`src/test/java/org/w3id/conjectures/bench/BenchGenerator.java`, fixed seed 20261127) is kept only to document how the files
were made; do not run it to measure.

The data carry no option (`dec:useCounterparts`, `dec:baseReasoner`, `dec:validate`): the measurement sets them. The prefix `:`
is `http://example.org/bench/`. Content: people (140), works (120: books, films, paintings), places (15 countries, 33 cities),
universities (15), events (40).

## The two files

| | `dec-bench.trig` | `dec-bench-common.trig` |
|---|---|---|
| Triples (riot, Jena 5.1.0) | 12,370 | 10,406 |
| Default graph (the reality) | 2,408 | 2,396 |
| Named graphs (worlds) | 50 | 27 |
| Epistemic / doxastic / conjectural / shared / verbatim | 9 / 20 / 12 / 4 / 5 | 4 / 10 / 7 / 3 / 3 |
| Deepest nesting | 5 | 1 |
| Circles of citations | 3 | none |
| Triple terms (worlds without a name) | 63 | 40 (all in the reality) |
| Classical reifications | 47 | 30 (all in the reality) |

`dec-bench-common.trig` leaves out what a plain, one-level dataset cannot express: citations inside worlds (nesting and
circles), triple terms and reifications inside worlds, direct types inside worlds, `owl:sameAs` and inverse-functional identity
inside worlds, worlds cited by two predicates, derived citations (`:trusts`), and triple terms that cite a named world. The
list, with the counts, is in the first lines of the file.

Worlds get their type from the predicate that cites them (direct form `:A :believes :W`, reverse form `:W :believedBy :A`,
`rdfs:range`, sub-property) or from a direct `rdf:type`. Nested worlds (`W28`-`W50`) are cited by a triple inside the world that
contains them.

## Queries (`queries/*.rq`)

| File | What it measures |
|---|---|
| `q01-reality.rq` | the reality with its schema: people born in a city of France |
| `q02-nested-world.rq` | a world nested four levels deep (`GRAPH :W47`) |
| `q03-cognitive-chain.rq` | a chain of three cognitive citations with `dec:cognitivePredicate` |
| `q04-graph-variable.rq` | `GRAPH ?g`: the worlds that place a person |
| `q05-aggregation.rq` | aggregation over the reality: instances per class |
| `q06-world-sizes.rq` | aggregation over the worlds: triples per graph |
| `q07-world-types.rq` | number of worlds per DEC type |
| `q08-identity.rq` | identity: the works of a person asked by an alias (needs OWL Mini or Full) |
| `q09-nameless-world.rq` | worlds without a name: triple terms and reifications cited with `:believes` |

## Updates (`updates/*.ru`)

| File | What it does |
|---|---|
| `u01-add-content-deep.ru` | adds a content triple in `W47` (a deep world) |
| `u02-delete-content-deep.ru` | deletes a content triple of the same world |
| `u03-add-citation.ru` | adds a cognitive citation in the reality towards `W28`, so far cited only inside `W05` |
| `u04-delete-nested-citation.ru` | deletes the citation inside `W28` towards `W37`: the branch below `W28` is no longer reachable |
| `u05-delete-identity.ru` | deletes an `owl:sameAs` of the reality |
| `u06-change-schema.ru` | changes the schema: the range of `:wrote` and a sub-class |

Each update starts from the freshly loaded file and is measured alone. The cost of an update is the cost of the first answer
after it, because every update asks for a new evaluation.

## Running

`BenchSmokeTest` (package `bench` of the tests) checks that the two files parse with riot, that they have the figures above, and
that the reasoner loads `dec-bench-common.trig` and answers two queries in a few seconds. `BenchUpdateMeasure` is skipped unless
`-Dbench.measure=true`; it prints the time of the first query after each update (options: `-Dbench.file`, `-Dbench.updates`,
`-Dbench.query`, `-Dbench.reasoner=rdfs|micro|owl`, `-DargLine=-Xmx12g`).
