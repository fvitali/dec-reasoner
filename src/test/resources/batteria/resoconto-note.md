## Come lanciarla

Dalla radice del progetto, con `JAVA_TOOL_OPTIONS="-Djava.io.tmpdir=$TMPDIR"` se la cartella temporanea di default non e' scrivibile:

```
mvn -B -o -f reasoner/pom.xml clean test                          # tutto tranne i casi P
mvn -B -o -f reasoner/pom.xml test -Dbatteria.groups=gruppo-A     # un gruppo: gruppo-A, -N, -K, -L, -C, -V, -U
mvn -B -o -f reasoner/pom.xml test -Dtest=ClosedForBatteryTest    # una classe
mvn -B -o -f reasoner/pom.xml test -Pprestazioni                  # i casi P01-P10, a parte
```

La build fallisce se un caso elencato in `attesi.tsv` passa (`INATTESO_SUPERATO`), se un caso non elencato fallisce (`INATTESO_FALLITO`), o se `CaseIndexTest` trova una discrepanza tra i 76 casi del manifest, i metodi di test e la Matrice. Il cancello e' stato provato alla consegna: un caso che passa ma e' elencato fa fallire la build, uno che fallisce ma non e' elencato anche.

Quando un'epoca realizza un caso, la riga di quel caso esce da `attesi.tsv` (se resta, la build fallisce: e' il segnale che il caso e' passato). Per rigenerare l'elenco dopo una revisione deliberata: `-Dbatteria.record=true` (nessun fallimento; esiti grezzi in `reasoner/target/batteria/esiti.tsv`).

## Com'e' fatta

Sotto `reasoner/src/test/` (nessun file di produzione toccato; `reasoner/pom.xml` ha solo la configurazione surefire e il profilo `prestazioni`).

| File | Ruolo |
|---|---|
| `java/.../batteria/Harness.java` | Un dataset nuovo per caso; dati con SPARQL INSERT DATA, letture con SPARQL sul dataset (interfaccia pubblica); registro di ogni update, query e risultato ordinato; metodi di osservazione senza forma pubblica che sollevano `NotObservable` |
| `Profile.java`, `Profiles.java` | Profili I0, IR, IO, SR, SO; una esecuzione per profilo dichiarato |
| `Data.java` | Notazione del piano (p, q, t, predicati governanti, CP) |
| `ExpectedOutcome.java` | Estensione che confronta ogni esecuzione con `attesi.tsv`: cancello della build, esiti in `target/batteria/esiti.tsv`, log per caso in `target/batteria/log/<caso>-<profilo>.txt` (input, query, risultati, tempi, heap) |
| `RunReport.java` | A fine run scrive `target/batteria/resoconto.json` e `.md` (testa, stato per caso, per profilo, per requisito) e vi inserisce questa nota (`resources/batteria/resoconto-note.md`) |
| `Manifest.java`, `CaseIndexTest.java` | Lettura delle tabelle e controllo di integrita' (76 casi, un test ciascuno, profili della Matrice esercitati, requisiti R01-R11 coperti) |
| `AcquisitionBatteryTest` (A), `NestingBatteryTest` (N), `CounterpartsBatteryTest` (K), `DelusionBatteryTest` (L), `ClosedForBatteryTest` (C), `BackendBatteryTest` (V), `UpdatesBatteryTest` (U), `PerformanceBatteryTest` (P) | I casi; il metodo si chiama `<codice>_<descrizione>` |
| `resources/batteria/fixture/` | F1-F6 e lo scenario Guernica, come file |
| `resources/batteria/casi.tsv` | Manifest: codice, gruppo, requisiti (dalla tabella del piano, sezione 11), profili, decisioni |
| `resources/batteria/attesi.tsv` | I fallimenti attesi: codice, profilo, motivo (`non-realizzato`, `difetto-noto`, `bloccato-da-decisione:D0x`), requisiti, nota |

## Scelte e limiti

