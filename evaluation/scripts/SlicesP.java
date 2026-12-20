// SPDX-License-Identifier: MIT
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.apache.jena.query.*;
import org.apache.jena.reasoner.*;
import org.apache.jena.riot.*;
import org.w3id.conjectures.DecDataset;

/**
 * E06-T005p: carica una lista di (fetta, caricamento) in UN processo Java, ciascuno in un DecDataset nuovo
 * (stessa costruzione di DecDatasetAssembler e degli stessi parametri di config-check-*.ttl, come Slices.java),
 * misura il caricamento (begin write, lettura TriG, commit: permeazione, inferenza e controlli stanno qui)
 * e poi esegue le ASK dei casi della fetta.
 * Uso: java -cp CP SlicesP <reasonerUri> <jobs.tsv> <asks.tsv> <tetto s>
 *   jobs.tsv: fetta TAB chiave TAB file della fetta TAB file di controllo (separati da virgola) oppure "-"
 *   asks.tsv: fetta TAB casoId TAB chiave TAB ASK
 * Uscita su stdout, righe TSV:
 *   L fetta chiave secondi mondi coppie | R fetta chiave caso chiaveAsk true/false | E fetta chiave messaggio | OVER | DONE secondi
 */
public class SlicesP {
    static final String PAIRS = "SELECT (COUNT(*) AS ?n) WHERE { ?a <http://w3id.org/conjectures/disagreesWith> ?b }";
    static final String WORLDS = "SELECT (COUNT(DISTINCT ?g) AS ?n) WHERE { GRAPH ?g { ?s ?p ?o } }";

    public static void main(String[] a) throws Exception {
        String uri = a[0];
        double cap = Double.parseDouble(a[3]);
        Map<String, List<String[]>> asks = new HashMap<>();
        for (String l : Files.readAllLines(Paths.get(a[2]))) {
            if (l.isBlank()) continue;
            String[] p = l.split("\t", 4);
            asks.computeIfAbsent(p[0], k -> new ArrayList<>()).add(p);
        }
        long t0 = System.nanoTime();
        double sum = 0;
        for (String l : Files.readAllLines(Paths.get(a[1]))) {
            if (l.isBlank()) continue;
            String[] j = l.split("\t", 4);
            String slice = j[0], key = j[1];
            if ((System.nanoTime() - t0) / 1e9 > cap) { System.out.println("OVER"); System.out.flush(); return; }
            try {
                StringBuilder sb = new StringBuilder(Files.readString(Paths.get(j[2])));
                if (!j[3].equals("-")) for (String c : j[3].split(",")) sb.append("\n").append(Files.readString(Paths.get(c)));
                Reasoner r = ReasonerRegistry.theRegistry().create(uri, null);
                DecDataset dg = new DecDataset("", false, true, true, 7200000, r, "0 0 0 0 0 0 0 0 0 0 0");
                Dataset ds = DatasetFactory.wrap(dg);
                byte[] bytes = sb.toString().getBytes("UTF-8");
                long t1 = System.nanoTime();
                ds.begin(ReadWrite.WRITE);
                try {
                    RDFDataMgr.read(ds.asDatasetGraph(), new ByteArrayInputStream(bytes), null, Lang.TRIG);
                    ds.commit();
                } finally { ds.end(); }
                double load = (System.nanoTime() - t1) / 1e9;
                sum += load;
                long nw = count(ds, WORLDS), np = count(ds, PAIRS);
                System.out.println("L\t" + slice + "\t" + key + "\t" + load + "\t" + nw + "\t" + np);
                for (String[] p : asks.getOrDefault(slice, List.of())) {
                    boolean b;
                    ds.begin(ReadWrite.READ);
                    try (QueryExecution qe = QueryExecutionFactory.create(p[3], ds)) { b = qe.execAsk(); } finally { ds.end(); }
                    System.out.println("R\t" + slice + "\t" + key + "\t" + p[1] + "\t" + p[2] + "\t" + b);
                }
                System.out.flush();
            } catch (OutOfMemoryError e) {
                System.out.println("E\t" + slice + "\t" + key + "\tOutOfMemoryError");
                System.out.flush();
                System.exit(3);
            } catch (Throwable e) {
                System.out.println("E\t" + slice + "\t" + key + "\t" + e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()).replace('\n', ' '));
                System.out.flush();
            }
        }
        System.out.println("DONE\t" + sum);
    }

    static long count(Dataset ds, String q) {
        ds.begin(ReadWrite.READ);
        try (QueryExecution qe = QueryExecutionFactory.create(q, ds)) {
            ResultSet rs = qe.execSelect();
            return rs.next().getLiteral("n").getLong();
        } finally { ds.end(); }
    }
}
