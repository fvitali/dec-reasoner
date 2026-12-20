# DEC Reasoner

DEC Reasoner is a prototype reasoner for RDF datasets containing attributed, subjective, or hypothetical
statements. It implements the DEC model (**Doxastic, Epistemic, and Conjectural**) on top of Apache Jena and
runs inside Apache Jena Fuseki.

The reasoner treats attributed statements as belonging to **cognitive worlds**: separate contexts in which
statements may be reported verbatim, believed, known, conjectured, shared, or accepted as factual. DEC controls
how these worlds interact through **permeation**, namely the controlled availability of statements from one
world to another.

This branch holds **version 2.0**. The version 1.0 described in the paper is available with the tag `v1.0`
(see [From 1.0 to 2.0](#from-10-to-20)).

The project is part of the work described in:

> Fabio Vitali and Valentina Pasqual, *Provenance-Enhanced Statements in Knowledge Graphs*,
> arXiv:2606.15246, 2026. <https://arxiv.org/abs/2606.15246>

A live demonstrator is available at <https://w3id.org/conjectures/dec>. The web interface is maintained in the
[`dec-viewer`](https://github.com/fvitali/dec-viewer) repository.

## Contents

- [Status and requirements](#status-and-requirements)
- [Quick start](#quick-start)
- [Windows (PowerShell)](#windows-powershell)
- [What DEC adds to RDF](#what-dec-adds-to-rdf)
- [Permeation model](#permeation-model)
- [Disagreements and delusional worlds](#disagreements-and-delusional-worlds)
- [Worlds inside worlds: counterparts](#worlds-inside-worlds-counterparts)
- [Updates and deletions](#updates-and-deletions)
- [Configuration](#configuration)
- [Choosing the base reasoner](#choosing-the-base-reasoner)
- [SHACL validation](#shacl-validation)
- [From 1.0 to 2.0](#from-10-to-20)
- [Limitations](#limitations)
- [Tests](#tests)
- [Repository layout](#repository-layout)
- [Citation and license](#citation-and-license)

## Status and requirements

This is a research prototype. It is intended to demonstrate DEC reasoning over RDF datasets, not to provide a
production-grade triple store.

| | |
|---|---|
| Version | 2.0 (`target/dec-2.0.0.jar`) |
| Java | JDK 17 or later (the code is compiled at level 17; the build has been run with OpenJDK 24) |
| Build | Maven 3.6 or later (3.9.10 used) |
| Server | Apache Jena Fuseki **5.1.0** standalone, the same version the code is compiled against (Jena 5.1.0) |
| Base reasoner | a Jena rule reasoner chosen with `dec:baseReasoner`; OWL Mini by default |

## Quick start

The steps below build the reasoner, start Fuseki with it, load a small dataset and ask two questions. They need
`git`, a JDK, Maven and `curl`.

### 1. Build

```bash
git clone https://github.com/fvitali/dec-reasoner.git
cd dec-reasoner
mvn clean package -DskipTests
```

The build creates `target/dec-2.0.0.jar`. (Without `-DskipTests` Maven also runs the whole test suite, which takes a
long time: see [Tests](#tests).)

### 2. Download Fuseki 5.1.0

Next to the `dec-reasoner` folder:

```bash
cd ..
curl -LO https://archive.apache.org/dist/jena/binaries/apache-jena-fuseki-5.1.0.tar.gz
tar xzf apache-jena-fuseki-5.1.0.tar.gz
```

### 3. Start Fuseki with DEC

Start it **from the Fuseki folder** (it contains `fuseki-server.jar` and the `webapp` folder that Fuseki needs):

```bash
cd apache-jena-fuseki-5.1.0
java -cp "../dec-reasoner/target/dec-2.0.0.jar:fuseki-server.jar" \
     org.apache.jena.fuseki.cmd.FusekiCmd \
     --config=../dec-reasoner/src/main/resources/config.ttl
```

The DEC jar must come **before** `fuseki-server.jar` on the classpath: it contains a copy of Jena's rule-engine
class `org.apache.jena.reasoner.rulesys.impl.Generator` (the only change is a deterministic iteration order, see the
header of `src/main/java/org/apache/jena/reasoner/rulesys/impl/Generator.java`), and that copy has to win over the
one inside the Fuseki jar. On Windows replace `:` with `;` in the classpath: see [Windows (PowerShell)](#windows-powershell).

When the server is up, the log says `DecDataset version 2.0.<n>` and `Started ... on port 3030`. The provided
configuration exposes one in-memory dataset as `/dec`:

| Endpoint | Purpose |
|---|---|
| `/dec/sparql` | SPARQL query |
| `/dec/update` | SPARQL update |
| `/dec/get` | Graph Store Protocol, read only |
| `/dec/data` | Graph Store Protocol, read and write |

To use another port add `--port=3031` (or any free port) to the command above; to stop the server press Ctrl-C.

### 4. A first example: a delusional belief about whales

Bruce believes that whales are fishes. The reality says that whales are mammals and that mammals and fishes are
disjoint. A shared world says that Moby Dick is a whale. Save the following dataset as `whales.trig`:

```turtle
@prefix :    <http://example.org/> .
@prefix zoo: <http://example.org/zoo/> .
@prefix dec: <http://w3id.org/conjectures/> .
@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
@prefix owl: <http://www.w3.org/2002/07/owl#> .

# The reality (the default graph)
zoo:Whale rdfs:subClassOf zoo:Mammal .
zoo:Fish  owl:disjointWith zoo:Mammal .

:believes a dec:doxasticPredicate .
:bruce :believes :fallacy .

# A shared world: content written once, valid in every non-verbatim world
:shared a dec:sharedWorld .
:shared { :mobydick a zoo:Whale . }

# Bruce's belief
:fallacy { zoo:Whale rdfs:subClassOf zoo:Fish . }

# Ask for the consistency controls
[] dec:checkInconsistencies true .
```

Load it (from any folder, in a second terminal):

```bash
curl -X POST -H 'Content-Type: application/trig' --data-binary @whales.trig http://localhost:3030/dec/data
```

Fuseki answers with the number of loaded statements (`"count" : 8`). Now ask which worlds are delusional:

```bash
curl -H 'Accept: text/csv' --data-urlencode 'query=PREFIX dec: <http://w3id.org/conjectures/>
SELECT ?world WHERE { ?world a dec:delusionalWorld }' http://localhost:3030/dec/sparql
```

```text
world
http://example.org/fallacy
```

and what Moby Dick is, in Bruce's belief and in the reality:

```bash
curl -H 'Accept: text/csv' --data-urlencode 'query=PREFIX : <http://example.org/>
SELECT ?type WHERE { GRAPH :fallacy { :mobydick a ?type } }' http://localhost:3030/dec/sparql

curl -H 'Accept: text/csv' --data-urlencode 'query=PREFIX : <http://example.org/>
SELECT ?type WHERE { :mobydick a ?type }' http://localhost:3030/dec/sparql
```

Answer of the first query (in Bruce's belief), and of the second (in the reality); the rows may come in a
different order:

```text
type
http://example.org/zoo/Fish
http://example.org/zoo/Whale
```

```text
type
http://example.org/zoo/Whale
http://example.org/zoo/Mammal
```

In Bruce's belief Moby Dick is a whale, hence a fish; in the reality it is a whale, hence a mammal. Since fishes
and mammals are disjoint, the belief disagrees with the reality:

```bash
curl -H 'Accept: text/csv' --data-urlencode 'query=PREFIX dec: <http://w3id.org/conjectures/>
SELECT ?a ?b WHERE { ?a dec:disagreesWith ?b }' http://localhost:3030/dec/sparql
```

```text
a,b
http://example.org/fallacy,http://w3id.org/conjectures/reality
```

Nothing of this is stored: the dataset holds only the eight statements that were loaded, and the answers are
computed when a query asks for them. Because the data call DEC (they hold statements with terms of the DEC
namespace), every non-empty answer also carries the version of the build in the default graph, as
`dec:buildVersion "2.0.<n>"` and `dec:buildTime "<date>"` on one blank node.

## Windows (PowerShell)

The Quick start above uses a Unix shell. On Windows 10 or 11 use PowerShell (the one that comes with Windows, 5.1, or
PowerShell 7: the commands below work in both). Differences from the Unix commands: the classpath separator is `;`
instead of `:`, paths use `\`, and `curl` must be written `curl.exe` (in Windows PowerShell 5.1 `curl` is an alias of
`Invoke-WebRequest`, which does not take curl's options). These Windows commands have not been tried yet on a Windows
machine.

### 1. Install JDK, git and Maven

The JDK and git come from `winget`:

```powershell
winget install --id EclipseAdoptium.Temurin.21.JDK -e
winget install --id Git.Git -e
```

Close PowerShell and open a new window, so that the new programs are found. Maven has no `winget` package: download
the binary zip, unzip it in the current folder and add its `bin` folder to the `Path` of the current window (the path is
computed from the current folder):

```powershell
curl.exe -LO https://archive.apache.org/dist/maven/maven-3/3.9.10/binaries/apache-maven-3.9.10-bin.zip
Expand-Archive apache-maven-3.9.10-bin.zip -DestinationPath .
$env:Path += ";" + (Resolve-Path ".\apache-maven-3.9.10\bin").Path
```

The change to `Path` holds only in this window: repeat the last line in every new PowerShell window in which you use
`mvn` (from the same folder, or with the full path of the `bin` folder). Check:

```powershell
java -version
mvn -version
git --version
```

Each command prints a version (Java 17 or later). If `mvn -version` complains that `JAVA_HOME` is not set, set it for
the current window and try again:

```powershell
$env:JAVA_HOME = (Get-ChildItem "C:\Program Files\Eclipse Adoptium" -Directory | Sort-Object Name -Descending | Select-Object -First 1).FullName
mvn -version
```

### 2. Build

```powershell
git clone https://github.com/fvitali/dec-reasoner.git
cd dec-reasoner
mvn clean package -DskipTests
```

The build creates `target\dec-2.0.0.jar`.

### 3. Download Fuseki 5.1.0

Next to the `dec-reasoner` folder:

```powershell
cd ..
curl.exe -LO https://archive.apache.org/dist/jena/binaries/apache-jena-fuseki-5.1.0.zip
Expand-Archive apache-jena-fuseki-5.1.0.zip -DestinationPath .
```

### 4. Start Fuseki with DEC

Start it **from the Fuseki folder**. The classpath goes between double quotes, otherwise PowerShell reads `;` as the
end of the command:

```powershell
cd apache-jena-fuseki-5.1.0
java -cp "..\dec-reasoner\target\dec-2.0.0.jar;fuseki-server.jar" org.apache.jena.fuseki.cmd.FusekiCmd "--config=..\dec-reasoner\src\main\resources\config.ttl"
```

The DEC jar must come **before** `fuseki-server.jar` (see step 3 of the Quick start). When Windows asks whether Java may
accept network connections, allow it on private networks. The server is ready when the log says `Started ... on port 3030`.
To use another port add `--port=3031`. Press Ctrl-C to stop it.

Leave this window open and open a second PowerShell window for the next step.

### 5. A first example: a delusional belief about whales

Go to any folder (for example your Documents) and create `whales.trig` with the same content as in the Quick start. In
PowerShell the simplest way is a here-string (the line with `'@` must start at the first column):

```powershell
@'
@prefix :    <http://example.org/> .
@prefix zoo: <http://example.org/zoo/> .
@prefix dec: <http://w3id.org/conjectures/> .
@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
@prefix owl: <http://www.w3.org/2002/07/owl#> .

# The reality (the default graph)
zoo:Whale rdfs:subClassOf zoo:Mammal .
zoo:Fish  owl:disjointWith zoo:Mammal .

:believes a dec:doxasticPredicate .
:bruce :believes :fallacy .

# A shared world: content written once, valid in every non-verbatim world
:shared a dec:sharedWorld .
:shared { :mobydick a zoo:Whale . }

# Bruce's belief
:fallacy { zoo:Whale rdfs:subClassOf zoo:Fish . }

# Ask for the consistency controls
[] dec:checkInconsistencies true .
'@ | Set-Content -Encoding ascii whales.trig
```

Load it. The `@` of the file name must be inside quotes, otherwise PowerShell reads it as an operator:

```powershell
curl.exe -X POST -H "Content-Type: application/trig" --data-binary "@whales.trig" http://localhost:3030/dec/data
```

Fuseki answers with the number of loaded statements (`"count" : 8`). Which worlds are delusional?

```powershell
curl.exe -H "Accept: text/csv" --data-urlencode 'query=PREFIX dec: <http://w3id.org/conjectures/> SELECT ?world WHERE { ?world a dec:delusionalWorld }' http://localhost:3030/dec/sparql
```

```text
world
http://example.org/fallacy
```

What is Moby Dick, in Bruce's belief and in the reality?

```powershell
curl.exe -H "Accept: text/csv" --data-urlencode 'query=PREFIX : <http://example.org/> SELECT ?type WHERE { GRAPH :fallacy { :mobydick a ?type } }' http://localhost:3030/dec/sparql
curl.exe -H "Accept: text/csv" --data-urlencode 'query=PREFIX : <http://example.org/> SELECT ?type WHERE { :mobydick a ?type }' http://localhost:3030/dec/sparql
```

The answers are the same as in the Quick start (a whale and a fish in the belief, a whale and a mammal in the reality; the
rows may come in a different order).

The same requests with `Invoke-RestMethod`, which is part of PowerShell and does not need curl:

```powershell
Invoke-RestMethod -Method Post -Uri http://localhost:3030/dec/data -ContentType "application/trig" -InFile whales.trig

$q = 'PREFIX dec: <http://w3id.org/conjectures/> SELECT ?world WHERE { ?world a dec:delusionalWorld }'
Invoke-RestMethod -Method Post -Uri http://localhost:3030/dec/sparql -Headers @{ Accept = "text/csv" } -Body @{ query = $q }
```

## What DEC adds to RDF

RDF provides several ways to represent attributed or contextual statements: named graphs, RDF-star quoted
triples, and classical RDF reification. DEC gives these structures an epistemic interpretation. A quoted, reified,
or named set of statements can be treated as a cognitive world, and a cognitive world can be classified according
to the kind of stance it represents.

The main world types are:

| World type | Meaning |
|---|---|
| `dec:verbatimWorld` | A reported wording or assertion kept exactly as stated. No inference is performed inside it. |
| `dec:sharedWorld` | A fragment of content written once by the curator: it holds as written in the context that declares it and in every non-verbatim world below it. It is not a cognitive world. |
| `dec:doxasticWorld` | A belief, opinion, conviction, or subjective stance independent of reality. |
| `dec:epistemicWorld` | Knowledge, discovery, judgment, or accepted evidence. Its consequences become factual. |
| `dec:conjecturalWorld` | A hypothesis or supposition evaluated against reality without becoming factual. |

Reality is not a world type: it is the default graph, the union of what was asserted and of every epistemic
world. To "promote a world to reality", declare it epistemic.

### Declaring cognitive worlds

A cognitive world can be declared directly:

```turtle
:g1 a dec:doxasticWorld .
GRAPH :g1 {
    :Whale rdfs:subClassOf :Fish .
}
```

More commonly, the world type is given by the predicate that connects an agent or context to the world:

```turtle
:believes a dec:doxasticPredicate .
:bruce :believes << :Whale rdfs:subClassOf :Fish >> .
```

Reverse predicates are also supported (subject and object exchanged):

```turtle
:wasAttributedTo a dec:epistemicReversePredicate .
<< :Whale rdfs:subClassOf :Mammal >> :wasAttributedTo :aristotle .
```

For each category the implementation recognises three forms; there is no predicate form for the shared category:

| World category | Direct world class | Predicate class | Reverse predicate class |
|---|---|---|---|
| verbatim | `dec:verbatimWorld` | `dec:verbatimPredicate` | `dec:verbatimReversePredicate` |
| shared | `dec:sharedWorld` | none | none |
| doxastic | `dec:doxasticWorld` | `dec:doxasticPredicate` | `dec:doxasticReversePredicate` |
| epistemic | `dec:epistemicWorld` | `dec:epistemicPredicate` | `dec:epistemicReversePredicate` |
| conjectural | `dec:conjecturalWorld` | `dec:conjecturalPredicate` | `dec:conjecturalReversePredicate` |

**The nature of worlds and predicates is read only from these explicit `rdf:type` declarations.** An axiom that
would give it indirectly has no effect: `:knows rdfs:range dec:epistemicWorld` (or `owl:range`, `rdfs:domain`),
`:MyPred rdfs:subClassOf dec:epistemicPredicate`, `owl:equivalentClass`, `rdfs:subPropertyOf`,
`owl:equivalentProperty` or `owl:inverseOf` towards a DEC class of worlds or predicates, and the DEC types that a
reasoner would derive. The axiom stays in the data and in the answers as written, it is kept out of the inference,
and `dec:validationReport` has a warning for it (`sh:Warning`, component `dec:IgnoredAxiom`, the message names the
axiom). This holds for every base reasoner.

A shared world is a choice of the dataset curator, a compact way to write triples that would otherwise be
repeated in every world (verbatim worlds excepted): a world is shared only by the type declaration
`:S a dec:sharedWorld`, and what it holds is true epistemically; written inside a doxastic world, it holds for that
world only. The vocabulary accepts the five categories above and no others: terms such as `dec:realityWorld`,
`dec:unionWorld` or `dec:sharedPredicate` are not recognised, and data that use them get plain content (no
attribution, no permeation).

## Permeation model

DEC worlds differ in the way statements become available across cognitive worlds and reality. This availability
is called **permeation**.

| World type | Receives from | Permeates to | Inference |
|---|---|---|---|
| **verbatim** | nothing | nowhere | no |
| **shared** | nothing (not a cognitive world) | holds as written in the context that declares it and in every non-verbatim world below it | no |
| **doxastic** | shared | nowhere | yes, locally |
| **epistemic** | shared | reality | yes, locally; consequences become factual |
| **conjectural** | shared and reality | nowhere | yes, locally |
| *reality (the default graph, not a type)* | shared and epistemic worlds | conjectural worlds | yes |

- A **verbatim world** is isolated: its statements are preserved as reported and no inference is performed inside it.
- A **shared world** receives nothing, has no closure of its own and has no counterparts. Its content is valid as
  written in the context that declares it (the reality, at the root) and in every cognitive world that is not
  verbatim below it, at any depth; each of those worlds reasons on it as if it had written it. It is useful for
  common taxonomies and shared individuals. Citing a shared world (`:Bruce :knows :S`) is inert.
- A **doxastic world** receives shared knowledge and performs local inference; its conclusions do not become facts
  and reality does not enter it.
- An **epistemic world** receives shared knowledge and performs local inference; its contents and consequences
  permeate into reality.
- A **conjectural world** receives shared knowledge and reality, so it can reason from known facts plus additional
  assumptions; its conclusions remain conjectural and do not permeate back.
- **Reality** contains ordinary factual assertions, shared knowledge, and the contribution of the epistemic
  worlds; it is also the background against which conjectural worlds are evaluated.

The type of a world is a list, not an alternative: a world can be doxastic and conjectural at once, the answer
shows every type, and the world receives and gives according to the union of the rules of its types.

**The reality of a nested world is relative.** The table is read in every context: permeation stops at the level
that defines the world. For a world cited in the default graph the reality is the default graph; for a world cited
inside another world the reality is the effective content of the container. So a conjecture inside a belief
receives the belief, not the real world; a piece of knowledge inside a world gives to the container, and what it
gives goes further up only as long as the chain of containers is epistemic.

**One reasoning pass, or the fixed point.** A dataset with no `dec:` triple is reasoned in a single pass of the base
reasoner, as Fuseki does. As soon as the data contain a `dec:` triple, the reasoning of every world is repeated until
nothing can be added (the fixed point), with a cap of `dec.backendRuns` runs (12, a system property): beyond it the
evaluation ends with an error, never with a partial answer. Adding a `dec:` triple can therefore change inferences
that have nothing to do with DEC.

### Example: a conjecture about dragons

David supposes that dragons are reptiles. The reality contains Toothless as a dragon, but not the claim that
dragons are reptiles. Since David's world is conjectural, it receives the reality and infers that Toothless is a
reptile; the conclusion stays conjectural.

```turtle
@prefix :    <http://example.org/> .
@prefix zoo: <http://example.org/zoo/> .
@prefix dec: <http://w3id.org/conjectures/> .
@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .

:Toothless a zoo:Dragon .
zoo:Dragon rdfs:subClassOf zoo:ImaginaryBeing .
zoo:Reptile rdfs:subClassOf zoo:Animal .

GRAPH :hypothesis {
    zoo:Dragon rdfs:subClassOf zoo:Reptile .
}

:david :supposes :hypothesis .
:supposes a dec:conjecturalPredicate .
```

Inside `:hypothesis` Toothless is inferred to be a `zoo:Reptile` and a `zoo:Animal`; in the reality it is a
`zoo:Dragon` and a `zoo:ImaginaryBeing`, and nothing of the conjecture reaches it.

## Disagreements and delusional worlds

DEC can materialise two kinds of diagnostic relation in the answers:

```turtle
:g1 dec:disagreesWith :g2 .
:g1 a dec:delusionalWorld .
```

Two worlds **disagree** when they cannot be true together. A world is **delusional** when it disagrees with the
reality. The implementation supports two mechanisms, and the data can also declare a delusion directly
(`:g a dec:delusionalWorld`, or a predicate typed `dec:delusionalPredicate`).

### `dec:checkInconsistencies`

```turtle
[] dec:checkInconsistencies true .
```

This asks DEC to combine pairs of worlds and delegate the inconsistency check to the configured base reasoner: a
pair disagrees when the union of the two worlds violates something that each of them, alone, does not. The exact
results therefore depend on the base reasoner and on the ontology available in the dataset. The declaration also
makes every world that holds or receives OWL fragments or SHACL shapes be checked by itself: if its closure is
inconsistent, or violates (`sh:Violation`) its shapes, the answer has `:g a dec:inconsistentWorld`. When the reality
is inconsistent, the answer has `dec:reality a dec:inconsistentWorld`.

### `dec:closedFor`

```turtle
rdf:subject dec:closedFor :author .
rdf:object  dec:closedFor :creator .
```

`dec:closedFor` introduces a local closure condition for a predicate, useful when alternatives should be treated
as mutually exclusive even though plain RDF/OWL open-world reasoning would not make them inconsistent.

- `rdf:subject dec:closedFor P` compares the objects used with predicate `P` for the same subject across worlds.
- `rdf:object dec:closedFor P` compares the subjects used with predicate `P` for the same object across worlds.

`dec:closedFor` is a kind of control of its own: by itself it compares the values and does not switch on the
OWL consistency check (that needs `dec:checkInconsistencies`). It holds only when written in the reality.

## Worlds inside worlds: counterparts

A world cited inside another world is a different, independent occurrence of its graph: Bruno's world `:g2` as
Alice sees it (`:Alice :believes :g1`, and inside `:g1`, `:Bruno :believes :g2`) is not the `:g2` of the default
graph, and it can hold more or less than it, according to what its context permeates into it. Such an occurrence
is the **counterpart** of `:g2` in the context of `:g1`. Inside a world, an attribution whose predicate is
cognitive and whose object is a world that this world cites points to the **name of the counterpart**, an opaque
IRI under `http://w3id.org/conjectures/counterpart/` (a digest of the chain of contexts, the same for the same
declared data), and `GRAPH <counterpart>` gives what that occurrence holds, at any depth. The default graph keeps
the graph names in the attributions and says what each name stands for:

```sparql
# what Bruno believes, according to Alice, and what Dora believes inside that
SELECT ?s ?p ?o WHERE {
  ?p1 a dec:cognitivePredicate . ?agent1 ?p1 ?w1 .
  GRAPH ?w1 { ?agent2 ?p2 ?w2 }
  ?p2 a dec:cognitivePredicate .
  GRAPH ?w2 { ?s ?p ?o }
}
```

- `<counterpart> dec:counterpartOf :g2`, and the types of the counterpart (`a dec:doxasticWorld`,
  `a dec:circularWorld`, ...), are in the default graph.
- `dec:cognitiveWorld` and `dec:cognitivePredicate` are abstract classes written in the answers only (never in the
  store): every world, and every predicate declared with a DEC predicate class, is an instance.
- Counterparts are not graphs of the dataset: they are not listed by `GRAPH ?g { ... }` with `?g` unbound. They
  answer only to a `GRAPH` with their name.
- `GRAPH ?w` with `?w` bound to something that cannot name a graph (a triple term or a literal) gives no rows for
  that binding and never an error, when the data call `dec:`.
- Worlds that cite each other (or a world that cites itself) form a **circle**. The first citation of a world of the
  group inside a world is expanded as usual; the next one, inside that counterpart, gives a *circular counterpart*
  (`a dec:circularWorld`), shown as declared: no inference, it receives and gives nothing, and the citations it
  contains are not followed. The log reports each dropped citation with the prefix `circular attribution dropped`.
- A conjecture receives the reality and with it the attributions of the reality, so a dataset with `n` conjectures
  makes about `n + n² + n³` occurrences: the cost is polynomial, not small.

Worlds without a name (RDF-star triple terms and reifications) are grouped: all the contents cited with the same
actor and the same predicate in the same context form one world ("Alice's beliefs"), and inference goes across them.

Identity (`owl:sameAs`, functional and inverse-functional properties, `owl:hasKey`) between individuals is
governed by `dec:useCounterparts` (see below).

## Updates and deletions

The store holds only what was declared, exactly as inserted. Inferences, permeated content and DEC qualifications
are computed when a query asks for them, from the declared data, and are never written back. So a deletion
(`DELETE DATA`, `DELETE WHERE`, `CLEAR`, `DROP`) leaves the reasoner as if what remains had been loaded from
scratch, and a statement that is only inferred cannot be deleted. After a write, the first read evaluates the
declared data again, but the evaluation keeps what each world computed the last time (together with the exact
input it was computed from): a world whose input is the same is not closed again. The answers are the same as those
of an evaluation from nothing (the test `IncrementalDifferentialTest` checks it after every operation of random
sequences of updates).

## Configuration

The dataset is installed through `DecDatasetAssembler` and configured in Turtle; `src/main/resources/config.ttl` is a
complete example. The relevant options are:

```turtle
@prefix dec: <http://w3id.org/conjectures/> .

:decDataset
    dec:location "" ;
    dec:queryTimeout 60000 ;                    # optional: time cap of a request in ms; absent: none
    dec:baseReasoner "http://jena.hpl.hp.com/2003/OWLMiniFBRuleReasoner" ;   # one of the five admitted
    # dec:rulesFile "rules.rules" ;             # only with the GenericRuleReasoner
    dec:defaultGraphType dec:epistemicWorld ;   # or dec:doxasticWorld, dec:verbatimWorld
    # dec:shapesFile "shapes.ttl" ;             # optional: SHACL shapes the worlds are validated with
    # dec:validate true ;                       # optional: false switches the validation off
    dec:useCounterparts "true" ;                # auto (default), true (referential opacity) or false
    dec:loggingLevels "1 2" .
```

| Option | Meaning |
|---|---|
| `dec:location` | Dataset location. It matters only with `dec:useTDB2 true`: the dataset is then a persistent TDB2 dataset at that location. Otherwise the dataset is in memory and the location is ignored. |
| `dec:useTDB2` | Use a persistent TDB2 dataset when `true`. |
| `dec:unionDefaultGraph` | Accepted so that configurations of the 1.0 keep working, and ignored: the default graph is never the union of the named graphs. |
| `dec:allowUpdate` | Removed: Fuseki exposes a dataset read-only by itself (through the endpoints of the service). A configuration that still has it opens all the same; the option is ignored and a warning goes to the log. |
| `dec:queryTimeout` | Time cap of a request in milliseconds, **evaluation included**: the request that runs out of time ends with an error (Fuseki answers `503 Query timed out`; a Java caller gets a `QueryCancelledException`), leaves the store as it was and caches nothing from the interrupted evaluation. The time covers the inference, the counterparts, SHACL and the execution of the query. A closure of the base reasoner on a single world cannot be interrupted: the request stops waiting at the cap, and the abandoned evaluation ends at its next check, in its own thread. Absent (or zero): no cap. The provided `config.ttl` has 60000. |
| `dec:baseReasoner` | The Jena reasoner used for inference, as a string. See [Choosing the base reasoner](#choosing-the-base-reasoner). Absent: OWL Mini. |
| `dec:rulesFile` | Path or URL of a Jena rules file (the syntax of `Rule.parseRules`). Required with the `GenericRuleReasoner` (without it the dataset does not open) and refused with any other reasoner. An unreadable or invalid file, or one with no rule, is a configuration error. |
| `dec:defaultGraphType` | The type of the default graph: `dec:epistemicWorld` (default: the default graph is part of `dec:reality` and receives the epistemic worlds), `dec:doxasticWorld` (it behaves like a belief: it receives shared worlds, infers locally and gives nothing) or `dec:verbatimWorld` (it only holds what was asserted: no inference). With the last two `dec:reality` is the union of the epistemic worlds alone. Any other value is a configuration error. |
| `dec:shapesFile` | Path or URL of a SHACL shapes graph (any RDF syntax Jena reads). See [SHACL validation](#shacl-validation). An unreadable file, an invalid shapes graph, or a shapes graph that refers to a shape that does not exist stops the dataset from opening: it is never skipped. |
| `dec:validate` | `true` (default) or `false`. With `false` SHACL is off altogether (neither the shapes file nor the shapes written in the worlds apply, and the shapes file is not even read). |
| `dec:useCounterparts` | `auto`, `true` or `false`, as a plain string or a boolean; absent it is `auto`. It says whether the worlds are closed to identity. `true`: referential opacity, every world is closed to the identity that holds outside it (what `owl:sameAs` says outside a world does not enter it); an identity that it receives from a shared world, or from the reality if it is conjectural, holds. This is the use we suggest, and the one in `config.ttl`. `false`: referential transparency, a true `owl:sameAs` applies inside the worlds too, so the known paradoxes (Superman) are expected. `auto`: what Jena and Fuseki do today (named graphs and triple terms opaque, classic reification transparent). When the data say nothing about identity nothing is looked at and the cost is the usual one. |
| `dec:loggingLevels` | Space-separated log levels. Only position 0 (`DecDatasetAssembler`) and position 1 (`DecDataset` and the evaluation) are read: 0 prints errors and warnings, 1 (default) adds the start-up and one line per evaluation, 2 adds inserts, `clear` and every `find`, 3 also deletes, `deleteAny`, `abort`, `contains` and `containsGraph`. Positions 2 to 9 are accepted and ignored. |
| `dec:diagnostics` | `true` or `false` (default). With `true` every evaluation writes `DIAGNOSTICS ...` lines to the console: time and memory of each step, discovery passes, closures of the base reasoner. Off, it costs nothing measurable. |
| `dec:diagnosticsMemoryMegabytes`, `dec:diagnosticsMilliseconds` | Optional, only with `dec:diagnostics true` (without it the dataset does not open): the state of an evaluation is summarised, once, when it uses more heap than this or lasts longer than this. |

Any other value of an option, and more than one value for the same option, stops the dataset from opening with a
message: there is no fallback.

### Options in the data

`dec:baseReasoner`, `dec:validate` and `dec:useCounterparts` can also be written in the data, in the default
graph, like `dec:checkInconsistencies`, and then they stand in for the configuration:

```turtle
[] dec:baseReasoner <http://jena.hpl.hp.com/2003/OWLFBRuleReasoner> .
[] dec:validate false .
[] dec:useCounterparts false .
```

Where the data say nothing the configuration holds. In the data the reasoner must be an IRI of one of the five
admitted (a literal is not accepted). A value that is not admitted is refused with a message, by the update that
writes it (nothing is stored) and by every evaluation. Two statements that say different things are an error; the
same value twice is not. Writing one of these statements calls DEC (version statements included).

### Without DEC statements

When no declared statement has a DEC term (subject, predicate or object, in the default graph or in any named
graph), the dataset answers as a Fuseki with inference on the default graph would, with the configured base
reasoner: the default graph is the declared one closed by that reasoner, the named graphs are returned as they are,
triple terms are ordinary data that the reasoner sees, an empty dataset answers with the axioms of the reasoner (the
store stays empty), and there are no version statements. `dec:shapesFile` applies as always.

## Choosing the base reasoner

Inference inside every world is done by a Jena rule reasoner, chosen with `dec:baseReasoner` (in the configuration
as a string; in the data as an IRI). Only five are admitted; any other IRI, or one that cannot be created, is a
configuration error that stops the dataset from opening, with a message that lists the admitted ones.

| `dec:baseReasoner` | Reasoner |
|---|---|
| `http://jena.hpl.hp.com/2003/RDFSExptRuleReasoner` | RDFS |
| `http://jena.hpl.hp.com/2003/OWLMicroFBRuleReasoner` | OWL Micro |
| `http://jena.hpl.hp.com/2003/OWLMiniFBRuleReasoner` | OWL Mini (**the default** when the option is absent) |
| `http://jena.hpl.hp.com/2003/OWLFBRuleReasoner` | OWL Full |
| `http://jena.hpl.hp.com/2003/GenericRuleReasoner` | your own Jena rules, from `dec:rulesFile` |

What each reasoner derives differs, and so do the answers: for instance, counterparts through `owl:sameAs`, and
`owl:sameAs` derived from functional properties, need OWL Mini or Full (RDFS and OWL Micro do not use `owl:sameAs`).
Inconsistency checking depends on the reasoner as well. The slicing and the other optimisations of the evaluation are
the same for every reasoner and do not change the answers (only the cost); the reasoner is chosen for what it
derives, not for its speed.

## SHACL validation

Validation is a phase **separate from inference**: SHACL only validates, never infers (no `sh:rule`), and it runs
after the inference on the closure of each world, so it works with any base reasoner. The shapes declare the world
closed for the properties they constrain: a missing value is a violation.

Shapes come from `dec:shapesFile` (read when the dataset opens: changing them needs a restart) and, optionally,
from shapes written in the data, inside worlds, that is in the graphs that a statement cites with a cognitive
predicate or a direct type (never in the default graph, and never in a named graph that nobody cites). A shape
written in a world follows the permeation of the type of that world (in a shared world it holds for whoever receives
the shared worlds; in an epistemic world it enters the reality; in a conjectural world it stays there).

The **report** is a standard SHACL graph (`sh:ValidationReport`, one `sh:ValidationResult` per result) in the named
graph `dec:validationReport`, read with `GRAPH dec:validationReport { ... }`. The name is always reserved: an
INSERT, a LOAD or a Graph Store PUT/POST into that graph is refused with an explicit error. The graph exists when
validation is active (a shapes file, or shapes written in the worlds) and the dataset is not empty; with no result it
has `sh:conforms true`. Every result has `dec:validatedWorld`: `dec:reality` for a result of the reality alone, else
the name of the world whose closure, united with the reality, gives a result the reality alone does not give.

```sparql
PREFIX sh: <http://www.w3.org/ns/shacl#>
PREFIX dec: <http://w3id.org/conjectures/>
SELECT ?focus ?world ?severity ?message WHERE {
  GRAPH dec:validationReport {
    ?r a sh:ValidationResult ; sh:focusNode ?focus ; dec:validatedWorld ?world ;
       sh:resultSeverity ?severity .
    OPTIONAL { ?r sh:resultMessage ?message }
  }
}
```

**Delusion criterion.** A world is delusional if its content united with `dec:reality` violates a shape that
`dec:reality` alone respects: the world introduces the violation. Only violations of severity `sh:Violation` count; a
`sh:Warning` or `sh:Info` appears in the report and qualifies no world. What the reality already violates by itself
(a work without an author, say) is incompleteness: it stays in the report and qualifies no world. With
`[] dec:checkInconsistencies true`, a world that violates the shapes it has or receives is also
`dec:inconsistentWorld`.

The shapes work on a flat data graph (the closure, not a dataset): a constraint that uses `GRAPH ?g` sees nothing, so
write it on the flat union (an example is `src/test/resources/batteria/fixture/F5-union.ttl`).

## From 1.0 to 2.0

The 1.0 is the version of the paper: tag `v1.0` of this repository (Java 17, Jena and Fuseki 4.8.0). The folder
[`evaluation/`](evaluation/) holds the measurements of the 1.0 cited by the paper, with the 1.0 jar they were made
with; it concerns the 1.0 only (see [`evaluation/README.md`](evaluation/README.md)).

What changed in the 2.0:

- **Jena and Fuseki 5.1.0** instead of 4.8.0 (Java 17 as before).
- **Worlds can cite worlds at any depth.** In the 1.0 only the default graph cited worlds. The 2.0 has nested worlds,
  counterparts, circles of citations, world names that the reality says are one, and identity between individuals
  (`dec:useCounterparts`).
- **Nothing is materialised in the store.** The 1.0 wrote inferences back into the dataset when data were written; the
  2.0 keeps only what was declared and evaluates when read. Deleting is the same as never having loaded.
- **The nature of worlds and predicates comes only from explicit `rdf:type` declarations.** The shortcut
  `:knows rdfs:range dec:epistemicWorld` of the 1.0 gives no type any more (it is ignored, with a warning in
  `dec:validationReport`): declare `:knows a dec:epistemicPredicate` instead.
- **Vocabulary.** The 1.0 documented `dec:realityWorld`, `dec:realityPredicate`, `dec:sharedPredicate` and their
  reverse forms, and its code also carried the types nirvana, union, colored, error and special; none of them is
  recognised in the 2.0 (reality is the default graph; a shared world is declared with `a dec:sharedWorld`).
- **Shared worlds** are no longer worlds that infer and give to the reality: they are content that holds as written in
  every non-verbatim world of the context, and the receivers reason on it.
- **Disagreement** needs the union of two worlds to violate what each of them alone does not; a world that is
  inconsistent by itself is marked `dec:inconsistentWorld` (with `dec:checkInconsistencies`). `dec:closedFor` compares
  values and does not switch on the OWL check.
- **New:** SHACL validation (`dec:shapesFile`, `dec:validate`, `dec:validationReport`), the choice of the base reasoner
  among five (OWL Mini by default; the 1.0 configuration shipped OWL Full), `dec:rulesFile`, `dec:defaultGraphType`,
  `dec:useCounterparts`, `dec:queryTimeout` covering the whole evaluation, version statements in the answers, and
  `dec:diagnostics`.
- **Configuration.** `dec:allowUpdate` and `dec:unionDefaultGraph` are accepted and ignored; only the first two
  positions of `dec:loggingLevels` are read; a `dec:baseReasoner` outside the five admitted does not open the dataset.

To move a deployment from the 1.0:

1. Install Fuseki 5.1.0 and build the 2.0 jar (see [Quick start](#quick-start)).
2. Put the DEC jar **before** `fuseki-server.jar` on the classpath (the 1.0 README listed it after).
3. Start from the `config.ttl` of this version and carry over your own settings. Remove `dec:allowUpdate`: restrict
   writes by exposing only the endpoints you want in the Fuseki service.
4. Review the data for the changes above (range-based declarations, removed vocabulary, shared worlds).
5. Reload the data from their original sources rather than from a store written by the 1.0, because that store
   contains the inferences the 1.0 had materialised.

The measurements in `evaluation/` do not apply to the 2.0, which evaluates differently (see
[Limitations](#limitations)). The measurements of the 2.0 are in the [test report](docs/test-report.md).

## Limitations

- DEC Reasoner is a prototype research implementation, designed to demonstrate the DEC model, not to replace a
  general-purpose RDF store.
- Nothing is materialised, so the cost is paid when a query asks for an answer. After a write, what the write did not
  touch is not computed again, but with the OWL reasoners and the user's rules the time is still spent in the inference
  of every world the write touched.
- A closure of the base reasoner on one world is not interruptible: `dec:queryTimeout` makes the request stop waiting at
  the cap, but the abandoned evaluation uses a thread until its next check.
- Datasets that make many worlds receive many attributions (a conjecture receives the attributions of the reality)
  can make the number of occurrences grow polynomially.
- Declaring a world as delusional is supported as input (`:g a dec:delusionalWorld`, or a predicate typed
  `dec:delusionalPredicate`); a range, or an axiom that would make a class of worlds delusional, declares nothing
  (ignored with a warning). The reality, an epistemic world and a shared one cannot be delusional: if one is
  declared, the context is inconsistent. `dec:circularWorld` and `dec:inconsistentWorld` are outputs only.
- Inconsistency checking depends on the configured Jena base reasoner.
- The provided `Dockerfile` and `shiro.ini` switch authentication off: use them for local experiments only.

## Tests

```bash
mvn test
```

runs the unit tests and the acceptance battery (`src/test/java/org/w3id/conjectures/batteria`). The full suite is large (over two hundred test classes, several thousand tests) and takes a long time (an hour or more on a
laptop, with a few classes that alone take several minutes); the acceptance battery alone
(`mvn test -Dtest='org.w3id.conjectures.batteria.*Test'`) is a good first check. Give the JVM enough memory if a test
runs out of it (for example `-DargLine=-Xmx6g`).

Some tests need datasets that are not part of this repository (the evaluation data of the paper in sizes that
`evaluation/data` does not have); they are skipped, with a message that names the missing file. The tests tagged
`prestazioni` (performance) are excluded from the ordinary build; `mvn test -Pprestazioni` runs them. A single class
can be run with `mvn test -Dtest=ClassName`.

The tests of the 2.0 and their measurements (correctness, comparison with the 1.0, nested worlds, scale) are described in the [test report](docs/test-report.md).

## Repository layout

```text
dec-reasoner/
├── pom.xml
├── README.md
├── LICENSE
├── Dockerfile                  Fuseki 5.1.0 image with the DEC jar (local experiments)
├── docs/                       test report of the 2.0 (test-report.md)
├── evaluation/                 measurements of the 1.0 cited by the paper (1.0 only)
└── src/
    ├── main/
    │   ├── java/org/w3id/conjectures/    the reasoner (see below)
    │   ├── java/org/apache/jena/reasoner/rulesys/impl/Generator.java
    │   │                               copy of a Jena class with a deterministic iteration order (Apache License 2.0)
    │   └── resources/
    │       ├── config.ttl              Fuseki assembler configuration
    │       └── shiro.ini               Shiro configuration without authentication
    └── test/                           JUnit tests, acceptance battery, small datasets
```

The main classes of `org.w3id.conjectures`:

| Class | Role |
|---|---|
| `DecDatasetAssembler` | the Fuseki assembler that reads the configuration |
| `DecDataset` | the dataset: declared store, updates, queries |
| `Evaluation`, `EvaluationCache` | one evaluation of the declared data, and when it is made again |
| `WorldRegistry`, `Counterparts`, `CitationCircles` | the worlds of every context, their counterparts and circles |
| `Permeation`, `DecUtils` | inference and permeation per world; vocabulary and permeation matrix |
| `BaseReasoners`, `BackendClosure` | the admitted base reasoners and the closure of a world with one of them |
| `WorldControls`, `OwlControl`, `ClosedForControl` | `dec:checkInconsistencies`, the OWL check of unions, `dec:closedFor` |
| `Validation`, `ShaclRun`, `ValidationReport` | SHACL validation and the `dec:validationReport` graph |
| `Slicing`, `SlicedValidation` | automatic slicing of the worlds (cost only, answers unchanged) |

## Citation and license

```bibtex
@misc{vitali_pasqual_2026_dec,
  title        = {Provenance-Enhanced Statements in Knowledge Graphs},
  author       = {Fabio Vitali and Valentina Pasqual},
  year         = {2026},
  eprint       = {2606.15246},
  archivePrefix = {arXiv},
  url          = {https://arxiv.org/abs/2606.15246}
}
```

This project is released under the MIT License. See [`LICENSE`](LICENSE). The file
`src/main/java/org/apache/jena/reasoner/rulesys/impl/Generator.java` is a modified copy of a class of Apache Jena
5.1.0 and stays under the Apache License 2.0 (its header is unchanged).

Related projects: the live demonstrator <https://w3id.org/conjectures/dec>, the web interface
<https://github.com/fvitali/dec-viewer>, and this repository <https://github.com/fvitali/dec-reasoner>.
