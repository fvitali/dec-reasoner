import java.io.*;
import org.apache.jena.riot.*;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;

/** TriG -> N-Quads con Jena (uno statement per riga, per tagliare le fette in Python). Uso: java -cp CP Conv.java in.trig out.nq */
public class Conv {
    public static void main(String[] a) throws Exception {
        DatasetGraph dsg = DatasetGraphFactory.create();
        RDFDataMgr.read(dsg, a[0], Lang.TRIG);
        try (OutputStream o = new FileOutputStream(a[1])) {
            RDFDataMgr.write(o, dsg, Lang.NQUADS);
        }
    }
}