1. **Osservazioni senza forma pubblica.** Molti oracoli del piano (COUNT_W, W(C,a,pred,G), ID(W), ORIGIN, NEG, BAD, SUSPENDED, vincoli su insiemi, incoerenza, CALLS, VISITED, stato di completezza, rapporto di validazione, export DEC, stato di una reificazione, delusion di un'occorrenza, profilo della risposta, interruttore di slicing, limiti di valutazione) non hanno oggi una forma pubblica. Sono metodi di `Harness` che sollevano `NotObservable`: il caso fallisce, e il fallimento e' elencato come "non realizzato". Dove possibile i controlli osservabili girano prima (mondi per nome di grafo, vista radice, assenze): un caso che fallisce per un controllo osservabile e' un confronto vero con il reasoner. **I passi dopo il primo punto non osservabile non sono ancora stati eseguiti**, e i formati dei valori che quei metodi restituiscono (per esempio "incomplete", "CP=off", le righe del rapporto) sono ipotesi lato test: vanno confermati quando un'epoca da' al punto la sua forma pubblica.
2. **Ripetizione IR in IO.** Applicata come dice il piano (sezione 1) a ogni caso IR, tranne N08 (il backend e' una regola di test, solo IR). SR e SO girano con il backend RDFS/OWL: SHACL non e' integrato nel reasoner, quindi i casi che richiedono validazione sono "non realizzato" o bloccati.
3. **Decisioni aperte.** I casi con decisione nella Matrice (C03, K05, K08, L10, N10, N11, V09, U09) girano fino al passo che dipende dalla decisione e poi sollevano `BlockedByDecision`; nessun oracolo e' scelto. Incoerenza del piano: V01 e V03 ("come V01") dicono di configurare la shape F5 come incompatibilita' "decisione D05", e U05 esegue V01, ma la Matrice non associa D05 a nessun caso. Li ho trattati come bloccati da D05 (V01, V03, U05). V04 e P07 dipendono anch'essi dal vocabolario di configurazione di D05 (la politica di completezza della shape) ma il piano non lo dice: li ho lasciati "non realizzato". Il PM decide se riclassificarli. C03 ha una parte legacy determinata (identita' in R, nessun disaccordo) e una parte CP=on che dipende da D01: un solo test, che resta bloccato da D01.
4. **closedFor.** C01-C05 sono scritti con l'atteso del piano; un caso che fallisce per il controllo closedFor e' elencato in `attesi.tsv` come `difetto-noto`, e ne esce quando passa.
5. **Oracoli interpretati dal testo del piano** (da rivedere se non condivisi): N04 "ricostruendo lo snapshot" come modifica nello stesso dataset (UPDATE che sostituisce il legame, senza residui); V05 secondo passo letto come "q e t assenti nella credenza"; K04 con una proprieta' funzionale (`:identity`, due valori) e una inversamente funzionale (`:ssn`), con verifica preliminare che l'identita' derivata in R esista; L09 e L11 verificano anche che la dichiarazione locale di delusion non compaia in R come tripla; l'etichetta `dec:delusionalWorld` e' usata solo per verificare l'assenza di una delusion, mai come prova che ci sia (salvo L12, dove e' la forma pubblica oggi disponibile della delusion derivata); U06 spegne CP togliendo la tripla `dec:useCounterparts` con SPARQL (oggi CP e' un dato, non una configurazione).
6. **Passi non eseguiti.** K09: il caso legacy 28 e' `@Disabled` nella suite legacy ("not working and VERY SLOW"); non lo eseguo per non bloccare la build, e K09 fallisce per questo (causa registrata). V08: il limite di iterazioni e il timeout non sono configurabili, quindi il backend che non termina non viene mai caricato di dati. A08: Jena 4.8.0 non legge `<<( ... )>>` (`Bad subject in RDF-star triple`); vale anche per Jena 5.1.0 (stessi esiti della suite su 5.1.0).
7. **Casi che passano con cautela.** N03 passa perche' il reasoner oggi non propaga nulla attraverso i legami annidati: l'atteso del piano (p non risale) e' soddisfatto, ma il test non distingue un reasoner corretto da uno che non propaga. K01, K04, K06 e V05 hanno controlli positivi (identita' in R, q/t nello schema condiviso) e sono piu' discriminanti. K09 ha un oracolo debole per costruzione (assenza di un predicato di controparte: il piano chiede di registrare, non di giudicare).
8. **Casi P.** Eseguono il riferimento completo (e ne controllano la risposta) e poi chiedono l'interruttore di slicing o gli strumenti VISITED/CALLS, che non esistono: fallimento atteso. Il protocollo di benchmark del piano (warm-up, 20 misure, p95, memoria) non e' implementato: appartiene al compito dei benchmark. Le dimensioni (1, 10, 100, 1000 mondi; profondita' fino a 25) sono quelle del piano.
9. **Suite in parallelo.** `DecDataset` ha uno stato statico (istanza, livelli di log): la batteria non va eseguita in parallelo (surefire e' sequenziale di default). `junit-platform.properties` abilita l'autorilevamento delle estensioni per `RunReport`, che osserva passivamente anche la suite legacy senza modificarla.
10. **Piano e suite legacy.** Il piano parla di 33 `@Test` legacy; sono 32 (test009 non esiste), come nella linea di base.

## Nota storica

Il resoconto descrive solo l'ultima run: la storia dei difetti poi corretti (closedFor, rivalutazione dopo le cancellazioni, altri comportamenti) non e' ripetuta qui.
